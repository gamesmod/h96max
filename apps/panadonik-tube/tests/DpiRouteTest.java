package org.tvbox.panadonikproxy;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.Proxy;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

public final class DpiRouteTest {
    private static void require(boolean value) {
        if (!value) throw new AssertionError();
    }

    private static void authBridge() throws Exception {
        ExecutorService worker = Executors.newSingleThreadExecutor();
        try (ServerSocket server = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))) {
            Future<?> peer = worker.submit(() -> {
                try (Socket client = server.accept()) {
                    DataInputStream in = new DataInputStream(client.getInputStream());
                    DataOutputStream out = new DataOutputStream(client.getOutputStream());
                    require(in.readUnsignedByte() == 5 && in.readUnsignedByte() == 1
                            && in.readUnsignedByte() == 2);
                    out.write(new byte[]{5, 2});
                    require(in.readUnsignedByte() == 1);
                    byte[] user = new byte[in.readUnsignedByte()];
                    in.readFully(user);
                    byte[] pass = new byte[in.readUnsignedByte()];
                    in.readFully(pass);
                    require("panadonik".equals(new String(user, StandardCharsets.US_ASCII)));
                    require("private-test-secret".equals(new String(pass, StandardCharsets.US_ASCII)));
                    out.write(new byte[]{1, 0});
                    require(in.readUnsignedByte() == 5 && in.readUnsignedByte() == 1
                            && in.readUnsignedByte() == 0 && in.readUnsignedByte() == 3);
                    byte[] host = new byte[in.readUnsignedByte()];
                    in.readFully(host);
                    require("r1.googlevideo.com".equals(new String(host, StandardCharsets.US_ASCII)));
                    require(in.readUnsignedShort() == 443);
                    out.write(new byte[]{5, 0, 0, 1, 127, 0, 0, 1, 0, 1});
                    byte[] ping = new byte[4];
                    in.readFully(ping);
                    out.write(ping);
                    out.flush();
                    require("PING".equals(new String(ping, StandardCharsets.US_ASCII)));
                } catch (Exception e) { throw new RuntimeException(e); }
                return null;
            });
            Gateway.Upstream route = Gateway.Upstream.forTestDpi(server.getLocalPort(), 0,
                    "panadonik", "private-test-secret");
            try (Socket tunnel = Gateway.connect(new Socket(Proxy.NO_PROXY), route,
                    "r1.googlevideo.com", 2000)) {
                tunnel.getOutputStream().write("PING".getBytes(StandardCharsets.US_ASCII));
                tunnel.getOutputStream().flush();
                byte[] response = new byte[4];
                new DataInputStream(tunnel.getInputStream()).readFully(response);
                require("PING".equals(new String(response, StandardCharsets.US_ASCII)));
            }
            peer.get(3, TimeUnit.SECONDS);
        } finally { worker.shutdownNow(); }
    }

    public static void main(String[] args) {
        String[] first = DpiProfiles.arguments(0);
        String[] second = DpiProfiles.arguments(1);
        require(Arrays.asList(first).contains(":googlevideo.com"));
        require(Arrays.asList(first).contains("--disorder"));
        require(Arrays.asList(first).contains("--tlsrec"));
        require(Arrays.asList(second).contains("--fake"));
        require(Arrays.asList(second).contains("--ttl"));
        try {
            DpiProfiles.arguments(DpiProfiles.COUNT);
            throw new AssertionError("unknown DPI profile accepted");
        } catch (IllegalArgumentException expected) { }

        Gateway.Upstream local = Gateway.Upstream.forTestDpi(20000, 0, "user", "secret");
        require(local.protocol.equals("dpi"));
        require(!local.toString().contains("user") && !local.toString().contains("secret"));
        try {
            new Gateway.Upstream("dpi", "127.0.0.1", 20000);
            throw new AssertionError("unapproved local route accepted");
        } catch (IllegalArgumentException expected) { }
        try {
            Gateway.Upstream.forLocalDpi(20000, 0, "user", "secret");
            throw new AssertionError("noncanonical local DPI port accepted");
        } catch (IllegalArgumentException expected) { }

        long now = 1000;
        ProxyPool pool = new ProxyPool();
        Gateway.Upstream publicProxy = new Gateway.Upstream("socks5", "8.8.8.8", 1080);
        pool.offer(publicProxy, now, 10, 20);
        require(pool.choose(now) == publicProxy);
        pool.offer(local, now, 100, 5);
        require(pool.choose(now) == publicProxy);
        require(pool.fail(publicProxy, now + 1) == local);
        try { authBridge(); }
        catch (Exception e) { throw new AssertionError(e); }
        System.out.println("DPI profile allowlist, local route guard, secret redaction, and priority: PASS");
    }
}
