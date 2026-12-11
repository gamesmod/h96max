package org.tvbox.panadonikproxy;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Network;
import android.os.SystemClock;
import android.util.Log;

import java.net.InetSocketAddress;
import java.net.Proxy;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;

/** ByeDPI is the primary media route once validated; public proxies stay backups. The player starts direct only until the first probe. */
public final class AutoProxy {
    private static final String TAG = "PanadonikProxy";
    private static final int PARALLEL = 4;
    private static final long SAMPLE_AGE = 90_000;
    private static final long SWITCH_INTERVAL = 15_000;
    private static final double MIN_MBPS = 5;
    private static final ProxyPool pool = new ProxyPool();
    private static final Gateway gateway = new Gateway(true);
    private static final ByeDpiProcess dpi = new ByeDpiProcess();
    private static final ScheduledExecutorService clock = Executors.newSingleThreadScheduledExecutor();
    private static final ExecutorService discovery = Executors.newSingleThreadExecutor();
    private static final ExecutorService workers = Executors.newFixedThreadPool(PARALLEL);
    private static final AtomicBoolean scanQueued = new AtomicBoolean();
    private static volatile Proxy local;
    private static Context context;
    private static Network defaultNetwork;
    private static boolean networkDown;
    private static ProxyState state;
    private static long refreshed, lastRotate, sampleAt, lastMediaAt;
    private static boolean backupRequested;
    private static Gateway.Upstream lastUsedBackup;
    private static boolean restartScan;
    private static int switches;
    private static boolean refreshRequested;
    private static boolean started;
    private static String sample;
    private static double speed;
    private static long measuredAt;
    private static String lastProbe;
    private static long dpiFailureAt;
    private static boolean mediaRequestSeen;
    private static final List<Gateway.Upstream> pending = new ArrayList<>();
    private static boolean discovering;
    private static int cursor;
    private static int nextDpiProfile;

    private static long now() { return SystemClock.elapsedRealtime(); }

    public static boolean enabled() { return local != null && state.enabled(); }
    public static boolean configured(Context ctx) { return new ProxyState(ctx).enabled(); }
    public static boolean rotationConfigured(Context ctx) { return new ProxyState(ctx).rotate(); }

    public static synchronized String status(Context ctx) {
        Gateway.Upstream current = pool.current();
        String route = !enabled() || current == null ? "прямой"
                : current.protocol.equals("dpi") ? "ByeDPI (основной)" : current.protocol;
        long time = now();
        if (!configured(ctx)) return "автоматический резерв выключен";
        if (local == null) return "прямой · резерв недоступен: локальный шлюз не запущен";
        String status;
        if (networkDown) {
            status = "нет сети";
        } else if (sample == null || time - sampleAt >= SAMPLE_AGE) {
            status = mediaRequestSeen
                    ? "нет свежего видеозапроса CDN для проверки"
                    : "видеозапрос CDN ещё не получен";
        } else if (measuredAt == 0) {
            status = "видеозапрос получен; проба ещё не завершена";
        } else {
            status = String.format(java.util.Locale.ROOT, "%s, %d с назад", lastProbe,
                    (time - measuredAt) / 1000);
            if (speed > 0) status += String.format(java.util.Locale.ROOT, ", %.1f Мбит/с", speed);
        }
        if (dpiFailureAt != 0 && sample != null && time - sampleAt < SAMPLE_AGE) {
            status += String.format(java.util.Locale.ROOT, " · ByeDPI не запустился %d с назад",
                    (time - dpiFailureAt) / 1000);
        }
        return String.format(java.util.Locale.ROOT, "%s · резерв: %d · последняя проба: %s",
                route, pool.size(time), status);
    }

    public static synchronized void setEnabled(Context ctx, boolean value) {
        new ProxyState(ctx).setEnabled(value);
        if (!value) {
            dpi.stop();
            resetPlayback();
        }
    }

    public static void setRotation(Context ctx, boolean value) { new ProxyState(ctx).setRotate(value); }

    public static synchronized void refresh() {
        refreshRequested = true;
        requestScan();
    }

    public static synchronized void start(Context ctx) {
        if (started) return;
        started = true;
        context = ctx.getApplicationContext();
        state = new ProxyState(context);
        bindGateway();
        ConnectivityManager connectivity = context.getSystemService(ConnectivityManager.class);
        if (connectivity != null && android.os.Build.VERSION.SDK_INT >= 24
                && context.checkSelfPermission(android.Manifest.permission.ACCESS_NETWORK_STATE)
                    == android.content.pm.PackageManager.PERMISSION_GRANTED) {
            defaultNetwork = connectivity.getActiveNetwork();
            networkDown = defaultNetwork == null;
            connectivity.registerDefaultNetworkCallback(new ConnectivityManager.NetworkCallback() {
                @Override public void onAvailable(Network network) { networkChanged(network, false); }
                @Override public void onLost(Network network) { networkChanged(network, true); }
            });
        }
        clock.scheduleWithFixedDelay(AutoProxy::tick, 10, 10, TimeUnit.SECONDS);
    }

