package com.udun.github;

import android.Manifest;
import android.app.Activity;
import android.app.Dialog;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.Button;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.core.app.NotificationCompat;
import androidx.core.app.NotificationManagerCompat;
import androidx.core.content.FileProvider;
import androidx.core.content.pm.PackageInfoCompat;

import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.lang.ref.WeakReference;
import java.security.MessageDigest;

/**
 * Cek update aplikasi lewat GET /api/app-version di server.
 * APK-nya diunduh langsung dari server (GET /api/app-download), bukan dari GitHub/link luar.
 * Kalau versionCode di server > versionCode yang terpasang -> tampil dialog + notifikasi.
 */
public final class Updater {
    public static final int RC_NOTIF = 777;
    private static final String CHANNEL = "app_update";
    private static final int NOTIF_ID = 4201;
    private static final long RETRY_MS = 60_000L;

    private static final Handler main = new Handler(Looper.getMainLooper());
    private static boolean checking = false;
    private static boolean done = false;
    private static long lastTry = 0L;
    private static AppUpdate latest = null;
    private static AppUpdate pending = null; // belum sempat tampil dialognya
    private static boolean notified = false;
    private static WeakReference<BaseActivity> current = null;

    private static volatile boolean cancelled = false;
    private static File readyApk = null;
    private static boolean awaitingPermission = false;

    private Updater() {}

    public static void attach(BaseActivity a) {
        current = new WeakReference<>(a);
        // balik dari layar izin "install aplikasi tak dikenal" -> lanjut install
        if (awaitingPermission && a.getPackageManager().canRequestPackageInstalls()) {
            awaitingPermission = false;
            install(a);
            return;
        }
        check(a);
        showPending(a);
    }

    public static void detach(BaseActivity a) {
        if (current != null && current.get() == a) current = null;
    }

    private static long installedCode(Context ctx) {
        try {
            return PackageInfoCompat.getLongVersionCode(ctx.getPackageManager().getPackageInfo(ctx.getPackageName(), 0));
        } catch (Exception e) {
            return 0L;
        }
    }

    private static String installedName(Context ctx) {
        try {
            String n = ctx.getPackageManager().getPackageInfo(ctx.getPackageName(), 0).versionName;
            return n == null ? "" : n;
        } catch (Exception e) {
            return "";
        }
    }

    private static void check(Context ctx) {
        if (done || checking || !Api.serverConfigured() || Api.server.isEmpty()) return;
        long now = System.currentTimeMillis();
        if (now - lastTry < RETRY_MS) return;
        lastTry = now;
        checking = true;
        final Context app = ctx.getApplicationContext();
        BaseActivity.POOL.execute(() -> {
            try {
                AppUpdate u = Api.appVersion();
                done = true;
                if (u.code > installedCode(app)) {
                    latest = u;
                    pending = u;
                    main.post(() -> {
                        BaseActivity a = current == null ? null : current.get();
                        if (a != null) showPending(a);
                    });
                }
            } catch (Exception e) {
                // diam aja: gagal cek update ga boleh ganggu pemakaian aplikasi
            } finally {
                checking = false;
            }
        });
    }

    /* ------------------------- popup custom (kartu manga) ------------------------- */

    private static final class Card {
        final Dialog dialog;
        final TextView tag;
        final TextView title;
        final TextView sub;
        final ScrollView bodyScroll;
        final TextView body;
        final View progressBox;
        final TextView progressText;
        final ProgressBar bar;
        final Button primary;
        final Button secondary;

        Card(Dialog dialog, View root) {
            this.dialog = dialog;
            tag = root.findViewById(R.id.dlgTag);
            title = root.findViewById(R.id.dlgTitle);
            sub = root.findViewById(R.id.dlgSub);
            bodyScroll = root.findViewById(R.id.dlgBodyScroll);
            body = root.findViewById(R.id.dlgBody);
            progressBox = root.findViewById(R.id.dlgProgressBox);
            progressText = root.findViewById(R.id.dlgProgressText);
            bar = root.findViewById(R.id.dlgBar);
            primary = root.findViewById(R.id.dlgPrimary);
            secondary = root.findViewById(R.id.dlgSecondary);
        }

        void button(Button b, String text, Runnable onClick) {
            if (text == null) {
                b.setVisibility(View.GONE);
                return;
            }
            b.setVisibility(View.VISIBLE);
            b.setText(text);
            b.setOnClickListener(v -> onClick.run());
        }
    }

