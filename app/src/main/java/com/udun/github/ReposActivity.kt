package com.udun.github

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.ImageButton
import android.widget.ListView
import android.widget.TextView
import androidx.appcompat.app.AlertDialog

class ReposActivity : BaseActivity() {

    private var repos: List<Repo> = emptyList()
    private lateinit var list: ListView
    private lateinit var empty: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!Api.loggedIn) { goLogin(); return }
        setContentView(R.layout.activity_repos)

        list = findViewById(R.id.list)
        empty = findViewById(R.id.empty)
        list.emptyView = empty
        refreshLabel()
        findViewById<TextView>(R.id.userLabel).setOnClickListener { accountMenu() }

        list.setOnItemClickListener { _, _, pos, _ -> open(repos[pos]) }
        list.setOnItemLongClickListener { _, _, pos, _ -> repoMenu(repos[pos]); true }

        findViewById<ImageButton>(R.id.newRepoBtn).setOnClickListener { newRepo() }
        findViewById<android.widget.Button>(R.id.reportBtn).setOnClickListener {
            startActivity(Intent(this, ReportActivity::class.java))
        }
        findViewById<android.widget.Button>(R.id.historyBtn).setOnClickListener {
            startActivity(Intent(this, HistoryActivity::class.java))
        }
        findViewById<android.widget.Button>(R.id.vercelBtn).setOnClickListener {
            startActivity(Intent(this, VercelActivity::class.java))
        }
        findViewById<android.widget.Button>(R.id.actionsBtn).setOnClickListener {
            startActivity(Intent(this, ActionsActivity::class.java))
        }
        findViewById<ImageButton>(R.id.infoBtn).setOnClickListener {
            startActivity(Intent(this, InfoActivity::class.java))
        }
        findViewById<ImageButton>(R.id.chatBtn).setOnClickListener {
            startActivity(Intent(this, ChatActivity::class.java))
        }
        findViewById<ImageButton>(R.id.logoutBtn).setOnClickListener { logoutCurrent() }
    }

    private fun refreshLabel() {
        val n = Api.accountNames.size
        findViewById<TextView>(R.id.userLabel).text =
            "Login sebagai @${Api.userLogin}" + (if (n > 1) " · $n akun" else "") + " · ganti akun"
    }

    /** Menu akun ala WhatsApp: pilih akun, tambah akun, atau keluar dari akun ini. */
    private fun accountMenu() {
        val names = Api.accountNames
        val me = Api.userLogin
        val entries = ArrayList<Pair<Int, String>>()
        names.forEach {
            entries.add((if (it.equals(me, true)) R.drawable.ic_check else R.drawable.ic_arrow_forward) to "@$it")
        }
        entries.add(R.drawable.ic_add to "Tambah akun")
        entries.add(R.drawable.ic_logout to "Keluar dari @$me")
        iconMenu("Akun GitHub", entries) { w ->
            when {
                w < names.size -> if (!names[w].equals(me, true) && Api.switchTo(names[w])) restartForAccount()
                w == names.size -> startActivity(Intent(this, LoginActivity::class.java).putExtra("add", true))
                else -> logoutCurrent()
            }
        }.show()
    }

    /** Buka ulang daftar repo untuk akun aktif yang baru (halaman lain dibuang, datanya milik akun sebelumnya). */
    private fun restartForAccount() {
        startActivity(
            Intent(this, ReposActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        )
        finish()
    }

    private fun logoutCurrent() {
        val others = Api.accountNames.filter { !it.equals(Api.userLogin, true) }
        val msg = if (others.isEmpty()) "Session dihapus dan kamu harus masukin GitHub token lagi."
        else "Akun @${Api.userLogin} dikeluarkan dari HP ini (session-nya dihapus). Akun lain tetap login, kamu pindah ke @${others.first()}."
        confirm("Keluar", msg, "Keluar") {
            task(work = { Api.logout() }, done = { goLogin() })
        }
    }

    override fun onResume() {
        super.onResume()
        if (Api.loggedIn) load()
    }

    private fun load() {
        task(work = { Api.repos() }, done = { r ->
            repos = r
            list.adapter = RepoAdapter(r)
        })
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private inner class RepoAdapter(private val data: List<Repo>) :
        ArrayAdapter<Repo>(this@ReposActivity, 0, data) {
        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val v = convertView ?: layoutInflater.inflate(R.layout.item_repo, parent, false)
            val r = data[position]
            v.findViewById<TextView>(R.id.chapter).text = "#" + (position + 1).toString().padStart(2, '0')
            v.findViewById<TextView>(R.id.name).text = r.name
            v.findViewById<TextView>(R.id.sub).text = r.fullName
            val chip = v.findViewById<TextView>(R.id.chip)
            if (r.isPrivate) {
                chip.text = "PRIVAT"
                chip.setBackgroundResource(R.drawable.bg_chip_ink)
                chip.setTextColor(getColor(R.color.white))
            } else {
                chip.text = "PUBLIK"
                chip.setBackgroundResource(R.drawable.bg_chip_line)
                chip.setTextColor(getColor(R.color.ink))
            }
            chip.setPadding(dp(8), dp(3), dp(8), dp(3))
            return v
        }
    }

    private fun open(r: Repo) {
        val i = Intent(this, BrowseActivity::class.java)
        i.putExtra("owner", r.owner)
        i.putExtra("name", r.name)
        startActivity(i)
    }

    private fun repoMenu(r: Repo) {
        iconMenu(
            r.fullName,
            listOf(
                R.drawable.ic_folder to "Buka",
                R.drawable.ic_actions to "Actions repo ini (run, log, hapus log)",
                R.drawable.ic_history to "Riwayat & backup repo ini",
                R.drawable.ic_report to "Laporan repo ini",
                R.drawable.ic_vercel to "Project Vercel repo ini (env & log)",
                R.drawable.ic_trash to "Hapus repo permanen",
            ),
        ) { which ->
            when (which) {
                0 -> open(r)
                1 -> openActions(r)
                2 -> startActivity(Intent(this, HistoryActivity::class.java).putExtra("repo", r.fullName))
                3 -> startActivity(Intent(this, ReportActivity::class.java).putExtra("repo", r.fullName))
                4 -> startActivity(Intent(this, VercelActivity::class.java).putExtra("repo", r.fullName))
                else -> deleteRepo(r)
            }
        }.show()
    }

    private fun openActions(r: Repo) {
        startActivity(
            Intent(this, ActionsActivity::class.java)
                .putExtra("owner", r.owner).putExtra("name", r.name)
        )
    }

    private fun deleteRepo(r: Repo) {
        askText(
            "Hapus repo PERMANEN",
            r.name,
            message = "Semua file + riwayat commit ilang dan ga bisa dibalikin. Ketik nama repo persis: ${r.name}\n" +
                "(Token butuh scope delete_repo.)",
        ) { typed ->
            if (typed != r.name) { toast("Nama repo ga cocok, batal"); return@askText }
            task(work = { Api.deleteRepo(r) }, done = { toast("Repo ${r.name} dihapus"); load() })
        }
    }

    private fun newRepo() {
        askText("Repo baru", "nama-repo") { name ->
            if (name.isEmpty()) return@askText
            iconMenu(
                "Jenis repo",
                listOf(R.drawable.ic_lock to "Privat", R.drawable.ic_globe to "Publik"),
            ) { which ->
                task(work = { Api.createRepo(name, which == 0) }, done = { toast("Repo $name dibuat"); load() })
            }.show()
        }
    }
}
