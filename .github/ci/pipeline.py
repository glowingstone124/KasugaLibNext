"""Artifact-based CI nodes. Credentials are read only by the HTTP publication node."""
import argparse
import base64
from concurrent.futures import ThreadPoolExecutor
from datetime import datetime, timezone
import hashlib
from http.client import HTTPException
import io
import json
import os
from pathlib import Path, PurePosixPath
import re
import shutil
import struct
import subprocess
import sys
import tempfile
import threading
import time
import tomllib
from urllib.error import HTTPError, URLError
from urllib.parse import quote, urlsplit
from urllib.request import Request, build_opener, HTTPRedirectHandler
import xml.etree.ElementTree as ET
from zipfile import ZipFile, ZipInfo, ZIP_DEFLATED

ROOT = Path(__file__).resolve().parents[2]
PLATFORMS = {
    'linux-x86_64': 'liblattice_box3d.so',
    'windows-x86_64': 'lattice_box3d.dll',
    'macos-aarch64': 'liblattice_box3d.dylib',
}
CLIENT_COMBINATIONS = ('none',)
CLIENT_PROBE_COMBINATIONS = ('none', 'create', 'iris', 'create-iris')
LIB_LATTICE_ARTIFACTS = {
    'library': 'lattice',
    'inject': 'inject',
    'utils': 'utils',
    'resource-compiler': 'resource-compiler',
    'shader': 'shader',
}
COORDINATES = [('cn.kycraft.lattice', artifact) for artifact in LIB_LATTICE_ARTIFACTS.values()]
COORDINATES += [('lattice.build', 'gradle-plugin')]
COORDINATES += [(f'builder.lattice.{name}', f'builder.lattice.{name}.gradle.plugin')
                for name in ('generator', 'monorepo', 'resource-compiler', 'shader', 'testkit')]
REPOSITORIES = {'nightly': 'nightly', 'alpha': 'snapshots', 'beta': 'snapshots',
                'rc': 'snapshots', 'internal': 'internal', 'release': 'releases'}
CHECKSUM_SUFFIXES = ('.md5', '.sha1', '.sha256', '.sha512')

# Bump a schema/version constant whenever the corresponding hash or cache wiring changes.
NATIVE_INPUT_SCHEMA = 2
NATIVE_MANIFEST_SCHEMA = 1
VERIFICATION_SCHEMA = 1
VERIFICATION_VERSION = 1
EVIDENCE_TTL_SECONDS = 30 * 24 * 60 * 60
EVIDENCE_BINDING_CLASSES = (
    'cn/kycraft/lattice/rendering/models/uml/dynamic/physics/box3d/NativeBox3D.class',
    'cn/kycraft/lattice/rendering/models/uml/dynamic/physics/core/Box3DBackend.class',
)
JNI_SYMBOL_PREFIX = 'Java_cn_kycraft_lattice_rendering_models_uml_dynamic_physics_box3d_NativeBox3D_'
TRUSTED_EVIDENCE_EVENTS = ('schedule', 'workflow_dispatch')
REUSABLE_CHANNELS = ('nightly', 'internal')
UPSTREAM_REPOSITORY = 'LatticeTeam/Lattice'
NIGHTLY_ENTRY_WORKFLOW = '.github/workflows/build-nightly-lattice.yml'
ARTIFACT_FALLBACK_RUN_LIMIT = 8
ARTIFACT_FALLBACK_MAX_BYTES = 16 * 1024 * 1024
NIGHTLY_VERSION_RE = re.compile(r'^[0-9]+\.[0-9]+\.[0-9]+-(?:nightly|internal)-([0-9]{8})-([0-9a-f]{12})$')


def digest(path):
    return hashlib.sha256(Path(path).read_bytes()).hexdigest()


def bytes_digest(data):
    return hashlib.sha256(data).hexdigest()


def normalized_text_digest(path):
    # Git checkouts on Windows may use CRLF; normalize line endings so the
    # fingerprint is identical on every runner for the same commit.
    data = Path(path).read_bytes().replace(b'\r\n', b'\n')
    return bytes_digest(data)


def utc_now():
    return datetime.now(timezone.utc)


def validate_build_date(value, label='nightly_date'):
    if not isinstance(value, str) or not re.fullmatch(r'[0-9]{8}', value):
        raise ValueError(f'{label} must be an 8-digit UTC date in YYYYMMDD format')
    try:
        datetime.strptime(value, '%Y%m%d')
    except ValueError as error:
        raise ValueError(f'{label} must be a valid calendar date') from error
    return value


def utc_timestamp(value=None):
    return (value or utc_now()).astimezone(timezone.utc).replace(microsecond=0).isoformat().replace('+00:00', 'Z')


def parse_timestamp(value):
    if not isinstance(value, str) or not value:
        raise ValueError('Evidence timestamp is missing')
    parsed = datetime.fromisoformat(value.replace('Z', '+00:00'))
    if parsed.tzinfo is None:
        raise ValueError('Evidence timestamp lacks timezone')
    return parsed.astimezone(timezone.utc)


def env_flag(name, default=False):
    value = os.environ.get(name)
    if value is None:
        return default
    return value.strip().lower() in ('1', 'true', 'yes', 'on')


DEFAULT_SOURCE_REPOSITORY = 'LatticeTeam/Lattice'
RETIRED_SOURCE_REPOSITORIES = frozenset({'kasugalibgroup/kasugalibnext'})


def as_bool(value):
    if isinstance(value, bool):
        return value
    if value is None:
        return False
    return str(value).strip().lower() in ('1', 'true', 'yes', 'on')


def gradle_cache_policy(repository, event_name, ref, default_branch,
                        write_granted=False, read_only_override=False, cache_warmup=False):
    """Decide whether the current job may write Gradle caches.

    Writes require an explicit job grant, no rollback override, the exact
    upstream repository, the dynamically supplied default branch and an
    authorized schedule/cache-warmup event. Every other run is read-only.
    """
    repository = (repository or '').strip()
    event_name = (event_name or '').strip()
    ref = (ref or '').strip()
    default_branch = (default_branch or '').strip()
    granted = as_bool(write_granted)
    rollback = as_bool(read_only_override)
    if rollback:
        reason = 'rollback-read-only'
    elif not granted:
        reason = 'write-not-granted'
    elif repository.lower() != UPSTREAM_REPOSITORY.lower():
        reason = 'repository-not-upstream'
    elif event_name != 'schedule' and not (event_name == 'workflow_dispatch' and as_bool(cache_warmup)):
        reason = 'event-not-authorized'
    elif not default_branch or ref != f'refs/heads/{default_branch}':
        reason = 'ref-not-default-branch'
    else:
        reason = 'authorized-write'
    allowed = reason == 'authorized-write'
    return {
        'schema': 1,
        'decision': 'writer' if allowed else 'read-only',
        'write': allowed,
        'read_only': not allowed,
        'reason': reason,
        'repository': repository,
        'event': event_name,
        'ref': ref,
        'default_branch': default_branch,
        'write_granted': granted,
        'rollback': rollback,
    }


def cache_policy(args):
    policy = gradle_cache_policy(
        getattr(args, 'repository', ''), getattr(args, 'event', ''),
        getattr(args, 'ref', ''), getattr(args, 'default_branch', ''),
        args.write_granted, args.read_only_override, args.cache_warmup)
    destination = getattr(args, 'destination', '')
    if destination:
        write_json(destination, policy)
    output('gradle_cache_read_only', 'true' if policy['read_only'] else 'false')
    output('gradle_cache_write', 'true' if policy['write'] else 'false')
    output('gradle_cache_decision', policy['decision'])
    output('gradle_cache_reason', policy['reason'])
    line = (f"Gradle cache policy: {policy['decision']} ({policy['reason']}); "
            f"repo={policy['repository']} event={policy['event']} ref={policy['ref']} "
            f"default={policy['default_branch']}")
    print(line)
    summary = os.environ.get('GITHUB_STEP_SUMMARY')
    if summary:
        with open(summary, 'a', encoding='utf-8') as stream:
            stream.write(f'- {line}\n')


# ---- Selective verification rules (shadow mode by default) -----------------

TEST_ONLY_MODULES = frozenset({
    'geometry', 'formula', 'scripting', 'utils', 'shader', 'shader-v8',
})
SKIPPED_MATRICES = {'native': [], 'jni': [], 'client': [], 'render': []}
EXTERNAL_REVERSE_DEPENDENCIES = {
    'slp/graalpy': (), 'slp/javet': (), 'uip/ldlib': ('uip/ldlib-compose',),
    'uip/ldlib-compose': (), 'uip/modernui': (),
}
SELECTOR_RULE_FILES = frozenset({
    '.github/ci/pipeline.py', '.github/ci/maven-mirror.gradle',
    'build.gradle', 'settings.gradle', 'gradle.properties', 'gradlew', 'gradlew.bat',
})


def full_verification_scope():
    return {
        'build': {
            'jvm_export': ['ciBuildMain', 'renderingReleaseCheckMain', 'publishLatticeChannel'],
            'plugin_test': [':gradle-plugin:test'],
            'external_build': ['ciBuildExternal'],
        },
        'native': list(PLATFORMS),
        'jni': list(PLATFORMS),
        'client': list(CLIENT_COMBINATIONS),
        'render': ['mesa-regression', 'portable-harness-build'],
        'consumer': True,
        'verification': True,
    }


def _selector_result(mode, triggers, reasons, changed_paths, scope=None):
    return {
        'schema': 1,
        'mode': mode,
        'shadow': True,
        'triggers': list(triggers),
        'reasons': list(reasons),
        'changed_paths': list(changed_paths),
        'full': full_verification_scope(),
        'scoped': scope if scope is not None else {
            'tasks': [], 'matrices': dict(SKIPPED_MATRICES), 'python_tests': False,
        },
        'docs': {'checks': ['docs-only'], 'paths': list(changed_paths)} if mode == 'docs' else {'checks': [], 'paths': []},
    }


def classify_changed_paths(changed_paths):
    """Return a conservative full/scoped/docs selection for a path set."""
    paths = list(changed_paths)
    if not paths:
        return _selector_result('full', ['fallback:empty-diff'], ['empty-diff'], paths)
    for path in paths:
        if not isinstance(path, str) or not path or '\x00' in path or path.startswith('/') or '\\' in path:
            return _selector_result('full', ['fallback:invalid-path'], ['invalid-path'], paths)
    docs = []
    python_tests = []
    module_tests = set()
    external_modules = set()
    for path in paths:
        if path in SELECTOR_RULE_FILES or path.startswith(('gradle/', '.github/workflows/',
                                                           '.github/actions/', '.github/ci/fixtures/')) \
                or path.startswith('.github/') and path != '.github/ci/test_pipeline.py':
            return _selector_result('full', ['fallback:selector-or-ci-config'],
                                    ['selector-or-ci-config'], paths)
        if path == '.github/ci/test_pipeline.py':
            python_tests.append(path)
            continue
        if path.startswith('doc/') or path == 'README.md':
            docs.append(path)
            continue
        match = re.fullmatch(r'modules/([^/]+)/src/test/.+', path)
        if match:
            module = match.group(1)
            if module not in TEST_ONLY_MODULES:
                return _selector_result('full', ['fallback:unmodeled-test-module'],
                                        [f'unmodeled-test-module:{module}'], paths)
            module_tests.add(module)
            continue
        match = re.fullmatch(r'external/(slp|uip)/([^/]+)/.+', path)
        if match:
            module = f'{match.group(1)}/{match.group(2)}'
            if module in EXTERNAL_REVERSE_DEPENDENCIES and not path.endswith((
                    '.gradle', '.gradle.kts', '/gradle.properties', '/gradle.lockfile', '.toml')):
                external_modules.add(module)
                continue
        return _selector_result('full', ['fallback:unknown-path'],
                                [f'unknown-path:{path}'], paths)
    scoped_categories = []
    if python_tests:
        scoped_categories.append('python-tests')
    if module_tests:
        scoped_categories.append('module-tests')
    if external_modules:
        scoped_categories.append('external-modules')
    if len(module_tests) > 1 or len(external_modules) > 1 or len(scoped_categories) > 1:
        return _selector_result('full', ['fallback:cross-subsystem'], ['cross-subsystem'], paths)
    if not scoped_categories:
        return _selector_result('docs', ['docs_whitelist'], ['docs-only'], paths)
    tasks = []
    triggers = []
    reasons = []
    if python_tests:
        tasks.append('python:unittest:.github/ci')
        triggers.append('test_whitelist:python')
        reasons.append('ci-python-regression-tests-only')
    for module in sorted(module_tests):
        tasks.append(f':modules:{module}:test')
        triggers.append(f'test_whitelist:module:{module}')
        reasons.append(f'test-only:{module}')
    for module in sorted(external_modules):
        targets = [module, *EXTERNAL_REVERSE_DEPENDENCIES.get(module, ())]
        for target in targets:
            family, name = target.split('/', 1)
            tasks.append(f':external:{family}:{name}:build')
        triggers.append(f'external_isolated:{module}')
        reasons.append(f'single-external-module:{module}')
    scope = {
        'tasks': tasks,
        'matrices': dict(SKIPPED_MATRICES),
        'python_tests': bool(python_tests),
    }
    return _selector_result('scoped', triggers, reasons, paths, scope)


