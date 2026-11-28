package com.udun.github

import android.Manifest
import android.app.Activity
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.app.Dialog
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.Button
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.FileProvider
import androidx.core.content.pm.PackageInfoCompat
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.lang.ref.WeakReference

/**
 * Cek update aplikasi lewat GET /api/app-version di server.
 * Kalau versionCode di server > versionCode yang terpasang -> tampil dialog + notifikasi.
 */
object Updater {
    const val RC_NOTIF = 777
    private const val CHANNEL = "app_update"
    private const val NOTIF_ID = 4201
    private const val RETRY_MS = 60_000L

    private val main = Handler(Looper.getMainLooper())
    private var checking = false
    private var done = false
    private var lastTry = 0L
    private var latest: AppUpdate? = null
    private var pending: AppUpdate? = null // belum sempat tampil dialognya
    private var notified = false
    private var current: WeakReference<BaseActivity>? = null

    private var cancelled = false
    private var readyApk: File? = null
    private var awaitingPermission = false

    fun attach(a: BaseActivity) {
        current = WeakReference(a)
        // balik dari layar izin "install aplikasi tak dikenal" -> lanjut install
        if (awaitingPermission && a.packageManager.canRequestPackageInstalls()) {
            awaitingPermission = false
            install(a)
            return
        }
        check(a)
        showPending(a)
    }

    fun detach(a: BaseActivity) {
        if (current?.get() === a) current = null
    }

    private fun installedCode(ctx: Context): Long = try {
        PackageInfoCompat.getLongVersionCode(ctx.packageManager.getPackageInfo(ctx.packageName, 0))
    } catch (e: Exception) { 0L }

    private fun installedName(ctx: Context): String = try {
        ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName ?: ""
    } catch (e: Exception) { "" }

    private fun check(ctx: Context) {
        if (done || checking || !Api.serverConfigured || Api.server.isEmpty()) return
        val now = System.currentTimeMillis()
        if (now - lastTry < RETRY_MS) return
        lastTry = now
        checking = true
        val app = ctx.applicationContext
        BaseActivity.pool.execute {
            try {
                val u = Api.appVersion()
                done = true
                if (u.code > installedCode(app)) {
                    latest = u
                    pending = u
                    main.post { current?.get()?.let { showPending(it) } }
                }
            } catch (e: Exception) {
                // diam aja: gagal cek update ga boleh ganggu pemakaian aplikasi
            } finally {
                checking = false
            }
        }
    }

    /* ------------------------- popup custom (kartu manga) ------------------------- */

    private class Card(val dialog: Dialog, val root: View) {
        val tag: TextView = root.findViewById(R.id.dlgTag)
        val title: TextView = root.findViewById(R.id.dlgTitle)
        val sub: TextView = root.findViewById(R.id.dlgSub)
        val bodyScroll: ScrollView = root.findViewById(R.id.dlgBodyScroll)
        val body: TextView = root.findViewById(R.id.dlgBody)
        val progressBox: View = root.findViewById(R.id.dlgProgressBox)
        val progressText: TextView = root.findViewById(R.id.dlgProgressText)
        val bar: ProgressBar = root.findViewById(R.id.dlgBar)
        val primary: Button = root.findViewById(R.id.dlgPrimary)
        val secondary: Button = root.findViewById(R.id.dlgSecondary)

        fun button(b: Button, text: String?, onClick: () -> Unit) {
            if (text == null) { b.visibility = View.GONE; return }
            b.visibility = View.VISIBLE
            b.text = text
            b.setOnClickListener { onClick() }
        }
    }

    private fun card(
        a: Activity, tag: String, title: String, sub: String, body: String,
        primary: String?, onPrimary: () -> Unit = {},
        secondary: String? = null, onSecondary: () -> Unit = {},
        cancelable: Boolean = true,
    ): Card {
        val d = Dialog(a, R.style.Manga_CardDialog)
        d.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val root = LayoutInflater.from(d.context).inflate(R.layout.dialog_update, null, false)
        d.setContentView(root)
        d.setCancelable(cancelable)
        d.setCanceledOnTouchOutside(false)
        d.window?.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        val c = Card(d, root)
        c.tag.text = tag
        c.title.text = title
        c.sub.text = sub
        c.sub.visibility = if (sub.isBlank()) View.GONE else View.VISIBLE
        if (body.isBlank()) c.bodyScroll.visibility = View.GONE else {
            c.body.text = body
            // batasi tinggi catatan rilis biar tombol selalu kelihatan
            c.bodyScroll.layoutParams = c.bodyScroll.layoutParams.apply {
                if (body.length > 220) height = dp(a, 200)
            }
        }
        c.button(c.primary, primary) { d.dismiss(); onPrimary() }
        c.button(c.secondary, secondary) { d.dismiss(); onSecondary() }
        d.show()
        return c
    }

