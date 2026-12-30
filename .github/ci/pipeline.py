"""Artifact-based CI nodes. Credentials are read only by the HTTP publication node."""
import argparse
import base64
from concurrent.futures import ThreadPoolExecutor
from datetime import datetime, timezone
import hashlib
from http.client import HTTPException
import json
import os
from pathlib import Path, PurePosixPath
import re
import shutil
import struct
import subprocess
import sys
import threading
import time
import tomllib
from urllib.error import HTTPError, URLError
from urllib.request import Request, build_opener, HTTPRedirectHandler
import xml.etree.ElementTree as ET
from zipfile import ZipFile

ROOT = Path(__file__).resolve().parents[2]
PLATFORMS = {
    'linux-x86_64': 'liblattice_box3d.so',
    'windows-x86_64': 'lattice_box3d.dll',
    'macos-aarch64': 'liblattice_box3d.dylib',
}
CLIENT_COMBINATIONS = ('none', 'create', 'create-iris')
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

# Bump the schema when the native input fingerprint changes.
NATIVE_INPUT_SCHEMA = 2
JNI_SYMBOL_PREFIX = 'Java_cn_kycraft_lattice_rendering_models_uml_dynamic_physics_box3d_NativeBox3D_'
REUSABLE_CHANNELS = ('nightly', 'internal')
UPSTREAM_REPOSITORY = 'LatticeTeam/Lattice'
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
SKIPPED_MATRICES = {'native-static': [], 'client': [], 'render': []}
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
        'native-static': list(PLATFORMS),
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


def source_run_url():
    server = os.environ.get('GITHUB_SERVER_URL', 'https://github.com').rstrip('/')
    run_id = os.environ.get('GITHUB_RUN_ID', '0')
    if not re.fullmatch(r'[0-9]+', run_id):
        raise ValueError('Invalid workflow run id')
    repository = os.environ.get('GITHUB_REPOSITORY', UPSTREAM_REPOSITORY)
    return f'{server}/{repository}/actions/runs/{run_id}'


def artifact_provenance():
    return {'artifact_run_id': os.environ.get('GITHUB_RUN_ID', '0'),
            'artifact_run_attempt': int(os.environ.get('GITHUB_RUN_ATTEMPT', '1'))}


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


def gradle_check(args):
    tasks = {'render': ['renderGlTest'],
             'portable': ['renderHarnessClasses', 'jmhClasses', 'modelUnitTest', 'testBox3DSource']}
    gradle([f':modules:modelling:{task}' for task in tasks[args.part]])


def maven_native(args):
    from native_release import remote_release

    target = Path(args.destination).resolve()
    stage = ROOT / 'modules/modelling/build/native/box3d-maven'
    gradle([':modules:modelling:resolveBox3d'])
    version = (stage / 'version.txt').read_text().strip()
    source = stage / 'native-box3d.jar'
    receipt = remote_release(version, source.read_bytes(), static=True)
    target.mkdir(parents=True, exist_ok=True)
    shutil.copy2(source, target / 'native-box3d.jar')
    print(f'Verified {receipt["gav"]} SHA-256 {receipt["jar_sha256"]} (static, runtime=publisher-smoke)')
    return receipt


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
    plan['native'] = maven_native(args)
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
    if part in ('all', 'bundle', 'main', 'external'):
        native = Path(args.plan).resolve().with_name('native-box3d.jar')
        if digest(native) != plan['native']['jar_sha256']:
            raise ValueError('Prepared Box3D Maven JAR checksum differs from the plan')
        common.append(f'-PlatticeCiBox3dJar={native}')
    if part == 'all':
        tasks = ['build', 'renderingReleaseCheck', 'publishLatticeChannel']
        extra = [f'-P{url_property}={destination.as_uri()}']
    elif part == 'bundle':
        tasks = ['publishLatticeChannel']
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
    if part in ('all', 'bundle', 'main'):
        destination.mkdir(parents=True, exist_ok=True)
    gradle([*tasks, *common, *extra], workers=1)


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
        required += ['META-INF/THIRD_PARTY_NOTICES.md', 'META-INF/licenses/box3d-LICENSE.txt']
        expected = {f'native/{p}/{name}' for p, name in PLATFORMS.items()}
        supplied = {name for name in names if name.startswith('native/') and not name.endswith('/')}
        if supplied != expected or any(name not in names for name in required):
            gav = plan['native']['gav']
            raise ValueError(f'Incomplete aggregate JAR for {gav}: missing or unexpected {sorted(expected ^ supplied)}')
        for platform, name in PLATFORMS.items():
            if bytes_digest(jar.read(f'native/{platform}/{name}')) != plan['native']['platforms'][platform]['sha256']:
                raise ValueError(f'Aggregate Box3D library differs from {plan["native"]["gav"]}: {platform}')
        mods = tomllib.loads(jar.read('META-INF/neoforge.mods.toml').decode())['mods']
        main = [mod for mod in mods if mod['modId'] == 'lattice']
        if len(main) != 1 or main[0]['version'] != plan['version']:
            raise ValueError('Aggregate version differs from plan')