def parse_name_status_z(data):
    """Parse `git diff --name-status -z` output, including rename/copy pairs and deletions."""
    if isinstance(data, str):
        data = data.encode('utf-8')
    tokens = data.split(b'\x00')
    if tokens and tokens[-1] == b'':
        tokens.pop()
    if not tokens:
        raise ValueError('Empty name-status output')
    paths = []
    index = 0
    while index < len(tokens):
        try:
            status = tokens[index].decode('utf-8')
        except UnicodeDecodeError as error:
            raise ValueError('Invalid diff status encoding') from error
        index += 1
        if not re.fullmatch(r'[AMDRCTUX](?:[0-9]{1,3})?', status):
            raise ValueError(f'Unsupported diff status: {status!r}')
        if index >= len(tokens):
            raise ValueError('Truncated diff path list')
        paths.append(tokens[index].decode('utf-8'))
        index += 1
        if status[0] in ('R', 'C'):
            if index >= len(tokens):
                raise ValueError('Truncated rename/copy path pair')
            paths.append(tokens[index].decode('utf-8'))
            index += 1
    return paths


def _git_command(args, cwd=ROOT):
    process = subprocess.run(['git', *args], cwd=str(cwd), stdout=subprocess.PIPE,
                             stderr=subprocess.PIPE)
    return process.returncode, process.stdout


def _selector_fallback(reason, paths=None):
    return _selector_result('full', [f'fallback:{reason}'], [reason], paths or [])



def covering_compat_combinations(mods):
    """Pairwise covering array over optional compat mods, never a 2^n full product."""
    mods = list(mods)
    if not mods:
        return ['none']
    for mod in mods:
        if not isinstance(mod, str) or mod == 'none' or not re.fullmatch(r'[a-z][a-z0-9]*', mod):
            raise ValueError('Invalid compatibility mod id')
    if len(set(mods)) != len(mods):
        raise ValueError('Duplicate compatibility mod id')
    factor_count = len(mods)
    if factor_count == 1:
        return ['none', mods[0]]
    if factor_count > 10:
        raise ValueError('Too many compatibility mods for the bounded covering-array generator')
    # Candidate rows are only evaluated internally for bounded factor counts; the
    # published matrix is a pairwise covering array, so future mods grow roughly
    # O(log n) rows instead of the 2^n Cartesian product.
    all_rows = [tuple(bool(mask & (1 << index)) for index in range(factor_count))
                for mask in range(1 << factor_count)]
    uncovered = set()
    for left in range(factor_count):
        for right in range(left + 1, factor_count):
            for left_value in (False, True):
                for right_value in (False, True):
                    uncovered.add((left, left_value, right, right_value))
    def cover(row):
        return sum((left, row[left], right, row[right]) in uncovered
                   for left in range(factor_count) for right in range(left + 1, factor_count))

    # Always retain the baseline none combination.
    selected = [tuple(False for _ in mods)]
    for left in range(factor_count):
        for right in range(left + 1, factor_count):
            uncovered.discard((left, False, right, False))
    while uncovered:
        best = max(all_rows, key=lambda row: (cover(row), -sum(row), row))
        if cover(best) <= 0:
            raise ValueError('Unable to construct a covering array')
        selected.append(best)
        for left in range(factor_count):
            for right in range(left + 1, factor_count):
                uncovered.discard((left, best[left], right, best[right]))
    combinations = []
    for row in selected:
        active = [mod for mod, enabled in zip(mods, row) if enabled]
        combinations.append('-'.join(active) if active else 'none')
    # Keep all-off first and deterministic ordering.
    return sorted(set(combinations), key=lambda value: (value != 'none', value))



def compat_combinations_for_paths(changed_paths, mods=('create', 'iris')):
    """Select only relevant compatibility combinations for path-scoped runs."""
    mods = list(mods)
    all_combinations = covering_compat_combinations(mods)
    paths = list(changed_paths)
    if not paths:
        return all_combinations
    create_paths = any(path.startswith('modules/create/') for path in paths)
    iris_paths = any(
        path.startswith('modules/iris-compat/')
        or path.startswith('modules/modelling/src/main/java/cn/kycraft/lattice/rendering/models/mc/compat/iris/')
        for path in paths)
    if create_paths == iris_paths:
        return all_combinations
    required_mod = 'create' if create_paths else 'iris'
    selected = []
    for combination in all_combinations:
        if combination == 'none':
            selected.append(combination)
            continue
        if required_mod in combination.split('-'):
            selected.append(combination)
    return selected

def compat_matrix(args):
    mods = [item.strip() for item in (getattr(args, 'mods', '') or 'create,iris').split(',') if item.strip()]
    paths = [item.strip() for item in (getattr(args, 'paths', '') or '').split(',') if item.strip()]
    combinations = (compat_combinations_for_paths(paths, mods) if paths
                    else covering_compat_combinations(mods))
    payload = {
        'schema': 1,
        'strategy': 'pairwise-covering-array',
        'mods': mods,
        'combination_source': 'path-selection' if paths else 'full-matrix',
        'paths': paths,
        'combinations': combinations,
        'matrix': json.dumps(combinations, separators=(',', ':')),
    }
    write_json(args.destination, payload)
    output('combinations', payload['matrix'])
    print(f'Client compatibility matrix: {combinations}')

def select_verification(event, payload=None, default_branch='', cwd=ROOT, git_runner=None):
    """Compute a conservative full/scoped/docs prediction for one event."""
    payload = payload or {}
    event = (event or payload.get('event_name') or '').strip()
    git_runner = git_runner or (lambda arguments: _git_command(arguments, cwd=cwd))
    default_branch = (default_branch or payload.get('default_branch') or '').strip()
    if event == 'pull_request':
        pull = payload.get('pull_request') or {}
        base = (payload.get('base_sha') or (pull.get('base') or {}).get('sha') or '')
        head = (payload.get('head_sha') or (pull.get('head') or {}).get('sha') or '')
        if not re.fullmatch(r'[0-9a-f]{40}', base) or set(base) == {'0'} \
                or not re.fullmatch(r'[0-9a-f]{40}', head) or set(head) == {'0'}:
            return _selector_fallback('zero-sha')
        code, merge_base = git_runner(['merge-base', base, head])
        merge_base = merge_base.decode('utf-8', 'replace').strip()
        if code != 0 or not re.fullmatch(r'[0-9a-f]{40}', merge_base) or set(merge_base) == {'0'}:
            return _selector_fallback('merge-base-unavailable')
        code, diff = git_runner(['diff', '--name-status', '-z', '--find-renames', merge_base, head])
        if code != 0:
            return _selector_fallback('diff-failed')
        try:
            paths = parse_name_status_z(diff)
        except ValueError:
            return _selector_fallback('diff-unparseable')
        return classify_changed_paths(paths)
    if event == 'push':
        ref = str(payload.get('ref') or '')
        before = str(payload.get('before') or '')
        after = str(payload.get('after') or '')
        if ref.startswith('refs/tags/'):
            return _selector_fallback('tag-push')
        if not ref.startswith('refs/heads/'):
            return _selector_fallback('non-branch-ref')
        if not re.fullmatch(r'[0-9a-f]{40}', before) or set(before) == {'0'} \
                or not re.fullmatch(r'[0-9a-f]{40}', after) or set(after) == {'0'}:
            return _selector_fallback('zero-sha-or-ref-create-delete')
        if not default_branch:
            return _selector_fallback('default-branch-unavailable')
        if ref == f'refs/heads/{default_branch}':
            return _selector_fallback('default-branch-push')
        code, _ = git_runner(['merge-base', '--is-ancestor', before, after])
        if code != 0:
            return _selector_fallback('non-ancestor-history-or-force-push')
        code, diff = git_runner(['diff', '--name-status', '-z', '--find-renames', before, after])
        if code != 0:
            return _selector_fallback('diff-failed')
        try:
            paths = parse_name_status_z(diff)
        except ValueError:
            return _selector_fallback('diff-unparseable')
        return classify_changed_paths(paths)
    return _selector_fallback(f'event:{event or "unknown"}')


def select(args):
    payload = {}
    event_path = getattr(args, 'event_path', '') or os.environ.get('GITHUB_EVENT_PATH', '')
    if event_path and Path(event_path).is_file():
        try:
            payload = json.loads(Path(event_path).read_text(encoding='utf-8'))
            if not isinstance(payload, dict):
                payload = {}
        except (ValueError, OSError):
            payload = {}
    event = getattr(args, 'event', '') or os.environ.get('GITHUB_EVENT_NAME', '')
    default_branch = getattr(args, 'default_branch', '') or os.environ.get('LATTICE_DEFAULT_BRANCH', '')
    if getattr(args, 'base', ''):
        payload['base_sha'] = args.base
    if getattr(args, 'head', ''):
        payload['head_sha'] = args.head
    result = select_verification(event, payload, default_branch, ROOT)
    result['shadow'] = True
    write_json(args.destination, result)
    summary = (f"Selective verification shadow: mode={result['mode']} "
               f"triggers={','.join(result['triggers'])} "
               f"tasks={len(result['scoped']['tasks'])}")
    print(summary)
    step_summary = os.environ.get('GITHUB_STEP_SUMMARY')
    if step_summary:
        with open(step_summary, 'a', encoding='utf-8') as stream:
            stream.write(f'- {summary}\n')
    return result


def source_repository():
    value = os.environ.get('GITHUB_REPOSITORY', DEFAULT_SOURCE_REPOSITORY)
    if not isinstance(value, str):
        raise ValueError('Invalid source repository')
    value = value.strip().lower()
    if not re.fullmatch(r'[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+', value):
        raise ValueError('Invalid source repository')
    if value in RETIRED_SOURCE_REPOSITORIES:
        raise ValueError('Retired source repository alias is not accepted')
    return value


def repository_cache_code():
    """Stable cache namespace for the current repository; retired aliases are rejected."""
    return bytes_digest(source_repository().encode('ascii'))


def source_run_url():
    server = os.environ.get('GITHUB_SERVER_URL', 'https://github.com').rstrip('/')
    run_id = os.environ.get('GITHUB_RUN_ID', '0')
    if not re.fullmatch(r'[0-9]+', run_id):
        raise ValueError('Invalid workflow run id')
    return f'{server}/{source_repository()}/actions/runs/{run_id}'


def artifact_provenance():
    return {'artifact_run_id': os.environ.get('GITHUB_RUN_ID', '0'),
            'artifact_run_attempt': int(os.environ.get('GITHUB_RUN_ATTEMPT', '1'))}


def artifact_attempt(record, path, prefix):
    """The artifact's current-run attempt is distinct from cached source provenance."""
    run_id = record.get('artifact_run_id')
    attempt = record.get('artifact_run_attempt')
    for parent in Path(path).parents:
        match = re.fullmatch(re.escape(prefix) + r'-([0-9]+)-([1-9][0-9]*)-.+', parent.name)
        if match:
            if run_id is not None and str(run_id) != match[1]:
                raise ValueError('Artifact run metadata differs from its name')
            if attempt is not None and attempt != int(match[2]):
                raise ValueError('Artifact attempt metadata differs from its name')
            run_id, attempt = match[1], int(match[2])
            break
    if run_id is not None and os.environ.get('GITHUB_RUN_ID') and str(run_id) != os.environ['GITHUB_RUN_ID']:
        raise ValueError('Artifact belongs to another workflow run')
    attempt = 1 if attempt is None else attempt
    if type(attempt) is not int or attempt < 1:
        raise ValueError('Invalid artifact attempt')
    if os.environ.get('GITHUB_RUN_ATTEMPT') and attempt > int(os.environ['GITHUB_RUN_ATTEMPT']):
        raise ValueError('Artifact belongs to a future attempt')
    return attempt, run_id


def trusted_workflow_enabled(trusted, channel=None):
    if isinstance(trusted, str):
        trusted = trusted.strip().lower() in ('1', 'true', 'yes', 'on')
    if not trusted:
        return False
    if channel is not None and channel not in REUSABLE_CHANNELS:
        return False
    if os.environ.get('GITHUB_EVENT_NAME') == 'pull_request':
        return False
    return True


