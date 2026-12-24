"""Release regressions: preserve metadata, resume uploads, reject conflicting content."""
from datetime import datetime, timedelta, timezone
import hashlib
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
import json
import os
from pathlib import Path
import struct
import tempfile
import threading
import time
from threading import Thread
import unittest
from unittest.mock import MagicMock, patch
import xml.etree.ElementTree as ET
from types import SimpleNamespace
from zipfile import ZipFile

import pipeline


RENDERING_ENTRIES = (
    'cn/kycraft/lattice/rendering/effect/builtin/light/WorldLightRenderer.class',
    'cn/kycraft/lattice/rendering/lighting/LightTiles.class',
    'cn/kycraft/lattice/rendering/models/uml/backend/gpu/buf/tbo/TBOBuffer.class',
    'assets/lattice/shaders/core/lighting/world_lights.fsh',
)


def synthetic_native(platform):
    symbol = (pipeline.JNI_SYMBOL_PREFIX + 'createWorld').encode('ascii')
    if platform == 'linux-x86_64':
        header = bytearray(64)
        header[0:4] = b'\x7fELF'
        header[4] = 2
        header[5] = 1
        struct.pack_into('<H', header, 18, 62)
        return bytes(header) + symbol
    if platform == 'macos-aarch64':
        header = bytearray(32)
        struct.pack_into('<I', header, 0, 0xfeedfacf)
        struct.pack_into('<I', header, 4, 0x0100000c)
        return bytes(header) + symbol
    header = bytearray(0x46)
    header[0:2] = b'MZ'
    struct.pack_into('<I', header, 0x3c, 0x40)
    header[0x40:0x44] = b'PE\0\0'
    struct.pack_into('<H', header, 0x44, 0x8664)
    return bytes(header) + symbol


def write_bundle_jar(path, natives=None, bindings=None):
    natives = natives if natives is not None else {p: synthetic_native(p) for p in pipeline.PLATFORMS}
    bindings = bindings if bindings is not None else {
        name: b'class:' + name.encode() for name in pipeline.EVIDENCE_BINDING_CLASSES}
    path.parent.mkdir(parents=True, exist_ok=True)
    with ZipFile(path, 'w') as archive:
        for platform, data in natives.items():
            archive.writestr(f'native/{platform}/{pipeline.PLATFORMS[platform]}', data)
        for name, data in bindings.items():
            archive.writestr(name, data)
    return path


def create_probe_tree(root):
    probe = root / '.github/ci/fixtures/native'
    (probe / 'src/main/java/probe').mkdir(parents=True)
    (probe / 'build.gradle').write_text("plugins { id 'application' }\n")
    (probe / 'settings.gradle').write_text("rootProject.name = 'probe'\n")
    (probe / 'src/main/java/probe/NativeProbe.java').write_text('class NativeProbe {}\n')
    return probe


def create_native_source_tree(root):
    base = root / 'modules/modelling/src/main/native'
    (base / 'box3d/src').mkdir(parents=True)
    (base / 'box3d/include/box3d').mkdir(parents=True)
    (base / 'lattice_box3d_jni.c').write_text('/* jni */\n')
    (base / 'CMakeLists.txt').write_text('project(jni)\n')
    (base / 'box3d/CMakeLists.txt').write_text('project(box3d)\n')
    (base / 'box3d/src/CMakeLists.txt').write_text('add_library(box3d STATIC core.c)\n')
    (base / 'box3d/src/core.c').write_text('int core(void) { return 0; }\n')
    (base / 'box3d/src/core.h').write_text('#define CORE 1\n')
    (base / 'box3d/src/wide.inl').write_text('static inline int wide(void) { return 1; }\n')
    (base / 'box3d/include/box3d/box3d.h').write_text('#include <stdint.h>\n')
    (base / 'README.md').write_text('readme\n')
    (base / 'BOX3D_SOURCES.json').write_text('{}\n')
    (base / 'box3d/LICENSE').write_text('MIT\n')
    (root / 'modules/modelling/build.gradle').write_text(
        '// BEGIN LATTICE NATIVE CLASSIFIER\ndef classifier = "linux-x86_64"\n'
        '// END LATTICE NATIVE CLASSIFIER\n'
        '// BEGIN LATTICE NATIVE BUILD\nargs "-DCMAKE_BUILD_TYPE=Release"\n'
        '// END LATTICE NATIVE BUILD\n')
    return base


def metadata(version):
    return f'''<metadata><groupId>cn.kycraft.lattice</groupId><artifactId>lattice</artifactId>
    <versioning><latest>{version}</latest><release>{version}</release>
    <versions><version>{version}</version></versions><lastUpdated>20261130000000</lastUpdated>
    </versioning></metadata>'''.encode()


