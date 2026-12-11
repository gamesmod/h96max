package org.tvbox.daemon;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.io.BufferedWriter;
import java.io.FileWriter;
import java.io.IOException;
import java.util.ArrayDeque;
import java.util.Locale;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/**
 * Live metrics and a bounded background history for the performance tile.
 * Commands: PERF_NOW, PERF_HISTORY, PERF_FREE.
 */
class Perf {
    static final String TEMP = "/sys/class/thermal/thermal_zone0/temp";
    static final String GPU = "/sys/class/devfreq/ff300000.gpu/load";
    static final String CPU_FREQ = "/sys/devices/system/cpu/cpu0/cpufreq/scaling_cur_freq";
    static final File ZRAM_CONFIG = new File(Main.STATE, "zram-mb");
    static long[][] lastStat;
    static long lastAt;
    static long lastTopAt;
    static List<String> lastTop;

    /**
     * CPU load in % since the previous PERF_NOW (клиент опрашивает раз в ~2 с).
     * Без Thread.sleep на пути ответа: иначе binderSlow у плитки «Производительность».
     * Первый/устаревший снимок возвращает нули и запоминает базу для следующего опроса.
     */
    static synchronized int[] cpuLoad() {
        long[][] st = readStat();
        if (lastStat == null || System.currentTimeMillis() - lastAt > 10000) {
            lastStat = st;
            lastAt = System.currentTimeMillis();
            return new int[st.length];
        }
        int[] pct = new int[st.length];
        for (int i = 0; i < st.length && i < lastStat.length; i++) {
            long busy = st[i][0] - lastStat[i][0], all = st[i][1] - lastStat[i][1];
            pct[i] = all > 0 ? (int) (busy * 100 / all) : 0;
        }
        lastStat = st;
        lastAt = System.currentTimeMillis();
        return pct;
    }

    /** Per line of /proc/stat (cpu, cpu0..): {busy, total} jiffies. */
    static long[][] readStat() {
        List<long[]> rows = new ArrayList<>();
        try (BufferedReader r = new BufferedReader(new FileReader("/proc/stat"))) {
            for (String l; (l = r.readLine()) != null && l.startsWith("cpu"); ) {
                String[] p = l.trim().split("\\s+");
                long all = 0, idle = Long.parseLong(p[4]) + Long.parseLong(p[5]);
                for (int i = 1; i < p.length; i++) all += Long.parseLong(p[i]);
                rows.add(new long[]{all - idle, all});
            }
        } catch (Exception ignored) { }
        return rows.toArray(new long[0][]);
    }

    /** {MemTotal, MemAvailable, SwapTotal, SwapFree} in kB. */
    static long[] meminfo() {
        long[] v = new long[4];
        String[] keys = {"MemTotal:", "MemAvailable:", "SwapTotal:", "SwapFree:"};
        try (BufferedReader r = new BufferedReader(new FileReader("/proc/meminfo"))) {
            for (String l; (l = r.readLine()) != null; )
                for (int i = 0; i < 4; i++) if (l.startsWith(keys[i])) v[i] = num(l);
        } catch (Exception ignored) { }
        return v;
    }

    /** devfreq "load" reads "37@200000000Hz". */
    static int gpuLoad() {
        String s = Main.read(GPU).trim();
        int at = s.indexOf('@');
        return at > 0 ? (int) num(s.substring(0, at)) : 0;
    }

    static long num(String s) {
        String d = s.replaceAll("[^0-9]", "");
        try { return d.isEmpty() ? 0 : Long.parseLong(d); } catch (Exception e) { return 0; }
    }

    static void now(Main.Op op) {
        int[] c = cpuLoad();
        long[] m = meminfo();
        op.kv("TEMP", String.valueOf(num(Main.read(TEMP)) / 100 / 10.0));
        op.kv("CPU", String.valueOf(c.length > 0 ? c[0] : 0));
        StringBuilder cs = new StringBuilder();
        for (int i = 1; i < c.length; i++) cs.append(cs.length() > 0 ? "," : "").append(c[i]);
        op.kv("CORES", cs.toString());
        op.kv("CPU_MHZ", String.valueOf(num(Main.read(CPU_FREQ)) / 1000));
        op.kv("GPU", String.valueOf(gpuLoad()));
        op.kv("MEM_MB", (m[0] - m[1]) / 1024 + " " + m[0] / 1024);
        op.kv("SWAP_MB", (m[2] - m[3]) / 1024 + " " + m[2] / 1024);
        zramStatus(op);
        op.kv("LOAD", Main.read("/proc/loadavg").trim().split(" ")[0]);
        op.kv("UPTIME", Main.read("/proc/uptime").trim().split("[ .]")[0]);
        for (String p : topProcesses(6)) op.kv("PROC", p);
    }


