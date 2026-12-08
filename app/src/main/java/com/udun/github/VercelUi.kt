package com.udun.github

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.text.InputType
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.TextView
import androidx.appcompat.app.AlertDialog

/** Satu baris daftar (project / env / deployment). Dipakai layout item_repo. */
data class VRow(val chapter: String, val name: String, val sub: String, val chip: String, val chipStyle: Int)

object VStyle {
    const val LINE = 0   // abu / netral
    const val INK = 1    // hitam (sukses / rahasia)
    const val ERROR = 2  // merah (gagal)
}

/** Status deployment yang masih berjalan -> layar log terus refresh sampai selesai. */
fun isBuilding(state: String): Boolean = state.uppercase() in setOf("QUEUED", "INITIALIZING", "BUILDING")

fun stateLabel(state: String): String = when (state.uppercase()) {
    "READY" -> "READY"
    "ERROR" -> "ERROR"
    "CANCELED" -> "BATAL"
    "QUEUED", "INITIALIZING", "BUILDING" -> "BUILD…"
    "" -> "-"
    else -> state.uppercase()
}

fun stateStyle(state: String): Int = when (state.uppercase()) {
    "READY" -> VStyle.INK
    "ERROR" -> VStyle.ERROR
    else -> VStyle.LINE
}

/**
 * Dasar semua layar Vercel. Kalau koneksi Vercel di server hilang (session server habis / token dicabut),
 * balik ke layar Vercel buat sambung ulang, tanpa ikut logout GitHub.
 */
abstract class VercelBase : BaseActivity() {

    protected fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    protected fun <T> vtask(showBusy: Boolean = true, onFail: () -> Unit = {}, work: () -> T, done: (T) -> Unit) {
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
                    if (e is ApiException && (e.code == "vercel_not_connected" || e.code == "vercel_unauthorized")) {
                        toast("Koneksi Vercel habis. Hubungkan lagi pakai token Vercel.")
                        startActivity(
                            Intent(this, VercelActivity::class.java)
                                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                        )
                        if (this !is VercelActivity) finish()
                    } else {
                        onError(e)
                    }
                }
            }
        }
    }

    protected fun rowAdapter(rows: List<VRow>): ArrayAdapter<VRow> =
        object : ArrayAdapter<VRow>(this, 0, rows) {
            override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
                val v = convertView ?: layoutInflater.inflate(R.layout.item_repo, parent, false)
                val r = rows[position]
                v.findViewById<TextView>(R.id.chapter).text = r.chapter
                v.findViewById<TextView>(R.id.name).text = r.name
                v.findViewById<TextView>(R.id.sub).text = r.sub
                val chip = v.findViewById<TextView>(R.id.chip)
                chip.text = r.chip
                when (r.chipStyle) {
                    VStyle.INK -> {
                        chip.setBackgroundResource(R.drawable.bg_chip_ink)
                        chip.setTextColor(getColor(R.color.white))
                    }
                    VStyle.ERROR -> {
                        chip.setBackgroundResource(R.drawable.bg_chip_ink)
                        chip.background.mutate().setTint(getColor(R.color.accent))
                        chip.setTextColor(getColor(R.color.white))
                    }
                    else -> {
                        chip.setBackgroundResource(R.drawable.bg_chip_line)
                        chip.setTextColor(getColor(R.color.ink))
                    }
                }
                chip.setPadding(dp(8), dp(3), dp(8), dp(3))
                return v
            }
        }

    /** Input teks (boleh banyak baris, mis. private key). [secret] = disamarkan seperti password. */
    protected fun askLong(
        title: String, hint: String, initial: String = "", message: String? = null, secret: Boolean = false,
        onCancel: (() -> Unit)? = null, onOk: (String) -> Unit,
    ) {
        val et = EditText(this)
        et.hint = hint
        et.setText(initial)
        et.setHorizontallyScrolling(false)
        et.maxLines = 8
        et.inputType = if (secret) {
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        } else {
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        }
        val pad = dp(20)
        val box = FrameLayout(this)
        box.setPadding(pad, pad / 2, pad, 0)
        box.addView(et)
        val b = AlertDialog.Builder(this).setTitle(title)
        if (message != null) b.setMessage(message)
        b.setView(box)
            .setPositiveButton("OK") { _, _ -> onOk(et.text.toString()) }
            .setNegativeButton("Batal") { _, _ -> onCancel?.invoke() }
            .setOnCancelListener { onCancel?.invoke() }
            .show()
    }

    protected fun copyText(label: String, text: String) {
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText(label, text))
        toast("Disalin")
    }
}
