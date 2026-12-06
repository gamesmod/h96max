package org.tvbox.smarttubeproxy;

import java.io.*;
import java.net.*;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.net.ssl.*;

final class ProxyChecker {
    static final int MEDIA_BYTES = 262144;
    private static final Pattern MEDIA_RANGE = Pattern.compile("bytes 0-([0-9]+)/([0-9]+)");

    static final class Result {
        final String status;
        final double mbps;
        final long ms;
        final boolean conclusive;

        Result(String status, double mbps, long ms) {
            this(status, mbps, ms, true);
        }

        Result(String status, double mbps, long ms, boolean conclusive) {
            this.status = status;
            this.mbps = mbps;
            this.ms = ms;
            this.conclusive = conclusive;
        }

        boolean usable() {
            return status.equals("WORKING") || status.equals("STABLE");
        }
    }

    static boolean validMedia(String value) {
        try {
            URL url = new URL(value);
            return value.length() <= 8192 && url.getProtocol().equals("https")
                && Gateway.permitted(url.getHost()) && url.getHost().endsWith(".googlevideo.com")
                && url.getPath().equals("/videoplayback") && url.getQuery() != null
                && url.getUserInfo() == null && url.getRef() == null
                && (url.getPort() == -1 || url.getPort() == 443)
                && value.matches("[!-~]+");
        } catch (Exception e) {
            return false;
        }
    }

    static Result check(Gateway.Upstream proxy, String media, int connect, int timeout, double minimum) {
        try {
            for (String host : new String[]{"www.youtube.com", "youtubei.googleapis.com", "i.ytimg.com"}) {
                try (Response response = open(proxy, new URL("https://" + host + "/"), "HEAD", "", connect, timeout)) {
                    int status = response.status;
                    boolean ok = status >= 200 && status < 400;
                    if (!host.equals("www.youtube.com")) ok |= status == 400 || status == 404 || status == 405;
                    if (!ok) return new Result("YOUTUBE_BLOCKED", 0, response.latency);
                }
            }
            boolean automatic = !validMedia(media);
            if (automatic) {
                try {
                    media = MediaResolver.resolve(proxy, connect, timeout);
                } catch (Exception e) {
                    return new Result("MEDIA_UNVERIFIED", 0, 0, false);
                }
            }
            Result first = sample(proxy, media, connect, timeout, minimum);
            if (first.status.equals("CDN_BLOCKED")) {
                return new Result("MEDIA_UNVERIFIED", 0, first.ms, false);
            }
            if (!first.usable()) return first;
            Result again = sample(proxy, media, connect, timeout, minimum);
            if (again.status.equals("CDN_BLOCKED")) return new Result("MEDIA_UNVERIFIED", 0, again.ms, false);
            if (!again.usable()) return again;
            return new Result("STABLE", Math.min(first.mbps, again.mbps), Math.max(first.ms, again.ms));
        } catch (SSLException e) {
            return new Result("TLS_ERROR", 0, 0);
        } catch (ConnectException | SocketTimeoutException e) {
            return new Result("UNREACHABLE", 0, 0);
        } catch (InterruptedIOException e) {
            return new Result("CANCELLED", 0, 0, false);
        } catch (IOException | RuntimeException e) {
            return new Result("PROTOCOL_ERROR", 0, 0);
        }
    }

    private static Result sample(Gateway.Upstream proxy, String media, int connect, int timeout, double minimum)
            throws IOException {
        try (Response response = open(proxy, new URL(media), "GET",
                "Range: bytes=0-" + (MEDIA_BYTES - 1) + "\r\n", connect, timeout)) {
            long start = System.nanoTime();
            Matcher range = MEDIA_RANGE.matcher(response.header("content-range"));
            String type = response.header("content-type");
            if (response.status != 206 || !range.matches() || !type.startsWith("video/")) {
                return new Result("CDN_BLOCKED", 0, response.latency);
            }
            long end = Long.parseLong(range.group(1)), size = Long.parseLong(range.group(2));
            if (end != MEDIA_BYTES - 1 || size <= end) {
                return new Result("CDN_BLOCKED", 0, response.latency);
            }
            byte[] body = response.body(MEDIA_BYTES);
            double mbps = body.length * 8000.0 / Math.max(1, System.nanoTime() - start);
            return new Result(body.length != MEDIA_BYTES || !mediaPrefix(body) ? "CDN_BLOCKED"
                : mbps < minimum ? "SLOW" : "WORKING", mbps, response.latency);
        }
    }

