package com.udun.github;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.Environment;
import android.os.IBinder;
import android.os.PowerManager;
import android.provider.MediaStore;

import androidx.core.app.NotificationCompat;
import androidx.core.app.NotificationManagerCompat;
import androidx.core.content.ContextCompat;

import java.io.File;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Foreground service: jalanin proses panjang (upload/deploy zip, pantau job hapus/pindah folder,
 * kumpulin + simpan zip repo) tanpa harus nunggu di layar. Progress tampil di notifikasi,
 * hasil akhirnya juga lewat notifikasi. Proses sebenarnya jalan di SERVER, jadi walau HP
 * mati/aplikasi ditutup, job yang sudah terkirim ke server tetap lanjut sampai selesai.
 */
public class JobService extends Service {

    private static final String CH_PROGRESS = "job_progress";
    private static final String CH_DONE = "job_done";
    private static final int ONGOING_ID = 4301;
    private static final String A_ZIP = "com.udun.github.JOB_ZIP";
    private static final String A_TRACK = "com.udun.github.JOB_TRACK";
    private static final int MAX_POLL_ERRORS = 40;
    private static final int BUSY_RETRIES = 12;
    private static final long MAX_POLL_MS = 30 * 60 * 1000L;   // batas keras: berhenti polling setelah 30 menit
    private static final long STALL_MS = 6 * 60 * 1000L;       // progress ga bergerak 6 menit -> anggap macet

    // satu antrean: server cuma izinin 1 job aktif per session
    private static final ExecutorService worker = Executors.newSingleThreadExecutor();
    private static final AtomicInteger pending = new AtomicInteger(0);
    private static final AtomicInteger doneSeq = new AtomicInteger(4400);
    private static final StringBuilder summaries = new StringBuilder();

    private static volatile int lastStartId = 0;

    /** Teks progress terkini ("" = ga ada proses). Dibaca BrowseActivity buat strip status. */
    static volatile String status = "";

    static boolean busy() {
        return pending.get() > 0;
    }

    /** Ringkasan proses yang baru selesai (sekali ambil), atau null. */
    static synchronized String takeSummary() {
        if (summaries.length() == 0) return null;
        String t = summaries.toString().trim();
        summaries.setLength(0);
        return t;
    }

    private static synchronized void addSummary(String title, String text) {
        summaries.append(title).append('\n').append(text).append("\n\n");
    }

    /** Upload zip dari [file] (cache app) lalu pantau job-nya. File dihapus setelah selesai. */
    public static void startZip(Context ctx, String owner, String name, String mode, String zipName,
                               String folder, String message, boolean skipBuild, File file) {
        Intent i = new Intent(ctx, JobService.class).setAction(A_ZIP)
                .putExtra("owner", owner).putExtra("name", name).putExtra("mode", mode)
                .putExtra("zipName", zipName).putExtra("folder", folder)
                .putExtra("message", message).putExtra("skip", skipBuild)
                .putExtra("file", file.getAbsolutePath())
                .putExtra("account", Api.userLogin());
        launch(ctx, i);
    }

    /** Lanjutin pantau job yang SUDAH jalan di server. [saveName] diisi kalau hasilnya zip yang mau disimpan ke Download. */
    public static void track(Context ctx, String owner, String name, String jobId, String title, String saveName) {
        Intent i = new Intent(ctx, JobService.class).setAction(A_TRACK)
                .putExtra("owner", owner).putExtra("name", name)
                .putExtra("jobId", jobId).putExtra("title", title)
                .putExtra("account", Api.userLogin());
        if (saveName != null) i.putExtra("saveName", saveName);
        launch(ctx, i);
    }

    private static void launch(Context ctx, Intent i) {
        pending.incrementAndGet();
        try {
            ContextCompat.startForegroundService(ctx, i);
        } catch (Exception e) {
            pending.decrementAndGet();
            throw e;
        }
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        Api.init(this);
        NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm != null) {
            nm.createNotificationChannel(
                    new NotificationChannel(CH_PROGRESS, "Proses berjalan", NotificationManager.IMPORTANCE_LOW));
            nm.createNotificationChannel(
                    new NotificationChannel(CH_DONE, "Proses selesai", NotificationManager.IMPORTANCE_DEFAULT));
        }
        // sisa zip sementara yang ketinggalan (mis. app ke-kill) dibuang
        try {
            File dir = new File(getCacheDir(), "pending-zip");
            File[] files = dir.listFiles();
            if (files != null) {
                for (File f : files) {
                    if (System.currentTimeMillis() - f.lastModified() > 24 * 3600 * 1000L) f.delete();
                }
            }
        } catch (Exception ignored) { /* abaikan */ }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        lastStartId = startId;
        // Wajib langsung startForeground (batas 5 detik dari Android).
        Notification first = ongoing("", "", "Kelola Github", "Memulai...", 0, 0);
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(ONGOING_ID, first, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
        } else {
            startForeground(ONGOING_ID, first);
        }

