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
    private static final Pattern ROW = Pattern.compile("[0-9]{1,12}(?:,[0-9]{1,9}(?:\\.[0-9]{1,2})?){6}");
    private static final String HEADER = "epoch,temp_c,cpu_pct,gpu_pct,ram_used_mb,ram_total_mb,cpu_mhz";
    final String report, csv;

    FeedbackReport(String report, String csv) { this.report = report; this.csv = csv; }

    static FeedbackReport create(String uptime, NavigableMap<Long, String> history) {
        String elapsed = uptime.matches("[0-9]{1,9}") ? uptime + " с" : "нет данных";
        StringBuilder csv = new StringBuilder(HEADER).append('\n');
        java.util.ArrayDeque<String> samples = new java.util.ArrayDeque<>();
        for (String row : history.descendingMap().values()) {
            if (!ROW.matcher(row).matches()) continue;
            samples.addFirst(row);
            if (samples.size() == MAX_SAMPLES) break;
        }
        for (String row : samples) csv.append(row).append('\n');
        String report = "Диагностика Panadonik\n"
                + "От запуска системы до стартового снимка: " + elapsed + " (не время до главного экрана)\n"
                + "IPTV: попытки и результаты переключений пока не включены.\n"
                + "Tube: ошибки воспроизведения пока не включены.\n"
                + "performance.csv: " + samples.size() + " последних числовых замеров, не более " + MAX_SAMPLES + ".\n"
                + "В отчёте нет сырых журналов, сетевых адресов, серийных номеров и учётных данных.\n"
                + "Ничего не отправляется автоматически. Для обращения на GitHub прикрепите ZIP вручную после проверки.\n";
        return new FeedbackReport(report, csv.toString());
    }

    String preview() { return report + "\n--- performance.csv ---\n" + csv; }

    void writeZip(OutputStream out) throws IOException {
        try (ZipOutputStream zip = new ZipOutputStream(out)) {
            writeEntry(zip, "report.txt", report);
            writeEntry(zip, "performance.csv", csv);
        }
    }

    private static void writeEntry(ZipOutputStream zip, String name, String data) throws IOException {
        zip.putNextEntry(new ZipEntry(name));
        zip.write(data.getBytes(StandardCharsets.UTF_8));
        zip.closeEntry();
    }
}
