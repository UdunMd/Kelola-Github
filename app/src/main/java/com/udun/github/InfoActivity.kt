package com.udun.github

import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.ProgressBar
import android.widget.TextView
import java.text.DateFormat
import java.util.Date

/**
 * Halaman informasi aplikasi (tombol ! di daftar repo).
 * Isinya diambil dari server (GET /api/app-info) dan diedit admin lewat web /admin/info.
 */
class InfoActivity : BaseActivity() {

    private lateinit var titleV: TextView
    private lateinit var bodyV: TextView
    private lateinit var changelogV: TextView
    private lateinit var errV: TextView
    private lateinit var metaV: TextView
    private lateinit var progress: ProgressBar
    private lateinit var tabInfoBtn: Button
    private lateinit var tabChangelogBtn: Button

    private var tab = TAB_INFO
    private var changelogLoaded = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_info)
        titleV = findViewById(R.id.infoTitle)
        bodyV = findViewById(R.id.infoBody)
        changelogV = findViewById(R.id.changelogBody)
        errV = findViewById(R.id.infoError)
        metaV = findViewById(R.id.infoMeta)
        progress = findViewById(R.id.progress)
        tabInfoBtn = findViewById(R.id.tabInfoBtn)
        tabChangelogBtn = findViewById(R.id.tabChangelogBtn)

        findViewById<Button>(R.id.backBtn).setOnClickListener { finish() }
        findViewById<Button>(R.id.retryBtn).setOnClickListener {
            if (tab == TAB_INFO) load() else loadChangelog()
        }
        tabInfoBtn.setOnClickListener { selectTab(TAB_INFO) }
        tabChangelogBtn.setOnClickListener { selectTab(TAB_CHANGELOG) }

        selectTab(TAB_INFO)
        load()
    }

    private fun selectTab(t: Int) {
        tab = t
        tabInfoBtn.alpha = if (t == TAB_INFO) 1f else 0.5f
        tabChangelogBtn.alpha = if (t == TAB_CHANGELOG) 1f else 0.5f
        bodyV.visibility = if (t == TAB_INFO && bodyV.text.isNotEmpty()) View.VISIBLE else View.GONE
        changelogV.visibility = if (t == TAB_CHANGELOG && changelogV.text.isNotEmpty()) View.VISIBLE else View.GONE
        errV.visibility = View.GONE
        if (t == TAB_CHANGELOG && !changelogLoaded) loadChangelog()
    }

    private fun load() {
        progress.visibility = View.VISIBLE
        if (tab == TAB_INFO) errV.visibility = View.GONE
        BaseActivity.pool.execute {
            val result = try { Result.success(Api.appInfo()) } catch (e: Exception) { Result.failure(e) }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                progress.visibility = View.GONE
                result.onSuccess { show(it) }.onFailure { e ->
                    if (tab == TAB_INFO) {
                        bodyV.visibility = View.GONE
                        errV.text = (e as? ApiException)?.message ?: "Gagal memuat informasi."
                        errV.visibility = View.VISIBLE
                    }
                }
            }
        }
    }

    private fun loadChangelog() {
        progress.visibility = View.VISIBLE
        if (tab == TAB_CHANGELOG) errV.visibility = View.GONE
        BaseActivity.pool.execute {
            val result = try { Result.success(Api.appChangelog()) } catch (e: Exception) { Result.failure(e) }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                progress.visibility = View.GONE
                result.onSuccess {
                    changelogLoaded = true
                    showChangelog(it)
                }.onFailure { e ->
                    if (tab == TAB_CHANGELOG) {
                        changelogV.visibility = View.GONE
                        errV.text = (e as? ApiException)?.message ?: "Gagal memuat changelog."
                        errV.visibility = View.VISIBLE
                    }
                }
            }
        }
    }

    private fun show(i: AppInfo) {
        titleV.text = i.title.uppercase()
        val text = i.body.trim()
        bodyV.text = if (text.isEmpty()) "Belum ada informasi." else text
        if (tab == TAB_INFO) bodyV.visibility = View.VISIBLE
        metaV.text = if (i.updatedAt > 0)
            "Diperbarui ${DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(i.updatedAt))}"
        else ""
    }

    private fun showChangelog(items: List<ChangelogEntry>) {
        val df = DateFormat.getDateInstance(DateFormat.MEDIUM)
        changelogV.text = if (items.isEmpty()) "Belum ada riwayat versi." else items.joinToString("\n\n") { e ->
            val head = if (e.date > 0) "v${e.version}  ·  ${df.format(Date(e.date))}" else "v${e.version}"
            if (e.notes.isBlank()) head else "$head\n${e.notes}"
        }
        if (tab == TAB_CHANGELOG) changelogV.visibility = View.VISIBLE
    }

    companion object {
        private const val TAB_INFO = 0
        private const val TAB_CHANGELOG = 1
    }
}
