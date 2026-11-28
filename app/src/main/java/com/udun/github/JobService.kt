package com.udun.github

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Environment
import android.os.IBinder
import android.os.PowerManager
import android.provider.MediaStore
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/**
 * Foreground service: jalanin proses panjang (upload/deploy zip, pantau job hapus/pindah folder,
 * kumpulin + simpan zip repo) tanpa harus nunggu di layar. Progress tampil di notifikasi,
 * hasil akhirnya juga lewat notifikasi. Proses sebenarnya jalan di SERVER, jadi walau HP
 * mati/aplikasi ditutup, job yang sudah terkirim ke server tetap lanjut sampai selesai.
 */
class JobService : Service() {

    companion object {
        private const val CH_PROGRESS = "job_progress"
        private const val CH_DONE = "job_done"
        private const val ONGOING_ID = 4301
        private const val A_ZIP = "com.udun.github.JOB_ZIP"
        private const val A_TRACK = "com.udun.github.JOB_TRACK"
        private const val MAX_POLL_ERRORS = 40

        // satu antrean: server cuma izinin 1 job aktif per session
        private val worker = Executors.newSingleThreadExecutor()
        private val pending = AtomicInteger(0)
        private val doneSeq = AtomicInteger(4400)
        private val summaries = StringBuilder()

        @Volatile private var lastStartId = 0

        /** Teks progress terkini ("" = ga ada proses). Dibaca BrowseActivity buat strip status. */
        @Volatile var status: String = ""
            private set

        val busy: Boolean get() = pending.get() > 0

        /** Ringkasan proses yang baru selesai (sekali ambil), atau null. */
        @Synchronized
        fun takeSummary(): String? {
            if (summaries.isEmpty()) return null
            val t = summaries.toString().trim()
            summaries.setLength(0)
            return t
        }

        @Synchronized
        private fun addSummary(title: String, text: String) {
            summaries.append(title).append('\n').append(text).append("\n\n")
        }

        /** Upload zip dari [file] (cache app) lalu pantau job-nya. File dihapus setelah selesai. */
        fun startZip(
            ctx: Context, owner: String, name: String, mode: String, zipName: String,
            folder: String, message: String, skipBuild: Boolean, file: File,
        ) {
            val i = Intent(ctx, JobService::class.java).setAction(A_ZIP)
                .putExtra("owner", owner).putExtra("name", name).putExtra("mode", mode)
                .putExtra("zipName", zipName).putExtra("folder", folder)
                .putExtra("message", message).putExtra("skip", skipBuild)
                .putExtra("file", file.absolutePath)
            launch(ctx, i)
        }

        /** Lanjutin pantau job yang SUDAH jalan di server. [saveName] diisi kalau hasilnya zip yang mau disimpan ke Download. */
        fun track(ctx: Context, owner: String, name: String, jobId: String, title: String, saveName: String?) {
            val i = Intent(ctx, JobService::class.java).setAction(A_TRACK)
                .putExtra("owner", owner).putExtra("name", name)
                .putExtra("jobId", jobId).putExtra("title", title)
            if (saveName != null) i.putExtra("saveName", saveName)
            launch(ctx, i)
        }

        private fun launch(ctx: Context, i: Intent) {
            pending.incrementAndGet()
            try {
                ContextCompat.startForegroundService(ctx, i)
            } catch (e: Exception) {
                pending.decrementAndGet()
                throw e
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        Api.init(this)
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(
            NotificationChannel(CH_PROGRESS, "Proses berjalan", NotificationManager.IMPORTANCE_LOW)
        )
        nm.createNotificationChannel(
            NotificationChannel(CH_DONE, "Proses selesai", NotificationManager.IMPORTANCE_DEFAULT)
        )
        // sisa zip sementara yang ketinggalan (mis. app ke-kill) dibuang
        try {
            File(cacheDir, "pending-zip").listFiles()?.forEach {
                if (System.currentTimeMillis() - it.lastModified() > 24 * 3600 * 1000L) it.delete()
            }
        } catch (e: Exception) { /* abaikan */ }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        lastStartId = startId
        // Wajib langsung startForeground (batas 5 detik dari Android).
        val first = ongoing("", "", "Udun Github", "Memulai...", 0, 0)
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(ONGOING_ID, first, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            startForeground(ONGOING_ID, first)
        }

        val act = intent?.action
        when {
            intent != null && act == A_ZIP -> worker.execute { withWake { runZip(intent) } }
            intent != null && act == A_TRACK -> worker.execute { withWake { runTrack(intent) } }
            else -> {
                // restart tanpa tugas (mis. proses sebelumnya sudah mati) -> tutup diri
                if (pending.get() <= 0) {
                    status = ""
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf(startId)
                }
            }
        }
        return START_NOT_STICKY
    }

    /* ------------------------------- tugas ------------------------------- */

    private fun runZip(i: Intent) {
        val owner = i.getStringExtra("owner") ?: ""
        val name = i.getStringExtra("name") ?: ""
        val zipName = i.getStringExtra("zipName") ?: "upload.zip"
        val file = File(i.getStringExtra("file") ?: "")
        val mode = i.getStringExtra("mode") ?: "root"
        val title = if (mode == "commit") "Commit perubahan" else "Zip $zipName"
        try {
            report(owner, name, title, "Mengunggah ke server...", 0, 0)
            val jobId = Api.uploadZipFile(
                owner, name, mode, zipName,
                i.getStringExtra("folder") ?: "", i.getStringExtra("message") ?: "",
                i.getBooleanExtra("skip", false), file,
            )
            val j = poll(owner, name, title, jobId)
            finishJob(owner, name, title, j, null)
        } catch (e: Exception) {
            finishError(owner, name, title, e)
        } finally {
            file.delete()
            taskEnded()
        }
    }

    private fun runTrack(i: Intent) {
        val owner = i.getStringExtra("owner") ?: ""
        val name = i.getStringExtra("name") ?: ""
        val title = i.getStringExtra("title") ?: "Proses"
        val jobId = i.getStringExtra("jobId") ?: ""
        try {
            report(owner, name, title, "Memproses...", 0, 0)
            val j = poll(owner, name, title, jobId)
            finishJob(owner, name, title, j, i.getStringExtra("saveName"))
        } catch (e: Exception) {
            finishError(owner, name, title, e)
        } finally {
            taskEnded()
        }
    }

    /** Polling job di server sampai selesai. Toleran sinyal putus-nyambung (HP di saku). */
    private fun poll(owner: String, name: String, title: String, jobId: String): Job {
        var errs = 0
        while (true) {
            try {
                val j = Api.job(jobId)
                errs = 0
                if (j.status != "running") return j
                report(owner, name, title, j.current.ifEmpty { "Memproses..." }, j.done, j.total)
            } catch (e: ApiException) {
                if (e.authLost || e.status == 404 || ++errs >= MAX_POLL_ERRORS) throw e
            } catch (e: Exception) {
                if (++errs >= MAX_POLL_ERRORS) throw e
            }
            Thread.sleep(if (errs > 0) 2000L else 800L)
        }
    }

    private fun finishJob(owner: String, name: String, title: String, j: Job, saveName: String?) {
        if (j.status == "error") {
            var msg = j.error ?: "Proses gagal"
            if (j.errorCode == "rate_limited") msg += "\n\nTidak ada yang ter-commit. Jangan diulang terus-terusan, tunggu dulu."
            addSummary("$title gagal", msg)
            notifyDone(owner, name, "$title gagal", msg)
            return
        }
        val sb = StringBuilder()
        if (saveName != null && j.hasResult) {
            sb.append("Tersimpan di ").append(saveToDownloads(j.id, saveName))
            if (j.message.isNotBlank()) sb.append(" · ").append(j.message)
        } else {
            sb.append(j.message.ifEmpty { "Selesai" })
        }
        if (j.failedCount > 0) {
            sb.append("\n\nGagal ${j.failedCount}:\n• ").append(j.failed.take(3).joinToString("\n• "))
        }
        addSummary("$title selesai", sb.toString())
        notifyDone(owner, name, "$title selesai", sb.toString())
    }

    private fun finishError(owner: String, name: String, title: String, e: Exception) {
        val msg = when {
            e is ApiException && e.authLost -> "Session habis. Buka aplikasi dan login ulang. Proses yang sudah sampai ke server tetap jalan."
            e is ApiException && e.status == 404 -> "Info proses sudah hilang dari server (kemungkinan sudah selesai). Cek isi repo."
            else -> (e.message ?: "Terjadi kesalahan") + "\nCek isi repo, proses di server mungkin sudah selesai."
        }
        addSummary("$title gagal", msg)
        notifyDone(owner, name, "$title gagal", msg)
    }

    private fun taskEnded() {
        if (pending.decrementAndGet() <= 0) {
            status = ""
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf(lastStartId)
        }
    }

    /** Simpan hasil zip repo ke folder Download (Android 10+: MediaStore, di bawahnya: folder app). */
    private fun saveToDownloads(jobId: String, fileName: String): String {
        if (Build.VERSION.SDK_INT >= 29) {
            val cv = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                put(MediaStore.Downloads.MIME_TYPE, "application/zip")
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val uri = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv)
                ?: throw Exception("Ga bisa bikin file di folder Download")
            try {
                val out = contentResolver.openOutputStream(uri) ?: throw Exception("Ga bisa nulis ke folder Download")
                out.use { Api.jobResult(jobId, it) }
                cv.clear()
                cv.put(MediaStore.Downloads.IS_PENDING, 0)
                contentResolver.update(uri, cv, null, null)
            } catch (e: Exception) {
                try { contentResolver.delete(uri, null, null) } catch (x: Exception) { /* abaikan */ }
                throw e
            }
            return "Download/$fileName"
        }
        val dir = getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: filesDir
        dir.mkdirs()
        val f = File(dir, fileName)
        f.outputStream().use { Api.jobResult(jobId, it) }
        return f.absolutePath
    }

    /* ---------------------------- notifikasi ----------------------------- */

    private fun report(owner: String, name: String, title: String, text: String, done: Int, total: Int) {
        status = if (total > 0) "$title · $done/$total · $text" else "$title · $text"
        post(ONGOING_ID, ongoing(owner, name, title, text, done, total))
    }

    private fun openIntent(owner: String, name: String, req: Int): PendingIntent {
        val i = if (owner.isNotEmpty() && name.isNotEmpty()) {
            Intent(this, BrowseActivity::class.java).putExtra("owner", owner).putExtra("name", name)
        } else {
            Intent(this, LoginActivity::class.java)
        }
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        return PendingIntent.getActivity(
            this, req, i, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
    }

    private fun ongoing(owner: String, name: String, title: String, text: String, done: Int, total: Int): Notification {
        val b = NotificationCompat.Builder(this, CH_PROGRESS)
            .setSmallIcon(R.drawable.ic_stat_update)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(openIntent(owner, name, 1))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
        if (total > 0) b.setProgress(total, done.coerceAtMost(total), false) else b.setProgress(0, 0, true)
        return b.build()
    }

    private fun notifyDone(owner: String, name: String, title: String, text: String) {
        val id = doneSeq.incrementAndGet()
        val n = NotificationCompat.Builder(this, CH_DONE)
            .setSmallIcon(R.drawable.ic_stat_update)
            .setContentTitle(title)
            .setContentText(text.lineSequence().firstOrNull { it.isNotBlank() } ?: text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(openIntent(owner, name, id))
            .setAutoCancel(true)
            .build()
        post(id, n)
    }

    private fun post(id: Int, n: Notification) {
        try {
            NotificationManagerCompat.from(this).notify(id, n)
        } catch (e: SecurityException) { /* izin notifikasi ditolak: proses tetap jalan */ }
    }

    /** Tahan CPU supaya ga tidur pas layar mati selama tugas jalan (maks 30 menit per tugas). */
    private inline fun withWake(block: () -> Unit) {
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        val wl = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "udun:job")
        wl.setReferenceCounted(false)
        wl.acquire(30 * 60 * 1000L)
        try {
            block()
        } finally {
            if (wl.isHeld) wl.release()
        }
    }
}
