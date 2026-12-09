package org.tvbox.panadonikproxy;

import java.io.InputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.security.KeyStore;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocket;

public final class MediaProbeIntegrationTest {
    private static final String CDN = "fixture.googlevideo.com";
    private static final String MEDIA_URL = "https://" + CDN + "/videoplayback?id=fixture";
    private static final int TIMEOUT = 2500;

    private static void require(boolean value) {
        if (!value) throw new AssertionError();
    }

    private static SSLContext fixtureServer(String store) throws Exception {
        KeyStore keys = KeyStore.getInstance("PKCS12");
        char[] password = "test-only".toCharArray();
        try (InputStream input = Files.newInputStream(Paths.get(store))) {
            keys.load(input, password);
        }
        KeyManagerFactory managers = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
        managers.init(keys, password);
        SSLContext context = SSLContext.getInstance("TLS");
        context.init(managers.getKeyManagers(), null, null);
        return context;
    }

    private static void respond(SSLContext context, ServerSocket listener, boolean good, long headerDelayMillis) throws Exception {
        try (Socket client = listener.accept()) {
            client.setSoTimeout(TIMEOUT);
            require(Gateway.line(client.getInputStream()).equals("CONNECT " + CDN + ":443 HTTP/1.1"));
            Gateway.headers(client.getInputStream());
            Gateway.write(client.getOutputStream(), "HTTP/1.1 200 Connection established\r\n\r\n");
            try (SSLSocket tls = (SSLSocket) context.getSocketFactory().createSocket(client, CDN, 443, false)) {
                tls.setUseClientMode(false);
                tls.startHandshake();
                require(Gateway.line(tls.getInputStream()).startsWith("GET /videoplayback?"));
                InputStream request = tls.getInputStream();
                boolean range = false;
                for (String line = Gateway.line(request); !line.isEmpty(); line = Gateway.line(request)) {
                    range |= line.equals("Range: bytes=0-262143");
                }
                require(range);
                if (headerDelayMillis > 0) Thread.sleep(headerDelayMillis);
                if (!good) {
                    Gateway.write(tls.getOutputStream(), "HTTP/1.1 403 Forbidden\r\nContent-Length: 0\r\n\r\n");
                    return;
                }
                Gateway.write(tls.getOutputStream(), "HTTP/1.1 206 Partial Content\r\nContent-Type: video/mp4\r\n"
                        + "Content-Length: 262144\r\nContent-Range: bytes 0-262143/524288\r\n\r\n");
                ByteBuffer media = ByteBuffer.allocate(262144).putInt(16).putInt(0x66747970).putLong(0);
                media.putInt(524288 - 16).putInt(0x6d646174).putLong(1);
                tls.getOutputStream().write(media.array());
            }
        }
    }

    private static void probe(SSLContext context, boolean secondPasses) throws Exception {
        ExecutorService workers = Executors.newSingleThreadExecutor();
        try (ServerSocket listener = new ServerSocket(0, 2, InetAddress.getLoopbackAddress())) {
            listener.setSoTimeout(2 * TIMEOUT);
            Future<?> checks = workers.submit(() -> {
                respond(context, listener, true, 0);
                respond(context, listener, secondPasses, 0);
                return null;
            });
            Gateway.Upstream route = Gateway.Upstream.forTest("http", "127.0.0.1", listener.getLocalPort());
            ProxyChecker.Result result = ProxyChecker.check(route, MEDIA_URL, TIMEOUT, 0);
            checks.get(2L * TIMEOUT, TimeUnit.MILLISECONDS);
            require(result.status.equals(secondPasses ? "STABLE" : "CDN_BLOCKED"));
        } finally {
            workers.shutdownNow();
        }
    }

    private static void delayedHeadersCountAgainstThroughput(SSLContext context) throws Exception {
        ExecutorService workers = Executors.newSingleThreadExecutor();
        try (ServerSocket listener = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            listener.setSoTimeout(TIMEOUT);
            Future<?> checks = workers.submit(() -> {
                respond(context, listener, true, 1800);
                return null;
            });
            Gateway.Upstream route = Gateway.Upstream.forTest("http", "127.0.0.1", listener.getLocalPort());
            ProxyChecker.Result result = ProxyChecker.check(route, MEDIA_URL, TIMEOUT, 1.5);
            checks.get(TIMEOUT, TimeUnit.MILLISECONDS);
            require(result.status.equals("SLOW"));
            require(result.mbps < 1.5);
        } finally {
            workers.shutdownNow();
        }
    }

    public static void main(String[] args) throws Exception {
        System.setProperty("javax.net.ssl.trustStore", args[0]);
        System.setProperty("javax.net.ssl.trustStorePassword", "test-only");
        SSLContext context = fixtureServer(args[0]);
        probe(context, true);
        probe(context, false);
        delayedHeadersCountAgainstThroughput(context);
        System.out.println("CONNECT, trusted TLS, video range, failed second probe and effective throughput: PASS");
    }
}
