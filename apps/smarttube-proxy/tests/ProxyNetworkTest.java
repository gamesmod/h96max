package org.tvbox.smarttubeproxy;

import java.io.*;
import java.net.*;
import java.util.Arrays;
import java.util.concurrent.*;
import java.security.KeyStore;
import javax.net.ssl.*;

public final class ProxyNetworkTest {
    private static final InetAddress LOOPBACK = InetAddress.getLoopbackAddress();

    private interface Peer {
        void run(Socket socket) throws Exception;
    }

    private interface Client {
        void run(InetSocketAddress address) throws Exception;
    }

    private static void exchange(Peer peer, Client client) throws Exception {
        ExecutorService worker = Executors.newSingleThreadExecutor();
        try (ServerSocket listener = new ServerSocket(0, 1, LOOPBACK)) {
            listener.setSoTimeout(2000);
            Future<?> work = worker.submit(() -> {
                try (Socket socket = listener.accept()) {
                    socket.setSoTimeout(2000);
                    peer.run(socket);
                }
                return null;
            });
            client.run(new InetSocketAddress(LOOPBACK, listener.getLocalPort()));
            work.get(3, TimeUnit.SECONDS);
        } finally {
            worker.shutdownNow();
        }
    }

    private static void require(boolean value) {
        if (!value) throw new AssertionError();
    }

    private static void http() throws Exception {
        exchange(socket -> {
            require(Gateway.line(socket.getInputStream()).equals("CONNECT www.youtube.com:443 HTTP/1.1"));
            Gateway.headers(socket.getInputStream());
            Gateway.write(socket.getOutputStream(), "HTTP/1.1 200 Connection established\r\n\r\n");
            socket.getOutputStream().write(42);
        }, endpoint -> {
            try (Socket tunnel = Gateway.connect("http", endpoint, "www.youtube.com", 1000)) {
                require(tunnel.getInputStream().read() == 42);
            }
        });
    }

    private static void socks5() throws Exception {
        exchange(socket -> {
            InputStream in = socket.getInputStream();
            DataInputStream data = new DataInputStream(in);
            byte[] handshake = new byte[3];
            data.readFully(handshake);
            require(Arrays.equals(handshake, new byte[]{5, 1, 0}));
            OutputStream out = socket.getOutputStream();
            out.write(new byte[]{5, 0});
            require(in.read() == 5 && in.read() == 1 && in.read() == 0 && in.read() == 3);
            byte[] host = new byte[in.read()];
            data.readFully(host);
            require(new String(host, "US-ASCII").equals("i.ytimg.com"));
            require(data.readUnsignedShort() == 443);
            out.write(new byte[]{5, 0, 0, 1, 0, 0, 0, 0, 0, 0, 42});
        }, endpoint -> {
            try (Socket tunnel = Gateway.connect("socks5", endpoint, "i.ytimg.com", 1000)) {
                require(tunnel.getInputStream().read() == 42);
            }
        });
    }

    private static void response(String wire, int cap, boolean valid) throws Exception {
        exchange(socket -> Gateway.write(socket.getOutputStream(), wire), endpoint -> {
            try (Socket socket = new Socket(endpoint.getAddress(), endpoint.getPort());
                 ProxyChecker.Response response =
                     new ProxyChecker.Response(socket, new FutureTask<>(() -> null), System.nanoTime())) {
                require(response.status == 206);
                require(Arrays.equals(response.body(cap), new byte[]{'a', 'b', 'c'}));
                require(valid);
            } catch (IOException e) {
                require(!valid);
            }
        });
    }

    private static void tls(String fixture, String host, boolean trust, boolean expected) throws Exception {
        KeyStore keys = KeyStore.getInstance("PKCS12");
        char[] password = "test-only".toCharArray();
        try (InputStream input = new FileInputStream(fixture)) {
            keys.load(input, password);
        }
        KeyManagerFactory managers = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
        managers.init(keys, password);
        SSLContext server = SSLContext.getInstance("TLS");
        server.init(managers.getKeyManagers(), null, null);
        TrustManagerFactory trustManagers = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        trustManagers.init(keys);
        SSLContext client = SSLContext.getInstance("TLS");
        client.init(null, trust ? trustManagers.getTrustManagers() : null, null);
        exchange(socket -> {
            try (SSLSocket endpoint = (SSLSocket) server.getSocketFactory().createSocket(
                    socket, "localhost", socket.getPort(), true)) {
                endpoint.setUseClientMode(false);
                endpoint.startHandshake();
                endpoint.getOutputStream().write(42);
            } catch (IOException e) {
                if (expected) throw e;
            }
        }, address -> {
            try (Socket raw = new Socket(address.getAddress(), address.getPort());
                 SSLSocket endpoint = ProxyChecker.tls(raw, host, client.getSocketFactory())) {
                require(expected && endpoint.getInputStream().read() == 42);
            } catch (SSLException e) {
                require(!expected);
            }
        });
    }

