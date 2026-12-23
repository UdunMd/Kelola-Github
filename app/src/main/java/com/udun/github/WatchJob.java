package com.udun.github;

import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.Context;

/**
 * Pemantau Chat Global di latar belakang TANPA foreground service.
 *
 * Dulu pemantauan pakai foreground service (ChatWatchService) yang wajib punya notifikasi,
 * jadi "Kelola Github" selalu nempel di status bar dan tidak bisa dihapus — sesuai permintaan,
 * itu sekarang DIHAPUS TOTAL. Penggantinya: JobScheduler (standar Android, hemat baterai,
 * tanpa notifikasi apa pun). Tiap ~15 menit (batas minimum JobScheduler) job ini jalan
 * sebentar: ambil notifikasi pesan baru / @tag / balasan dari antrian server
 * (/api/chat/ping?peek=0) lalu tampilkan sebagai notifikasi Android (ChatNotifs).
 * Jadi notifikasi tetap jalan seperti biasa pas app ditutup, tapi tidak ada lagi
 * notifikasi yang nempel terus di notification bar.
 */
public class WatchJob extends JobService {

    private static final int JOB_PERIODIC = 4410;
    private static final int JOB_SOON = 4411;
    private static volatile Thread worker = null;

    /** Nyalakan pemantauan (aman dipanggil berulang: job lama ditimpa). */
    static void schedule(Context c) {
        try {
            JobScheduler js = (JobScheduler) c.getSystemService(Context.JOB_SCHEDULER_SERVICE);
            if (js == null) return;
            ComponentName cn = new ComponentName(c, WatchJob.class);
            // Rutin: tiap 15 menit (minimum JobScheduler), kapan pun app dibuka lagi ikut segar.
            js.schedule(new JobInfo.Builder(JOB_PERIODIC, cn)
                    .setPeriodic(15 * 60 * 1000L)
                    .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                    .setPersisted(true) // jalan lagi otomatis setelah HP restart
                    .build());
            // Segera: cek pertama beberapa detik setelah dijadwalkan (baru login / baru boot).
            js.schedule(new JobInfo.Builder(JOB_SOON, cn)
                    .setMinimumLatency(10_000L)
                    .setOverrideDeadline(2 * 60 * 1000L)
                    .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                    .build());
        } catch (Exception ignored) { /* OS menolak -> cek tetap jalan pas app dibuka */ }
    }

    @Override
    public boolean onStartJob(JobParameters params) {
        Api.init(this);
        if (!Api.loggedIn()) return false;              // belum login -> tidak ada yang dipantau
        if (BaseActivity.visible > 0) return false;     // app lagi dibuka -> halaman yang menangani
        if (worker != null) return false;               // run sebelumnya masih jalan
        final JobParameters p = params;
        worker = new Thread(() -> {
            try {
                ChatPing ping = Api.chatSync();         // peek=0: notif diambil dari antrian server
                if (BaseActivity.visible == 0) {
                    ChatNotifs.deliver(getApplicationContext(), ping.notifs);
                }
            } catch (Exception ignored) { /* jaringan lemah / session habis -> tunggu run berikutnya */ }
            worker = null;
            try {
                jobFinished(p, false);
            } catch (Exception ignored) { /* job sudah selesai dilepas sistem */ }
        }, "chat-watch-job");
        worker.start();
        return true; // kerja dilanjutkan di thread sendiri
    }

    @Override
    public boolean onStopJob(JobParameters params) {
        Thread t = worker;
        worker = null;
        if (t != null) t.interrupt();
        return false; // tidak perlu dijadwalkan ulang; run berikutnya maksimal 15 menit lagi
    }
}