def checksum_sidecar(path):
    return str(path).endswith(CHECKSUM_SUFFIXES)


def write_json(path, value):
    path = Path(path)
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(value, sort_keys=True, indent=2) + '\n', encoding='utf-8')


def output(name, value):
    if '\n' in str(value) or '\r' in str(value):
        raise ValueError('Invalid workflow output')
    if os.environ.get('GITHUB_OUTPUT'):
        with open(os.environ['GITHUB_OUTPUT'], 'a', encoding='utf-8') as stream:
            stream.write(f'{name}={value}\n')


GRADLE_ATTEMPTS = 3
GRADLE_RETRY_DELAY_SECONDS = 5
TRANSIENT_DOWNLOAD_MARKERS = (
    'status code 429',
    'too many requests',
    'status code 502',
    'status code 503',
    'status code 504',
    'connection reset',
    'connection timed out',
    'connect timed out',
    'read timed out',
    'tls handshake timeout',
    'temporary failure in name resolution',
)
TRANSIENT_DOWNLOAD_PREFIXES = ('could not get', 'could not download', 'could not resolve')
NETWORK_MARKERS = ('timed out', 'sockettimeoutexception', 'connection reset', 'connection refused',
                   'network is unreachable', 'too many requests')


def is_transient_download_error(output):
    text = output.lower()
    # Ignore normal task output, including failed tests that quote network errors.
    if 'failure: build failed with an exception.' in text:
        text = text.split('failure: build failed with an exception.', 1)[1]
        text = text.split('* try:', 1)[0]
    if re.search(r'there were failing tests|compilation failed|assertionerror', text):
        return False
    return (any(prefix in text for prefix in TRANSIENT_DOWNLOAD_PREFIXES) and
            (any(marker in text for marker in TRANSIENT_DOWNLOAD_MARKERS + NETWORK_MARKERS) or
             re.search(r'status code (?:429|5[0-9]{2})\b', text) is not None))


def _execute(command, cwd=ROOT, timeout=None):
    process = subprocess.Popen([str(a) for a in command], cwd=cwd, stdout=subprocess.PIPE,
                               stderr=subprocess.STDOUT, text=True, bufsize=1,
                               encoding='utf-8', errors='replace')
    lines = []

    def pump():
        for line in process.stdout:
            lines.append(line)
            sys.stdout.write(line)
            sys.stdout.flush()

    reader = threading.Thread(target=pump, daemon=True)
    reader.start()
    try:
        code = process.wait(timeout=timeout)
    except subprocess.TimeoutExpired:
        process.kill()
        process.wait()
        reader.join()
        raise
    reader.join()
    return code, ''.join(lines)


def run(args, cwd=ROOT, timeout=None):
    command = [str(a) for a in args]
    for attempt in range(1, GRADLE_ATTEMPTS + 1):
        code, output = _execute(command, cwd, timeout)
        if code == 0:
            return
        failure = subprocess.CalledProcessError(code, command)
        if attempt >= GRADLE_ATTEMPTS or not is_transient_download_error(output):
            raise failure
        delay = GRADLE_RETRY_DELAY_SECONDS * attempt
        print(f'Transient dependency download failure (attempt {attempt}/{GRADLE_ATTEMPTS}); '
              f'retrying in {delay}s', flush=True)
        time.sleep(delay)


def gradle(args, cwd=ROOT, timeout=None, workers=2):
    launcher = ROOT / ('gradlew.bat' if os.name == 'nt' else 'gradlew')
    if os.name != 'nt':
        launcher.chmod(launcher.stat().st_mode | 0o100)
    command = [launcher, *args, '--console=plain', f'--max-workers={workers}',
               '-PlatticeCiDisableTaskCache=true']
    if os.name == 'nt':
        command = ['cmd.exe', '/d', '/c', *command]
    run(command, cwd, timeout)


def _tree_hashes(base, include):
    base = Path(base)
    result = {}
    if not base.is_dir():
        raise ValueError(f'Fingerprint input directory is missing: {base}')
    for path in sorted(base.rglob('*')):
        if not path.is_file():
            continue
        relative = path.relative_to(base).as_posix()
        if include(relative):
            result[relative] = normalized_text_digest(path)
    return result


def probe_fingerprint(root=None):
    root = ROOT if root is None else Path(root)
    base = root / '.github/ci/fixtures/native'
    entries = _tree_hashes(base, lambda relative: relative.split('/', 1)[0] not in
                           {'build', '.gradle', 'run', '.git'})
    if not entries:
        raise ValueError('Native probe fixture is empty or missing')
    payload = json.dumps(entries, sort_keys=True, separators=(',', ':'))
    return bytes_digest(payload.encode('utf-8'))


def native_input_hash(platform, root=None):
    if platform not in PLATFORMS:
        raise ValueError('Unsupported platform')
    root = ROOT if root is None else Path(root)
    base = root / 'modules/modelling/src/main/native'
    entries = {}
    for relative in ['lattice_box3d_jni.c']:
        path = base / relative
        if not path.is_file():
            raise ValueError(f'Native input file is missing: {relative}')
        entries[relative] = normalized_text_digest(path)
    for cmake in sorted(base.rglob('CMakeLists.txt')):
        relative = cmake.relative_to(base).as_posix()
        if relative == 'CMakeLists.txt' or relative.startswith('box3d/'):
            entries[relative] = normalized_text_digest(cmake)
    for subdirectory in ('box3d/src', 'box3d/include'):
        folder = base / subdirectory
        if folder.is_dir():
            for path in sorted(folder.rglob('*')):
                if path.is_file() and path.suffix.lower() in {'.c', '.h', '.inl', '.in'}:
                    relative = path.relative_to(base).as_posix()
                    entries[relative] = normalized_text_digest(path)
    # Hash the actual Gradle implementation and arguments, not a second copy.
    build_script = (root / 'modules/modelling/build.gradle').read_bytes().replace(b'\r\n', b'\n')
    for section in ('CLASSIFIER', 'BUILD'):
        start = f'// BEGIN LATTICE NATIVE {section}\n'.encode()
        end = f'// END LATTICE NATIVE {section}\n'.encode()
        if build_script.count(start) != 1 or build_script.count(end) != 1:
            raise ValueError(f'Native Gradle fingerprint section is missing or ambiguous: {section}')
        if build_script.index(end) < build_script.index(start):
            raise ValueError(f'Native Gradle fingerprint section is reversed: {section}')
        body = build_script.split(start, 1)[1].split(end, 1)[0]
        entries[f'@gradle/{section.lower()}'] = bytes_digest(body)
    config = {
        'schema': NATIVE_INPUT_SCHEMA,
        'platform': platform,
        'native_classifier': platform,
    }
    payload = json.dumps({'config': config, 'files': entries}, sort_keys=True, separators=(',', ':'))
    return bytes_digest(payload.encode('utf-8'))


# GitHub Actions caches are OS-scoped unless enableCrossOsArchive is set. The
# Windows native/evidence caches are saved on Windows and restored on ubuntu,
# so they use cross-OS archive mode and a bumped key version to avoid reading
# legacy OS-scoped entries. Linux and macOS keep their existing v1 keys.
# Both key families include the current repository's cache code (a full SHA-256
# of the normalized repository slug) so entries created under the retired
# repository alias can never occupy or satisfy the current namespace.
CROSS_OS_CACHE_PLATFORMS = frozenset({'windows-x86_64'})


def cache_key_version(platform):
    if platform not in PLATFORMS:
        raise ValueError('Unsupported platform')
    return 'v2' if platform in CROSS_OS_CACHE_PLATFORMS else 'v1'


def native_cache_key(platform, fingerprint=None):
    if platform not in PLATFORMS:
        raise ValueError('Unsupported platform')
    fingerprint = native_input_hash(platform) if fingerprint is None else fingerprint
    return f'lattice-native-{platform}-{cache_key_version(platform)}-{repository_cache_code()}-{fingerprint}'


def evidence_cache_key(platform, fingerprint):
    if platform not in PLATFORMS:
        raise ValueError('Unsupported platform')
    return f'lattice-evidence-{platform}-{cache_key_version(platform)}-{repository_cache_code()}-{fingerprint}'


def jar_entry_bytes(path, name):
    with ZipFile(path) as jar:
        names = set(jar.namelist())
        if name not in names:
            raise ValueError(f'JAR entry is missing: {name}')
        return jar.read(name)


def jar_native_sha256(jar_path, platform):
    if platform not in PLATFORMS:
        raise ValueError('Unsupported platform')
    return bytes_digest(jar_entry_bytes(jar_path, f'native/{platform}/{PLATFORMS[platform]}'))


def evidence_fingerprint(platform, bundle_jar, root=None):
    if platform not in PLATFORMS:
        raise ValueError('Unsupported platform')
    root = ROOT if root is None else Path(root)
    library_entry = f'native/{platform}/{PLATFORMS[platform]}'
    with ZipFile(bundle_jar) as jar:
        names = set(jar.namelist())
        if library_entry not in names:
            raise ValueError(f'Native library is missing from the aggregate JAR: {library_entry}')
        library_hash = bytes_digest(jar.read(library_entry))
        binding = {}
        for class_name in EVIDENCE_BINDING_CLASSES:
            if class_name not in names:
                raise ValueError(f'JNI binding class is missing from the aggregate JAR: {class_name}')
            binding[class_name] = bytes_digest(jar.read(class_name))
    payload = {
        'schema': VERIFICATION_SCHEMA,
        'verification_version': VERIFICATION_VERSION,
        'platform': platform,
        'native_library': {'path': library_entry, 'sha256': library_hash},
        'binding_classes': binding,
        'probe': probe_fingerprint(root),
    }
    encoded = json.dumps(payload, sort_keys=True, separators=(',', ':')).encode('utf-8')
    return bytes_digest(encoded)


def parse_hits(value):
    hits = {}
    for item in (value or '').split(','):
        item = item.strip()
        if not item:
            continue
        if '=' not in item:
            raise ValueError(f'Invalid cache hit declaration: {item}')
        key, flag = item.split('=', 1)
        hits[key.strip()] = flag.strip().lower() == 'true'
    return hits


def validate_source_provenance(record, now=None):
    if record.get('source_trusted') is not True:
        raise ValueError('Evidence was not produced by a trusted run')
    if record.get('source_event') not in TRUSTED_EVIDENCE_EVENTS:
        raise ValueError('Evidence was produced by an untrusted event')
    repository = record.get('source_repository')
    if repository != source_repository():
        raise ValueError('Evidence source repository does not match the current repository')
    commit = record.get('source_commit')
    if not isinstance(commit, str) or not re.fullmatch(r'[0-9a-f]{40}', commit):
        raise ValueError('Evidence source commit is invalid')
    server = os.environ.get('GITHUB_SERVER_URL', 'https://github.com').rstrip('/')
    prefix = f'{server}/{repository}/actions/runs/'
    run_url = record.get('source_run_url')
    if not isinstance(run_url, str) or not re.fullmatch(re.escape(prefix) + r'[0-9]+', run_url):
        raise ValueError('Evidence source run link is invalid or untrusted')
    verified = parse_timestamp(record.get('verified_at'))
    now = utc_now() if now is None else now
    age = (now - verified).total_seconds()
    if age < -300:
        raise ValueError('Evidence timestamp is in the future')
    if age > EVIDENCE_TTL_SECONDS:
        raise ValueError('Evidence is older than the 30-day TTL')
    return age


def validate_native_source(record):
    if record.get('source_trusted') is not True:
        raise ValueError('Native artifact was not produced by a trusted run')
    if record.get('source_event') not in TRUSTED_EVIDENCE_EVENTS:
        raise ValueError('Native artifact was produced by an untrusted event')
    if record.get('source_repository') != source_repository():
        raise ValueError('Native artifact source repository does not match the current repository')
    commit = record.get('source_commit')
    if not isinstance(commit, str) or not re.fullmatch(r'[0-9a-f]{40}', commit):
        raise ValueError('Native artifact source commit is invalid')
    server = os.environ.get('GITHUB_SERVER_URL', 'https://github.com').rstrip('/')
    prefix = f'{server}/{record.get("source_repository")}/actions/runs/'
    if not isinstance(record.get('source_run_url'), str) or not re.fullmatch(
            re.escape(prefix) + r'[0-9]+', record['source_run_url']):
        raise ValueError('Native artifact source run link is invalid or untrusted')
    parse_timestamp(record.get('verified_at'))


