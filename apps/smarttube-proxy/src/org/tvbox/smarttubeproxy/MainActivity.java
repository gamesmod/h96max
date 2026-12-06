package org.tvbox.smarttubeproxy;

import android.app.*;
import android.os.*;
import android.content.*;
import android.view.*;
import android.widget.*;

public final class MainActivity extends Activity {
    private static final int IMPORT_SOURCES = 1;
    private TextView status;

    private final Handler handler=new Handler();
    private final Runnable update=new Runnable(){
        @Override public void run(){
            status.setText(ProxyService.summary+"\nАктивный: "+ProxyService.selected+
                "\nВыходной IP и страна: не определено" +
                "\nРежим: " + (ProxyService.automatic ? "автоматический" : "ручной") +
                "\nНайдено: "+ProxyService.found+"   Проверено: "+ProxyService.checked+"   Рабочих: "+ProxyService.working+
                "\n\nИсточники:\n"+ProxyService.sources);
            handler.postDelayed(this,1000);
        }
    };
    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        ScrollView scroll=new ScrollView(this);
        LinearLayout layout=new LinearLayout(this);layout.setOrientation(LinearLayout.VERTICAL);layout.setPadding(36,24,36,24);
        scroll.addView(layout);setContentView(scroll);
        TextView title=new TextView(this);title.setText("Прокси SmartTube");title.setTextSize(28);layout.addView(title);
        TextView warning=new TextView(this);warning.setText("Публичные прокси ненадёжны. Используйте без входа в Google. TLS не отключается. В SmartTube настройте HTTP 127.0.0.1:18080. Менеджер проверяет публичное видео без учётной записи.");
        warning.setTextSize(18);layout.addView(warning);
        Button start = new Button(this);
        start.setText("Запустить / обновить");
        layout.addView(start);
        start.setOnClickListener(v -> {
            ProxyService.preferences(this).edit().putBoolean("enabled", true).apply();
            BootReceiver.start(this, new Intent(this, ProxyService.class).setAction("refresh"));
        });
        Button best = new Button(this);
        best.setText("Выбрать лучший и включить автоматический режим");
        layout.addView(best);
        best.setOnClickListener(v -> {
            if (ProxyService.running) startService(new Intent(this, ProxyService.class).setAction("best"));
        });
        Button manual = new Button(this);
        manual.setText("Выбрать прокси вручную");
        layout.addView(manual);
        manual.setOnClickListener(v -> {
            String[] options = ProxyService.choices;
            if (options.length == 0) {
                Toast.makeText(this, "Подтверждённых прокси пока нет", Toast.LENGTH_SHORT).show();
                return;
            }
            new AlertDialog.Builder(this).setTitle("Рабочие прокси")
                .setItems(options, (dialog, index) -> startService(new Intent(this, ProxyService.class)
                    .setAction("manual").putExtra("proxy", options[index])))
                .setNegativeButton("Назад", null).show();
        });
        Button settings = new Button(this);
        settings.setText("Настройки");
        layout.addView(settings);
        settings.setOnClickListener(v -> showSettings());
        Button journal = new Button(this);
        journal.setText("Журнал проверок");
        layout.addView(journal);
        journal.setOnClickListener(v -> new AlertDialog.Builder(this).setTitle("Журнал проверок")
            .setMessage(ProxyDiagnostics.display(ProxyService.preferences(this)))
            .setPositiveButton("Назад", null).show());
        Button diagnostic = new Button(this);
        diagnostic.setText("Диагностика по медиассылке");
        layout.addView(diagnostic);
        diagnostic.setOnClickListener(v -> {
            EditText input = new EditText(this);
            input.setSingleLine(true);
            input.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_URI);
            new AlertDialog.Builder(this).setTitle("Временная медиассылка")
                .setView(input).setNegativeButton("Назад", null)
                .setPositiveButton("Применить", (dialog, which) -> {
                    String value = input.getText().toString().trim();
                    if (!value.isEmpty() && !ProxyChecker.validMedia(value)) {
                        Toast.makeText(this, "Некорректная медиассылка", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    ProxyService.media = value;
                    if (ProxyService.running) startService(new Intent(this, ProxyService.class).setAction("refresh"));
                }).show();
        });
        Button stop=new Button(this);stop.setText("Остановить и отключить шлюз");layout.addView(stop);
        stop.setOnClickListener(v->{ProxyService.preferences(this).edit().putBoolean("enabled", false).apply();stopService(new Intent(this,ProxyService.class));});
        status=new TextView(this);status.setTextSize(18);layout.addView(status);
        start.requestFocus();
    }
    private void showSettings() {
        SharedPreferences preferences = ProxyService.preferences(this);
        ProxySettings[] settings = ProxySettings.values();
        String[] labels = new String[settings.length + 1];
        for (int i = 0; i < settings.length; i++) {
            ProxySettings setting = settings[i];
            labels[i] = setting.label + " · " + setting.format(setting.get(preferences));
        }
        labels[settings.length] = "Импортировать источники JSON";
        new AlertDialog.Builder(this).setTitle("Настройки")
            .setItems(labels, (dialog, index) -> {
                if (index == settings.length) {
                    importSources();
                    return;
                }
                ProxySettings setting = settings[index];
                String[] choices = new String[setting.options.length];
                int selected = 0;
                for (int i = 0; i < choices.length; i++) {
                    choices[i] = setting.format(setting.options[i]);
                    if (setting.options[i] == setting.get(preferences)) selected = i;
                }
                new AlertDialog.Builder(this).setTitle(setting.label)
                    .setSingleChoiceItems(choices, selected, (picker, choice) -> {
                        preferences.edit().putInt(setting.name(), setting.options[choice]).apply();
                        picker.dismiss();
                        showSettings();
                    }).setNegativeButton("Назад", (picker, which) -> showSettings()).show();
            }).setNegativeButton("Назад", null).show();
    }

    private void importSources() {
        Intent file = new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("application/json")
            .addCategory(Intent.CATEGORY_OPENABLE);
        try {
            startActivityForResult(file, IMPORT_SOURCES);
        } catch (ActivityNotFoundException e) {
            Toast.makeText(this, "В системе нет диалога выбора файлов", Toast.LENGTH_SHORT).show();
        }
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != IMPORT_SOURCES || resultCode != RESULT_OK || data == null || data.getData() == null) return;
        android.net.Uri uri = data.getData();
        new Thread(() -> {
            boolean ok = false;
            try (java.io.InputStream input = getContentResolver().openInputStream(uri)) {
                if (input != null) {
                    SourceManager.importConfig(this, input);
                    ok = true;
                }
            } catch (Exception ignored) { }
            boolean saved = ok;
            runOnUiThread(() -> {
                Toast.makeText(this, saved ? "Источники сохранены" : "Некорректный файл источников",
                    Toast.LENGTH_SHORT).show();
                if (saved && ProxyService.running) startService(new Intent(this, ProxyService.class).setAction("refresh"));
            });
        }, "proxy-config-import").start();
    }

    @Override protected void onResume(){super.onResume();handler.post(update);}
    @Override protected void onPause(){handler.removeCallbacks(update);super.onPause();}
}
