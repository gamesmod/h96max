#!/usr/bin/env bash
# Builds the lab binaries only. The firmware and APK build do not call this script.
set -euo pipefail

if [[ $# != 1 ]]; then
    echo "Использование: ANDROID_NDK_HOME=/path/to/ndk bash $0 НОВЫЙ_КАТАЛОГ" >&2
    exit 2
fi
: "${ANDROID_NDK_HOME:?Укажите Android NDK}"
out=$(realpath -m "$1")
toolchain="$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/linux-x86_64/bin"
sha=7efde1b1296eaaa187b70e951894dde17527489c

for compiler in armv7a-linux-androideabi24-clang aarch64-linux-android24-clang; do
    test -x "$toolchain/$compiler" || { echo "Не найден компилятор $compiler" >&2; exit 1; }
done

mkdir "$out"
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
git -C "$work" init -q
git -C "$work" fetch --depth=1 https://github.com/hufrea/byedpi.git "$sha"
git -C "$work" checkout --detach FETCH_HEAD
test "$(git -C "$work" rev-parse HEAD)" = "$sha"

make -C "$work" CC="$toolchain/armv7a-linux-androideabi24-clang"
install -D -m 755 "$work/ciadpi" "$out/armeabi-v7a/ciadpi"
make -C "$work" clean
make -C "$work" CC="$toolchain/aarch64-linux-android24-clang"
install -D -m 755 "$work/ciadpi" "$out/arm64-v8a/ciadpi"
cp "$work/LICENSE" "$out/LICENSE"
git -C "$work" rev-parse HEAD > "$out/source-sha.txt"
(cd "$out" && sha256sum armeabi-v7a/ciadpi arm64-v8a/ciadpi > SHA256SUMS)
