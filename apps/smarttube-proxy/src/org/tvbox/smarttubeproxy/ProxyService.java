package org.tvbox.smarttubeproxy;

import android.app.*;
import android.content.*;
import android.os.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;

public final class ProxyService extends Service {
    private static final String PREFERENCES = "proxy";
    static volatile String summary = "Служба остановлена", sources = "", media = "", selected = "Нет";
    static volatile boolean running, automatic = true;
    static volatile int found, checked, working;
    static volatile String[] choices = new String[0];

    private final ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor();
    private final ExecutorService workers = Executors.newFixedThreadPool(16);
    private final AtomicBoolean refresh = new AtomicBoolean(true);
    private final Gateway gateway = new Gateway();
    private final Map<String, ProxyCandidate> known = new LinkedHashMap<>();
    private List<Gateway.Upstream> candidates = Collections.emptyList();
    private ProxyCandidate active;
    private int cursor;
    private long lastRefresh, lastCheck;
    private SharedPreferences settings;
    private volatile boolean stopping;
    private String previous, manual;

    private long freshness() {
        return (ProxySettings.RESERVE.get(settings) + 1) * 60000L;
    }

    static SharedPreferences preferences(Context context) {
        return context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE);
    }

    @Override public void onCreate() {
        super.onCreate();
        settings = preferences(this);
        previous = settings.getString("previous", "");
        manual = preferences(this).getString("manual", "");
        automatic = manual.isEmpty();
        NotificationManager manager = getSystemService(NotificationManager.class);
        Notification.Builder builder;
        if (Build.VERSION.SDK_INT >= 26) {
            manager.createNotificationChannel(new NotificationChannel("proxy", "Прокси SmartTube",
                NotificationManager.IMPORTANCE_LOW));
            builder = new Notification.Builder(this, "proxy");
        } else {
            builder = new Notification.Builder(this);
        }
        PendingIntent open = PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class),
            PendingIntent.FLAG_IMMUTABLE);
        startForeground(Gateway.PORT, builder.setSmallIcon(android.R.drawable.stat_notify_sync)
            .setContentTitle("Прокси SmartTube").setContentText("Локальный шлюз")
            .setContentIntent(open).build());
        try {
            gateway.start();
            running = true;
            summary = "Шлюз запущен. Поиск прокси";
        } catch (Exception e) {
            summary = "Не удалось открыть локальный порт";
            stopSelf();
            return;
        }
        scheduler.scheduleAtFixedRate(this::tick, 0, 15, TimeUnit.SECONDS);
    }

    @Override public int onStartCommand(Intent intent, int flags, int id) {
        String action = intent == null ? "" : intent.getAction();
        if (stopping) return START_NOT_STICKY;
        if ("refresh".equals(action)) {
            if (!refresh.getAndSet(true)) scheduler.execute(this::tick);
        } else if ("best".equals(action) || "manual".equals(action)) {
            String choice = intent.getStringExtra("proxy");
            scheduler.execute(() -> {
                if ("manual".equals(action) && !known.containsKey(choice)) return;
                manual = "manual".equals(action) ? choice : "";
                preferences(this).edit().putString("manual", manual).apply();
                automatic = manual.isEmpty();
                applyRoutes(true);
            });
        }
        return START_STICKY;
    }

    private void tick() {
        if (stopping) return;
        try {
            long now = SystemClock.elapsedRealtime();
            boolean force = refresh.getAndSet(false);
            if (!force && lastCheck != 0 && now - lastCheck < ProxySettings.ACTIVE.get(settings) * 1000L) return;
            lastCheck = now;
            if (force || lastRefresh == 0 || now - lastRefresh >= ProxySettings.SOURCES.get(settings) * 60000L) {
                SourceManager.Snapshot snapshot = SourceManager.collect(this);
                candidates = snapshot.proxies;
                candidates.sort(Comparator.comparing(Gateway.Upstream::toString));
                found = candidates.size();
                sources = snapshot.states;
                lastRefresh = SystemClock.elapsedRealtime();
                Set<String> available = new HashSet<>();
                for (Gateway.Upstream candidate : candidates) available.add(candidate.toString());
                known.entrySet().removeIf(entry -> !available.contains(entry.getKey()) && entry.getValue() != active);
                restorePrevious();
            }

            Set<ProxyCandidate> batch = new LinkedHashSet<>();
            if (active != null) batch.add(active);
            for (ProxyCandidate candidate : ranked(now)) {
                if (batch.size() >= ProxySettings.RESERVES.get(settings) + 1) break;
                if (now - candidate.checkedAt >= ProxySettings.RESERVE.get(settings) * 60000L) batch.add(candidate);
            }
            ProxyCandidate preferred = known.get(manual.isEmpty() ? previous : manual);
            if (preferred != null && preferred.attempts == 0) batch.add(preferred);
            int parallel = ProxySettings.PARALLEL.get(settings);
            for (int visited = 0; batch.size() < parallel && visited < candidates.size(); visited++) {
                Gateway.Upstream next = candidates.get(Math.floorMod(cursor++, candidates.size()));
                ProxyCandidate candidate = known.computeIfAbsent(next.toString(), address -> new ProxyCandidate(next));
                if (candidate.retryAfter <= now && !candidate.usable(now, freshness())) batch.add(candidate);
            }
            String url = media;
            List<Callable<ProxyChecker.Result>> tasks = new ArrayList<>();
            int timeout = ProxySettings.REQUEST.get(settings) * 1000;
            int connect = Math.min(timeout, ProxySettings.CONNECT.get(settings) * 1000);
            gateway.configureTimeout(connect);
            int minimum = ProxySettings.MINIMUM.get(settings);
            for (ProxyCandidate candidate : batch) {
                if (tasks.size() == parallel) break;
                tasks.add(() -> ProxyChecker.check(candidate.upstream, url, connect, timeout, minimum));
            }
            if (active == null && !tasks.isEmpty()) summary = "YouTube: проверка кандидатов";
            List<Future<ProxyChecker.Result>> results = workers.invokeAll(tasks, 55, TimeUnit.SECONDS);
            int i = 0, unresolved = 0, cancelled = 0;
            now = SystemClock.elapsedRealtime();
            for (ProxyCandidate candidate : batch) {
                if (i == results.size()) break;
                Future<ProxyChecker.Result> future = results.get(i++);
                if (future.isCancelled()) {
                    cancelled++;
                    continue;
                }
                try {
                    ProxyChecker.Result result = future.get();
                    checked++;
                    if (!result.conclusive) {
                        unresolved++;
                        continue;
                    }
                    candidate.record(result, now, candidate == active);
                } catch (ExecutionException ignored) { }
            }
            if (stopping) return;
            applyRoutes(false);
            if (active == null && unresolved > 0) {
                summary = "YouTube: проверка медиаданных не завершена (" + unresolved + ")";
            }
            ProxyDiagnostics.add(settings, "Проверено: " + (i - cancelled) + ", пригодных: " + working
                + ", медиаданные не подтверждены: " + unresolved + ", истёк бюджет: " + cancelled);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (Exception e) {
            summary = "Ошибка проверки. Повтор при следующем цикле";
        }
    }

    private void restorePrevious() {
        for (Gateway.Upstream upstream : candidates) {
            String id = upstream.toString();
            if (id.equals(previous) || id.equals(manual)) known.putIfAbsent(id, new ProxyCandidate(upstream));
        }
    }

    private List<ProxyCandidate> ranked(long now) {
        List<ProxyCandidate> good = new ArrayList<>();
        for (ProxyCandidate candidate : known.values()) if (candidate.usable(now, freshness())) good.add(candidate);
        int speed = ProxySettings.TARGET.get(settings), latency = ProxySettings.LATENCY.get(settings);
        int socksPriority = ProxySettings.SOCKS.get(settings);
        good.sort((a, b) -> Double.compare(b.score(speed, latency, socksPriority), a.score(speed, latency, socksPriority)));
        return good;
    }

    private void applyRoutes(boolean force) {
        if (stopping) return;
        long now = SystemClock.elapsedRealtime();
        List<ProxyCandidate> good = ranked(now);
        working = good.size();
        choices = good.stream().map(candidate -> candidate.upstream.toString()).toArray(String[]::new);
        if (!automatic) {
            ProxyCandidate choice = known.get(manual);
            active = choice != null && choice.usable(now, freshness()) ? choice : null;
        } else if (force || active == null || !active.usable(now, freshness())) {
            active = good.isEmpty() ? null : good.get(0);
        }

        List<Gateway.Upstream> reserves = new ArrayList<>();
        if (automatic) {
            for (ProxyCandidate candidate : good) {
                if (candidate != active && reserves.size() < ProxySettings.RESERVES.get(settings)) reserves.add(candidate.upstream);
            }
        }
        gateway.select(active == null ? null : active.upstream, reserves);
        if (active == null) {
            selected = "Нет";
            summary = "Нет прокси с подтверждённой передачей медиаданных";
        } else {
            selected = active.upstream.toString();
            if (!selected.equals(previous)) {
                previous = selected;
                preferences(this).edit().putString("previous", previous).apply();
            }
            ProxyChecker.Result result = active.result;
            summary = String.format(Locale.ROOT, "YouTube: %s · %.1f Мбит/с · %d мс · резерв %d",
                result.status.equals("STABLE") ? "стабильно" : "работает", result.mbps, result.ms, reserves.size());
        }
    }

    @Override public IBinder onBind(Intent intent) {
        return null;
    }

    @Override public void onDestroy() {
        stopping = true;
        scheduler.shutdownNow();
        workers.shutdownNow();
        gateway.close();
        running = false;
        selected = "Нет";
        choices = new String[0];
        media = "";
        summary = "Служба остановлена";
        super.onDestroy();
    }
}
