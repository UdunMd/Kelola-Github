package com.udun.github;

import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.widget.LinearLayout;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;

/**
 * Advanced App Settings (v1.35): kustomisasi ukuran font, animasi, getar;
 * backup konfigurasi app (export/import JSON); cache & performa (bersihkan
 * cache lokal + cache server). Penerapan penuh setelah halaman dibuka ulang.
 */
public class SettingsActivity extends ToolActivity {

    private ActivityResultLauncher<String> exportPicker;
    private ActivityResultLauncher<String[]> importPicker;
    private String pendingExport = "";

    @Override
    protected String title() {
        return "PENGATURAN APP";
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        exportPicker = registerForActivityResult(new ActivityResultContracts.CreateDocument("application/json"),
                uri -> {
                    if (uri == null || pendingExport.isEmpty()) return;
                    writeUri(uri, pendingExport);
                    toast("Konfigurasi tersimpan");
                });
        importPicker = registerForActivityResult(new ActivityResultContracts.OpenDocument(),
                uri -> {
                    if (uri == null) return;
                    String json = readUri(uri);
                    Toast.makeText(this, AppSettings.importJson(this, json), Toast.LENGTH_LONG).show();
                    rebuild();
                });
        super.onCreate(savedInstanceState);
    }

    @Override
    protected void build() {
subtitle.setText("Font, animasi, getar, backup konfigurasi app, dan pembersihan cache.");
        content.addView(section("DISCORD"));
        content.addView(buttonRow(button("LOGIN DISCORD", true,
                () -> startActivity(new android.content.Intent(this, DiscordActivity.class)))));
        // font
        content.addView(section("UKURAN FONT"));
        content.addView(buttonRow(
                button("KECIL", fontPct() == 85, () -> setFont(85)),
                button("NORMAL", fontPct() == 100, () -> setFont(100)),
                button("BESAR", fontPct() == 115, () -> setFont(115)),
                button("XL", fontPct() == 130, () -> setFont(130))));
        content.addView(text("Efek penuh setelah halaman dibuka ulang.", false, 11, R.color.ink_soft));
        // animasi & getar
        content.addView(section("ANIMASI & GETAR"));
        content.addView(buttonRow(
                button(animOn() ? "ANIMASI: NYALA" : "ANIMASI: MATI", animOn(), () -> {
                    AppSettings.setAnimations(this, !animOn());
                    rebuild();
                }),
                button(hapticOn() ? "GETAR: NYALA" : "GETAR: MATI", hapticOn(), () -> {
                    AppSettings.setHaptic(this, !hapticOn());
                    rebuild();
                })));
        // backup konfigurasi
        content.addView(section("BACKUP KONFIGURASI APLIKASI"));
        content.addView(buttonRow(
                button("EXPORT KE FILE", false, this::exportConfig),
                button("IMPORT DARI FILE", false, this::importConfig)));
        content.addView(text("Berisi pengaturan app + susunan widget beranda.\nTIDAK berisi session/token akun.", false, 11, R.color.ink_soft));
        // cache & performa
        content.addView(section("CACHE & PERFORMA"));
        content.addView(buttonRow(
                button("BERSIHKAN CACHE LOKAL", false, this::clearLocalCache),
                button("BERSIHKAN CACHE SERVER", false, this::clearServerCache)));
        content.addView(text("Cache lokal: " + Fmt.size(AppSettings.cacheBytes(this))
                + " (WebView & HTTP cache).", false, 11, R.color.ink_soft));
    }

    private void rebuild() {
        content.removeAllViews();
        build();
    }

    private int fontPct() {
        return AppSettings.fontScale(this);
    }

    private void setFont(int pct) {
        AppSettings.setFontScale(this, pct);
        Toast.makeText(this, "Font " + pct + "% — buka ulang halaman untuk efek penuh", Toast.LENGTH_SHORT).show();
        rebuild();
    }

    private boolean animOn() {
        return AppSettings.animations(this);
    }

    private boolean hapticOn() {
        return AppSettings.haptic(this);
    }

    private void exportConfig() {
        pendingExport = AppSettings.exportJson(this);
        exportPicker.launch("udun-config-" + System.currentTimeMillis() + ".json");
    }

    private void importConfig() {
        importPicker.launch(new String[]{"application/json", "text/plain", "*/*"});
    }

    private void writeUri(Uri uri, String data) {
        try (java.io.OutputStream out = getContentResolver().openOutputStream(uri)) {
            if (out != null) out.write(data.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        } catch (Exception e) {
            onError(e);
        }
    }

    private String readUri(Uri uri) {
        try (java.io.InputStream in = getContentResolver().openInputStream(uri);
             java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream()) {
            byte[] buf = new byte[8192];
            int n;
            while (in != null && (n = in.read(buf)) > 0) bos.write(buf, 0, n);
            return bos.toString("UTF-8");
        } catch (Exception e) {
            return "";
        }
    }

    private void clearLocalCache() {
        long freed = AppSettings.clearCache(this);
        toast("Dibebaskan " + Fmt.size(freed) + " dari cache lokal");
        rebuild();
    }

    private void clearServerCache() {
        task(() -> {
            Api.cacheClear();
            return null;
        }, r -> toast("Cache server dibersihkan"));
    }

    @Override
    protected void load() {
        rebuild();
    }
}
