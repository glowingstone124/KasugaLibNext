"""Build, verify and publish the standalone Box3D Maven artifact."""
import argparse
import io
import json
import os
from pathlib import Path
import platform as host
import re
import struct
import subprocess
import tempfile
import time
import xml.etree.ElementTree as ET
from zipfile import ZIP_DEFLATED, ZipFile, ZipInfo

import pipeline as ci

GROUP = 'cn.kycraft.lattice'
ARTIFACT = 'native-box3d'
FAMILY = GROUP.replace('.', '/') + '/' + ARTIFACT
WORKFLOW = '.github/workflows/native-box3d-release.yml'
VERSION = re.compile(r'\d+\.\d+\.\d+-[a-f0-9]{10}')
SHA = re.compile(r'[a-f0-9]{40}')
DIGEST = re.compile(r'[a-f0-9]{64}')
JAVA_PATH = 'cn/kycraft/lattice/rendering/models/uml/dynamic/physics/box3d/NativeBox3D'
LOADER = Path('modules/render-core/src/main/java') / (JAVA_PATH + '.java')
ENTRIES = {p: f'native/{p}/{n}' for p, n in ci.PLATFORMS.items()}
LICENSE = 'META-INF/licenses/box3d-LICENSE.txt'
NOTICES = 'META-INF/THIRD_PARTY_NOTICES.md'
MANIFEST = 'META-INF/box3d-build.json'
MIN_MACOS = (12, 0, 0)
MAX_GLIBC = (2, 39)


def read_json(path):
    return json.loads(path.read_text(encoding='utf-8'))


def command(*args, cwd=ci.ROOT):
    return subprocess.check_output([str(a) for a in args], cwd=cwd, text=True, stderr=subprocess.STDOUT).strip()


def declarations(root, *, public_only=False):
    java = (root / LOADER).read_text(encoding='utf-8')
    methods = {}
    pattern = r'^\s*(?:(public|protected|private)\s+)?static\s+native\s+(\S+)\s+(\w+)\(([^)]*)\);'
    for access, result, name, args in re.findall(pattern, java, re.MULTILINE):
        if public_only and access != 'public':
            continue
        methods[name] = [result, *[a.split()[0] for a in args.split(',') if a.strip()]]
    if not methods:
        raise ValueError('NativeBox3D declares no JNI methods')
    return methods


def abi(root):
    # Publisher receipts fingerprint the public JNI ABI. Export checks also cover private entry points.
    return ci.bytes_digest(json.dumps(declarations(root, public_only=True), sort_keys=True).encode())


def paths(version):
    if not VERSION.fullmatch(version):
        raise ValueError(f'Invalid {GROUP}:{ARTIFACT} version {version}')
    base = f'{FAMILY}/{version}/{ARTIFACT}-{version}'
    return {key: base + suffix for key, suffix in {
        'jar': '.jar', 'pom': '.pom', 'proof': '.publisher-smoke.json'}.items()}


def write_zip(path, entries):
    with ZipFile(path, 'w') as archive:
        for name, content in sorted(entries.items()):
            entry = ZipInfo(name, (1980, 1, 1, 0, 0, 0))
            entry.create_system = 3
            entry.external_attr = 0o100644 << 16
            archive.writestr(entry, content, compress_type=ZIP_DEFLATED, compresslevel=9)


