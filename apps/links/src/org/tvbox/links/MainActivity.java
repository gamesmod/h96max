package org.tvbox.links;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;
import io.nayuki.qrcodegen.QrCode;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.NetworkInterface;
import java.net.Socket;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/** Показывает один QR-код за раз с выбором службы и сетевого интерфейса. */
public class MainActivity extends Activity {
    // Поля: имя, порт, пакет приложения на приставке, короткое имя, путь QR (диалог добавления для TorrServer).
    static final String[][] SERVICES = {
        {"TorrServer", "8090", "", "", "add"},
        {"VLC — удалённый доступ", "8443", "org.videolan.vlc", "VLC", ""}
    };
    static final String VLC = "org.videolan.vlc";
    final List<String[]> addresses = new ArrayList<>(), services = new ArrayList<>();
    Spinner network, service;
    ImageView image;
    TextView url, hint;
    Button launch, watch;
    volatile int scanId;

    @Override public void onCreate(Bundle b) {
        super.onCreate(b);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER_HORIZONTAL);
        root.setBackgroundColor(0xFF101418);
        root.setPadding(dp(24), dp(12), dp(24), dp(12));
        root.addView(text("Ссылки на приставку", 28, Color.WHITE));
        hint = text("Выберите сеть телефона и службу. QR открывает адрес в браузере.", 17, 0xFFB0BEC5);
        root.addView(hint);
        LinearLayout selectors = new LinearLayout(this);
        network = new Spinner(this); service = new Spinner(this);
        selectors.addView(network, new LinearLayout.LayoutParams(0, dp(56), 1));
        selectors.addView(service, new LinearLayout.LayoutParams(0, dp(56), 1));
        root.addView(selectors, new LinearLayout.LayoutParams(-1, -2));
        launch = new Button(this);
        launch.setText("Запустить приложение на приставке");
        launch.setVisibility(View.GONE);
        root.addView(launch, new LinearLayout.LayoutParams(-1, dp(52)));
        launch.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { launchSelectedApp(); }
        });
        watch = new Button(this);
        watch.setText("Смотреть на ТВ");
        watch.setVisibility(View.GONE);
        root.addView(watch, new LinearLayout.LayoutParams(-1, dp(52)));
        watch.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { watchOnTv(); }
        });
        image = new ImageView(this);
        image.setScaleType(ImageView.ScaleType.CENTER);
        root.addView(image, new LinearLayout.LayoutParams(-1, 0, 1));
        url = text("", 26, 0xFF4FC3F7);
        url.setTextIsSelectable(true);
        root.addView(url);
        TextView help = text("QR открывает выбранную службу. Для VLC включите удалённый доступ, примите сертификат и введите одноразовый код.", 16, 0xFFB0BEC5);
        root.addView(help);
        setContentView(root);
        AdapterView.OnItemSelectedListener change = new AdapterView.OnItemSelectedListener() {
            public void onItemSelected(AdapterView<?> a, View v, int p, long id) { refresh(); }
            public void onNothingSelected(AdapterView<?> a) { }
        };
        network.setOnItemSelectedListener(change); service.setOnItemSelectedListener(change);
        image.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
            public void onLayoutChange(View v, int a, int b, int c, int d, int e, int f, int g, int h) {
                if(c-a != g-e || d-b != h-f) refresh();
            }
        });
    }

    @Override protected void onResume() {
        super.onResume();
        final int id = ++scanId;
        new Thread(new Runnable() { public void run() {
            final List<String[]> found = findAddresses();
            runOnUiThread(new Runnable() { public void run() {
                if (isFinishing() || scanId != id) return;
                addresses.clear(); addresses.addAll(found);
                services.clear(); Collections.addAll(services, SERVICES);
                List<String> names = new ArrayList<>();
                for(String[] a:addresses) names.add(a[0]+" · "+a[1]);
                network.setAdapter(adapter(names));
                names = new ArrayList<>(); for(String[] s:services) names.add(s[0]);
                service.setAdapter(adapter(names));
                if(addresses.isEmpty()) hint.setText("Нет доступного IPv4-адреса. Подключите приставку к сети.");
                refresh(); network.requestFocus();
            } });
        } }).start();
    }

    @Override protected void onPause() { ++scanId; super.onPause(); }

    ArrayAdapter<String> adapter(List<String> items) {
        ArrayAdapter<String> a = new ArrayAdapter<>(this, android.R.layout.simple_spinner_item, items);
        a.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item); return a;
    }

    void refresh() {
        int n=network.getSelectedItemPosition(), s=service.getSelectedItemPosition();
        if(n<0 || n>=addresses.size() || s<0 || s>=services.size()) return;
        final String host=addresses.get(n)[1], port=services.get(s)[1];
        final String pkg=services.get(s)[2];
        final String appName=services.get(s)[3];
        final String qrPath=services.get(s).length > 4 ? services.get(s)[4] : "";
        launch.setVisibility(pkg.isEmpty() ? View.GONE : View.VISIBLE);
        if (!pkg.isEmpty()) launch.setText("Запустить " + appName + " на приставке");
        watch.setVisibility("TorrServer".equals(services.get(s)[0]) ? View.VISIBLE : View.GONE);
        if (port.isEmpty()) {
            url.setText("У службы нет сетевого адреса");
            image.setImageDrawable(null);
            hint.setText("Выберите службу с доступным сетевым адресом.");
            return;
        }
        final String link=(pkg.equals(VLC) ? "https://" : "http://")+host+":"+port+"/"+(qrPath.isEmpty() ? "" : qrPath);
        url.setText(link);
        final int size=Math.min(image.getWidth(),image.getHeight())-dp(16);
        final int id=++scanId;
        // QR-растр и TCP-probe вне main: иначе slowMain при смене сети/службы.
        new Thread(new Runnable() { public void run() {
            final Bitmap bitmap = size > 0 ? qr(link, size) : null;
            if (bitmap != null) bitmap.setDensity(Bitmap.DENSITY_NONE);
            final boolean up=listening(host,Integer.parseInt(port));
            runOnUiThread(new Runnable() { public void run() {
                if(isFinishing() || scanId!=id) return;
                if (bitmap != null) {
                    android.graphics.drawable.BitmapDrawable d=new android.graphics.drawable.BitmapDrawable(getResources(),bitmap);
                    d.setFilterBitmap(false); d.setAntiAlias(false);
                    image.setImageDrawable(d);
                } else {
                    image.setImageDrawable(null);
                }
                hint.setText(up ? "Служба доступна по выбранному адресу. Наведите камеру на QR-код."
                        : "Служба по этому адресу не отвечает. Проверьте её запуск или выберите другой интерфейс.");
            } });
        } }).start();
    }

    /** Запускает локальное приложение службы, адрес которой показан в QR. */
    void launchSelectedApp() {
        int s = service.getSelectedItemPosition();
        if (s < 0 || s >= services.size()) return;
        String pkg = services.get(s)[2];
        String appName = services.get(s)[3];
        if (pkg.isEmpty()) return;
        try {
            Intent intent = getPackageManager().getLaunchIntentForPackage(pkg);
            if (intent == null) throw new IllegalStateException("no launch activity");
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(intent);
            hint.setText("Запущено приложение для выбранной службы: " + appName + ". QR ведёт к её сетевому адресу.");
        } catch (Exception e) {
            Toast.makeText(this, "Не удалось запустить " + appName + " (" + pkg + ")", Toast.LENGTH_LONG).show();
        }
    }

    /** «Смотреть на ТВ»: последний добавленный торрент TorrServer открывается во VLC на приставке. */
    void watchOnTv() {
        int n = network.getSelectedItemPosition(), s = service.getSelectedItemPosition();
        if (n < 0 || n >= addresses.size() || s < 0 || s >= services.size()) return;
        final String host = addresses.get(n)[1], port = services.get(s)[1];
        hint.setText("Ищу последний торрент на TorrServer…");
        new Thread(new Runnable() {
            public void run() {
                try {
                    String stream = latestTorrentStream(host, port);
                    if (stream == null) throw new IllegalStateException("нет добавленных торрентов");
                    openInVlc(stream);
                    runOnUiThread(new Runnable() { public void run() {
                        hint.setText("Открываю «Смотреть на ТВ» во VLC: " + stream);
                    } });
                } catch (final Exception e) {
                    runOnUiThread(new Runnable() { public void run() {
                        hint.setText("Не удалось получить торрент: " + e.getMessage());
                    } });
                }
            }
        }).start();
    }

    /** GET http://host:port/torrents → stream URL последнего торрента или null. */
    static String latestTorrentStream(String host, String port) throws Exception {
        java.net.URL u = new java.net.URL("http://" + host + ":" + port + "/torrents");
        java.net.HttpURLConnection c = (java.net.HttpURLConnection) u.openConnection();
        c.setConnectTimeout(3000);
        c.setReadTimeout(5000);
        try {
            java.io.BufferedReader in = new java.io.BufferedReader(
                    new java.io.InputStreamReader(c.getInputStream(), "UTF-8"));
            StringBuilder sb = new StringBuilder();
            for (String l; (l = in.readLine()) != null; ) sb.append(l);
            org.json.JSONArray list = new org.json.JSONArray(sb.toString());
            String best = null;
            long bestDate = -1;
            for (int i = 0; i < list.length(); i++) {
                org.json.JSONObject t = list.getJSONObject(i);
                long date = t.optLong("date", t.optLong("added", -1));
                String id = t.optString("hash", t.optString("id", ""));
                if (id.isEmpty()) continue;
                if (date >= bestDate) { bestDate = date; best = id; }
            }
            return best == null ? null : "http://" + host + ":" + port + "/stream/" + best;
        } finally {
            c.disconnect();
        }
    }

    private void openInVlc(String streamUrl) {
        Intent i = new Intent(Intent.ACTION_VIEW);
        i.setDataAndType(android.net.Uri.parse(streamUrl), "video/*");
        i.setPackage(VLC);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            startActivity(i);
        } catch (Exception e) {
            Toast.makeText(this, "VLC не найден: " + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    static Bitmap qr(String text, int pixels) {
        QrCode q=QrCode.encodeText(text,QrCode.Ecc.MEDIUM);
        int border=4, n=q.size+border*2, scale=Math.max(1,pixels/n);
        Bitmap bitmap=Bitmap.createBitmap(n*scale,n*scale,Bitmap.Config.ARGB_8888);
        int[] data=new int[n*scale*n*scale]; java.util.Arrays.fill(data,Color.WHITE);
        for(int y=0;y<q.size;y++) for(int x=0;x<q.size;x++) if(q.getModule(x,y))
            for(int dy=0;dy<scale;dy++) java.util.Arrays.fill(data,((y+border)*scale+dy)*n*scale+(x+border)*scale,
                    ((y+border)*scale+dy)*n*scale+(x+border+1)*scale,Color.BLACK);
        bitmap.setPixels(data,0,n*scale,0,0,n*scale,n*scale); return bitmap;
    }

    static boolean listening(String host,int port) {
        try(Socket socket=new Socket()) { socket.connect(new InetSocketAddress(host,port),800); return true; }
        catch(Exception e) { return false; }
    }

    static List<String[]> findAddresses() {
        List<String[]> out=new ArrayList<>();
        try {
            for(NetworkInterface ni:Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if(!ni.isUp() || ni.isLoopback() || ni.isVirtual()) continue;
                for(InetAddress a:Collections.list(ni.getInetAddresses()))
                    if(a instanceof Inet4Address && !a.isLinkLocalAddress()) out.add(new String[]{ni.getName(),a.getHostAddress()});
            }
            Collections.sort(out,new Comparator<String[]>() {
                public int compare(String[] a,String[] b) {
                    int wa=a[0].startsWith("wlan")?0:a[0].startsWith("eth")?1:2;
                    int wb=b[0].startsWith("wlan")?0:b[0].startsWith("eth")?1:2;
                    return wa!=wb?wa-wb:(a[0]+a[1]).compareTo(b[0]+b[1]);
                }
            });
        } catch(Exception ignored) { }
        return out;
    }

    TextView text(String s,int size,int color) {
        TextView t=new TextView(this); t.setText(s); t.setTextSize(size); t.setTextColor(color);
        t.setGravity(Gravity.CENTER); t.setTypeface(Typeface.DEFAULT); return t;
    }
    int dp(int n) {return Math.round(n*getResources().getDisplayMetrics().density);}
}
