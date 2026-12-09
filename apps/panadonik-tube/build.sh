#!/bin/bash
# Сборка только исходников; не скачивать готовые SmartTube APK.
set -euo pipefail
cd "$(dirname "$0")"
ROOT=$PWD
SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
test -n "$SDK"
for f in "$SDK/platforms/android-34/android.jar" "$SDK/build-tools/30.0.3/aapt" "$SDK/ndk/21.0.6113669/source.properties"; do test -e "$f" || { echo "Нет SDK: $f"; exit 1; }; done
SHA=$(python3 -c 'import json; print(json.load(open("source.lock.json"))["commit"])')
URL=$(python3 -c 'import json; print(json.load(open("source.lock.json"))["repository"])')
NDK=$(python3 -c 'import json; print(json.load(open("source.lock.json"))["ndk"])')
W=$(mktemp -d)
BYEDPI_WORK=$(mktemp -d)
trap 'rm -rf "$W" "$BYEDPI_WORK"' EXIT
git -C "$W" init -q
git -C "$W" remote add origin "$URL"
git -C "$W" fetch --depth=1 origin "$SHA"
git -C "$W" checkout --detach FETCH_HEAD
test "$(git -C "$W" rev-parse HEAD)" = "$SHA"
git -C "$W" -c protocol.file.allow=never submodule update --init --recursive --depth 1
ANDROID_NDK_HOME="$SDK/ndk/$NDK" bash "$ROOT/experiments/build-byedpi.sh" "$BYEDPI_WORK/byedpi"
python3 "$ROOT/patch_source.py" "$W" --byedpi-bin-dir "$BYEDPI_WORK/byedpi"
git -C "$W" add -N common/src/main/java/org/tvbox/panadonikproxy common/src/main/java/org/tvbox/tubetransport smarttubetv/src/main/assets/sources.json smarttubetv/src/main/assets/byedpi smarttubetv/src/main/jniLibs
git -C "$W" -c core.whitespace=cr-at-eol diff --check
mkdir -p out
git -C "$W" submodule status --recursive > out/SUBMODULES.txt
git -C "$W" diff --binary > out/PANADONIK.patch
cp "$W/LICENSE" out/LICENSE.smarttube
cp source.lock.json out/source.lock.json
cp patch_source.py out/BUILD-PATCHER.py
cp "$W/patches/04-okhttp-media-client-sharedutils.patch" out/SMARTTUBE-CN-SHAREDMODULES.patch
cp "$BYEDPI_WORK/byedpi/LICENSE" out/LICENSE.byedpi
cp "$BYEDPI_WORK/byedpi/source-sha.txt" out/BYEDPI-SOURCE-SHA.txt
cp "$BYEDPI_WORK/byedpi/patch-sha256.txt" out/BYEDPI-PATCH-SHA256.txt
(cd "$BYEDPI_WORK/byedpi" && sha256sum -c SHA256SUMS)
(cd "$W" && bash gradlew :smarttubetv:assembleStfdroidRelease --no-daemon --console=plain --max-workers=2)
python3 "$ROOT/verify_apks.py" "$W/smarttubetv/build/outputs/apk/stfdroid/release" "$ROOT/out" "$SDK/build-tools/30.0.3" --byedpi-bin-dir "$BYEDPI_WORK/byedpi"
