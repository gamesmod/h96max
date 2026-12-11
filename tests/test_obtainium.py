import importlib.util
import json
from pathlib import Path
import tempfile
import unittest

ROOT = Path(__file__).resolve().parents[1]
spec = importlib.util.spec_from_file_location('prepare_obtainium', ROOT / 'tools/prepare-obtainium.py')
module = importlib.util.module_from_spec(spec)
spec.loader.exec_module(module)


class ObtainiumTests(unittest.TestCase):
    def test_all_required_apks_have_loadable_records(self):
        with tempfile.TemporaryDirectory() as d:
            module.prepare(ROOT / 'obtainium-apps.json', d)
            records = [json.loads(p.read_text()) for p in Path(d).glob('*.json')]
            for app in records:
                self.assertIsNone(app['lastUpdateCheck'])
                self.assertIsNone(app['installedVersion'])
                self.assertIsInstance(json.loads(app['additionalSettings']), dict)
                self.assertEqual(json.loads(app['apkUrls'])[0][1], 'placeholder')

    def test_missing_source_blocks_image_preparation(self):
        with tempfile.TemporaryDirectory() as d:
            source = Path(d) / 'apps.json'
            apps = json.loads((ROOT / 'obtainium-apps.json').read_text())
            source.write_text(json.dumps([a for a in apps if a['id'] != 'org.videolan.vlc']))
            with self.assertRaisesRegex(ValueError, 'Missing Obtainium sources'):
                module.prepare(source, Path(d) / 'out')
            self.assertFalse((Path(d) / 'out').exists())

    def test_own_apps_rejected_and_stale_seed_removed(self):
        with tempfile.TemporaryDirectory() as d:
            dest = Path(d) / 'seed'
            dest.mkdir()
            stale = dest / 'org.tvbox.iptv.json'
            stale.write_text('{}')
            module.prepare(ROOT / 'obtainium-apps.json', dest)
            self.assertFalse(stale.exists())
            self.assertFalse(any(p.name.startswith('org.tvbox.') for p in dest.glob('*.json')))
            apps = json.loads((ROOT / 'obtainium-apps.json').read_text())
            apps.append(dict(id='org.tvbox.iptv', url='https://github.com/gamesmod/h96max',
                             author='gamesmod', name='IPTV'))
            source = Path(d) / 'apps.json'
            source.write_text(json.dumps(apps))
            with self.assertRaisesRegex(ValueError, 'Panadonik apps'):
                module.prepare(source, dest)

    def _manifest_apk_packages(self):
        manifest = json.loads((ROOT / 'tools/third-party-apps.json').read_text())
        return {e['id'] for e in manifest['items'] if e['dest'].startswith('dl/apk/')}

    def _registered_packages(self):
        apps = json.loads((ROOT / 'obtainium-apps.json').read_text())
        return {a['id'] for a in apps}

    def test_all_manifest_apks_registered_without_manual_import(self):
        manifest_apks = self._manifest_apk_packages()
        registered = self._registered_packages()
        self.assertEqual(manifest_apks, registered)

    def test_obtainium_tracks_itself(self):
        self.assertIn('dev.imranr.obtainium', self._registered_packages())

    def test_committed_sources_exclude_own_apps(self):
        for package in self._registered_packages() | self._manifest_apk_packages():
            self.assertFalse(package.startswith('org.tvbox.'), package)

    def test_seed_files_named_by_package_with_v174_schema(self):
        with tempfile.TemporaryDirectory() as d:
            module.prepare(ROOT / 'obtainium-apps.json', d)
            for p in Path(d).glob('*.json'):
                record = json.loads(p.read_text())
                self.assertEqual(record['id'] + '.json', p.name)
                self.assertTrue(record['url'].startswith('https://'))
                self.assertIsNone(record['installedVersion'])
                self.assertIsNone(record['lastUpdateCheck'])
                self.assertEqual([['placeholder', 'placeholder']], json.loads(record['apkUrls']))

    def test_firstboot_seed_contract(self):
        firstboot = (ROOT / 'overlay/vendor/bin/tvbox-firstboot.sh').read_text(encoding='utf-8')
        build = (ROOT / 'build-sd.sh').read_text(encoding='utf-8')
        self.assertIn('/sdcard/Android/data/dev.imranr.obtainium/files/app_data', firstboot)
        self.assertIn('appops set dev.imranr.obtainium REQUEST_INSTALL_PACKAGES allow', firstboot)
        self.assertIn('case "${seed##*/}" in org.tvbox.*.json) continue;; esac', firstboot)
        self.assertIn('[ -e "$O/${seed##*/}" ] && continue', firstboot)
        self.assertIn('cp "$seed" "$O/${seed##*/}.tmp" && mv "$O/${seed##*/}.tmp" "$O/${seed##*/}"', firstboot)
        self.assertIn('rm -f "$O/$p.json"', firstboot)
        self.assertIn('tools/prepare-obtainium.py', build)
        self.assertIn('obtainium-seed', build)
