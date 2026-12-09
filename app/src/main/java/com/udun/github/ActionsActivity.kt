package com.udun.github

import android.graphics.Color
import android.os.Bundle
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.ListView
import android.widget.TextView
import androidx.appcompat.app.AlertDialog

/**
 * GitHub Actions milik 1 repo: daftar workflow run (sukses / gagal / jalan),
 * cek hasil, log lengkap pas eror, hapus 1 log run, atau bersihin semua log.
 * Intent extra: "owner", "name" (wajib).
 */
class ActionsActivity : BaseActivity() {

    private lateinit var owner: String
    private lateinit var repoName: String
    private lateinit var list: ListView
    private lateinit var emptyView: TextView
    private lateinit var summaryLabel: TextView
    private lateinit var filterAll: Button
    private lateinit var filterFail: Button
    private lateinit var filterOk: Button

    private val items = ArrayList<ActionRun>()
    private var filter = ""   // "", "gagal", "sukses"
    private var started = false
    private var gen = 0       // naik tiap muat ulang -> hasil request lama diabaikan

    private lateinit var adapter: RunsAdapter

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!Api.loggedIn) { goLogin(); return }
        owner = intent.getStringExtra("owner") ?: run { finish(); return }
        repoName = intent.getStringExtra("name") ?: run { finish(); return }
        setContentView(R.layout.activity_actions)

        list = findViewById(R.id.list)
        emptyView = findViewById(R.id.empty)
        summaryLabel = findViewById(R.id.summaryLabel)
        filterAll = findViewById(R.id.filterAllBtn)
        filterFail = findViewById(R.id.filterFailBtn)
        filterOk = findViewById(R.id.filterOkBtn)
        findViewById<TextView>(R.id.repoLabel).text = "$owner/$repoName"

        list.emptyView = emptyView
        adapter = RunsAdapter()
        list.adapter = adapter
        list.setOnItemClickListener { _, _, pos, _ -> items.getOrNull(pos)?.let { open(it) } }
        findViewById<Button>(R.id.backBtn).setOnClickListener { finish() }
        findViewById<Button>(R.id.refreshBtn).setOnClickListener { load() }
        filterAll.setOnClickListener { setFilter("") }
        filterFail.setOnClickListener { setFilter("gagal") }
        filterOk.setOnClickListener { setFilter("sukses") }
        findViewById<Button>(R.id.clearAllBtn).setOnClickListener { askClearAll() }

        setFilter("")
    }

    override fun onResume() {
        super.onResume()
        // Balik dari layar log / dialog hapus -> status run mungkin berubah (tapi jangan dobel-load saat pertama kali buka).
        if (started && Api.loggedIn) load()
        started = true
    }

    private fun setFilter(f: String) {
        filter = f
        filterAll.alpha = if (f.isEmpty()) 1f else 0.5f
        filterFail.alpha = if (f == "gagal") 1f else 0.5f
        filterOk.alpha = if (f == "sukses") 1f else 0.5f
        load()
    }

    private fun load() {
        val my = ++gen
        val f = filter
        task(work = { Api.actionsRuns(owner, repoName, f) }, done = { p ->
            if (my != gen) return@task
            items.clear()
            items.addAll(p.runs)
            summaryLabel.text = summaryText(p.count)
            adapter.notifyDataSetChanged()
            emptyView.text = if (f.isEmpty()) "Belum ada run workflow.\nCommit / upload lewat app memicu build kalau repo punya workflow (.github/workflows)."
            else if (f == "gagal") "Tidak ada run yang gagal.\nSemua build sukses — bagus!" else "Tidak ada run yang sukses."
        })
    }

    /** Strip hitungan status: "12 sukses · 3 gagal · 1 jalan" (buat cek berhasil/eror sekali lihat). */
    private fun summaryText(count: Map<String, Int>): String {
        if (count.isEmpty()) return ""
        val parts = ArrayList<String>()
        for (k in listOf("sukses", "gagal", "jalan", "antre", "batal", "dilewati")) {
            count[k]?.let { if (it > 0) parts.add("$it $k") }
        }
        for ((k, v) in count) if (k !in setOf("sukses", "gagal", "jalan", "antre", "batal", "dilewati") && v > 0) parts.add("$v $k")
        return "30 terakhir: " + parts.joinToString(" · ")
    }

    /* --------------------------- tampilan baris --------------------------- */

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun statusChipStyle(s: String): Int = when (s) {
        "sukses" -> VStyle.INK
        "gagal" -> VStyle.ERROR
        else -> VStyle.LINE
    }

    private inner class RunsAdapter : ArrayAdapter<ActionRun>(this@ActionsActivity, 0, items) {
        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val v = convertView ?: layoutInflater.inflate(R.layout.item_repo, parent, false)
            val r = items[position]
            v.findViewById<TextView>(R.id.chapter).text = "#" + (position + 1).toString().padStart(2, '0')
            v.findViewById<TextView>(R.id.name).text = r.name.ifEmpty { r.workflow }
            val sub = listOf(
                r.workflow.ifEmpty { "-" },
                listOf(r.branch, r.event, r.commit).filter { it.isNotEmpty() }.joinToString("/"),
                if (r.startedAt > 0) Fmt.dateTime(r.startedAt) else "",
            ).filter { it.isNotEmpty() }.joinToString(" · ")
            v.findViewById<TextView>(R.id.sub).text = sub
            val chip = v.findViewById<TextView>(R.id.chip)
            chip.text = r.status.uppercase()
            when (statusChipStyle(r.status)) {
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

    /* ------------------------- menu per run ------------------------------- */

    /** Detail 1 run: status tiap job + langkah (cek berhasil atau eror). */
    private fun detailText(d: ActionRunDetail): String {
        val r = d.run
        val sb = StringBuilder()
        sb.append("Run #").append(r.id).append('\n')
        sb.append("Workflow: ").append(r.workflow.ifEmpty { "-" }).append('\n')
        sb.append("Judul: ").append(r.name).append('\n')
        sb.append("Branch: ").append(r.branch.ifEmpty { "-" })
            .append(" · trigger: ").append(r.event.ifEmpty { "-" }).append('\n')
        sb.append("Status: ").append(r.status.uppercase()).append('\n')
        if (r.startedAt > 0) sb.append("Mulai: ").append(Fmt.dateTime(r.startedAt)).append('\n')
        if (r.updatedAt > 0 && r.updatedAt != r.startedAt) sb.append("Selesai: ").append(Fmt.dateTime(r.updatedAt)).append('\n')
        if (d.jobs.isEmpty()) {
            sb.append("\nBelum ada info job buat run ini.")
        } else {
            for (j in d.jobs) {
                sb.append("\n■ JOB: ").append(j.name).append("  [").append(j.status).append(']')
                for (s in j.steps) sb.append("\n    ").append(s.number).append(". ").append(s.name).append("  — ").append(s.status)
            }
        }
        return sb.toString()
    }

    private fun open(r: ActionRun) {
        task(work = { Api.actionsRun(owner, repoName, r.id) }, done = { d ->
            val title = "Run ${r.status.uppercase()} · #${r.id.takeLast(6)}"
            iconMenu(
                title,
                listOf(
                    R.drawable.ic_file to "Detail & status tiap langkah",
                    R.drawable.ic_report to "Log lengkap (urutan penuh)",
                    R.drawable.ic_trash to "Hapus log run ini",
                ),
            ) { w ->
                when (w) {
                    0 -> showDetail(d)
                    1 -> openLog(r)
                    2 -> deleteOne(r)
                }
            }.show()
        })
    }

    private fun showDetail(d: ActionRunDetail) {
        AlertDialog.Builder(this).setTitle("Detail run").setMessage(detailText(d))
            .setPositiveButton("OK", null)
            .setNeutralButton("Salin") { _, _ -> copy(detailText(d)) }
            .show()
    }

    private fun openLog(r: ActionRun) {
        task(work = { Api.actionsRunLog(owner, repoName, r.id) }, done = { log ->
            showLog("LOG RUN #${r.id.takeLast(6)}", r.status, log)
        })
    }

    /** Layar log monospace, baris eror diberi warna merah, bisa disalin. */
    private fun showLog(title: String, status: String, log: ActionsLog) {
        val sb = SpannableStringBuilder()
        val txt = StringBuilder()
        if (log.truncated) {
            val note = "… (log panjang: hanya ${log.lines.size} baris terakhir yang ditampilkan)\n\n"
            sb.append(note)
            txt.append(note)
        }
        for (line in log.lines) {
            val low = line.lowercase()
            val bad = low.contains("error") || low.contains("fatal") || low.contains("##[error") || low.contains("failed")
            val start = sb.length
            sb.append(line).append('\n')
            if (bad) sb.setSpan(ForegroundColorSpan(Color.parseColor("#E5383B")), start, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            txt.append(line).append('\n')
        }
        if (log.lines.isEmpty()) sb.append("Log kosong / sudah dihapus dari GitHub.")

        val tv = TextView(this)
        tv.text = sb
        tv.typeface = android.graphics.Typeface.MONOSPACE
        tv.textSize = 11f
        tv.setTextColor(getColor(R.color.ink))
        tv.setTextIsSelectable(true)
        val sv = android.widget.ScrollView(this)
        sv.addView(tv)
        val pad = dp(16)
        sv.setPadding(pad, pad / 2, pad, pad / 2)
        AlertDialog.Builder(this)
            .setTitle("$title · ${status.uppercase()}")
            .setView(sv)
            .setPositiveButton("Tutup", null)
            .setNeutralButton("Salin semua") { _, _ -> copy(txt.toString()) }
            .show()
    }

    /** Salin teks ke clipboard (dipakai tombol "Salin" di detail & log). */
    private fun copy(text: String) {
        val cm = getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
        cm.setPrimaryClip(android.content.ClipData.newPlainText("actions", text))
        toast("Disalin")
    }

    /* ------------------------------ hapus --------------------------------- */

    /** Fitur 2: hapus 1 log run yang dipilih. */
    private fun deleteOne(r: ActionRun) {
        val msg = "Hapus log run ini?\n\n#${r.id.takeLast(6)} · ${r.workflow}\n${r.status.uppercase()} · ${if (r.startedAt > 0) Fmt.dateTime(r.startedAt) else "-"}\n\n" +
            "Log build run ini ikut terhapus dari GitHub dan tidak bisa dilihat lagi."
        confirm("Hapus log run", msg, "Hapus") {
            task(work = { Api.actionsDeleteRun(owner, repoName, r.id) }, done = {
                toast("Log run #${r.id.takeLast(6)} dihapus")
                load()
            })
        }
    }

    /** Fitur 1: hapus semua log run sekaligus (job di background, ada progress). */
    private fun askClearAll() {
        iconMenu(
            "Hapus semua log",
            listOf(
                R.drawable.ic_trash to "Semua run (maks 50 terbaru)",
                R.drawable.ic_check to "Biarkan yang sukses (hapus gagal & lainnya)",
                R.drawable.ic_history to "Biarkan yang lagi jalan",
            ),
        ) { w ->
            val keep = when (w) {
                1 -> "sukses"
                2 -> "berjalan"
                else -> ""
            }
            val msg = if (keep == "") "Hapus log SEMUA run workflow (maksimal 50 run terbaru) di $owner/$repoName?\n\nLog yang sudah dihapus tidak bisa dibalikin."
            else "Hapus log semua run KECUALI yang " + (if (keep == "sukses") "sukses — biasanya buat bersihin yang gagal doang" else "masih berjalan") + ", di $owner/$repoName?\n\nLog yang sudah dihapus tidak bisa dibalikin."
            confirm("Hapus semua log", msg, "Hapus semua") {
                task(work = { Api.actionsClear(owner, repoName, keep) }, done = { id ->
                    runJob(id, "Hapus log Actions") { load() }
                })
            }
        }.show()
    }
}
