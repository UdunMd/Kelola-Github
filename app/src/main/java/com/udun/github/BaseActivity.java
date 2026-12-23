package com.udun.github;

import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.text.InputType;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.app.AppCompatDelegate;
import androidx.core.content.ContextCompat;

import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

class ProgressUi {
    private final BaseActivity activity;
    private final TextView tv;
    private final AlertDialog dlg;

    public ProgressUi(BaseActivity activity, TextView tv, AlertDialog dlg) {
        this.activity = activity;
        this.tv = tv;
        this.dlg = dlg;
    }

    public void set(String text) {
        activity.runOnUiThread(() -> tv.setText(text));
    }

    public void dismiss() {
        activity.runOnUiThread(() -> {
            if (dlg.isShowing()) dlg.dismiss();
        });
    }
}

abstract class BaseActivity extends AppCompatActivity {
    private static final String KEY_REQUEST = "pending_request_code";
    private int pendingRequest;

    /** Advanced App Settings: skala font seluruh app (v1.35). */
    @Override
    protected void attachBaseContext(android.content.Context base) {
        super.attachBaseContext(AppSettings.wrap(base));
    }

    private final androidx.activity.result.ActivityResultLauncher<android.content.Intent> resultLauncher =
            registerForActivityResult(
                    new androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult(),
                    r -> onResult(pendingRequest, r.getResultCode(), r.getData()));

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putInt(KEY_REQUEST, pendingRequest);
    }

    protected void launchForResult(android.content.Intent intent, int requestCode) {
        pendingRequest = requestCode;
        resultLauncher.launch(intent);
    }

    protected void onResult(int requestCode, int resultCode, android.content.Intent data) {
    }


    public static final ExecutorService POOL = Executors.newCachedThreadPool();

    /** Jumlah halaman app yang sedang tampil (>0 = app dibuka). Dipakai WatchJob & ChatNotifs. */
    static volatile int visible = 0;

    @Override
    protected void onStart() {
        super.onStart();
        visible++;
    }

    @Override
    protected void onStop() {
        visible = Math.max(0, visible - 1);
        super.onStop();
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        // Tema manga selalu terang & tanpa ActionBar, apa pun setelan dark mode / force dark HP.
        AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_NO);
        supportRequestWindowFeature(Window.FEATURE_NO_TITLE);
        super.onCreate(savedInstanceState);
        if (savedInstanceState != null) pendingRequest = savedInstanceState.getInt(KEY_REQUEST);
        if (getSupportActionBar() != null) getSupportActionBar().hide();
        Api.init(this);
        // Dibuka dari notifikasi proses milik akun lain -> pindah ke akun itu dulu.
        Intent i = getIntent();
        if (i != null && i.getStringExtra("account") != null) {
            String acct = i.getStringExtra("account");
            if (!acct.isEmpty() && !acct.equalsIgnoreCase(Api.userLogin())) Api.switchTo(acct);
        }
        hardenWindow();
        enforceGuard();
        // v1.35: transisi antarhalaman bisa dimatikan dari Pengaturan (HP lama / hemat baterai)
        if (!AppSettings.animations(this)) overridePendingTransition(0, 0);
    }

    /**
     * Anti-scrape pada window. FLAG_SECURE (blokir screenshot / rekam layar / preview recents)
     * sekarang bisa dinyalakan lewat Config.BLOCK_SCREENSHOT — default MATI supaya user bisa
     * screenshot halaman app. Proteksi lain tetap aktif: sentuhan lewat overlay ditolak,
     * konten ditandai sensitif untuk service aksesibilitas non-tool.
     */
    private void hardenWindow() {
        if (Config.BLOCK_SCREENSHOT) {
            getWindow().setFlags(
                    android.view.WindowManager.LayoutParams.FLAG_SECURE,
                    android.view.WindowManager.LayoutParams.FLAG_SECURE);
        }
        getWindow().getDecorView().setFilterTouchesWhenObscured(true);
        markSensitive(getWindow().getDecorView());
    }

    private void markSensitive(View v) {
        if (Build.VERSION.SDK_INT >= 34) {
            v.setAccessibilityDataSensitive(View.ACCESSIBILITY_DATA_SENSITIVE_YES);
        }
        v.setFilterTouchesWhenObscured(true);
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) markSensitive(g.getChildAt(i));
        }
    }

    @Override
    public void onContentChanged() {
        super.onContentChanged();
        markSensitive(getWindow().getDecorView());
    }

    /** Cek lingkungan: debugger / hook / root / emulator -> hapus session lalu tutup app. */
    private void enforceGuard() {
        if (Guard.quick(this) != null) {
            blockApp();
            return;
        }
        POOL.execute(() -> {
            if (Guard.full(getApplicationContext()) != null) {
                runOnUiThread(() -> {
                    if (!isFinishing()) blockApp();
                });
            }
        });
    }

    private void blockApp() {
        Api.clearAll();
        new AlertDialog.Builder(this)
                .setTitle("Tidak didukung")
                .setMessage("Aplikasi tidak bisa dijalankan di perangkat / lingkungan ini.")
                .setCancelable(false)
                .setPositiveButton("Tutup", (d, w) -> finishAffinity())
                .show();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (Guard.quick(this) != null) {
            blockApp();
            return;
        }
        Updater.attach(this);
        DiscordPresence.start(this);
    }

    @Override
    protected void onPause() {
        Updater.detach(this);
        super.onPause();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == Updater.RC_NOTIF) {
            boolean granted = grantResults != null && grantResults.length > 0
                    && grantResults[0] == PackageManager.PERMISSION_GRANTED;
            Updater.onNotifPermission(this, granted);
        }
    }

    protected void toast(String msg) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show();
    }

    /** Getar singkat kalau setting haptic nyala (aksi penting). */
    protected void buzz() {
        AppSettings.buzz(this);
    }

    /** Tampil/sembunyi ProgressBar dengan id "progress" kalau layout-nya punya. */
    protected void busy(boolean on) {
        View v = findViewById(R.id.progress);
        if (v != null) v.setVisibility(on ? View.VISIBLE : View.GONE);
    }

    /** Jalankan work di background, lalu done di UI thread. Error ditangani otomatis. */
    protected <T> void task(Api.ThrowingSupplier<T> work, Consumer<T> done) {
        task(true, () -> {}, work, done);
    }

    /** Versi lengkap: [onFail] jalan duluan sebelum dialog error (mis. nyalakan lagi tombol). */
    protected <T> void task(boolean showBusy, Runnable onFail, Api.ThrowingSupplier<T> work, Consumer<T> done) {
        if (showBusy) busy(true);
        POOL.execute(() -> {
            try {
                T r = work.get();
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    if (showBusy) busy(false);
                    done.accept(r);
                });
            } catch (final Exception e) {
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    if (showBusy) busy(false);
                    onFail.run();
                    onError(e);
                });
            }
        });
    }

    /** Pesan error aman ditampilkan: error jaringan mentah (memuat host/alamat tujuan) diganti pesan umum. */
    protected String safeMsg(Exception e) {
        if (!(e instanceof ApiException) && e instanceof java.io.IOException) {
            return "Gagal konek. Cek koneksi internet lalu coba lagi.";
        }
        // Server sengaja membalas "not found" generik kalau tanda tangan request gagal (APP_KEY/sk tidak
        // cocok, jam HP meleset, atau APK sudah tidak sinkron dengan server) -> jangan tampilkan mentah.
        if (e instanceof ApiException && "not_found".equals(((ApiException) e).code)) {
            return "Tidak bisa terhubung (konfigurasi aplikasi tidak cocok, atau jam HP tidak sinkron). " +
                    "Cek tanggal/jam HP sudah otomatis, pastikan aplikasi versi terbaru, lalu coba lagi.";
        }
        String m = e.getMessage();
        return m == null ? "Terjadi kesalahan" : m;
    }

    protected void onError(Exception e) {
        if (e instanceof ApiException && ((ApiException) e).authLost()) {
            String dropped = Api.lastDropped;
            String who = dropped.isEmpty() ? "akun ini" : "@" + dropped;
            toast("Session " + who + " habis, login ulang pakai GitHub token.");
            goLogin();
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle("Gagal")
                .setMessage(safeMsg(e))
                .setPositiveButton("OK", null)
                .show();
    }

    protected void goLogin() {
        Intent i = new Intent(this, LoginActivity.class);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        startActivity(i);
        finish();
    }

    /** Dialog daftar pilihan dengan ikon vektor (pengganti emoji). Kembalikan builder biar bisa ditambah tombol. */
    protected AlertDialog.Builder iconMenu(String title, List<android.util.Pair<Integer, String>> entries,
                                            Consumer<Integer> onPick) {
        final int gap = (int) (14 * getResources().getDisplayMetrics().density);
        ArrayAdapter<android.util.Pair<Integer, String>> adapter =
                new ArrayAdapter<android.util.Pair<Integer, String>>(this, android.R.layout.simple_list_item_1, entries) {
                    @Override
                    public View getView(int position, View convertView, ViewGroup parent) {
                        TextView tv = (TextView) super.getView(position, convertView, parent);
                        android.util.Pair<Integer, String> e = getItem(position);
                        tv.setText(e.second);
                        android.graphics.drawable.Drawable d = ContextCompat.getDrawable(getContext(), e.first).mutate();
                        d.setTint(ContextCompat.getColor(getContext(), R.color.ink));
                        tv.setCompoundDrawablesRelativeWithIntrinsicBounds(d, null, null, null);
                        tv.setCompoundDrawablePadding(gap);
                        return tv;
                    }
                };
        AlertDialog.Builder b = new AlertDialog.Builder(this).setAdapter(adapter, (d, w) -> onPick.accept(w));
        if (title != null) b.setTitle(title);
        return b;
    }

    protected void confirm(String title, String msg, String yes, Runnable onYes) {
        new AlertDialog.Builder(this)
                .setTitle(title).setMessage(msg)
                .setPositiveButton(yes, (d, w) -> onYes.run())
                .setNegativeButton("Batal", null)
                .show();
    }

    /**
     * Alur "bersihkan riwayat" yang dipakai halaman Riwayat dan Laporan. Yang dibersihkan riwayat
     * di server milik akun ini (laporan ikut kosong, karena dihitung dari riwayat); file di GitHub
     * tidak disentuh. [repo] kosong = semua repo. [onDone] dipanggil setelah berhasil.
     */
    protected void clearHistoryFlow(String repo, Runnable onDone) {
        final String scope = repo.isEmpty() ? "semua repo" : repo;
        iconMenu("Bersihkan riwayat", java.util.Arrays.asList(
                        new android.util.Pair<>(R.drawable.ic_trash, "Hapus semua riwayat"),
                        new android.util.Pair<>(R.drawable.ic_history, "Hapus yang lebih dari 7 hari"),
                        new android.util.Pair<>(R.drawable.ic_history, "Hapus yang lebih dari 30 hari"),
                        new android.util.Pair<>(R.drawable.ic_backup, "Buang file backup saja")),
                w -> {
                    ClearPlan plan;
                    switch (w) {
                        case 0:
                            plan = new ClearPlan("all", 0, "Hapus semua riwayat?",
                                    "Semua catatan aktivitas (" + scope + ") beserta file backup-nya dihapus permanen. " +
                                            "Laporan ikut kosong. File di GitHub tidak berubah. Backup yang sudah dihapus tidak bisa dipulihkan lagi.");
                            break;
                        case 1:
                            plan = new ClearPlan("older", 7, "Hapus riwayat lama?",
                                    "Catatan aktivitas (" + scope + ") yang lebih dari 7 hari beserta backup-nya dihapus permanen.");
                            break;
                        case 2:
                            plan = new ClearPlan("older", 30, "Hapus riwayat lama?",
                                    "Catatan aktivitas (" + scope + ") yang lebih dari 30 hari beserta backup-nya dihapus permanen.");
                            break;
                        default:
                            plan = new ClearPlan("backups", 0, "Buang file backup?",
                                    "Isi file lama yang di-backup (" + scope + ") dihapus supaya hemat tempat. " +
                                            "Catatan di Riwayat tetap ada, tapi file-nya tidak bisa dipulihkan lagi.");
                            break;
                    }
                    confirm(plan.title, plan.msg, "Hapus", () ->
                            task(() -> Api.clearHistory(plan.scope, plan.days, repo), r -> {
                                if (r.removed == 0 && r.backupsRemoved == 0) {
                                    toast("Tidak ada yang perlu dibersihkan");
                                } else {
                                    StringBuilder sb = new StringBuilder("Dibersihkan:");
                                    if (r.removed > 0) sb.append(" ").append(r.removed).append(" catatan");
                                    if (r.backupsRemoved > 0) sb.append(" ").append(r.backupsRemoved).append(" backup");
                                    if (r.freedBytes > 0) sb.append(" (").append(Fmt.size(r.freedBytes)).append(")");
                                    toast(sb.toString());
                                }
                                onDone.run();
                            }));
                }).show();
    }

    protected void askText(String title, String hint, Consumer<String> onOk) {
        askText(title, hint, "", null, onOk);
    }

    protected void askText(String title, String hint, String initial, Consumer<String> onOk) {
        askText(title, hint, initial, null, onOk);
    }

    protected void askText(String title, String hint, String initial, String message, Consumer<String> onOk) {
        final EditText et = new EditText(this);
        et.setHint(hint);
        et.setText(initial);
        et.setSingleLine();
        et.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        int pad = (int) (20 * getResources().getDisplayMetrics().density);
        FrameLayout box = new FrameLayout(this);
        box.setPadding(pad, pad / 2, pad, 0);
        box.addView(et);
        AlertDialog.Builder b = new AlertDialog.Builder(this).setTitle(title);
        if (message != null) b.setMessage(message);
        b.setView(box)
                .setPositiveButton("OK", (d, w) -> onOk.accept(et.getText().toString().trim()))
                .setNegativeButton("Batal", null)
                .show();
    }

    protected ProgressUi progressDialog(String title, String first, Runnable onBackground) {
        TextView tv = new TextView(this);
        int pad = (int) (24 * getResources().getDisplayMetrics().density);
        tv.setPadding(pad, pad / 2, pad, 0);
        tv.setText(first);
        AlertDialog.Builder b = new AlertDialog.Builder(this).setTitle(title).setView(tv).setCancelable(false);
        if (onBackground != null) b.setNeutralButton("Latar belakang", (d, w) -> onBackground.run());
        AlertDialog dlg = b.create();
        dlg.show();
        return new ProgressUi(this, tv, dlg);
    }

    /** Diisi activity yang punya konteks repo (BrowseActivity) supaya dialog proses dapat tombol "Latar belakang". */
    protected android.util.Pair<String, String> bgRepo() {
        return null;
    }

    /** Kalau diisi sebelum runJob(), hasil zip job disimpan ke folder Download saat jalan di latar belakang. */
    protected String bgSaveName = null;

    protected String jobText(Job j) {
        StringBuilder sb = new StringBuilder();
        if (j.total > 0) sb.append(j.done).append('/').append(j.total).append('\n');
        if (!j.current.isEmpty()) sb.append(j.current);
        if (sb.length() == 0) sb.append("Memproses...");
        return sb.toString();
    }

    /**
     * Polling job di server sampai selesai. [onFinished] jalan di UI thread.
     * Dialog punya tombol "Latar belakang": polling dilanjut JobService (notifikasi progress).
     */
    protected void runJob(String jobId, String title, Consumer<Job> onFinished) {
        android.util.Pair<String, String> repo = bgRepo();
        final String saveName = bgSaveName;
        bgSaveName = null;
        AtomicBoolean detached = new AtomicBoolean(false);
        final android.util.Pair<String, String> fRepo = repo;
        Runnable toBg = repo == null ? null : () -> {
            try {
                JobService.track(this, fRepo.first, fRepo.second, jobId, title, saveName);
                detached.set(true);
                toast("Lanjut di latar belakang. Pantau lewat notifikasi.");
            } catch (Exception e) {
                toast("Gagal pindah ke latar belakang");
            }
        };
        ProgressUi p = progressDialog(title, "Memulai...", toBg);
        POOL.execute(() -> {
            int errs = 0;
            while (true) {
                if (detached.get()) return;
                try {
                    Job j = Api.job(jobId);
                    errs = 0;
                    if (detached.get()) return;
                    if ("running".equals(j.status)) {
                        p.set(jobText(j));
                    } else {
                        p.dismiss();
                        runOnUiThread(() -> {
                            if (!isFinishing() && !isDestroyed()) onFinished.accept(j);
                        });
                        return;
                    }
                } catch (Exception e) {
                    if (detached.get()) return;
                    errs++;
                    boolean lost = e instanceof ApiException
                            && (((ApiException) e).authLost() || ((ApiException) e).status == 404);
                    if (lost || errs >= 5) {
                        p.dismiss();
                        runOnUiThread(() -> {
                            if (!isFinishing() && !isDestroyed()) onError(e);
                        });
                        return;
                    }
                }
                try {
                    Thread.sleep(800);
                } catch (InterruptedException ie) {
                    return;
                }
            }
        });
    }

    /** Tampilkan ringkasan job (sukses + daftar yang gagal) atau error-nya. */
    protected void showJobSummary(Job j) {
        showJobSummary(j, "Selesai");
    }

    protected void showJobSummary(Job j, String title) {
        if ("error".equals(j.status)) {
            new AlertDialog.Builder(this).setTitle("Gagal")
                    .setMessage(j.error == null ? "Proses gagal" : j.error)
                    .setPositiveButton("OK", null).show();
            return;
        }
        StringBuilder sb = new StringBuilder(j.message.isEmpty() ? "Selesai" : j.message);
        if (j.failedCount > 0) {
            sb.append("\n\nGagal ").append(j.failedCount).append(":\n• ");
            int n = Math.min(8, j.failed.size());
            for (int i = 0; i < n; i++) {
                if (i > 0) sb.append("\n• ");
                sb.append(j.failed.get(i));
            }
        }
        new AlertDialog.Builder(this).setTitle(title).setMessage(sb.toString())
                .setPositiveButton("OK", null).show();
    }
}

/** Satu pilihan di menu "Bersihkan riwayat". */
class ClearPlan {
    final String scope;
    final int days;
    final String title;
    final String msg;

    ClearPlan(String scope, int days, String title, String msg) {
        this.scope = scope;
        this.days = days;
        this.title = title;
        this.msg = msg;
    }
}