    private static synchronized void bindGateway() {
        if (local != null) return;
        try {
            gateway.start();
            local = new Proxy(Proxy.Type.HTTP, new InetSocketAddress("127.0.0.1", gateway.port()));
        } catch (java.io.IOException e) {
            Log.e(TAG, "Local media gateway unavailable");
        }
    }

    private static synchronized void networkChanged(Network network, boolean lost) {
        boolean isCurrentNetwork = network.equals(defaultNetwork);
        if ((lost && !isCurrentNetwork) || (!lost && isCurrentNetwork)) return;
        defaultNetwork = lost ? null : network;
        networkDown = lost;
        dpi.stop();
        state.setDpiProfile(-1);
        nextDpiProfile = 0;
        resetPlayback();
        refreshRequested = true;
    }

    public static synchronized void resetPlayback() {
        dpi.stop();
        state.setDpiProfile(-1);
        nextDpiProfile = 0;
        backupRequested = false;
        sample = null;
        lastUsedBackup = null;
        restartScan = true;
        measuredAt = 0;
        lastProbe = null;
        speed = 0;
        dpiFailureAt = 0;
        mediaRequestSeen = false;
        lastRotate = 0;
        lastMediaAt = 0;
        switches = 0;
        pool.clear();
        gateway.select(null);
    }

    public static Proxy localProxy() { return local; }
    public static String localAuthorization() { return "Panadonik " + gateway.token(); }

    public static synchronized boolean useBackup(String url, boolean videoCandidate) {
        if (!enabled() || networkDown || !ProxyChecker.validMedia(url)) return false;
        long time = now();
        if (lastMediaAt != 0 && time - lastMediaAt >= SAMPLE_AGE) resetPlayback();
        lastMediaAt = time;
        mediaRequestSeen = true;
        if (videoCandidate && (sample == null || time - sampleAt >= SAMPLE_AGE)) {
            sample = url;
            sampleAt = time;
            measuredAt = 0;
            lastProbe = null;
            speed = 0;
            dpiFailureAt = 0;
            requestScan();
        }
        boolean dpiReady = pool.hasDpi(time);
        if ((!backupRequested && !dpiReady) || !selectBackup(time)) return false;
        lastUsedBackup = pool.current();
        return true;
    }

    public static synchronized boolean rotateOnBuffering() {
        if (!enabled() || networkDown || !state.rotate() || sample == null || switches >= 2) return false;
        long time = now();
        if (lastRotate != 0 && time - lastRotate < SWITCH_INTERVAL) return false;
        if (lastUsedBackup != null) {
            pool.fail(lastUsedBackup, time);
            lastUsedBackup = null;
        }
        backupRequested = true;
        requestScan();
        if (!selectBackup(time)) return false;
        lastRotate = time;
        switches++;
        return true;
    }

    private static boolean selectBackup(long time) {
        Gateway.Upstream next = pool.choose(time);
        gateway.select(next);
        return next != null;
    }

    private static void requestScan() {
        if (!scanQueued.compareAndSet(false, true)) return;
        clock.execute(() -> {
            try { tick(); }
            finally { scanQueued.set(false); }
        });
    }

