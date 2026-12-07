#!/usr/bin/env python3
"""Lab probe for an instance whose operator permits automated clients."""
import argparse
import http.client
import ipaddress
import json
import re
import socket
import ssl
import time
from urllib.parse import quote, urlsplit

MEDIA_BYTES = 262144
TLS = ssl.create_default_context()


def https_url(value):
    url = urlsplit(value)
    if (url.scheme != "https" or not url.hostname or url.username or url.password
            or url.port not in (443, None) or url.fragment):
        raise ValueError("invalid HTTPS URL")
    return url


def origin(value):
    url = https_url(value)
    if url.path not in ("", "/") or url.query:
        raise ValueError("invalid origin")
    return f"https://{url.netloc}"


class PublicConnection(http.client.HTTPSConnection):
    def connect(self):
        addresses = socket.getaddrinfo(self.host, self.port, type=socket.SOCK_STREAM)
        if not addresses or any(
                not ipaddress.ip_address(info[4][0]).is_global
                or ipaddress.ip_address(info[4][0]).is_multicast for info in addresses):
            raise OSError("nonpublic destination")
        family, kind, proto, _, address = addresses[0]
        with socket.socket(family, kind, proto) as raw:
            raw.settimeout(self.timeout)
            raw.connect(address)
            # Duplicate for TLS ownership while preserving the address already checked.
            self.sock = TLS.wrap_socket(raw.dup(), server_hostname=self.host)


def request(value, media=False):
    url = https_url(value)
    conn = PublicConnection(url.hostname, port=443, timeout=4)
    start = time.monotonic()
    try:
        headers = {"Accept-Encoding": "identity", "User-Agent": "Panadonik-Tube-instance-lab/1"}
        if media:
            headers["Range"] = f"bytes=0-{MEDIA_BYTES - 1}"
        path = url.path or "/"
        conn.request("GET", path + (f"?{url.query}" if url.query else ""), headers=headers)
        response = conn.getresponse()
        elapsed = time.monotonic() - start
        if response.status != (206 if media else 200):
            raise ValueError("unusable status")
        if not media:
            data = response.read(1024 * 1024 + 1)
            if len(data) > 1024 * 1024:
                raise ValueError("oversized API response")
            return json.loads(data)
        bounds = re.fullmatch(r"bytes 0-(\d+)/(\d+)", response.headers.get("Content-Range", ""))
        mime = response.headers.get("Content-Type", "")
        if (not bounds or not mime.startswith("video/")
                or int(bounds[1]) != MEDIA_BYTES - 1 or int(bounds[2]) < MEDIA_BYTES
                or response.headers.get("Content-Encoding", "identity") != "identity"):
            raise ValueError("unusable media range")
        body = response.read(MEDIA_BYTES)
        if len(body) != MEDIA_BYTES or not (
                body[4:8] == b"ftyp" and b"mdat" in body[8:]
                or body.startswith(b"\x1a\x45\xdf\xa3") and b"\x1f\x43\xb6\x75" in body
        ):
            raise ValueError("missing media payload")
        return {"bytes": len(body), "ttfbMs": round(elapsed * 1000),
                "mbps": round(len(body) * 8 / (max(0.001, time.monotonic() - start) * 1_000_000), 2)}
    finally:
        conn.close()


def probe(provider, api, media, video_id):
    report = {"provider": provider, "stage": "api", "usable": False}
    try:
        request(api + ("/api/v1/stats" if provider == "invidious" else "/config"))
        report["stage"] = "search"
        query = quote(video_id)
        hits = request(api + (f"/api/v1/search?q={query}&type=video" if provider == "invidious"
                              else f"/search?q={query}&filter=videos"))
        hits = hits if provider == "invidious" else hits["items"]
        if not isinstance(hits, list) or not hits:
            return report
        report["stage"] = "metadata"
        details = request(api + (f"/api/v1/videos/{video_id}?local=true" if provider == "invidious"
                                 else f"/streams/{video_id}"))
        if not details.get("title"):
            return report
        report["stage"] = "media"
        report["dashAdvertised"] = bool(details.get("dash") or details.get("dashUrl"))
        report["hlsAdvertised"] = bool(details.get("hls") or details.get("hlsUrl"))
        key = "adaptiveFormats" if provider == "invidious" else "videoStreams"

        def eligible(row):
            height = row.get("height") or row.get("quality", "0").split("p", 1)[0]
            raw_url = row.get("url")
            if not raw_url or not str(height).isdigit() or int(height) < 720:
                return None
            url = https_url(raw_url)
            if f"https://{url.netloc}" != media:
                return None
            return int(height), raw_url

        choices = [item for row in details.get(key, []) if (item := eligible(row))]
        for height, url in sorted(choices, key=lambda item: -item[0])[:2]:
            try:
                result = request(url, media=True)
            except (ValueError, OSError, http.client.HTTPException):
                continue
            if result["mbps"] >= (10 if height >= 1080 else 5):
                return dict(report, **result, height=height, usable=True)
        return report
    except (ValueError, TypeError, KeyError, AttributeError, OSError, http.client.HTTPException):
        return report


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("provider", choices=("invidious", "piped"))
    parser.add_argument("--api-origin", required=True, type=origin)
    parser.add_argument("--media-origin", required=True, type=origin)
    parser.add_argument("--video-id", required=True)
    parser.add_argument("--operator-allows-automated-probes", required=True, action="store_true")
    args = parser.parse_args()
    if not re.fullmatch(r"[A-Za-z0-9_-]{11}", args.video_id):
        parser.error("invalid video id")
    result = probe(args.provider, args.api_origin, args.media_origin, args.video_id)
    print(json.dumps(result))
    return 0 if result["usable"] else 1


if __name__ == "__main__":
    raise SystemExit(main())