def mac_target(data):
    if len(data) < 32 or struct.unpack_from('<IIII', data)[:2] != (0xfeedfacf, 0x0100000c):
        raise ValueError('Expected an arm64 Mach-O')
    filetype, count, size = struct.unpack_from('<III', data, 12)
    if filetype != 6 or 32 + size > len(data) or count > size // 8:
        raise ValueError('Invalid MH_DYLIB load commands')
    offset = 32
    targets = []
    for _ in range(count):
        if offset + 8 > 32 + size:
            raise ValueError('Truncated Mach-O load command')
        kind, length = struct.unpack_from('<II', data, offset)
        if length < 8 or offset + length > 32 + size:
            raise ValueError('Invalid Mach-O load command size')
        if kind == 0x32 and length >= 24:
            system, version = struct.unpack_from('<II', data, offset + 8)
            if system != 1:
                raise ValueError('Mach-O target is not macOS')
            targets.append((version >> 16, version >> 8 & 255, version & 255))
        elif kind == 0x24 and length >= 16:
            version, = struct.unpack_from('<I', data, offset + 8)
            targets.append((version >> 16, version >> 8 & 255, version & 255))
        elif length >= 24 and kind in {0xc, 0x80000018, 0x8000001f, 0x20, 0x80000023}:
            string_offset, = struct.unpack_from('<I', data, offset + 8)
            dependency = data[offset + string_offset:offset + length].split(b'\0')[0]
            if not dependency.startswith((b'/usr/lib/', b'/System/Library/')):
                raise ValueError(f'Unexpected Mach-O dependency: {dependency!r}')
        elif kind == 0x8000001c:
            raise ValueError('Unexpected Mach-O LC_RPATH')
        offset += length
    if targets != [MIN_MACOS] or offset != 32 + size:
        raise ValueError(f'Mach-O minimum macOS must be {MIN_MACOS}, got {targets}')
    return '.'.join(map(str, MIN_MACOS))


def validate_binary(platform, data, methods):
    ci.validate_native_binary(platform, data)
    with tempfile.TemporaryDirectory(prefix='box3d-static-') as temp:
        file = Path(temp) / ci.PLATFORMS[platform]
        file.write_bytes(data)
        if platform == 'linux-x86_64':
            if struct.unpack_from('<H', data, 16)[0] != 3:
                raise ValueError('Expected an ELF shared object')
            exports = command('llvm-nm', '--dynamic', '--defined-only', file)
            versions = command('llvm-readobj', '--version-info', file)
            glibc = max((tuple(map(int, v.split('.'))) for v in
                         re.findall(r'\bGLIBC_([0-9.]+)', versions)), default=())
            if not glibc or glibc > MAX_GLIBC or 'GLIBC_PRIVATE' in versions:
                raise ValueError(f'ELF glibc ABI exceeds {MAX_GLIBC}: {glibc}')
            minimum = 'glibc ' + '.'.join(map(str, glibc))
        elif platform == 'windows-x86_64':
            pe, = struct.unpack_from('<I', data, 60)
            if (not struct.unpack_from('<H', data, pe + 22)[0] & 0x2000 or
                    struct.unpack_from('<H', data, pe + 24)[0] != 0x20b):
                raise ValueError('Expected a PE32+ DLL')
            os_version = struct.unpack_from('<HH', data, pe + 24 + 40)
            subsystem = struct.unpack_from('<HH', data, pe + 24 + 48)
            if max(os_version, subsystem) > (10, 0):
                raise ValueError(f'Unsupported Windows ABI baseline: {os_version}, {subsystem}')
            minimum = 'Windows PE ' + '.'.join(map(str, max(os_version, subsystem)))
            exports = command('llvm-readobj', '--coff-exports', file)
        else:
            minimum = 'macOS ' + mac_target(data)
            exports = command('llvm-objdump', '--macho', '--exports-trie', file)
        symbols = set(re.findall(r'\b_?(' + ci.JNI_SYMBOL_PREFIX + r'\w+)\b', exports))
        missing = {ci.JNI_SYMBOL_PREFIX + method for method in methods} - symbols
        if missing:
            raise ValueError(f'{platform} export table lacks {sorted(missing)}')
    return minimum


