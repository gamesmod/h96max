#!/usr/bin/env python3
"""Проверка состава ABI и ID unsigned APK, не доверяем имени файла."""
import argparse
import hashlib
import json
from pathlib import Path
import re
import shutil
import subprocess
import zipfile

def json_source_sha():
    lock = json.loads(Path(__file__).with_name("source.lock.json").read_text())
    return lock["byedpi"]["commit"]

def verify(source, output, tools, byedpi_bin_dir):
    expected = {"armeabi-v7a", "arm64-v8a"}
    byedpi_assets = {
        "assets/byedpi/LICENSE",
        "assets/byedpi/source-sha.txt",
    }
    expected_source = json_source_sha()
    seen = set()
    for apk in sorted(source.glob("*.apk")):
        with zipfile.ZipFile(apk) as z:
            abis = {name.split("/")[1] for name in z.namelist()
                    if name.startswith("lib/") and name.endswith(".so")}
            if any("crashlytics" in name.lower() for name in z.namelist()):
                raise ValueError("Crashlytics resource")
            names = set(z.namelist())
            if not byedpi_assets <= names:
                raise ValueError("Missing pinned ByeDPI assets")
            if z.read("assets/byedpi/source-sha.txt").decode("ascii").strip() != expected_source:
                raise ValueError("Unexpected ByeDPI source SHA")
            if z.read("assets/byedpi/LICENSE") != (byedpi_bin_dir / "LICENSE").read_bytes():
                raise ValueError("APK ByeDPI license mismatch")
        if len(abis) != 1 or not abis <= expected or abis & seen:
            raise ValueError("Unexpected ABI: " + str(abis))
        abi = next(iter(abis))
        native_name = "lib/" + abi + "/libciadpi.so"
        with zipfile.ZipFile(apk) as z:
            if native_name not in z.namelist():
                raise ValueError("Missing packaged ByeDPI executable for " + abi)
            if z.getinfo(native_name).compress_type == zipfile.ZIP_STORED:
                raise ValueError("ByeDPI library must be extracted to nativeLibraryDir")
            with (byedpi_bin_dir / abi / "ciadpi").open("rb") as binary:
                if z.read(native_name) != binary.read():
                    raise ValueError("APK ByeDPI native library mismatch for " + abi)
        info = subprocess.check_output([str(tools/"aapt"), "dump", "badging", str(apk)], text=True)
        if not re.search(r"package: name='org\.tvbox\.panadoniktube'", info):
            raise ValueError("Unexpected package")
        match = re.search(r"sdkVersion:'(\d+)'", info)
        if not match or int(match[1]) > 32:
            raise ValueError("Android 12 incompatible minSdk")
        seen.add(abi)
        shutil.copyfile(apk, output / ("PanadonikTube-" + abi + "-unsigned.apk"))
    if seen != expected:
        raise ValueError("Missing APK ABI: " + str(expected-seen))
    files = sorted(output.glob("PanadonikTube-*-unsigned.apk"))
    (output/"SHA256SUMS").write_text("".join(hashlib.sha256(f.read_bytes()).hexdigest()+"  "+f.name+"\n" for f in files))
if __name__ == "__main__":
    p=argparse.ArgumentParser()
    p.add_argument("source", type=Path)
    p.add_argument("output", type=Path)
    p.add_argument("tools", type=Path)
    p.add_argument("--byedpi-bin-dir", type=Path, required=True)
    a=p.parse_args()
    verify(a.source,a.output,a.tools,a.byedpi_bin_dir)
