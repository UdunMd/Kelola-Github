package com.udun.github

import android.content.Intent
import android.os.Bundle
import android.widget.Button
import android.widget.ListView
import android.widget.TextView
import androidx.appcompat.app.AlertDialog

/**
 * Hubungkan akun Vercel (token dikirim sekali ke server, disimpan di memori session server) lalu
 * pilih project. Intent extra "repo" (opsional, "owner/nama") = langsung buka project Vercel yang
 * terhubung ke repo GitHub itu.
 */
class VercelActivity : VercelBase() {

    private var projects: List<VercelProject> = emptyList()
    private lateinit var list: ListView
    private lateinit var empty: TextView
    private lateinit var label: TextView
    private var teamName = ""
    private var vercelUser = ""
    private var wantRepo = ""
    private var connected = false
    private var prompting = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!Api.loggedIn) { goLogin(); return }
        setContentView(R.layout.activity_vercel)
        list = findViewById(R.id.list)
        empty = findViewById(R.id.empty)
        label = findViewById(R.id.userLabel)
        list.emptyView = empty
        wantRepo = intent.getStringExtra("repo") ?: ""
        findViewById<Button>(R.id.backBtn).setOnClickListener { finish() }
        label.setOnClickListener { if (connected) accountMenu() else connectFlow() }
        list.setOnItemClickListener { _, _, pos, _ -> open(projects[pos]) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        wantRepo = intent.getStringExtra("repo") ?: ""
    }

    override fun onResume() {
        super.onResume()
        if (Api.loggedIn) start()
    }

    private fun start() {
        vtask(work = { Api.vercelStatus() }, done = { st ->
            connected = st.connected
            if (st.connected) {
                vercelUser = st.user
                loadTeamName(st.teamId)
            } else {
                refreshLabel()
                projects = emptyList()
                list.adapter = null
                connectFlow()
            }
        })
    }

    private fun loadTeamName(teamId: String) {
        if (teamId.isEmpty()) { teamName = ""; refreshLabel(); load(); return }
        vtask(showBusy = false, work = { Api.vercelTeams() }, done = { teams ->
            teamName = teams.firstOrNull { it.id == teamId }?.name ?: "tim"
            refreshLabel()
            load()
        })
    }

    private fun refreshLabel() {
        label.text = if (!connected) "Vercel belum terhubung · tap untuk hubungkan"
        else "Vercel: @$vercelUser" + (if (teamName.isNotEmpty()) " · $teamName" else " · pribadi") + " · menu"
    }

    /** Minta token Vercel. Batal = kembali ke daftar repo. */
    private fun connectFlow() {
        if (prompting) return
        prompting = true
        askLong(
            "Hubungkan Vercel", "Token Vercel",
            message = "Buat token di vercel.com → Account Settings → Tokens (pilih akun/tim yang mau dikelola).\n\n" +
                "Token dikirim sekali ke server dan cuma disimpan di memori server selama kamu login. " +
                "Ga ditulis ke disk, ga disimpan di HP.",
            secret = true,
            onCancel = { prompting = false; if (!connected) finish() },
        ) { token ->
            prompting = false
            if (token.isBlank()) { finish(); return@askLong }
            vtask(work = { Api.vercelConnect(token) }, done = { teams ->
                if (teams.isEmpty()) start() else pickScope(teams)
            })
        }
    }

    /** Token bisa mengakses akun pribadi + beberapa tim. Pilih yang mau dikelola. */
    private fun pickScope(teams: List<VercelTeam>) {
        val entries = ArrayList<Pair<Int, String>>()
        entries.add(R.drawable.ic_vercel to "Akun pribadi")
        teams.forEach { entries.add(R.drawable.ic_folder to "Tim: ${it.name}") }
        iconMenu("Kelola project milik…", entries) { w ->
            val id = if (w == 0) "" else teams[w - 1].id
            vtask(work = { Api.vercelSetTeam(id) }, done = { start() })
        }.setOnCancelListener { start() }.show()
    }

    private fun accountMenu() {
        iconMenu(
            "Vercel",
            listOf(
                R.drawable.ic_folder to "Ganti akun pribadi / tim",
                R.drawable.ic_history to "Refresh daftar project",
                R.drawable.ic_logout to "Putuskan Vercel (hapus token dari server)",
            ),
        ) { w ->
            when (w) {
                0 -> vtask(work = { Api.vercelTeams() }, done = { t ->
                    if (t.isEmpty()) toast("Token ini cuma punya akun pribadi") else pickScope(t)
                })
                1 -> load()
                else -> confirm("Putuskan Vercel", "Token Vercel dihapus dari memori server. Kamu perlu memasukkannya lagi untuk membuka menu ini.", "Putuskan") {
                    vtask(work = { Api.vercelDisconnect() }, done = { finish() })
                }
            }
        }.show()
    }

    private fun load() {
        vtask(work = { Api.vercelProjects() }, done = { p ->
            projects = p
            val rows = p.mapIndexed { i, x ->
                VRow(
                    "#" + (i + 1).toString().padStart(2, '0'),
                    x.name,
                    listOf(x.framework.ifEmpty { "-" }, x.repo.ifEmpty { "tanpa repo Git" }).joinToString(" · "),
                    stateLabel(x.latestState),
                    stateStyle(x.latestState),
                )
            }
            list.adapter = rowAdapter(rows)
            // Datang dari menu repo: langsung loncat ke project yang terhubung ke repo itu.
            if (wantRepo.isNotEmpty()) {
                val want = wantRepo
                wantRepo = ""
                val hit = p.firstOrNull { it.repo.equals(want, ignoreCase = true) }
                if (hit != null) open(hit) else toast("Belum ada project Vercel yang terhubung ke repo $want")
            }
        })
    }

    private fun open(p: VercelProject) {
        startActivity(
            Intent(this, VercelProjectActivity::class.java)
                .putExtra("id", p.id).putExtra("name", p.name)
                .putExtra("sub", listOf(p.framework, p.repo).filter { it.isNotEmpty() }.joinToString(" · "))
        )
    }
}