def jar_data(data, root, static=False):
    with ZipFile(io.BytesIO(data)) as archive:
        names = archive.namelist()
        native_dirs = {name for name in names if name.startswith('native/') and name.endswith('/')}
        binaries = {name for name in names if name.startswith('native/') and not name.endswith('/')}
        if (len(names) != len(set(names)) or binaries != set(ENTRIES.values()) or
                any(not any(path.startswith(name) for path in ENTRIES.values()) for name in native_dirs) or
                not {MANIFEST, LICENSE, NOTICES}.issubset(names)):
            raise ValueError(f'Missing, duplicate or unexpected Box3D JAR entries: {sorted(binaries)}')
        manifest = json.loads(archive.read(MANIFEST))
        if (manifest['schema'] != 1 or (root is not None and manifest['abi'] != abi(root)) or
                not SHA.fullmatch(manifest['source_sha']) or not VERSION.fullmatch(manifest['version']) or
                not manifest['version'].endswith(manifest['source_sha'][:10]) or
                set(manifest['platforms']) != set(ENTRIES)):
            raise ValueError('Box3D version, provenance or JNI ABI mismatch')
        methods = declarations(root) if static else {}
        for platform, name in ENTRIES.items():
            content = archive.read(name)
            record = manifest['platforms'][platform]
            ci.validate_native_binary(platform, content)
            if (record['sha256'] != ci.bytes_digest(content) or
                    not DIGEST.fullmatch(record['native_input_hash']) or not record['toolchain'] or
                    record['toolchain_sha256'] != ci.bytes_digest(json.dumps(record['toolchain'], sort_keys=True).encode())):
                raise ValueError(f'Box3D manifest checksum or build inputs mismatch for {platform}')
            if static and validate_binary(platform, content, methods) != record['minimum']:
                raise ValueError(f'Box3D minimum system mismatch for {platform}')
        return manifest


def pom(manifest):
    return (f'<?xml version="1.0" encoding="UTF-8"?>\n'
            f'<project xmlns="http://maven.apache.org/POM/4.0.0">\n'
            f'  <modelVersion>4.0.0</modelVersion>\n'
            f'  <groupId>{GROUP}</groupId><artifactId>{ARTIFACT}</artifactId>\n'
            f'  <version>{manifest["version"]}</version><packaging>jar</packaging>\n'
            f'  <scm><tag>{manifest["source_sha"]}</tag></scm>\n'
            f'</project>\n').encode()


def verified_release(jar, pom_data, proof_data, version, root=ci.ROOT, static=False):
    manifest = jar_data(jar, root, static)
    proof = json.loads(proof_data)
    if (manifest['version'] != version or pom(manifest) != pom_data or proof['schema'] != 1 or
            proof['version'] != version or proof['source_sha'] != manifest['source_sha'] or
            proof['jar_sha256'] != ci.bytes_digest(jar) or proof['pom_sha256'] != ci.bytes_digest(pom_data) or
            set(proof['platforms']) != set(ENTRIES)):
        raise ValueError('Publisher receipt does not identify the exact Box3D Maven files')
    for selected, record in proof['platforms'].items():
        if (record['success'] is not True or record['mode'] != 'publisher-smoke' or
                record['platform'] != selected or record['source_sha'] != manifest['source_sha'] or
                record['sha256'] != manifest['platforms'][selected]['sha256'] or
                record['jar_sha256'] != proof['jar_sha256'] or record['abi'] != manifest['abi'] or
                record['probe'] != ci.probe_fingerprint() or not record['jdk'] or not record['os']):
            raise ValueError(f'Invalid publisher-smoke evidence for {selected}')
    return {'gav': f'{GROUP}:{ARTIFACT}:{version}', 'version': version,
            'source_sha': manifest['source_sha'], 'jar_sha256': proof['jar_sha256'],
            'pom_sha256': proof['pom_sha256'], 'proof_sha256': ci.bytes_digest(proof_data),
            'platforms': manifest['platforms'], 'runtime': proof['platforms']}