        String act = intent == null ? null : intent.getAction();
        if (intent != null && A_ZIP.equals(act)) {
            final Intent fi = intent;
            worker.execute(() -> withWake(() -> forAccount(fi, () -> runZip(fi))));
        } else if (intent != null && A_TRACK.equals(act)) {
            final Intent fi = intent;
            worker.execute(() -> withWake(() -> forAccount(fi, () -> runTrack(fi))));
        } else {
            // restart tanpa tugas (mis. proses sebelumnya sudah mati) -> tutup diri
            if (pending.get() <= 0) {
                status = "";
                stopForeground(STOP_FOREGROUND_REMOVE);
                stopSelf(startId);
            }
        }
        return START_NOT_STICKY;
    }

    /* ------------------------------- tugas ------------------------------- */

    private volatile String jobAccount = "";

    private void forAccount(Intent i, Runnable block) {
        String acct = i.getStringExtra("account");
        if (acct == null) acct = "";
        jobAccount = acct;
        try {
            Api.asAccount(acct, () -> {
                block.run();
                return null;
            });
        } catch (Exception ignored) { }
    }

    private void runZip(Intent i) {
        String owner = i.getStringExtra("owner") == null ? "" : i.getStringExtra("owner");
        String name = i.getStringExtra("name") == null ? "" : i.getStringExtra("name");
        String zipName = i.getStringExtra("zipName") == null ? "upload.zip" : i.getStringExtra("zipName");
        String filePath = i.getStringExtra("file") == null ? "" : i.getStringExtra("file");
        String folder = i.getStringExtra("folder") == null ? "" : i.getStringExtra("folder");
        String message = i.getStringExtra("message") == null ? "" : i.getStringExtra("message");
        String mode = i.getStringExtra("mode") == null ? "root" : i.getStringExtra("mode");
        File file = new File(filePath);
        String title = "commit".equals(mode) ? "Commit perubahan" : "Zip " + zipName;
        try {
            report(owner, name, title, "Mengunggah...", 0, 0);
            // Sinyal putus-nyambung: ulangi sampai 4x kalau yang gagal murni koneksi.
            // Server sibuk (429 busy): server sendiri memutus upload lama yang mati, jadi cukup sabar
            // menunggu (maks ~2 menit) — jangan menyerah dalam 30 detik seperti sebelumnya.
            int netTry = 0;
            int busyTry = 0;
            String jobId;
            while (true) {
                try {
                    jobId = Api.uploadZipFile(owner, name, mode, zipName, folder, message,
                            i.getBooleanExtra("skip", false), file);
                    break;
                } catch (ApiException e) {
                    boolean isBusy = e.status == 429 && "busy".equals(e.code);
                    boolean isNet = "network".equals(e.code);
                    if (isBusy) {
                        if (++busyTry > BUSY_RETRIES) throw e;
                        long wait = Math.max(3, Math.min(e.retryAfterSec, 20)) * 1000L;
                        report(owner, name, title, "Upload sebelumnya masih diproses, menunggu (" + busyTry + "/" + BUSY_RETRIES + ")...", 0, 0);
                        Thread.sleep(wait);
                    } else if (isNet) {
                        if (++netTry > 4) throw e;
                        report(owner, name, title, "Koneksi terputus, mencoba lagi (" + netTry + "/4)...", 0, 0);
                        Thread.sleep(3000L * netTry);
                    } else {
                        throw e;
                    }
                }
            }
            Job j = poll(owner, name, title, jobId);
            finishJob(owner, name, title, j, null);
        } catch (Exception e) {
            finishError(owner, name, title, e);
        } finally {
            file.delete();
            taskEnded();
        }
    }

    private void runTrack(Intent i) {
        String owner = i.getStringExtra("owner") == null ? "" : i.getStringExtra("owner");
        String name = i.getStringExtra("name") == null ? "" : i.getStringExtra("name");
        String title = i.getStringExtra("title") == null ? "Proses" : i.getStringExtra("title");
        String jobId = i.getStringExtra("jobId") == null ? "" : i.getStringExtra("jobId");
        String saveName = i.getStringExtra("saveName");
        try {
            report(owner, name, title, "Memproses...", 0, 0);
            Job j = poll(owner, name, title, jobId);
            finishJob(owner, name, title, j, saveName);
        } catch (Exception e) {
            finishError(owner, name, title, e);
        } finally {
            taskEnded();
        }
    }

    /** Polling job di server sampai selesai. Toleran sinyal putus-nyambung (HP di saku). */
    private Job poll(String owner, String name, String title, String jobId) throws Exception {
        int errs = 0;
        long start = System.currentTimeMillis();
        long lastMove = start;
        String lastSig = "";
        while (true) {
            long now = System.currentTimeMillis();
            if (now - start > MAX_POLL_MS) {
                throw new ApiException(0, "timeout", "Proses terlalu lama, pemantauan dihentikan. Cek isi repo.");
            }
            if (now - lastMove > STALL_MS) {
                throw new ApiException(0, "stalled", "Proses tidak bergerak lagi, pemantauan dihentikan. Cek isi repo lalu coba lagi.");
            }
            try {
                Job j = Api.job(jobId);
                errs = 0;
                if (!"running".equals(j.status)) return j;
                String sig = j.done + "/" + j.total + "/" + j.current;
                if (!sig.equals(lastSig)) {
                    lastSig = sig;
                    lastMove = now;
                }
                report(owner, name, title, j.current.isEmpty() ? "Memproses..." : j.current, j.done, j.total);
            } catch (ApiException e) {
                if (e.status == 429) {
                    // dibatasi server (bukan job gagal): pelan-pelan, tunggu lalu lanjut polling
                    Thread.sleep(Math.max(2, Math.min(e.retryAfterSec, 15)) * 1000L);
                    continue;
                }
                if (e.authLost() || e.status == 404 || ++errs >= MAX_POLL_ERRORS) throw e;
            } catch (Exception e) {
                if (++errs >= MAX_POLL_ERRORS) throw e;
            }
            Thread.sleep(errs > 0 ? 2000L : 800L);
        }
    }

    private void finishJob(String owner, String name, String title, Job j, String saveName) throws Exception {
        if ("error".equals(j.status)) {
            String msg = j.error == null ? "Proses gagal" : j.error;
            if ("rate_limited".equals(j.errorCode)) {
                msg += "\n\nTidak ada yang ter-commit. Jangan diulang terus-terusan, tunggu dulu.";
            }
            addSummary(title + " gagal", msg);
            notifyDone(owner, name, title + " gagal", msg);
            return;
        }
        StringBuilder sb = new StringBuilder();
        if (saveName != null && j.hasResult) {
            sb.append("Tersimpan di ").append(saveToDownloads(j.id, saveName));
            if (!j.message.trim().isEmpty()) sb.append(" · ").append(j.message);
        } else {
            sb.append(j.message.isEmpty() ? "Selesai" : j.message);
        }
        if (j.failedCount > 0) {
            sb.append("\n\nGagal ").append(j.failedCount).append(":\n• ");
            int n = Math.min(3, j.failed.size());
            for (int i = 0; i < n; i++) {
                if (i > 0) sb.append("\n• ");
                sb.append(j.failed.get(i));
            }
        }
        addSummary(title + " selesai", sb.toString());
        notifyDone(owner, name, title + " selesai", sb.toString());
    }

    private void finishError(String owner, String name, String title, Exception e) {
        String msg;
        if (e instanceof ApiException && ((ApiException) e).authLost()) {
            msg = "Session habis. Buka aplikasi dan login ulang. Proses yang sudah terkirim tetap jalan.";
        } else if (e instanceof ApiException && "job_gone".equals(((ApiException) e).code)) {
            msg = "Info proses sudah hilang (restart atau sudah kedaluwarsa). Cek isi repo.";
        } else if (e instanceof ApiException && "github_not_found".equals(((ApiException) e).code)) {
            msg = e.getMessage() != null ? e.getMessage() : "Repo/path tidak ditemukan di GitHub.";
        } else if (e instanceof ApiException && "not_found".equals(((ApiException) e).code)) {
            msg = "Versi lawas (endpoint tidak ditemukan). Update aplikasi dulu.";
        } else if (e instanceof ApiException && "github_workflow_scope".equals(((ApiException) e).code)) {
            msg = e.getMessage() != null ? e.getMessage() : "Token GitHub belum punya izin Workflow.";
        } else if (e instanceof ApiException && "busy".equals(((ApiException) e).code)) {
            msg = "Upload sebelumnya masih diproses (mungkin yang pertama sudah masuk). Tunggu sebentar, cek isi repo, baru coba lagi.";
        } else if (e instanceof ApiException && "clock_skew".equals(((ApiException) e).code)) {
            msg = "Jam HP tidak sinkron. Aktifkan waktu otomatis lalu coba lagi.";
        } else {
            msg = (e.getMessage() != null ? e.getMessage() : "Terjadi kesalahan") + "\nCek isi repo, proses mungkin sudah selesai.";
        }
        addSummary(title + " gagal", msg);
        notifyDone(owner, name, title + " gagal", msg);
    }

    private void taskEnded() {
        if (pending.decrementAndGet() <= 0) {
            status = "";
            stopForeground(STOP_FOREGROUND_REMOVE);
            stopSelf(lastStartId);
        }
    }

    /** Simpan hasil zip repo ke folder Download (Android 10+: MediaStore, di bawahnya: folder app). */
    private String saveToDownloads(String jobId, String fileName) throws Exception {
        if (Build.VERSION.SDK_INT >= 29) {
            ContentValues cv = new ContentValues();
            cv.put(MediaStore.Downloads.DISPLAY_NAME, fileName);
            cv.put(MediaStore.Downloads.MIME_TYPE, "application/zip");
            cv.put(MediaStore.Downloads.IS_PENDING, 1);
            android.net.Uri uri = getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv);
            if (uri == null) throw new Exception("Ga bisa bikin file di folder Download");
            try {
                OutputStream out = getContentResolver().openOutputStream(uri);
                if (out == null) throw new Exception("Ga bisa nulis ke folder Download");
                try (OutputStream o = out) {
                    Api.jobResult(jobId, o);
                }
                cv.clear();
                cv.put(MediaStore.Downloads.IS_PENDING, 0);
                getContentResolver().update(uri, cv, null, null);
            } catch (Exception e) {
                try {
                    getContentResolver().delete(uri, null, null);
                } catch (Exception ignored) { /* abaikan */ }
                throw e;
            }
            return "Download/" + fileName;
        }
        File dir = getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS);
        if (dir == null) dir = getFilesDir();
        dir.mkdirs();
        File f = new File(dir, fileName);
        try (OutputStream o = new java.io.FileOutputStream(f)) {
            Api.jobResult(jobId, o);
        }
        return f.getAbsolutePath();
    }

    /* ---------------------------- notifikasi ----------------------------- */

    private void report(String owner, String name, String title, String text, int done, int total) {
        status = total > 0 ? title + " · " + done + "/" + total + " · " + text : title + " · " + text;
        post(ONGOING_ID, ongoing(owner, name, title, text, done, total));
    }

    private PendingIntent openIntent(String owner, String name, int req) {
        Intent i;
        if (!owner.isEmpty() && !name.isEmpty()) {
            i = new Intent(this, BrowseActivity.class).putExtra("owner", owner).putExtra("name", name)
                    .putExtra("account", jobAccount);
        } else {
            i = new Intent(this, LoginActivity.class);
        }
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        return PendingIntent.getActivity(
                this, req, i, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    private Notification ongoing(String owner, String name, String title, String text, int done, int total) {
        NotificationCompat.Builder b = new NotificationCompat.Builder(this, CH_PROGRESS)
                .setSmallIcon(R.drawable.ic_stat_update)
                .setContentTitle(title)
                .setContentText(text)
                .setContentIntent(openIntent(owner, name, 1))
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setCategory(NotificationCompat.CATEGORY_PROGRESS)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE);
        if (total > 0) b.setProgress(total, Math.min(done, total), false);
        else b.setProgress(0, 0, true);
        return b.build();
    }

    private void notifyDone(String owner, String name, String title, String text) {
        int id = doneSeq.incrementAndGet();
        String firstLine = null;
        for (String line : text.split("\n")) {
            if (line != null && !line.trim().isEmpty()) {
                firstLine = line;
                break;
            }
        }
        if (firstLine == null) firstLine = text;
        Notification n = new NotificationCompat.Builder(this, CH_DONE)
                .setSmallIcon(R.drawable.ic_stat_update)
                .setContentTitle(title)
                .setContentText(firstLine)
                .setStyle(new NotificationCompat.BigTextStyle().bigText(text))
                .setContentIntent(openIntent(owner, name, id))
                .setAutoCancel(true)
                .build();
        post(id, n);
    }

    private void post(int id, Notification n) {
        try {
            NotificationManagerCompat.from(this).notify(id, n);
        } catch (SecurityException ignored) { /* izin notifikasi ditolak: proses tetap jalan */ }
    }

    /** Tahan CPU supaya ga tidur pas layar mati selama tugas jalan (maks 30 menit per tugas). */
    private void withWake(Runnable block) {
        PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
        PowerManager.WakeLock wl = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "udun:job");
        wl.setReferenceCounted(false);
        wl.acquire(30 * 60 * 1000L);
        try {
            block.run();
        } finally {
            if (wl.isHeld()) wl.release();
        }
    }
}
