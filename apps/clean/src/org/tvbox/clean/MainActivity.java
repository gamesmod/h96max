package org.tvbox.clean;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.net.LocalSocket;
import android.net.LocalSocketAddress;
import android.os.Bundle;
import android.os.Handler;
import android.net.Uri;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStreamReader;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

/**
 * «Производительность и диагностика»: метрики, журнал загрузки и подробный локальный журнал событий по умолчанию.
 * Графики текущей сессии обновляются при открытом экране; недельную историю собирает tvboxd.
 */
public class MainActivity extends Activity {
    static final int PERIOD_MS = 2000, KEEP = 3600 * 1000 / PERIOD_MS;
    static final long HISTORY_KEEP_SECONDS = 7L * 24 * 60 * 60;
    static final String HISTORY_HEADER = "epoch,temp_c,cpu_pct,gpu_pct,ram_used_mb,ram_total_mb,cpu_mhz";
    static final java.util.regex.Pattern HISTORY_ROW = java.util.regex.Pattern.compile("[0-9]{1,12}(?:,[0-9]{1,9}(?:\\.[0-9]{1,2})?){6}");
    static final int BG = 0xFF101418, CARD = 0xFF1A2026, GREEN = 0xFF66BB6A, YELLOW = 0xFFFFCA28, RED = 0xFFEF5350;