def remote_release(version, jar=None, static=False):
    remote = ci.Reposilite('releases')
    location = paths(version)
    try:
        pom_data, proof_data = (remote.get(location[key]) for key in ('pom', 'proof'))
        if jar is None:
            jar = remote.get(location['jar'])
        if None in (jar, pom_data, proof_data):
            raise ValueError('Maven files or publisher-smoke receipt are missing')
        return verified_release(jar, pom_data, proof_data, version, static=static)
    except (ValueError, KeyError, OSError) as error:
        raise ValueError(f'{GROUP}:{ARTIFACT}:{version}: {error}. '
                         'Check latticeBox3dVersion and native-box3d-release.yml.') from error


def request(args):
    repository = os.environ.get('GITHUB_REPOSITORY')
    default = os.environ.get('DEFAULT_BRANCH')
    if (repository != ci.UPSTREAM_REPOSITORY or not default or
            os.environ.get('GITHUB_REF') != f'refs/heads/{default}' or
            os.environ.get('GITHUB_EVENT_NAME') != 'workflow_dispatch'):
        raise ValueError('Dispatch from the default branch of LatticeTeam/Lattice')
    if args.operation != 'verify' and args.platform != 'all':
        raise ValueError('Publication requires all three platforms')
    if args.operation == 'resume':
        for value in (args.run_id, args.artifact_id):
            if not re.fullmatch(r'[1-9]\d*', value):
                raise ValueError('Resume requires exact candidate run and artifact IDs')
        api = lambda path: json.loads(command('gh', 'api', f'repos/{repository}/actions/{path}'))
        artifact = api(f'artifacts/{args.artifact_id}')
        run = api(f'runs/{args.run_id}')
        name = re.fullmatch(r'box3d-candidate-(\d+)-(\d+)-([a-f0-9]{40})', artifact['name'])
        if (artifact['expired'] or not name or name[1] != args.run_id or
                str(artifact['workflow_run']['id']) != args.run_id or
                run['path'] != WORKFLOW or run['head_branch'] != default or
                run['event'] != 'workflow_dispatch' or run['head_repository']['full_name'] != repository):
            raise ValueError('Candidate must come from the native release workflow on the upstream default branch')
        jobs = api(f'runs/{args.run_id}/attempts/{name[2]}/jobs')['jobs']
        if not any(job['name'] == 'Freeze verified candidate' and job['conclusion'] == 'success' for job in jobs):
            raise ValueError('Candidate producer did not finish successfully')
        if artifact['workflow_run']['head_sha'] != run['head_sha']:
            raise ValueError('Candidate and workflow source do not match')
        sha = name[3]
        if args.source_sha and args.source_sha != sha:
            raise ValueError('Resume source SHA differs from the frozen candidate')
    else:
        sha = args.source_sha or os.environ['GITHUB_SHA']
        if not SHA.fullmatch(sha):
            raise ValueError('source_sha must be a 40-character commit SHA')
        confirmed = json.loads(command('gh', 'api', f'repos/{repository}/commits/{sha}'))['sha']
        if confirmed != sha:
            raise ValueError('Source commit could not be resolved exactly')
    ci.output('source-sha', sha)
    print(f'Box3D {args.operation}: resolved source {sha}')


def candidate_gradle(source):
    wrapper = source / ('gradlew.bat' if os.name == 'nt' else 'gradlew')
    prefix = ['cmd.exe', '/d', '/c'] if os.name == 'nt' else ['bash']
    ci.run([*prefix, wrapper, ':modules:modelling:buildBox3D', '--console=plain'], cwd=source)


def smoke(source, jar, platform, destination):
    family = {'Linux': 'linux', 'Windows': 'windows', 'Darwin': 'macos'}.get(host.system())
    machine = host.machine().lower()
    arch = {'amd64': 'x86_64', 'arm64': 'aarch64'}.get(machine, machine)
    if f'{family}-{arch}' != platform:
        raise ValueError(f'The {platform} probe requires its matching runner, got {family}-{arch}')
    fixture = ci.ROOT / '.github/ci/fixtures/native'
    ci.gradle(['-p', fixture, 'run', f'-PlibraryJar={jar}',
               f'-PnativeBox3dJava={source / LOADER}'])
    with ZipFile(jar) as archive:
        sha = ci.bytes_digest(archive.read(ENTRIES[platform]))
    ci.write_json(destination, {
        'success': True, 'mode': 'publisher-smoke', 'platform': platform, 'abi': abi(source),
        'source_sha': command('git', 'rev-parse', 'HEAD', cwd=source),
        'jar_sha256': ci.digest(jar), 'sha256': sha, 'probe': ci.probe_fingerprint(),
        'os': host.platform(), 'jdk': command('java', '-version'),
    })