    private static void tick() {
        if (local == null) bindGateway();
        String media;
        boolean reload;
        boolean restart;
        long time = now();
        synchronized (AutoProxy.class) {
            if (!enabled() || networkDown || sample == null) return;
            if (time - sampleAt >= SAMPLE_AGE) {
                sample = null;
                dpi.stop();
                state.setDpiProfile(-1);
                nextDpiProfile = 0;
                return;
            }
            media = sample;
            reload = refreshRequested || refreshed == 0 || time - refreshed > 300_000;
            if (reload && !discovering) refreshRequested = false;
            restart = restartScan;
            restartScan = false;
        }
        try {
            checkDpiRoute(media);
            if (reload && !discovering) discoverSources();
            if (restart) cursor = 0;
            if (cursor >= pending.size() || pool.size(now()) >= 2) return;
            int end = Math.min(cursor + PARALLEL, pending.size());
            checkBatch(pending.subList(cursor, end), media);
            cursor = end;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (Exception e) {
            Log.w(TAG, "Media route scan failed");
        }
    }

    private static void checkDpiRoute(String media) {
        if (!enabled() || networkDown || !ProxyChecker.validMedia(media)) return;
        int cached = state.dpiProfile();
        int profile = cached >= 0 && cached < DpiProfiles.COUNT ? cached : nextDpiProfile;
        Gateway.Upstream route;
        try {
            route = dpi.start(context, profile);
        } catch (Exception e) {
            synchronized (AutoProxy.class) {
                long failedAt = now();
                if (!enabled() || sample != media || failedAt - sampleAt >= SAMPLE_AGE) return;
                dpiFailureAt = failedAt;
                nextDpiProfile = (profile + 1) % DpiProfiles.COUNT;
                state.setDpiProfile(-1);
            }
            Log.w(TAG, "Local DPI route unavailable");
            return;
        }
        synchronized (AutoProxy.class) {
            long startedAt = now();
            if (!enabled() || sample != media || startedAt - sampleAt >= SAMPLE_AGE) return;
            dpiFailureAt = 0;
            if (pool.contains(route, startedAt)) return;
        }

        ProxyChecker.Result result = ProxyChecker.check(route, media, 3000, MIN_MBPS);
        long checkedAt = now();
        synchronized (AutoProxy.class) {
            if (!enabled() || sample != media || checkedAt - sampleAt >= SAMPLE_AGE) return;
            recordProbe("ByeDPI", result, checkedAt);
            if (result.usable()) {
                pool.offer(route, checkedAt, result.ms, result.mbps);
                state.setDpiProfile(profile);
                nextDpiProfile = profile;
                // A validated local ByeDPI route becomes active immediately: ByeDPI is the primary media route.
                selectBackup(checkedAt);
            } else {
                pool.fail(route, checkedAt);
                dpi.stop();
                state.setDpiProfile(-1);
                nextDpiProfile = (profile + 1) % DpiProfiles.COUNT;
            }
        }
    }

    // Report only a fixed status and successful speed; never store the URL, host or exception.
    private static void recordProbe(String route, ProxyChecker.Result result, long time) {
        String outcome;
        switch (result.status) {
            case "WORKING":
            case "STABLE": outcome = "прошла"; break;
            case "TLS_ERROR": outcome = "ошибка TLS"; break;
            case "UNREACHABLE": outcome = "нет соединения или тайм-аут"; break;
            case "PROTOCOL_ERROR": outcome = "ошибка протокола"; break;
            case "CDN_BLOCKED": outcome = "CDN не вернул диапазон видео"; break;
            case "SLOW": outcome = "ниже порога скорости"; break;
            default: outcome = "не удалось проверить";
        }
        lastProbe = route + ": " + outcome;
        measuredAt = time;
        speed = result.usable() ? result.mbps : 0;
    }

    // Pending routes and the discovery lifecycle are owned by the scan executor.
    private static void discoverSources() {
        discovering = true;
        pending.clear();
        cursor = 0;
        discovery.execute(() -> {
            try {
                SourceManager.collect(context, routes -> clock.execute(() -> {
                    Collections.shuffle(routes);
                    pending.addAll(routes);
                    requestScan();
                }));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } catch (Exception e) {
                Log.w(TAG, "Proxy source discovery failed");
            } finally {
                clock.execute(() -> {
                    refreshed = now();
                    discovering = false;
                });
            }
        });
    }

    private static void checkBatch(List<Gateway.Upstream> routes, String media) throws InterruptedException {
        CompletionService<ProxyChecker.Result> results = new ExecutorCompletionService<>(workers);
        java.util.Map<Future<ProxyChecker.Result>, Gateway.Upstream> jobs = new java.util.HashMap<>();
        for (Gateway.Upstream route : routes) {
            Future<ProxyChecker.Result> job = results.submit(() -> ProxyChecker.check(route, media, 3000, MIN_MBPS));
            jobs.put(job, route);
        }
        long deadline = now() + 15_000;
        try {
            for (int i = 0; i < routes.size(); i++) {
                Future<ProxyChecker.Result> job = results.poll(Math.max(0, deadline - now()), TimeUnit.MILLISECONDS);
                if (job == null) break;
                try {
                    ProxyChecker.Result result = job.get();
                    synchronized (AutoProxy.class) {
                        if (!enabled() || sample != media || now() - sampleAt >= SAMPLE_AGE) return;
                        long checkedAt = now();
                        recordProbe("резерв", result, checkedAt);
                        if (!result.usable()) continue;
                        pool.offer(jobs.get(job), checkedAt, result.ms, result.mbps);
                        if (backupRequested) selectBackup(checkedAt);
                    }
                } catch (ExecutionException ignored) {
                    // One failed candidate must not discard the rest of the batch.
                }
            }
        } finally {
            for (Future<ProxyChecker.Result> job : jobs.keySet()) job.cancel(true);
        }
    }
}
