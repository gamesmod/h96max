#!/usr/bin/env python3
"""Точечные изменения зафиксированной версии; несовпадение контекста блокирует сборку."""
import argparse
import json
from pathlib import Path
import shutil
import subprocess

BASE = "common/src/main/java/com/liskovsoft/smartyoutubetv2/common/"
LOCK = json.loads(Path(__file__).with_name("source.lock.json").read_text())
def replace_once(text, old, new):
    if text.count(old) != 1:
        raise ValueError("Контекст патча не уникален: " + old[:120])
    return text.replace(old, new, 1)

def transform(path, text):
    if path == "smarttubetv/build.gradle":
        text = replace_once(text, 'applicationId "app.smarttube.fdroid"', 'applicationId "org.tvbox.panadoniktube"\n            resConfigs "ru", "en"')
        text = replace_once(text, "include 'armeabi-v7a', 'arm64-v8a', 'x86' //", "include 'armeabi-v7a', 'arm64-v8a' //")
        text = replace_once(text, "universalApk true", "universalApk false")
        text = replace_once(text, "abiFilters 'armeabi-v7a', 'arm64-v8a', 'x86'", "// ARM ABI selected by splits")
        # AGP rejects ndk.abiFilters and splits.abi together.
        text = text.replace("abiFilters 'armeabi-v7a', 'arm64-v8a'", "// ARM ABI selected by splits")
        text = replace_once(text, 'def project = "SmartTube"', 'def project = "PanadonikTube"')
        text = replace_once(text, 'versionName "32.63-cn-20261008-r101"', 'versionName "32.63-cn-20261008-r101-panadonik.4"')
        text = replace_once(text, "versionCode 2554", "versionCode 2557")
        # F-Droid build does not use these plugins. Keep other flavors declared for Gradle variant matching.
        text = replace_once(text, "        classpath 'com.google.gms:google-services:4.3.15'", "")
        text = replace_once(text, "        classpath 'com.google.firebase:firebase-crashlytics-gradle:2.7.1'", "")
        start = text.index('// The first letter of the flavor name is uppercase') if '// The first letter of the flavor name is uppercase' in text else text.index('// The first letter of the flavor name must be in uppercase')
        end = text.index('\nandroid {', start)
        text = text[:start] + '// Panadonik: no Google Services / Crashlytics build plugins.\n' + text[end:]
        text = replace_once(text, "\nandroid {", "\nandroid {\n    packagingOptions { doNotStrip '**/libciadpi.so'; jniLibs { useLegacyPackaging true } }")
        return text
    if path == "smarttubetv/src/stfdroid/res/values/strings.xml":
        if text.count("SmartTube F-Droid") != 2:
            raise ValueError("branding context")
        return text.replace("SmartTube F-Droid", "Panadonik Tube")
    if path == "leanbackassistant/src/stfdroid/res/values/strings.xml":
        return replace_once(text, "app.smarttube.fdroid.search_provider", "org.tvbox.panadoniktube.search_provider")
    if path == "leanbackassistant/src/stfdroid/res/xml/searchable.xml":
        if text.count("app.smarttube.fdroid.search_provider") != 2:
            raise ValueError("authority context")
        return text.replace("app.smarttube.fdroid.search_provider", "org.tvbox.panadoniktube.search_provider")
    if path.endswith("/MainUIData.java"):
        return replace_once(text, "mIsCardTextAutoScrollEnabled = Helpers.parseBoolean(split, 8, true);", "mIsCardTextAutoScrollEnabled = Helpers.parseBoolean(split, 8, false);")
    if path.endswith("/ExoMediaSourceFactory.java"):
        text = replace_once(text, "int source = tweaksData.getPlayerDataSource();",
            "int source = isPanadonikProxy() ? PlayerTweaksData.PLAYER_DATA_SOURCE_OKHTTP : tweaksData.getPlayerDataSource();")
        text = replace_once(text, "    /**\n     * Use OkHttp for networking",
            """    private static boolean isPanadonikProxy() {
        return org.tvbox.panadonikproxy.AutoProxy.enabled();
    }

    /**
     * Use OkHttp for networking""")
        return replace_once(text,
            "new OkHttpDataSourceFactory(OkHttpManager.instance().getMediaClient(), USER_AGENT,",
            """new OkHttpDataSourceFactory(
                new org.tvbox.panadonikproxy.MediaCalls(OkHttpManager.instance().getMediaClient()), USER_AGENT,""")
    if path.endswith("/AppUpdatePresenter.java"):
        # Disable even if a later caller accidentally invokes updater for fdroid.
        start = text.index("    public void start(boolean forceCheck) {")
        end = text.index("\n    @Override", start)
        return text[:start] + """    public void start(boolean forceCheck) {
        // Panadonik updates only via the reviewed project release channel.
        if (forceCheck) {
            MessageHelpers.showMessage(getContext(), "Обновление через Panadonik");
        }
    }
""" + text[end:]
    if path.endswith("/MainApplication.java"):
        return replace_once(text, "        setupGlobalExceptionHandler();",
            "        org.tvbox.panadonikproxy.AutoProxy.start(this);\n        setupGlobalExceptionHandler();")
    if path.endswith("/SplashPresenter.java"):
        # The managed selector is installed before network clients initialize.
        return replace_once(text, "if (GeneralData.instance(getContext()).isProxyEnabled()) {",
            "if (!org.tvbox.panadonikproxy.AutoProxy.enabled() && GeneralData.instance(getContext()).isProxyEnabled()) {")
    if path.endswith("/GeneralSettingsPresenter.java"):
        start=text.index("    private void appendProxyManager(AppDialogPresenter settingsPresenter, List<OptionItem> options) {")
        end=text.index("\n    private void appendConscrypt",start)
        method="""    private void appendProxyManager(AppDialogPresenter settingsPresenter, List<OptionItem> options) {
        options.add(UiOptionItem.from("Подключение: автоматический резерв",
                option -> org.tvbox.panadonikproxy.AutoProxy.setEnabled(getContext(), option.isSelected()),
                org.tvbox.panadonikproxy.AutoProxy.configured(getContext())));
        options.add(UiOptionItem.from("Ротация при деградации",
                option -> org.tvbox.panadonikproxy.AutoProxy.setRotation(getContext(), option.isSelected()),
                org.tvbox.panadonikproxy.AutoProxy.rotationConfigured(getContext())));
        options.add(UiOptionItem.from("Повторить диагностику · " + org.tvbox.panadonikproxy.AutoProxy.status(getContext()),
                option -> org.tvbox.panadonikproxy.AutoProxy.refresh(), false));
        options.add(UiOptionItem.from("Ручной HTTP/SOCKS прокси (отключает автопрокси)",
                option -> {
                    if (option.isSelected()) {
                        org.tvbox.panadonikproxy.AutoProxy.setEnabled(getContext(), false);
                        mPlayerTweaksData.setPlayerDataSource(PlayerTweaksData.PLAYER_DATA_SOURCE_OKHTTP);
                        mGeneralData.setProxyEnabled(true);
                        new WebProxyDialog(getContext()).enable(true);
                        settingsPresenter.closeDialog();
                    } else {
                        mGeneralData.setProxyEnabled(false);
                        new WebProxyDialog(getContext()).enable(false);
                    }
                    OkHttpManager.unhold();
                }, mGeneralData.isProxyEnabled() && !org.tvbox.panadonikproxy.AutoProxy.configured(getContext())));
    }
"""
        return text[:start]+method+text[end:]
    if path.endswith("/ErrorFixerController.java"):
        text = replace_once(text,
            "    private VideoLoaderController mVideoLoaderController;",
            """    private VideoLoaderController mVideoLoaderController;
    private final Runnable mRouteRecovery = this::pollRouteRecovery;
    private int mRouteChecksRemaining;
    private int mRouteQualityCeiling = Integer.MAX_VALUE;

    private void armRouteRecovery() {
        if (!org.tvbox.panadonikproxy.AutoProxy.enabled()) return;
        mRouteChecksRemaining = 4;
        Utils.postDelayed(mRouteRecovery, 5_000);
    }

    private void pollRouteRecovery() {
        if (recoverRoute() || --mRouteChecksRemaining <= 0) return;
        Utils.postDelayed(mRouteRecovery, 3_000);
    }

    private boolean recoverRoute() {
        if (getPlayer() == null || getVideo() == null || isStreamEnded()
                || !org.tvbox.panadonikproxy.AutoProxy.rotateOnBuffering()) return false;
        Utils.removeCallbacks(mRouteRecovery);
        mBufferingDetector.reset();
        YouTubeServiceManager.instance().invalidateCache();
        mVideoLoaderController.reloadVideo();
        return true;
    }

    private boolean lowerRouteQuality() {
        if (!org.tvbox.panadonikproxy.AutoProxy.enabled() || getPlayer() == null
                || !mBufferingDetector.isPlayable()) return false;
        FormatItem current = getPlayer().getVideoFormat();
        List<FormatItem> formats = getPlayer().getVideoFormats();
        if (current == null || formats == null) return false;
        int height = Math.min(mRouteQualityCeiling, current.getHeight());
        int target = height > 720 ? 720 : height > 480 ? 480 : height > 360 ? 360 : 0;
        FormatItem best = null;
        for (FormatItem format : formats) {
            if (format.getTrack() == null || format.getHeight() < 360 || format.getHeight() > target) continue;
            if (best == null || format.getHeight() > best.getHeight()) best = format;
        }
        if (best == null) return false;
        mRouteQualityCeiling = best.getHeight();
        getPlayerData().setTempVideoFormat(best);
        getPlayer().setFormat(best);
        return true;
    }""")
        text = replace_once(text, "    public void onLongBuffering() {",
            "    public void onLongBuffering() {\n        if (recoverRoute()) return;")
        buffering_start = text.index("    public void onLongBuffering() {")
        buffering_end = text.index("    public void onBuffering() {", buffering_start)
        text = text[:buffering_start] + replace_once(text[buffering_start:buffering_end],
            "        } else if (!mBufferingDetector.isPlayable()) {",
            """        } else if (lowerRouteQuality()) {
            return;
        } else if (!mBufferingDetector.isPlayable()) {""") + text[buffering_end:]
        for event in ("onBuffering", "onSeekEnd"):
            signature = f"    public void {event}() {{"
            text = replace_once(text, signature, signature + "\n        armRouteRecovery();")
        for event, signature in (
                ("onPlay", ""), ("onPause", ""), ("onFinish", ""),
                ("onEngineReleased", ""), ("onNewVideo", "Video item")):
            anchor = f"    public void {event}({signature}) {{"
            text = replace_once(text, anchor,
                anchor + "\n        Utils.removeCallbacks(mRouteRecovery);")
        return replace_once(text,
            "if (!TextUtils.equals(videoId, mForbidden403VideoId)) {",
            """if (!TextUtils.equals(videoId, mForbidden403VideoId)) {
            mRouteQualityCeiling = Integer.MAX_VALUE;
            org.tvbox.panadonikproxy.AutoProxy.resetPlayback();""")
    raise ValueError("Unknown patch path")