    private static Card card(Activity a, String tag, String title, String sub, String body,
                             String primary, Runnable onPrimary,
                             String secondary, Runnable onSecondary,
                             boolean cancelable) {
        Dialog d = new Dialog(a, R.style.Manga_CardDialog);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        View root = LayoutInflater.from(d.getContext()).inflate(R.layout.dialog_update, null, false);
        d.setContentView(root);
        d.setCancelable(cancelable);
        d.setCanceledOnTouchOutside(false);
        if (d.getWindow() != null) {
            d.getWindow().setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        }
        Card c = new Card(d, root);
        c.tag.setText(tag);
        c.title.setText(title);
        c.sub.setText(sub);
        c.sub.setVisibility(sub.trim().isEmpty() ? View.GONE : View.VISIBLE);
        if (body.trim().isEmpty()) {
            c.bodyScroll.setVisibility(View.GONE);
        } else {
            c.body.setText(body);
            // batasi tinggi catatan rilis biar tombol selalu kelihatan
            if (body.length() > 220) {
                ViewGroup.LayoutParams lp = c.bodyScroll.getLayoutParams();
                lp.height = dp(a, 200);
                c.bodyScroll.setLayoutParams(lp);
            }
        }
        c.button(c.primary, primary, () -> {
            d.dismiss();
            onPrimary.run();
        });
        c.button(c.secondary, secondary, () -> {
            d.dismiss();
            onSecondary.run();
        });
        d.show();
        return c;
    }

    private static void showPending(BaseActivity a) {
        final AppUpdate u = pending;
        if (u == null) return;
        if (a.isFinishing() || a.isDestroyed()) return;
        pending = null;

        notifyBar(a, u);

        String notes = u.notes.trim();
        String sub = "Kamu pakai v" + installedName(a) + "  →  v" + u.name;
        String title = u.force ? "Update wajib" : "Versi baru siap!";
        String body = notes.isEmpty() ? "Perbaikan dan peningkatan aplikasi." : notes;
        card(a, u.force ? "WAJIB" : "UPDATE", title, sub, body,
                "UPDATE SEKARANG", () -> {
                    download(a, u);
                    if (u.force) pending = u; // balik ke app tanpa update -> popup muncul lagi
                },
                u.force ? null : "NANTI", () -> { },
                !u.force);
    }