    static final String HISTORY_HEADER = "epoch,temp_c,cpu_pct,gpu_pct,ram_used_mb,ram_total_mb,cpu_mhz";
    static final long HISTORY_PERIOD_MS = 60_000L;
    static final long HISTORY_KEEP_SECONDS = 7L * 24 * 60 * 60;
    static final long HISTORY_MAX_BYTES = 512L * 1024;
    private static final File HISTORY = new File(Main.STATE, "performance-history.csv");
    private static final Object historyLock = new Object();

    static void startHistory() {
        Thread sampler = new Thread(new Runnable() {
            public void run() {
                long[][] previous = readStat();
                long lastPrune = -1;
                while (!Thread.currentThread().isInterrupted()) {
                    try { Thread.sleep(HISTORY_PERIOD_MS); }
                    catch (InterruptedException stopped) { return; }
                    long[][] current = readStat();
                    int cpu = historyCpu(previous, current);
                    previous = current;
                    long epoch = System.currentTimeMillis() / 1000;
                    long[] memory = meminfo();
                    // Only numeric metrics are stored. No processes, device identifiers, IPs, or raw logs.
                    if (cpu < 0 || memory[0] <= 0 || epoch < 1577836800L) continue;
                    String row = String.format(Locale.US, "%d,%.2f,%d,%d,%d,%d,%d", epoch,
                            num(Main.read(TEMP)) / 100 / 10.0, cpu, gpuLoad(),
                            Math.max(0, memory[0] - memory[1]) / 1024, memory[0] / 1024,
                            num(Main.read(CPU_FREQ)) / 1000);
                    try {
                        synchronized (historyLock) {
                            long monotonic = android.os.SystemClock.elapsedRealtime();
                            if (lastPrune < 0 || monotonic - lastPrune >= 6L * 60 * 60 * 1000
                                    || HISTORY.length() + row.length() + 2 > HISTORY_MAX_BYTES) {
                                pruneHistory(epoch);
                                lastPrune = monotonic;
                            }
                            boolean empty = HISTORY.length() == 0;
                            try (BufferedWriter out = new BufferedWriter(new FileWriter(HISTORY, true))) {
                                if (empty) { out.write(HISTORY_HEADER); out.newLine(); }
                                out.write(row); out.newLine();
                            }
                        }
                    } catch (IOException e) {
                        android.util.Log.w("tvboxd-perf", "Не удалось записать историю показателей", e);
                    }
                }
            }
        }, "tvboxd-perf-history");
        sampler.setDaemon(true);
        sampler.start();
    }

    static int historyCpu(long[][] previous, long[][] current) {
        if (previous.length == 0 || current.length == 0) return -1;
        long busy = current[0][0] - previous[0][0], total = current[0][1] - previous[0][1];
        return total <= 0 || busy < 0 || busy > total ? -1 : (int)(busy * 100 / total);
    }

    private static final java.util.regex.Pattern HISTORY_ROW = java.util.regex.Pattern.compile(
            "[0-9]{1,12},[0-9]{1,6}(?:\\.[0-9]{1,2})?(?:,[0-9]{1,9}){5}");

    private static ArrayDeque<String> historyRows(long epoch, long maxBytes) throws IOException {
        ArrayDeque<String> out = new ArrayDeque<>();
        if (!HISTORY.isFile()) return out;
        if (HISTORY.length() > HISTORY_MAX_BYTES) throw new IOException("Недопустимый размер файла истории");
        long count = 0;
        try (BufferedReader in = new BufferedReader(new FileReader(HISTORY))) {
            for (String line; (line = in.readLine()) != null; ) {
                if (!HISTORY_ROW.matcher(line).matches()) continue;
                long stamp = Long.parseLong(line.substring(0, line.indexOf(',')));
                if (stamp < epoch - HISTORY_KEEP_SECONDS || stamp > epoch) continue;
                out.add(line);
                count += line.length() + 1;
                while (count > maxBytes) count -= out.removeFirst().length() + 1;
            }
        }
        return out;
    }

    private static void pruneHistory(long epoch) throws IOException {
        File tmp = new File(Main.STATE, "performance-history.csv.tmp");
        try {
            try (BufferedWriter out = new BufferedWriter(new FileWriter(tmp))) {
                out.write(HISTORY_HEADER); out.newLine();
                for (String row : historyRows(epoch, HISTORY_MAX_BYTES - 4096)) { out.write(row); out.newLine(); }
            }
            if (!tmp.renameTo(HISTORY)) throw new IOException("Не удалось заменить файл истории");
        } finally {
            if (tmp.exists()) tmp.delete();
        }
    }

    static void history(Main.Op op) throws IOException {
        ArrayDeque<String> rows;
        synchronized (historyLock) {
            rows = historyRows(System.currentTimeMillis() / 1000, HISTORY_MAX_BYTES);
        }
        for (String row : rows) op.kv("SAMPLE", row);
    }