    final Handler ui = new Handler();
    Chart temp, cpu, gpu, mem;
    TextView uptime, procs;
    TextView debugLogInfo;
    Button debugLogButton;
    volatile boolean running;
    private static final int EXPORT_FEEDBACK = 18;
    private FeedbackReport pendingFeedback;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        if (b != null && b.getString("feedback_csv") != null && b.getString("feedback_report") != null)
            pendingFeedback = new FeedbackReport(b.getString("feedback_report"), b.getString("feedback_csv"));
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG);
        root.setPadding(48, 32, 48, 32);

        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = text("Производительность и диагностика", 32, Color.WHITE);
        head.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        uptime = text("", 20, 0xFF90A4AE);
        head.addView(uptime);
        root.addView(head);

        temp = new Chart(this, "🌡 Температура", "°C", 30, 100);
        cpu = new Chart(this, "⚙ Процессор", "%", 0, 100);
        gpu = new Chart(this, "🎮 Графика", "%", 0, 100);
        mem = new Chart(this, "🧠 Память", "%", 0, 100);
        root.addView(row(temp, cpu), new LinearLayout.LayoutParams(-1, 0, 1));
        root.addView(row(gpu, mem), new LinearLayout.LayoutParams(-1, 0, 1));

        LinearLayout historyRow = new LinearLayout(this);
        historyRow.addView(button("История 7 дней", new View.OnClickListener() {
            public void onClick(View v) { showHistory(); }
        }));
        historyRow.addView(button("Сообщить о проблеме", new View.OnClickListener() {
            public void onClick(View v) { showFeedback(); }
        }));
        root.addView(historyRow);

        LinearLayout diagnostics = new LinearLayout(this);
        diagnostics.setGravity(Gravity.CENTER_VERTICAL);
        diagnostics.setPadding(0, 12, 0, 0);
        debugLogInfo = text("Проверка подробного системного журнала…", 18, 0xFFB0BEC5);
        diagnostics.addView(debugLogInfo, new LinearLayout.LayoutParams(0, -2, 1));
        diagnostics.addView(button("Журнал загрузки", new View.OnClickListener() {
            public void onClick(View v) { openBootLog(); }
        }));
        debugLogButton = button("Включить подробный журнал", new View.OnClickListener() {
            public void onClick(View v) { toggleDebugLog(); }
        });
        diagnostics.addView(debugLogButton);
        root.addView(diagnostics);

        LinearLayout bottom = new LinearLayout(this);
        bottom.setGravity(Gravity.CENTER_VERTICAL);
        bottom.setPadding(0, 16, 0, 0);
        procs = text("", 18, 0xFFB0BEC5);
        bottom.addView(procs, new LinearLayout.LayoutParams(0, -2, 1));
        Button free = button("🧹  Освободить ресурсы", new View.OnClickListener() {
            public void onClick(View v) { free(); }
        });
        bottom.addView(free);
        bottom.addView(button("Закрыть", new View.OnClickListener() {
            public void onClick(View v) { finish(); }
        }));
        root.addView(bottom);
        setContentView(root);
        free.requestFocus();
        refreshDebugLog();
    }

    @Override
    protected void onResume() {
        super.onResume();
        running = true;
        new Thread(new Runnable() {
            public void run() {
                while (running) {
                    final Map<String, List<String>> m = call("PERF_NOW");
                    ui.post(new Runnable() { public void run() { show(m); } });
                    try { Thread.sleep(PERIOD_MS); } catch (InterruptedException e) { return; }
                }
            }
        }).start();
    }

    @Override
    protected void onPause() {
        super.onPause();
        running = false;
    }

    void show(Map<String, List<String>> m) {
        if (m.containsKey("ERROR")) { uptime.setText("служба tvboxd недоступна: " + one(m, "ERROR")); return; }
        float t = f(one(m, "TEMP"));
        temp.add(t, String.format("%.1f °C", t), t < 75 ? GREEN : t < 85 ? YELLOW : RED, "");
        float c = f(one(m, "CPU"));
        cpu.add(c, Math.round(c) + " %", level(c), one(m, "CPU_MHZ") + " МГц · ядра " + one(m, "CORES").replace(",", " / ") + " % · нагрузка " + one(m, "LOAD"));
        float g = f(one(m, "GPU"));
        gpu.add(g, Math.round(g) + " %", level(g), "");
        String[] mm = one(m, "MEM_MB").split(" "), sw = one(m, "SWAP_MB").split(" ");
        float used = f(mm[0]), total = mm.length > 1 ? f(mm[1]) : 0;
        float pct = total > 0 ? used * 100 / total : 0;
        mem.add(pct, String.format("%.1f / %.1f ГБ", used / 1024, total / 1024), level(pct),
                "своп " + (sw.length > 1 ? sw[0] + " / " + sw[1] + " МБ" : "—"));
        long up = (long) f(one(m, "UPTIME"));
        uptime.setText(String.format("работает %d ч %02d мин · история с открытия: %s", up / 3600, up / 60 % 60, temp.span()));
        StringBuilder p = new StringBuilder("Больше всего памяти:  ");
        List<String> list = m.get("PROC");
        if (list != null) for (int i = 0; i < list.size(); i++) {
            String[] x = list.get(i).split(" ", 2);
            p.append(i > 0 ? "  ·  " : "").append(x.length > 1 ? x[1] : "?").append(' ').append(x[0]).append(" МБ");
        }
        procs.setText(p);
    }

    TreeMap<Long, String> historyRows() {
        TreeMap<Long, String> rows = new TreeMap<>();
        long now = System.currentTimeMillis() / 1000;
        // Read old app-private CSV without modifying it; daemon rows take priority for duplicate seconds.
        File legacy = new File(getFilesDir(), "performance-history.csv");
        if (legacy.isFile() && legacy.length() <= 2L * 1024 * 1024) {
            try (BufferedReader in = new BufferedReader(new InputStreamReader(new FileInputStream(legacy), "UTF-8"))) {
                for (String line; (line = in.readLine()) != null; ) addHistoryRow(rows, line, now);
            } catch (IOException e) { android.util.Log.w("tvbox-perf", "Не удалось прочитать старую историю", e); }
        }
        List<String> samples = call("PERF_HISTORY").get("SAMPLE");
        if (samples != null) for (String line : samples) addHistoryRow(rows, line, now);
        return rows;
    }

    static void addHistoryRow(TreeMap<Long, String> rows, String line, long now) {
        if (!HISTORY_ROW.matcher(line).matches()) return;
        long epoch = Long.parseLong(line.substring(0, line.indexOf(',')));
        if (epoch >= now - HISTORY_KEEP_SECONDS && epoch <= now) rows.put(epoch, line);
    }

    /** Показать агрегаты по дням и дать сохранить исходный CSV для последующего анализа. */
    void showHistory() {
        Toast.makeText(this, "Читаю историю…", Toast.LENGTH_SHORT).show();
        new Thread(new Runnable() {
            public void run() {
                final TreeMap<String, HistoryDay> days = new TreeMap<>();
                int samples = 0;
                SimpleDateFormat dayFormat = new SimpleDateFormat("yyyy-MM-dd", Locale.getDefault());
                for (Map.Entry<Long, String> entry : historyRows().entrySet()) {
                    String[] x = entry.getValue().split(",");
                    String key = dayFormat.format(new java.util.Date(entry.getKey() * 1000));
                    HistoryDay day = days.get(key);
                    if (day == null) { day = new HistoryDay(); days.put(key, day); }
                    day.add(Float.parseFloat(x[1]), Float.parseFloat(x[2]), Float.parseFloat(x[3]), Float.parseFloat(x[4]));
                    samples++;
                }
                final int sampleCount = samples;
                ui.post(new Runnable() {
                    public void run() {
                        if (isFinishing()) return;
                        StringBuilder report = new StringBuilder("Фоновый сбор раз в минуту, даже если плитка закрыта. Хранится до 7 дней; записей: ").append(sampleCount).append("\n\n");
                        if (days.isEmpty()) report.append("История пока пуста. Первая запись появится после начала фонового сбора.");
                        else for (Map.Entry<String, HistoryDay> e : days.entrySet()) {
                            HistoryDay d = e.getValue();
                            report.append(e.getKey()).append(" · ").append(d.n).append(" зам.\n")
                                    .append(String.format(Locale.getDefault(), "  CPU ср./пик %.0f/%.0f%% · GPU %.0f/%.0f%% · температура ср./пик %.1f/%.1f°C · ОЗУ ср. %.0f МБ\n\n",
                                            d.cpu / d.n, d.cpuMax, d.gpu / d.n, d.gpuMax, d.temp / d.n, d.tempMax, d.ram / d.n));
                        }
                        TextView body = text(report.toString(), 20, 0xFFCFD8DC);
                        body.setPadding(32, 24, 32, 24);
                        ScrollView scroll = new ScrollView(MainActivity.this);
                        scroll.addView(body);
                        new AlertDialog.Builder(MainActivity.this).setTitle("История производительности")
                                .setView(scroll).setNegativeButton("Закрыть", null)
                                .setPositiveButton("Экспорт CSV", new DialogInterface.OnClickListener() {
                                    public void onClick(DialogInterface d, int which) { exportHistory(); }
                                }).show();
                    }
                });
            }
        }, "perf-history-read").start();
    }

    void showFeedback() {
        Toast.makeText(this, "Подготавливаю локальный отчёт…", Toast.LENGTH_SHORT).show();
        new Thread(new Runnable() {
            public void run() {
                String startup = one(call("PERF_FEEDBACK_META"), "STARTUP_SNAPSHOT_UPTIME_SEC");
                List<String> events = call("EVENT_HISTORY").get("EVENT");
                if (events == null) events = java.util.Collections.emptyList();
            FeedbackReport report = FeedbackReport.create(startup, historyRows(), events);
            ui.post(new Runnable() {
                public void run() {
                if (isFinishing() || isDestroyed()) return;
                TextView body = text(report.preview(), 18, 0xFFCFD8DC);
                body.setPadding(24, 20, 24, 20);
                ScrollView scroll = new ScrollView(MainActivity.this);
                scroll.setFocusable(true);
                scroll.addView(body);
                new AlertDialog.Builder(MainActivity.this).setTitle("Предпросмотр отчёта")
                        .setView(scroll).setNegativeButton("Отмена", null)
                        .setPositiveButton("Сохранить ZIP", new DialogInterface.OnClickListener() {
                            public void onClick(DialogInterface dialog, int which) { exportFeedback(report); }
                        }).show();
                }
            });
            }
        }, "perf-feedback-preview").start();
    }

    void exportFeedback(FeedbackReport report) {
        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("application/zip");
        intent.putExtra(Intent.EXTRA_TITLE, "panadonik-feedback.zip");
        pendingFeedback = report;
        try { startActivityForResult(intent, EXPORT_FEEDBACK); }
        catch (Exception e) {
            pendingFeedback = null;
            Toast.makeText(this, "Не удалось открыть выбор файла", Toast.LENGTH_LONG).show();
        }
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        if (pendingFeedback != null) {
            state.putString("feedback_report", pendingFeedback.report);
            state.putString("feedback_csv", pendingFeedback.csv);
        }
    }

    void saveFeedback(int resultCode, Intent data) {
        FeedbackReport report = pendingFeedback;
        pendingFeedback = null;
        if (resultCode != RESULT_OK || report == null || data == null || data.getData() == null) return;
        Uri uri = data.getData();
        new Thread(new Runnable() {
            public void run() {
                String status;
            try {
                java.io.OutputStream dest = getContentResolver().openOutputStream(uri, "wt");
                if (dest == null) throw new IOException("Файл недоступен");
                try (java.io.OutputStream out = dest) { report.writeZip(out); }
                status = "Отчёт сохранён. Ничего не отправлено.";
            } catch (IOException | RuntimeException e) {
                status = "Не удалось сохранить отчёт";
            }
            final String result = status;
            ui.post(new Runnable() {
                public void run() { Toast.makeText(MainActivity.this, result, Toast.LENGTH_LONG).show(); }
            });
            }
        }, "perf-feedback-export").start();
    }

    void exportHistory() {
        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("text/csv");
        intent.putExtra(Intent.EXTRA_TITLE, "panadonik-performance-history.csv");
        try { startActivityForResult(intent, 17); }
        catch (Exception e) { Toast.makeText(this, "Не удалось открыть выбор файла", Toast.LENGTH_LONG).show(); }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == EXPORT_FEEDBACK) { saveFeedback(resultCode, data); return; }
        if (requestCode != 17 || resultCode != RESULT_OK || data == null) return;
        final Uri uri = data.getData();
        new Thread(new Runnable() {
            public void run() {
                try {
                    TreeMap<Long, String> rows = historyRows();
                    try (OutputStreamWriter out = new OutputStreamWriter(getContentResolver().openOutputStream(uri), "UTF-8")) {
                        out.write(HISTORY_HEADER); out.write('\n');
                        for (String row : rows.values()) { out.write(row); out.write('\n'); }
                    }
                    ui.post(new Runnable() {
                        public void run() { Toast.makeText(MainActivity.this, "CSV сохранён", Toast.LENGTH_LONG).show(); }
                    });
                } catch (final Exception e) {
                    ui.post(new Runnable() {
                        public void run() {
                            Toast.makeText(MainActivity.this, "Ошибка экспорта CSV: " + e.getMessage(), Toast.LENGTH_LONG).show();
                        }
                    });
                }
            }
        }, "perf-history-export").start();
    }

    static class HistoryDay {
        int n; float temp, tempMax, cpu, cpuMax, gpu, gpuMax, ram;
        void add(float t, float c, float g, float r) {
            if (n++ == 0) { tempMax = t; cpuMax = c; gpuMax = g; }
            temp += t; cpu += c; gpu += g; ram += r;
            tempMax = Math.max(tempMax, t); cpuMax = Math.max(cpuMax, c); gpuMax = Math.max(gpuMax, g);
        }
    }

    void free() {
        Toast.makeText(this, "Освобождаю…", Toast.LENGTH_SHORT).show();
        new Thread(new Runnable() {
            public void run() {
                Map<String, List<String>> m = call("PERF_FREE");
                final String msg = m.containsKey("ERROR") ? "Не получилось: " + one(m, "ERROR")
                        : "Освобождено: память " + one(m, "FREED_MEM_MB") + " МБ, кэш приложений " + one(m, "FREED_DISK_MB") + " МБ";
                ui.post(new Runnable() { public void run() { Toast.makeText(MainActivity.this, msg, Toast.LENGTH_LONG).show(); } });
            }
        }).start();
    }

    /** Открыть журнал загрузки из экрана диагностики, не занимая отдельную плитку лаунчера. */
    void openBootLog() {
        Intent i = new Intent();
        i.setClassName("org.tvbox.bootlog", "org.tvbox.bootlog.MainActivity");
        try { startActivity(i); }
        catch (Exception e) { Toast.makeText(this, "Журнал загрузки не установлен", Toast.LENGTH_LONG).show(); }
    }

    /** Запросить фактическое состояние подробного системного журнала. */
    void refreshDebugLog() {
        new Thread(new Runnable() { public void run() {
            final Map<String, List<String>> m = call("PERF_SYSLOG_STATUS");
            ui.post(new Runnable() { public void run() {
                if (debugLogInfo == null || debugLogButton == null) return;
                boolean active = "1".equals(one(m, "SYSLOG_ACTIVE"));
                debugLogInfo.setText(m.containsKey("ERROR") ? "Служба диагностики недоступна"
                        : active ? "Подробный системный журнал включён · запись в /data/vendor/tvbox" : "Подробный системный журнал выключен");
                debugLogButton.setText(active ? "Выключить подробный журнал" : "Включить подробный журнал");
            } });
        } }).start();
    }

    /** Переключить запись до следующего запуска службы; по умолчанию запись включена. */
    void toggleDebugLog() {
        debugLogButton.setEnabled(false);
        new Thread(new Runnable() { public void run() {
            Map<String, List<String>> status = call("PERF_SYSLOG_STATUS");
            String command = "1".equals(one(status, "SYSLOG_ACTIVE")) ? "PERF_SYSLOG_OFF" : "PERF_SYSLOG_ON";
            final Map<String, List<String>> result = call(command);
            ui.post(new Runnable() { public void run() {
                debugLogButton.setEnabled(true);
                if (result.containsKey("ERROR")) Toast.makeText(MainActivity.this, "Не удалось изменить журнал: " + one(result, "ERROR"), Toast.LENGTH_LONG).show();
                refreshDebugLog();
            } });
        } }).start();
    }

    /** One tvboxd command; "KEY value" lines grouped by key, a failure under ERROR. */
    static Map<String, List<String>> call(String cmd) {
        Map<String, List<String>> m = new HashMap<>();
        try {
            LocalSocket s = new LocalSocket();
            s.connect(new LocalSocketAddress("tvboxd"));
            new PrintWriter(s.getOutputStream(), true).println(cmd);
            BufferedReader r = new BufferedReader(new InputStreamReader(s.getInputStream(), "UTF-8"));
            for (String l; (l = r.readLine()) != null; ) {
                int sp = l.indexOf(' ');
                String k = sp > 0 ? l.substring(0, sp) : l, v = sp > 0 ? l.substring(sp + 1) : "";
                if (k.equals("DONE") && v.startsWith("fail")) k = "ERROR";
                if (!m.containsKey(k)) m.put(k, new ArrayList<String>());
                m.get(k).add(v);
            }
            s.close();
        } catch (Exception e) {
            m.put("ERROR", new ArrayList<String>());
            m.get("ERROR").add(String.valueOf(e.getMessage()));
        }
        return m;
    }

    static String one(Map<String, List<String>> m, String k) {
        List<String> l = m.get(k);
        return l == null || l.isEmpty() ? "" : l.get(0);
    }

    static float f(String s) {
        try { return Float.parseFloat(s.trim()); } catch (Exception e) { return 0; }
    }

    static int level(float pct) { return pct < 60 ? GREEN : pct < 85 ? YELLOW : RED; }

    LinearLayout row(View a, View b) {
        LinearLayout l = new LinearLayout(this);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -1, 1);
        lp.setMargins(8, 12, 8, 4);
        l.addView(a, lp);
        LinearLayout.LayoutParams lp2 = new LinearLayout.LayoutParams(0, -1, 1);
        lp2.setMargins(8, 12, 8, 4);
        l.addView(b, lp2);
        return l;
    }

    TextView text(String s, int size, int color) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(size);
        t.setTextColor(color);
        return t;
    }

    Button button(String s, View.OnClickListener l) {
        Button btn = new Button(this);
        btn.setText(s);
        btn.setAllCaps(false);
        btn.setTextSize(22);
        btn.setTextColor(Color.WHITE);
        btn.setFocusable(true);
        StateListDrawable bg = new StateListDrawable();
        bg.addState(new int[]{android.R.attr.state_focused}, round(0xFF2E7D32));
        bg.addState(new int[]{android.R.attr.state_pressed}, round(0xFF1B5E20));
        bg.addState(new int[]{}, round(0xFF263238));
        btn.setBackground(bg);
        btn.setOnClickListener(l);
        btn.setPadding(36, 0, 36, 0);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, 96);
        lp.setMargins(16, 0, 0, 0);
        btn.setLayoutParams(lp);
        return btn;
    }

    static GradientDrawable round(int color) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(20);
        return d;
    }

    /** A card: title, current value, detail line and the history since the screen was opened. */
    static class Chart extends View {
        final String title, unit;
        final float min, max;
        final float[] data = new float[KEEP];
        int n, color = GREEN;
        String value = "…", detail = "";
        final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        final Path line = new Path(), fill = new Path();

        Chart(Context c, String title, String unit, float min, float max) {
            super(c);
            this.title = title; this.unit = unit; this.min = min; this.max = max;
        }

        void add(float v, String value, int color, String detail) {
            if (n == KEEP) System.arraycopy(data, 1, data, 0, --n);
            data[n++] = v;
            this.value = value; this.color = color; this.detail = detail;
            invalidate();
        }

        String span() {
            long s = (long) n * PERIOD_MS / 1000;
            return s < 60 ? s + " с" : s / 60 + " мин";
        }

        @Override
        protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight();
            p.setStyle(Paint.Style.FILL);
            p.setColor(CARD);
            c.drawRoundRect(0, 0, w, h, 20, 20, p);
            p.setColor(0xFFB0BEC5);
            p.setTextSize(26);
            c.drawText(title, 24, 40, p);
            p.setColor(color);
            p.setTextSize(44);
            p.setFakeBoldText(true);
            float vw = p.measureText(value);
            c.drawText(value, w - vw - 24, 50, p);
            p.setFakeBoldText(false);
            p.setColor(0xFF78909C);
            p.setTextSize(20);
            c.drawText(detail, 24, 74, p);
            // graph area
            float gl = 70, gt = 92, gr = w - 20, gb = h - 18;
            p.setTextSize(16);
            for (int i = 0; i <= 4; i++) {
                float y = gb - (gb - gt) * i / 4;
                p.setColor(0xFF263238);
                c.drawLine(gl, y, gr, y, p);
                p.setColor(0xFF607D8B);
                c.drawText(Math.round(min + (max - min) * i / 4) + unit, 16, y + 6, p);
            }
            if (n < 2) return;
            line.reset(); fill.reset();
            for (int i = 0; i < n; i++) {
                float x = gl + (gr - gl) * i / (n - 1);
                float y = gb - (gb - gt) * (Math.max(min, Math.min(max, data[i])) - min) / (max - min);
                if (i == 0) { line.moveTo(x, y); fill.moveTo(x, gb); }
                line.lineTo(x, y);
                fill.lineTo(x, y);
            }
            fill.lineTo(gr, gb);
            fill.close();
            p.setColor((color & 0x00FFFFFF) | 0x33000000);
            c.drawPath(fill, p);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(3);
            p.setColor(color);
            c.drawPath(line, p);
        }
    }
}