def validate_native_binary(platform, data):
    """Static check on ubuntu: no decoding/execution, only header magic, arch and JNI symbol."""
    if not data:
        raise ValueError('Native library is empty')
    expected_symbol = (JNI_SYMBOL_PREFIX + 'createWorld').encode('ascii')
    if expected_symbol not in data:
        raise ValueError('Native library is missing the expected JNI export symbol')
    if platform == 'linux-x86_64':
        if len(data) < 64 or data[:4] != b'\x7fELF':
            raise ValueError('Linux library is not an ELF object')
        if data[4] != 2 or data[5] != 1:
            raise ValueError('Linux library is not a 64-bit little-endian ELF')
        if struct.unpack_from('<H', data, 18)[0] != 62:
            raise ValueError('Linux library architecture is not x86_64')
    elif platform == 'macos-aarch64':
        if len(data) < 32:
            raise ValueError('macOS library is truncated')
        if struct.unpack_from('<I', data, 0)[0] != 0xfeedfacf:
            raise ValueError('macOS library is not a 64-bit Mach-O object')
        if struct.unpack_from('<I', data, 4)[0] != 0x0100000c:
            raise ValueError('macOS library architecture is not arm64')
    elif platform == 'windows-x86_64':
        if len(data) < 64 or data[:2] != b'MZ':
            raise ValueError('Windows library is not a PE object')
        pe_offset = struct.unpack_from('<I', data, 0x3c)[0]
        if pe_offset + 6 > len(data) or data[pe_offset:pe_offset + 4] != b'PE\0\0':
            raise ValueError('Windows library lacks a valid PE header')
        if struct.unpack_from('<H', data, pe_offset + 4)[0] != 0x8664:
            raise ValueError('Windows library architecture is not x86_64')
    else:
        raise ValueError('Unsupported platform')


def validate_reused_evidence(report, platform, bundle_jar, now=None):
    if platform not in PLATFORMS:
        raise ValueError('Unsupported platform')
    if report.get('check') != f'native:{platform}' or report.get('mode') != 'reused':
        raise ValueError('Reused evidence has an invalid check or mode')
    if report.get('success') is not True:
        raise ValueError('Reused evidence is not marked successful')
    if report.get('schema') != VERIFICATION_SCHEMA:
        raise ValueError('Reused evidence schema mismatch')
    if report.get('verification_version') != VERIFICATION_VERSION:
        raise ValueError('Reused evidence verification version mismatch')
    fingerprint = evidence_fingerprint(platform, bundle_jar)
    if report.get('fingerprint') != fingerprint:
        raise ValueError('Reused evidence fingerprint does not match the current aggregate JAR')
    library_entry = f'native/{platform}/{PLATFORMS[platform]}'
    data = jar_entry_bytes(bundle_jar, library_entry)
    if report.get('library_sha256') != bytes_digest(data):
        raise ValueError('Reused evidence library hash does not match the current aggregate JAR')
    validate_native_binary(platform, data)
    age = validate_source_provenance(report, now)
    return fingerprint, age


def read_plan(path):
    plan = json.loads(Path(path).read_text())
    if (plan['channel'] not in REPOSITORIES or
            plan['repository'] != REPOSITORIES[plan['channel']] or
            not re.fullmatch(r'[0-9a-f]{40}', plan['source_sha']) or
            not re.fullmatch(r'[A-Za-z0-9][A-Za-z0-9._-]*', plan['version']) or
            not re.fullmatch(r'[A-Za-z0-9][A-Za-z0-9._-]*', plan['build_id']) or
            not re.fullmatch(r'0|[1-9][0-9]*', plan['serial'])):
        raise ValueError('Invalid publication plan')
    if plan['channel'] in REUSABLE_CHANNELS:
        match = NIGHTLY_VERSION_RE.fullmatch(plan['version'])
        if match is None:
            raise ValueError('Nightly/internal publication version must include the UTC build date and short source SHA')
        nightly_date = validate_build_date(plan.get('nightly_date'))
        if match.group(1) != nightly_date or match.group(2) != plan['source_sha'][:12]:
            raise ValueError('Nightly/internal publication version date or source SHA mismatch')
    head = subprocess.check_output(['git', 'rev-parse', 'HEAD'], cwd=ROOT, text=True).strip()
    if head != plan['source_sha']:
        raise ValueError('Workflow implementation and plan must use the same commit')
    return plan


def properties(plan):
    result = [f'-Pchannel={plan["channel"]}', f'-PlatticeSerial={plan["serial"]}',
              f'-PlatticeBuildId={plan["build_id"]}', f'-PlatticeSourceSha={plan["source_sha"]}']
    if plan['channel'] in REUSABLE_CHANNELS:
        result.append(f'-PlatticeNightlyDate={validate_build_date(plan.get("nightly_date"))}')
    return result


def prepare(args):
    sha = subprocess.check_output(['git', 'rev-parse', 'HEAD'], cwd=ROOT, text=True).strip()
    build_id = sha  # Fixed Maven files must be identical on another run/attempt.
    nightly_date = utc_now().strftime('%Y%m%d')
    draft = {'channel': args.channel, 'serial': args.serial, 'build_id': build_id,
             'source_sha': sha, 'nightly_date': nightly_date}
    if args.channel not in REPOSITORIES or not re.fullmatch(r'0|[1-9][0-9]*', args.serial):
        raise ValueError('Invalid channel or serial')
    target = Path(args.destination).resolve()
    target.mkdir(parents=True, exist_ok=True)
    gradle(['ciPublicationPlan', *properties(draft), f'-PlatticeCiPlanFile={target / "gradle-plan.json"}'])
    plan = json.loads((target / 'gradle-plan.json').read_text())
    if args.channel in REUSABLE_CHANNELS:
        match = NIGHTLY_VERSION_RE.fullmatch(plan.get('version', ''))
        if match is None or match.group(1) != nightly_date or match.group(2) != sha[:12]:
            raise ValueError('Nightly/internal version must include the UTC build date and short source SHA')
        if plan.get('nightly_date') != nightly_date:
            raise ValueError('Gradle publication plan UTC build date does not match the prepared date')
    plan.update(source_sha=sha, serial=args.serial, build_id=build_id,
                nightly_date=nightly_date, platforms=list(PLATFORMS), schema=1)
    write_json(target / 'plan.json', plan)
    (target / 'gradle-plan.json').unlink()
    output('version', plan['version'])
    output('repository', plan['repository'])
    print(f'Publication plan: {plan["version"]}, {plan["repository"]}, {sha}')


def build(args):
    plan = read_plan(args.plan)
    part = getattr(args, 'part', 'all')
    destination = Path(args.destination).resolve()
    url_property = f'latticeMaven{plan["repository"].capitalize()}Url'
    common = [*properties(plan), '-PlatticeCiTestHeap=2g']
    if part == 'all':
        tasks = ['build', 'renderingReleaseCheck', 'publishLatticeChannel']
        extra = [f'-P{url_property}={destination.as_uri()}']
    elif part == 'main':
        tasks = ['ciBuildMain']
        extra = [f'-P{url_property}={destination.as_uri()}']
    elif part == 'external':
        tasks = ['ciBuildExternal']
        extra = []
    elif part == 'plugin-test':
        tasks = [':gradle-plugin:test']
        extra = []
    else:
        raise ValueError(f'Unsupported build part: {part}')
    if part in ('all', 'main'):
        destination.mkdir(parents=True, exist_ok=True)
    gradle([*tasks, *common, *extra], workers=1)


def native(args):
    plan = read_plan(args.plan)
    if args.platform not in PLATFORMS:
        raise ValueError('Unsupported platform')
    run(['cmake', '--version'])  # A skipped native Gradle task is not success.
    gradle([':modules:modelling:buildBox3D', *properties(plan)])
    source = ROOT / 'modules/modelling/build/native/box3d/resources/native' / args.platform / PLATFORMS[args.platform]
    if not source.is_file() or source.stat().st_size == 0:
        raise ValueError('Expected platform library missing')
    target = Path(args.destination) / 'native' / args.platform / source.name
    target.parent.mkdir(parents=True, exist_ok=True)
    shutil.copy2(source, target)
    fingerprint = native_input_hash(args.platform)
    write_json(Path(args.destination) / 'native-manifest.json', {
        'schema': NATIVE_MANIFEST_SCHEMA, 'source_sha': plan['source_sha'],
        'version': plan['version'], 'platform': args.platform, 'sha256': digest(target),
        'native_input_hash': fingerprint, 'fingerprint': fingerprint, 'reused': False,
        'source_commit': plan['source_sha'], 'source_run_url': source_run_url(),
        'source_repository': source_repository(),
        'source_event': os.environ.get('GITHUB_EVENT_NAME', 'workflow_dispatch'),
        'source_trusted': env_flag('TRUSTED'), 'verified_at': utc_timestamp(),
        **artifact_provenance(),
    })
    print(f'Built native library: {args.platform}, {fingerprint}')


def native_keys(args):
    result = {}
    for platform in PLATFORMS:
        fingerprint = native_input_hash(platform)
        key = native_cache_key(platform, fingerprint)
        result[platform] = {'native_input_hash': fingerprint, 'key': key}
        output(f'key_{platform.replace("-", "_")}', key)
    write_json(args.destination, {'schema': NATIVE_MANIFEST_SCHEMA, 'natives': result})
    print('Native cache keys computed')


def native_key(args):
    if args.platform not in PLATFORMS:
        raise ValueError('Unsupported platform')
    fingerprint = native_input_hash(args.platform)
    key = native_cache_key(args.platform, fingerprint)
    output('hash', fingerprint)
    output('key', key)
    print(key)


def restore_native_platform(platform, folder, destination):
    folder = Path(folder)
    expected = native_input_hash(platform)
    manifest_path = folder / 'native-manifest.json'
    if not manifest_path.is_file():
        raise ValueError('Cached native manifest is missing')
    manifest = json.loads(manifest_path.read_text())
    if manifest.get('schema') != NATIVE_MANIFEST_SCHEMA:
        raise ValueError('Cached native manifest schema mismatch')
    if manifest.get('platform') != platform:
        raise ValueError('Cached native platform mismatch')
    if manifest.get('native_input_hash') != expected:
        raise ValueError('Cached native fingerprint does not match current inputs')
    if 'fingerprint' in manifest and manifest['fingerprint'] != expected:
        raise ValueError('Cached native fingerprint alias does not match current inputs')
    validate_native_source(manifest)
    source = folder / 'native' / platform / PLATFORMS[platform]
    if not source.is_file() or source.stat().st_size == 0:
        raise ValueError('Cached native library is missing or empty')
    if digest(source) != manifest.get('sha256'):
        raise ValueError('Cached native library checksum mismatch')
    target_root = Path(destination) / platform
    target = target_root / 'native' / platform / source.name
    target.parent.mkdir(parents=True, exist_ok=True)
    shutil.copy2(source, target)
    restored = dict(manifest)
    restored.update(reused=True, native_input_hash=expected, fingerprint=expected,
                    restored_at=utc_timestamp(), **artifact_provenance())
    write_json(target_root / 'native-manifest.json', restored)
    return restored


class GitHubApiUnavailable(Exception):
    pass


class _StripAuthOnCrossHostRedirect(HTTPRedirectHandler):
    def redirect_request(self, req, fp, code, msg, headers, newurl):
        new_request = super().redirect_request(req, fp, code, msg, headers, newurl)
        if new_request is not None:
            source, target = urlsplit(req.full_url), urlsplit(newurl)
            if (source.scheme, source.netloc) != (target.scheme, target.netloc):
                new_request.remove_header('Authorization')
        return new_request


def _github_request(path, token):
    base = os.environ.get('GITHUB_API_URL', 'https://api.github.com').rstrip('/')
    headers = {
        'Accept': 'application/vnd.github+json',
        'Authorization': f'Bearer {token}',
        'X-GitHub-Api-Version': '2022-11-28',
        'User-Agent': 'Lattice-CI',
    }
    return Request(base + path, headers=headers)


def github_api_json(path, token, timeout=30):
    opener = build_opener(_StripAuthOnCrossHostRedirect())
    try:
        with opener.open(_github_request(path, token), timeout=timeout) as response:
            data = response.read()
    except HTTPError as error:
        if github_api_retryable(error):
            raise GitHubApiUnavailable(f'GitHub API HTTP {error.code}') from error
        raise ValueError(f'GitHub API HTTP {error.code}') from error
    except (HTTPException, OSError) as error:
        raise GitHubApiUnavailable(f'GitHub API unavailable: {error}') from error
    try:
        value = json.loads(data.decode('utf-8'))
    except (UnicodeDecodeError, ValueError) as error:
        raise ValueError('GitHub API returned invalid JSON') from error
    if not isinstance(value, dict):
        raise ValueError('GitHub API response is not an object')
    return value


def github_api_retryable(error):
    return (error.code == 429 or 500 <= error.code <= 599 or
            error.code == 403 and (error.headers.get('Retry-After') is not None or
                                   error.headers.get('X-RateLimit-Remaining') == '0'))


