package org.tvbox.panadonikproxy;

import android.content.Context;
import android.os.Build;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.List;

/** Owns the app-scoped, authenticated ByeDPI SOCKS process. */
final class ByeDpiProcess {
    static final int PORT = Gateway.DPI_PORT;
    private static final String USER = "panadonik";
    private final SecureRandom random = new SecureRandom();
    private Process child;
    private int profile = -1;
    private String password;
    private Gateway.Upstream route;

    synchronized Gateway.Upstream start(Context context, int requestedProfile) throws IOException {
        if (requestedProfile < 0 || requestedProfile >= DpiProfiles.COUNT)
            throw new IllegalArgumentException("Unknown DPI profile");
        if (profile == requestedProfile && child != null && running(child) && socksReady()) return route;
        stop();

        File executable = executable(context);
        password = randomToken();
        List<String> command = new ArrayList<>();
        command.add(executable.getAbsolutePath());
        command.add("--ip");
        command.add("127.0.0.1");
        command.add("--port");
        command.add(Integer.toString(PORT));
        command.add("--max-conn");
        command.add("32");
        command.add("--no-udp");
        command.add("--hosts");
        command.add(":googlevideo.com");
        command.add("--socks5-user");
        command.add(USER);
        command.add("--socks5-pass");
        command.add(password);
        for (String argument : DpiProfiles.arguments(requestedProfile)) command.add(argument);
        try {
            child = new ProcessBuilder(command).redirectErrorStream(true).start();
        } catch (IOException e) {
            clear();
            throw e;
        }
        drain(child.getInputStream());
        profile = requestedProfile;
        route = Gateway.Upstream.forLocalDpi(PORT, profile, USER, password);
        if (!awaitReady(child, USER, password)) {
            stop();
            throw new IOException("Local DPI proxy did not become ready");
        }
        return route;
    }

    synchronized boolean ready(int expectedProfile) {
        return child != null && profile == expectedProfile && running(child) && socksReady();
    }

    synchronized int profile() { return profile; }

    synchronized void stop() {
        Process previous = child;
        clear();
        if (previous == null) return;
        previous.destroy();
        for (int i = 0; i < 50 && running(previous); i++) {
            try { Thread.sleep(10); }
            catch (InterruptedException e) { Thread.currentThread().interrupt(); break; }
        }
        if (running(previous) && Build.VERSION.SDK_INT >= 26) previous.destroyForcibly();
    }

    private void clear() {
        child = null;
        profile = -1;
        password = null;
        route = null;
    }

    private static boolean running(Process process) {
        try { process.exitValue(); return false; }
        catch (IllegalThreadStateException alive) { return true; }
    }

    private static boolean awaitReady(Process process, String user, String pass) {
        for (int attempt = 0; attempt < 50; attempt++) {
            if (!running(process)) return false;
            if (socksReady(user, pass)) return true;
            try { Thread.sleep(100); }
            catch (InterruptedException e) { Thread.currentThread().interrupt(); return false; }
        }
        return false;
    }

    private boolean socksReady() {
        return socksReady(USER, password);
    }

    static boolean socksReady(String user, String pass) {
        if (user == null || pass == null) return false;
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(InetAddress.getByName("127.0.0.1"), PORT), 200);
            socket.setSoTimeout(200);
            OutputStream out = socket.getOutputStream();
            InputStream in = socket.getInputStream();
            out.write(new byte[]{5, 1, 2});
            out.flush();
            if (in.read() != 5 || in.read() != 2) return false;
            byte[] name = user.getBytes("US-ASCII");
            byte[] secret = pass.getBytes("US-ASCII");
            if (name.length > 255 || secret.length > 255) return false;
            out.write(new byte[]{1, (byte) name.length});
            out.write(name);
            out.write((byte) secret.length);
            out.write(secret);
            out.flush();
            return in.read() == 1 && in.read() == 0;
        } catch (Exception e) {
            return false;
        }
    }

    private static File executable(Context context) throws IOException {
        // The signed APK packages this as a native library. Never copy it to writable app data:
        // targetSdk 29+ cannot execve code from the writable app home (Android 10 W^X rule).
        File binary = new File(context.getApplicationInfo().nativeLibraryDir, "libciadpi.so");
        if (!binary.isFile() || !binary.canExecute())
            throw new IOException("Packaged ByeDPI executable is unavailable");
        return binary;
    }

    private void drain(InputStream input) {
        Thread thread = new Thread(() -> {
            try {
                byte[] buffer = new byte[1024];
                while (input.read(buffer) != -1) { /* discard native diagnostics */ }
            } catch (IOException ignored) { }
        }, "byedpi-output");
        thread.setDaemon(true);
        thread.start();
    }

    private String randomToken() {
        byte[] bytes = new byte[24];
        random.nextBytes(bytes);
        StringBuilder value = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) value.append(String.format(java.util.Locale.ROOT, "%02x", b & 0xff));
        return value.toString();
    }
}
