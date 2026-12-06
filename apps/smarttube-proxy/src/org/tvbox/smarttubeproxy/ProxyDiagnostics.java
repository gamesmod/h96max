package org.tvbox.smarttubeproxy;

import android.content.SharedPreferences;
import java.text.SimpleDateFormat;
import java.util.*;

final class ProxyDiagnostics {
    private static final String KEY = "diagnostics";
    private static final int MAX_ENTRIES = 256;

    static synchronized void add(SharedPreferences preferences, String event) {
        List<String> entries = recent(preferences);
        entries.add(System.currentTimeMillis() + "|" + event);
        if (entries.size() > MAX_ENTRIES) entries.remove(0);
        preferences.edit().putString(KEY, android.text.TextUtils.join("\n", entries)).apply();
    }

    static synchronized String display(SharedPreferences preferences) {
        List<String> entries = recent(preferences);
        Collections.reverse(entries);
        SimpleDateFormat date = new SimpleDateFormat("dd.MM HH:mm:ss 'UTC'", Locale.ROOT);
        date.setTimeZone(TimeZone.getTimeZone("UTC"));
        StringBuilder text = new StringBuilder();
        for (String line : entries) {
            int separator = line.indexOf('|');
            text.append(date.format(new Date(Long.parseLong(line.substring(0, separator)))))
                .append(" · ").append(line.substring(separator + 1)).append('\n');
        }
        return text.length() == 0 ? "Событий пока нет" : text.toString();
    }

    private static List<String> recent(SharedPreferences preferences) {
        long cutoff = System.currentTimeMillis() - ProxySettings.HISTORY.get(preferences) * 86400000L;
        List<String> entries = new ArrayList<>();
        for (String line : preferences.getString(KEY, "").split("\n")) {
            int separator = line.indexOf('|');
            if (separator <= 0) continue;
            try {
                if (Long.parseLong(line.substring(0, separator)) >= cutoff) entries.add(line);
            } catch (NumberFormatException ignored) { }
        }
        return entries;
    }
}