    /** Notifikasi di status bar. Di Android 13+ minta izin dulu (sekali). */
    private static void notifyBar(BaseActivity a, AppUpdate u) {
        if (notified) return;
        notified = true;
        if (Build.VERSION.SDK_INT >= 33 &&
                a.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            a.requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, RC_NOTIF);
            return;
        }
        postNotification(a);
    }

    /** Dipanggil BaseActivity setelah user jawab dialog izin notifikasi. */
    public static void onNotifPermission(Context ctx, boolean granted) {
        if (granted) postNotification(ctx);
    }

    private static void postNotification(Context ctx) {
        AppUpdate u = latest;
        if (u == null) return;
        Context app = ctx.getApplicationContext();
        NotificationManager nm = (NotificationManager) app.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm != null) {
            nm.createNotificationChannel(
                    new NotificationChannel(CHANNEL, "Update aplikasi", NotificationManager.IMPORTANCE_DEFAULT));
        }
        // Ketuk notifikasi -> buka app; popup update muncul dan APK diunduh dari server.
        Intent intent = app.getPackageManager().getLaunchIntentForPackage(app.getPackageName());
        if (intent == null) return;
        PendingIntent pi = PendingIntent.getActivity(
                app, 0, intent, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        String text = null;
        for (String line : u.notes.split("\n")) {
            if (line != null && !line.trim().isEmpty()) {
                text = line.trim();
                break;
            }
        }
        if (text == null) text = "Ketuk untuk update ke versi terbaru.";
        NotificationCompat.BigTextStyle big = new NotificationCompat.BigTextStyle().bigText(
                u.notes.trim().isEmpty() ? text : u.notes.trim());
        NotificationCompat.Builder nb = new NotificationCompat.Builder(app, CHANNEL)
                .setSmallIcon(R.drawable.ic_stat_update)
                .setContentTitle("Kelola Github v" + u.name + " tersedia")
                .setContentText(text)
                .setStyle(big)
                .setContentIntent(pi)
                .setAutoCancel(true)
                .setOnlyAlertOnce(true);
        try {
            NotificationManagerCompat.from(app).notify(NOTIF_ID, nb.build());
        } catch (SecurityException ignored) { /* izin ditolak */ }
    }

    /* ------------------- download + install dari dalam app ------------------- */

    private static int dp(Context ctx, int v) {
        return (int) (v * ctx.getResources().getDisplayMetrics().density);
    }

    private static void download(BaseActivity a, AppUpdate u) {
        cancelled = false;
        File dir = new File(a.getCacheDir(), "updates");
        dir.mkdirs();
        File[] olds = dir.listFiles();
        if (olds != null) for (File f : olds) f.delete();
        File file = new File(dir, "udun-update.apk");

        Card c = card(a, "DOWNLOAD", "Mengunduh v" + u.name, "Jangan tutup aplikasi sampai selesai", "",
                null, () -> { },
                "BATAL", () -> cancelled = true,
                false);
        c.progressBox.setVisibility(View.VISIBLE);
        c.bar.setProgressTintList(android.content.res.ColorStateList.valueOf(a.getColor(R.color.accent)));
        c.bar.setIndeterminateTintList(android.content.res.ColorStateList.valueOf(a.getColor(R.color.ink)));
        final Dialog dlg = c.dialog;
        final TextView tv = c.progressText;
        final ProgressBar bar = c.bar;

        BaseActivity.POOL.execute(() -> {
            try {
                boolean finished = Api.downloadApp(file, () -> cancelled, (doneL, total) ->
                        a.runOnUiThread(() -> {
                            if (total > 0) {
                                bar.setIndeterminate(false);
                                bar.setProgress((int) (doneL * 100 / total));
                                tv.setText(mb(doneL) + " / " + mb(total) + " MB");
                            } else {
                                tv.setText(mb(doneL) + " MB");
                            }
                        }));
                a.runOnUiThread(() -> {
                    // Halaman sudah ditutup (user pindah halaman / session habis) -> jangan
                    // sentuh dialog/window-nya. Dulu: dialog + install tetap jalan di halaman
                    // mati -> WindowManager$BadTokenException = force close saat selesai unduh.
                    if (a.isFinishing() || a.isDestroyed()) {
                        file.delete();
                        return;
                    }
                    if (dlg.isShowing()) dlg.dismiss();
                    if (cancelled || !finished) {
                        file.delete();
                        return;
                    }
                    android.content.pm.PackageInfo info = a.getPackageManager().getPackageArchiveInfo(file.getAbsolutePath(), 0);
                    if (info == null || !info.packageName.equals(a.getPackageName())) {
                        file.delete();
                        fail(a, u, "File yang diunduh bukan APK Kelola Github yang valid.");
                        return;
                    }
                    // Hash dari server wajib cocok dengan file yang diunduh (server menghitungnya sendiri saat APK diupload).
                    String want = u.sha256.trim().toLowerCase(java.util.Locale.ROOT);
                    String got = null;
                    try {
                        got = sha256Hex(file);
                    } catch (Exception hashErr) {
                        file.delete();
                        fail(a, u, "Gagal membaca file update. Coba lagi.");
                        return;
                    }
                    if (want.isEmpty() || !want.equals(got)) {
                        file.delete();
                        fail(a, u, "Hash file update tidak cocok. Update dibatalkan demi keamanan.");
                        return;
                    }
                    // Penanda tangan harus sama dengan app yang terpasang.
                    byte[] mine = Seal.certDigest(a);
                    byte[] theirs = Seal.certDigest(a, file.getAbsolutePath());
                    if (mine == null || theirs == null || !MessageDigest.isEqual(mine, theirs)) {
                        file.delete();
                        fail(a, u, "Tanda tangan APK update tidak cocok. Update dibatalkan.");
                        return;
                    }
                    readyApk = file;
                    install(a);
                });
            } catch (final Exception e) {
                file.delete();
                a.runOnUiThread(() -> {
                    if (dlg.isShowing()) dlg.dismiss();
                    if (!cancelled) {
                        fail(a, u, e instanceof java.io.IOException
                                ? "Gagal mengunduh update. Cek koneksi internet lalu coba lagi."
                                : (e.getMessage() != null ? e.getMessage() : "Gagal mengunduh update."));
                    }
                });
            }
        });
    }

    private static String mb(long n) {
        return String.format(java.util.Locale.US, "%.1f", n / 1048576.0);
    }

    private static String sha256Hex(File f) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        try (InputStream ins = new FileInputStream(f)) {
            byte[] buf = new byte[64 * 1024];
            int n;
            while ((n = ins.read(buf)) >= 0) md.update(buf, 0, n);
        }
        byte[] d = md.digest();
        StringBuilder sb = new StringBuilder();
        for (byte b : d) sb.append(String.format("%02x", b));
        return sb.toString();
    }

    private static void fail(BaseActivity a, AppUpdate u, String msg) {
        if (a.isFinishing() || a.isDestroyed()) return;
        card(a, "GAGAL", "Gagal download update", "", msg,
                "COBA LAGI", () -> download(a, u),
                u.force ? null : "TUTUP", () -> { },
                !u.force);
    }

    private static void install(Activity a) {
        File f = readyApk;
        if (f == null) return;
        // Dialog/proses install tidak boleh jalan di activity yang sudah selesai
        // (window token-nya sudah tidak valid -> BadTokenException = force close).
        if (a.isFinishing() || a.isDestroyed()) return;
        if (!a.getPackageManager().canRequestPackageInstalls()) {
            card(a, "IZIN", "Izin install dibutuhkan", "",
                    "Aktifkan \"Izinkan dari sumber ini\" untuk Kelola Github, lalu balik ke app. Install akan lanjut otomatis.",
                    "BUKA PENGATURAN", () -> {
                        awaitingPermission = true;
                        a.startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                                Uri.parse("package:" + a.getPackageName())));
                    },
                    "BATAL", () -> { },
                    true);
            return;
        }
        try {
            Uri uri = FileProvider.getUriForFile(a, a.getPackageName() + ".fileprovider", f);
            a.startActivity(new Intent(Intent.ACTION_VIEW)
                    .setDataAndType(uri, "application/vnd.android.package-archive")
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (Exception e) {
            card(a, "GAGAL", "Gagal membuka installer", "", e.getMessage() != null ? e.getMessage() : e.toString(),
                    "OK", () -> { }, null, () -> { }, true);
        }
    }
}