class PublicationTest(unittest.TestCase):
    def test_native_selection_keeps_old_attempts_and_chooses_latest_valid(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)

            def candidate(platform, attempt, valid=True, suffix=''):
                folder = root / f'native-42-{attempt}-{platform}{suffix}'
                file = folder / 'native' / platform / pipeline.PLATFORMS[platform]
                file.parent.mkdir(parents=True)
                file.write_bytes(synthetic_native(platform) + str(attempt).encode())
                pipeline.write_json(folder / 'native-manifest.json', {
                    'schema': pipeline.NATIVE_MANIFEST_SCHEMA, 'platform': platform,
                    'native_input_hash': pipeline.native_input_hash(platform),
                    'sha256': pipeline.digest(file) if valid else 'wrong',
                    'artifact_run_id': '42', 'artifact_run_attempt': attempt,
                })
            for platform in pipeline.PLATFORMS:
                candidate(platform, 1)
            candidate('linux-x86_64', 2)
            candidate('linux-x86_64', 3, valid=False)
            with patch.dict(os.environ, {'GITHUB_RUN_ID': '42', 'GITHUB_RUN_ATTEMPT': '3'}):
                selected = pipeline.select_native_artifacts([root])
                self.assertEqual({'linux-x86_64': 2, 'windows-x86_64': 1, 'macos-aarch64': 1},
                                 {p: value[0] for p, value in selected.items()})
                candidate('linux-x86_64', 2, suffix='-duplicate')
                with self.assertRaisesRegex(ValueError, 'Duplicate native'):
                    pipeline.select_native_artifacts([root])

    def test_gate_selects_latest_valid_jni_and_validates_old_bundle_inputs(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            bundle, jar, plan, manifest, natives = self._gate_bundle(root)
            evidence = root / 'evidence'
            common = {'success': True, 'source_sha': plan['source_sha'], 'version': plan['version'],
                      'bundle_sha256': pipeline.digest(bundle / 'manifest.json')}
            pipeline.write_json(evidence / 'consumer.json', dict(common, check='consumer'))
            for platform in pipeline.PLATFORMS:
                report = dict(common, check=f'native:{platform}', artifact_run_id='42', artifact_run_attempt=1,
                              schema=pipeline.VERIFICATION_SCHEMA, verification_version=pipeline.VERIFICATION_VERSION,
                              fingerprint=pipeline.evidence_fingerprint(platform, jar),
                              library_sha256=pipeline.bytes_digest(natives[platform]))
                # A newer assembly has different manifest provenance, same JNI inputs.
                report['bundle_sha256'] = 'old-assembly'
                pipeline.write_json(evidence / f'jni-evidence-42-1-{platform}' / 'evidence.json', report)
            latest = dict(common, check='native:linux-x86_64', artifact_run_id='42', artifact_run_attempt=2,
                          fingerprint=pipeline.evidence_fingerprint('linux-x86_64', jar))
            pipeline.write_json(evidence / 'jni-evidence-42-2-linux-x86_64' / 'evidence.json', latest)
            pipeline.write_json(evidence / 'jni-evidence-42-3-macos-aarch64' / 'evidence.json',
                                dict(common, check='native:macos-aarch64', success=False,
                                     artifact_run_id='42', artifact_run_attempt=3))
            corrupt = evidence / 'jni-evidence-42-3-windows-x86_64' / 'corrupt.json'
            corrupt.parent.mkdir(parents=True)
            corrupt.write_text('not json')
            args = SimpleNamespace(bundle=bundle, evidence=evidence, destination=root / 'gate.json',
                                   client_combinations='none')
            with patch.object(pipeline, 'verify_bundle', return_value=(plan, manifest)), \
                    patch.dict(os.environ, {'GITHUB_RUN_ID': '42', 'GITHUB_RUN_ATTEMPT': '3'}):
                pipeline.gate(args)
                receipt = json.loads(args.destination.read_text())
                self.assertEqual({'linux-x86_64': 2, 'windows-x86_64': 1, 'macos-aarch64': 1},
                                 {p: r['artifact_run_attempt'] for p, r in receipt['native'].items()})
                old = evidence / 'jni-evidence-42-1-windows-x86_64' / 'evidence.json'
                report = json.loads(old.read_text())
                report['fingerprint'] = 'wrong'
                pipeline.write_json(old, report)
                with self.assertRaisesRegex(ValueError, 'Incomplete verification'):
                    pipeline.gate(args)

    def test_http_get_retries_transient_errors_and_keeps_permanent_semantics(self):
        remote = pipeline.Reposilite('nightly')
        for status in (0, 429, 500, 503, 524):
            with patch.object(remote, 'request', side_effect=[(status, b''), (200, b'body')]) as request, \
                    patch.object(pipeline.time, 'sleep') as sleep:
                self.assertEqual(b'body', remote.get('probe.jar'))
                self.assertEqual(2, request.call_count)
                sleep.assert_called_once()
        for status in (401, 403):
            with patch.object(remote, 'request', return_value=(status, b'')) as request:
                with self.assertRaises(ValueError): remote.get('probe.jar')
                request.assert_called_once()
        with patch.object(remote, 'request', return_value=(404, b'')):
            self.assertIsNone(remote.get('probe.jar'))
        with patch.object(remote, 'request', return_value=(503, b'')) as request, patch.object(pipeline.time, 'sleep'):
            with self.assertRaises(ValueError): remote.get('probe.jar')
            self.assertEqual(4, request.call_count)

    def test_publish_preflight_and_put_readback_recover_and_reuse_identical_files(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            file = root / 'maven/probe.jar'
            file.parent.mkdir(parents=True)
            file.write_bytes(b'fixed-body')
            pipeline.write_json(root / 'manifest.json', {})
            pipeline.write_json(root / 'verification.json', {'success': True,
                                'bundle_sha256': pipeline.digest(root / 'manifest.json')})
            plan = {'version': '1.0.0-nightly-20261221-aaaaaaaaaaaa', 'repository': 'nightly', 'source_sha': 'a' * 40}
            manifest = {'library': 'maven/probe.jar', 'files': {'maven/probe.jar': {'sha256': pipeline.digest(file)}}}
            remote = pipeline.Reposilite('nightly')
            with patch.object(pipeline, 'verify_bundle', return_value=(plan, manifest)), \
                    patch.object(pipeline, 'Reposilite', return_value=remote), \
                    patch.object(remote, 'request', side_effect=[(503, b''), (200, b'fixed-body'), (200, b'fixed-body')]) as request, \
                    patch.object(pipeline.time, 'sleep'), \
                    patch.dict(os.environ, {'REPOSILITE_NAME': 'fixture', 'REPOSILITE_TOKEN': 'fixture'}):
                pipeline.publish(SimpleNamespace(bundle=root, verification=root / 'verification.json', repository='nightly',
                                                destination=root / 'receipt.json'))
                self.assertTrue(all(call.args[0] == 'GET' for call in request.call_args_list))
                self.assertEqual('reused', json.loads((root / 'receipt.json').read_text())['files']['maven/probe.jar'])
            with patch.object(remote, 'request', side_effect=[(404, b''), (524, b''), (503, b''), (200, b'body')]), \
                    patch.object(pipeline.time, 'sleep'):
                self.assertEqual('uploaded', remote.put('other.jar', b'body'))

    def test_republish_same_version_reuses_fixed_files_and_metadata(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            version = '1.0.0-nightly-20261221-aaaaaaaaaaaa'
            base = 'maven/cn/kycraft/lattice/lattice/1.0.0-nightly-20261221-aaaaaaaaaaaa'
            jar = f'{base}/lattice-{version}.jar'
            pom = f'{base}/lattice-{version}.pom'
            metadata_path = 'maven/cn/kycraft/lattice/lattice/maven-metadata.xml'
            contents = {jar: b'fixed-jar', pom: b'fixed-pom', metadata_path: metadata(version)}
            files = {}
            stored = {}
            puts = []

            class Handler(BaseHTTPRequestHandler):
                def log_message(self, *args):
                    pass

                def do_GET(self):
                    key = self.path.lstrip('/')
                    if key not in files:
                        self.send_response(404)
                        self.end_headers()
                        return
                    self.send_response(200)
                    self.end_headers()
                    self.wfile.write(files[key])

                def do_PUT(self):
                    key = self.path.lstrip('/')
                    puts.append(key)
                    files[key] = self.rfile.read(int(self.headers['Content-Length']))
                    self.send_response(200)
                    self.end_headers()

            for path, data in contents.items():
                target = root / path
                target.parent.mkdir(parents=True, exist_ok=True)
                target.write_bytes(data)
            manifest = {'library': jar, 'files': {
                path: {'sha256': pipeline.bytes_digest(data)} for path, data in contents.items()}}
            pipeline.write_json(root / 'manifest.json', manifest)
            pipeline.write_json(root / 'verification.json', {
                'success': True, 'bundle_sha256': pipeline.digest(root / 'manifest.json')})
            plan = {'version': version, 'repository': 'nightly', 'source_sha': 'a' * 40}
            server = ThreadingHTTPServer(('127.0.0.1', 0), Handler)
            worker = Thread(target=server.serve_forever, daemon=True)
            worker.start()
            try:
                remote = pipeline.Reposilite('nightly', 'name', 'token')
                remote.base = f'http://127.0.0.1:{server.server_port}/'
                args = SimpleNamespace(bundle=root, verification=root / 'verification.json',
                                       repository='nightly', destination=root / 'receipt.json')
                with patch.object(pipeline, 'verify_bundle', return_value=(plan, manifest)), \
                        patch.object(pipeline, 'Reposilite', return_value=remote), \
                        patch.dict(os.environ, {'REPOSILITE_NAME': 'name', 'REPOSILITE_TOKEN': 'token'}):
                    pipeline.publish(args)
                    receipt = json.loads(args.destination.read_text())
                    self.assertEqual('complete', receipt['status'])
                    self.assertEqual('uploaded', receipt['files'][jar])
                    self.assertEqual('uploaded', receipt['files'][pom])
                    self.assertEqual({path.removeprefix('maven/') for path in contents}, set(files))
                    first_puts = list(puts)
                    stored[metadata_path] = files[metadata_path.removeprefix('maven/')]
                    # A second nightly build regenerates metadata with a new timestamp.
                    rebuilt = metadata(version).replace(b'20261130000000', b'20261201010101')
                    (root / metadata_path).write_bytes(rebuilt)
                    manifest['files'][metadata_path] = {'sha256': pipeline.bytes_digest(rebuilt)}
                    pipeline.write_json(root / 'manifest.json', manifest)
                    pipeline.write_json(root / 'verification.json', {
                        'success': True, 'bundle_sha256': pipeline.digest(root / 'manifest.json')})
                    pipeline.publish(args)
                    receipt = json.loads(args.destination.read_text())
                    self.assertEqual('complete', receipt['status'])
                    self.assertEqual('reused', receipt['files'][jar])
                    self.assertEqual('reused', receipt['files'][pom])
                    self.assertEqual(first_puts, puts)
                    self.assertEqual(stored[metadata_path], files[metadata_path.removeprefix('maven/')])
                    self.assertEqual(metadata(version), files[metadata_path.removeprefix('maven/')])
            finally:
                server.shutdown()
                server.server_close()
                worker.join()

    def test_assembly_updates_checksums_and_rejects_tampering(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            plan = {'source_sha': 'a' * 40, 'version': '1.0.0-beta.3'}
            repository = root / 'repository'
            for group, artifact in pipeline.COORDINATES:
                folder = repository / pipeline.coordinate_path(group, artifact, plan['version'])
                folder.mkdir(parents=True)
                (folder / f'{artifact}-{plan["version"]}.pom').write_text(
                    '<project xmlns="http://maven.apache.org/POM/4.0.0">'
                    f'<version>{plan["version"]}</version></project>')
            jar = repository / pipeline.library_path(plan)
            with ZipFile(jar, 'w') as archive:
                archive.writestr('cn/kycraft/lattice/Lattice.class', b'test-fixture')
                archive.writestr('META-INF/neoforge.mods.toml',
                                 '[[mods]]\nmodId="lattice"\nversion="1.0.0-beta.3"\n')
                for name in ['lattice.mixins.json', 'lattice_create.mixins.json', 'lattice_iris.mixins.json']:
                    archive.writestr(name, '{}')
                for name in RENDERING_ENTRIES:
                    archive.writestr(name, b'fixture')
            Path(str(jar) + '.sha1').write_text('stale-checksum')
            native_artifacts = root / 'native-artifacts'
            for platform, filename in pipeline.PLATFORMS.items():
                native = native_artifacts / f'native-{platform}'
                file = native / 'native' / platform / filename
                file.parent.mkdir(parents=True)
                file.write_bytes(synthetic_native(platform))
                native_hash = pipeline.native_input_hash(platform)
                reused = platform == 'windows-x86_64'
                manifest_extra = {
                    'schema': pipeline.NATIVE_MANIFEST_SCHEMA, 'native_input_hash': native_hash,
                    'fingerprint': native_hash, 'reused': reused,
                }
                if reused:
                    manifest_extra.update(
                        source_run_url=f'https://github.com/{pipeline.source_repository()}/actions/runs/99',
                        source_commit='b' * 40, source_repository=pipeline.source_repository(),
                        source_event='schedule', source_trusted=True,
                        verified_at=pipeline.utc_timestamp(),
                    )
                pipeline.write_json(native / 'native-manifest.json',
                                    dict(plan, platform=platform, sha256=pipeline.digest(file),
                                         **manifest_extra))
            args = SimpleNamespace(plan='unused', destination=root / 'bundle',
                                   repository=repository, natives=[native_artifacts])
            with patch.object(pipeline, 'read_plan', return_value=plan):
                pipeline.assemble(args)
                pipeline.verify_bundle(args.destination)
                final = args.destination / 'maven' / pipeline.library_path(plan)
                self.assertEqual(hashlib.sha1(final.read_bytes()).hexdigest(),
                                 Path(str(final) + '.sha1').read_text())
                self.assertEqual(final.read_bytes(),
                                 (args.destination / 'downloads/lattice-1.0.0-beta.3-all.jar').read_bytes())
                bundle_manifest = json.loads((args.destination / 'manifest.json').read_text())
                self.assertTrue(bundle_manifest['natives']['windows-x86_64']['reused'])
                self.assertFalse(bundle_manifest['natives']['linux-x86_64']['reused'])
                self.assertEqual(f'https://github.com/{pipeline.source_repository()}/actions/runs/99',
                                 bundle_manifest['natives']['windows-x86_64']['source_run_url'])
                second = root / 'second-bundle'
                with patch.dict(os.environ, {'GITHUB_RUN_ID': '100', 'GITHUB_RUN_ATTEMPT': '2'}):
                    pipeline.assemble(SimpleNamespace(**dict(vars(args), destination=second)))
                fixed = [p for p in (args.destination / 'maven').rglob('*') if p.is_file()]
                for file in fixed:
                    self.assertEqual(file.read_bytes(), (second / 'maven' / file.relative_to(args.destination / 'maven')).read_bytes())
                pipeline.assemble(args)
                pipeline.verify_bundle(args.destination)
                with ZipFile(final) as archive:
                    self.assertEqual(sorted(archive.namelist()), archive.namelist())
                    self.assertTrue(all(info.date_time == (1980, 1, 1, 0, 0, 0) for info in archive.infolist()))
                final.write_bytes(b'corrupted-after-verification')
                with self.assertRaises(ValueError):
                    pipeline.verify_bundle(args.destination)

    def test_metadata_preserves_history_and_does_not_downgrade_latest(self):
        old = metadata('1.0.1-release')
        merged = pipeline.merge_metadata(old, metadata('1.0.0-release'))
        root = ET.fromstring(merged)
        self.assertEqual('1.0.1-release', root.findtext('versioning/latest'))
        self.assertEqual(['1.0.1-release', '1.0.0-release'],
                         [n.text for n in root.findall('versioning/versions/version')])
        self.assertEqual(merged, pipeline.merge_metadata(merged, metadata('1.0.0-release')))
        rebuilt = metadata('1.0.1-release').replace(b'20261130000000', b'20261231000000')
        self.assertEqual(merged, pipeline.merge_metadata(merged, rebuilt))
        self.assertGreater(pipeline.version_key('1.0.0-beta.10'), pipeline.version_key('1.0.0-beta.9'))

    def test_nightly_metadata_latest_follows_publication_order(self):
        old_version = '1.0.0-nightly-20261217-e23e3a57a829'
        new_version = '1.0.0-nightly-20261221-7f9a7ec69220'
        old = metadata(old_version).replace(b'20261130000000', b'20261217035400')
        template = metadata(new_version).replace(b'20261130000000', b'20261220235600')
        merged = pipeline.merge_metadata(old, template)
        root = ET.fromstring(merged)
        self.assertEqual(new_version, root.findtext('versioning/latest'))
        self.assertEqual(new_version, root.findtext('versioning/release'))
        self.assertEqual([old_version, new_version],
                         [n.text for n in root.findall('versioning/versions/version')])
        self.assertEqual('20261220235600', root.findtext('versioning/lastUpdated'))
        # Republishing the already-present older nightly keeps latest at new.
        replayed = pipeline.merge_metadata(merged, metadata(old_version))
        self.assertEqual(merged, replayed)
        self.assertEqual(new_version, ET.fromstring(replayed).findtext('versioning/latest'))
        # Republishing the same version is idempotent.
        self.assertEqual(merged, pipeline.merge_metadata(merged, template))

    def test_metadata_rejects_another_coordinate(self):
        with self.assertRaises(ValueError):
            pipeline.merge_metadata(metadata('1.0.0-beta.1'),
                                    metadata('1.0.0-beta.2').replace(b'<artifactId>lattice<', b'<artifactId>other<'))

    def test_only_main_library_uses_a_branded_coordinate(self):
        self.assertEqual({
            'library': 'lattice',
            'inject': 'inject',
            'utils': 'utils',
            'resource-compiler': 'resource-compiler',
            'shader': 'shader',
        }, pipeline.LIB_LATTICE_ARTIFACTS)
        plan = {'source_sha': 'a' * 40, 'version': '1.0.0-nightly-20261221-abcdef123456',
                'channel': 'nightly', 'serial': '1', 'build_id': '105.1-abcdef123456',
                'nightly_date': '20261221'}
        self.assertEqual(
            'cn/kycraft/lattice/lattice/1.0.0-nightly-20261221-abcdef123456/'
            'lattice-1.0.0-nightly-20261221-abcdef123456.jar',
            pipeline.library_path(plan))
        self.assertIn('-PlatticeSourceSha=' + plan['source_sha'], pipeline.properties(plan))
        self.assertIn('-PlatticeNightlyDate=20261221', pipeline.properties(plan))
        for channel in ('alpha', 'beta', 'rc', 'release'):
            channel_properties = pipeline.properties(dict(plan, channel=channel))
            self.assertNotIn('-PlatticeNightlyDate=20261221', channel_properties)

    def test_nightly_version_and_plan_require_utc_build_date(self):
        self.assertTrue(pipeline.is_nightly_version('1.0.0-nightly-20261221-abcdef123456'))
        self.assertGreater(
            pipeline.version_key('1.0.0-nightly-20261221-000000000000'),
            pipeline.version_key('1.0.0-nightly-20261220-ffffffffffff'))
        for invalid in (
                '1.0.0-nightly-abcdef123456',
                '1.0.0-nightly-2026122-abcdef123456',
                '1.0.0-nightly-20260230-abcdef123456',
                '1.0.0-nightly-20261221-ABCDEF123456',
                '1.0.0-internal-20261221-abcdef123456'):
            self.assertFalse(pipeline.is_nightly_version(invalid), invalid)

        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            head = 'a' * 40

            def write_plan(**overrides):
                plan = {'channel': 'nightly', 'repository': 'nightly', 'source_sha': head,
                        'version': f'1.0.0-nightly-20261221-{head[:12]}',
                        'build_id': head, 'serial': '1', 'nightly_date': '20261221'}
                plan.update(overrides)
                path = root / 'plan.json'
                pipeline.write_json(path, plan)
                return path

            with patch.object(pipeline.subprocess, 'check_output', return_value=head + '\n'):
                self.assertEqual(pipeline.read_plan(write_plan())['nightly_date'], '20261221')
                internal = write_plan(channel='internal', repository='internal',
                                      version=f'1.0.0-internal-20261221-{head[:12]}')
                self.assertEqual(pipeline.read_plan(internal)['channel'], 'internal')
                for overrides in (
                        {'version': '1.0.0-nightly-aaaaaaaaaaaa'},
                        {'version': '1.0.0-nightly-20260230-aaaaaaaaaaaa', 'nightly_date': '20260230'},
                        {'nightly_date': '20261220'},
                        {'nightly_date': '20260230'},
                        {'version': '1.0.0-nightly-20261221-bbbbbbbbbbbb'},
                        {'channel': 'internal', 'repository': 'internal',
                         'version': '1.0.0-internal-aaaaaaaaaaaa'}):
                    with self.assertRaises(ValueError, msg=str(overrides)):
                        pipeline.read_plan(write_plan(**overrides))

                plan = {'channel': 'nightly', 'serial': '1', 'build_id': head,
                        'source_sha': head, 'nightly_date': '20261221'}
                self.assertIn('-PlatticeNightlyDate=20261221', pipeline.properties(plan))
                with self.assertRaises(ValueError):
                    pipeline.properties(dict(plan, nightly_date='20260230'))
                with self.assertRaises(ValueError):
                    pipeline.properties({key: value for key, value in plan.items() if key != 'nightly_date'})

    def test_prepare_computes_utc_date_once_and_passes_it_to_gradle(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            head = 'a' * 40
            calls = []

            def fake_gradle(args, **kwargs):
                calls.append(args)
                properties = {}
                for arg in args:
                    if arg.startswith('-P') and '=' in arg:
                        key, value = arg[2:].split('=', 1)
                        properties[key] = value
                date = properties.get('latticeNightlyDate')
                pipeline.write_json(Path(properties['latticeCiPlanFile']), {
                    'version': f'1.0.0-nightly-{date}-{head[:12]}',
                    'channel': properties['channel'],
                    'repository': pipeline.REPOSITORIES[properties['channel']],
                    'nightly_date': date,
                })

            output_file = root / 'github-output'
            args = SimpleNamespace(channel='nightly', serial='1', destination=str(root / 'plan'))
            with patch.object(pipeline.subprocess, 'check_output', return_value=head + '\n'), \
                    patch.object(pipeline, 'gradle', side_effect=fake_gradle), \
                    patch.object(pipeline, 'utc_now',
                                 return_value=datetime(2026, 12, 21, 23, 59, 59, tzinfo=timezone.utc)), \
                    patch.dict(os.environ, {'GITHUB_OUTPUT': str(output_file)}):
                pipeline.prepare(args)
            self.assertEqual(len(calls), 1)
            self.assertIn('-PlatticeNightlyDate=20261221', calls[0])
            plan = json.loads((root / 'plan/plan.json').read_text())
            self.assertEqual(plan['version'], '1.0.0-nightly-20261221-aaaaaaaaaaaa')
            self.assertEqual(plan['nightly_date'], '20261221')
            self.assertFalse((root / 'plan/gradle-plan.json').exists())

            def outdated_gradle(args, **kwargs):
                properties = {}
                for arg in args:
                    if arg.startswith('-P') and '=' in arg:
                        key, value = arg[2:].split('=', 1)
                        properties[key] = value
                pipeline.write_json(Path(properties['latticeCiPlanFile']), {
                    'version': f'1.0.0-nightly-{head[:12]}',
                    'channel': properties['channel'],
                    'repository': pipeline.REPOSITORIES[properties['channel']],
                    'nightly_date': properties['latticeNightlyDate'],
                })

            with patch.object(pipeline.subprocess, 'check_output', return_value=head + '\n'), \
                    patch.object(pipeline, 'gradle', side_effect=outdated_gradle), \
                    patch.object(pipeline, 'utc_now',
                                 return_value=datetime(2026, 12, 21, 23, 59, 59, tzinfo=timezone.utc)):
                with self.assertRaisesRegex(ValueError, 'UTC build date'):
                    pipeline.prepare(SimpleNamespace(channel='nightly', serial='1',
                                                     destination=str(root / 'bad-plan')))

    def test_channels_use_current_repository_slugs(self):
        self.assertEqual({
            'nightly': 'nightly',
            'alpha': 'snapshots',
            'beta': 'snapshots',
            'rc': 'snapshots',
            'internal': 'internal',
            'release': 'releases',
        }, pipeline.REPOSITORIES)

    def test_repository_client_uses_maven_route(self):
        self.assertEqual(
            'https://maven.kycraft.cn/maven/nightly/',
            pipeline.Reposilite('nightly').base,
        )

    def test_server_owned_checksum_sidecars_are_identified(self):
        for suffix in ('.md5', '.sha1', '.sha256', '.sha512'):
            self.assertTrue(pipeline.checksum_sidecar(f'artifact.jar{suffix}'))
        self.assertFalse(pipeline.checksum_sidecar('artifact.jar'))
        self.assertFalse(pipeline.checksum_sidecar('artifact.pom'))

    def test_http_upload_resume_conflict_and_timeout(self):
        files, puts = {}, []

        class Handler(BaseHTTPRequestHandler):
            def log_message(self, *args):
                pass

            def do_GET(self):
                if self.path not in files:
                    self.send_response(404)
                    self.end_headers()
                    return
                self.send_response(200)
                self.end_headers()
                self.wfile.write(files[self.path])

            def do_PUT(self):
                self.assert_header = self.headers.get('Authorization') is not None
                puts.append(self.path)
                if self.path in files:
                    self.send_response(409)
                else:
                    files[self.path] = self.rfile.read(int(self.headers['Content-Length']))
                    self.send_response(200)
                self.end_headers()

        server = ThreadingHTTPServer(('127.0.0.1', 0), Handler)
        worker = Thread(target=server.serve_forever, daemon=True)
        worker.start()
        try:
            remote = pipeline.Reposilite('nightly', 'test-name', 'synthetic-test-value')
            remote.base = f'http://127.0.0.1:{server.server_port}/'
            self.assertEqual('uploaded', remote.put('lib/test.jar', b'fixed-binary'))
            self.assertEqual('reused', remote.put('lib/test.jar', b'fixed-binary'))
            self.assertEqual(['lib/test.jar'], [p.lstrip('/') for p in puts])
            with self.assertRaises(ValueError):
                remote.put('lib/test.jar', b'conflicting-binary')
            # A timeout after the server stored a file must not cause a second upload.
            request = remote.request

            def timeout(method, path, data=None, checksums=False):
                status, result = request(method, path, data, checksums)
                return (0, b'') if method == 'PUT' else (status, result)

            with patch.object(remote, 'request', side_effect=timeout):
                self.assertEqual('uploaded', remote.put('lib/timeout.jar', b'complete-after-timeout'))
            self.assertEqual(2, len(puts))
            # Cloudflare can report an origin timeout after the PUT was stored.
            def gateway_timeout(method, path, data=None, checksums=False):
                status, result = request(method, path, data, checksums)
                return (524, b'') if method == 'PUT' else (status, result)

            with patch.object(remote, 'request', side_effect=gateway_timeout):
                self.assertEqual('uploaded', remote.put('lib/gateway.jar', b'stored-before-524'))
            self.assertEqual(3, len(puts))
        finally:
            server.shutdown()
            server.server_close()
            worker.join()

    def test_gate_rejects_evidence_for_different_binary(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            (root / 'manifest.json').write_text('{}')
            evidence = root / 'evidence'
            evidence.mkdir()
            pipeline.write_json(evidence / 'consumer.json', {
                'check': 'consumer', 'success': True, 'source_sha': 'a' * 40,
                'version': '1.0.0-beta.3', 'bundle_sha256': 'wrong-binary'})
            args = type('Args', (), {'bundle': root, 'evidence': evidence,
                                    'destination': root / 'verified.json',
                                    'client_combinations': 'none,create,iris,create-iris'})()
            with patch.object(pipeline, 'verify_bundle', return_value=({'source_sha': 'a' * 40,
                                                                       'version': '1.0.0-beta.3'}, {})):
                with self.assertRaises(ValueError):
                    pipeline.gate(args)
            self.assertFalse((root / 'verified.json').exists())

    def test_client_check_uses_process_result_without_evidence_artifact(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            fixture = root / '.github/ci/fixtures/client'
            result = fixture / 'run/result.json'
            result.parent.mkdir(parents=True)
            plan = {'source_sha': 'a' * 40, 'version': '1.0.0-beta.3'}

            def run_client(*args, **kwargs):
                pipeline.write_json(result, {
                    'success': True, 'compat': 'create',
                    'renderer': 'test-renderer', 'gl': '4.5'})

            with patch.object(pipeline, 'ROOT', root), \
                    patch.object(pipeline, 'verify_bundle', return_value=(plan, {'library': 'test.jar'})), \
                    patch.object(pipeline, 'gradle', side_effect=run_client):
                pipeline.client_check(SimpleNamespace(compat='create', bundle=root))

            self.assertFalse((root / 'evidence-client-create.json').exists())

    def test_gate_records_client_matrix_success_without_client_artifacts(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            manifest = root / 'manifest.json'
            manifest.write_text('{}')
            evidence = root / 'evidence'
            evidence.mkdir()
            plan = {'source_sha': 'a' * 40, 'version': '1.0.0-beta.3'}
            common = {
                'success': True,
                'source_sha': plan['source_sha'],
                'version': plan['version'],
                'bundle_sha256': pipeline.digest(manifest),
            }
            for check in ['consumer', *[f'native:{platform}' for platform in pipeline.PLATFORMS]]:
                pipeline.write_json(evidence / f'{check.replace(":", "-")}.json',
                                    dict(common, check=check))
            args = SimpleNamespace(
                bundle=root,
                evidence=evidence,
                destination=root / 'verification.json',
                client_combinations='none',
            )
            with patch.object(pipeline, 'verify_bundle', return_value=(plan, {})):
                with self.assertRaises(ValueError):
                    pipeline.gate(SimpleNamespace(**dict(vars(args), client_combinations='none,create')))
                pipeline.gate(args)
            result = json.loads((root / 'verification.json').read_text())
            self.assertEqual({
                'client:none', 'consumer', 'native:linux-x86_64', 'native:macos-aarch64',
                'native:windows-x86_64',
            }, set(result['checks']))

    def test_native_input_hash_stability_sensitivity_and_exclusions(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            base = create_native_source_tree(root)
            probe_dir = create_probe_tree(root)
            linux = pipeline.native_input_hash('linux-x86_64', root)
            self.assertEqual(linux, pipeline.native_input_hash('linux-x86_64', root))
            self.assertNotEqual(linux, pipeline.native_input_hash('macos-aarch64', root))
            self.assertNotEqual(linux, pipeline.native_input_hash('windows-x86_64', root))
            for relative in ['lattice_box3d_jni.c', 'CMakeLists.txt', 'box3d/CMakeLists.txt',
                             'box3d/src/CMakeLists.txt', 'box3d/src/core.c', 'box3d/src/core.h',
                             'box3d/src/wide.inl', 'box3d/include/box3d/box3d.h']:
                path = base / relative
                original = path.read_bytes()
                path.write_bytes(original + b'changed')
                self.assertNotEqual(linux, pipeline.native_input_hash('linux-x86_64', root), relative)
                path.write_bytes(original)
            for relative in ['README.md', 'BOX3D_SOURCES.json', 'box3d/LICENSE']:
                path = base / relative
                path.write_text('changed')
                self.assertEqual(linux, pipeline.native_input_hash('linux-x86_64', root), relative)
            build_script = root / 'modules/modelling/build.gradle'
            original_script = build_script.read_text()
            for change in [original_script.replace('Release', 'Debug'),
                           original_script.replace('args ', 'args "-DCMAKE_C_FLAGS=-DNEW_DEFINE", '),
                           original_script.replace('linux-x86_64', 'custom-classifier')]:
                build_script.write_text(change)
                self.assertNotEqual(linux, pipeline.native_input_hash('linux-x86_64', root))
            build_script.write_text(original_script + '// unrelated publishing comment\n')
            self.assertEqual(linux, pipeline.native_input_hash('linux-x86_64', root))
            build_script.write_bytes(original_script.encode().replace(b'\n', b'\r\n'))
            self.assertEqual(linux, pipeline.native_input_hash('linux-x86_64', root))
            build_script.write_text(original_script)
            # CRLF/LF checkout differences must not change the fingerprint.
            core = base / 'box3d/src/core.c'
            original = core.read_bytes()
            core.write_bytes(original.replace(b'\n', b'\r\n'))
            self.assertEqual(linux, pipeline.native_input_hash('linux-x86_64', root))
            core.write_bytes(original)
            probe_hash = pipeline.probe_fingerprint(root)
            self.assertEqual(probe_hash, pipeline.probe_fingerprint(root))
            (probe_dir / 'build').mkdir()
            (probe_dir / 'build/ignored.txt').write_text('ignored')
            self.assertEqual(probe_hash, pipeline.probe_fingerprint(root))
            (probe_dir / 'build.gradle').write_text("plugins { id 'java' }\n")
            self.assertNotEqual(probe_hash, pipeline.probe_fingerprint(root))
            repository_code = pipeline.repository_cache_code()
            self.assertEqual(64, len(repository_code))
            self.assertTrue(pipeline.native_cache_key('linux-x86_64').startswith(
                f'lattice-native-linux-x86_64-v1-{repository_code}-'))
            self.assertTrue(pipeline.native_cache_key('windows-x86_64').startswith(
                f'lattice-native-windows-x86_64-v2-{repository_code}-'))
            self.assertEqual(64, len(pipeline.native_cache_key('linux-x86_64').rsplit('-', 1)[1]))
            self.assertEqual(64, len(pipeline.native_cache_key('windows-x86_64').rsplit('-', 1)[1]))

    def test_evidence_fingerprint_stability_and_sensitivity(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            probe = create_probe_tree(root)
            jar = write_bundle_jar(root / 'library.jar')
            base = pipeline.evidence_fingerprint('linux-x86_64', jar, root)
            self.assertEqual(base, pipeline.evidence_fingerprint('linux-x86_64', jar, root))
            self.assertNotEqual(base, pipeline.evidence_fingerprint('macos-aarch64', jar, root))
            self.assertNotEqual(base, pipeline.evidence_fingerprint('windows-x86_64', jar, root))
            natives = {p: synthetic_native(p) for p in pipeline.PLATFORMS}
            natives['linux-x86_64'] = synthetic_native('linux-x86_64') + b'extra'
            write_bundle_jar(jar, natives=natives)
            changed_native = pipeline.evidence_fingerprint('linux-x86_64', jar, root)
            self.assertNotEqual(base, changed_native)
            write_bundle_jar(jar)
            bindings = {name: b'class:' + name.encode() for name in pipeline.EVIDENCE_BINDING_CLASSES}
            bindings[pipeline.EVIDENCE_BINDING_CLASSES[0]] += b'changed'
            write_bundle_jar(jar, bindings=bindings)
            self.assertNotEqual(base, pipeline.evidence_fingerprint('linux-x86_64', jar, root))
            write_bundle_jar(jar)
            (probe / 'src/main/java/probe/NativeProbe.java').write_text('class Other {}\n')
            self.assertNotEqual(base, pipeline.evidence_fingerprint('linux-x86_64', jar, root))
            with patch.object(pipeline, 'VERIFICATION_VERSION', pipeline.VERIFICATION_VERSION + 1):
                self.assertNotEqual(base, pipeline.evidence_fingerprint('linux-x86_64', jar, root))
            repository_code = pipeline.repository_cache_code()
            self.assertTrue(pipeline.evidence_cache_key('macos-aarch64', base).startswith(
                f'lattice-evidence-macos-aarch64-v1-{repository_code}-'))
            self.assertTrue(pipeline.evidence_cache_key('linux-x86_64', base).startswith(
                f'lattice-evidence-linux-x86_64-v1-{repository_code}-'))
            self.assertTrue(pipeline.evidence_cache_key('windows-x86_64', base).startswith(
                f'lattice-evidence-windows-x86_64-v2-{repository_code}-'))

    def test_native_restore_validates_manifest_and_reuses_provenance(self):
        platform = 'linux-x86_64'
        fingerprint = pipeline.native_input_hash(platform)
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            cache = root / 'cache' / platform
            data = synthetic_native(platform)
            file = cache / 'native' / platform / pipeline.PLATFORMS[platform]
            file.parent.mkdir(parents=True)
            file.write_bytes(data)
            manifest = {
                'schema': pipeline.NATIVE_MANIFEST_SCHEMA, 'platform': platform,
                'source_sha': 'a' * 40, 'version': '1.0.0-nightly-20261221-aaaaaaaaaaaa',
                'sha256': pipeline.bytes_digest(data), 'native_input_hash': fingerprint,
                'fingerprint': fingerprint, 'reused': False, 'source_commit': 'a' * 40,
                'source_run_url': f'https://github.com/{pipeline.source_repository()}/actions/runs/7',
                'source_repository': pipeline.source_repository(),
                'source_event': 'workflow_dispatch', 'source_trusted': True,
                'verified_at': pipeline.utc_timestamp(),
            }
            manifest_path = cache / 'native-manifest.json'
            pipeline.write_json(manifest_path, manifest)
            restored = pipeline.restore_native_platform(platform, cache, root / 'out')
            self.assertTrue(restored['reused'])
            self.assertEqual(fingerprint, restored['native_input_hash'])
            self.assertEqual(fingerprint, restored['fingerprint'])
            self.assertEqual(manifest['source_run_url'], restored['source_run_url'])
            self.assertEqual(manifest['source_commit'], restored['source_commit'])
            self.assertEqual(manifest['verified_at'], restored['verified_at'])
            target = root / 'out' / platform / 'native' / platform / pipeline.PLATFORMS[platform]
            self.assertEqual(data, target.read_bytes())
            for mutate in [
                lambda m: m.update(native_input_hash='0' * 64),
                lambda m: m.update(source_trusted=False),
                lambda m: m.update(source_event='pull_request'),
                lambda m: m.pop('source_run_url'),
                lambda m: m.update(source_run_url='https://example.com/run'),
            ]:
                candidate = json.loads(json.dumps(manifest))
                mutate(candidate)
                pipeline.write_json(manifest_path, candidate)
                with self.assertRaises(ValueError):
                    pipeline.restore_native_platform(platform, cache, root / 'out2')
            pipeline.write_json(manifest_path, manifest)
            file.write_bytes(data + b'tamper')
            with self.assertRaises(ValueError):
                pipeline.restore_native_platform(platform, cache, root / 'out3')

    def test_native_restore_outputs_missed_platforms_json(self):
        platform = 'linux-x86_64'
        fingerprint = pipeline.native_input_hash(platform)
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            cache = root / 'cache' / platform
            data = synthetic_native(platform)
            file = cache / 'native' / platform / pipeline.PLATFORMS[platform]
            file.parent.mkdir(parents=True)
            file.write_bytes(data)
            pipeline.write_json(cache / 'native-manifest.json', {
                'schema': pipeline.NATIVE_MANIFEST_SCHEMA, 'platform': platform,
                'sha256': pipeline.bytes_digest(data), 'native_input_hash': fingerprint,
                'fingerprint': fingerprint, 'reused': False, 'source_commit': 'a' * 40,
                'source_run_url': f'https://github.com/{pipeline.source_repository()}/actions/runs/7',
                'source_repository': pipeline.source_repository(),
                'source_event': 'schedule', 'source_trusted': True,
                'verified_at': pipeline.utc_timestamp(), 'source_sha': 'a' * 40,
                'version': '1.0.0-nightly-20261221-aaaaaaaaaaaa',
            })
            output_file = root / 'github-output.txt'
            args = SimpleNamespace(destination=str(root / 'restored'), cache_root=str(root / 'cache'),
                                   hits='linux-x86_64=true,windows-x86_64=false,macos-aarch64=false',
                                   trusted='true')
            with patch.dict(os.environ, {'GITHUB_OUTPUT': str(output_file),
                                         'GITHUB_EVENT_NAME': 'workflow_dispatch'}):
                pipeline.native_restore(args)
            values = dict(line.split('=', 1) for line in output_file.read_text().splitlines())
            self.assertEqual('true', values['hit_linux_x86_64'])
            self.assertEqual('false', values['hit_windows_x86_64'])
            self.assertEqual(['windows-x86_64', 'macos-aarch64'], json.loads(values['missed_platforms']))
            self.assertEqual(['windows-x86_64', 'macos-aarch64'],
                             json.loads((root / 'restored/missed-platforms.json').read_text()))
            # Untrusted runs ignore cache hits entirely.
            output_file.unlink()
            args.trusted = 'false'
            with patch.dict(os.environ, {'GITHUB_OUTPUT': str(output_file),
                                         'GITHUB_EVENT_NAME': 'workflow_dispatch'}):
                pipeline.native_restore(args)
            values = dict(line.split('=', 1) for line in output_file.read_text().splitlines())
            self.assertEqual(['linux-x86_64', 'windows-x86_64', 'macos-aarch64'],
                             json.loads(values['missed_platforms']))

    def test_native_keys_json_schema(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            output_file = root / 'github-output.txt'
            destination = root / 'native-keys.json'
            args = SimpleNamespace(destination=str(destination))
            with patch.dict(os.environ, {'GITHUB_OUTPUT': str(output_file)}):
                pipeline.native_keys(args)
            result = json.loads(destination.read_text())
            self.assertEqual(pipeline.NATIVE_MANIFEST_SCHEMA, result['schema'])
            self.assertEqual(set(pipeline.PLATFORMS), set(result['natives']))
            for platform, entry in result['natives'].items():
                self.assertEqual(64, len(entry['native_input_hash']))
                version = 'v2' if platform == 'windows-x86_64' else 'v1'
                self.assertEqual(
                    f'lattice-native-{platform}-{version}-{pipeline.repository_cache_code()}-{entry["native_input_hash"]}',
                    entry['key'])
            values = dict(line.split('=', 1) for line in output_file.read_text().splitlines())
            self.assertEqual(result['natives']['linux-x86_64']['key'], values['key_linux_x86_64'])

    def test_evidence_restore_emits_reused_evidence_and_misses(self):
        bundle = None
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            bundle = root / 'bundle'
            bundle.mkdir()
            (bundle / 'manifest.json').write_text('{}')
            jar = write_bundle_jar(bundle / 'library.jar')
            plan = {'source_sha': 'a' * 40, 'version': '1.0.0-nightly-20261221-aaaaaaaaaaaa'}
            manifest = {'library': 'library.jar'}
            platform = 'linux-x86_64'
            fingerprint = pipeline.evidence_fingerprint(platform, jar)
            cached = {
                'check': f'native:{platform}', 'success': True,
                'schema': pipeline.VERIFICATION_SCHEMA,
                'verification_version': pipeline.VERIFICATION_VERSION,
                'fingerprint': fingerprint,
                'library_sha256': pipeline.jar_native_sha256(jar, platform),
                'bundle_sha256': 'c' * 64,
                'source_run_url': f'https://github.com/{pipeline.source_repository()}/actions/runs/42',
                'source_commit': 'b' * 40,
                'source_repository': pipeline.source_repository(),
                'source_event': 'schedule', 'source_trusted': True,
                'verified_at': pipeline.utc_timestamp(),
            }
            cache = root / 'cache'
            pipeline.write_json(cache / platform / 'evidence.json', cached)
            output_file = root / 'github-output.txt'
            args = SimpleNamespace(bundle=str(bundle), cache_root=str(cache),
                                   hits='linux-x86_64=true,windows-x86_64=true,macos-aarch64=false',
                                   trusted='true', destination=str(root / 'reused'))
            with patch.object(pipeline, 'verify_bundle', return_value=(plan, manifest)), \
                    patch.dict(os.environ, {'GITHUB_OUTPUT': str(output_file),
                                            'GITHUB_EVENT_NAME': 'workflow_dispatch'}):
                pipeline.evidence_restore(args)
            values = dict(line.split('=', 1) for line in output_file.read_text().splitlines())
            self.assertEqual('true', values['hit_linux_x86_64'])
            self.assertEqual('false', values['hit_windows_x86_64'])
            self.assertEqual(['windows-x86_64', 'macos-aarch64'], json.loads(values['missed_platforms']))
            reused = json.loads((root / 'reused' / platform /
                                 f'jni-evidence-{platform}.json').read_text())
            self.assertEqual('reused', reused['mode'])
            self.assertTrue(reused['success'])
            self.assertEqual(fingerprint, reused['fingerprint'])
            self.assertEqual(cached['library_sha256'], reused['library_sha256'])
            self.assertEqual(cached['source_run_url'], reused['source_run_url'])
            self.assertEqual(cached['source_commit'], reused['source_commit'])
            self.assertEqual(cached['verified_at'], reused['verified_at'])
            # Expired cached evidence is treated as a miss.
            expired = dict(cached)
            expired['verified_at'] = pipeline.utc_timestamp(
                pipeline.utc_now() - timedelta(days=31))
            pipeline.write_json(cache / platform / 'evidence.json', expired)
            output_file.unlink()
            args.destination = str(root / 'reused-expired')
            with patch.object(pipeline, 'verify_bundle', return_value=(plan, manifest)), \
                    patch.dict(os.environ, {'GITHUB_OUTPUT': str(output_file),
                                            'GITHUB_EVENT_NAME': 'workflow_dispatch'}):
                pipeline.evidence_restore(args)
            values = dict(line.split('=', 1) for line in output_file.read_text().splitlines())
            self.assertEqual(['linux-x86_64', 'windows-x86_64', 'macos-aarch64'],
                             json.loads(values['missed_platforms']))

    def _gate_bundle(self, root):
        bundle = root / 'bundle'
        bundle.mkdir()
        (bundle / 'manifest.json').write_text('{}')
        natives = {p: synthetic_native(p) for p in pipeline.PLATFORMS}
        jar = write_bundle_jar(bundle / 'library.jar', natives=natives)
        plan = {'source_sha': 'a' * 40, 'version': '1.0.0-nightly-20261221-aaaaaaaaaaaa'}
        manifest = {'library': 'library.jar'}
        return bundle, jar, plan, manifest, natives

    def _reused_evidence(self, platform, jar, natives, **overrides):
        record = {
            'check': f'native:{platform}', 'mode': 'reused', 'success': True,
            'schema': pipeline.VERIFICATION_SCHEMA,
            'verification_version': pipeline.VERIFICATION_VERSION,
            'fingerprint': pipeline.evidence_fingerprint(platform, jar),
            'library_sha256': pipeline.bytes_digest(natives[platform]),
            'source_run_url': f'https://github.com/{pipeline.source_repository()}/actions/runs/321',
            'source_commit': 'b' * 40, 'source_repository': pipeline.source_repository(),
            'source_event': 'schedule', 'source_trusted': True,
            'verified_at': pipeline.utc_timestamp(),
        }
        record.update(overrides)
        return record

    def _write_gate_evidence(self, root, bundle, jar, plan, natives, mode):
        evidence = root / 'evidence'
        evidence.mkdir(exist_ok=True)
        for file in evidence.glob('*.json'):
            file.unlink()
        bundle_digest = pipeline.digest(bundle / 'manifest.json')
        common = {
            'success': True, 'source_sha': plan['source_sha'],
            'version': plan['version'], 'bundle_sha256': bundle_digest,
        }
        pipeline.write_json(evidence / 'consumer.json', dict(common, check='consumer'))
        if mode == 'fresh':
            for platform in pipeline.PLATFORMS:
                pipeline.write_json(evidence / f'native-{platform}.json',
                                    dict(common, check=f'native:{platform}',
                                         fingerprint=pipeline.evidence_fingerprint(platform, jar),
                                         library_sha256=pipeline.bytes_digest(natives[platform]),
                                         source_run_url='https://github.com/example/run/1'))
        else:
            for platform in pipeline.PLATFORMS:
                pipeline.write_json(evidence / f'native-{platform}.json',
                                    self._reused_evidence(platform, jar, natives))
        return evidence, common

    def test_gate_accepts_fresh_and_reused_with_receipt(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            bundle, jar, plan, manifest, natives = self._gate_bundle(root)
            fresh_evidence, _ = self._write_gate_evidence(root, bundle, jar, plan, natives, 'fresh')
            fresh_args = SimpleNamespace(bundle=bundle, evidence=fresh_evidence,
                                         destination=root / 'fresh.json',
                                         client_combinations='none')
            with patch.object(pipeline, 'verify_bundle', return_value=(plan, manifest)):
                pipeline.gate(fresh_args)
            fresh = json.loads(fresh_args.destination.read_text())
            self.assertTrue(fresh['success'])
            self.assertEqual({p: 'fresh' for p in pipeline.PLATFORMS},
                             {p: v['mode'] for p, v in fresh['native'].items()})
            for value in fresh['native'].values():
                self.assertEqual(64, len(value['fingerprint']))

            reused_evidence, _ = self._write_gate_evidence(root, bundle, jar, plan, natives, 'reused')
            reused_args = SimpleNamespace(bundle=bundle, evidence=reused_evidence,
                                          destination=root / 'reused.json',
                                          client_combinations='none')
            with patch.object(pipeline, 'verify_bundle', return_value=(plan, manifest)):
                pipeline.gate(reused_args)
            reused = json.loads(reused_args.destination.read_text())
            self.assertTrue(reused['success'])
            self.assertEqual({p: 'reused' for p in pipeline.PLATFORMS},
                             {p: v['mode'] for p, v in reused['native'].items()})
            for value in reused['native'].values():
                self.assertEqual(64, len(value['fingerprint']))
                self.assertIn('/actions/runs/321', value['source_run_url'])
                self.assertGreaterEqual(value['age_seconds'], 0)

    def test_gate_rejects_invalid_reused_evidence(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            bundle, jar, plan, manifest, natives = self._gate_bundle(root)
            for platform in pipeline.PLATFORMS:
                record = self._reused_evidence(platform, jar, natives)
                cases = {
                    'fingerprint': dict(fingerprint='0' * 64),
                    'library': dict(library_sha256='0' * 64),
                    'missing': {key: value for key, value in record.items() if key != 'source_run_url'},
                    'untrusted': dict(source_trusted=False),
                    'untrusted_event': dict(source_event='pull_request'),
                    'wrong_repo': dict(source_repository='attacker/fork'),
                    'expired': dict(verified_at=pipeline.utc_timestamp(
                        pipeline.utc_now() - timedelta(days=31))),
                    'schema': dict(schema=pipeline.VERIFICATION_SCHEMA + 1),
                    'version': dict(verification_version=pipeline.VERIFICATION_VERSION + 1),
                    'success': dict(success=False),
                }
                for name, override in cases.items():
                    evidence = root / f'evidence-{platform}-{name}'
                    evidence.mkdir()
                    common = {
                        'success': True, 'source_sha': plan['source_sha'],
                        'version': plan['version'],
                        'bundle_sha256': pipeline.digest(bundle / 'manifest.json'),
                    }
                    for other in pipeline.PLATFORMS:
                        if other != platform:
                            candidate = self._reused_evidence(other, jar, natives)
                        elif name == 'missing':
                            candidate = {key: value for key, value in record.items()
                                         if key != 'source_run_url'}
                        else:
                            candidate = dict(record, **override)
                        pipeline.write_json(evidence / f'native-{other}.json', candidate)
                    pipeline.write_json(evidence / 'consumer.json', dict(common, check='consumer'))
                    args = SimpleNamespace(bundle=bundle, evidence=evidence,
                                           destination=root / f'rejected-{platform}-{name}.json',
                                           client_combinations='none')
                    with patch.object(pipeline, 'verify_bundle', return_value=(plan, manifest)):
                        with self.assertRaises(ValueError, msg=f'{platform}:{name}'):
                            pipeline.gate(args)
                    self.assertFalse(args.destination.exists())

    def test_evidence_keys_json_schema(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            jar = write_bundle_jar(root / 'library.jar')
            output_file = root / 'github-output.txt'
            destination = root / 'evidence-keys.json'
            args = SimpleNamespace(bundle=str(root), destination=str(destination))
            with patch.object(pipeline, 'verify_bundle',
                              return_value=({'source_sha': 'a' * 40, 'version': '1.0.0-nightly-20261221-aaaaaaaaaaaa'},
                                            {'library': 'library.jar'})), \
                    patch.dict(os.environ, {'GITHUB_OUTPUT': str(output_file)}):
                pipeline.evidence_keys(args)
            result = json.loads(destination.read_text())
            self.assertEqual(pipeline.VERIFICATION_SCHEMA, result['schema'])
            self.assertEqual(pipeline.VERIFICATION_VERSION, result['verification_version'])
            self.assertEqual(set(pipeline.PLATFORMS), set(result['evidence']))
            for platform, entry in result['evidence'].items():
                self.assertEqual(pipeline.evidence_fingerprint(platform, jar), entry['fingerprint'])
                version = 'v2' if platform == 'windows-x86_64' else 'v1'
                self.assertEqual(
                    f'lattice-evidence-{platform}-{version}-{pipeline.repository_cache_code()}-{entry["fingerprint"]}',
                    entry['key'])
            values = dict(line.split('=', 1) for line in output_file.read_text().splitlines())
            self.assertEqual(result['evidence']['macos-aarch64']['key'], values['key_macos_aarch64'])

    def test_static_native_binary_validation(self):
        for platform in pipeline.PLATFORMS:
            pipeline.validate_native_binary(platform, synthetic_native(platform))
            with self.assertRaises(ValueError):
                pipeline.validate_native_binary(platform, b'')
            with self.assertRaises(ValueError):
                pipeline.validate_native_binary(platform, b'not-a-library-with-symbol')
        with self.assertRaises(ValueError):
            pipeline.validate_native_binary('linux-x86_64', synthetic_native('macos-aarch64'))
        with self.assertRaises(ValueError):
            pipeline.validate_native_binary('macos-aarch64', synthetic_native('linux-x86_64'))
        with self.assertRaises(ValueError):
            pipeline.validate_native_binary('windows-x86_64', synthetic_native('linux-x86_64'))
        # Architecture mismatch is rejected even when the outer container matches.
        linux = bytearray(synthetic_native('linux-x86_64'))
        struct.pack_into('<H', linux, 18, 183)
        with self.assertRaises(ValueError):
            pipeline.validate_native_binary('linux-x86_64', bytes(linux))


    def test_cache_namespace_follows_repository_rename_without_accepting_old_alias(self):
        with patch.dict(os.environ, {'GITHUB_REPOSITORY': 'LatticeTeam/Lattice'}):
            self.assertEqual('latticeteam/lattice', pipeline.source_repository())
            code = pipeline.repository_cache_code()
            self.assertEqual(64, len(code))
        with patch.dict(os.environ, {'GITHUB_REPOSITORY': 'latticeteam/lattice'}):
            self.assertEqual(code, pipeline.repository_cache_code())
        with patch.dict(os.environ, {'GITHUB_REPOSITORY': 'LatticeTeam/Lattice'}):
            current = pipeline.native_cache_key('linux-x86_64', 'a' * 64)
            self.assertNotEqual(
                f'lattice-native-linux-x86_64-v1-{"a" * 64}', current)
            self.assertTrue(current.endswith('-' + 'a' * 64))
        for retired in ('KasugaLibGroup/KasugaLibNext', 'kasugalibgroup/kasugalibnext'):
            with patch.dict(os.environ, {'GITHUB_REPOSITORY': retired}):
                with self.assertRaisesRegex(ValueError, 'retired|Retired'):
                    pipeline.source_repository()
                with self.assertRaisesRegex(ValueError, 'retired|Retired'):
                    pipeline.repository_cache_code()
        # Cached records from the retired repository alias are never accepted.
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            bundle, jar, plan, manifest, natives = self._gate_bundle(root)
            record = self._reused_evidence('linux-x86_64', jar, natives,
                                           source_repository='KasugaLibGroup/KasugaLibNext')
            with patch.dict(os.environ, {'GITHUB_REPOSITORY': 'LatticeTeam/Lattice'}):
                with self.assertRaisesRegex(ValueError, 'repository'):
                    pipeline.validate_source_provenance(record)
        # Another repository produces a distinct key for identical inputs.
        with patch.dict(os.environ, {'GITHUB_REPOSITORY': 'OtherTeam/Lattice'}):
            self.assertNotEqual(code, pipeline.repository_cache_code())
            self.assertNotEqual(current, pipeline.native_cache_key('linux-x86_64', 'a' * 64))

    def test_publish_preflights_files_concurrently_before_any_write(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            manifest = {'library': 'maven/zz.jar', 'files': {}}
            for name in ('a.jar', 'b.jar', 'c.jar', 'd.jar', 'zz.jar'):
                path = root / 'maven' / name
                path.parent.mkdir(parents=True, exist_ok=True)
                path.write_bytes(('body-' + name).encode())
                manifest['files']['maven/' + name] = {'sha256': pipeline.digest(path)}
            pipeline.write_json(root / 'manifest.json', manifest)
            pipeline.write_json(root / 'verification.json', {
                'success': True, 'bundle_sha256': pipeline.digest(root / 'manifest.json')})
            plan = {'version': '1.0.0-nightly-20261221-aaaaaaaaaaaa', 'repository': 'nightly', 'source_sha': 'a' * 40}
            state = {'active': 0, 'started': 0, 'max_active': 0, 'events': [], 'written': {}}
            lock = threading.Lock()
            condition = threading.Condition(lock)

            class Remote:
                base = 'https://maven.example/maven/nightly/'

                def get(self, path):
                    with condition:
                        state['active'] += 1
                        state['started'] += 1
                        state['max_active'] = max(state['max_active'], state['active'])
                        if state['started'] == 1:
                            condition.wait_for(lambda: state['active'] >= 2, timeout=5)
                        condition.notify_all()
                    existing = state['written'].get(path)
                    time.sleep(0.05)
                    with condition:
                        state['active'] -= 1
                        state['events'].append(('get', path))
                        condition.notify_all()
                    return existing

                def put(self, path, data, mutable=False):
                    with condition:
                        state['events'].append(('put', path))
                        state['written'][path] = data
                    return 'uploaded'

            remote = Remote()
            args = SimpleNamespace(bundle=root, verification=root / 'verification.json',
                                   repository='nightly', destination=root / 'receipt.json')
            with patch.object(pipeline, 'verify_bundle', return_value=(plan, manifest)), \
                    patch.object(pipeline, 'Reposilite', return_value=remote), \
                    patch.dict(os.environ, {'REPOSILITE_NAME': 'fixture', 'REPOSILITE_TOKEN': 'fixture'}):
                pipeline.publish(args)
            self.assertGreaterEqual(state['max_active'], 2)
            fixed = sorted(manifest['files'])
            first_writes = [index for index, event in enumerate(state['events']) if event[0] == 'put']
            self.assertEqual(5, len(first_writes))
            self.assertTrue(all(event[0] == 'get' for event in state['events'][:5]))
            self.assertEqual('complete', json.loads(args.destination.read_text())['status'])
            # A conflicting file still fails deterministically before writing anything,
            # reporting the earliest conflict in the original sorted path order.
            state['events'].clear()
            state['written'] = {'c.jar': b'conflict-later', 'b.jar': b'conflict-first'}
            for path in ('maven/b.jar', 'maven/c.jar'):
                manifest['files'][path] = {'sha256': '0' * 64}
            pipeline.write_json(root / 'manifest.json', manifest)
            pipeline.write_json(root / 'verification.json', {
                'success': True, 'bundle_sha256': pipeline.digest(root / 'manifest.json')})
            failing = Remote()
            with patch.object(pipeline, 'verify_bundle', return_value=(plan, manifest)), \
                    patch.object(pipeline, 'Reposilite', return_value=failing), \
                    patch.dict(os.environ, {'REPOSILITE_NAME': 'fixture', 'REPOSILITE_TOKEN': 'fixture'}):
                with self.assertRaisesRegex(ValueError, 'maven/b.jar'):
                    pipeline.publish(args)
            self.assertFalse(any(event[0] == 'put' for event in state['events']))
            self.assertEqual('failed-preflight', json.loads(args.destination.read_text())['status'])

    def test_repository_check_reads_public_files_and_metadata_concurrently(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            version = '1.0.0-nightly-20261221-aaaaaaaaaaaa'
            jar_path = 'maven/cn/kycraft/lattice/lattice/lattice.jar'
            pom_path = 'maven/cn/kycraft/lattice/lattice/lattice.pom'
            metadata_path = 'maven/cn/kycraft/lattice/lattice/maven-metadata.xml'
            contents = {
                jar_path.removeprefix('maven/'): b'jar-body',
                pom_path.removeprefix('maven/'): b'pom-body',
                metadata_path.removeprefix('maven/'): metadata(version),
            }
            manifest = {'library': jar_path, 'files': {
                jar_path: {'sha256': pipeline.bytes_digest(b'jar-body')},
                pom_path: {'sha256': pipeline.bytes_digest(b'pom-body')},
                metadata_path: {'sha256': pipeline.bytes_digest(contents[metadata_path.removeprefix('maven/')])},
                jar_path + '.sha256': {'sha256': 'ignored-sidecar'},
            }}
            pipeline.write_json(root / 'manifest.json', manifest)
            receipt = {'status': 'complete', 'bundle_sha256': pipeline.digest(root / 'manifest.json'),
                       'files': {jar_path: 'uploaded', metadata_path: {'sha256': 'x'}}}
            receipt_path = root / 'receipt.json'
            pipeline.write_json(receipt_path, receipt)
            plan = {'version': version, 'repository': 'nightly', 'source_sha': 'a' * 40}
            state = {'active': 0, 'started': 0, 'max_active': 0}
            lock = threading.Lock()
            condition = threading.Condition(lock)

            class Remote:
                base = 'https://maven.example/maven/nightly/'

                def __init__(self, overrides=None):
                    self.overrides = overrides or {}

                def get(self, path):
                    with condition:
                        state['active'] += 1
                        state['started'] += 1
                        state['max_active'] = max(state['max_active'], state['active'])
                        if state['started'] == 1:
                            condition.wait_for(lambda: state['active'] >= 2, timeout=5)
                        condition.notify_all()
                    try:
                        time.sleep(0.05)
                        return self.overrides.get(path, contents.get(path))
                    finally:
                        with condition:
                            state['active'] -= 1
                            condition.notify_all()

            gradle_calls = []
            evidence_calls = []
            args = SimpleNamespace(bundle=root, receipt=receipt_path, destination=root / 'check.json')
            with patch.object(pipeline, 'verify_bundle', return_value=(plan, manifest)), \
                    patch.object(pipeline, 'Reposilite', return_value=Remote()), \
                    patch.object(pipeline, 'gradle', side_effect=lambda *a, **kw: gradle_calls.append((a, kw))), \
                    patch.object(pipeline, 'evidence', side_effect=lambda *a, **kw: evidence_calls.append((a, kw))):
                pipeline.repository_check(args)
            self.assertGreaterEqual(state['max_active'], 2)
            self.assertEqual(1, len(gradle_calls))
            self.assertEqual(1, len(evidence_calls))
            self.assertIn('--refresh-dependencies', gradle_calls[0][0][0])
            state.update(active=0, started=0, max_active=0)
            with patch.object(pipeline, 'verify_bundle', return_value=(plan, manifest)), \
                    patch.object(pipeline, 'Reposilite', return_value=Remote({jar_path.removeprefix('maven/'): b'wrong'})), \
                    patch.object(pipeline, 'gradle') as gradle, \
                    patch.object(pipeline, 'evidence') as evidence:
                with self.assertRaisesRegex(ValueError, 'Public Maven file differs'):
                    pipeline.repository_check(args)
                gradle.assert_not_called()
                evidence.assert_not_called()
            state.update(active=0, started=0, max_active=0)
            stale = metadata('1.0.0-nightly-20261220-bbbbbbbbbbbb')
            with patch.object(pipeline, 'verify_bundle', return_value=(plan, manifest)), \
                    patch.object(pipeline, 'Reposilite', return_value=Remote({metadata_path.removeprefix('maven/'): stale})), \
                    patch.object(pipeline, 'gradle') as gradle, \
                    patch.object(pipeline, 'evidence') as evidence:
                with self.assertRaisesRegex(ValueError, 'missing from public Maven metadata'):
                    pipeline.repository_check(args)
                gradle.assert_not_called()

    def test_windows_cache_cross_os_wiring(self):
        root = Path(__file__).resolve().parents[2]
        prepare = (root / '.github/workflows/reuse-prepare.yml').read_text()
        jni_cache = (root / '.github/workflows/reuse-jni-cache.yml').read_text()
        native_build = (root / '.github/workflows/reuse-native-build.yml').read_text()
        native_check = (root / '.github/workflows/reuse-native-check.yml').read_text()
        # Only the Windows restore steps opt into cross-OS archives.
        self.assertEqual(1, prepare.count('enableCrossOsArchive: true'))
        self.assertIn('key_windows_x86_64', prepare.split('enableCrossOsArchive: true')[0])
        self.assertEqual(1, jni_cache.count('enableCrossOsArchive: true'))
        self.assertIn('key_windows_x86_64', jni_cache.split('enableCrossOsArchive: true')[0])
        # Save steps enable it conditionally for Windows.
        self.assertIn("enableCrossOsArchive: ${{ inputs.platform == 'windows-x86_64' }}", native_build)
        self.assertIn("enableCrossOsArchive: ${{ inputs.platform == 'windows-x86_64' }}", native_check)
        # Windows keys are bumped to v2; Linux/macOS stay on v1.
        code = pipeline.repository_cache_code()
        self.assertTrue(pipeline.native_cache_key('linux-x86_64').startswith(f'lattice-native-linux-x86_64-v1-{code}-'))
        self.assertTrue(pipeline.native_cache_key('macos-aarch64').startswith(f'lattice-native-macos-aarch64-v1-{code}-'))
        self.assertTrue(pipeline.native_cache_key('windows-x86_64').startswith(f'lattice-native-windows-x86_64-v2-{code}-'))
        self.assertTrue(pipeline.evidence_cache_key('windows-x86_64', 'a' * 64).startswith(
            f'lattice-evidence-windows-x86_64-v2-{code}-'))

    def test_run_retries_transient_download_failure_then_succeeds(self):
        outputs = [
            (1, "Could not GET 'https://repo.maven.apache.org/x.jar'. Received status code 429 from server: Too Many Requests\n"),
            (0, 'BUILD SUCCESSFUL\n'),
        ]
        with patch.object(pipeline, '_execute', side_effect=outputs) as execute, \
                patch.object(pipeline, 'time') as clock:
            pipeline.run(['gradlew', 'build'])
        self.assertEqual(2, execute.call_count)
        self.assertEqual(1, clock.sleep.call_count)

    def test_run_does_not_retry_ordinary_failure(self):
        with patch.object(pipeline, '_execute', return_value=(1, 'Compilation failed: error: cannot find symbol\n')) as execute, \
                patch.object(pipeline, 'time') as clock:
            with self.assertRaises(Exception):
                pipeline.gradle(['build'])
        self.assertEqual(1, execute.call_count)
        self.assertEqual(0, clock.sleep.call_count)

    def test_run_raises_when_transient_retries_are_exhausted(self):
        failure = (1, "Could not download Maven artifact: Connection reset\n")
        with patch.object(pipeline, '_execute', return_value=failure) as execute, \
                patch.object(pipeline, 'time') as clock:
            with self.assertRaises(Exception):
                pipeline.gradle(['build'])
        self.assertEqual(pipeline.GRADLE_ATTEMPTS, execute.call_count)
        self.assertEqual(pipeline.GRADLE_ATTEMPTS - 1, clock.sleep.call_count)

    def test_run_never_retries_test_or_compile_failures_with_network_words(self):
        cases = [
            'AssertionError: timed out waiting for test server',
            'AssertionError: Could not download fixture: connection reset',
            'Could not resolve org.example:tls-library:429.0: artifact not found',
            'Compilation failed: Could not resolve test fixture: connection reset',
            "Could not GET 'https://repo.maven.apache.org/recovered.jar': status code 429\n"
            "FAILURE: Build failed with an exception.\n* What went wrong:\nExecution failed for task ':test'.\n"
            '> There were failing tests: Could not download test fixture: status code 503\n* Try:\n',
        ]
        for output in cases:
            with patch.object(pipeline, '_execute', return_value=(1, output)) as execute, patch.object(pipeline, 'time') as clock:
                with self.assertRaises(Exception):
                    pipeline.run(['gradlew', 'test'])
                self.assertEqual(1, execute.call_count)
                clock.sleep.assert_not_called()

    def test_dependency_resolution_on_a_test_task_still_retries(self):
        output = "FAILURE: Build failed with an exception.\n* What went wrong:\nExecution failed for task ':test'.\n" \
                 "> Could not resolve all files for configuration ':testRuntimeClasspath'.\n" \
                 "> Could not GET 'https://repo.maven.apache.org/library.jar': status code 429\n* Try:\n"
        with patch.object(pipeline, '_execute', side_effect=[(1, output), (0, 'BUILD SUCCESSFUL')]) as execute, \
                patch.object(pipeline.time, 'sleep'):
            pipeline.run(['gradlew', 'test'])
            self.assertEqual(2, execute.call_count)


    def test_build_parts_split_jvm_chain_without_dropping_export(self):
        root = Path(__file__).resolve().parents[2]
        plan = {'source_sha': 'a' * 40, 'version': '1.0.0-nightly-20261221-aaaaaaaaaaaa',
                'channel': 'nightly', 'repository': 'nightly', 'serial': '1',
                'build_id': 'a' * 40, 'nightly_date': '20261221'}
        with tempfile.TemporaryDirectory() as directory:
            destination = Path(directory) / 'base'
            calls = []
            with patch.object(pipeline, 'read_plan', return_value=plan), \
                    patch.object(pipeline, 'gradle', side_effect=lambda args, **kw: calls.append((args, kw))):
                expected = {
                    'all': (['build', 'renderingReleaseCheck', 'publishLatticeChannel'], True),
                    'main': (['ciBuildMain'], True),
                    'external': (['ciBuildExternal'], False),
                    'plugin-test': ([':gradle-plugin:test'], False),
                }
                for part, (tasks, publishes) in expected.items():
                    calls.clear()
                    pipeline.build(SimpleNamespace(plan='unused', destination=str(destination),
                                                   part=part))
                    self.assertEqual(1, len(calls))
                    command, kwargs = calls[0]
                    self.assertEqual(tasks, command[:len(tasks)], part)
                    self.assertEqual(1, kwargs['workers'])
                    self.assertIn(f'-PlatticeMavenNightlyUrl={destination.resolve().as_uri()}', command) \
                        if publishes else self.assertNotIn('-PlatticeMavenNightlyUrl', ' '.join(command))
                    self.assertTrue(destination.is_dir())
                with self.assertRaisesRegex(ValueError, 'Unsupported build part'):
                    pipeline.build(SimpleNamespace(plan='unused', destination=str(destination),
                                                   part='unknown'))
        build_gradle = (root / 'build.gradle').read_text()
        self.assertIn('renderingReleaseCheckModules', build_gradle)
        self.assertIn("gradle.includedBuild('gradle-plugin').task(':test')", build_gradle)
        self.assertIn("tasks.register('renderingReleaseCheckMain')", build_gradle)
        self.assertIn("tasks.register('ciBuildMain')", build_gradle)
        self.assertIn("tasks.register('ciBuildExternal')", build_gradle)
        self.assertIn("dependsOn(':build')", build_gradle)
        self.assertIn("dependsOn('renderingReleaseCheckMain')", build_gradle)
        self.assertIn("dependsOn('publishLatticeChannel')", build_gradle)
        self.assertIn("it.path.startsWith(':external:')", build_gradle)
        workflow = (root / '.github/workflows/reuse-build-jvm.yml').read_text()
        self.assertIn('\n  jvm_export:\n', workflow)
        self.assertIn('\n  plugin_test:\n', workflow)
        self.assertIn('\n  external_build:\n', workflow)
        self.assertIn('jobs.jvm_export.outputs.artifact-id', workflow)
        self.assertEqual(1, workflow.count('name: base-maven-'))
        self.assertEqual(1, workflow.count('--part main'))
        self.assertEqual(1, workflow.count('--part plugin-test'))
        self.assertEqual(1, workflow.count('--part external'))
        self.assertIn('name: plugin-test-reports-', workflow)
        self.assertIn('name: external-test-reports-', workflow)
        self.assertEqual(3, workflow.count('if: always()'))

    def test_setup_lattice_mirror_covers_plugin_portal_and_testkit(self):
        root = Path(__file__).resolve().parents[2]
        action = (root / '.github/actions/setup-lattice/action.yml').read_text()
        mirror = (root / '.github/ci/maven-mirror.gradle').read_text()
        self.assertIn("uri.host == 'plugins.gradle.org'", mirror)
        self.assertIn('gradle.beforeSettings', mirror)
        self.assertIn('gradle.beforeProject', mirror)
        self.assertIn('repos.toList().indexOf(repo)', mirror)
        self.assertNotIn('repos.add(0, mirror)', mirror)
        self.assertIn('repositoryDescriptorCopy', mirror)
        self.assertIn('maven-mirror.gradle', action)
        self.assertIn('LATTICE_CI_GRADLE_INIT_SCRIPT=$INIT_SCRIPT', action)
        tests = root / 'modules/gradle-plugin/src/test/groovy/builder/lattice'
        self.assertIn('LATTICE_CI_GRADLE_INIT_SCRIPT',
                      (tests / 'CiMirror.groovy').read_text())
        for name in ('LatticeTestkitCompositeTest.groovy',
                     'LibraryArtifactValidationTest.groovy',
                     'LatticeGeneratorPluginTest.groovy',
                     'PublicationChannelTest.groovy',
                     'GradleTestTaskIntegrationTest.groovy'):
            source = (tests / name).read_text()
            self.assertIn('CiMirror.argumentsWithInitScript', source, name)
            self.assertNotIn('.withArguments(', source.replace(
                '.withArguments(CiMirror.argumentsWithInitScript(', ''), name)

    def test_setup_lattice_lightweight_nodes_keep_wrapper_validation(self):
        root = Path(__file__).resolve().parents[2]
        action = (root / '.github/actions/setup-lattice/action.yml').read_text()
        self.assertIn("inputs:\n  gradle:", action)
        self.assertIn("if: ${{ inputs.gradle == 'true' }}", action)
        self.assertIn("uses: actions/setup-python@v5", action)
        self.assertIn("uses: actions/setup-java@v4", action)
        self.assertIn("uses: gradle/actions/setup-gradle@v4", action)
        self.assertIn("uses: gradle/actions/wrapper-validation@v4", action)
        self.assertIn("if: ${{ inputs.gradle != 'true' }}", action)
        self.assertIn("if: ${{ inputs.gradle == 'true' }}\n      shell: bash", action)
        for name in ('reuse-assemble.yml', 'reuse-jni-cache.yml',
                     'reuse-verification-gate.yml', 'reuse-publish-maven.yml'):
            workflow = (root / '.github/workflows' / name).read_text()
            self.assertIn("uses: ./.github/actions/setup-lattice\n        with:\n          gradle: 'false'", workflow, name)
        prepare = (root / '.github/workflows/reuse-prepare.yml').read_text()
        self.assertIn("gradle-cache-read-only: 'true'", prepare)
        client = (root / '.github/workflows/reuse-client-startup-check.yml').read_text()
        self.assertIn('uses: ./.github/actions/setup-lattice', client)
        self.assertNotIn('gradle-cache-read-only:', client)
        self.assertNotIn('gradle-cache-write:', client)

    def test_reusable_jobs_use_unique_ids_and_preserve_outputs(self):
        root = Path(__file__).resolve().parents[2] / '.github/workflows'
        expected = {
            'reuse-prepare.yml': 'plan',
            'reuse-build-jvm.yml': 'jvm_export',
            'reuse-native-build.yml': 'native_compile',
            'reuse-native-check.yml': 'jni_probe',
            'reuse-client-startup-check.yml': 'client_probe',
            'reuse-consumer-check.yml': 'local_consumer',
            'reuse-jni-cache.yml': 'jni_cache',
            'reuse-verification-gate.yml': 'verification_gate',
            'reuse-publish-maven.yml': 'publish_maven',
            'reuse-assemble.yml': 'assemble_bundle',
            'reuse-repository-check.yml': 'public_consumer',
        }
        self.assertEqual(len(expected), len(set(expected.values())))
        for name, job_id in expected.items():
            text = (root / name).read_text()
            self.assertNotIn('\n  node:\n', text, name)
            self.assertNotIn('jobs.node.outputs', text, name)
            self.assertIn(f'\n  {job_id}:\n', text, name)
            for match in __import__('re').findall(r'jobs\.(\w+)\.outputs', text):
                self.assertEqual(job_id, match, name)

    def test_ci_disables_result_reuse_for_validation_tasks(self):
        root = Path(__file__).resolve().parents[2]
        root_build = (root / 'build.gradle').read_text()
        plugin_build = (root / 'modules/gradle-plugin/build.gradle').read_text()
        self.assertIn("latticeCiDisableTaskCache", root_build)
        self.assertIn('task instanceof Test', root_build)
        self.assertIn('CI verification tasks must execute', root_build)
        for task in ('checkGeometryIsolation', 'checkGraphicsApiIsolation', 'checkModelFormatIsolation',
                     'verifyBox3DUpstream', 'buildBox3D', 'createCompatTest', 'modelUnitTest'):
            if task in ('createCompatTest', 'modelUnitTest'):
                self.assertIn('task instanceof Test', root_build)
            else:
                self.assertIn(task, root_build)
        self.assertIn('CI verification tests must execute', plugin_build)
        for fixture in ('client', 'consumer', 'native'):
            text = (root / '.github/ci/fixtures' / fixture / 'build.gradle').read_text()
            self.assertIn('latticeCiDisableTaskCache', text, fixture)
            self.assertIn('doNotCacheIf', text, fixture)
        render = (root / '.github/workflows/render-harness.yml').read_text()
        self.assertEqual(2, render.count('-PlatticeCiDisableTaskCache=true'))
        with patch.object(pipeline, 'run') as run:
            pipeline.gradle(['help'])
            command = run.call_args.args[0]
            self.assertIn('-PlatticeCiDisableTaskCache=true', command)

    def test_setup_display_retries_apt_without_swallowing_failure(self):
        root = Path(__file__).resolve().parents[2]
        action = (root / '.github/actions/setup-display/action.yml').read_text()
        script = (root / '.github/actions/setup-display/install.sh').read_text()
        self.assertIn('install.sh', action)
        self.assertIn('for attempt in 1 2 3', script)
        self.assertIn('exit 1', script)
        self.assertIn('apt-get update', script)
        self.assertIn('apt-get install', script)

    def test_client_prepare_warms_fixture_and_workflow_overlaps_display(self):
        root = Path(__file__).resolve().parents[2]
        fixture = root / '.github/ci/fixtures/client'
        calls = []
        with patch.object(pipeline, 'verify_bundle', return_value=({'source_sha': 'a' * 40}, {'library': 'lib/lattice.jar'})), \
                patch.object(pipeline, 'ROOT', root), \
                patch.object(pipeline, 'gradle', side_effect=lambda args, **kw: calls.append((args, kw))):
            pipeline.client_prepare(SimpleNamespace(compat='create-iris', bundle=root))
            self.assertEqual(1, len(calls))
            arguments, kwargs = calls[0]
            self.assertEqual(['-p', str(fixture), 'createMinecraftArtifacts', 'downloadAssets'],
                             [str(item) if not isinstance(item, str) else item for item in arguments[:4]])
            self.assertIn('-Pcompat=create-iris', arguments)
            self.assertIn(f'-PlibraryJar={root / "lib/lattice.jar"}', arguments)
            self.assertIn(f'-PsourceRoot={root}', arguments)
            self.assertEqual(1200, kwargs['timeout'])
            with self.assertRaisesRegex(ValueError, 'Unknown client combination'):
                pipeline.client_prepare(SimpleNamespace(compat='bad', bundle=root))
        workflow = (root / '.github/workflows/reuse-client-startup-check.yml').read_text()
        self.assertNotIn('uses: ./.github/actions/setup-display', workflow)
        self.assertIn('bash .github/actions/setup-display/install.sh &', workflow)
        self.assertIn('display_pid=$!', workflow)
        self.assertIn('trap ', workflow)
        self.assertIn('client-prepare --compat "$COMPAT"', workflow)
        self.assertIn('wait "$display_pid"', workflow)
        self.assertIn('Display setup failed with status', workflow)
        self.assertIn('Client preparation failed with status', workflow)
        self.assertIn('exit "$display_status"', workflow)
        self.assertIn('exit "$prep_status"', workflow)
        self.assertIn('xvfb-run -a python .github/ci/pipeline.py client-check --compat "$COMPAT"', workflow)

    def test_distribution_jobs_keep_running_when_native_matrix_is_skipped(self):
        root = Path(__file__).resolve().parents[2]
        workflow = root / '.github/workflows/reuse-distribution.yml'
        jobs = {}
        current = None
        for line in workflow.read_text().splitlines():
            if line and not line.startswith(' ') and line.endswith(':'):
                current = None
            elif line.startswith('  ') and not line.startswith('    ') and line.endswith(':'):
                current = line.strip()[:-1]
                jobs[current] = {}
            elif current is not None and line.startswith("    if: "):
                jobs[current]['if'] = line.split('if: ', 1)[1].strip()
        conditions = {name: job.get('if', '') for name, job in jobs.items()}
        # Every downstream job must state its own result-based condition rather than
        # relying on GitHub's implicit success(), which turns false when the empty
        # native matrix is skipped even though all cached natives were restored.
        for name in ('consumer', 'jni-cache', 'jni', 'client', 'verification', 'publish', 'repository-check'):
            condition = conditions.get(name, '')
            self.assertTrue(condition, name)
            self.assertIn('!cancelled()', condition, name)
            self.assertNotIn('always()', condition, name)
        self.assertIn("needs.prepare.result == 'success'", conditions['consumer'])
        self.assertIn("needs.assemble.result == 'success'", conditions['consumer'])
        self.assertIn("needs.assemble.result == 'success'", conditions['jni-cache'])
        self.assertIn("needs.jni-cache.result == 'success'", conditions['jni'])
        self.assertIn("needs.jni-cache.outputs.missed-platforms != '[]'", conditions['jni'])
        self.assertIn("needs.prepare.result == 'success'", conditions['client'])
        self.assertIn("needs.assemble.result == 'success'", conditions['client'])
        for dep in ('assemble', 'consumer', 'jni-cache', 'client'):
            self.assertIn(f"needs.{dep}.result == 'success'", conditions['verification'])
        self.assertIn("needs.jni.result != 'failure'", conditions['verification'])
        self.assertIn("needs.jni.result != 'cancelled'", conditions['verification'])
        self.assertIn('inputs.publish', conditions['publish'])
        for dep in ('prepare', 'assemble', 'verification'):
            self.assertIn(f"needs.{dep}.result == 'success'", conditions['publish'])
        # repository-check stays tied to a successful publish; skipped publish stays skipped.
        self.assertIn("needs.publish.result == 'success'", conditions['repository-check'])
        self.assertNotIn('always()', conditions['repository-check'])
        # assemble itself must accept a skipped native matrix.
        self.assertIn("needs.native.result != 'failure'", conditions['assemble'])
        self.assertIn("needs.native.result != 'cancelled'", conditions['assemble'])
        # Guard the failure/cancel semantics: a failed or cancelled dependency never matches.
        self.assertNotIn("result != 'skipped'", conditions['consumer'] + conditions['publish'])
        self.assertNotIn("result != 'skipped'", conditions['verification'] + conditions['repository-check'])

def _zip_bytes(entries):
    import io
    buffer = io.BytesIO()
    with ZipFile(buffer, 'w', compression=0) as archive:
        for name, data in entries.items():
            archive.writestr(name, data)
    return buffer.getvalue()


def _trusted_nightly_run(run_id=777, attempt=1, head_sha='b' * 40, **overrides):
    run = {
        'id': run_id,
        'path': '.github/workflows/build-nightly-lattice.yml',
        'event': 'schedule',
        'status': 'completed',
        'conclusion': 'success',
        'head_branch': 'master',
        'head_sha': head_sha,
        'run_attempt': attempt,
        'repository': {'full_name': 'LatticeTeam/Lattice', 'id': 1042413250},
        'head_repository': {'full_name': 'LatticeTeam/Lattice', 'id': 1042413250},
    }
    run.update(overrides)
    return run


def _artifact_entry(run_id, attempt, platform, size, kind='native',
                    expires_at='2030-01-01T00:00:00Z', **overrides):
    prefix = 'native' if kind == 'native' else 'jni-evidence'
    entry = {
        'id': int(f'{run_id}{attempt}') if run_id < 1000 else run_id * 100 + attempt,
        'name': f'{prefix}-{run_id}-{attempt}-{platform}',
        'expired': False,
        'expires_at': expires_at,
        'size_in_bytes': size,
        'workflow_run': {'id': run_id, 'head_sha': 'b' * 40, 'head_branch': 'master',
                         'repository_id': 1042413250, 'head_repository_id': 1042413250},
    }
    entry.update(overrides)
    return entry


def _native_artifact_payload(platform, marker=b'', attempt=1):
    data = synthetic_native(platform) + marker
    manifest = {
        'schema': pipeline.NATIVE_MANIFEST_SCHEMA,
        'platform': platform,
        'source_sha': 'b' * 40,
        'version': '1.0.0-nightly-20261221-bbbbbbbbbbbb',
        'sha256': pipeline.bytes_digest(data),
        'native_input_hash': pipeline.native_input_hash(platform),
        'fingerprint': pipeline.native_input_hash(platform),
        'reused': False,
        'source_commit': 'b' * 40,
        'source_run_url': f'https://github.com/{pipeline.source_repository()}/actions/runs/777',
        'source_repository': pipeline.source_repository(),
        'source_event': 'schedule',
        'source_trusted': True,
        'verified_at': pipeline.utc_timestamp(),
        'artifact_run_id': '777',
        'artifact_run_attempt': attempt,
    }
    entries = {
        'native-manifest.json': json.dumps(manifest).encode(),
        f'native/{platform}/{pipeline.PLATFORMS[platform]}': data,
    }
    return entries, manifest, data


def _artifact_api(run, artifacts, platform, conclusion='success', *, kind='native'):
    def respond(path, token):
        if '/runs?' in path:
            if 'status=success' not in path:
                raise AssertionError('The API must filter for successful runs before applying the limit')
            return {'workflow_runs': [run]}
        if '/artifacts?' in path:
            return {'artifacts': artifacts, 'total_count': len(artifacts)}
        attempt = int(path.split('/attempts/')[1].split('/')[0])
        name = (f'Build native Box3D matrix ({platform}) / Build native Box3D ({platform})'
                if kind == 'native' else
                'jni-cache / Restore cached JNI verification evidence and choose dynamic check matrix')
        return {'jobs': [{'name': f'nightly / {name}', 'run_id': run['id'],
                          'run_attempt': attempt, 'head_sha': run['head_sha'],
                          'conclusion': conclusion}], 'total_count': 1}
    return respond


class CacheAndArtifactGovernanceTest(unittest.TestCase):
    def test_gradle_cache_policy_defaults_rollback_and_boundaries(self):
        policy = pipeline.gradle_cache_policy(
            'LatticeTeam/Lattice', 'schedule', 'refs/heads/master', 'master')
        self.assertTrue(policy['read_only'])
        self.assertFalse(policy['write'])
        self.assertEqual('write-not-granted', policy['reason'])
        allowed = pipeline.gradle_cache_policy(
            'LatticeTeam/Lattice', 'schedule', 'refs/heads/master', 'master',
            write_granted=True)
        self.assertTrue(allowed['write'])
        self.assertFalse(allowed['read_only'])
        self.assertEqual('authorized-write', allowed['reason'])
        warmup = pipeline.gradle_cache_policy(
            'latticeteam/lattice', 'workflow_dispatch', 'refs/heads/main', 'main',
            write_granted='true', cache_warmup=True)
        self.assertTrue(warmup['write'])
        rollback = pipeline.gradle_cache_policy(
            'LatticeTeam/Lattice', 'schedule', 'refs/heads/master', 'master',
            write_granted='true', read_only_override='true')
        self.assertTrue(rollback['read_only'])
        self.assertEqual('rollback-read-only', rollback['reason'])
        for args, reason in [
            (('OtherTeam/Lattice', 'schedule', 'refs/heads/master', 'master', True), 'repository-not-upstream'),
            (('LatticeTeam/Lattice', 'push', 'refs/heads/master', 'master', True), 'event-not-authorized'),
            (('LatticeTeam/Lattice', 'pull_request', 'refs/heads/master', 'master', True), 'event-not-authorized'),
            (('LatticeTeam/Lattice', 'workflow_dispatch', 'refs/heads/master', 'master', True), 'event-not-authorized'),
            (('LatticeTeam/Lattice', 'workflow_dispatch', 'refs/heads/feature', 'master', True, False, True), 'ref-not-default-branch'),
            (('LatticeTeam/Lattice', 'schedule', 'refs/heads/master', 'main', True), 'ref-not-default-branch'),
        ]:
            denied = pipeline.gradle_cache_policy(*args)
            self.assertTrue(denied['read_only'], args)
            self.assertEqual(reason, denied['reason'], args)

    def test_gradle_cache_governance_workflow_contract(self):
        root = Path(__file__).resolve().parents[2]
        action = (root / '.github/actions/setup-lattice/action.yml').read_text()
        self.assertIn("gradle-cache-write:\n    description:", action)
        self.assertTrue(action.count("default: 'false'") >= 2)
        self.assertIn('cache-policy', action)
        self.assertIn('cache-read-only: ${{ steps.cache-policy.outputs.gradle_cache_read_only }}', action)
        self.assertNotIn("github.event_name == 'pull_request'", action)
        self.assertIn('gradle_cache_read_only', (root / '.github/ci/pipeline.py').read_text())
        render = (root / '.github/workflows/render-harness.yml').read_text()
        self.assertEqual(2, render.count('cache-read-only: true'))
        self.assertNotIn("github.event_name == 'pull_request'", render)
        self.assertNotIn('cache-read-only: false', render)
        prepare = (root / '.github/workflows/reuse-prepare.yml').read_text()
        self.assertIn("gradle-cache-read-only: 'true'", prepare)
        self.assertNotIn('gradle-cache-write:', prepare)
        build_jvm = (root / '.github/workflows/reuse-build-jvm.yml').read_text()
        # Only jvm_export receives the explicit write grant.
        self.assertEqual(2, build_jvm.count('gradle-cache-write:'))
        jvm_job = build_jvm.split('\n  jvm_export:\n', 1)[1].split('\n  plugin_test:\n', 1)[0]
        self.assertIn('gradle-cache-write: ${{ inputs.gradle-cache-write }}', jvm_job)
        for job_name in ('plugin_test', 'external_build'):
            job = build_jvm.split(f'\n  {job_name}:\n', 1)[1].split('\n  ', 1)[0]
            self.assertNotIn('gradle-cache-write:', job)
        distribution = (root / '.github/workflows/reuse-distribution.yml').read_text()
        self.assertIn('gradle-cache-write:', distribution)
        nightly = (root / '.github/workflows/build-nightly-lattice.yml').read_text()
        self.assertIn('cache-warmup:', nightly)
        self.assertIn("github.event_name == 'schedule' || inputs.cache-warmup == true", nightly)
        build = (root / '.github/workflows/build.yml').read_text()
        self.assertNotIn('gradle-cache-write: true', build)
        for name in ('reuse-native-build.yml', 'reuse-native-check.yml', 'reuse-jni-cache.yml',
                     'reuse-consumer-check.yml', 'reuse-repository-check.yml',
                     'reuse-client-startup-check.yml', 'reuse-verification-gate.yml',
                     'reuse-publish-maven.yml', 'reuse-assemble.yml'):
            text = (root / '.github/workflows' / name).read_text()
            self.assertNotIn('gradle-cache-write:', text, name)
            self.assertNotIn('gradle-cache-read-only: false', text, name)

    def test_client_matrix_is_single_none_baseline_with_standalone_compat_workflow(self):
        self.assertEqual(('none',), pipeline.CLIENT_COMBINATIONS)
        self.assertEqual(('none', 'create', 'iris', 'create-iris'),
                         pipeline.CLIENT_PROBE_COMBINATIONS)
        root = Path(__file__).resolve().parents[2]
        distribution = (root / '.github/workflows/reuse-distribution.yml').read_text()
        self.assertIn('Client startup smoke on final aggregate JAR', distribution)
        self.assertNotIn('Client compatibility matrix', distribution)
        self.assertIn('compat: [none]', distribution)
        self.assertIn('client-combinations: none', distribution)
        client = (root / '.github/workflows/reuse-client-startup-check.yml').read_text()
        self.assertNotIn('gradle-cache-write', client)
        compat = (root / '.github/workflows/client-compat-matrix.yml').read_text()
        self.assertIn('workflow_dispatch:', compat)
        self.assertIn('schedule:', compat)
        self.assertIn('modules/create/**', compat)
        self.assertIn('modules/iris-compat/**', compat)
        self.assertIn('compat-matrix', compat)
        self.assertIn('reuse-client-startup-check.yml', compat)
        self.assertIn('pairwise', (root / '.github/ci/pipeline.py').read_text())
        self.assertEqual({'none', 'create', 'iris', 'create-iris'},
                         set(pipeline.covering_compat_combinations(['create', 'iris'])))
        mods = ['create', 'iris', 'opta', 'optb']
        matrix = pipeline.covering_compat_combinations(mods)
        self.assertLess(len(matrix), 2 ** len(mods))
        self.assertEqual('none', matrix[0])
        rows = [set() if item == 'none' else set(item.split('-')) for item in matrix]
        for left in range(len(mods)):
            for right in range(left + 1, len(mods)):
                pairs = {(mods[left] in row, mods[right] in row) for row in rows}
                self.assertEqual({(False, False), (False, True), (True, False), (True, True)}, pairs)

    def test_artifact_fallback_native_and_evidence_normal_path(self):
        platform = 'linux-x86_64'
        entries, manifest, data = _native_artifact_payload(platform)
        archive = _zip_bytes(entries)
        run = _trusted_nightly_run()
        artifact = _artifact_entry(777, 1, platform, len(archive))
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            destination = root / 'restored'
            with patch.dict(os.environ, {'GITHUB_REPOSITORY': 'LatticeTeam/Lattice'}), \
                    patch.object(pipeline, 'github_api_json', side_effect=_artifact_api(run, [artifact], platform)), \
                    patch.object(pipeline, 'github_download_artifact', return_value=archive):
                restored = pipeline.restore_native_from_artifact(
                    platform, destination, 'token', 'master')
            self.assertIsNotNone(restored)
            self.assertTrue(restored['reused'])
            self.assertEqual(manifest['source_commit'], restored['source_commit'])
            self.assertEqual(manifest['source_run_url'], restored['source_run_url'])
            self.assertEqual(data, (destination / platform / 'native' / platform /
                                    pipeline.PLATFORMS[platform]).read_bytes())

            # Evidence normal fallback preserves original verified_at and mode.
            bundle, jar, plan, bundle_manifest, natives = (
                PublicationTest('test_gate_accepts_fresh_and_reused_with_receipt')._gate_bundle(root))
            report = PublicationTest('test_gate_accepts_fresh_and_reused_with_receipt')._reused_evidence(
                platform, jar, natives, artifact_run_id='777', artifact_run_attempt=1,
                source_bundle_sha256='a' * 64)
            evidence_archive = _zip_bytes({f'jni-evidence-{platform}.json':
                                           json.dumps(report).encode()})
            evidence_artifact = _artifact_entry(777, 1, platform, len(evidence_archive),
                                               kind='evidence')
            evidence_api = _artifact_api(run, [evidence_artifact], platform, kind='evidence')
            with patch.dict(os.environ, {'GITHUB_REPOSITORY': 'LatticeTeam/Lattice'}), \
                    patch.object(pipeline, 'github_api_json', side_effect=evidence_api), \
                    patch.object(pipeline, 'github_download_artifact', return_value=evidence_archive):
                generated = pipeline.restore_evidence_from_artifact(
                    platform, jar, 'token', 'master')
            self.assertIsNotNone(generated)
            self.assertEqual('reused', generated['mode'])
            self.assertEqual(report['verified_at'], generated['verified_at'])
            self.assertEqual(report['fingerprint'], generated['fingerprint'])
            self.assertEqual(report['source_run_url'], generated['source_run_url'])
            self.assertEqual(report['source_bundle_sha256'], generated['source_bundle_sha256'])

    def test_artifact_fallback_rejects_untrusted_failed_expired_and_tampered(self):
        platform = 'linux-x86_64'
        entries, manifest, data = _native_artifact_payload(platform)
        archive = _zip_bytes(entries)
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            cases = {
                'failed-run': ([_trusted_nightly_run(conclusion='failure')], artifact_for(archive)),
                'wrong-workflow': ([_trusted_nightly_run(path='.github/workflows/build.yml')], artifact_for(archive)),
                'untrusted-event': ([_trusted_nightly_run(event='pull_request')], artifact_for(archive)),
                'wrong-branch': ([_trusted_nightly_run(head_branch='feature')], artifact_for(archive)),
                'wrong-head-repo': ([_trusted_nightly_run(
                    head_repository={'full_name': 'attacker/fork'})], artifact_for(archive)),
                'missing-head-repo': ([_trusted_nightly_run(head_repository=None)], artifact_for(archive)),
                'wrong-artifact-repo': ([_trusted_nightly_run()], artifact_for(
                    archive, workflow_run={'id': 777, 'head_sha': 'b' * 40, 'head_branch': 'master',
                                           'repository_id': 1042413250, 'head_repository_id': 123})),
                'expired-flag': ([_trusted_nightly_run()], artifact_for(archive, expired=True)),
                'expired-time': ([_trusted_nightly_run()], artifact_for(
                    archive, expires_at='2020-01-01T00:00:00Z')),
                'name-run-mismatch': ([_trusted_nightly_run()], artifact_for(
                    archive, name=f'native-999-1-{platform}')),
                'future-attempt': ([_trusted_nightly_run(attempt=1)], artifact_for(archive, name=f'native-777-2-{platform}')),
                'oversized': ([_trusted_nightly_run()], artifact_for(
                    archive, size_in_bytes=pipeline.ARTIFACT_FALLBACK_MAX_BYTES + 1)),
            }
            for name, (runs, artifacts) in cases.items():
                api = MagicMock()
                api.side_effect = lambda path, token, timeout=30, r=runs, a=artifacts: (
                    {'workflow_runs': r} if '/runs?' in path else {'artifacts': a})
                with patch.dict(os.environ, {'GITHUB_REPOSITORY': 'LatticeTeam/Lattice'}), \
                        patch.object(pipeline, 'github_api_json', api), \
                        patch.object(pipeline, 'github_download_artifact', return_value=archive):
                    self.assertIsNone(pipeline.restore_native_from_artifact(
                        platform, root / name, 'token', 'master'), name)
            # Tampered content: digest mismatch in manifest.
            tampered_entries = dict(entries)
            tampered_entries[f'native/{platform}/{pipeline.PLATFORMS[platform]}'] = data + b'tamper'
            tampered_archive = _zip_bytes(tampered_entries)
            api = _artifact_api(_trusted_nightly_run(), [artifact_for(tampered_archive)], platform)
            with patch.dict(os.environ, {'GITHUB_REPOSITORY': 'LatticeTeam/Lattice'}), \
                    patch.object(pipeline, 'github_api_json', side_effect=api), \
                    patch.object(pipeline, 'github_download_artifact', return_value=tampered_archive):
                self.assertIsNone(pipeline.restore_native_from_artifact(
                    platform, root / 'tampered', 'token', 'master'))
            # Truncated archive is ignored as invalid.
            api = MagicMock()
            api.side_effect = lambda path, token, timeout=30: (
                {'workflow_runs': [_trusted_nightly_run()]} if '/runs?' in path
                else {'artifacts': [artifact_for(archive)]})
            with patch.dict(os.environ, {'GITHUB_REPOSITORY': 'LatticeTeam/Lattice'}), \
                    patch.object(pipeline, 'github_api_json', api), \
                    patch.object(pipeline, 'github_download_artifact', return_value=archive[:-8]):
                self.assertIsNone(pipeline.restore_native_from_artifact(
                    platform, root / 'truncated', 'token', 'master'))
            # Evidence with expired original verified_at is a miss even if artifact is fresh.
            bundle, jar, plan, bundle_manifest, natives = (
                PublicationTest('test_gate_accepts_fresh_and_reused_with_receipt')._gate_bundle(root))
            old = PublicationTest('test_gate_accepts_fresh_and_reused_with_receipt')._reused_evidence(
                platform, jar, natives, artifact_run_id='777', artifact_run_attempt=1,
                verified_at=pipeline.utc_timestamp(pipeline.utc_now() - timedelta(days=31)))
            evidence_archive = _zip_bytes({f'evidence-{platform}.json': json.dumps(old).encode()})
            evidence_artifact = _artifact_entry(777, 1, platform, len(evidence_archive), kind='evidence')
            api = MagicMock()
            api.side_effect = lambda path, token, timeout=30: (
                {'workflow_runs': [_trusted_nightly_run()]} if '/runs?' in path
                else {'artifacts': [evidence_artifact]})
            with patch.dict(os.environ, {'GITHUB_REPOSITORY': 'LatticeTeam/Lattice'}), \
                    patch.object(pipeline, 'github_api_json', api), \
                    patch.object(pipeline, 'github_download_artifact', return_value=evidence_archive):
                self.assertIsNone(pipeline.restore_evidence_from_artifact(
                    platform, jar, 'token', 'master'))

    def test_artifact_fallback_handles_429_and_missing_platform(self):
        platform = 'windows-x86_64'
        entries, manifest, data = _native_artifact_payload(platform)
        archive = _zip_bytes(entries)
        artifact = _artifact_entry(777, 1, platform, len(archive))
        run = _trusted_nightly_run()
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            with patch.dict(os.environ, {'GITHUB_REPOSITORY': 'LatticeTeam/Lattice'}), \
                    patch.object(pipeline, 'github_api_json',
                                 side_effect=pipeline.GitHubApiUnavailable('GitHub API HTTP 429')):
                self.assertIsNone(pipeline.restore_native_from_artifact(
                    platform, root / 'rate-limited', 'token', 'master'))
            # 429 from the HTTP helper maps to the graceful unavailable exception.
            class RateLimitedOpener:
                def open(self, request, timeout=30):
                    from urllib.error import HTTPError
                    raise HTTPError(request.full_url, 429, 'Too Many Requests', {}, None)

            with patch.object(pipeline, 'build_opener', return_value=RateLimitedOpener()):
                with self.assertRaises(pipeline.GitHubApiUnavailable):
                    pipeline.github_api_json('/repos/x/y/actions/artifacts', 'token')
            # Missing platform artifact is a rebuild miss while another platform succeeds.
            api = _artifact_api(run, [artifact], platform)
            with patch.dict(os.environ, {'GITHUB_REPOSITORY': 'LatticeTeam/Lattice'}), \
                    patch.object(pipeline, 'github_api_json', side_effect=api), \
                    patch.object(pipeline, 'github_download_artifact', return_value=archive):
                self.assertIsNone(pipeline.restore_native_from_artifact(
                    'linux-x86_64', root / 'missing', 'token', 'master'))
                self.assertIsNotNone(pipeline.restore_native_from_artifact(
                    platform, root / 'present', 'token', 'master'))
            # Integration counts: cache/artifact/rebuild output and summary.
            output_file = root / 'github-output.txt'
            destination = root / 'restore-out'
            args = SimpleNamespace(destination=str(destination), cache_root=str(root / 'empty-cache'),
                                   hits='linux-x86_64=false,windows-x86_64=false,macos-aarch64=false',
                                   trusted='true', default_branch='master')
            def fake_fallback(target_platform, target_destination, token, default_branch, now=None):
                if target_platform == platform:
                    target = Path(target_destination) / target_platform / 'native' / target_platform / pipeline.PLATFORMS[target_platform]
                    target.parent.mkdir(parents=True, exist_ok=True)
                    target.write_bytes(data)
                    return {'platform': target_platform, 'reused': True}
                return None
            with patch.object(pipeline, 'restore_native_from_artifact', side_effect=fake_fallback), \
                    patch.dict(os.environ, {'GITHUB_OUTPUT': str(output_file),
                                            'GITHUB_EVENT_NAME': 'schedule'}):
                pipeline.native_restore(args)
            values = dict(line.split('=', 1) for line in output_file.read_text().splitlines())
            self.assertEqual('0', values['cache_count'])
            self.assertEqual('1', values['artifact_count'])
            self.assertEqual('2', values['rebuild_count'])
            self.assertEqual(['linux-x86_64', 'macos-aarch64'],
                             json.loads(values['missed_platforms']))
            summary = json.loads((destination / 'restore-summary.json').read_text())
            self.assertEqual({'cache': 0, 'artifact': 1, 'rebuild': 2}, summary['counts'])

    def test_artifact_fallback_checks_payload_identity_and_producer_attempt(self):
        platform = 'linux-x86_64'
        entries, record, _ = _native_artifact_payload(platform)
        run = _trusted_nightly_run(attempt=2)
        artifact = _artifact_entry(777, 1, platform, len(_zip_bytes(entries)))
        with tempfile.TemporaryDirectory() as directory:
            for changes, conclusion in (
                    ({'artifact_run_attempt': 2}, 'success'),
                    ({'artifact_run_id': '888'}, 'success'),
                    ({'source_sha': 'c' * 40}, 'success'),
                    ({}, 'failure')):
                with self.subTest(changes=changes, conclusion=conclusion):
                    payload = dict(entries, **{'native-manifest.json': json.dumps(record | changes)})
                    api = _artifact_api(run, [artifact], platform, conclusion)
                    with patch.dict(os.environ, {'GITHUB_REPOSITORY': 'LatticeTeam/Lattice'}), \
                            patch.object(pipeline, 'github_api_json', side_effect=api) as query, \
                            patch.object(pipeline, 'github_download_artifact', return_value=_zip_bytes(payload)):
                        self.assertIsNone(pipeline.restore_native_from_artifact(platform, directory, 'token', 'master'))
                    if not changes:
                        self.assertIn('/attempts/1/jobs', query.call_args.args[0])
                    self.assertFalse((Path(directory) / platform).exists())

    def test_artifact_listing_paginates_and_handles_truncated_http_response(self):
        from http.client import IncompleteRead
        from urllib.error import HTTPError

        with patch.object(pipeline, 'github_api_json', side_effect=(
                {'artifacts': [None] * 100, 'total_count': 101},
                {'artifacts': [{'id': 1}], 'total_count': 101})) as query:
            self.assertEqual({'id': 1}, pipeline.github_api_list('/artifacts', 'artifacts', 'token')[-1])
            self.assertTrue(query.call_args.args[0].endswith('page=2'))
        for error in (IncompleteRead(b'{'), HTTPError('https://api.github.com', 403, 'rate limit',
                                                     {'X-RateLimit-Remaining': '0'}, None)):
            with patch.object(pipeline, 'build_opener') as opener:
                opener.return_value.open.side_effect = error
                with self.assertRaises(pipeline.GitHubApiUnavailable):
                    pipeline.github_api_json('/runs', 'token')

    def test_artifact_fallback_chooses_latest_attempt_and_keeps_cache_priority(self):
        platform = 'linux-x86_64'
        entries_one, manifest, data_one = _native_artifact_payload(platform, marker=b'attempt-1')
        entries_two, _, data_two = _native_artifact_payload(platform, marker=b'attempt-2', attempt=2)
        archive_one = _zip_bytes(entries_one)
        archive_two = _zip_bytes(entries_two)
        tampered_two = dict(entries_two)
        tampered_two[f'native/{platform}/{pipeline.PLATFORMS[platform]}'] = data_two + b'bad'
        run = _trusted_nightly_run(attempt=2)
        artifact_one = _artifact_entry(777, 1, platform, len(archive_one))
        artifact_two = _artifact_entry(777, 2, platform, len(archive_two))
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            def api_for(artifacts):
                api = MagicMock(side_effect=_artifact_api(run, artifacts, platform))
                return api
            with patch.dict(os.environ, {'GITHUB_REPOSITORY': 'LatticeTeam/Lattice'}), \
                    patch.object(pipeline, 'github_api_json', api_for([artifact_one, artifact_two])), \
                    patch.object(pipeline, 'github_download_artifact',
                                 side_effect=lambda artifact_id, token, **kw: (
                                     archive_two if artifact_id == artifact_two['id'] else archive_one)):
                restored = pipeline.restore_native_from_artifact(
                    platform, root / 'latest', 'token', 'master')
            self.assertEqual(data_two, (root / 'latest' / platform / 'native' / platform /
                                        pipeline.PLATFORMS[platform]).read_bytes())
            # If the newest attempt is invalid, the older valid attempt is used.
            with patch.dict(os.environ, {'GITHUB_REPOSITORY': 'LatticeTeam/Lattice'}), \
                    patch.object(pipeline, 'github_api_json', api_for([artifact_one, artifact_two])), \
                    patch.object(pipeline, 'github_download_artifact',
                                 side_effect=lambda artifact_id, token, **kw: (
                                     _zip_bytes(tampered_two) if artifact_id == artifact_two['id'] else archive_one)):
                restored = pipeline.restore_native_from_artifact(
                    platform, root / 'fallback-attempt', 'token', 'master')
            self.assertEqual(data_one, (root / 'fallback-attempt' / platform / 'native' / platform /
                                        pipeline.PLATFORMS[platform]).read_bytes())
            # Cache hit takes precedence over artifact fallback.
            cache = root / 'cache' / platform
            data = synthetic_native(platform)
            file = cache / 'native' / platform / pipeline.PLATFORMS[platform]
            file.parent.mkdir(parents=True)
            file.write_bytes(data)
            pipeline.write_json(cache / 'native-manifest.json', {
                'schema': pipeline.NATIVE_MANIFEST_SCHEMA, 'platform': platform,
                'sha256': pipeline.bytes_digest(data),
                'native_input_hash': pipeline.native_input_hash(platform),
                'fingerprint': pipeline.native_input_hash(platform), 'reused': False,
                'source_commit': 'c' * 40,
                'source_run_url': f'https://github.com/{pipeline.source_repository()}/actions/runs/777',
                'source_repository': pipeline.source_repository(),
                'source_event': 'schedule', 'source_trusted': True,
                'verified_at': pipeline.utc_timestamp(), 'source_sha': 'a' * 40,
                'version': '1.0.0-nightly-20261221-aaaaaaaaaaaa',
            })
            output_file = root / 'out.txt'
            args = SimpleNamespace(destination=str(root / 'cache-out'), cache_root=str(root / 'cache'),
                                   hits=f'{platform}=true,windows-x86_64=false,macos-aarch64=false',
                                   trusted='true', default_branch='master')
            with patch.object(pipeline, 'restore_native_from_artifact', return_value=None) as fallback, \
                    patch.dict(os.environ, {'GITHUB_OUTPUT': str(output_file),
                                            'GITHUB_EVENT_NAME': 'schedule'}):
                pipeline.native_restore(args)
            self.assertNotIn(platform, [call.args[0] for call in fallback.call_args_list])
            values = dict(line.split('=', 1) for line in output_file.read_text().splitlines())
            self.assertEqual('1', values['cache_count'])
            self.assertEqual('0', values['artifact_count'])
            self.assertEqual('2', values['rebuild_count'])

    def test_artifact_fallback_workflow_wiring(self):
        root = Path(__file__).resolve().parents[2]
        prepare = (root / '.github/workflows/reuse-prepare.yml').read_text()
        jni_cache = (root / '.github/workflows/reuse-jni-cache.yml').read_text()
        native_check = (root / '.github/workflows/reuse-native-check.yml').read_text()
        for name, text in (('prepare', prepare), ('jni-cache', jni_cache)):
            self.assertIn('GITHUB_TOKEN: ${{ github.token }}', text, name)
            self.assertIn('LATTICE_DEFAULT_BRANCH: ${{ github.event.repository.default_branch }}', text, name)
        self.assertEqual(3, jni_cache.count('retention-days: 35'))
        self.assertIn('retention-days: 35', native_check)
        self.assertEqual(1, native_check.count('retention-days: 35'))
        self.assertNotIn('retention-days: 35', prepare)
        self.assertIn("actions: read", prepare)
        self.assertIn('cache-count: ${{ steps.native-restore.outputs.cache_count }}', prepare)
        self.assertIn('artifact-count: ${{ steps.native-restore.outputs.artifact_count }}', prepare)
        self.assertIn('rebuild-count: ${{ steps.native-restore.outputs.rebuild_count }}', prepare)
        self.assertIn('cache-count: ${{ steps.collect.outputs.cache_count }}', jni_cache)
        self.assertIn('artifact-count: ${{ steps.collect.outputs.artifact_count }}', jni_cache)
        self.assertIn('rebuild-count: ${{ steps.collect.outputs.rebuild_count }}', jni_cache)


def artifact_for(payload, **overrides):
    return _artifact_entry(777, 1, 'linux-x86_64', len(payload), **overrides)


class SelectiveVerificationTest(unittest.TestCase):
    def test_selector_rules_preserve_full_fallbacks(self):
        docs = pipeline.classify_changed_paths(['doc/reference/ci-publication.md', 'README.md'])
        self.assertEqual('docs', docs['mode'])
        self.assertEqual(['docs_whitelist'], docs['triggers'])
        self.assertEqual([], docs['scoped']['tasks'])
        self.assertTrue(docs['shadow'])
        self.assertEqual({'native': [], 'jni': [], 'client': [], 'render': []},
                         docs['scoped']['matrices'])
        test_py = pipeline.classify_changed_paths(['.github/ci/test_pipeline.py'])
        self.assertEqual('scoped', test_py['mode'])
        self.assertEqual(['python:unittest:.github/ci'], test_py['scoped']['tasks'])
        module_test = pipeline.classify_changed_paths(['modules/geometry/src/test/java/A.java'])
        self.assertEqual('scoped', module_test['mode'])
        self.assertEqual([':modules:geometry:test'], module_test['scoped']['tasks'])
        external = pipeline.classify_changed_paths(['external/slp/javet/src/main/java/J.java'])
        self.assertEqual('scoped', external['mode'])
        self.assertEqual([':external:slp:javet:build'], external['scoped']['tasks'])
        ldlib = pipeline.classify_changed_paths(['external/uip/ldlib/src/main/java/L.java'])
        self.assertEqual(['external_isolated:uip/ldlib'], ldlib['triggers'])
        self.assertEqual({':external:uip:ldlib:build', ':external:uip:ldlib-compose:build'},
                         set(ldlib['scoped']['tasks']))
        # Unknown, selector/config, production Java, native, cross-module and empty
        # diffs all fall back conservatively to full verification.
        full_cases = [
            [],
            ['modules/core/src/main/java/A.java'],
            ['modules/modelling/src/main/native/lattice_box3d_jni.c'],
            ['.github/ci/pipeline.py'],
            ['.github/workflows/build.yml'],
            ['build.gradle'],
            ['settings.gradle'],
            ['gradle/wrapper/gradle-wrapper.properties'],
            ['unknown/file.txt'],
            ['modules/geometry/src/test/java/A.java', 'modules/formula/src/test/java/B.java'],
            ['external/slp/javet/src/A.java', 'external/slp/graalpy/src/B.java'],
            ['external/uip/unknown/src/main/java/A.java'],
            ['external/uip/ldlib/build.gradle'],
            ['.gitignore'],
            ['.github/ci/fixtures/client/build.gradle'],
            ['modules/core/src/test/java/A.java'],
        ]
        for paths in full_cases:
            result = pipeline.classify_changed_paths(paths)
            self.assertEqual('full', result['mode'], paths)
            self.assertEqual(pipeline.full_verification_scope(), result['full'], paths)
            self.assertEqual(['native', 'jni', 'client', 'render'], list(result['scoped']['matrices'].keys()))
        mixed_docs_with_test = pipeline.classify_changed_paths(
            ['doc/x.md', 'modules/geometry/src/test/java/A.java'])
        self.assertEqual('scoped', mixed_docs_with_test['mode'])
        self.assertEqual([':modules:geometry:test'], mixed_docs_with_test['scoped']['tasks'])

    def test_selector_diff_parser_handles_rename_delete_spaces_and_malformed(self):
        raw = (b'M\x00modules/core/src/main/java/A.java\x00'
               b'D\x00old module/file with space.txt\x00'
               b'R100\x00old/name.java\x00new/name.java\x00'
               b'C095\x00src.java\x00copy.java\x00')
        self.assertEqual(['modules/core/src/main/java/A.java', 'old module/file with space.txt',
                          'old/name.java', 'new/name.java', 'src.java', 'copy.java'],
                         pipeline.parse_name_status_z(raw))
        for invalid in (b'', b'Z\x00path\x00', b'M\x00', b'R100\x00only-old\x00'):
            with self.assertRaises(ValueError):
                pipeline.parse_name_status_z(invalid)

    def test_selector_events_handle_pr_merge_base_push_force_zero_and_full_events(self):
        diff = b'M\x00modules/geometry/src/test/java/A.java\x00'
        calls = []
        def git_factory(git_map):
            def git(args):
                calls.append(args)
                return git_map.get(tuple(args), (1, b''))
            return git
        # Pull requests use base/head and merge-base diff.
        pr_payload = {'pull_request': {'base': {'sha': '1' * 40}, 'head': {'sha': '2' * 40}}}
        git_map = {
            ('merge-base', '1' * 40, '2' * 40): (0, ('3' * 40 + '\n').encode()),
            ('diff', '--name-status', '-z', '--find-renames', '3' * 40, '2' * 40): (0, diff),
        }
        pr = pipeline.select_verification('pull_request', pr_payload, 'master',
                                          git_runner=git_factory(git_map))
        self.assertEqual('scoped', pr['mode'])
        self.assertEqual([':modules:geometry:test'], pr['scoped']['tasks'])
        # Push uses before..after and requires ancestry (force-push falls back).
        push_payload = {'ref': 'refs/heads/feature', 'before': '4' * 40, 'after': '5' * 40}
        push_map = {
            ('merge-base', '--is-ancestor', '4' * 40, '5' * 40): (0, b''),
            ('diff', '--name-status', '-z', '--find-renames', '4' * 40, '5' * 40): (0, diff),
        }
        push = pipeline.select_verification('push', push_payload, 'master',
                                            git_runner=git_factory(push_map))
        self.assertEqual('scoped', push['mode'])
        force = pipeline.select_verification('push', push_payload, 'master',
                                             git_runner=git_factory({
                                                 ('merge-base', '--is-ancestor', '4' * 40, '5' * 40): (1, b'')}))
        self.assertEqual('full', force['mode'])
        self.assertEqual(['fallback:non-ancestor-history-or-force-push'], force['triggers'])
        # Zero SHAs, ref creation/deletion, tag push, default-branch push, merge
        # queue, release, dispatch and empty diff all fall back to full.
        full_cases = [
            ('pull_request', {'pull_request': {'base': {'sha': '0' * 40}, 'head': {'sha': '2' * 40}}}, 'master', {}),
            ('push', {'ref': 'refs/heads/feature', 'before': '0' * 40, 'after': '5' * 40}, 'master', {}),
            ('push', {'ref': 'refs/heads/feature', 'before': '4' * 40, 'after': '0' * 40}, 'master', {}),
            ('push', {'ref': 'refs/tags/v1', 'before': '4' * 40, 'after': '5' * 40}, 'master', {}),
            ('push', {'ref': 'refs/heads/master', 'before': '4' * 40, 'after': '5' * 40}, 'master', {}),
            ('merge_group', {}, 'master', {}),
            ('release', {}, 'master', {}),
            ('workflow_dispatch', {}, 'master', {}),
            ('push', {'ref': 'refs/heads/feature', 'before': '4' * 40, 'after': '5' * 40}, 'master', {
                ('merge-base', '--is-ancestor', '4' * 40, '5' * 40): (0, b''),
                ('diff', '--name-status', '-z', '--find-renames', '4' * 40, '5' * 40): (0, b'')}),
        ]
        for event, payload, branch, git_map_case in full_cases:
            result = pipeline.select_verification(event, payload, branch,
                                                  git_runner=git_factory(git_map_case))
            self.assertEqual('full', result['mode'], (event, payload))
        # Diff failures and unparseable output fall back too.
        for git_map_case in (
                {('merge-base', '1' * 40, '2' * 40): (0, ('3' * 40 + '\n').encode()),
                 ('diff', '--name-status', '-z', '--find-renames', '3' * 40, '2' * 40): (1, b'')},
                {('merge-base', '1' * 40, '2' * 40): (0, ('3' * 40 + '\n').encode()),
                 ('diff', '--name-status', '-z', '--find-renames', '3' * 40, '2' * 40): (0, b'bad\x00')}):
            result = pipeline.select_verification('pull_request', pr_payload, 'master',
                                                  git_runner=git_factory(git_map_case))
            self.assertEqual('full', result['mode'])

    def test_selector_shadow_report_workflow_does_not_change_real_scope(self):
        root = Path(__file__).resolve().parents[2]
        shadow = (root / '.github/workflows/ci-selection-shadow.yml').read_text()
        self.assertIn('pull_request:', shadow)
        self.assertIn('push:', shadow)
        self.assertIn('fetch-depth: 0', shadow)
        self.assertIn('pipeline.py select', shadow)
        self.assertIn('ci-selection.json', shadow)
        self.assertNotIn('paths-ignore', shadow)
        self.assertNotIn('continue-on-error: true', shadow)
        build = (root / '.github/workflows/build.yml').read_text()
        self.assertIn('paths-ignore:', build)
        self.assertIn("uses: ./.github/workflows/reuse-distribution.yml", build)
        self.assertNotIn('pipeline.py select', build)
        self.assertIn('workflow_dispatch', (root / '.github/workflows/build-nightly-lattice.yml').read_text())
        compat = (root / '.github/workflows/client-compat-matrix.yml').read_text()
        self.assertIn('compat-matrix', compat)
        # Path-based compatibility selection is testable and conservative.
        self.assertEqual(['none', 'create', 'create-iris'],
                         pipeline.compat_combinations_for_paths(['modules/create/src/main/java/A.java']))
        self.assertEqual(['none', 'create-iris', 'iris'],
                         pipeline.compat_combinations_for_paths(['modules/iris-compat/src/main/java/A.java']))
        self.assertEqual({'none', 'create', 'iris', 'create-iris'},
                         set(pipeline.compat_combinations_for_paths([
                             'modules/create/A.java', 'modules/iris-compat/B.java'])))
        self.assertEqual({'none', 'create', 'iris', 'create-iris'},
                         set(pipeline.compat_combinations_for_paths(['modules/core/A.java'])))
        # The report carries explicit full/scoped/docs modes and trigger rules.
        report = pipeline.classify_changed_paths(['doc/x.md'])
        self.assertEqual({'schema', 'mode', 'shadow', 'triggers', 'reasons', 'changed_paths',
                          'full', 'scoped', 'docs'}, set(report))
        self.assertIn('full', report)
        self.assertIn('scoped', report)
        self.assertIn('docs', report)


if __name__ == '__main__':
    unittest.main()
