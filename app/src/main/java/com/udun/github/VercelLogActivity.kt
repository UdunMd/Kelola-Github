package com.udun.github

import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.widget.Button
import android.widget.ScrollView
import android.widget.TextView

/**
 * Log satu deployment. Intent extra: "mode" ("build" | "runtime"), "project", "dep", "state", "title".
 * Log build ikut refresh otomatis selama deployment masih berjalan. Log runtime adalah potret
 * log terbaru (bukan live tail): tekan REFRESH untuk mengambil lagi.
 */
class VercelLogActivity : VercelBase() {

    private lateinit var mode: String
    private lateinit var project: String
    private lateinit var dep: String
    private var state = ""
    private lateinit var logView: TextView
    private lateinit var scroll: ScrollView
    private lateinit var statusView: TextView
    private var plain = ""
    private var loading = false
    private var firstRender = true
    private val handler = Handler(Looper.getMainLooper())
    private val tick = Runnable { refresh(auto = true) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!Api.loggedIn) { goLogin(); return }
        mode = intent.getStringExtra("mode") ?: "build"
        project = intent.getStringExtra("project") ?: run { finish(); return }
        dep = intent.getStringExtra("dep") ?: run { finish(); return }
        state = intent.getStringExtra("state").orEmpty()
        setContentView(R.layout.activity_vercel_log)

        logView = findViewById(R.id.log)
        scroll = findViewById(R.id.scroll)
        statusView = findViewById(R.id.status)
        findViewById<TextView>(R.id.title).text = (if (mode == "build") "LOG BUILD" else "LOG RUNTIME")
        findViewById<Button>(R.id.backBtn).setOnClickListener { finish() }
        findViewById<Button>(R.id.refreshBtn).setOnClickListener { refresh(auto = false) }
        findViewById<Button>(R.id.copyBtn).setOnClickListener {
            if (plain.isEmpty()) toast("Belum ada log") else copyText("log vercel", plain)
        }
        showStatus()
    }

    override fun onResume() {
        super.onResume()
        if (Api.loggedIn) refresh(auto = false)
    }

    override fun onPause() {
        super.onPause()
        handler.removeCallbacks(tick)
    }

    private fun showStatus() {
        val t = intent.getStringExtra("title").orEmpty()
        statusView.text = listOf(stateLabel(state), t).filter { it.isNotEmpty() && it != "-" }.joinToString(" · ")
    }

    private fun refresh(auto: Boolean) {
        if (loading) return
        loading = true
        handler.removeCallbacks(tick)
        // Refresh otomatis jalan diam-diam (tanpa progress bar) supaya layar ga berkedip.
        vtask(showBusy = !auto, onFail = { loading = false }, work = {
            val st = if (mode == "build") Api.vercelDeployState(dep) else state
            val logs = if (mode == "build") Api.vercelBuildLogs(dep) else Api.vercelRuntimeLogs(project, dep)
            Pair(st, logs)
        }, done = { (st, logs) ->
            loading = false
            state = st
            showStatus()
            render(logs)
            if (mode == "build" && isBuilding(state)) handler.postDelayed(tick, 4000)
        })
    }

    private fun render(logs: VercelLogs) {
        val sb = SpannableStringBuilder()
        val txt = StringBuilder()
        if (logs.truncated) {
            val note = "… (sebagian log lama dipotong)\n\n"
            sb.append(note)
            txt.append(note)
        }
        for (l in logs.lines) {
            val head = if (l.ts > 0) Fmt.time(l.ts) + "  " else ""
            val req = if (l.method.isNotEmpty() || l.path.isNotEmpty()) {
                listOf(l.method, l.path, if (l.status > 0) l.status.toString() else "").filter { it.isNotEmpty() }.joinToString(" ") + "  "
            } else ""
            val line = head + req + l.text + "\n"
            val bad = l.level.equals("error", true) || l.level.equals("fatal", true) || l.status >= 500
            val start = sb.length
            sb.append(line)
            if (bad) sb.setSpan(ForegroundColorSpan(Color.parseColor("#E5383B")), start, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            txt.append(line)
        }
        if (logs.lines.isEmpty()) {
            val hint = if (mode == "build") "Belum ada log build." else
                "Belum ada log runtime untuk deployment ini.\nBuka situsnya dulu, lalu tekan REFRESH."
            sb.append(hint)
        }
        plain = txt.toString()
        // Ikuti log ke bawah hanya kalau ini tampilan pertama atau user memang lagi di dasar (jangan ganggu yang lagi baca ke atas).
        val follow = firstRender || !scroll.canScrollVertically(1)
        firstRender = false
        logView.text = sb
        if (follow) scroll.post { scroll.fullScroll(ScrollView.FOCUS_DOWN) }
    }
}
