package com.udun.github

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Format tampilan bersama (ukuran, tanggal, jam) buat layar Laporan & Riwayat. */
object Fmt {
    private val ID = Locale("id", "ID")

    fun size(n: Long): String = when {
        n < 1024 -> "$n B"
        n < 1024 * 1024 -> "%.1f KB".format(ID, n / 1024.0)
        n < 1024L * 1024 * 1024 -> "%.1f MB".format(ID, n / 1048576.0)
        else -> "%.2f GB".format(ID, n / 1073741824.0)
    }

    /** Contoh: "Rab, 2 Des 2026" */
    fun date(ms: Long): String = SimpleDateFormat("EEE, d MMM yyyy", ID).format(Date(ms))

    /** Contoh: "14:32:05" (jam HP) */
    fun time(ms: Long): String = SimpleDateFormat("HH:mm:ss", ID).format(Date(ms))

    /** Contoh: "Rab, 2 Des 2026 · 14:32:05" */
    fun dateTime(ms: Long): String = "${date(ms)} · ${time(ms)}"

    /** Tanggal pendek buat daftar harian, contoh: "2 Des". [ymd] = "2026-12-02". */
    fun dayShort(ymd: String): String {
        val p = ymd.split("-")
        if (p.size != 3) return ymd
        val m = listOf("Jan", "Feb", "Mar", "Apr", "Mei", "Jun", "Jul", "Agu", "Sep", "Okt", "Nov", "Des")
        return "${p[2].toIntOrNull() ?: p[2]} ${m.getOrElse((p[1].toIntOrNull() ?: 1) - 1) { p[1] }}"
    }
}