    private static void rankingAndCooldown() {
        ProxyCandidate http = new ProxyCandidate(new Gateway.Upstream("http", "8.8.8.8", 80));
        ProxyCandidate socks = new ProxyCandidate(new Gateway.Upstream("socks5", "8.8.4.4", 1080));
        ProxyChecker.Result success = new ProxyChecker.Result("STABLE", 35, 100);
        ProxyChecker.Result failure = new ProxyChecker.Result("UNREACHABLE", 0, 0);
        http.record(success, 1000, false);
        socks.record(success, 1000, false);
        require(socks.score(35, 500, 1) > http.score(35, 500, 1));
        require(socks.score(35, 500, 0) == http.score(35, 500, 0));
        require(!socks.usable(7000, 6000));
        socks.record(failure, 2000, true);
        require(socks.usable(2000, 6000));
        socks.record(new ProxyChecker.Result("MEDIA_UNVERIFIED", 0, 0, false), 3000, true);
        require(socks.usable(3000, 6000) && socks.failures == 1);
        socks.record(failure, 4000, true);
        require(!socks.usable(4000, 6000) && socks.retryAfter == 304000);
        socks.record(success, 304000, false);
        require(socks.usable(304000, 6000));
    }

    public static void main(String[] args) throws Exception {
        for (String rejected : new String[]{"127.0.0.1", "10.1.1.1", "100.64.1.1", "198.18.1.1",
                "169.254.169.254", "192.168.1.1", "192.0.2.1", "224.1.1.1", "1.01.1.1", "localhost"}) {
            require(!Gateway.publicV4(rejected));
        }
        require(Gateway.publicV4("8.8.8.8"));
        require(!Gateway.permitted("youtube.com.example.org"));
        require(!ProxyChecker.mediaPrefix("<html>challenge</html>".getBytes("US-ASCII")));
        require(ProxyChecker.mediaPrefix(new byte[]{0, 0, 0, 16, 'f', 't', 'y', 'p',
            'i', 's', 'o', 'm', 0, 0, 0, 0, 0, 0, 0, 16, 'm', 'd', 'a', 't',
            1, 2, 3, 4, 5, 6, 7, 8}));
        tls(args[0], "www.youtube.com", true, true);
        tls(args[0], "i.ytimg.com", true, false);
        tls(args[0], "www.youtube.com", false, false);
        rankingAndCooldown();
        http();
        socks5();
        exchange(socket -> Thread.sleep(500), endpoint -> {
            try (Socket ignored = Gateway.connect("http", endpoint, "www.youtube.com", 150)) {
                throw new AssertionError("handshake exceeded deadline");
            } catch (IOException expected) { }
        });
        String status = "HTTP/1.1 206 Partial Content\r\n";
        response(status + "Content-Length: 3\r\n\r\nabc", 3, true);
        response(status + "Content-Length: 3\r\n\r\nab", 3, false);
        response(status + "Content-Length: 3\r\nContent-Length: 3\r\n\r\nabc", 3, false);
        response(status + "Transfer-Encoding: chunked\r\n\r\n1\r\na\r\n2\r\nbc\r\n0\r\n\r\n", 3, true);
        response(status + "Transfer-Encoding: chunked\r\n\r\n3\r\nabc\r\n0\r\n\r\n", 2, false);
        response(status + "Transfer-Encoding: chunked\r\nContent-Length: 3\r\n\r\n", 3, false);
        System.out.println("Java: CONNECT, SOCKS5, deadline, address filtering, media prefix, TLS trust/hostname, HTTP framing, ranking/cooldown passed");
    }
}