def github_download_artifact(artifact_id, token, max_bytes=ARTIFACT_FALLBACK_MAX_BYTES, timeout=60):
    if not str(artifact_id).isdigit():
        raise ValueError('Invalid artifact id')
    artifact_id = int(artifact_id)
    if artifact_id <= 0:
        raise ValueError('Invalid artifact id')
    path = f'/repos/{source_repository()}/actions/artifacts/{artifact_id}/zip'
    opener = build_opener(_StripAuthOnCrossHostRedirect())
    try:
        with opener.open(_github_request(path, token), timeout=timeout) as response:
            chunks = []
            total = 0
            while True:
                chunk = response.read(65536)
                if not chunk:
                    break
                total += len(chunk)
                if total > max_bytes:
                    raise ValueError('Artifact archive exceeds download bound')
                chunks.append(chunk)
            return b''.join(chunks)
    except HTTPError as error:
        if github_api_retryable(error):
            raise GitHubApiUnavailable(f'GitHub artifact download HTTP {error.code}') from error
        raise ValueError(f'GitHub artifact download HTTP {error.code}') from error
    except (HTTPException, OSError) as error:
        raise GitHubApiUnavailable(f'GitHub artifact download unavailable: {error}') from error


def validate_trusted_nightly_run(run, repository, default_branch):
    if not isinstance(run, dict):
        raise ValueError('Workflow run is not an object')
    path = str(run.get('path') or '').split('@', 1)[0]
    if path != NIGHTLY_ENTRY_WORKFLOW:
        raise ValueError('Workflow run path is not the trusted nightly entry')
    if run.get('event') not in TRUSTED_EVIDENCE_EVENTS:
        raise ValueError('Workflow run event is not trusted')
    if run.get('status') != 'completed' or run.get('conclusion') != 'success':
        raise ValueError('Workflow run did not complete successfully')
    if run.get('head_branch') != default_branch:
        raise ValueError('Workflow run is not on the default branch')
    head_sha = run.get('head_sha')
    if not isinstance(head_sha, str) or not re.fullmatch(r'[0-9a-f]{40}', head_sha):
        raise ValueError('Workflow run head SHA is invalid')
    repository_ids = []
    for field in ('repository', 'head_repository'):
        value = run.get(field)
        name = value.get('full_name') if isinstance(value, dict) else None
        if not isinstance(name, str) or name.lower() != repository.lower():
            raise ValueError(f'Workflow run {field} differs from current repository')
        repository_id = value.get('id')
        if type(repository_id) is not int or repository_id <= 0:
            raise ValueError(f'Workflow run {field} id is invalid')
        repository_ids.append(repository_id)
    if repository_ids[0] != repository_ids[1]:
        raise ValueError('Workflow run head and base repositories differ')
    run_id = run.get('id')
    if type(run_id) is not int or run_id <= 0:
        raise ValueError('Workflow run id is invalid')
    attempt = run.get('run_attempt')
    if type(attempt) is not int or attempt < 1:
        raise ValueError('Workflow run attempt is invalid')
    return run_id, attempt, head_sha, repository_ids[0]


def github_api_list(path, key, token):
    # The workflows normally have fewer than 30 jobs and artifacts per attempt.
    # Read a second page for runs with many attempts, while bounding API work.
    result = []
    for page in (1, 2):
        listing = github_api_json(f'{path}?per_page=100&page={page}', token)
        entries = listing.get(key)
        if not isinstance(entries, list):
            raise ValueError(f'Workflow run {key} listing is malformed')
        result.extend(entries[:100])
        if len(entries) < 100 or listing.get('total_count') == len(result):
            break
    return result


def artifact_candidates(kind, platform, repository, default_branch, token, now=None):
    prefix = 'native' if kind == 'native' else 'jni-evidence'
    now = utc_now() if now is None else now
    runs_path = (f'/repos/{repository}/actions/workflows/build-nightly-lattice.yml/runs'
                 f'?branch={quote(default_branch, safe="")}&status=success&per_page={ARTIFACT_FALLBACK_RUN_LIMIT}')
    try:
        listing = github_api_json(runs_path, token)
    except (GitHubApiUnavailable, ValueError) as error:
        print(f'Artifact fallback run listing unavailable: {error}')
        return []
    runs = listing.get('workflow_runs')
    if not isinstance(runs, list):
        print('Artifact fallback run listing is malformed')
        return []
    candidates = []
    pattern = re.compile(re.escape(prefix) + r'-([0-9]+)-([1-9][0-9]*)-' + re.escape(platform))
    for run in runs[:ARTIFACT_FALLBACK_RUN_LIMIT]:
        try:
            run_id, run_attempt, head_sha, repository_id = validate_trusted_nightly_run(
                run, repository, default_branch)
            artifacts = github_api_list(f'/repos/{repository}/actions/runs/{run_id}/artifacts',
                                        'artifacts', token)
        except GitHubApiUnavailable as error:
            print(f'Artifact fallback API unavailable: {error}')
            return []
        except ValueError as error:
            print(f'Skipping untrusted workflow run candidate: {error}')
            continue
        for artifact in artifacts:
            try:
                if not isinstance(artifact, dict):
                    raise ValueError('Artifact entry is not an object')
                name = artifact.get('name')
                if not isinstance(name, str):
                    raise ValueError('Artifact name is missing')
                match = pattern.fullmatch(name)
                if match is None:
                    continue
                name_run, name_attempt = int(match.group(1)), int(match.group(2))
                if name_run != run_id:
                    raise ValueError('Artifact name run id differs from workflow run')
                if name_attempt > run_attempt:
                    raise ValueError('Artifact attempt is ahead of workflow run attempt')
                artifact_id = artifact.get('id')
                if type(artifact_id) is not int or artifact_id <= 0:
                    raise ValueError('Artifact id is invalid')
                if artifact.get('expired') is not False:
                    raise ValueError('Artifact is expired or expiry is unknown')
                expires_at = parse_timestamp(artifact.get('expires_at'))
                if expires_at <= now:
                    raise ValueError('Artifact expires_at has passed')
                size = artifact.get('size_in_bytes')
                if type(size) is not int or not 0 < size <= ARTIFACT_FALLBACK_MAX_BYTES:
                    raise ValueError('Artifact size is outside the accepted bound')
                provenance = artifact.get('workflow_run')
                if not isinstance(provenance, dict):
                    raise ValueError('Artifact workflow run provenance is missing')
                if provenance.get('id') != run_id:
                    raise ValueError('Artifact workflow run id mismatch')
                if provenance.get('head_sha') != head_sha:
                    raise ValueError('Artifact workflow head SHA mismatch')
                if provenance.get('head_branch') != default_branch:
                    raise ValueError('Artifact workflow head branch mismatch')
                if (provenance.get('repository_id') != repository_id or
                        provenance.get('head_repository_id') != repository_id):
                    raise ValueError('Artifact workflow repositories do not match the run')
                candidates.append((run_id, name_attempt, artifact_id, head_sha, run['event']))
            except (ValueError, TypeError, OverflowError) as error:
                print(f'Skipping invalid artifact candidate: {error}')
                continue
    candidates.sort(key=lambda item: (item[0], item[1], item[2]), reverse=True)
    return candidates


def validate_artifact_record(record, run_id, attempt, head_sha, event, reused):
    if (not isinstance(record, dict) or str(record.get('artifact_run_id')) != str(run_id) or
            type(record.get('artifact_run_attempt')) is not int or record['artifact_run_attempt'] != attempt):
        raise ValueError('Artifact record does not match the named run and attempt')
    if not reused and (record.get('source_sha') != head_sha or record.get('source_commit') != head_sha or
                       record.get('source_event') != event or
                       not str(record.get('source_run_url')).endswith(f'/actions/runs/{run_id}')):
        raise ValueError('Fresh artifact source does not match the producing workflow run')


def validate_artifact_producer(kind, platform, run_id, attempt, head_sha, token, reused):
    if kind == 'native':
        job = ('prepare / Prepare publication plan and restore cached natives (nightly, serial 1)' if reused else
               f'Build native Box3D matrix ({platform}) / Build native Box3D ({platform})')
    else:
        job = ('jni-cache / Restore cached JNI verification evidence and choose dynamic check matrix' if reused else
               f'Verify final JAR JNI matrix ({platform}) / Verify final JAR JNI ({platform})')
    path = f'/repos/{source_repository()}/actions/runs/{run_id}/attempts/{attempt}/jobs'
    for entry in github_api_list(path, 'jobs', token):
        if not isinstance(entry, dict):
            continue
        if (entry.get('name') == f'nightly / {job}' and entry.get('run_id') == run_id and
                entry.get('head_sha') == head_sha and
                entry.get('run_attempt') == attempt and entry.get('conclusion') == 'success'):
            return
    raise ValueError('Artifact producer job did not succeed in the named attempt')


def extract_artifact_zip(data, target):
    target = Path(target)
    target.mkdir(parents=True, exist_ok=True)
    try:
        with ZipFile(io.BytesIO(data)) as archive:
            infos = archive.infolist()
            if not infos or len(infos) > 50:
                raise ValueError('Artifact archive has an unexpected member count')
            total = 0
            files = set()
            for info in infos:
                if info.is_dir():
                    continue
                name = info.filename
                if not name or '\\' in name or name.startswith('/'):
                    raise ValueError('Artifact archive contains an unsafe path')
                relative = PurePosixPath(name)
                if '..' in relative.parts:
                    raise ValueError('Artifact archive contains a traversal path')
                if relative in files:
                    raise ValueError('Artifact archive contains a duplicate file')
                files.add(relative)
                total += info.file_size
                if total > ARTIFACT_FALLBACK_MAX_BYTES:
                    raise ValueError('Artifact extracted size exceeds the accepted bound')
                destination = target.joinpath(*relative.parts)
                destination.parent.mkdir(parents=True, exist_ok=True)
                destination.write_bytes(archive.read(info))
    except Exception as error:
        if isinstance(error, ValueError):
            raise
        raise ValueError(f'Artifact archive is corrupt or truncated: {error}') from error


def restore_native_from_artifact(platform, destination, token, default_branch, now=None):
    if not token or source_repository() != UPSTREAM_REPOSITORY.lower() or not default_branch:
        return None
    now = utc_now() if now is None else now
    try:
        candidates = artifact_candidates('native', platform, source_repository(),
                                         default_branch, token, now)
    except GitHubApiUnavailable as error:
        print(f'skip source native artifact lookup unavailable: {error}')
        return None
    for run_id, attempt, artifact_id, head_sha, event in candidates:
        try:
            data = github_download_artifact(artifact_id, token)
            with tempfile.TemporaryDirectory() as directory:
                root = Path(directory)
                extract_artifact_zip(data, root)
                record = json.loads((root / 'native-manifest.json').read_text(encoding='utf-8'))
                reused = isinstance(record, dict) and record.get('reused') is True
                validate_artifact_record(record, run_id, attempt, head_sha, event, reused)
                validate_artifact_producer('native', platform, run_id, attempt, head_sha, token, reused)
                restored = restore_native_platform(platform, root, destination)
            print(f'Restored native library from artifact {artifact_id} '
                  f'(run {run_id} attempt {attempt})')
            return restored
        except GitHubApiUnavailable as error:
            print(f'skip source native artifact lookup unavailable: {error}')
            return None
        except Exception as error:
            print(f'Ignoring invalid native artifact {artifact_id}: {error}')
            continue
    return None


def restore_evidence_from_artifact(platform, bundle_jar, token, default_branch, now=None):
    if not token or source_repository() != UPSTREAM_REPOSITORY.lower() or not default_branch:
        return None
    now = utc_now() if now is None else now
    try:
        candidates = artifact_candidates('evidence', platform, source_repository(),
                                         default_branch, token, now)
    except GitHubApiUnavailable as error:
        print(f'skip source evidence artifact lookup unavailable: {error}')
        return None
    for run_id, attempt, artifact_id, head_sha, event in candidates:
        try:
            data = github_download_artifact(artifact_id, token)
            with tempfile.TemporaryDirectory() as directory:
                root = Path(directory)
                extract_artifact_zip(data, root)
                generated = None
                for file in sorted(root.rglob('*.json')):
                    try:
                        cached = json.loads(file.read_text(encoding='utf-8'))
                        if not isinstance(cached, dict):
                            continue
                        if cached.get('check') != f'native:{platform}':
                            continue
                        reused = cached.get('mode') == 'reused'
                        validate_artifact_record(cached, run_id, attempt, head_sha, event, reused)
                        report = build_reused_evidence(platform, cached, bundle_jar, now)
                        validate_artifact_producer('evidence', platform, run_id, attempt, head_sha, token, reused)
                        generated = report
                        break
                    except (ValueError, OSError, KeyError) as error:
                        print(f'Ignoring invalid evidence member {file.name}: {error}')
                        continue
                if generated is None:
                    raise ValueError('Artifact does not contain valid evidence for platform')
            print(f'Restored evidence from artifact {artifact_id} '
                  f'(run {run_id} attempt {attempt})')
            return generated
        except GitHubApiUnavailable as error:
            print(f'skip source evidence artifact lookup unavailable: {error}')
            return None
        except Exception as error:
            print(f'Ignoring invalid evidence artifact {artifact_id}: {error}')
            continue
    return None


