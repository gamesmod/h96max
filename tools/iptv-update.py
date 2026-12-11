#!/usr/bin/env python3
"""Runtime update of the IPTV playlist: build a candidate, validate it with the
same public-release gates, then replace the live file atomically with rollback.

Never stops playback: readers keep the old inode, os.replace is atomic.
Offline, download, validation, or write failures leave the current file intact.
"""
import argparse
import datetime
import json
import os
import pathlib
import subprocess
import sys
import tempfile

ROOT = pathlib.Path(__file__).resolve().parent.parent
DEFAULT_SOURCES = ROOT / "tools/iptv-sources.txt"


def log(event, **fields):
    row = {"ts": datetime.datetime.now(datetime.timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ"), "event": event}
    row.update(fields)
    print(json.dumps(row, ensure_ascii=False), flush=True)


def network_available(sources=DEFAULT_SOURCES, timeout=5):
    """Cheap online check: at least one configured source host must answer TCP."""
    import socket
    from urllib.parse import urlparse
    seen = set()
    for line in pathlib.Path(sources).read_text(encoding="utf-8").splitlines():
        fields = line.strip().split()
        if not fields or fields[0].startswith("#"):
            continue
        host = urlparse(fields[0]).hostname
        if not host or host in seen:
            continue
        seen.add(host)
        try:
            with socket.create_connection((host, 443), timeout=timeout):
                return True
        except OSError:
            continue
    return False


def build_candidate(out, sources=DEFAULT_SOURCES):
    subprocess.run(
        [sys.executable, "-I", str(ROOT / "tools/iptv-merge.py"),
         "--sources", str(sources), "--out", str(out)],
        check=True, capture_output=True, text=True)
    if not pathlib.Path(out).is_file() or pathlib.Path(out).stat().st_size == 0:
        raise RuntimeError("кандидатный плейлист пуст")


def validate(playlist, min_adult=20, sources=DEFAULT_SOURCES):
    proc = subprocess.run(
        [sys.executable, "-I", str(ROOT / "tools/check-public-release.py"),
         "--sources", str(sources), "--playlist", str(playlist), "--min-adult", str(min_adult)],
        capture_output=True, text=True)
    return proc.returncode == 0, (proc.stderr or proc.stdout).strip()


def atomic_replace(target, candidate):
    """Replace target with candidate atomically; keep one .bak copy; roll back on failure."""
    target = pathlib.Path(target)
    candidate = pathlib.Path(candidate)
    backup = target.with_suffix(target.suffix + ".bak")
    if target.exists():
        with open(target, "rb") as src, open(backup, "wb") as dst:
            dst.write(src.read())
            dst.flush()
            os.fsync(dst.fileno())
    tmp = target.with_suffix(target.suffix + ".new")
    try:
        with open(candidate, "rb") as src, open(tmp, "wb") as dst:
            dst.write(src.read())
            dst.flush()
            os.fsync(dst.fileno())
        os.replace(tmp, target)
        with open(target, "rb") as f:
            os.fsync(f.fileno())
    except BaseException:
        if tmp.exists():
            tmp.unlink()
        if backup.exists() and target.exists():
            os.replace(backup, target)
        raise
    return backup


def update(target, sources=DEFAULT_SOURCES, min_adult=20, online=None):
    target = pathlib.Path(target)
    if online is None:
        online = network_available(sources)
    if not online:
        log("iptv_update_skipped", reason="offline", target=str(target))
        return False, "offline", None
    version = datetime.datetime.now(datetime.timezone.utc).strftime("%Y%m%dT%H%M%SZ")
    with tempfile.TemporaryDirectory(prefix="iptv-update-") as work:
        candidate = pathlib.Path(work) / "iptv-candidate.m3u"
        log("iptv_update_start", version=version, target=str(target))
        try:
            build_candidate(candidate, sources)
        except Exception as e:
            log("iptv_update_failed", stage="download", version=version, error=str(e)[:200])
            return False, f"download: {e}", None
        ok, detail = validate(candidate, min_adult, sources)
        if not ok:
            log("iptv_update_failed", stage="validate", version=version, error=detail[:300])
            return False, f"validate: {detail}", None
        try:
            backup = atomic_replace(target, candidate)
        except Exception as e:
            log("iptv_update_failed", stage="replace", version=version, error=str(e)[:200])
            return False, f"replace: {e}", None
        size = target.stat().st_size if target.exists() else 0
        log("iptv_update_done", version=version, target=str(target), size=size, backup=str(backup))
        return True, "ok", version


def main():
    parser = argparse.ArgumentParser(description="Независимое обновление IPTV-плейлиста с валидацией и атомарной заменой.")
    parser.add_argument("--target", required=True, help="путь к живому плейлисту")
    parser.add_argument("--sources", default=str(DEFAULT_SOURCES))
    parser.add_argument("--min-adult", type=int, default=20)
    args = parser.parse_args()
    ok, message, version = update(args.target, args.sources, args.min_adult)
    if not ok:
        print(f"Ошибка: {message}", file=sys.stderr)
        return 1
    print(f"Плейлист обновлён: версия {version}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