    static void feedbackMeta(Main.Op op) {
        // This is elapsed time at firstboot's snapshot, not time to an interactive HOME.
        File snapshot = new File(Main.STATE, "perf-snapshot.txt");
        long elapsed = android.os.SystemClock.elapsedRealtime();
        long age = System.currentTimeMillis() - snapshot.lastModified();
        if (!snapshot.isFile() || snapshot.length() > 16 * 1024 || age < 0 || age > elapsed) return;
        try (BufferedReader in = new BufferedReader(new FileReader(snapshot))) {
            for (String line; (line = in.readLine()) != null; ) {
                if (!line.matches("UPTIME [0-9]{1,9}")) continue;
                long seconds = Long.parseLong(line.substring(7));
                if (seconds > 0 && seconds <= elapsed / 1000)
                    op.kv("STARTUP_SNAPSHOT_UPTIME_SEC", Long.toString(seconds));
                break;
            }
        } catch (IOException ignored) { }
    }

    static void zramStatus(Main.Op op) {
        long max = meminfo()[0] / 1024;
        String saved = Main.read(ZRAM_CONFIG.getPath()).trim();
        long configured = saved.matches("[0-9]{1,6}") ? Long.parseLong(saved) : 0;
        op.kv("ZRAM_MAX_MB", String.valueOf(max));
        op.kv("ZRAM_CONFIG_MB", String.valueOf(Math.min(configured, max)));
        op.kv("ZRAM_ACTIVE_MB", String.valueOf(num(Main.read("/sys/block/zram0/disksize")) >> 20));
        String[] stats = Main.read("/sys/block/zram0/mm_stat").trim().split("\\s+");
        if (stats.length >= 3) {
            op.kv("ZRAM_DATA_MB", String.valueOf(num(stats[0]) >> 20));
            op.kv("ZRAM_RAM_MB", String.valueOf(num(stats[2]) >> 20));
        }
    }

    /** Настройка сжатой подкачки отключена по требованию пользователя. */
    static synchronized void setZram(Main.Op op, String value) {
        op.done(false, "сжатая подкачка отключена");
    }

    /** "rssMB name" of the biggest processes by resident memory. */
    static synchronized List<String> topProcesses(int n) {
        long now = System.currentTimeMillis();
        // Чтение /proc для тысячи процессов дорого; свежести списка раз в 10 секунд достаточно для графика.
        if (lastTop != null && now - lastTopAt < 10000) {
            return new ArrayList<>(lastTop.subList(0, Math.min(n, lastTop.size())));
        }
        List<long[]> rss = new ArrayList<>();
        List<String> names = new ArrayList<>();
        File[] dirs = new File("/proc").listFiles();
        if (dirs != null) for (File d : dirs) {
            if (!d.getName().matches("[0-9]+")) continue;
            long kb = 0;
            String name = null;
            try (BufferedReader r = new BufferedReader(new FileReader(new File(d, "status")))) {
                for (String l; (l = r.readLine()) != null; ) {
                    if (l.startsWith("Name:")) name = l.substring(5).trim();
                    else if (l.startsWith("VmRSS:")) { kb = num(l); break; }
                }
            } catch (Exception ignored) { continue; }
            String cmd = Main.read(d.getPath() + "/cmdline").split("\u0000")[0].trim();
            if (!cmd.isEmpty() && !cmd.startsWith("/")) name = cmd;
            if (kb > 0 && name != null) { rss.add(new long[]{kb, names.size()}); names.add(name); }
        }
        Collections.sort(rss, new Comparator<long[]>() {
            public int compare(long[] a, long[] b) { return Long.compare(b[0], a[0]); }
        });
        List<String> out = new ArrayList<>();
        for (int i = 0; i < Math.min(20, rss.size()); i++) out.add(rss.get(i)[0] / 1024 + " " + names.get((int) rss.get(i)[1]));
        lastTop = out;
        lastTopAt = now;
        return new ArrayList<>(out.subList(0, Math.min(n, out.size())));
    }

    /** Stops cached background apps (am kill-all leaves visible and service processes alone) and trims app caches. */
    static void free(Main.Op op) {
        long memBefore = meminfo()[1], diskBefore = new File("/data").getUsableSpace();
        Main.sh("am kill-all");
        Main.sh("pm trim-caches 999G");
        Main.sleep(1500);
        long memAfter = meminfo()[1], diskAfter = new File("/data").getUsableSpace();
        op.kv("FREED_MEM_MB", String.valueOf(Math.max(0, memAfter - memBefore) / 1024));
        op.kv("FREED_DISK_MB", String.valueOf(Math.max(0, diskAfter - diskBefore) >> 20));
        op.done(true, "ресурсы освобождены");
    }
}
