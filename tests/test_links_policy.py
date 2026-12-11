import pathlib
import re
import unittest


ROOT = pathlib.Path(__file__).resolve().parents[1]
SOURCE = (ROOT / "apps/links/src/org/tvbox/links/MainActivity.java").read_text()


class LinksLaunchPolicyTests(unittest.TestCase):
    def test_services_bind_local_app_only_to_their_selected_service(self):
        rows = re.findall(r'\{"([^\"]+)",\s*"(\d+)",\s*"([^\"]*)",\s*"([^\"]*)",\s*"([^\"]*)"\}', SOURCE)
        self.assertEqual(rows, [
            ("TorrServer", "8090", "", "", "add"),
            ("VLC — удалённый доступ", "8443", "org.videolan.vlc", "VLC", ""),
        ])
        self.assertIn("String pkg=services.get(s)[2];", SOURCE)
        self.assertIn("String appName=services.get(s)[3];", SOURCE)
        self.assertIn("getLaunchIntentForPackage(pkg)", SOURCE)

    def test_torrserver_qr_opens_add_dialog_directly(self):
        self.assertIn('"add"', SOURCE)
        self.assertIn('(qrPath.isEmpty() ? "" : qrPath)', SOURCE)

    def test_watch_on_tv_uses_torrents_api_and_vlc_only_for_torrserver(self):
        self.assertIn('watch.setText("Смотреть на ТВ")', SOURCE)
        self.assertIn('"TorrServer".equals(services.get(s)[0]) ? View.VISIBLE : View.GONE', SOURCE)
        self.assertIn('"/torrents"', SOURCE)
        self.assertIn('"/stream/" + best', SOURCE)
        self.assertIn('i.setPackage(VLC)', SOURCE)
        self.assertIn('Intent.ACTION_VIEW', SOURCE)
        self.assertIn('"video/*"', SOURCE)
        self.assertNotIn("->", SOURCE)

    def test_launch_button_names_the_selected_app(self):
        self.assertIn('launch.setText("Запустить " + appName + " на приставке")', SOURCE)
        self.assertIn('"Запущено приложение для выбранной службы: " + appName', SOURCE)


if __name__ == "__main__":
    unittest.main()