def native_restore(args):
    destination = Path(args.destination).resolve()
    destination.mkdir(parents=True, exist_ok=True)
    hits = parse_hits(args.hits)
    trusted = trusted_workflow_enabled(args.trusted)
    cache_root = Path(args.cache_root).resolve() if args.cache_root else None
    token = os.environ.get('GITHUB_TOKEN', '')
    default_branch = getattr(args, 'default_branch', '') or os.environ.get('LATTICE_DEFAULT_BRANCH', '')
    fallback_enabled = as_bool(getattr(args, 'artifact_fallback', True))
    missed = []
    counts = {'cache': 0, 'artifact': 0, 'rebuild': 0}
    sources = {}
    for platform in PLATFORMS:
        tag = platform.replace('-', '_')
        restored = None
        source = 'rebuild'
        if trusted and hits.get(platform):
            try:
                if cache_root is None:
                    raise ValueError('Native cache root is not configured')
                restored = restore_native_platform(platform, cache_root / platform, destination)
                source = 'cache'
            except Exception as error:
                print(f'Native cache miss for {platform}: {error}')
        if restored is None and trusted and fallback_enabled:
            restored = restore_native_from_artifact(platform, destination, token, default_branch)
            if restored is not None:
                source = 'artifact'
        if restored is not None:
            counts[source] += 1
            sources[platform] = source
            output(f'hit_{tag}', 'true')
        else:
            counts['rebuild'] += 1
            sources[platform] = 'rebuild'
            missed.append(platform)
            output(f'hit_{tag}', 'false')
    output('missed_platforms', json.dumps(missed))
    output('cache_count', str(counts['cache']))
    output('artifact_count', str(counts['artifact']))
    output('rebuild_count', str(counts['rebuild']))
    write_json(destination / 'missed-platforms.json', missed)
    write_json(destination / 'restore-summary.json', {
        'schema': 1, 'kind': 'native', 'counts': counts, 'sources': sources,
        'cache': counts['cache'], 'artifact': counts['artifact'], 'rebuild': counts['rebuild'],
        'missed_platforms': missed,
    })
    summary = (f"Native restore: cache={counts['cache']} artifact={counts['artifact']} "
               f"rebuild={counts['rebuild']} missed={missed}")
    print(summary)
    if os.environ.get('GITHUB_STEP_SUMMARY'):
        with open(os.environ['GITHUB_STEP_SUMMARY'], 'a', encoding='utf-8') as stream:
            stream.write(f'- {summary}\n')


def coordinate_path(group, artifact, version):
    return f'{group.replace(".", "/")}/{artifact}/{version}'


def library_path(plan):
    artifact = LIB_LATTICE_ARTIFACTS['library']
    return f'{coordinate_path("cn.kycraft.lattice", artifact, plan["version"])}/{artifact}-{plan["version"]}.jar'


def check_jar(path, plan):
    with ZipFile(path) as jar:
        names = jar.namelist()
        if len(names) != len(set(names)):
            raise ValueError('Duplicate JAR entries')
        required = ['cn/kycraft/lattice/Lattice.class', 'META-INF/neoforge.mods.toml',
                    'lattice.mixins.json', 'lattice_create.mixins.json',
                    'lattice_iris.mixins.json',
                    'cn/kycraft/lattice/rendering/effect/builtin/light/WorldLightRenderer.class',
                    'cn/kycraft/lattice/rendering/lighting/LightTiles.class',
                    'cn/kycraft/lattice/rendering/models/uml/backend/gpu/buf/tbo/TBOBuffer.class',
                    'assets/lattice/shaders/core/lighting/world_lights.fsh']
        required += [f'native/{p}/{name}' for p, name in PLATFORMS.items()]
        if any(name not in names for name in required):
            raise ValueError('Incomplete aggregate JAR')
        native_patterns = [r'native/linux-[^/]+/liblattice_box3d\.so',
                           r'native/macos-[^/]+/liblattice_box3d\.dylib',
                           r'native/windows-[^/]+/lattice_box3d\.dll']
        for pattern in native_patterns:
            if not any(re.fullmatch(pattern, name) for name in names):
                raise ValueError('Aggregate JAR is missing a platform native library')
        mods = tomllib.loads(jar.read('META-INF/neoforge.mods.toml').decode())['mods']
        main = [mod for mod in mods if mod['modId'] == 'lattice']
        if len(main) != 1 or main[0]['version'] != plan['version']:
            raise ValueError('Aggregate version differs from plan')


def select_native_artifacts(roots):
    selected = {}
    manifests = []
    for root in roots:
        root = Path(root)
        direct = root / 'native-manifest.json'
        if direct.is_file():
            manifests.append(direct)
        elif root.is_dir():
            manifests.extend(root.rglob('native-manifest.json'))
        else:
            raise ValueError(f'Native artifact root does not exist: {root}')
    for manifest_path in sorted(manifests):
        try:
            manifest = json.loads(manifest_path.read_text())
            if not isinstance(manifest, dict):
                raise ValueError('Native manifest must be a JSON object')
            platform = manifest['platform']
            if platform not in PLATFORMS or manifest.get('schema') != NATIVE_MANIFEST_SCHEMA:
                raise ValueError('Unexpected native platform or schema')
            attempt, _ = artifact_attempt(manifest, manifest_path, 'native')
            file = manifest_path.parent / 'native' / platform / PLATFORMS[platform]
            if (manifest.get('native_input_hash') != native_input_hash(platform) or
                    digest(file) != manifest.get('sha256')):
                raise ValueError('Native artifact does not match current native input or checksum')
            if manifest.get('reused'):
                validate_native_source(manifest)
        except (ValueError, KeyError, OSError) as error:
            print(f'Ignoring invalid native candidate {manifest_path}: {error}')
            continue
        previous = selected.get(platform)
        if previous is not None and previous[0] == attempt:
            raise ValueError('Duplicate native platform within one attempt')
        if previous is None or attempt > previous[0]:
            selected[platform] = (attempt, manifest, file)
    if set(selected) != set(PLATFORMS):
        raise ValueError('Missing native platform')
    return selected


def assemble(args):
    plan = read_plan(args.plan)
    selected = select_native_artifacts(args.natives)
    target = Path(args.destination).resolve()
    target.mkdir(parents=True, exist_ok=True)
    shutil.copytree(args.repository, target / 'maven', dirs_exist_ok=True)
    write_json(target / 'plan.json', plan)
    replacements = {}
    native_provenance = {}
    for platform, (attempt, manifest, file) in selected.items():
        native_provenance[platform] = {
            'sha256': manifest['sha256'],
            'native_input_hash': manifest['native_input_hash'],
            'artifact_run_attempt': attempt,
            'reused': bool(manifest.get('reused', False)),
            'source_run_url': manifest.get('source_run_url'),
            'source_commit': manifest.get('source_commit'),
            'verified_at': manifest.get('verified_at'),
            'source_sha': manifest.get('source_sha'),
            'version': manifest.get('version'),
        }
        replacements[platform] = file.read_bytes()
    jar_path = target / 'maven' / library_path(plan)
    temporary = jar_path.with_suffix('.assembling')
    native_entries = {f'native/{p}/{PLATFORMS[p]}': data for p, data in replacements.items()}
    with ZipFile(jar_path) as original, ZipFile(temporary, 'w') as merged:
        names = original.namelist()
        if len(names) != len(set(names)):
            raise ValueError('Duplicate base JAR entries')
        for name in sorted(set(names) | set(native_entries)):
            data = native_entries[name] if name in native_entries else original.read(name)
            entry = ZipInfo(name, date_time=(1980, 1, 1, 0, 0, 0))
            entry.create_system = 3
            entry.external_attr = ((0o40755 if name.endswith('/') else 0o100644) << 16)
            if name.endswith('/'):
                entry.external_attr |= 0x10
            entry.compress_type = ZIP_DEFLATED
            merged.writestr(entry, data, compresslevel=9)
    temporary.replace(jar_path)
    for algorithm in ('md5', 'sha1', 'sha256', 'sha512'):
        sidecar = Path(str(jar_path) + '.' + algorithm)
        if sidecar.exists() or algorithm == 'sha256':
            sidecar.write_text(hashlib.new(algorithm, jar_path.read_bytes()).hexdigest(), encoding='ascii')
    check_jar(jar_path, plan)
    version = plan['version']
    expected_poms = {f'{coordinate_path(g, a, version)}/{a}-{version}.pom' for g, a in COORDINATES}
    actual_poms = {p.relative_to(target / 'maven').as_posix() for p in (target / 'maven').rglob('*.pom')}
    if actual_poms != expected_poms:
        raise ValueError(f'Unexpected publication coordinates: {actual_poms ^ expected_poms}')
    for pom in actual_poms:
        root = ET.parse(target / 'maven' / pom).getroot()
        ns = {'m': 'http://maven.apache.org/POM/4.0.0'}
        if root.findtext('m:version', namespaces=ns) != version:
            raise ValueError('POM version does not match plan')
    download = target / 'downloads' / f'lattice-{version}-all.jar'
    download.parent.mkdir(parents=True, exist_ok=True)
    shutil.copy2(jar_path, download)
    Path(str(download) + '.sha256').write_text(f'{digest(download)}  {download.name}\n')
    files = {p.relative_to(target).as_posix(): {'size': p.stat().st_size, 'sha256': digest(p)}
             for p in target.rglob('*') if p.is_file() and p != target / 'manifest.json'}
    write_json(target / 'manifest.json', {'schema': 1, 'files': files, 'version': version,
                                        'source_sha': plan['source_sha'], 'library': 'maven/' + library_path(plan),
                                        'natives': native_provenance})
    output('bundle-sha256', digest(target / 'manifest.json'))
    print(f'Frozen distribution: {version}, {len(files)} files')


def verify_bundle(folder):
    folder = Path(folder).resolve()
    plan = read_plan(folder / 'plan.json')
    manifest = json.loads((folder / 'manifest.json').read_text())
    if manifest['version'] != plan['version'] or manifest['source_sha'] != plan['source_sha']:
        raise ValueError('Manifest plan mismatch')
    actual = {p.relative_to(folder).as_posix() for p in folder.rglob('*') if p.is_file()}
    if actual != set(manifest['files']) | {'manifest.json'}:
        raise ValueError('Unlisted or missing distribution files')
    for name, expected in manifest['files'].items():
        relative = PurePosixPath(name)
        if relative.is_absolute() or '..' in relative.parts or '\\' in name:
            raise ValueError('Unsafe distribution path')
        path = folder / name
        if path.is_symlink() or path.stat().st_size != expected['size'] or digest(path) != expected['sha256']:
            raise ValueError(f'Distribution checksum mismatch: {name}')
    check_jar(folder / manifest['library'], plan)
    return plan, manifest


def evidence(args, name, detail):
    plan, _ = verify_bundle(args.bundle)
    write_json(args.destination, {'check': name, 'detail': detail, 'success': True,
                                 'bundle_sha256': digest(Path(args.bundle) / 'manifest.json'),
                                 'source_sha': plan['source_sha'], 'version': plan['version']})


def evidence_keys(args):
    bundle = Path(args.bundle).resolve()
    _, manifest = verify_bundle(bundle)
    bundle_jar = bundle / manifest['library']
    result = {}
    for platform in PLATFORMS:
        fingerprint = evidence_fingerprint(platform, bundle_jar)
        key = evidence_cache_key(platform, fingerprint)
        result[platform] = {'fingerprint': fingerprint, 'key': key}
        output(f'key_{platform.replace("-", "_")}', key)
    write_json(args.destination, {'schema': VERIFICATION_SCHEMA,
                                  'verification_version': VERIFICATION_VERSION, 'evidence': result})
    print('Evidence cache keys computed')


def evidence_key(args):
    if args.platform not in PLATFORMS:
        raise ValueError('Unsupported platform')
    bundle = Path(args.bundle).resolve()
    _, manifest = verify_bundle(bundle)
    fingerprint = evidence_fingerprint(args.platform, bundle / manifest['library'])
    key = evidence_cache_key(args.platform, fingerprint)
    output('fingerprint', fingerprint)
    output('key', key)
    print(key)


