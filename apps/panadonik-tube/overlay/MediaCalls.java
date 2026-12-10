package org.tvbox.panadonikproxy;

import java.net.Proxy;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

import okhttp3.Call;
import okhttp3.OkHttpClient;
import okhttp3.Request;

/** Keeps OkHttp cancellation and connection pools scoped to the selected transport. */
public final class MediaCalls implements Call.Factory {
    private static final Set<String> ANONYMOUS_HEADERS = new HashSet<>(Arrays.asList(
            "accept", "accept-encoding", "cache-control", "connection", "icy-metadata", "range", "user-agent"));

    private final OkHttpClient original;
    private final OkHttpClient direct;
    private OkHttpClient backup;
    private Proxy backupProxy;

    public MediaCalls(OkHttpClient original) {
        this.original = original;
        direct = original.newBuilder().proxy(Proxy.NO_PROXY).build();
    }

    @Override public Call newCall(Request request) {
        if (!AutoProxy.enabled()) return original.newCall(request);
        if (isAnonymousGet(request)) {
            OkHttpClient routed = backupClient(AutoProxy.localProxy());
            String mime = request.url().queryParameter("mime");
            boolean videoCandidate = mime == null || mime.toLowerCase(Locale.ROOT).startsWith("video/");
            if (routed != null && AutoProxy.useBackup(request.url().toString(), videoCandidate)) return routed.newCall(request);
        }
        return direct.newCall(request);
    }

    private synchronized OkHttpClient backupClient(Proxy local) {
        if (local == null) return null;
        if (backup != null && local.equals(backupProxy)) return backup;
        backup = new OkHttpClient.Builder()
                .proxy(local)
                .connectTimeout(original.connectTimeoutMillis(), java.util.concurrent.TimeUnit.MILLISECONDS)
                .readTimeout(original.readTimeoutMillis(), java.util.concurrent.TimeUnit.MILLISECONDS)
                .followRedirects(false)
                .followSslRedirects(false)
                .proxyAuthenticator((route, response) -> {
                    String token = AutoProxy.localAuthorization();
                    if (token.equals(response.request().header("Proxy-Authorization"))) return null;
                    return response.request().newBuilder().header("Proxy-Authorization", token).build();
                })
                .build();
        backupProxy = local;
        return backup;
    }

    static boolean isAnonymousGet(Request request) {
        if (!"GET".equals(request.method()) || request.body() != null) return false;
        for (String name : request.headers().names()) {
            if (!ANONYMOUS_HEADERS.contains(name.toLowerCase(Locale.ROOT))) return false;
        }
        return true;
    }
}
