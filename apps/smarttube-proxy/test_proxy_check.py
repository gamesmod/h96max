import subprocess
import unittest
from pathlib import Path
from unittest.mock import patch
import proxy_check as p

class ProxyTests(unittest.TestCase):
    def test_dedup(self):
        self.assertEqual(p.parse(b"8.8.8.8:1080\nsocks5://8.8.8.8:1080\n127.0.0.1:80\nhttp://8.8.4.4:80\n", "socks5", "txt"),
                         {("socks5","8.8.8.8",1080)})
    def test_invalid(self):
        for line in ("10.0.0.1:80","169.254.169.254:80","8.8.8.8:0","8.8.8.8:65536","foo:80","8.8.8.8:80@evil"):
            self.assertIsNone(p.normalize(line,"http"))
    def test_json(self):
        self.assertEqual(p.parse(b'{"data":[{"ip":"8.8.8.8","port":1080,"protocols":["socks5"]}]}',"socks5","geonode"),
                         {("socks5","8.8.8.8",1080)})
        self.assertEqual(p.parse(b'{"proxies":[{"ip":"8.8.4.4","port":443,"protocol":"https"}]}',"https","json"),
                         {("https","8.8.4.4",443)})
    def test_csv_and_html(self):
        self.assertEqual(p.parse(b'protocol,ip,port\nhttp,8.8.8.8,8080\n',"http","csv"),
                         {("http","8.8.8.8",8080)})
        self.assertEqual(p.parse(b'<table><tr><td>8.8.4.4</td><td>3128</td></tr></table>',"http","html"),
                         {("http","8.8.4.4",3128)})
    def test_redaction(self):
        value=p.redact("failed https://user:secret@8.8.8.8:443 and socks5://1.1.1.1:1080")
        self.assertNotIn("secret",value); self.assertNotIn("8.8.8.8",value); self.assertNotIn("1.1.1.1",value)
    def test_media_url(self):
        self.assertTrue(p.media_valid("https://r1.googlevideo.com/videoplayback?x=1"))
        self.assertFalse(p.media_valid("https://googlevideo.com/"))
        self.assertFalse(p.media_valid("https://r1.googlevideo.com.evil.test/videoplayback?x=1"))
    def test_watch_response(self):
        watch = (b'<script>ytInitialPlayerResponse = {"streamingData":{"adaptiveFormats":['
                 b'{"url":"https://r1.googlevideo.com/videoplayback?x=1","mimeType":"video/mp4"}]}};</script>')
        self.assertEqual(p.extract_watch_url(watch), "https://r1.googlevideo.com/videoplayback?x=1")
        self.assertIsNone(p.extract_watch_url(watch.replace(b"googlevideo.com", b"example.org")))
        self.assertIsNone(p.extract_watch_url(watch.replace(b'"url"', b'"signatureCipher"')))

    def test_media_payload(self):
        headers = b"HTTP/1.1 206 Partial Content\r\nContent-Range: bytes 0-262143/999999\r\n\r\n"
        media = (b"\x00\x00\x00\x10ftypmp42\x00\x00\x00\x00"
                 b"\x00\x00\x00\x10mdat12345678").ljust(p.MEDIA_BYTES, b"\x00")
        self.assertTrue(p.media_payload(headers, media))
        self.assertFalse(p.media_payload(headers.replace(b"262143", b"262142"), media))
        self.assertFalse(p.media_payload(headers, media[:-1]))
        self.assertFalse(p.media_payload(headers, b"x" * p.MEDIA_BYTES))

    def test_media_request_writes_the_body_to_the_probe_file(self):
        def curl(args, **kwargs):
            self.assertEqual(args.count("--output"), 1)
            Path(args[args.index("--dump-header") + 1]).write_bytes(
                b"HTTP/1.1 206 Partial Content\r\nContent-Range: bytes 0-262143/999999\r\n\r\n")
            Path(args[args.index("--output") + 1]).write_bytes(
                (b"\x00\x00\x00\x10ftypmp42\x00\x00\x00\x00"
                 b"\x00\x00\x00\x10mdat12345678").ljust(p.MEDIA_BYTES, b"\x00"))
            return subprocess.CompletedProcess(args, 0, stdout="206 262144 0.1 1500000 video/mp4")

        with patch.object(p.subprocess, "run", side_effect=curl):
            result = p.request(("http", "8.8.8.8", 8080),
                               "https://r1.googlevideo.com/videoplayback?fixture=1", media=True)
        self.assertEqual(p.classify_media(result, 10), "WORKING")

    def test_media_status(self):
        self.assertEqual(p.classify_media((0,206,p.MEDIA_BYTES,100,12,"video/mp4",True),10),"WORKING")
        self.assertEqual(p.classify_media((0,206,p.MEDIA_BYTES,100,2,"video/mp4",True),10),"SLOW")
        self.assertEqual(p.classify_media((0,200,p.MEDIA_BYTES,100,12,"text/html",False),10),"CDN_BLOCKED")
        self.assertEqual(p.classify_media((60,0,0,0,0,"",False),10),"TLS_ERROR")

if __name__ == "__main__":
    unittest.main()
