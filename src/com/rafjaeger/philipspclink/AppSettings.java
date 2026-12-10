package com.rafjaeger.philipspclink;

import android.content.Context;
import android.content.SharedPreferences;

/** Every user option, saved on the device (same options as the Windows app). */
final class AppSettings {
    static final String FILE = "pclink";

    static final String[] LCD_COLORS = {"azul", "ambar", "verde", "branco", "vermelho", "roxo"};
    static String[] lcdColorNames() {
        return L.pick(new String[] {"Azul (original)", "Ambar", "Verde", "Branco", "Vermelho", "Roxo"},
            new String[] {"Blue (original)", "Amber", "Green", "White", "Red", "Purple"},
            new String[] {"Azul (original)", "Ámbar", "Verde", "Blanco", "Rojo", "Morado"});
    }
    static final int[] LCD_GLOW = {0xFF7FD4FF, 0xFFFFB347, 0xFF7CFF8A, 0xFFF2F6FF, 0xFFFF6B6B, 0xFFC79BFF};
    static final String[] THEMES = {"aluminio", "grafite"};
    static String[] themeNames() {
        return L.pick(new String[] {"Aluminio (claro)", "Grafite (escuro)"},
            new String[] {"Aluminium (light)", "Graphite (dark)"},
            new String[] {"Aluminio (claro)", "Grafito (oscuro)"});
    }

    private final SharedPreferences prefs;

    AppSettings(Context context) {
        prefs = context.getApplicationContext().getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }

    SharedPreferences prefs() {
        return prefs;
    }

    private String s(String key, String def) {
        return prefs.getString(key, def);
    }

    private boolean b(String key, boolean def) {
        return prefs.getBoolean(key, def);
    }

    private void put(String key, Object value) {
        SharedPreferences.Editor e = prefs.edit();
        if (value instanceof Boolean) e.putBoolean(key, (Boolean) value);
        else if (value instanceof Integer) e.putInt(key, (Integer) value);
        else if (value instanceof Long) e.putLong(key, (Long) value);
        else e.putString(key, String.valueOf(value));
        e.apply();
    }

    // Language: auto (follows the device), pt or en
    String language() { return s("language", "auto"); }
    void setLanguage(String v) { put("language", v); }

    // Device
    String family() { return s("family", "FWM"); }
    void setFamily(String v) {
        if (!v.equals(family())) {
            // A new stereo type starts again with the full activation.
            setSafeMode(false);
            setRestartPaused(false);
        }
        put("family", v);
    }

    // Restart guard: the stereo dropped off USB right after the Philips block
    // was written, so its firmware does not take it (see PcLinkService).
    boolean safeMode() { return b("safe_mode", false); }
    void setSafeMode(boolean v) { put("safe_mode", v); }
    boolean restartPaused() { return b("restart_paused", false); }
    void setRestartPaused(boolean v) { put("restart_paused", v); }
    long riskyWriteAt() { return prefs.getLong("risky_write_at", 0L); }
    void setRiskyWriteAt(long v) { put("risky_write_at", v); }
    boolean autoActivate() { return b("auto_activate", true); }
    void setAutoActivate(boolean v) { put("auto_activate", v); }
    boolean buttonsEnabled() { return b("buttons", true); }
    void setButtonsEnabled(boolean v) { put("buttons", v); }

    // Display
    boolean showTitle() { return b("show_title", true); }
    void setShowTitle(boolean v) { put("show_title", v); }
    String displayMode() { return s("display_mode", "music"); }
    void setDisplayMode(String v) { put("display_mode", v); }
    String effect() { return s("effect", "scroll"); }
    void setEffect(String v) { put("effect", v); }
    int width() { return Math.max(4, Math.min(16, prefs.getInt("width", 8))); }
    void setWidth(int v) { put("width", Math.max(4, Math.min(16, v))); }
    String freeText() { return s("free_text", ""); }
    void setFreeText(String v) { put("free_text", v); }
    boolean notices() { return b("notices", true); }
    void setNotices(boolean v) { put("notices", v); }
    boolean notifications() { return b("notifications", true); }
    void setNotifications(boolean v) { put("notifications", v); }
    boolean notificationBody() { return b("notification_body", false); }
    void setNotificationBody(boolean v) { put("notification_body", v); }

    // Look
    int lcdColor() { return Math.max(0, Math.min(LCD_COLORS.length - 1, prefs.getInt("lcd_color", 0))); }
    void setLcdColor(int v) { put("lcd_color", v); }
    int theme() { return Math.max(0, Math.min(THEMES.length - 1, prefs.getInt("theme", 1))); }
    void setTheme(int v) { put("theme", v); }

    // Sound
    boolean eqEnabled() { return b("eq_enabled", false); }
    void setEqEnabled(boolean v) { put("eq_enabled", v); }
    String eqPreset() { return s("eq_preset", "Normal"); }
    void setEqPreset(String v) { put("eq_preset", v); }
    int vbass() { return prefs.getInt("eq_vbass", 0); }
    void setVbass(int v) { put("eq_vbass", Math.max(0, Math.min(100, v))); }

    float[] eqGains() {
        String raw = s("eq_gains", "");
        float[] gains = new float[Equalizer10.BANDS_HZ.length];
        if (!raw.isEmpty()) {
            String[] parts = raw.split(",");
            for (int i = 0; i < gains.length && i < parts.length; i++) {
                try {
                    gains[i] = Float.parseFloat(parts[i]);
                } catch (NumberFormatException ignored) {
                }
            }
        }
        return gains;
    }

    void setEqGains(float[] gains) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < gains.length; i++) {
            if (i > 0) sb.append(',');
            sb.append(gains[i]);
        }
        put("eq_gains", sb.toString());
    }
}
