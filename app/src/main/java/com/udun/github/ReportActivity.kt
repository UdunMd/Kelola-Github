package com.udun.github

import android.content.Intent
import android.graphics.Typeface
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Laporan ringkas aktivitas file: harian (hari ini), mingguan (7 hari), bulanan (30 hari).
 * Dihitung server dari riwayat akun ini. Intent extra "repo" (opsional) = batasi ke satu repo.
 */
class ReportActivity : BaseActivity() {

    private lateinit var sections: LinearLayout
    private lateinit var rangeLabel: TextView
    private lateinit var tabs: Map<String, Button>
    private var repo = ""
    private var period = "day"

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!Api.loggedIn) { goLogin(); return }
        setContentView(R.layout.activity_report)
        repo = intent.getStringExtra("repo") ?: ""
        sections = findViewById(R.id.sections)
        rangeLabel = findViewById(R.id.rangeLabel)
        tabs = mapOf(
            "day" to findViewById<Button>(R.id.tabDay),
            "week" to findViewById<Button>(R.id.tabWeek),
            "month" to findViewById<Button>(R.id.tabMonth),
        )
        findViewById<Button>(R.id.backBtn).setOnClickListener { finish() }
        findViewById<Button>(R.id.historyBtn).setOnClickListener {
            startActivity(Intent(this, HistoryActivity::class.java).putExtra("repo", repo))
        }
        findViewById<Button>(R.id.clearBtn).setOnClickListener { clearHistoryFlow(repo) { load() } }
        for ((p, b) in tabs) b.setOnClickListener { select(p) }
        select("day")
    }

    private fun select(p: String) {
        period = p
        for ((k, b) in tabs) b.alpha = if (k == p) 1f else 0.5f
        load()
    }

    private fun load() {
        val asked = period
        task(work = { Api.report(asked, repo) }, done = { r -> if (asked == period) render(r) })
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun section(title: String, body: String, mono: Boolean = false) {
        val head = TextView(this).apply {
            text = title
            setBackgroundResource(R.drawable.bg_chip_ink)
            setTextColor(getColor(R.color.white))
            typeface = Typeface.create("sans-serif-black", Typeface.NORMAL)
            textSize = 11f
            setPadding(dp(10), dp(3), dp(10), dp(3))
        }
        sections.addView(head, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(18) })
        val tv = TextView(this).apply {
            text = body
            setBackgroundResource(R.drawable.bg_panel)
            setTextColor(getColor(R.color.ink))
            textSize = 13f
            setLineSpacing(dp(2).toFloat(), 1f)
            setPadding(dp(14), dp(12), dp(19), dp(17))
            if (mono) typeface = Typeface.MONOSPACE
            setTextIsSelectable(true)
        }
        sections.addView(tv, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8); rightMargin = dp(5) })
    }

    private fun row(label: String, n: Int) = "%-14s %5d".format(label, n)

    private fun render(r: Report) {
        sections.removeAllViews()
        val title = when (r.period) {
            "day" -> "Hari ini · ${Fmt.date(r.to)}"
            "week" -> "7 hari terakhir · ${Fmt.date(r.from)} – ${Fmt.date(r.to)}"
            else -> "30 hari terakhir · ${Fmt.date(r.from)} – ${Fmt.date(r.to)}"
        }
        rangeLabel.text = if (repo.isEmpty()) title else "$title\nRepo: $repo"

        if (r.total == 0) {
            section("AKTIVITAS", "Belum ada aktivitas di periode ini.")
        } else {
            section(
                "AKTIVITAS",
                listOf(
                    row("Total", r.total), row("Ditambah", r.added), row("Diubah", r.updated),
                    row("Dihapus", r.deleted), row("Dipindah", r.moved), row("Folder baru", r.folders),
                    row("Dipulihkan", r.restored), row("File berbeda", r.uniqueFiles),
                ).joinToString("\n"),
                mono = true,
            )
            if (r.repos.isNotEmpty() && repo.isEmpty()) {
                section("REPO PALING AKTIF", r.repos.mapIndexed { i, (n, c) -> "${i + 1}. $n  ($c)" }.joinToString("\n"))
            }
            if (r.files.isNotEmpty()) {
                section("FILE PALING SERING BERUBAH", r.files.mapIndexed { i, (n, c) -> "${i + 1}. $n  ($c)" }.joinToString("\n"))
            }
            if (r.daily.isNotEmpty()) {
                val max = (r.daily.maxOfOrNull { it.second } ?: 0).coerceAtLeast(1)
                // Dari hari terbaru ke terlama; hari tanpa aktivitas tetap ditampilkan supaya jelas.
                val lines = r.daily.reversed().map { (d, c) ->
                    val bar = "█".repeat(if (c == 0) 0 else (c * 12 / max).coerceAtLeast(1))
                    "%-7s %4d %s".format(Fmt.dayShort(d), c, bar)
                }
                section("PER HARI", lines.joinToString("\n"), mono = true)
            }
        }

        val b = r
        section(
            "BACKUP",
            if (!b.backupEnabled) "Backup isi file dimatikan di server. Aktivitas tetap tercatat di Riwayat."
            else "${b.backupCount} file lama tersimpan · ${Fmt.size(b.backupBytes)}\n" +
                "Disimpan ${b.keepDays} hari, kuota ${Fmt.size(b.quotaBytes)}. Dienkripsi di server.\n" +
                "Buka Riwayat lalu ketuk item ber-label BACKUP buat memulihkan.\n" +
                "Laporan dihitung dari Riwayat. Mau mulai dari nol? Ketuk BERSIHKAN di bawah.",
        )
        sections.visibility = View.VISIBLE
    }
}
