package com.udun.github

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.ListView
import android.widget.TextView
import androidx.appcompat.app.AlertDialog

/**
 * Riwayat aktivitas (nama file lengkap, repo, tanggal + jam) sekaligus tempat backup.
 * Item ber-label BACKUP masih punya isi lamanya di server -> bisa dipulihkan ke repo atau diunduh.
 * Intent extra "repo" (opsional, "owner/nama") = tampilkan satu repo saja.
 */
class HistoryActivity : BaseActivity() {

    private val items = ArrayList<HistoryItem>()
    private lateinit var adapter: HistoryAdapter
    private lateinit var list: ListView
    private lateinit var search: EditText
    private lateinit var backupBtn: Button
    private lateinit var moreBtn: Button
    private lateinit var footer: android.widget.FrameLayout
    private lateinit var emptyView: View

    private var repo = ""
    private var query = ""
    private var backupOnly = false
    private var hasMore = false
    private var gen = 0 // naik tiap muat ulang, supaya hasil request lama diabaikan
    private var pendingSave: HistoryItem? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!Api.loggedIn) { goLogin(); return }
        setContentView(R.layout.activity_history)
        repo = intent.getStringExtra("repo") ?: ""

        list = findViewById(R.id.list)
        search = findViewById(R.id.searchInput)
        backupBtn = findViewById(R.id.backupOnlyBtn)
        // emptyView bawaan ListView tidak jalan kalau ada footer, jadi diatur manual di load().
        emptyView = findViewById(R.id.empty)
        emptyView.visibility = View.GONE
        findViewById<TextView>(R.id.scopeLabel).text = if (repo.isEmpty()) "Semua repo" else repo

        // Tombol "muat lagi" di ujung daftar.
        moreBtn = Button(this).apply {
            text = "MUAT LAGI"
            setBackgroundResource(R.drawable.bg_btn_paper)
            setTextColor(getColor(R.color.ink))
            typeface = android.graphics.Typeface.create("sans-serif-black", android.graphics.Typeface.NORMAL)
            setOnClickListener { load(more = true) }
        }
        footer = android.widget.FrameLayout(this).apply {
            setPadding(dp(16), dp(8), dp(11), dp(8))
            addView(moreBtn)
            visibility = View.GONE
        }
        list.addFooterView(footer, null, false)
        adapter = HistoryAdapter()
        list.adapter = adapter

        list.setOnItemClickListener { _, _, pos, _ -> items.getOrNull(pos)?.let { open(it) } }
        findViewById<Button>(R.id.backBtn).setOnClickListener { finish() }
        findViewById<Button>(R.id.clearBtn).setOnClickListener { clearHistoryFlow(repo) { load() } }
        list.setOnItemLongClickListener { _, _, pos, _ ->
            val h = items.getOrNull(pos) ?: return@setOnItemLongClickListener false
            deleteItem(h)
            true
        }

        backupBtn.alpha = 0.5f
        backupBtn.setOnClickListener {
            backupOnly = !backupOnly
            backupBtn.alpha = if (backupOnly) 1f else 0.5f
            load()
        }
        search.setOnEditorActionListener { _, action, ev ->
            if (action == EditorInfo.IME_ACTION_SEARCH || (ev != null && ev.keyCode == KeyEvent.KEYCODE_ENTER)) {
                query = search.text.toString().trim()
                load()
                true
            } else false
        }
        load()
    }

    private fun load(more: Boolean = false) {
        val my = if (more) gen else ++gen
        val before = if (more) items.lastOrNull()?.id ?: 0L else 0L
        task(work = { Api.history(repo, query, backupOnly, before) }, done = { page ->
            if (my != gen) return@task
            if (!more) items.clear()
            items.addAll(page.items)
            hasMore = page.hasMore
            footer.visibility = if (hasMore) View.VISIBLE else View.GONE
            emptyView.visibility = if (items.isEmpty()) View.VISIBLE else View.GONE
            adapter.notifyDataSetChanged()
        })
    }

    /* --------------------------- tampilan baris --------------------------- */

    private fun actionLabel(a: String) = when (a) {
        "add" -> "DITAMBAH"
        "update" -> "DIUBAH / DITIMPA"
        "delete" -> "DIHAPUS"
        "move" -> "DIPINDAH"
        "mkdir" -> "FOLDER BARU"
        "restore" -> "DIPULIHKAN"
        else -> a.uppercase()
    }

    private fun actionIcon(a: String) = when (a) {
        "add" -> R.drawable.ic_add
        "update" -> R.drawable.ic_edit
        "delete" -> R.drawable.ic_trash
        "move" -> R.drawable.ic_move
        "mkdir" -> R.drawable.ic_folder_add
        "restore" -> R.drawable.ic_restore
        else -> R.drawable.ic_file
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private inner class HistoryAdapter : ArrayAdapter<HistoryItem>(this@HistoryActivity, 0, items) {
        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val v = convertView ?: layoutInflater.inflate(R.layout.item_history, parent, false)
            val h = items[position]
            val icon = v.findViewById<ImageView>(R.id.icon)
            icon.setImageResource(actionIcon(h.action))
            icon.setColorFilter(getColor(R.color.ink))
            v.findViewById<TextView>(R.id.action).text = actionLabel(h.action)
            v.findViewById<TextView>(R.id.name).text =
                if (h.action == "move" && h.from.isNotEmpty()) "${h.from} → ${h.path}" else h.path
            v.findViewById<TextView>(R.id.sub).text =
                if (h.size > 0) "${h.repo} · ${Fmt.size(h.size)}" else h.repo
            v.findViewById<TextView>(R.id.time).text = Fmt.dateTime(h.t)
            val chip = v.findViewById<TextView>(R.id.chip)
            when {
                h.backup -> {
                    chip.text = "BACKUP"
                    chip.setBackgroundResource(R.drawable.bg_chip_ink)
                    chip.setTextColor(getColor(R.color.white))
                    chip.visibility = View.VISIBLE
                }
                h.gone == "expired" || h.gone == "quota" || h.gone == "cleared" -> {
                    chip.text = "BACKUP HABIS"
                    chip.setBackgroundResource(R.drawable.bg_chip_line)
                    chip.setTextColor(getColor(R.color.ink_soft))
                    chip.visibility = View.VISIBLE
                }
                else -> chip.visibility = View.GONE
            }
            chip.setPadding(dp(8), dp(3), dp(8), dp(3))
            return v
        }
    }

    /* ----------------------------- aksi item ------------------------------ */

    private fun detail(h: HistoryItem): String {
        val sb = StringBuilder()
        sb.append("File: ").append(h.path).append('\n')
        if (h.from.isNotEmpty()) sb.append("Asal: ").append(h.from).append('\n')
        sb.append("Repo: ").append(h.repo).append('\n')
        sb.append("Aksi: ").append(actionLabel(h.action)).append('\n')
        sb.append("Tanggal: ").append(Fmt.date(h.t)).append('\n')
        sb.append("Jam: ").append(Fmt.time(h.t))
        if (h.size > 0) sb.append("\nUkuran: ").append(Fmt.size(h.size))
        if (h.commit.isNotEmpty()) sb.append("\nCommit: ").append(h.commit.take(7))
        sb.append("\n\n").append(
            when {
                h.backup -> "Backup isi lama tersimpan (${Fmt.size(h.bsize)})."
                h.gone == "expired" -> "Backup sudah dihapus otomatis karena melewati masa simpan."
                h.gone == "quota" -> "Backup dibuang karena kuota penyimpanan penuh."
                h.gone == "cleared" -> "Backup sudah kamu bersihkan."
                h.gone == "toobig" -> "File terlalu besar untuk di-backup."
                h.action == "add" || h.action == "mkdir" -> "Tidak ada isi lama yang perlu di-backup."
                else -> "Tidak ada backup untuk entri ini."
            }
        )
        return sb.toString()
    }

    private fun open(h: HistoryItem) {
        val showDetail = {
            AlertDialog.Builder(this).setTitle("Detail").setMessage(detail(h)).setPositiveButton("OK", null).show()
            Unit
        }
        val name = h.path.substringAfterLast('/')
        if (!h.backup) {
            iconMenu(
                name,
                listOf(
                    R.drawable.ic_info to "Detail",
                    R.drawable.ic_trash to "Hapus dari riwayat",
                ),
            ) { w ->
                when (w) {
                    0 -> showDetail()
                    1 -> deleteItem(h)
                }
            }.show()
            return
        }
        iconMenu(
            name,
            listOf(
                R.drawable.ic_restore to "Pulihkan ke repo",
                R.drawable.ic_download to "Unduh file backup",
                R.drawable.ic_info to "Detail",
                R.drawable.ic_trash to "Hapus dari riwayat",
            ),
        ) { w ->
            when (w) {
                0 -> restore(h)
                1 -> pickSaveLocation(h)
                2 -> showDetail()
                3 -> deleteItem(h)
            }
        }.show()
    }

    /** Hapus satu catatan (dan backup-nya, kalau ada) dari riwayat. File di GitHub tidak berubah. */
    private fun deleteItem(h: HistoryItem) {
        val msg = "Hapus catatan ini dari riwayat?\n\n${h.path}\n${Fmt.dateTime(h.t)}" +
            if (h.backup) "\n\nBackup isi lamanya ikut dihapus dan tidak bisa dipulihkan lagi." else ""
        confirm("Hapus dari riwayat", msg, "Hapus") {
            task(work = { Api.deleteHistoryItem(h.id) }, done = {
                items.remove(h)
                emptyView.visibility = if (items.isEmpty() && !hasMore) View.VISIBLE else View.GONE
                adapter.notifyDataSetChanged()
                toast("Dihapus dari riwayat")
            })
        }
    }

    private fun restore(h: HistoryItem) {
        val msg = "Kembalikan ${h.path} di ${h.repo} ke isi backup ${Fmt.dateTime(h.t)}?\n\n" +
            "Kalau file itu sekarang ada di repo, isinya ditimpa. Isi yang sekarang di-backup dulu, jadi bisa dibatalkan lewat Riwayat."
        confirm("Pulihkan file", msg, "Pulihkan") {
            task(work = { Api.restoreBackup(h.id) }, done = {
                toast("Dipulihkan: ${h.path.substringAfterLast('/')}")
                load()
            })
        }
    }

    private fun pickSaveLocation(h: HistoryItem) {
        pendingSave = h
        val i = Intent(Intent.ACTION_CREATE_DOCUMENT)
        i.addCategory(Intent.CATEGORY_OPENABLE)
        i.type = "application/octet-stream"
        i.putExtra(Intent.EXTRA_TITLE, h.path.substringAfterLast('/'))
        startActivityForResult(i, RC_SAVE)
    }

    private fun saveTo(uri: Uri) {
        val h = pendingSave ?: return
        pendingSave = null
        task(work = {
            val out = contentResolver.openOutputStream(uri) ?: throw Exception("Ga bisa nulis ke lokasi itu")
            out.use { Api.downloadBackup(h.id, it) }
        }, done = { toast("Tersimpan") })
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == RC_SAVE && resultCode == RESULT_OK) data?.data?.let { saveTo(it) }
    }

    companion object {
        private const val RC_SAVE = 211
    }
}
