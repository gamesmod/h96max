package org.tvbox.panadonikproxy;

import java.nio.ByteBuffer;
import java.util.HashMap;
import java.util.Map;
import org.tvbox.tubetransport.MediaSample;

public final class MediaSampleTest {
    private static void check(boolean condition, String reason) {
        if (!condition) throw new AssertionError(reason);
    }

    public static void main(String[] args) {
        check(Math.abs(MediaSample.megabitsPerSecond(1_000_000, 10, 1_000_000_010) - 8.0) < 0.001,
                "throughput uses the full elapsed request time");
        check(MediaSample.megabitsPerSecond(1_000_000, 10, 10) == 0, "zero-duration sample is unusable");
        check(MediaSample.validUrl("https://r1.googlevideo.com/videoplayback?id=fixture"), "valid CDN URL");
        for (String url : new String[]{
                "http://r1.googlevideo.com/videoplayback?id=fixture",
                "https://r1.googlevideo.com.evil.test/videoplayback?id=fixture",
                "https://user@r1.googlevideo.com/videoplayback?id=fixture",
                "https://r1.googlevideo.com:8443/videoplayback?id=fixture",
                "https://r1.googlevideo.com/videoplayback?id=fixture\r\nHost: evil.test",
                "https://r1.googlevideo.com/redirect?id=fixture"}) {
            check(!MediaSample.validUrl(url), "refuse unsafe or ineligible URL");
        }

        Map<String, String> headers = new HashMap<>();
        headers.put("content-type", "video/mp4");
        headers.put("content-range", "bytes 0-262143/1000000");
        headers.put("content-length", "262144");
        check(ProxyChecker.mediaLength(206, headers) == 262144, "complete range");
        check(ProxyChecker.mediaLength(200, headers) == 0, "HTTP 200 is not a range");
        headers.put("content-length", "131072");
        check(ProxyChecker.mediaLength(206, headers) == 0, "range and length must match");

        byte[] body = new byte[128];
        ByteBuffer.wrap(body).putInt(16).putInt(0x66747970);
        ByteBuffer.wrap(body, 16, 16).putInt(112).putInt(0x6d646174).putLong(0);
        check(!MediaSample.hasMediaPayload(body), "empty media payload");
        body[24] = 1;
        check(MediaSample.hasMediaPayload(body), "MP4 media payload");
    }
}
