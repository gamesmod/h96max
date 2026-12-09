#!/usr/bin/env bash
# Builds the lab binaries only. The firmware and APK build do not call this script.
set -euo pipefail
script_dir=$(cd "$(dirname "$0")" && pwd)
project_dir=$(cd "$script_dir/.." && pwd)

if [[ $# != 1 ]]; then
    echo "Использование: ANDROID_NDK_HOME=/path/to/ndk bash $0 НОВЫЙ_КАТАЛОГ" >&2
    exit 2
fi
: "${ANDROID_NDK_HOME:?Укажите Android NDK}"
out=$(realpath -m "$1")
toolchain="$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/linux-x86_64/bin"
readarray -t source < <(python3 - "$project_dir/source.lock.json" <<'PY'
import json, sys
locked = json.load(open(sys.argv[1]))["byedpi"]
print(locked["repository"])
print(locked["commit"])
PY
)
repository=${source[0]}
sha=${source[1]}

for compiler in armv7a-linux-androideabi24-clang aarch64-linux-android24-clang; do
    test -x "$toolchain/$compiler" || { echo "Не найден компилятор $compiler" >&2; exit 1; }
done

mkdir "$out"
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
git -C "$work" init -q
git -C "$work" fetch --depth=1 "$repository" "$sha"
git -C "$work" checkout --detach FETCH_HEAD
test "$(git -C "$work" rev-parse HEAD)" = "$sha"
python3 "$script_dir/patch-byedpi-auth.py" "$work"

make -C "$work"
python3 "$script_dir/test-byedpi-auth.py" "$work/ciadpi"
make -C "$work" clean

make -C "$work" CC="$toolchain/armv7a-linux-androideabi24-clang"
install -D -m 755 "$work/ciadpi" "$out/armeabi-v7a/ciadpi"
make -C "$work" clean
make -C "$work" CC="$toolchain/aarch64-linux-android24-clang"
install -D -m 755 "$work/ciadpi" "$out/arm64-v8a/ciadpi"
cp "$work/LICENSE" "$out/LICENSE"
git -C "$work" rev-parse HEAD > "$out/source-sha.txt"
sha256sum "$script_dir/patch-byedpi-auth.py" | awk '{print $1}' > "$out/patch-sha256.txt"
(cd "$out" && sha256sum armeabi-v7a/ciadpi arm64-v8a/ciadpi > SHA256SUMS)