def build(args):
    source, target = args.source, args.destination
    candidate_gradle(source)
    platform = args.platform
    native_build = source / 'modules/modelling/build/native/box3d'
    binary = native_build / 'resources' / ENTRIES[platform]
    data = binary.read_bytes()
    ci.validate_native_binary(platform, data)
    target.mkdir(parents=True, exist_ok=True)
    (target / binary.name).write_bytes(data)
    entries = dict(line.split('=', 1) for line in (native_build / 'CMakeCache.txt').read_text().splitlines()
                   if re.match(r'^CMAKE_(?:C_COMPILER|CXX_COMPILER|GENERATOR|GENERATOR_TOOLSET|OSX_[A-Z_]+|VS_WINDOWS_TARGET_PLATFORM_VERSION):[^=]+=',
                               line))
    with tempfile.TemporaryDirectory(prefix='box3d-probe-') as temp:
        jar = Path(temp) / 'single.jar'
        write_zip(jar, {ENTRIES[platform]: data})
        smoke(source, jar, platform, target / 'build.json')
    record = read_json(target / 'build.json')
    record.update(native_input_hash=ci.native_input_hash(platform, source),
                  toolchain={'cmake': command('cmake', '--version').splitlines()[0],
                             'configuration': entries, 'jdk': record['jdk'], 'os': record['os'],
                             'compiler': os.environ.get('BOX3D_COMPILER_VERSION', ''),
                             'sdk': os.environ.get('BOX3D_SDK_VERSION', ''),
                             'runner_image': os.environ.get('ImageVersion', ''),
                             'recipe_sha256': ci.normalized_text_digest(ci.ROOT / WORKFLOW)})
    record['toolchain_sha256'] = ci.bytes_digest(json.dumps(record['toolchain'], sort_keys=True).encode())
    ci.write_json(target / 'build.json', record)


def pack(args):
    source, target = args.source, args.destination
    head = command('git', 'rev-parse', 'HEAD', cwd=source)
    base = re.search(r'^mod_version=(\d+\.\d+\.\d+)\s*$',
                     (source / 'gradle.properties').read_text(), re.M)
    if not base:
        raise ValueError('mod_version must use X.Y.Z')
    version = f'{base[1]}-{head[:10]}'
    platforms = {}
    resources = {LICENSE: (source / 'modules/modelling/src/main/native/box3d/LICENSE').read_bytes(),
                 NOTICES: (source / 'modules/modelling/THIRD_PARTY_NOTICES.md').read_bytes()}
    for platform, name in sorted(ENTRIES.items()):
        folder = args.candidate / platform
        data = (folder / ci.PLATFORMS[platform]).read_bytes()
        record = read_json(folder / 'build.json')
        if (record['source_sha'] != head or record['abi'] != abi(source) or
                record['platform'] != platform or record['success'] is not True or
                record['probe'] != ci.probe_fingerprint() or record['sha256'] != ci.bytes_digest(data) or
                record['native_input_hash'] != ci.native_input_hash(platform, source)):
            raise ValueError(f'Native build does not match the plan for {platform}')
        platforms[platform] = {key: record[key] for key in ('sha256', 'native_input_hash', 'toolchain', 'toolchain_sha256')}
        platforms[platform]['minimum'] = validate_binary(platform, data, declarations(source))
        resources[name] = data
    manifest = {'schema': 1, 'source_sha': head, 'version': version, 'abi': abi(source), 'platforms': platforms}
    resources[MANIFEST] = json.dumps(manifest, sort_keys=True, indent=2).encode() + b'\n'
    target.mkdir(parents=True, exist_ok=True)
    write_zip(target / 'native-box3d.jar', resources)
    (target / 'native-box3d.pom').write_bytes(pom(manifest))
    ci.output('jar-sha256', ci.digest(target / 'native-box3d.jar'))


