package com.udun.github

import android.content.Intent
import android.os.Bundle
import android.text.InputType
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.EditText
import androidx.core.content.ContextCompat
import android.widget.TextView
import android.view.Window
import android.widget.Toast
import androidx.appcompat.app.AppCompatDelegate
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

class ProgressUi(private val activity: BaseActivity, private val tv: TextView, private val dlg: AlertDialog) {
    fun set(text: String) = activity.runOnUiThread { tv.text = text }
    fun dismiss() = activity.runOnUiThread { if (dlg.isShowing) dlg.dismiss() }
}

abstract class BaseActivity : AppCompatActivity() {

    companion object {
        val pool: ExecutorService = Executors.newCachedThreadPool()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        // Tema manga selalu terang & tanpa ActionBar, apa pun setelan dark mode / force dark HP.
        AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_NO)
        supportRequestWindowFeature(Window.FEATURE_NO_TITLE)
        super.onCreate(savedInstanceState)
        supportActionBar?.hide()
        Api.init(this)
    }

    override fun onResume() {
        super.onResume()
        Updater.attach(this)
    }

    override fun onPause() {
        Updater.detach(this)
        super.onPause()
    }

    override fun onRequestPermissionsResult(
        requestCode: Int, permissions: Array<out String>, grantResults: IntArray,
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == Updater.RC_NOTIF) {
            Updater.onNotifPermission(this, grantResults.firstOrNull() == android.content.pm.PackageManager.PERMISSION_GRANTED)
        }
    }

    protected fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()

    /** Tampil/sembunyi ProgressBar dengan id "progress" kalau layout-nya punya. */
    protected fun busy(on: Boolean) {
        findViewById<View>(R.id.progress)?.visibility = if (on) View.VISIBLE else View.GONE
    }

    /** Jalankan [work] di background, lalu [done] di UI thread. Error ditangani otomatis. */
    protected fun <T> task(showBusy: Boolean = true, onFail: () -> Unit = {}, work: () -> T, done: (T) -> Unit) {
        if (showBusy) busy(true)
        pool.execute {
            try {
                val r = work()
                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    if (showBusy) busy(false)
                    done(r)
                }
            } catch (e: Exception) {
                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    if (showBusy) busy(false)
                    onFail()
                    onError(e)
                }
            }
        }
    }

    /** Pesan error aman ditampilkan: error jaringan mentah (memuat host/alamat server) diganti pesan umum. */
    protected fun safeMsg(e: Exception): String =
        if (e !is ApiException && e is java.io.IOException)
            "Gagal konek ke server. Cek koneksi internet lalu coba lagi."
        else e.message ?: "Terjadi kesalahan"

    protected fun onError(e: Exception) {
        if (e is ApiException && e.authLost) {
            toast("Session habis, login ulang pakai GitHub token.")
            goLogin()
            return
        }
        AlertDialog.Builder(this)
            .setTitle("Gagal")
            .setMessage(safeMsg(e))
            .setPositiveButton("OK", null)
            .show()
    }

    protected fun goLogin() {
        val i = Intent(this, LoginActivity::class.java)
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        startActivity(i)
        finish()
    }

    /** Dialog daftar pilihan dengan ikon vektor (pengganti emoji). Kembalikan builder biar bisa ditambah tombol. */
    protected fun iconMenu(
        title: String?, entries: List<Pair<Int, String>>, onPick: (Int) -> Unit,
    ): AlertDialog.Builder {
        val gap = (14 * resources.displayMetrics.density).toInt()
        val adapter = object : ArrayAdapter<Pair<Int, String>>(this, android.R.layout.simple_list_item_1, entries) {
            override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
                val tv = super.getView(position, convertView, parent) as TextView
                val (icon, label) = getItem(position)!!
                tv.text = label
                val d = ContextCompat.getDrawable(context, icon)!!.mutate()
                d.setTint(ContextCompat.getColor(context, R.color.ink))
                tv.setCompoundDrawablesRelativeWithIntrinsicBounds(d, null, null, null)
                tv.compoundDrawablePadding = gap
                return tv
            }
        }
        val b = AlertDialog.Builder(this).setAdapter(adapter) { _, w -> onPick(w) }
        if (title != null) b.setTitle(title)
        return b
    }

    protected fun confirm(title: String, msg: String, yes: String = "Lanjut", onYes: () -> Unit) {
        AlertDialog.Builder(this)
            .setTitle(title).setMessage(msg)
            .setPositiveButton(yes) { _, _ -> onYes() }
            .setNegativeButton("Batal", null)
            .show()
    }

    protected fun askText(
        title: String, hint: String, initial: String = "", message: String? = null,
        onOk: (String) -> Unit,
    ) {
        val et = EditText(this)
        et.hint = hint
        et.setText(initial)
        et.setSingleLine()
        et.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        val pad = (20 * resources.displayMetrics.density).toInt()
        val box = android.widget.FrameLayout(this)
        box.setPadding(pad, pad / 2, pad, 0)
        box.addView(et)
        val b = AlertDialog.Builder(this).setTitle(title)
        if (message != null) b.setMessage(message)
        b.setView(box)
            .setPositiveButton("OK") { _, _ -> onOk(et.text.toString().trim()) }
            .setNegativeButton("Batal", null)
            .show()
    }

    protected fun progressDialog(title: String, first: String, onBackground: (() -> Unit)? = null): ProgressUi {
        val tv = TextView(this)
        val pad = (24 * resources.displayMetrics.density).toInt()
        tv.setPadding(pad, pad / 2, pad, 0)
        tv.text = first
        val b = AlertDialog.Builder(this).setTitle(title).setView(tv).setCancelable(false)
        if (onBackground != null) b.setNeutralButton("Latar belakang") { _, _ -> onBackground() }
        val dlg = b.create()
        dlg.show()
        return ProgressUi(this, tv, dlg)
    }

    /** Diisi activity yang punya konteks repo (BrowseActivity) supaya dialog proses dapat tombol "Latar belakang". */
    protected open val bgRepo: Pair<String, String>? get() = null

    /** Kalau diisi sebelum [runJob], hasil zip job disimpan ke folder Download saat jalan di latar belakang. */
    protected var bgSaveName: String? = null

    protected fun jobText(j: Job): String {
        val sb = StringBuilder()
        if (j.total > 0) sb.append("${j.done}/${j.total}\n")
        if (j.current.isNotEmpty()) sb.append(j.current)
        if (sb.isEmpty()) sb.append("Memproses...")
        return sb.toString()
    }

    /** Polling job di server sampai selesai. [onFinished] jalan di UI thread.
     *  Dialog punya tombol "Latar belakang": polling dilanjut JobService (notifikasi progress). */
    protected fun runJob(jobId: String, title: String, onFinished: (Job) -> Unit) {
        val repo = bgRepo
        val saveName = bgSaveName
        bgSaveName = null
        val detached = java.util.concurrent.atomic.AtomicBoolean(false)
        val toBg: (() -> Unit)? = if (repo == null) null else ({
            try {
                JobService.track(this, repo.first, repo.second, jobId, title, saveName)
                detached.set(true)
                toast("Lanjut di latar belakang. Pantau lewat notifikasi.")
            } catch (e: Exception) {
                toast("Gagal pindah ke latar belakang")
            }
        })
        val p = progressDialog(title, "Memulai...", toBg)
        pool.execute {
            var errs = 0
            while (true) {
                if (detached.get()) return@execute
                try {
                    val j = Api.job(jobId)
                    errs = 0
                    if (detached.get()) return@execute
                    if (j.status == "running") {
                        p.set(jobText(j))
                    } else {
                        p.dismiss()
                        runOnUiThread { if (!isFinishing && !isDestroyed) onFinished(j) }
                        return@execute
                    }
                } catch (e: Exception) {
                    if (detached.get()) return@execute
                    errs++
                    val lost = e is ApiException && (e.authLost || e.status == 404)
                    if (lost || errs >= 5) {
                        p.dismiss()
                        runOnUiThread { if (!isFinishing && !isDestroyed) onError(e) }
                        return@execute
                    }
                }
                Thread.sleep(800)
            }
        }
    }

    /** Tampilkan ringkasan job (sukses + daftar yang gagal) atau error-nya. */
    protected fun showJobSummary(j: Job, title: String = "Selesai") {
        if (j.status == "error") {
            AlertDialog.Builder(this).setTitle("Gagal").setMessage(j.error ?: "Proses gagal")
                .setPositiveButton("OK", null).show()
            return
        }
        val sb = StringBuilder(j.message.ifEmpty { "Selesai" })
        if (j.failedCount > 0) {
            sb.append("\n\nGagal ${j.failedCount}:\n• ").append(j.failed.take(8).joinToString("\n• "))
        }
        AlertDialog.Builder(this).setTitle(title).setMessage(sb.toString())
            .setPositiveButton("OK", null).show()
    }
}