def build_reused_evidence(platform, cached, bundle_jar, now=None):
    if cached.get('schema') != VERIFICATION_SCHEMA:
        raise ValueError('Cached evidence schema mismatch')
    if cached.get('verification_version') != VERIFICATION_VERSION:
        raise ValueError('Cached evidence verification version mismatch')
    if cached.get('check') != f'native:{platform}':
        raise ValueError('Cached evidence check mismatch')
    if cached.get('success') is not True:
        raise ValueError('Cached evidence is not successful')
    fingerprint = evidence_fingerprint(platform, bundle_jar)
    if cached.get('fingerprint') != fingerprint:
        raise ValueError('Cached evidence fingerprint does not match current aggregate JAR')
    library_entry = f'native/{platform}/{PLATFORMS[platform]}'
    library_sha = jar_native_sha256(bundle_jar, platform)
    if cached.get('library_sha256') != library_sha:
        raise ValueError('Cached evidence library hash does not match current aggregate JAR')
    age = validate_source_provenance(cached, now)
    return {
        'check': f'native:{platform}', 'mode': 'reused', 'success': True,
        'detail': 'JNI verification evidence reused within the 30-day TTL',
        'schema': VERIFICATION_SCHEMA, 'verification_version': VERIFICATION_VERSION,
        'fingerprint': fingerprint, 'library_sha256': library_sha,
        'source_run_url': cached['source_run_url'], 'source_commit': cached['source_commit'],
        'source_repository': cached['source_repository'], 'source_event': cached['source_event'],
        'source_trusted': True, 'verified_at': cached['verified_at'],
        'source_bundle_sha256': cached.get('source_bundle_sha256') if cached.get('mode') == 'reused'
        else cached.get('bundle_sha256'),
        **artifact_provenance(),
    }


def evidence_restore(args):
    bundle = Path(args.bundle).resolve()
    _, manifest = verify_bundle(bundle)
    bundle_jar = bundle / manifest['library']
    destination = Path(args.destination).resolve()
    destination.mkdir(parents=True, exist_ok=True)
    hits = parse_hits(args.hits)
    trusted = trusted_workflow_enabled(args.trusted)
    cache_root = Path(args.cache_root).resolve() if args.cache_root else None
    token = os.environ.get('GITHUB_TOKEN', '')
    default_branch = getattr(args, 'default_branch', '') or os.environ.get('LATTICE_DEFAULT_BRANCH', '')
    fallback_enabled = as_bool(getattr(args, 'artifact_fallback', True))
    now = utc_now()
    missed = []
    counts = {'cache': 0, 'artifact': 0, 'rebuild': 0}
    sources = {}
    for platform in PLATFORMS:
        tag = platform.replace('-', '_')
        generated = None
        source = 'rebuild'
        if trusted and hits.get(platform):
            try:
                if cache_root is None:
                    raise ValueError('Evidence cache root is not configured')
                cached_path = cache_root / platform / 'evidence.json'
                if not cached_path.is_file():
                    raise ValueError('Cached evidence file is missing')
                cached = json.loads(cached_path.read_text())
                generated = build_reused_evidence(platform, cached, bundle_jar, now)
                source = 'cache'
            except Exception as error:
                print(f'Evidence cache miss for {platform}: {error}')
        if generated is None and trusted and fallback_enabled:
            generated = restore_evidence_from_artifact(platform, bundle_jar, token,
                                                       default_branch, now)
            if generated is not None:
                source = 'artifact'
        if generated is not None:
            counts[source] += 1
            sources[platform] = source
            folder = destination / platform
            folder.mkdir(parents=True, exist_ok=True)
            write_json(folder / f'jni-evidence-{platform}.json', generated)
            output(f'hit_{tag}', 'true')
        else:
            counts['rebuild'] += 1
            sources[platform] = 'rebuild'
            missed.append(platform)
            output(f'hit_{tag}', 'false')
    output('missed_platforms', json.dumps(missed))
    output('cache_count', str(counts['cache']))
    output('artifact_count', str(counts['artifact']))
    output('rebuild_count', str(counts['rebuild']))
    write_json(destination / 'missed-platforms.json', missed)
    write_json(destination / 'restore-summary.json', {
        'schema': 1, 'kind': 'evidence', 'counts': counts, 'sources': sources,
        'cache': counts['cache'], 'artifact': counts['artifact'], 'rebuild': counts['rebuild'],
        'missed_platforms': missed,
    })
    summary = (f"Evidence restore: cache={counts['cache']} artifact={counts['artifact']} "
               f"rebuild={counts['rebuild']} missed={missed}")
    print(summary)
    if os.environ.get('GITHUB_STEP_SUMMARY'):
        with open(os.environ['GITHUB_STEP_SUMMARY'], 'a', encoding='utf-8') as stream:
            stream.write(f'- {summary}\n')


def consumer(args):
    plan, _ = verify_bundle(args.bundle)
    fixture = ROOT / '.github/ci/fixtures/consumer'
    gradle(['-p', fixture, 'clean', 'build', f'-PlatticeVersion={plan["version"]}',
            f'-PlatticeRepository={(Path(args.bundle).resolve() / "maven").as_uri()}'])
    jar = fixture / 'build/libs/ci-consumer.jar'
    with ZipFile(jar) as archive:
        required = ['assets/probe/lang/en_us.json', 'assets/probe/shaders/core/solid.vsh',
                    'assets/probe/shaders/core/solid.fsh', 'assets/probe/shaders/core/solid.json']
        if any(p not in archive.namelist() for p in required):
            raise ValueError('Consumer resource or shader generation missing')
    evidence(args, 'consumer', 'library, public inject, plugin markers, resources and shaders')


def native_check(args):
    if args.platform not in PLATFORMS:
        raise ValueError('Unsupported platform')
    plan, manifest = verify_bundle(args.bundle)
    bundle = Path(args.bundle).resolve()
    bundle_jar = bundle / manifest['library']
    gradle(['-p', ROOT / '.github/ci/fixtures/native', 'run',
            f'-PlibraryJar={bundle_jar}'])
    fingerprint = evidence_fingerprint(args.platform, bundle_jar)
    write_json(args.destination, {
        'check': f'native:{args.platform}', 'detail': 'JNI loaded from final JAR; world stepped and destroyed',
        'success': True, 'bundle_sha256': digest(bundle / 'manifest.json'),
        'source_sha': plan['source_sha'], 'version': plan['version'],
        'schema': VERIFICATION_SCHEMA, 'verification_version': VERIFICATION_VERSION,
        'fingerprint': fingerprint, 'library_sha256': jar_native_sha256(bundle_jar, args.platform),
        'verified_at': utc_timestamp(), 'source_commit': plan['source_sha'],
        'source_run_url': source_run_url(), 'source_repository': source_repository(),
        'source_event': os.environ.get('GITHUB_EVENT_NAME', 'workflow_dispatch'),
        'source_trusted': trusted_workflow_enabled(env_flag('TRUSTED')),
        **artifact_provenance(),
    })


def client_prepare(args):
    """Validate the frozen bundle and warm the fixture's Minecraft/asset artifacts offline of X11."""
    plan, manifest = verify_bundle(args.bundle)
    if args.compat not in CLIENT_PROBE_COMBINATIONS:
        raise ValueError('Unknown client combination')
    fixture = ROOT / '.github/ci/fixtures/client'
    gradle(['-p', fixture, 'createMinecraftArtifacts', 'downloadAssets',
            f'-Pcompat={args.compat}',
            f'-PlibraryJar={Path(args.bundle).resolve() / manifest["library"]}',
            f'-PsourceRoot={ROOT}'], timeout=1200)


def client_check(args):
    plan, manifest = verify_bundle(args.bundle)
    if args.compat not in CLIENT_PROBE_COMBINATIONS:
        raise ValueError('Unknown client combination')
    fixture = ROOT / '.github/ci/fixtures/client'
    result = fixture / 'run/result.json'
    if result.exists():
        result.unlink()
    gradle(['-p', fixture, 'runClient', f'-Pcompat={args.compat}',
            f'-PlibraryJar={Path(args.bundle).resolve() / manifest["library"]}',
            f'-PsourceRoot={ROOT}'], timeout=1200)
    report = json.loads(result.read_text())
    if not report.get('success') or report['compat'] != args.compat:
        raise ValueError('Client did not produce a successful startup probe')
    print(f'Client startup verified: {args.compat}')


def native_evidence_receipt(report, platform, bundle_jar, plan, bundle_digest, now, file):
    attempt, run_id = artifact_attempt(report, file, 'jni-evidence')
    if report.get('success') is not True:
        raise ValueError('Verification evidence is not successful')
    if report.get('mode') == 'reused':
        fingerprint, age = validate_reused_evidence(report, platform, bundle_jar, now)
        mode = 'reused'
    else:
        if report.get('source_sha') != plan['source_sha'] or report.get('version') != plan['version']:
            raise ValueError('Verification evidence does not match frozen distribution')
        if report.get('bundle_sha256') != bundle_digest:
            # A reassembled manifest may have newer native provenance, although
            # the JNI inputs are unchanged. Reuse fresh proof only inside this
            # same run, from an earlier attempt, and revalidate the actual JAR.
            if (not run_id or run_id != os.environ.get('GITHUB_RUN_ID') or
                    attempt >= int(os.environ.get('GITHUB_RUN_ATTEMPT', '1')) or
                    report.get('schema') != VERIFICATION_SCHEMA or
                    report.get('verification_version') != VERIFICATION_VERSION or
                    report.get('fingerprint') != evidence_fingerprint(platform, bundle_jar) or
                    report.get('library_sha256') != jar_native_sha256(bundle_jar, platform)):
                raise ValueError('Previous-attempt JNI evidence does not match current inputs')
        fingerprint, age, mode = report.get('fingerprint'), 0, 'fresh'
    return attempt, {
        'mode': mode, 'artifact_run_attempt': attempt,
        'source_run_url': report.get('source_run_url'),
        'source_commit': report.get('source_commit') or plan['source_sha'],
        'fingerprint': fingerprint, 'age_seconds': int(age),
        'verified_at': report.get('verified_at'),
    }


def gate(args):
    plan, manifest = verify_bundle(args.bundle)
    bundle = Path(args.bundle).resolve()
    bundle_digest = digest(bundle / 'manifest.json')
    client_combinations = [value.strip() for value in args.client_combinations.split(',') if value.strip()]
    if (len(client_combinations) != len(CLIENT_COMBINATIONS) or
            len(set(client_combinations)) != len(client_combinations) or
            set(client_combinations) != set(CLIENT_COMBINATIONS)):
        raise ValueError('Client verification matrix is incomplete or invalid')
    required = {'consumer'} | {f'native:{p}' for p in PLATFORMS}
    reports = {}
    native_receipts = {}
    native_attempts = {}
    now = utc_now()
    for file in sorted(Path(args.evidence).rglob('*.json')):
        jni_artifact = any(parent.name.startswith('jni-evidence-') for parent in file.parents)
        try:
            report = json.loads(file.read_text())
            if not isinstance(report, dict):
                raise ValueError('Evidence must be a JSON object')
        except (ValueError, OSError) as error:
            if not jni_artifact:
                raise
            print(f'Ignoring corrupt JNI candidate {file}: {error}')
            continue
        check = report.get('check')
        if check not in required:
            if jni_artifact:
                print(f'Ignoring unexpected JNI candidate {file}')
                continue
            raise ValueError('Unexpected verification evidence')
        if check.startswith('native:'):
            platform = check.split(':', 1)[1]
            try:
                attempt, receipt = native_evidence_receipt(
                    report, platform, bundle / manifest.get('library', ''), plan, bundle_digest, now, file)
            except (ValueError, KeyError, OSError) as error:
                print(f'Ignoring invalid JNI candidate {file}: {error}')
                continue
            previous = native_attempts.get(platform)
            if previous == attempt:
                raise ValueError('Duplicate JNI evidence within one attempt')
            if previous is not None and previous > attempt:
                continue
            native_attempts[platform] = attempt
            native_receipts[platform] = receipt
        else:
            if check in reports:
                raise ValueError('Duplicate verification evidence')
            if (report.get('success') is not True or report.get('mode') == 'reused' or
                    report.get('source_sha') != plan['source_sha'] or
                    report.get('version') != plan['version'] or
                    report.get('bundle_sha256') != bundle_digest):
                raise ValueError('Verification evidence does not match frozen distribution')
        reports[check] = report
    if set(reports) != required:
        raise ValueError(f'Incomplete verification: {required ^ set(reports)}')
    missing_receipts = set(PLATFORMS) - set(native_receipts)
    if missing_receipts:
        raise ValueError(f'Incomplete native verification receipts: {sorted(missing_receipts)}')
    checks = required | {f'client:{value}' for value in client_combinations}
    write_json(args.destination, {'success': True, 'bundle_sha256': bundle_digest,
                                 'source_sha': plan['source_sha'], 'checks': sorted(checks),
                                 'source_run_url': source_run_url(), **artifact_provenance(),
                                 'native': {platform: native_receipts[platform]
                                            for platform in sorted(PLATFORMS)}})


