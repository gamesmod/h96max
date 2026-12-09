package org.tvbox.panadonikproxy;

import android.content.Context;
import android.content.SharedPreferences;

/** Persists user choices. */
final class ProxyState {
    private static final String FILE = "panadonik_proxy_state_v1";
    private final SharedPreferences prefs;
    ProxyState(Context context) { prefs = context.getSharedPreferences(FILE, Context.MODE_PRIVATE); }
    boolean enabled() { return prefs.getBoolean("enabled", true); }
    boolean rotate() { return prefs.getBoolean("rotate", true); }
    int dpiProfile() { return prefs.getInt("dpi_profile", -1); }
    void setEnabled(boolean value) { prefs.edit().putBoolean("enabled", value).apply(); }
    void setRotate(boolean value) { prefs.edit().putBoolean("rotate", value).apply(); }
    void setDpiProfile(int value) { prefs.edit().putInt("dpi_profile", value).apply(); }
}