    private fun showPending(a: BaseActivity) {
        val u = pending ?: return
        if (a.isFinishing || a.isDestroyed) return
        pending = null

        notifyBar(a, u)

        val notes = u.notes.trim()
        val sub = "Kamu pakai v${installedName(a)}  →  v${u.name}"
        val title = if (u.force) "Update wajib" else "Versi baru siap!"
        val body = notes.ifBlank { "Perbaikan dan peningkatan aplikasi." }
        if (u.url.isNotBlank()) {
            card(
                a, if (u.force) "WAJIB" else "UPDATE", title, sub, body,
                primary = "UPDATE SEKARANG",
                onPrimary = {
                    download(a, u)
                    if (u.force) pending = u // balik ke app tanpa update -> popup muncul lagi
                },
                secondary = if (u.force) null else "NANTI",
                cancelable = !u.force,
            )
        } else {
            card(
                a, if (u.force) "WAJIB" else "UPDATE", title, sub, body,
                primary = "OK", onPrimary = { if (u.force) pending = u },
                cancelable = !u.force,
            )
        }
    }

    private fun openUrl(ctx: Context, url: String) {
        try {
            ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: Exception) { /* ga ada browser */ }
    }

    /** Notifikasi di status bar. Di Android 13+ minta izin dulu (sekali). */
    private fun notifyBar(a: BaseActivity, u: AppUpdate) {
        if (notified) return
        notified = true
        if (Build.VERSION.SDK_INT >= 33 &&
            a.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            a.requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), RC_NOTIF)
            return
        }
        postNotification(a)
    }

    /** Dipanggil BaseActivity setelah user jawab dialog izin notifikasi. */
    fun onNotifPermission(ctx: Context, granted: Boolean) {
        if (granted) postNotification(ctx)
    }

    private fun postNotification(ctx: Context) {
        val u = latest ?: return
        val app = ctx.applicationContext
        val nm = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, "Update aplikasi", NotificationManager.IMPORTANCE_DEFAULT)
        )
        val intent = if (u.url.isNotBlank()) Intent(Intent.ACTION_VIEW, Uri.parse(u.url))
        else app.packageManager.getLaunchIntentForPackage(app.packageName) ?: return
        val pi = PendingIntent.getActivity(
            app, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val text = u.notes.lineSequence().firstOrNull { it.isNotBlank() }?.trim()
            ?: "Ketuk untuk download versi terbaru."
        val n = NotificationCompat.Builder(app, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_update)
            .setContentTitle("Udun Github v${u.name} tersedia")
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(
                if (u.notes.isBlank()) text else u.notes.trim()
            ))
            .setContentIntent(pi)
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .build()
        try {
            NotificationManagerCompat.from(app).notify(NOTIF_ID, n)
        } catch (e: SecurityException) { /* izin ditolak */ }
    }

    /* ------------------- download + install dari dalam app ------------------- */

    private fun dp(ctx: Context, v: Int) = (v * ctx.resources.displayMetrics.density).toInt()

    private fun download(a: BaseActivity, u: AppUpdate) {
        cancelled = false
        val dir = File(a.cacheDir, "updates").apply { mkdirs(); listFiles()?.forEach { it.delete() } }
        val file = File(dir, "udun-update.apk")

        val c = card(
            a, "DOWNLOAD", "Mengunduh v${u.name}", "Jangan tutup aplikasi sampai selesai", "",
            primary = null,
            secondary = "BATAL", onSecondary = { cancelled = true },
            cancelable = false,
        )
        // dismiss otomatis dari tombol batal sudah ditangani card(); progress ditampilkan di bawah
        c.progressBox.visibility = View.VISIBLE
        c.bar.progressTintList = android.content.res.ColorStateList.valueOf(a.getColor(R.color.accent))
        c.bar.indeterminateTintList = android.content.res.ColorStateList.valueOf(a.getColor(R.color.ink))
        val dlg = c.dialog
        val tv = c.progressText
        val bar = c.bar

        BaseActivity.pool.execute {
            try {
                val isApk = fetchApk(u.url, file) { done, total ->
                    a.runOnUiThread {
                        if (total > 0) {
                            bar.isIndeterminate = false
                            bar.progress = (done * 100 / total).toInt()
                            tv.text = "${mb(done)} / ${mb(total)} MB"
                        } else {
                            tv.text = "${mb(done)} MB"
                        }
                    }
                }
                a.runOnUiThread {
                    if (dlg.isShowing) dlg.dismiss()
                    if (cancelled) { file.delete(); return@runOnUiThread }
                    if (!isApk) { openUrl(a, u.url); return@runOnUiThread } // link bukan file apk langsung
                    val info = a.packageManager.getPackageArchiveInfo(file.absolutePath, 0)
                    if (info == null || info.packageName != a.packageName) {
                        file.delete()
                        fail(a, u, "File yang diunduh bukan APK Udun Github yang valid.")
                        return@runOnUiThread
                    }
                    readyApk = file
                    install(a)
                }
            } catch (e: Exception) {
                file.delete()
                a.runOnUiThread {
                    if (dlg.isShowing) dlg.dismiss()
                    if (!cancelled) fail(a, u, if (e is java.io.IOException) "Gagal mengunduh update. Cek koneksi internet lalu coba lagi." else (e.message ?: "Gagal mengunduh update."))
                }
            }
        }
    }

    private fun mb(n: Long) = String.format("%.1f", n / 1048576.0)

    private fun fail(a: Activity, u: AppUpdate, msg: String) {
        if (a.isFinishing || a.isDestroyed) return
        card(
            a, "GAGAL", "Gagal download update", "", msg,
            primary = "BUKA DI BROWSER", onPrimary = { openUrl(a, u.url) },
            secondary = "TUTUP",
        )
    }

    /** true = file APK tersimpan; false = link ternyata halaman web (bukan APK langsung). */
    private fun fetchApk(start: String, out: File, onProgress: (Long, Long) -> Unit): Boolean {
        var url = start
        for (i in 0..6) {
            val c = URL(url).openConnection() as HttpURLConnection
            c.instanceFollowRedirects = false
            c.connectTimeout = 15_000
            c.readTimeout = 30_000
            try {
                val code = c.responseCode
                if (code in intArrayOf(301, 302, 303, 307, 308)) {
                    val loc = c.getHeaderField("Location") ?: throw Exception("Redirect tanpa tujuan")
                    url = URL(URL(url), loc).toString()
                    continue
                }
                if (code !in 200..299) throw Exception("Server balas HTTP $code")
                if ((c.contentType ?: "").contains("html", ignoreCase = true)) return false
                val total = c.contentLengthLong
                var done = 0L
                var lastUi = 0L
                c.inputStream.use { ins ->
                    out.outputStream().use { os ->
                        val buf = ByteArray(32 * 1024)
                        while (true) {
                            if (cancelled) return true
                            val n = ins.read(buf)
                            if (n < 0) break
                            os.write(buf, 0, n)
                            done += n
                            val now = System.currentTimeMillis()
                            if (now - lastUi > 150) { lastUi = now; onProgress(done, total) }
                        }
                    }
                }
                onProgress(done, total)
                if (done == 0L) throw Exception("File kosong")
                if (total > 0 && done < total) throw Exception("Download terputus")
                return true
            } finally {
                c.disconnect()
            }
        }
        throw Exception("Terlalu banyak redirect")
    }

    private fun install(a: Activity) {
        val f = readyApk ?: return
        if (!a.packageManager.canRequestPackageInstalls()) {
            card(
                a, "IZIN", "Izin install dibutuhkan", "",
                "Aktifkan \"Izinkan dari sumber ini\" untuk Udun Github, lalu balik ke app. Install akan lanjut otomatis.",
                primary = "BUKA PENGATURAN",
                onPrimary = {
                    awaitingPermission = true
                    a.startActivity(
                        Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${a.packageName}"))
                    )
                },
                secondary = "BATAL",
            )
            return
        }
        try {
            val uri = FileProvider.getUriForFile(a, "${a.packageName}.fileprovider", f)
            a.startActivity(
                Intent(Intent.ACTION_VIEW)
                    .setDataAndType(uri, "application/vnd.android.package-archive")
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        } catch (e: Exception) {
            card(a, "GAGAL", "Gagal membuka installer", "", e.message ?: e.toString(), primary = "OK")
        }
    }
}