def collect(args):
    jar, pom_file = args.candidate / 'native-box3d.jar', args.candidate / 'native-box3d.pom'
    manifest = jar_data(jar.read_bytes(), args.source, static=True)
    reports = {p: read_json(args.destination / p / 'smoke.json') for p in ENTRIES}
    proof = {'schema': 1, 'version': manifest['version'], 'source_sha': manifest['source_sha'],
             'jar_sha256': ci.digest(jar), 'pom_sha256': ci.digest(pom_file), 'platforms': reports}
    file = args.candidate / 'publisher-smoke.json'
    ci.write_json(file, proof)
    verified_release(jar.read_bytes(), pom_file.read_bytes(), file.read_bytes(), manifest['version'], args.source)
    ci.output('source-sha', manifest['source_sha'])
    ci.output('version', manifest['version'])
    print(f'Frozen {GROUP}:{ARTIFACT}:{manifest["version"]} SHA-256 {proof["jar_sha256"]}')


def check(args, publish=False):
    jar, pom_data, proof = [(args.candidate / name).read_bytes() for name in
                           ('native-box3d.jar', 'native-box3d.pom', 'publisher-smoke.json')]
    proof_object = json.loads(proof)
    version = proof_object['version']
    # Compare the frozen candidate against its own ABI. The checkout executing the
    # trusted publisher can legitimately have a different NativeBox3D from source_sha.
    with ZipFile(io.BytesIO(jar)) as archive:
        manifest = json.loads(archive.read(MANIFEST))
    verified_release(jar, pom_data, proof, version, root=None)
    if manifest['source_sha'] != args.source_sha:
        raise ValueError('Candidate source SHA differs from the dispatch')
    if publish:
        name, token = os.environ.get('REPOSILITE_NAME'), os.environ.get('REPOSILITE_TOKEN')
        if not name or not token:
            raise ValueError('Required organizational Maven credentials are unavailable')
        remote = ci.Reposilite('releases', name, token)
    else:
        remote = ci.Reposilite('releases')
    location = paths(version)
    files = dict(zip(location, (jar, pom_data, proof)))
    existing = {key: remote.get(path) for key, path in location.items()}
    receipt = {'gav': f'{GROUP}:{ARTIFACT}:{version}', 'source_sha': args.source_sha,
               'jar_sha256': ci.bytes_digest(jar), 'native': manifest['platforms'],
               'candidate_run_id': args.run_id, 'candidate_artifact_id': args.artifact_id,
               'run': ci.source_run_url(), 'files': {}}
    if publish:
        receipt['status'] = 'uploading'
        ci.write_json(args.destination, receipt)
        for key, data in files.items():
            if existing[key] not in (None, data):
                raise ValueError(f'Maven immutable file differs: {location[key]}. Publish a new version.')
        for key, data in files.items():
            receipt['files'][key] = put_immutable(remote, location[key], data)
            ci.write_json(args.destination, receipt)
        update_metadata(remote, version)
    else:
        if existing != files:
            raise ValueError(f'Anonymous Maven files differ for {receipt["gav"]}')
        report = verified_release(jar, pom_data, proof, version, args.source, static=True)
        receipt.update(report)
        metadata = remote.get(FAMILY + '/maven-metadata.xml')
        if not metadata or version not in {node.text for node in ET.fromstring(metadata).findall('versioning/versions/version')}:
            raise ValueError(f'Anonymous Maven metadata lacks {receipt["gav"]}')
        receipt['files'] = {key: ci.bytes_digest(data) for key, data in files.items()}
    receipt['status'] = 'published' if publish else 'verified'
    ci.write_json(args.destination, receipt)
    print(f'{receipt["status"]}: {receipt["gav"]} SHA-256 {receipt["jar_sha256"]}')


