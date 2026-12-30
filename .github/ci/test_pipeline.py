"""Release regressions: preserve metadata, resume uploads, reject conflicting content."""
from datetime import datetime, timezone
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
import json
import os
from pathlib import Path
import re
import struct
import tempfile
import threading
import time
from threading import Thread
import unittest
from unittest.mock import Mock, patch
import xml.etree.ElementTree as ET
from types import SimpleNamespace
from zipfile import ZipFile

import native_release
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
                    patch.object(pipeline, 'maven_native', return_value={'version': '1.0.0-aaaaaaaaaa'}), \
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


    def test_frozen_aggregate_preserves_maven_bytes_and_checks_native_receipts(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            version = '1.0.0-beta.3'
            natives = {p: synthetic_native(p) for p in pipeline.PLATFORMS}
            native = {'gav': 'cn.kycraft.lattice:native-box3d:1.0.0-aaaaaaaaaa',
                      'platforms': {p: {'sha256': pipeline.bytes_digest(data)} for p, data in natives.items()},
                      'jar_sha256': '1' * 64, 'source_sha': 'a' * 40,
                      'runtime': {p: {'mode': 'publisher-smoke', 'success': True, 'jar_sha256': '1' * 64,
                                      'source_sha': 'a' * 40, 'sha256': pipeline.bytes_digest(data)}
                                  for p, data in natives.items()}}
            plan = {'source_sha': 'a' * 40, 'version': version, 'native': native}
            repo = root / 'repository'
            for group, artifact in pipeline.COORDINATES:
                coordinate = repo / pipeline.coordinate_path(group, artifact, version)
                coordinate.mkdir(parents=True)
                (coordinate / f'{artifact}-{version}.pom').write_text(
                    '<project xmlns="http://maven.apache.org/POM/4.0.0">'
                    f'<version>{version}</version></project>')
            jar = repo / pipeline.library_path(plan)
            with ZipFile(jar, 'w') as archive:
                archive.writestr('META-INF/neoforge.mods.toml', f'[[mods]]\nmodId="lattice"\nversion="{version}"')
                for name in (*RENDERING_ENTRIES, 'cn/kycraft/lattice/Lattice.class', 'lattice.mixins.json',
                             'lattice_create.mixins.json', 'lattice_iris.mixins.json',
                             native_release.LICENSE, native_release.NOTICES):
                    archive.writestr(name, b'fixture')
                for platform, data in natives.items():
                    archive.writestr(native_release.ENTRIES[platform], data)
            bundle = root / 'bundle'
            destination = root / 'verification.json'
            evidence = root / 'evidence'
            with patch.object(pipeline, 'read_plan', return_value=plan):
                pipeline.assemble(SimpleNamespace(plan='ignored', repository=repo, destination=bundle))
                download = bundle / 'downloads' / f'lattice-{version}-all.jar'
                self.assertEqual(jar.read_bytes(), download.read_bytes())
                self.assertEqual(jar.read_bytes(), (bundle / 'maven' / pipeline.library_path(plan)).read_bytes())
                args = SimpleNamespace(bundle=bundle, destination=evidence / 'consumer.json')
                pipeline.evidence(args, 'consumer', 'consumer fixture')
                gate = SimpleNamespace(bundle=bundle, evidence=evidence, destination=destination)
                for compat in ('none', 'create', 'create-iris'):
                    with self.assertRaisesRegex(ValueError, f"'client:{compat}'"):
                        pipeline.gate(gate)
                    pipeline.evidence(SimpleNamespace(bundle=bundle, destination=evidence / f'{compat}.json'),
                                      f'client:{compat}', 'client fixture')
                pipeline.gate(gate)
                verification = json.loads(destination.read_text())
                self.assertEqual(native, verification['native'])
                self.assertIn('client:create', verification['checks'])
                self.assertIn('client:create-iris', verification['checks'])
                archive = bundle / 'maven' / pipeline.library_path(plan)
                archive.write_bytes(b'tampered')
                with self.assertRaisesRegex(ValueError, 'Distribution checksum mismatch'):
                    pipeline.verify_bundle(bundle)

    def test_native_immutable_upload_verifies_a_timeout_and_rejects_conflicting_bytes(self):
        remote = Mock()
        remote.get.side_effect = [None, b'candidate', b'candidate', b'other']
        remote.exchange.return_value = (524, b'', {})
        self.assertEqual('uploaded', native_release.put_immutable(remote, 'candidate.jar', b'candidate'))
        self.assertEqual('reused', native_release.put_immutable(remote, 'candidate.jar', b'candidate'))
        with self.assertRaisesRegex(ValueError, 'immutable file differs'):
            native_release.put_immutable(remote, 'candidate.jar', b'candidate')
        remote.exchange.assert_called_once_with('PUT', 'candidate.jar', b'candidate',
                                                condition={'If-None-Match': '*'})

    def test_native_metadata_rechecks_etag_after_a_concurrent_update(self):
        remote = Mock()
        existing = b'<metadata><groupId>cn.kycraft.lattice</groupId><artifactId>native-box3d</artifactId><versioning><versions><version>1.0.0-cccccccccc</version></versions></versioning></metadata>'
        requests = []
        content = None

        def exchange(method, key, data=None, condition=None):
            nonlocal content
            requests.append((method, condition))
            if method == 'GET':
                return (404, b'', {}) if len(requests) == 1 else (200, existing, {'ETag': '"updated"'})
            if len(requests) == 2:
                return 412, b'', {}
            content = data
            return 201, b'', {}

        remote.exchange.side_effect = exchange
        remote.get.side_effect = lambda path: content
        with patch.object(native_release.time, 'sleep'):
            native_release.update_metadata(remote, '1.0.0-aaaaaaaaaa')
        self.assertEqual([('GET', None), ('PUT', {'If-None-Match': '*'}),
                          ('GET', None), ('PUT', {'If-Match': '"updated"'})], requests)
        root = ET.fromstring(content)
        self.assertEqual(['1.0.0-cccccccccc', '1.0.0-aaaaaaaaaa'],
                         [node.text for node in root.findall('versioning/versions/version')])

    def test_native_exports_include_private_methods_without_changing_the_public_abi(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            loader = root / native_release.LOADER
            loader.parent.mkdir(parents=True)
            public = 'public static native void finalizeBodyMass(long body, float mass);'
            loader.write_text(public, encoding='utf-8')
            original = native_release.abi(root)
            loader.write_text(public + '\n    private static native boolean deferShapeMass(long body);'
                              '\n    // private static native void obsolete();', encoding='utf-8')
            self.assertEqual(original, native_release.abi(root))
            methods = native_release.declarations(root)
            self.assertEqual({'finalizeBodyMass': ['void', 'long', 'float'], 'deferShapeMass': ['boolean', 'long']},
                             methods)

            elf = bytearray(synthetic_native('linux-x86_64'))
            struct.pack_into('<H', elf, 16, 3)  # ET_DYN
            exports = pipeline.JNI_SYMBOL_PREFIX + 'finalizeBodyMass'
            with patch.object(native_release, 'command', side_effect=[exports, 'GLIBC_2.34']):
                with self.assertRaisesRegex(ValueError, 'export table lacks .*deferShapeMass'):
                    native_release.validate_binary('linux-x86_64', elf, methods)
            exports += '\n' + pipeline.JNI_SYMBOL_PREFIX + 'deferShapeMass'
            with patch.object(native_release, 'command', side_effect=[exports, 'GLIBC_2.34']):
                self.assertEqual('glibc 2.34', native_release.validate_binary('linux-x86_64', elf, methods))

    def test_native_input_hash_stability_sensitivity_and_exclusions(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            base = create_native_source_tree(root)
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
                    patch.object(pipeline, 'native_preflight'), \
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
            prepared = Path(directory) / 'native-box3d.jar'
            prepared.write_bytes(b'prepared jar')
            plan['native'] = {'jar_sha256': pipeline.digest(prepared)}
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
                    pipeline.build(SimpleNamespace(plan=prepared.with_name('plan.json'), destination=str(destination),
                                                   part=part))
                    self.assertEqual(1, len(calls))
                    command, kwargs = calls[0]
                    self.assertEqual(tasks, command[:len(tasks)], part)
                    self.assertEqual(1, kwargs['workers'])
                    self.assertIn(f'-PlatticeMavenNightlyUrl={destination.resolve().as_uri()}', command) \
                        if publishes else self.assertNotIn('-PlatticeMavenNightlyUrl', ' '.join(command))
                    self.assertTrue(destination.is_dir())
                with self.assertRaisesRegex(ValueError, 'Unsupported build part'):
                    pipeline.build(SimpleNamespace(plan=prepared.with_name('plan.json'), destination=str(destination),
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
        self.assertIn('--part "$PART"', workflow)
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
        for name in ('reuse-distribution.yml', 'reuse-publish-maven.yml'):
            workflow = (root / '.github/workflows' / name).read_text()
            self.assertIn("uses: ./.github/actions/setup-lattice\n        with:\n          gradle: 'false'", workflow, name)
        client = (root / '.github/workflows/reuse-client-startup-check.yml').read_text()
        self.assertIn('uses: ./.github/actions/setup-lattice', client)
        self.assertNotIn('gradle-cache-read-only:', client)
        self.assertNotIn('gradle-cache-write:', client)

    def test_reusable_jobs_use_unique_ids_and_preserve_outputs(self):
        root = Path(__file__).resolve().parents[2] / '.github/workflows'
        expected = {
            'reuse-build-jvm.yml': 'jvm_export',
            'reuse-client-startup-check.yml': 'client_probe',
            'reuse-consumer-check.yml': 'local_consumer',
            'reuse-publish-maven.yml': 'publish_maven',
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
        self.assertEqual(2, render.count('pipeline.py gradle-check'))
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
        self.assertEqual(2, render.count('uses: ./.github/actions/setup-lattice'))
        self.assertNotIn("github.event_name == 'pull_request'", render)
        self.assertNotIn('cache-read-only: false', render)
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
        for name in ('reuse-consumer-check.yml', 'reuse-repository-check.yml',
                     'reuse-client-startup-check.yml', 'reuse-publish-maven.yml'):
            text = (root / '.github/workflows' / name).read_text()
            self.assertNotIn('gradle-cache-write:', text, name)
            self.assertNotIn('gradle-cache-read-only: false', text, name)

    def test_distribution_requires_create_without_simurail_alongside_standalone_compat_workflow(self):
        self.assertEqual(('none', 'create', 'create-iris'), pipeline.CLIENT_COMBINATIONS)
        self.assertEqual(('none', 'create', 'iris', 'create-iris'),
                         pipeline.CLIENT_PROBE_COMBINATIONS)
        root = Path(__file__).resolve().parents[2]
        distribution = (root / '.github/workflows/reuse-distribution.yml').read_text()
        jobs = dict(re.findall(r'^  (\w+):\n((?:    .*\n)+)', distribution, re.MULTILINE))
        gate = jobs['verification']
        for job_name, combination in [('client', 'none'), ('client_create', 'create'),
                                      ('client_create_iris', 'create-iris')]:
            job = jobs[job_name]
            self.assertIn('uses: ./.github/workflows/reuse-client-startup-check.yml', job)
            self.assertIn(f'      compat: {combination}', job.splitlines())
            self.assertRegex(gate.splitlines()[0], rf'\b{job_name}\b')
            self.assertIn(f'needs.{job_name}.outputs.artifact-id', gate)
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


def artifact_for(payload, **overrides):
    return _artifact_entry(777, 1, 'linux-x86_64', len(payload), **overrides)


class SelectiveVerificationTest(unittest.TestCase):
    def test_selector_rules_preserve_full_fallbacks(self):
        docs = pipeline.classify_changed_paths(['doc/reference/ci-publication.md', 'README.md'])
        self.assertEqual('docs', docs['mode'])
        self.assertEqual(['docs_whitelist'], docs['triggers'])
        self.assertEqual([], docs['scoped']['tasks'])
        self.assertTrue(docs['shadow'])
        self.assertEqual({'native-static': [], 'client': [], 'render': []},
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
            self.assertEqual(['native-static', 'client', 'render'], list(result['scoped']['matrices'].keys()))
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
        self.assertNotIn('paths-ignore:', build)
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
