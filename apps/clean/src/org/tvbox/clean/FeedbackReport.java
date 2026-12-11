package org.tvbox.clean;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.NavigableMap;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** An immutable, allowlisted snapshot used both by preview and the local ZIP export. */
final class FeedbackReport {
    static final int MAX_SAMPLES = 120;
    static final int MAX_EVENTS = 80;
    private static final Pattern ROW = Pattern.compile("[0-9]{1,12}(?:,[0-9]{1,9}(?:\\.[0-9]{1,2})?){6}");
    private static final Pattern EVENT = Pattern.compile("^\\{\"ts\":[0-9]{1,12},\"type\":\"[a-z][a-z0-9_]{1,31}\",\"src\":\"[a-z][a-z0-9_]{1,31}\".*\\}$");
    private static final String HEADER = "epoch,temp_c,cpu_pct,gpu_pct,ram_used_mb,ram_total_mb,cpu_mhz";
    final String report, csv, events;

    FeedbackReport(String report, String csv, String events) { this.report = report; this.csv = csv; this.events = events; }

    static FeedbackReport create(String uptime, NavigableMap<Long, String> history, java.util.List<String> eventLines) {
        String elapsed = uptime.matches("[0-9]{1,9}") ? uptime + " с" : "нет данных";
        StringBuilder csv = new StringBuilder(HEADER).append('\n');
        java.util.ArrayDeque<String> samples = new java.util.ArrayDeque<>();
        for (String row : history.descendingMap().values()) {
            if (!ROW.matcher(row).matches()) continue;
            samples.addFirst(row);
            if (samples.size() == MAX_SAMPLES) break;
        }
        for (String row : samples) csv.append(row).append('\n');
        StringBuilder ev = new StringBuilder();
        java.util.ArrayDeque<String> kept = new java.util.ArrayDeque<>();
        if (eventLines != null) for (String line : eventLines) {
            if (line == null || line.length() > 256 || !EVENT.matcher(line).matches()) continue;
            kept.addLast(line);
            if (kept.size() == MAX_EVENTS) break;
        }
        for (String line : kept) ev.append(line).append('\n');
        String report = "Диагностика Panadonik\n"
                + "От запуска системы до стартового снимка: " + elapsed + " (не время до главного экрана)\n"
                + "IPTV и Tube: попытки, исходы и этапы воспроизведения включены как обезличенные события (events.jsonl).\n"
                + "performance.csv: " + samples.size() + " последних числовых замеров, не более " + MAX_SAMPLES + ".\n"
                + "events.jsonl: " + kept.size() + " последних структурированных событий, не более " + MAX_EVENTS + ".\n"
                + "В отчёте нет сырых журналов, сетевых адресов, серийных номеров и учётных данных.\n"
                + "Ничего не отправляется автоматически. Для обращения на GitHub прикрепите ZIP вручную после проверки.\n";
        return new FeedbackReport(report, csv.toString(), ev.toString());
    }

    String preview() { return report + "\n--- performance.csv ---\n" + csv + "\n--- events.jsonl ---\n" + events; }

    void writeZip(OutputStream out) throws IOException {
        try (ZipOutputStream zip = new ZipOutputStream(out)) {
            writeEntry(zip, "report.txt", report);
            writeEntry(zip, "performance.csv", csv);
            writeEntry(zip, "events.jsonl", events);
        }
    }

    private static void writeEntry(ZipOutputStream zip, String name, String data) throws IOException {
        zip.putNextEntry(new ZipEntry(name));
        zip.write(data.getBytes(StandardCharsets.UTF_8));
        zip.closeEntry();
    }
}
