package com.udun.github;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;

/**
 * Advanced App Settings (v1.35): pengaturan app yang dijaga di HP
 * (SharedPreferences "udun_settings") dan dipakai BaseActivity/Editor:
 *   • ukuran font  : skala teks seluruh app (0.85 / 1.0 / 1.15 / 1.3)
 *   • animasi      : transisi antarhalaman nyala/mati (hemat baterai/HP lama)
 *   • getar        : getar singkat saat aksi penting
 *   • backup konfig: export/import JSON (settings + layout beranda) ke file
 *   • cache        : hitung & bersihkan cache lokal (WebView/HTTP cache dir)
 * TIDAK menyimpan session/token — data akun tetap di Vault terenkripsi.
 */
final class AppSettings {

    private AppSettings() {}

    static final String PREFS = "udun_settings";

    private static final String KEY_FONT = "font_scale";      // 85..130 (percent)
    private static final String KEY_ANIM = "animations";      // default true
    private static final String KEY_HAPTIC = "haptic";        // default true

    static SharedPreferences prefs(Context c) {
        return c.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    /* --------------------------------- font --------------------------------- */

    /** Skala font dalam persen (85, 100, 115, 130). */
    static int fontScale(Context c) {
        return prefs(c).getInt(KEY_FONT, 100);
    }

    static void setFontScale(Context c, int percent) {
        prefs(c).edit().putInt(KEY_FONT, Math.max(85, Math.min(130, percent))).apply();
    }

    /** Bungkus context dengan fontScale (dipanggil BaseActivity.attachBaseContext). */
    static Context wrap(Context base) {
        int pct = fontScale(base);
        if (pct == 100) return base;
        android.content.res.Configuration cfg = new android.content.res.Configuration(base.getResources().getConfiguration());
        cfg.fontScale = pct / 100f;
        return base.createConfigurationContext(cfg);
    }

    /* -------------------------------- animasi -------------------------------- */

    static boolean animations(Context c) {
        return prefs(c).getBoolean(KEY_ANIM, true);
    }

    static void setAnimations(Context c, boolean on) {
        prefs(c).edit().putBoolean(KEY_ANIM, on).apply();
    }

    /* --------------------------------- getar --------------------------------- */

    static boolean haptic(Context c) {
        return prefs(c).getBoolean(KEY_HAPTIC, true);
    }

    static void setHaptic(Context c, boolean on) {
        prefs(c).edit().putBoolean(KEY_HAPTIC, on).apply();
    }

    /** Getar singkat kalau haptic nyala (dipakai aksi penting). */
    static void buzz(Context c) {
        if (!haptic(c)) return;
        try {
            android.os.Vibrator v = (android.os.Vibrator) c.getSystemService(Context.VIBRATOR_SERVICE);
            if (v != null && v.hasVibrator()) v.vibrate(18);
        } catch (Exception ignored) { /* perangkat tanpa vibrator */ }
    }

    /* ---------------------------- backup konfigurasi ------------------------- */

    /** Susun JSON konfigurasi: settings app + susunan widget beranda. */
    static String exportJson(Context c) {
        try {
            SharedPreferences s = prefs(c);
            JSONObject out = new JSONObject();
            out.put("app", "udun-github");
            out.put("version", 1);
            out.put("font_scale", s.getInt(KEY_FONT, 100));
            out.put("animations", s.getBoolean(KEY_ANIM, true));
            out.put("haptic", s.getBoolean(KEY_HAPTIC, true));
            SharedPreferences home = c.getSharedPreferences("udun_home", Context.MODE_PRIVATE);
            out.put("home_order", home.getString("order", ""));
            return out.toString(2);
        } catch (Exception e) {
            return "{\"app\":\"udun-github\",\"error\":\"" + e.getMessage() + "\"}";
        }
    }

    /** Terapkan JSON konfigurasi. Return ringkasan perubahan. */
    static String importJson(Context c, String json) {
        try {
            JSONObject in = new JSONObject(json);
            if (!"udun-github".equals(in.optString("app"))) return "File bukan konfigurasi aplikasi ini";
            SharedPreferences.Editor e = prefs(c).edit();
            int n = 0;
            if (in.has("font_scale")) { e.putInt(KEY_FONT, Math.max(85, Math.min(130, in.optInt("font_scale", 100)))); n++; }
            if (in.has("animations")) { e.putBoolean(KEY_ANIM, in.optBoolean("animations", true)); n++; }
            if (in.has("haptic")) { e.putBoolean(KEY_HAPTIC, in.optBoolean("haptic", true)); n++; }
            if (in.has("home_order")) {
                c.getSharedPreferences("udun_home", Context.MODE_PRIVATE)
                        .edit().putString("order", in.optString("home_order", "")).apply();
                n++;
            }
            e.apply();
            return n == 0 ? "Tidak ada pengaturan yang diubah" : n + " pengaturan diterapkan. Buka ulang halaman untuk lihat efeknya.";
        } catch (Exception e) {
            return "JSON tidak bisa dibaca: " + e.getMessage();
        }
    }

    /* --------------------------------- cache --------------------------------- */

    /** Ukuran cache lokal (cacheDir + webview cache) dalam bytes. */
    static long cacheBytes(Context c) {
        return dirSize(c.getCacheDir()) + dirSize(new File(c.getCacheDir(), "WebView"));
    }

    /** Bersihkan cache lokal. Return bytes yang dibebaskan (perkiraan). */
    static long clearCache(Context c) {
        long before = cacheBytes(c);
        wipeDir(c.getCacheDir());
        return before;
    }

    private static long dirSize(File d) {
        if (d == null || !d.exists()) return 0;
        long t = 0;
        File[] fs = d.listFiles();
        if (fs != null) for (File f : fs) t += f.isDirectory() ? dirSize(f) : f.length();
        return t;
    }

    private static void wipeDir(File d) {
        if (d == null || !d.exists()) return;
        File[] fs = d.listFiles();
        if (fs == null) return;
        for (File f : fs) {
            if (f.isDirectory()) wipeDir(f);
            // hapus file
            try { f.delete(); } catch (Exception ignored) { /* bisa terkunci */ }
        }
    }
}
