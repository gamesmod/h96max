package org.tvbox.tubetransport;

import java.net.URL;

/** Recognizes eligible CDN URLs and a media container with payload in a byte-range probe. */
public final class MediaSample {
    private MediaSample() {}

    /** Effective throughput includes route setup, TLS, time to first byte, and body transfer. */
    public static double megabitsPerSecond(long bytes, long startedAtNanos, long finishedAtNanos) {
        if (bytes <= 0 || finishedAtNanos <= startedAtNanos) return 0;
        return bytes * 8000.0 / (finishedAtNanos - startedAtNanos);
    }

    public static boolean validUrl(String value) {
        try {
            URL url = new URL(value);
            return value.length() <= 8192 && url.getProtocol().equals("https")
                && url.getHost().matches("[a-z0-9.-]{1,253}") && url.getHost().endsWith(".googlevideo.com")
                && url.getPath().equals("/videoplayback") && url.getQuery() != null
                && url.getUserInfo() == null && url.getRef() == null
                && (url.getPort() == -1 || url.getPort() == 443)
                && value.matches("[!-~]+");
        } catch (Exception e) {
            return false;
        }
    }

    public static boolean hasMediaPayload(byte[] bytes) {
        if (bytes.length < 16) return false;
        if ((bytes[0] & 255) == 0x1a && (bytes[1] & 255) == 0x45
                && (bytes[2] & 255) == 0xdf && (bytes[3] & 255) == 0xa3) {
            String prefix = new String(bytes, 4, Math.min(256, bytes.length - 4),
                java.nio.charset.StandardCharsets.US_ASCII);
            if (!prefix.contains("webm")) return false;
            for (int i = 8; i < bytes.length - 16; i++) {
                if ((bytes[i] & 255) == 0x1f && (bytes[i + 1] & 255) == 0x43
                        && (bytes[i + 2] & 255) == 0xb6 && (bytes[i + 3] & 255) == 0x75) return true;
            }
            return false;
        }
        java.nio.ByteBuffer boxes = java.nio.ByteBuffer.wrap(bytes);
        int size = boxes.getInt(0);
        if (size < 16 || size > 4096 || size > bytes.length || boxes.getInt(4) != 0x66747970) return false;
        for (int offset = size; offset <= bytes.length - 8; ) {
            long length = boxes.getInt(offset) & 0xffffffffL;
            int type = boxes.getInt(offset + 4);
            if (type == 0x6d646174) {
                int payload = offset + 8;
                if (length < 16 || bytes.length - payload < 8) return false;
                for (int i = payload; i < Math.min(bytes.length, payload + 64); i++) {
                    if (bytes[i] != 0) return true;
                }
                return false;
            }
            if (length < 8 || length > bytes.length - offset) return false;
            offset += (int) length;
        }
        return false;
    }
}
