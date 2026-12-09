package com.udun.github

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.ImageButton
import android.widget.ListView
import android.widget.TextView
import androidx.appcompat.app.AlertDialog

/**
 * Satu project Vercel: tab ENV (lihat / tambah / edit / hapus Environment Variable) dan
 * tab DEPLOY (daftar deployment, log build, log runtime, redeploy).
 * Intent extra: "id", "name", "sub".
 */
class VercelProjectActivity : VercelBase() {

    private lateinit var pid: String
    private lateinit var pname: String
    private lateinit var list: ListView
    private lateinit var empty: TextView
    private lateinit var addBtn: ImageButton
    private lateinit var tabEnv: Button
    private lateinit var tabDeploy: Button

    private var tab = "env"
    private var envs: List<VercelEnv> = emptyList()
    private var deploys: List<VercelDeploy> = emptyList()
    private var started = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!Api.loggedIn) { goLogin(); return }
        pid = intent.getStringExtra("id") ?: run { finish(); return }
        pname = intent.getStringExtra("name") ?: pid
        setContentView(R.layout.activity_vercel_project)

        list = findViewById(R.id.list)
        empty = findViewById(R.id.empty)
        addBtn = findViewById(R.id.addBtn)
        tabEnv = findViewById(R.id.tabEnv)
        tabDeploy = findViewById(R.id.tabDeploy)
        list.emptyView = empty
        findViewById<TextView>(R.id.title).text = pname
        findViewById<TextView>(R.id.sub).text = intent.getStringExtra("sub").orEmpty().ifEmpty { pid }

        findViewById<Button>(R.id.backBtn).setOnClickListener { finish() }
        addBtn.setOnClickListener { addEnv() }
        tabEnv.setOnClickListener { select("env") }
        tabDeploy.setOnClickListener { select("deploy") }
        list.setOnItemClickListener { _, _, pos, _ ->
            if (tab == "env") envMenu(envs[pos]) else deployMenu(deploys[pos])
        }
        select("env")
    }

    override fun onResume() {
        super.onResume()
        // Balik dari layar log: status deployment mungkin sudah berubah.
        if (started && tab == "deploy" && Api.loggedIn) loadDeploys()
        started = true
    }

    private fun select(t: String) {
        tab = t
        tabEnv.alpha = if (t == "env") 1f else 0.5f
        tabDeploy.alpha = if (t == "deploy") 1f else 0.5f
        addBtn.visibility = if (t == "env") View.VISIBLE else View.GONE
        empty.text = if (t == "env") "Belum ada Environment Variable.\nTekan + untuk menambah." else "Belum ada deployment."
        if (t == "env") loadEnv() else loadDeploys()
    }

    /* ---------------------------- Environment ---------------------------- */

    private fun targetsText(e: VercelEnv): String {
        val t = e.targets.joinToString(" · ") {
            when (it) { "production" -> "Prod"; "preview" -> "Preview"; "development" -> "Dev"; else -> it }
        }.ifEmpty { "custom env" }
        return if (e.gitBranch.isNotEmpty()) "$t · branch ${e.gitBranch}" else t
    }

    private fun loadEnv() {
        vtask(work = { Api.vercelEnvs(pid) }, done = { r ->
            if (tab != "env") return@vtask
            envs = r.sortedBy { it.key.lowercase() }
            list.adapter = rowAdapter(envs.mapIndexed { i, e ->
                VRow(
                    "#" + (i + 1).toString().padStart(2, '0'), e.key, targetsText(e),
                    e.type.uppercase().ifEmpty { "-" },
                    if (e.type == "sensitive") VStyle.INK else VStyle.LINE,
                )
            })
        })
    }

    private fun envMenu(e: VercelEnv) {
        iconMenu(
            e.key,
            listOf(
                R.drawable.ic_lock to "Lihat nilai",
                R.drawable.ic_edit to "Edit nilai",
                R.drawable.ic_globe to "Ubah environment (Prod / Preview / Dev)",
                R.drawable.ic_trash to "Hapus variabel",
            ),
        ) { w ->
            when (w) {
                0 -> showValue(e)
                1 -> editValue(e)
                2 -> editTargets(e)
                else -> confirm("Hapus ${e.key}", "Variabel dihapus dari Vercel. Deployment yang sedang jalan tetap pakai nilai lamanya sampai di-redeploy.", "Hapus") {
                    vtask(work = { Api.vercelDeleteEnv(pid, e.id) }, done = { toast("${e.key} dihapus"); loadEnv(); offerRedeploy() })
                }
            }
        }.show()
    }

    private fun showValue(e: VercelEnv) {
        vtask(work = { Api.vercelEnvValue(pid, e.id) }, done = { v ->
            if (!v.readable) {
                AlertDialog.Builder(this).setTitle(e.key)
                    .setMessage("Variabel bertipe ${e.type}: nilainya sengaja ga bisa dibaca lagi (aturan Vercel). Kamu masih bisa menimpanya lewat Edit nilai.")
                    .setPositiveButton("OK", null).show()
            } else {
                AlertDialog.Builder(this).setTitle(e.key)
                    .setMessage(v.value.ifEmpty { "(kosong)" })
                    .setPositiveButton("Tutup", null)
                    .setNeutralButton("Salin") { _, _ -> copyText(e.key, v.value) }
                    .show()
            }
        })
    }

    private fun editValue(e: VercelEnv) {
        vtask(work = { Api.vercelEnvValue(pid, e.id) }, done = { v ->
            askLong(
                "Edit ${e.key}",
                if (v.readable) "Nilai" else "Nilai baru",
                initial = if (v.readable) v.value else "",
                message = if (v.readable) null else "Nilai lama ga bisa dilihat (tipe ${e.type}). Isi nilai baru untuk menimpanya.",
            ) { text ->
                if (!v.readable && text.isEmpty()) { toast("Ga ada yang diubah"); return@askLong }
                vtask(work = { Api.vercelEditEnv(pid, e.id, text, e.targets) }, done = {
                    toast("${e.key} disimpan"); loadEnv(); offerRedeploy()
                })
            }
        })
    }

    private fun editTargets(e: VercelEnv) {
        pickTargets("Berlaku di…", e.targets.toSet()) { sel ->
            vtask(work = { Api.vercelEditEnv(pid, e.id, null, sel) }, done = {
                toast("Environment ${e.key} diubah"); loadEnv(); offerRedeploy()
            })
        }
    }

    private fun pickTargets(title: String, initial: Set<String>, onOk: (List<String>) -> Unit) {
        val names = arrayOf("Production", "Preview", "Development")
        val keys = listOf("production", "preview", "development")
        val checked = BooleanArray(3) { keys[it] in initial }
        AlertDialog.Builder(this).setTitle(title)
            .setMultiChoiceItems(names, checked) { _, i, on -> checked[i] = on }
            .setPositiveButton("OK") { _, _ ->
                val sel = keys.filterIndexed { i, _ -> checked[i] }
                if (sel.isEmpty()) toast("Pilih minimal satu environment") else onOk(sel)
            }
            .setNegativeButton("Batal", null)
            .show()
    }

    private fun pickType(targets: List<String>, onPick: (String) -> Unit) {
        val opts = ArrayList<Pair<String, String>>()
        opts.add("encrypted" to "Encrypted (disarankan, nilai masih bisa dilihat di app)")
        // Vercel menolak "sensitive" untuk Development.
        if ("development" !in targets) opts.add("sensitive" to "Sensitive (nilai ga bisa dilihat lagi)")
        opts.add("plain" to "Plain (terlihat jelas di dashboard Vercel)")
        iconMenu(
            "Tipe variabel",
            opts.map { (if (it.first == "sensitive") R.drawable.ic_lock else R.drawable.ic_file) to it.second },
        ) { w -> onPick(opts[w].first) }.show()
    }

    private fun addEnv() {
        askText("Variabel baru", "NAMA_VARIABEL") { key ->
            if (!Regex("^[A-Za-z_][A-Za-z0-9_]*$").matches(key)) {
                toast("Nama cuma boleh huruf, angka, underscore, dan ga boleh diawali angka")
                return@askText
            }
            val proceed = {
                askLong("Nilai untuk $key", "Isi nilai") { value ->
                    pickTargets("Berlaku di…", setOf("production", "preview", "development")) { targets ->
                        pickType(targets) { type ->
                            vtask(work = { Api.vercelAddEnv(pid, key, value, targets, type) }, done = {
                                toast("$key disimpan"); loadEnv(); offerRedeploy()
                            })
                        }
                    }
                }
            }
            if (envs.any { it.key == key }) {
                confirm("$key sudah ada", "Kalau environment-nya sama, nilai lama ditimpa. Lanjut?", "Lanjut") { proceed() }
            } else {
                proceed()
            }
        }
    }

    /** Env baru cuma berlaku di deployment berikutnya, jadi tawarkan build ulang. */
    private fun offerRedeploy() {
        confirm(
            "Redeploy sekarang?",
            "Perubahan env baru berlaku di deployment berikutnya, bukan yang sedang jalan. Build ulang deployment terakhir yang READY?",
            "Redeploy",
        ) { redeployLatest() }
    }

    private fun redeployLatest() {
        vtask(work = {
            val d = Api.vercelDeployments(pid)
            val pick = d.firstOrNull { it.state == "READY" && it.target == "production" } ?: d.firstOrNull { it.state == "READY" }
            if (pick == null) null else Api.vercelRedeploy(pick.id, pname, pick.target == "production")
        }, done = { id ->
            if (id == null) {
                toast("Belum ada deployment READY untuk di-redeploy")
            } else {
                toast("Redeploy dimulai")
                select("deploy")
            }
        })
    }

    /* ----------------------------- Deployment ---------------------------- */

    private fun loadDeploys() {
        vtask(work = { Api.vercelDeployments(pid) }, done = { r ->
            if (tab != "deploy") return@vtask
            deploys = r
            list.adapter = rowAdapter(r.mapIndexed { i, d ->
                VRow(
                    "#" + (i + 1).toString().padStart(2, '0'),
                    d.commit.ifEmpty { d.url.ifEmpty { d.id } },
                    listOf(d.branch, d.target, if (d.createdAt > 0) Fmt.dateTime(d.createdAt) else "")
                        .filter { it.isNotEmpty() }.joinToString(" · "),
                    stateLabel(d.state), stateStyle(d.state),
                )
            })
        })
    }

    private fun deployMenu(d: VercelDeploy) {
        iconMenu(
            d.commit.ifEmpty { d.url.ifEmpty { d.id } },
            listOf(
                R.drawable.ic_file to "Log build",
                R.drawable.ic_report to "Log runtime (request & error)",
                R.drawable.ic_upload to "Redeploy deployment ini",
                R.drawable.ic_globe to "Buka di browser",
            ),
        ) { w ->
            when (w) {
                0 -> openLog("build", d)
                1 -> openLog("runtime", d)
                2 -> confirm("Redeploy", "Build ulang dengan setting & env yang sekarang. Lanjut?", "Redeploy") {
                    vtask(work = { Api.vercelRedeploy(d.id, pname, d.target == "production") }, done = {
                        toast("Redeploy dimulai"); loadDeploys()
                    })
                }
                else -> openBrowser(d)
            }
        }.show()
    }

    private fun openLog(mode: String, d: VercelDeploy) {
        startActivity(
            Intent(this, VercelLogActivity::class.java)
                .putExtra("mode", mode).putExtra("project", pid).putExtra("dep", d.id)
                .putExtra("state", d.state).putExtra("title", d.commit.ifEmpty { d.url.ifEmpty { d.id } })
        )
    }

    private fun openBrowser(d: VercelDeploy) {
        // URL deployment dari server cuma hostname; pastikan bentuknya wajar sebelum dibuka.
        if (!Regex("^[A-Za-z0-9.-]{3,200}$").matches(d.url)) { toast("URL deployment ga tersedia"); return }
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://${d.url}")))
        } catch (e: Exception) {
            toast("Ga ada aplikasi browser")
        }
    }
}
