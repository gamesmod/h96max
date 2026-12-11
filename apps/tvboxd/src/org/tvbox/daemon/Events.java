package org.tvbox.daemon;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.File;
import java.io.FileReader;
import java.io.FileWriter;
import java.io.IOException;
import java.util.ArrayDeque;
import java.util.regex.Pattern;

/**
 * Sanitized structured event log (JSONL, one object per line) with size/age rotation.
 * Stores only allowlisted types/keys and short non-secret values: no URLs, tokens,
 * device identifiers, IPs, or raw log lines.
 */
class Events {
    static final long MAX_BYTES = 256L * 1024;
    static final long KEEP_SECONDS = 7L * 24 * 60 * 60;
    static final int MAX_VALUE = 48;
    private static final File LOG = new File(Main.STATE, "events.jsonl");
    private static final File SPOOL = new File(Main.STATE, "events-in");
    private static final Object lock = new Object();
    private static final Pattern TYPE = Pattern.compile("[a-z][a-z0-9_]{1,31}");
    private static final Pattern KEY = Pattern.compile("[a-z][a-z0-9_]{0,23}");
    private static final Pattern LINE = Pattern.compile("^\\{\"ts\":[0-9]{1,12},\"type\":\"[a-z][a-z0-9_]{1,31}\",\"src\":\"[a-z][a-z0-9_]{1,31}\".*\\}$");

    /** Drop anything that looks like a URL, token, or oversized blob. */
    static String sanitize(String v) {
        if (v == null) return null;
        v = v.trim();
        if (v.isEmpty() || v.length() > MAX_VALUE) return null;
        if (v.contains("://")) return null;
        if (v.matches("[0-9a-fA-F]{32,}") || v.matches("[A-Za-z0-9+/_=-]{32,}")) return null;
        return v.replace("\"", "'").replace("\\", "'").replace("\n", " ").replace("\r", " ");
    }

    static void record(String type, String src, String... kv) {
        if (!TYPE.matcher(type).matches() || !TYPE.matcher(src).matches()) return;
        long epoch = System.currentTimeMillis() / 1000;
        if (epoch < 1577836800L) return;
        StringBuilder sb = new StringBuilder(192);
        sb.append("{\"ts\":").append(epoch).append(",\"type\":\"").append(type).append("\",\"src\":\"").append(src).append("\"");
        for (int i = 0; i + 1 < kv.length; i += 2) {
            if (!KEY.matcher(kv[i]).matches()) continue;
            String v = sanitize(kv[i + 1]);
            if (v == null) continue;
            sb.append(",\"").append(kv[i]).append("\":\"").append(v).append("\"");
        }
        sb.append("}");
        append(sb.toString(), epoch);
    }

    /** Parse an "EVENT <type> <src> k=v ..." command body and record it. */
    static void handle(String rest) {
        String[] parts = rest.trim().split("\\s+");
        if (parts.length < 2) return;
        String[] kv = new String[Math.max(0, parts.length - 2)];
        System.arraycopy(parts, 2, kv, 0, kv.length);
        record(parts[0], parts[1], kv);
    }

    private static void append(String line, long epoch) {
        synchronized (lock) {
            try {
                if (LOG.length() + line.length() + 2 > MAX_BYTES) prune(epoch);
                try (BufferedWriter out = new BufferedWriter(new FileWriter(LOG, true))) {
                    out.write(line);
                    out.newLine();
                }
            } catch (IOException e) {
                android.util.Log.w("tvboxd-events", "Не удалось записать событие", e);
            }
        }
    }

    private static ArrayDeque<String> rows(long epoch, long maxBytes) throws IOException {
        ArrayDeque<String> out = new ArrayDeque<>();
        if (!LOG.isFile()) return out;
        if (LOG.length() > MAX_BYTES) throw new IOException("Недопустимый размер журнала событий");
        long count = 0;
        try (BufferedReader in = new BufferedReader(new FileReader(LOG))) {
            for (String line; (line = in.readLine()) != null; ) {
                if (!LINE.matcher(line).matches()) continue;
                long stamp = Long.parseLong(line.substring(6, line.indexOf(',')));
                if (stamp < epoch - KEEP_SECONDS || stamp > epoch) continue;
                out.add(line);
                count += line.length() + 1;
                while (count > maxBytes) count -= out.removeFirst().length() + 1;
            }
        }
        return out;
    }

    private static void prune(long epoch) throws IOException {
        File tmp = new File(Main.STATE, "events.jsonl.tmp");
        try {
            try (BufferedWriter out = new BufferedWriter(new FileWriter(tmp))) {
                for (String row : rows(epoch, MAX_BYTES - 4096)) { out.write(row); out.newLine(); }
            }
            if (!tmp.renameTo(LOG)) throw new IOException("Не удалось заменить журнал событий");
        } finally {
            if (tmp.exists()) tmp.delete();
        }
    }

    /** Bounded recent events for the feedback report. */
    static void read(Main.Op op) throws IOException {
        ArrayDeque<String> lines;
        synchronized (lock) {
            lines = rows(System.currentTimeMillis() / 1000, MAX_BYTES);
        }
        for (String line : lines) op.kv("EVENT", line);
    }

    /** Ingest spool files written by firstboot ("<type> <src> k=v ..." per line). */
    static void drainSpool() {
        File[] files = SPOOL.listFiles();
        if (files == null) return;
        for (File f : files) {
            try {
                if (!f.isFile() || f.length() > 4096) { f.delete(); continue; }
                try (BufferedReader in = new BufferedReader(new FileReader(f))) {
                    for (String line; (line = in.readLine()) != null; ) {
                        if (line.trim().isEmpty()) continue;
                        handle(line);
                    }
                }
                f.delete();
            } catch (IOException e) {
                android.util.Log.w("tvboxd-events", "Не удалось обработать очередь событий", e);
            }
        }
    }
}