def assemble(args):
    plan = read_plan(args.plan)
    target = Path(args.destination).resolve()
    target.mkdir(parents=True, exist_ok=True)
    shutil.copytree(args.repository, target / 'maven', dirs_exist_ok=True)
    write_json(target / 'plan.json', plan)
    jar_path = target / 'maven' / library_path(plan)
    check_jar(jar_path, plan)
    sidecar = jar_path.with_suffix('.jar.sha256')
    if not sidecar.exists():
        sidecar.write_text(digest(jar_path), encoding='ascii')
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
                                        'native': plan['native']})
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
    if manifest['library'] != 'maven/' + library_path(plan) or manifest['native'] != plan['native']:
        raise ValueError('Frozen Box3D receipt or aggregate location differs from the plan')
    check_jar(folder / manifest['library'], plan)
    return plan, manifest


def evidence(args, name, detail):
    plan, _ = verify_bundle(args.bundle)
    write_json(args.destination, {'check': name, 'detail': detail, 'success': True,
                                 'bundle_sha256': digest(Path(args.bundle) / 'manifest.json'),
                                 'source_sha': plan['source_sha'], 'version': plan['version']})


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
    evidence(args, f'client:{args.compat}', 'isolated client startup verified')
    print(f'Client startup verified: {args.compat}')


def gate(args):
    plan, manifest = verify_bundle(args.bundle)
    bundle_digest = digest(Path(args.bundle) / 'manifest.json')
    required = {'consumer'} | {f'client:{value}' for value in CLIENT_COMBINATIONS}
    verified = set()
    for file in sorted(Path(args.evidence).rglob('*.json')):
        report = json.loads(file.read_text())
        check = report.get('check')
        if (check not in required or check in verified or report.get('success') is not True or
                report.get('source_sha') != plan['source_sha'] or report.get('version') != plan['version'] or
                report.get('bundle_sha256') != bundle_digest):
            raise ValueError(f'Unexpected or mismatched verification receipt: {file}')
        verified.add(check)
    if verified != required:
        raise ValueError(f'Missing verification receipts: {sorted(required - verified)}')
    native = manifest['native']
    if set(native['platforms']) != set(PLATFORMS) or set(native['runtime']) != set(PLATFORMS):
        raise ValueError(f'Incomplete publisher-smoke evidence for {native["gav"]}')
    for platform, record in native['runtime'].items():
        if (record['success'] is not True or record['mode'] != 'publisher-smoke' or
                record['sha256'] != native['platforms'][platform]['sha256'] or
                record['jar_sha256'] != native['jar_sha256'] or record['source_sha'] != native['source_sha']):
            raise ValueError(f'Mismatched publisher-smoke evidence for {native["gav"]}: {platform}')
    write_json(args.destination, {
        'success': True, 'bundle_sha256': bundle_digest, 'source_sha': plan['source_sha'],
        'version': plan['version'], 'checks': sorted(required | {'native:static', 'native:publisher-smoke'}),
        'source_run_url': source_run_url(), 'native': native, **artifact_provenance(),
    })


def native_preflight(args):
    from native_release import remote_release

    _, manifest = verify_bundle(args.bundle)
    native = manifest['native']
    if remote_release(native['version']) != native:
        raise ValueError(f'Public Box3D Maven receipt differs from the frozen bundle: {native["gav"]}')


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
    if (not verified['success'] or verified['bundle_sha256'] != digest(Path(args.bundle) / 'manifest.json')
            or verified.get('native') != manifest.get('native')):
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
    native_preflight(args)
    # Parse and compile through the public repository, not the downloaded local bundle.
    gradle(['-p', ROOT / '.github/ci/fixtures/consumer', 'clean', 'build', '--refresh-dependencies',
            f'-PlatticeVersion={plan["version"]}', f'-PlatticeRepository={remote.base}'])
    evidence(args, 'repository', 'public HTTPS files, metadata, plugin and library consumer verified')


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('node', choices=['prepare', 'maven-native', 'build', 'assemble', 'consumer',
                                        'client-prepare', 'client-check', 'gate', 'publish', 'repository-check',
                                        'native-preflight', 'gradle-check', 'cache-policy', 'select', 'compat-matrix'])
    parser.add_argument('--plan', default='build/ci-plan/plan.json')
    parser.add_argument('--channel', default='nightly')
    parser.add_argument('--serial', default='1')
    parser.add_argument('--compat', default='none')
    parser.add_argument('--part', default='all')
    parser.add_argument('--destination')
    parser.add_argument('--repository')
    parser.add_argument('--bundle', default='build/ci-bundle')
    parser.add_argument('--evidence')
    parser.add_argument('--verification')
    parser.add_argument('--receipt')
    parser.add_argument('--default-branch', default='')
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
    if args.node not in ('client-prepare', 'native-preflight', 'gradle-check') \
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