def put_immutable(remote, path, data):
    for attempt in range(4):
        existing = remote.get(path)
        if existing == data:
            return 'reused'
        if existing is not None:
            raise ValueError(f'Maven immutable file differs: {path}. Publish a new version.')
        status, _, _ = remote.exchange('PUT', path, data, condition={'If-None-Match': '*'})
        if status not in (0, 200, 201, 204, 409, 412, 429) and not 500 <= status < 600:
            raise ValueError(f'Maven PUT failed ({status}): {path}')
        if remote.get(path) == data:
            return 'uploaded'
        if attempt < 3:
            time.sleep(2 ** attempt)
    raise ValueError(f'Unable to verify Maven upload: {path}')


def append_metadata(existing, template, version):
    if existing is None:
        return template
    root = ET.fromstring(existing)
    if root.tag != 'metadata' or root.findtext('groupId') != GROUP or root.findtext('artifactId') != ARTIFACT:
        raise ValueError('Native Maven metadata coordinate mismatch')
    versioning = root.find('versioning')
    if versioning is None or versioning.find('versions') is None:
        raise ValueError('Native Maven metadata version list is missing')
    ET.SubElement(versioning.find('versions'), 'version').text = version
    for key in ('latest', 'release'):
        node = versioning.find(key)
        if node is None:
            node = ET.SubElement(versioning, key)
        node.text = version
    return ET.tostring(root, encoding='UTF-8', xml_declaration=True)


def update_metadata(remote, version):
    path = FAMILY + '/maven-metadata.xml'
    template = (f'<metadata><groupId>{GROUP}</groupId><artifactId>{ARTIFACT}</artifactId>'
                f'<versioning><latest>{version}</latest><release>{version}</release>'
                f'<versions><version>{version}</version></versions></versioning></metadata>').encode()
    for attempt in range(4):
        status, existing, headers = remote.exchange('GET', path)
        if status == 200 and not headers.get('ETag'):
            raise ValueError('Maven metadata GET did not return an ETag')
        if status in (200, 404):
            if status == 200 and version in {n.text for n in ET.fromstring(existing).findall('versioning/versions/version')}:
                return
            merged = append_metadata(existing if status == 200 else None, template, version)
            condition = {'If-Match': headers['ETag']} if status == 200 else {'If-None-Match': '*'}
            status, _, _ = remote.exchange('PUT', path, merged, condition=condition)
            if status in (200, 201, 204) and remote.get(path) == merged:
                return
        if status not in (0, 200, 201, 204, 409, 412, 429) and not 500 <= status < 600:
            raise ValueError(f'Maven metadata update failed ({status}): {path}')
        if attempt < 3:
            time.sleep(2 ** attempt)
    raise ValueError('Unable to verify conditional Maven metadata update')


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('command', choices=['request', 'build', 'pack', 'smoke', 'collect', 'publish', 'readback'])
    parser.add_argument('--source', type=lambda p: Path(p).resolve(), default=ci.ROOT)
    parser.add_argument('--source-sha', default='')
    parser.add_argument('--operation', choices=['verify', 'publish', 'resume'], default='verify')
    parser.add_argument('--platform', choices=['all', *ENTRIES], default='all')
    parser.add_argument('--run-id', default='')
    parser.add_argument('--artifact-id', default='')
    parser.add_argument('--candidate', type=lambda p: Path(p).resolve())
    parser.add_argument('--destination', type=lambda p: Path(p).resolve())
    args = parser.parse_args()
    if args.command in ('publish', 'readback'):
        check(args, publish=args.command == 'publish')
    elif args.command == 'smoke':
        smoke(args.source, args.candidate, args.platform, args.destination)
    else:
        globals()[args.command](args)


if __name__ == '__main__':
    main()
