import unittest
from patch_source import replace_once, transform, PATHS, LOCK, route_sources

class SourcePatchTests(unittest.TestCase):
    def test_context_missing(self):
        for s in ["absent", "old old"]:
            with self.assertRaises(ValueError):
                replace_once(s, "old", "new")
    def test_media_client(self):
        s = "import com.liskovsoft.sharedutils.okhttp.OkHttpManager;\nint source = tweaksData.getPlayerDataSource();\n    /**\n     * Use OkHttp for networking\nOkHttpDataSourceFactory dataSourceFactory = new OkHttpDataSourceFactory(OkHttpManager.instance().getMediaClient(), USER_AGENT,"
        result = transform(next(p for p in PATHS if p.endswith("/ExoMediaSourceFactory.java")), s)
        self.assertIn('PLAYER_DATA_SOURCE_OKHTTP', result)
        self.assertIn('new org.tvbox.panadonikproxy.MediaCalls', result)
        self.assertIn('isPanadonikProxy() ?', result)
    def test_id_and_abis(self):
        s = """        classpath 'com.google.gms:google-services:4.3.15'
        classpath 'com.google.firebase:firebase-crashlytics-gradle:2.7.1'
// The first letter of the flavor name must be in uppercase
if (true) { apply plugin: 'com.google.gms.google-services' }
android {
    versionName "32.63-cn-20261008-r101"
    versionCode 2554
    def project = "SmartTube"
    applicationId "app.smarttube.fdroid"
    include 'armeabi-v7a', 'arm64-v8a', 'x86' // comment
    abiFilters 'armeabi-v7a', 'arm64-v8a'
    abiFilters 'armeabi-v7a', 'arm64-v8a', 'x86'
    universalApk true
}
"""
        result = transform("smarttubetv/build.gradle", s)
        self.assertIn(LOCK["applicationId"], result)
        self.assertIn("versionCode 2557", result)
        self.assertIn('versionName "32.63-cn-20261008-r101-panadonik.4"', result)
        self.assertIn('resConfigs "ru", "en"', result)
        self.assertNotIn("'x86'", result)
        self.assertNotIn("com.google.gms", result)
        self.assertNotIn("firebase-crashlytics-gradle", result)
        self.assertIn("universalApk false", result)
        self.assertNotIn("abiFilters", result)
    def test_failover_hook(self):
        path = next(p for p in PATHS if p.endswith("/ErrorFixerController.java"))
        source = """    private VideoLoaderController mVideoLoaderController;
    public void onLongBuffering() {
        if (isStreamEnded()) {
        } else if (!mBufferingDetector.isPlayable()) {
        }
    }
    public void onBuffering() {}
    public void onSeekEnd() {}
    public void onPlay() {}
    public void onPause() {}
    public void onFinish() {}
    public void onEngineReleased() {}
    public void onNewVideo(Video item) {
        if (!TextUtils.equals(videoId, mForbidden403VideoId)) {
        }
    }
"""
        source += """    private void runEngineErrorAction() {
        if (isStreamEnded()) {
        } else if (!mBufferingDetector.isPlayable()) {
        }
    }
"""
        s = transform(path, source)
        self.assertEqual(s.count("armRouteRecovery();"), 2)
        self.assertIn("Utils.postDelayed(mRouteRecovery, 5_000);", s)
        self.assertIn("Utils.postDelayed(mRouteRecovery, 3_000);", s)
        self.assertNotIn("isOfflineVideo()", s)
        self.assertEqual(s.count("Utils.removeCallbacks(mRouteRecovery);"), 6)
        self.assertIn("rotateOnBuffering()", s)
        self.assertEqual(s.count("} else if (lowerRouteQuality()) {"), 1)
        self.assertIn("invalidateCache()", s)
        self.assertIn("reloadVideo()", s)
    def test_sources(self):
        rows = route_sources()
        ids = {row["id"] for row in rows}
        self.assertEqual(len(ids), len(rows))
        self.assertLessEqual(len(ids), 32)
        self.assertTrue({"proxifly", "monosans", "thespeedx", "fusionproxies", "vakhov_txt"} <= ids)
        self.assertTrue(all(row.get("enabled", True) for row in rows))
        self.assertTrue({"txt", "json", "csv", "html", "geonode"} <= {row["format"] for row in rows})
        self.assertTrue(all(url.startswith("https://") for row in rows for url in row["urls"]))
    def test_autoupdate_disabled(self):
        s = "    public void start(boolean forceCheck) {\n        update();\n    }\n    @Override\n"
        self.assertNotIn("update();", transform(next(p for p in PATHS if p.endswith("/AppUpdatePresenter.java")), s))
    def test_rus_english_brand(self):
        path = "smarttubetv/src/stfdroid/res/values/strings.xml"
        self.assertEqual(transform(path, "SmartTube F-Droid / SmartTube F-Droid"), "Panadonik Tube / Panadonik Tube")

if __name__ == "__main__":
    unittest.main()