    static boolean mediaPrefix(byte[] bytes) {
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


    private static final java.util.concurrent.ScheduledExecutorService DEADLINES =
        java.util.concurrent.Executors.newSingleThreadScheduledExecutor(r -> {
            Thread thread = new Thread(r, "proxy-request-deadlines");
            thread.setDaemon(true);
            return thread;
        });

    static SSLSocket tls(Socket raw, String host, SSLSocketFactory factory) throws IOException {
        SSLSocket tls = (SSLSocket) factory.createSocket(raw, host, 443, true);
        SSLParameters params = tls.getSSLParameters();
        params.setEndpointIdentificationAlgorithm("HTTPS");
        tls.setSSLParameters(params);
        tls.startHandshake();
        return tls;
    }

    static Response open(Gateway.Upstream proxy, URL url, String method, String extra, int connect, int timeout)
            throws IOException {
        if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
        long start = System.nanoTime();
        Socket raw = Gateway.connect(proxy, url.getHost(), connect);
        java.util.concurrent.ScheduledFuture<?> deadline = DEADLINES.schedule(() -> {
            try { raw.close(); } catch (IOException ignored) { }
        }, Math.max(1, timeout - (System.nanoTime() - start) / 1000000), java.util.concurrent.TimeUnit.MILLISECONDS);
        try {
            raw.setSoTimeout(timeout);
            SSLSocketFactory factory = (SSLSocketFactory) SSLSocketFactory.getDefault();
            SSLSocket tls = tls(raw, url.getHost(), factory);
            String path = url.getFile().isEmpty() ? "/" : url.getFile();
            Gateway.write(tls.getOutputStream(), method + " " + path + " HTTP/1.1\r\nHost: "
                + url.getHost() + "\r\nConnection: close\r\nAccept-Encoding: identity\r\n" + extra + "\r\n");
            return new Response(tls, deadline, start);
        } catch (IOException | RuntimeException e) {
            deadline.cancel(false);
            raw.close();
            throw e;
        }
    }

    static final class Response implements Closeable {
        private final Socket socket;
        private final java.util.concurrent.Future<?> deadline;
        private final InputStream input;
        private final Map<String, String> headers = new HashMap<>();
        final int status;
        final long latency;

        Response(Socket socket, java.util.concurrent.Future<?> deadline, long start) throws IOException {
            this.socket = socket;
            this.deadline = deadline;
            input = new BufferedInputStream(socket.getInputStream());
            String line = Gateway.line(input);
            if (!line.matches("HTTP/1\\.[01] [0-9]{3}(?: .*)?")) throw new IOException("invalid HTTP status");
            status = Integer.parseInt(line.substring(9, 12));
            for (int size = line.length(); size <= 16384; ) {
                line = Gateway.line(input);
                size += line.length() + 2;
                if (line.isEmpty()) {
                    latency = (System.nanoTime() - start) / 1000000;
                    return;
                }
                int colon = line.indexOf(':');
                if (colon < 1) throw new IOException("invalid HTTP header");
                String name = line.substring(0, colon).toLowerCase(Locale.ROOT);
                String old = headers.put(name, line.substring(colon + 1).trim());
                if (old != null && Arrays.asList("content-length", "content-range", "transfer-encoding",
                        "content-encoding", "content-type").contains(name)) throw new IOException("ambiguous response");
            }
            throw new IOException("headers too large");
        }

        String header(String name) {
            return headers.getOrDefault(name, "");
        }

        byte[] body(int max) throws IOException {
            if (!header("content-encoding").isEmpty() && !header("content-encoding").equalsIgnoreCase("identity"))
                throw new IOException("unexpected encoding");
            ByteArrayOutputStream body = new ByteArrayOutputStream();
            String transfer = header("transfer-encoding"), length = header("content-length");
            if (transfer.equalsIgnoreCase("chunked") && length.isEmpty()) {
                for (int chunks = 0; chunks < 8192; chunks++) {
                    String line = Gateway.line(input).split(";", 2)[0];
                    if (!line.matches("[0-9a-fA-F]{1,8}")) throw new IOException("invalid chunk");
                    long count = Long.parseLong(line, 16);
                    if (count == 0) {
                        Gateway.headers(input);
                        return body.toByteArray();
                    }
                    append(body, count, max);
                    if (input.read() != '\r' || input.read() != '\n') throw new IOException("invalid chunk delimiter");
                }
            } else if (transfer.isEmpty() && length.matches("[0-9]{1,10}")) {
                append(body, Long.parseLong(length), max);
                return body.toByteArray();
            }
            throw new IOException("unsupported framing");
        }

        private void append(ByteArrayOutputStream body, long count, int max) throws IOException {
            if (count > max - body.size()) throw new IOException("body too large");
            byte[] buffer = new byte[8192];
            while (count > 0) {
                if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
                int read = input.read(buffer, 0, (int) Math.min(buffer.length, count));
                if (read < 0) throw new EOFException();
                body.write(buffer, 0, read);
                count -= read;
            }
        }

        @Override public void close() throws IOException {
            deadline.cancel(false);
            socket.close();
        }
    }
}