class NoRedirect(HTTPRedirectHandler):
    def redirect_request(self, req, fp, code, msg, headers, newurl):
        raise ValueError('Publication endpoint redirected; credentials were not forwarded')


class Reposilite:
    def __init__(self, repository, name='', token=''):
        if repository not in set(REPOSITORIES.values()):
            raise ValueError('Invalid Maven destination')
        self.base = f'https://maven.kycraft.cn/maven/{repository}/'
        self.authorization = 'Basic ' + base64.b64encode(f'{name}:{token}'.encode()).decode() if name and token else None
        self.client = build_opener(NoRedirect())

    def request(self, method, path, data=None, checksums=False):
        status, payload, _ = self.exchange(method, path, data, checksums)
        return status, payload

    def exchange(self, method, path, data=None, checksums=False, condition=None):
        if not re.fullmatch(r'[A-Za-z0-9._/+-]+', path) or '..' in PurePosixPath(path).parts:
            raise ValueError('Invalid Maven upload path')
        headers = {'User-Agent': 'Lattice-CI', 'Accept': 'application/octet-stream', **(condition or {})}
        if self.authorization:
            headers['Authorization'] = self.authorization
        if method == 'PUT':
            headers['Content-Type'] = 'application/octet-stream'
            headers['X-Generate-Checksums'] = str(checksums).lower()
        try:
            with self.client.open(Request(self.base + path, data=data, headers=headers, method=method), timeout=90) as response:
                return response.status, response.read(), response.headers
        except HTTPError as error:
            status = error.code
            error.close()
            return status, b'', {}  # Never print response bodies or authorization headers.
        except (URLError, TimeoutError, HTTPException, ConnectionError):
            return 0, b'', {}

    def get(self, path):
        for attempt in range(4):
            status, data = self.request('GET', path)
            if status in (200, 404):
                return data if status == 200 else None
            if status not in (0, 429) and not 500 <= status <= 599:
                break
            if attempt < 3:
                time.sleep(min(2 ** attempt, 8))
        raise ValueError(f'Maven GET failed ({status}): {path}')

    def put(self, path, data, mutable=False):
        for attempt in range(4):
            existing = self.get(path)
            if existing == data:
                return 'reused'
            if existing is not None and not mutable:
                raise ValueError(f'Existing Maven file differs: {path}')
            status, _ = self.request('PUT', path, data, checksums=mutable)
            # A gateway timeout may arrive after Reposilite stored the body.
            # Verify the actual file before retrying or reporting failure.
            if status not in (0, 200, 201, 204, 409, 429, 500, 502, 503, 504,
                              520, 521, 522, 523, 524):
                raise ValueError(f'Maven PUT failed ({status}): {path}')
            if self.get(path) == data:
                return 'uploaded'
            time.sleep(min(2 ** attempt, 8))
        raise ValueError(f'Maven upload was not verified: {path}')


def merge_metadata(existing, template):
    root = ET.fromstring(existing if existing is not None else template)
    incoming = ET.fromstring(template)
    if root.tag != 'metadata' or incoming.tag != 'metadata':
        raise ValueError('Unsupported Maven metadata')
    for name in ('groupId', 'artifactId'):
        if root.findtext(name) != incoming.findtext(name):
            raise ValueError('Maven metadata coordinate mismatch')
    versioning = root.find('versioning')
    target = incoming.findtext('versioning/versions/version')
    if versioning is None or not target:
        raise ValueError('Unsupported Maven version metadata')
    versions = versioning.find('versions')
    if versions is None:
        versions = ET.SubElement(versioning, 'versions')
    if target in [node.text for node in versions.findall('version')]:
        return existing if existing is not None else template
    ET.SubElement(versions, 'version').text = target
    # Preserve a newer version when an older release is retried or published later.
    # A newly published nightly build is the most recent publication regardless of
    # its source-sha suffix, which version_key cannot order chronologically.
    newest = is_nightly_version(target)
    for name in ('latest', 'release', 'lastUpdated'):
        value = incoming.findtext('versioning/' + name)
        if value:
            node = versioning.find(name)
            if node is None:
                node = ET.SubElement(versioning, name)
            if not node.text or (value > node.text if name == 'lastUpdated' else
                                 newest or version_key(value) > version_key(node.text)):
                node.text = value
    return ET.tostring(root, encoding='utf-8', xml_declaration=True)


def is_nightly_version(value):
    if not isinstance(value, str):
        return False
    match = re.fullmatch(r'\d+\.\d+\.\d+-nightly-([0-9]{8})-[0-9a-f]{12}', value)
    if match is None:
        return False
    try:
        validate_build_date(match.group(1))
    except ValueError:
        return False
    return True


def version_key(value):
    """Ordering for the project's documented major.minor.patch + channel versions."""
    match = re.fullmatch(r'(\d+)\.(\d+)\.(\d+)(?:-([a-z]+)(?:[.-](.*))?)?', value)
    if not match:
        raise ValueError('Unsupported version in Maven metadata')
    base = tuple(int(match[i]) for i in (1, 2, 3))
    ranks = {'alpha': 1, 'beta': 2, 'rc': 3, 'release': 4, None: 4, 'nightly': 5, 'internal': 5}
    if match[4] not in ranks:
        raise ValueError('Unsupported channel in Maven metadata')
    serial = tuple((1, int(v)) if v.isdigit() else (0, v)
                   for v in re.split(r'[.-]', match[5] or ''))
    return base, ranks[match[4]], serial


PUBLISH_READ_CONCURRENCY = 4


def ordered_parallel_reads(remote, paths, concurrency=PUBLISH_READ_CONCURRENCY):
    """Fetch read-only paths concurrently but return/diagnose results in the original order."""
    paths = list(paths)
    if not paths:
        return []
    with ThreadPoolExecutor(max_workers=min(concurrency, len(paths))) as pool:
        futures = [pool.submit(remote.get, path) for path in paths]
        return [future.result() for future in futures]


def publish(args):
    plan, manifest = verify_bundle(args.bundle)
    if args.repository != plan['repository']:
        raise ValueError('Publication destination and repository concurrency group differ')
    verified = json.loads(Path(args.verification).read_text())
    if not verified['success'] or verified['bundle_sha256'] != digest(Path(args.bundle) / 'manifest.json'):
        raise ValueError('Publication has no matching verification gate')
    name, token = os.environ.get('REPOSILITE_NAME', ''), os.environ.get('REPOSILITE_TOKEN', '')
    if not name or not token:
        raise ValueError('Required organizational Maven credentials are unavailable')
    remote = Reposilite(plan['repository'], name, token)
    receipt = {'version': plan['version'], 'repository': plan['repository'], 'source_sha': plan['source_sha'],
               'bundle_sha256': digest(Path(args.bundle) / 'manifest.json'), 'status': 'uploading', 'files': {},
               'source_run_url': source_run_url(), **artifact_provenance()}
    root = Path(args.bundle)
    paths = [name for name in manifest['files'] if name.startswith('maven/')]
    metadata = [p for p in paths if p.endswith('/maven-metadata.xml')]
    fixed = [p for p in paths if 'maven-metadata.xml' not in p and not checksum_sidecar(p)]
    fixed.sort(key=lambda p: (p == manifest['library'], p))
    try:
        # Preflight all conflicts before writing anything. All writers share the repository lock.
        # Reads are bounded and parallel; conflicts are still reported in deterministic path order.
        existing_files = ordered_parallel_reads(
            remote, [path.removeprefix('maven/') for path in fixed])
        for path, existing in zip(fixed, existing_files):
            if existing is not None and hashlib.sha256(existing).hexdigest() != manifest['files'][path]['sha256']:
                raise ValueError(f'Existing Maven file differs: {path}')
        for path in fixed:
            receipt['files'][path] = remote.put(path.removeprefix('maven/'), (root / path).read_bytes())
            write_json(args.destination, receipt)
        for path in metadata:
            key = path.removeprefix('maven/')
            merged = merge_metadata(remote.get(key), (root / path).read_bytes())
            remote.put(key, merged, mutable=True)
            receipt['files'][path] = {'sha256': hashlib.sha256(merged).hexdigest()}
        receipt['status'] = 'complete'
        write_json(args.destination, receipt)
        print(f'Published {plan["version"]} to {remote.base}')
    except Exception:
        receipt['status'] = 'failed-partial' if receipt['files'] else 'failed-preflight'
        write_json(args.destination, receipt)
        raise


def repository_check(args):
    plan, manifest = verify_bundle(args.bundle)
    receipt = json.loads(Path(args.receipt).read_text())
    if receipt['status'] != 'complete' or receipt['bundle_sha256'] != digest(Path(args.bundle) / 'manifest.json'):
        raise ValueError('Publication receipt is not complete or belongs to another bundle')
    remote = Reposilite(plan['repository'])  # Final check is explicitly public HTTPS.
    file_paths = [path for path, expected in manifest['files'].items()
                  if path.startswith('maven/') and 'maven-metadata.xml' not in path
                  and not checksum_sidecar(path)]
    metadata_paths = [path for path in receipt['files'] if path.endswith('/maven-metadata.xml')]
    reads = [path.removeprefix('maven/') for path in file_paths + metadata_paths]
    contents = iter(ordered_parallel_reads(remote, reads))
    for path in file_paths:
        expected = manifest['files'][path]
        data = next(contents)
        if data is None or hashlib.sha256(data).hexdigest() != expected['sha256']:
            raise ValueError(f'Public Maven file differs: {path}')
    for path in metadata_paths:
        data = next(contents)
        if data is None or plan['version'] not in [n.text for n in ET.fromstring(data).findall('versioning/versions/version')]:
            raise ValueError('Published version missing from public Maven metadata')
    # Parse and compile through the public repository, not the downloaded local bundle.
    gradle(['-p', ROOT / '.github/ci/fixtures/consumer', 'clean', 'build', '--refresh-dependencies',
            f'-PlatticeVersion={plan["version"]}', f'-PlatticeRepository={remote.base}'])
    evidence(args, 'repository', 'public HTTPS files, metadata, plugin and library consumer verified')


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('node', choices=['prepare', 'build', 'native', 'assemble', 'consumer', 'native-check',
                                        'client-prepare', 'client-check', 'gate', 'publish', 'repository-check',
                                        'native-keys', 'native-key', 'native-restore',
                                        'evidence-keys', 'evidence-key', 'evidence-restore',
                                        'cache-policy', 'select', 'compat-matrix'])
    parser.add_argument('--plan', default='build/ci-plan/plan.json')
    parser.add_argument('--channel', default='nightly')
    parser.add_argument('--serial', default='1')
    parser.add_argument('--platform', choices=list(PLATFORMS))
    parser.add_argument('--compat', default='none')
    parser.add_argument('--part', default='all')
    parser.add_argument('--destination')
    parser.add_argument('--repository')
    parser.add_argument('--natives', nargs='*')
    parser.add_argument('--bundle', default='build/ci-bundle')
    parser.add_argument('--evidence')
    parser.add_argument('--client-combinations', default='')
    parser.add_argument('--verification')
    parser.add_argument('--receipt')
    parser.add_argument('--trusted', default='false')
    parser.add_argument('--hits', default='')
    parser.add_argument('--cache-root', default='')
    parser.add_argument('--default-branch', default='')
    parser.add_argument('--artifact-fallback', default='true')
    parser.add_argument('--event', default='')
    parser.add_argument('--event-path', default='')
    parser.add_argument('--ref', default='')
    parser.add_argument('--write-granted', default='false')
    parser.add_argument('--cache-warmup', default='false')
    parser.add_argument('--read-only-override', default='false')
    parser.add_argument('--base', default='')
    parser.add_argument('--head', default='')
    parser.add_argument('--mods', default='create,iris')
    parser.add_argument('--paths', default='')
    args = parser.parse_args()
    if args.node not in ('client-prepare', 'client-check', 'native-key', 'evidence-key') \
            and not args.destination:
        parser.error('--destination is required for this node')
    try:
        globals()[args.node.replace('-', '_')](args)
    except Exception as error:
        # HTTP credentials never appear in arguments or error response bodies.
        print(f'CI node failed: {type(error).__name__}: {error}', file=sys.stderr)
        return 1
    return 0


if __name__ == '__main__':
    sys.exit(main())