PATHS = [
    "smarttubetv/build.gradle",
    "smarttubetv/src/stfdroid/res/values/strings.xml",
    "leanbackassistant/src/stfdroid/res/values/strings.xml",
    "leanbackassistant/src/stfdroid/res/xml/searchable.xml",
    BASE + "prefs/MainUIData.java",
    BASE + "exoplayer/ExoMediaSourceFactory.java",
    BASE + "app/presenters/dialogs/AppUpdatePresenter.java",
    "smarttubetv/src/main/java/com/liskovsoft/smartyoutubetv2/tv/ui/main/MainApplication.java",
    BASE + "app/presenters/SplashPresenter.java",
    BASE + "app/presenters/settings/GeneralSettingsPresenter.java",
    BASE + "app/models/playback/controllers/ErrorFixerController.java",
]

def route_sources():
    directory = Path(__file__).parent.parent / "smarttube-proxy"
    configured = json.loads((directory / "sources.json").read_text())
    extended = json.loads((directory / "proxy-sources.json").read_text())
    configured_publishers = {"proxyscrape", "geonode", "proxmint", "vakhov"}
    return configured + [source for source in extended if source["id"] not in configured_publishers]


def apply(root, byedpi_bin_dir=None):
    root = root.resolve()
    sha = subprocess.check_output(["git", "-C", str(root), "rev-parse", "HEAD"], text=True).strip()
    if sha != LOCK["commit"]:
        raise ValueError("Неожиданная версия SmartTube: " + sha)
    if subprocess.check_output(["git","-C",str(root),"status","--porcelain"],text=True).strip():
        raise ValueError("Требуется чистое дерево исходников")
    shared = root / "SharedModules"
    shared_patch = root / "patches/04-okhttp-media-client-sharedutils.patch"
    subprocess.run(["git","-C",str(shared),"apply","--ignore-space-change","--check",str(shared_patch)],check=True)
    subprocess.run(["git","-C",str(shared),"apply","--ignore-space-change",str(shared_patch)],check=True)
    changes = {}
    for name in PATHS:
        file = root / name
        raw = file.read_bytes()
        sep = "\r\n" if b"\r\n" in raw else "\n"
        data = raw.decode("utf-8").replace("\r\n", "\n")
        changes[file] = transform(name, data).replace("\n", sep).encode("utf-8")
    for file, data in changes.items():
        file.write_bytes(data)
    # Build overlay belongs to the common module; assets are embedded in the final APK.
    overlay = Path(__file__).with_name("overlay")
    dest = root / "common/src/main/java/org/tvbox/panadonikproxy"
    dest.mkdir(parents=True, exist_ok=True)
    for java in overlay.glob("*.java"):
        (dest / java.name).write_bytes(java.read_bytes())
    shared_media = Path(__file__).parent.parent / "smarttube-proxy/src/org/tvbox/tubetransport"
    transport = dest.parent / "tubetransport"
    transport.mkdir(exist_ok=True)
    (transport / "MediaSample.java").write_bytes((shared_media / "MediaSample.java").read_bytes())
    assets = root / "smarttubetv/src/main/assets"
    assets.mkdir(parents=True, exist_ok=True)
    (assets / "sources.json").write_text(json.dumps(route_sources(), indent=2) + "\n")
    if byedpi_bin_dir is not None:
        byedpi_bin_dir = byedpi_bin_dir.resolve()
        for abi in LOCK["abis"]:
            binary = byedpi_bin_dir / abi / "ciadpi"
            if not binary.is_file():
                raise ValueError("Missing pinned ByeDPI binary for " + abi)
            target = root / "smarttubetv/src/main/jniLibs" / abi / "libciadpi.so"
            target.parent.mkdir(parents=True, exist_ok=True)
            shutil.copyfile(binary, target)
        metadata = assets / "byedpi"
        metadata.mkdir(parents=True, exist_ok=True)
        shutil.copyfile(byedpi_bin_dir / "LICENSE", metadata / "LICENSE")
        (metadata / "source-sha.txt").write_text(LOCK["byedpi"]["commit"] + "\n")
    print("Патчи применены:", len(changes))

if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("source", type=Path)
    parser.add_argument("--byedpi-bin-dir", type=Path)
    arguments = parser.parse_args()
    apply(arguments.source, arguments.byedpi_bin_dir)
