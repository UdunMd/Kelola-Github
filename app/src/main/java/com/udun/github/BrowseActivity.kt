package com.udun.github

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import java.io.File
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.ImageButton
import android.widget.EditText
import android.widget.ImageView
import android.widget.ListView
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AlertDialog
import android.os.Handler
import android.os.Looper
import android.content.Context
import android.text.InputFilter
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class BrowseActivity : BaseActivity() {

    private companion object {
        const val RC_PICK_FILES = 101
        const val RC_PICK_ZIP = 102
        const val RC_SAVE = 103
        const val MAX_EDIT_BYTES = 512 * 1024
        const val MAX_UPLOAD_BYTES = 95L * 1024 * 1024
        const val REFRESH_MS = 10_000L
    }

    private lateinit var owner: String
    private lateinit var repoName: String
    private var branch = "main"
    private var path = ""
    private val items = ArrayList<Item>()
    private lateinit var adapter: ItemAdapter
    private lateinit var pathLabel: TextView
    private lateinit var upBtn: View
    private val ui = Handler(Looper.getMainLooper())
    private var started = false
    private var refreshing = false
    private val ticker = object : Runnable {
        override fun run() {
            autoRefresh()
            ui.postDelayed(this, REFRESH_MS)
        }
    }
    private lateinit var selBar: View
    private lateinit var selCount: TextView

    // staging: perubahan yang dikumpulin dulu, baru dikirim sebagai SATU commit
    private class Staged(val path: String, val uri: Uri?, val size: Long, val delete: Boolean, val dir: Boolean = false)
    private val staged = LinkedHashMap<String, Staged>()
    private lateinit var stageBar: View
    private lateinit var stageCount: TextView
    private val prefs by lazy { getSharedPreferences("udun_ui", Context.MODE_PRIVATE) }

    // proses latar belakang (JobService): strip status + refresh pas selesai
    private lateinit var bgStatus: TextView
    private var bgWasBusy = false
    private var notifAsked = false
    private val statusTick = object : Runnable {
        override fun run() {
            renderBg()
            if (JobService.busy) ui.postDelayed(this, 1000)
        }
    }

    // dialog proses dapat tombol "Latar belakang"
    override val bgRepo: Pair<String, String>?
        get() = if (::owner.isInitialized && ::repoName.isInitialized) owner to repoName else null

    // mode pilih banyak: path item yang dipilih
    private val selected = LinkedHashSet<String>()
    private val selecting: Boolean get() = selected.isNotEmpty()

    // yang lagi nunggu pilihan lokasi simpan (CreateDocument)
    private var pendingSaveFile: String? = null
    private var pendingSaveJob: String? = null
    // zip yang lagi nunggu dipilih mode-nya
    private var pendingZip: Pair<String, ByteArray>? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!Api.loggedIn) { goLogin(); return }
        owner = intent.getStringExtra("owner") ?: run { finish(); return }
        repoName = intent.getStringExtra("name") ?: run { finish(); return }
        setContentView(R.layout.activity_browse)

        pathLabel = findViewById(R.id.pathLabel)
        upBtn = findViewById(R.id.upFolderBtn)
        selBar = findViewById(R.id.selBar)
        selCount = findViewById(R.id.selCount)
        bgStatus = findViewById(R.id.bgStatus)
        stageBar = findViewById(R.id.stageBar)
        stageCount = findViewById(R.id.stageCount)
        findViewById<Button>(R.id.stageCommitBtn).setOnClickListener { openStageCommit() }
        findViewById<Button>(R.id.stageClearBtn).setOnClickListener {
            confirm("Kosongkan staging", "Buang ${staged.size} perubahan yang belum di-commit?", "Buang") {
                staged.clear()
                refreshStageBar()
            }
        }
        val list = findViewById<ListView>(R.id.list)
        list.emptyView = findViewById(R.id.empty)
        adapter = ItemAdapter()
        list.adapter = adapter

        list.setOnItemClickListener { _, _, pos, _ ->
            val it = items[pos]
            if (selecting) toggle(it)
            else if (it.isDir) { path = it.path; load() } else fileMenu(it)
        }
        list.setOnItemLongClickListener { _, _, pos, _ ->
            val it = items[pos]
            toggle(it) // tahan lama = mulai / lanjut pilih banyak
            true
        }

        findViewById<ImageButton>(R.id.upFolderBtn).setOnClickListener { goUp() }
        findViewById<ImageButton>(R.id.addBtn).setOnClickListener { showAddMenu(it) }
        findViewById<ImageButton>(R.id.closeBtn).setOnClickListener { leave { goRepos() } }
        findViewById<Button>(R.id.selActionBtn).setOnClickListener {
            val it = items.firstOrNull { i -> i.path in selected } ?: return@setOnClickListener
            clearSelection()
            if (it.isDir) folderMenu(it) else fileMenu(it)
        }
        findViewById<Button>(R.id.selAllBtn).setOnClickListener { selectAll() }
        findViewById<Button>(R.id.selCancelBtn).setOnClickListener { clearSelection() }
        findViewById<Button>(R.id.selDeleteBtn).setOnClickListener { deleteSelected() }
        findViewById<ImageButton>(R.id.archiveBtn).setOnClickListener { downloadRepo() }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (selecting) clearSelection()
                else if (path.isNotEmpty()) goUp() else leave { finish() }
            }
        })

        load()
    }

    override fun onResume() {
        super.onResume()
        if (started) autoRefresh() // balik dari app lain / layar mati -> segarkan
        started = true
        ui.removeCallbacks(ticker)
        ui.postDelayed(ticker, REFRESH_MS)
        watchBg()
    }

    override fun onPause() {
        ui.removeCallbacks(ticker)
        ui.removeCallbacks(statusTick)
        super.onPause()
    }

    /* ----------------------- proses latar belakang ----------------------- */

    private fun watchBg() {
        ui.removeCallbacks(statusTick)
        ui.post(statusTick)
    }

    /** Strip status di atas daftar file; kalau proses baru selesai -> segarkan daftar + tampilkan ringkasan. */
    private fun renderBg() {
        if (isFinishing || isDestroyed) return
        val busyNow = JobService.busy
        val s = JobService.status
        bgStatus.visibility = if (busyNow && s.isNotEmpty()) View.VISIBLE else View.GONE
        bgStatus.text = s
        if (bgWasBusy && !busyNow) {
            load()
            JobService.takeSummary()?.let {
                AlertDialog.Builder(this).setTitle("Proses latar belakang selesai").setMessage(it)
                    .setPositiveButton("OK", null).show()
            }
        }
        bgWasBusy = busyNow
    }

    /** Android 13+: minta izin notifikasi sekali, supaya progress di latar belakang kelihatan. */
    private fun askNotifPermission() {
        if (notifAsked || Build.VERSION.SDK_INT < 33) return
        notifAsked = true
        if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 778)
        }
    }

    /** Refresh diam-diam (tanpa loading / dialog error), dilewati kalau lagi pilih banyak. */
    private fun autoRefresh() {
        if (selecting || refreshing || isFinishing || isDestroyed) return
        val reqPath = path
        refreshing = true
        pool.execute {
            val res = try { Api.tree(owner, repoName, reqPath) } catch (e: Exception) { e }
            runOnUiThread {
                refreshing = false
                if (isFinishing || isDestroyed) return@runOnUiThread
                when (res) {
                    is TreeResult -> if (reqPath == path && !selecting && res.items != items) {
                        branch = res.branch
                        items.clear()
                        items.addAll(res.items)
                        refreshSelection()
                        pathLabel.text = "$owner/$repoName · $branch\n/${path}"
                    }
                    is ApiException -> if (res.authLost) onError(res)
                    else -> Unit // gagal sementara (sinyal jelek): abaikan, coba lagi nanti
                }
            }
        }
    }

    /* --------------------------- helpers --------------------------- */

    /** Pesan commit selalu kosong -> server bikin otomatis. */
    private fun msg(): String = ""

    private fun join(dir: String, name: String): String =
        if (dir.isEmpty()) name else "$dir/$name"

    private fun goUp() {
        if (path.isEmpty()) { finish(); return }
        path = path.substringBeforeLast('/', "")
        load()
    }

    private fun load() {
        upBtn.visibility = if (path.isEmpty()) View.GONE else View.VISIBLE
        task(work = { Api.tree(owner, repoName, path) }, done = { t ->
            branch = t.branch
            items.clear()
            items.addAll(t.items)
            selected.retainAll(items.map { i -> i.path }.toSet())
            refreshSelection()
            pathLabel.text = "$owner/$repoName · $branch\n/${path}"
        })
    }

    private fun humanSize(n: Long): String = when {
        n < 1024 -> "$n B"
        n < 1024 * 1024 -> String.format("%.1f KB", n / 1024.0)
        else -> String.format("%.1f MB", n / 1048576.0)
    }

    private fun displayName(uri: Uri): String {
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) {
                val n = c.getString(0)
                if (!n.isNullOrBlank()) return n
            }
        }
        return uri.lastPathSegment?.substringAfterLast('/') ?: "file"
    }

    private fun readUri(uri: Uri): ByteArray =
        contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: throw Exception("Ga bisa baca file")

    private fun afterJob(title: String) = { j: Job ->
        showJobSummary(j, title)
        load()
    }

    /* ---------------------------- adapter -------------------------- */

    private inner class ItemAdapter : ArrayAdapter<Item>(this@BrowseActivity, 0, items) {
        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val v = convertView ?: layoutInflater.inflate(R.layout.item_row, parent, false)
            val item = items[position]
            val icon = v.findViewById<ImageView>(R.id.icon)
            val panel = v.findViewById<View>(R.id.rowPanel)
            if (item.path in selected) {
                icon.setImageResource(R.drawable.ic_check)
                icon.imageTintList = android.content.res.ColorStateList.valueOf(ContextCompat.getColor(context, R.color.white))
                icon.setBackgroundResource(R.drawable.bg_chip_ink)
                panel.setBackgroundResource(R.drawable.bg_panel_selected)
            } else {
                icon.setImageResource(if (item.isDir) R.drawable.ic_folder else R.drawable.ic_file)
                icon.imageTintList = android.content.res.ColorStateList.valueOf(ContextCompat.getColor(context, R.color.ink))
                icon.setBackgroundResource(R.drawable.bg_icon_box)
                panel.setBackgroundResource(R.drawable.bg_panel)
            }
            v.findViewById<TextView>(R.id.name).text = item.name
            v.findViewById<TextView>(R.id.sub).text = if (item.isDir) "folder" else humanSize(item.size)
            return v
        }
    }

    /* ------------------------ + menu & navigasi -------------------- */

    private fun showAddMenu(anchor: View) {
        iconMenu(
            null,
            listOf(
                R.drawable.ic_folder_add to "Folder baru",
                R.drawable.ic_file to "Pilih file (staging, 1 commit)",
                R.drawable.ic_zip to "Upload zip",
            ),
        ) { which ->
            when (which) {
                0 -> makeFolder()
                1 -> pickFiles()
                2 -> pickZip()
            }
        }.show()
    }

    /** Tombol X: balik ke daftar repo (halaman repo). */
    private fun goRepos() {
        startActivity(
            Intent(this, ReposActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        )
        finish()
    }

    /* --------------------------- pilih banyak ---------------------- */

    private fun toggle(it: Item) {
        if (!selected.remove(it.path)) selected.add(it.path)
        refreshSelection()
    }

    private fun selectAll() {
        if (selected.size == items.size) selected.clear() else items.forEach { selected.add(it.path) }
        refreshSelection()
    }

    private fun clearSelection() {
        selected.clear()
        refreshSelection()
    }

    private fun refreshSelection() {
        selBar.visibility = if (selecting) View.VISIBLE else View.GONE
        selCount.text = "${selected.size} dipilih"
        // satu item terpilih -> tombol MENU buat download / edit / rename
        findViewById<View>(R.id.selActionBtn).visibility = if (selected.size == 1) View.VISIBLE else View.GONE
        adapter.notifyDataSetChanged()
    }

    private fun deleteSelected() {
        val targets = items.filter { it.path in selected }
        if (targets.isEmpty()) return
        val dirs = targets.count { it.isDir }
        val warn = StringBuilder("Hapus ${targets.size} item?")
        if (dirs > 0) warn.append("\n\n$dirs folder akan dihapus beserta SELURUH isinya.")
        warn.append("\n\nSemuanya dihapus dalam 1 commit (1 build), bukan satu-satu.")
        AlertDialog.Builder(this).setTitle("Hapus yang dipilih").setMessage(warn.toString())
            .setPositiveButton("Hapus") { _, _ ->
                commitDialog("Hapus ${targets.size} item", targets.joinToString("\n") { "− ${it.path}${if (it.isDir) "/" else ""}" }, "Hapus") { message, skip ->
                    task(work = { Api.deletePaths(owner, repoName, targets.map { t -> t.path }, message, skip) }, done = { id ->
                        selected.clear()
                        runJob(id, "Hapus item", afterJob("Dihapus"))
                    })
                }
            }
            .setNeutralButton("Masuk staging") { _, _ ->
                for (t in targets) staged[t.path] = Staged(t.path, null, 0, true, t.isDir)
                selected.clear()
                refreshSelection()
                refreshStageBar()
            }
            .setNegativeButton("Batal", null).show()
    }

    /* ------------------------- menu file/folder -------------------- */

    private fun fileMenu(it: Item) {
        iconMenu(
            it.name,
            listOf(
                R.drawable.ic_download to "Download",
                R.drawable.ic_edit to "Edit isi (teks)",
                R.drawable.ic_move to "Rename / Pindah",
                R.drawable.ic_trash to "Hapus",
            ),
        ) { w ->
                when (w) {
                    0 -> saveFilePicker(it)
                    1 -> editFile(it)
                    2 -> renameItem(it)
                    3 -> confirm("Hapus file", "Hapus ${it.path}?", "Hapus") {
                        task(work = { Api.deleteFile(owner, repoName, it.path, msg()) },
                            done = { toast("Dihapus"); load() })
                    }
                }
            }.show()
    }

    private fun folderMenu(it: Item) {
        iconMenu(
            it.name,
            listOf(R.drawable.ic_move to "Rename / Pindah", R.drawable.ic_trash to "Hapus folder + isinya"),
        ) { w ->
                if (w == 0) renameItem(it)
                else confirm("Hapus folder", "Hapus ${it.path}/ beserta SELURUH isinya?", "Hapus") {
                    task(work = { Api.deleteFolder(owner, repoName, it.path, msg()) }, done = { id ->
                        runJob(id, "Hapus folder", afterJob("Folder dihapus"))
                    })
                }
            }.show()
    }

    private fun renameItem(it: Item) {
        askText("Rename / Pindah", "path baru", it.path) { to ->
            if (to.isEmpty() || to == it.path) return@askText
            task(work = { Api.move(owner, repoName, it.path, to, msg()) }, done = { jobId ->
                if (jobId == null) { toast("Dipindah"); load() }
                else runJob(jobId, "Pindah folder", afterJob("Folder dipindah"))
            })
        }
    }

    private fun editFile(it: Item) {
        if (it.size > MAX_EDIT_BYTES) { toast("File kegedean buat diedit di HP (maks 512 KB)"); return }
        task(work = { Api.readFile(owner, repoName, it.path) }, done = { bytes ->
            if (bytes.any { b -> b.toInt() == 0 }) { toast("File ini bukan teks"); return@task }
            val et = EditText(this)
            et.setText(String(bytes, Charsets.UTF_8))
            et.typeface = Typeface.MONOSPACE
            et.textSize = 13f
            et.gravity = Gravity.TOP or Gravity.START
            et.minLines = 10
            et.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or
                InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            AlertDialog.Builder(this).setTitle(it.name).setView(et)
                .setPositiveButton("Simpan") { _, _ ->
                    val data = et.text.toString().toByteArray(Charsets.UTF_8)
                    task(work = { Api.upload(owner, repoName, it.path, data, msg()) },
                        done = { toast("Tersimpan"); load() })
                }
                .setNegativeButton("Batal", null).show()
        })
    }

    private fun makeFolder() {
        askText("Folder baru", "nama (boleh api/v2)") { name ->
            if (name.isEmpty()) return@askText
            val target = join(path, name.trim('/'))
            task(work = { Api.mkdir(owner, repoName, target, msg()) }, done = {
                path = target.trim('/')
                toast("Folder dibuat")
                load()
            })
        }
    }

    /* ------------------------ upload file biasa -------------------- */

    private fun pickFiles() {
        val i = Intent(Intent.ACTION_OPEN_DOCUMENT)
        i.addCategory(Intent.CATEGORY_OPENABLE)
        i.type = "*/*"
        i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
        startActivityForResult(i, RC_PICK_FILES)
    }

    /** File yang dipilih dikumpulin ke staging (BELUM dikirim). Dikirim sekaligus jadi 1 commit. */
    private fun stageUris(uris: List<Uri>) {
        if (uris.isEmpty()) return
        val dir = path
        val tooBig = ArrayList<String>()
        for ((idx, uri) in uris.withIndex()) {
            val name = try { displayName(uri) } catch (e: Exception) { "file${idx + 1}" }
            val size = try { uriSize(uri) } catch (e: Exception) { 0L }
            if (size > MAX_UPLOAD_BYTES) { tooBig.add(name); continue }
            val target = join(dir, name)
            staged[target] = Staged(target, uri, size, false)
        }
        refreshStageBar()
        if (tooBig.isNotEmpty()) toast("Dilewati (maks 95 MB): ${tooBig.joinToString(", ")}")
        openStageCommit()
    }

    private fun uriSize(uri: Uri): Long {
        contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { c ->
            if (c.moveToFirst() && !c.isNull(0)) return c.getLong(0)
        }
        return 0L
    }

    private fun refreshStageBar() {
        stageBar.visibility = if (staged.isEmpty()) View.GONE else View.VISIBLE
        val dels = staged.values.count { it.delete }
        val adds = staged.size - dels
        val t = ArrayList<String>()
        if (adds > 0) t.add("$adds file")
        if (dels > 0) t.add("$dels dihapus")
        stageCount.text = "Staging: ${t.joinToString(" · ")}\nbelum di-commit"
    }

    private fun stageSummary(): String {
        val sb = StringBuilder()
        for (st in staged.values) {
            if (st.delete) sb.append("− ").append(st.path).append(if (st.dir) "/  (folder + isinya)" else "").append('\n')
            else sb.append("+ ").append(st.path).append("  ").append(humanSize(st.size)).append('\n')
        }
        return sb.toString().trimEnd()
    }

    private fun openStageCommit() {
        if (staged.isEmpty()) return
        val dels = staged.values.count { it.delete }
        val adds = staged.size - dels
        val head = "$adds file tambah/timpa, $dels hapus. Semuanya jadi 1 commit.\n\n"
        commitDialog(
            "Commit ${staged.size} perubahan", head + stageSummary(), "Commit",
            neutral = "Tambah file" to { pickFiles() },
        ) { message, skip -> commitStaged(message, skip) }
    }

    /** Gabung semua perubahan staging jadi 1 zip sementara -> server bikin SATU commit. */
    private fun commitStaged(message: String, skip: Boolean) {
        val changes = staged.values.toList()
        askNotifPermission()
        task(work = {
            val dir = File(cacheDir, "pending-zip").apply { mkdirs() }
            val f = File(dir, "c${System.currentTimeMillis()}.zip")
            try {
                ZipOutputStream(f.outputStream().buffered()).use { zo ->
                    val dels = changes.filter { c -> c.delete }
                    if (dels.isNotEmpty()) {
                        zo.putNextEntry(ZipEntry("__udun_deletes__.txt"))
                        zo.write(dels.joinToString("\n") { d -> d.path }.toByteArray(Charsets.UTF_8))
                        zo.closeEntry()
                    }
                    for (c in changes) {
                        if (c.delete) continue
                        val ins = contentResolver.openInputStream(c.uri!!) ?: throw Exception("Ga bisa baca ${c.path}")
                        ins.use { src ->
                            zo.putNextEntry(ZipEntry(c.path))
                            src.copyTo(zo, 64 * 1024)
                            zo.closeEntry()
                        }
                    }
                }
                if (f.length() > MAX_UPLOAD_BYTES) throw Exception("Total perubahan kegedean (maks 95 MB per commit). Kurangi file-nya.")
            } catch (e: Exception) {
                f.delete()
                throw e
            }
            f
        }, done = { f ->
            try {
                JobService.startZip(this, owner, repoName, "commit", "perubahan.zip", "", message, skip, f)
                staged.clear()
                refreshStageBar()
                toast("Commit diproses di latar belakang. Pantau lewat notifikasi.")
                watchBg()
            } catch (e: Exception) {
                f.delete()
                onError(e)
            }
        })
    }

    /** Kalau masih ada staging, tanya dulu sebelum keluar supaya perubahan ga hilang diam-diam. */
    private fun leave(action: () -> Unit) {
        if (staged.isEmpty()) { action(); return }
        confirm("Ada perubahan belum di-commit", "${staged.size} perubahan di staging akan hilang kalau keluar.", "Keluar & buang") {
            staged.clear()
            action()
        }
    }

    /**
     * Dialog opsi commit: ringkasan perubahan + kolom pesan commit + toggle skip build.
     * [neutral] = tombol tambahan (mis. "Tambah file"). Pilihan skip build diingat.
     */
    private fun commitDialog(
        title: String, summary: String, positive: String,
        neutral: Pair<String, () -> Unit>? = null,
        onOk: (message: String, skip: Boolean) -> Unit,
    ) {
        val dp = resources.displayMetrics.density
        val pad = (20 * dp).toInt()
        val box = android.widget.LinearLayout(this)
        box.orientation = android.widget.LinearLayout.VERTICAL
        box.setPadding(pad, pad / 2, pad, 0)

        val tv = TextView(this)
        tv.text = summary
        tv.typeface = Typeface.MONOSPACE
        tv.textSize = 12f
        tv.setTextColor(ContextCompat.getColor(this, R.color.ink))
        val sv = android.widget.ScrollView(this)
        sv.addView(tv)
        val lines = summary.lines().size
        val h = minOf((lines * 18 + 12) * dp, 200 * dp).toInt()
        box.addView(sv, android.widget.LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, h))

        val et = EditText(this)
        et.hint = "Pesan commit (kosong = otomatis)"
        et.filters = arrayOf(InputFilter.LengthFilter(200))
        et.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        box.addView(et)

        val cb = android.widget.CheckBox(this)
        cb.text = "Skip build (tambah [skip ci] di pesan)"
        cb.isChecked = prefs.getBoolean("skip_build", false)
        box.addView(cb)

        val b = AlertDialog.Builder(this).setTitle(title).setView(box)
            .setPositiveButton(positive) { _, _ ->
                prefs.edit().putBoolean("skip_build", cb.isChecked).apply()
                onOk(et.text.toString().trim(), cb.isChecked)
            }
            .setNegativeButton("Batal", null)
        if (neutral != null) b.setNeutralButton(neutral.first) { _, _ -> neutral.second() }
        b.show()
    }

    /* ------------------------------ ZIP ----------------------------- */

    private fun pickZip() {
        val i = Intent(Intent.ACTION_OPEN_DOCUMENT)
        i.addCategory(Intent.CATEGORY_OPENABLE)
        i.type = "*/*"
        i.putExtra(
            Intent.EXTRA_MIME_TYPES,
            arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream")
        )
        startActivityForResult(i, RC_PICK_ZIP)
    }

    private fun askZipMode(name: String, bytes: ByteArray) {
        val base = name.removeSuffix(".zip").removeSuffix(".ZIP")
        val labels = listOf(
            R.drawable.ic_upload to "Deploy: sinkron repo = zip (cuma file baru/berubah, file lama yang ga ada di zip dihapus; semuanya 1 commit)",
            R.drawable.ic_folder_add to "Ekstrak ke folder baru: ${join(path, base)}/",
            R.drawable.ic_download to "Ekstrak ke root repo, tanpa hapus apa pun",
        )
        iconMenu("Mode untuk $name", labels) { w ->
                when (w) {
                    0 -> confirm(
                        "Deploy — bahaya",
                        "File di repo yang TIDAK ada di zip akan dihapus (setelah upload sukses semua). Lanjut?",
                        "Deploy",
                    ) { zipOptions("deploy", name, "", bytes) }
                    1 -> zipOptions("folder", name, join(path, base), bytes)
                    else -> zipOptions("root", name, "", bytes)
                }
            }.setNegativeButton("Batal", null).show()
    }

    /** Pesan commit + skip build dulu, baru zip dikirim. Berapa pun isi zip, hasilnya 1 commit. */
    private fun zipOptions(mode: String, name: String, folder: String, bytes: ByteArray) {
        commitDialog("Opsi commit", "Zip: $name\nSemua isinya jadi 1 commit (1 build).", "Mulai") { message, skip ->
            startZip(mode, name, folder, bytes, message, skip)
        }
    }

    /** Zip diproses JobService (upload + pantau + notifikasi), jadi aman ditinggal / layar dimatiin. */
    private fun startZip(mode: String, name: String, folder: String, bytes: ByteArray, message: String, skip: Boolean) {
        askNotifPermission()
        task(work = {
            val dir = File(cacheDir, "pending-zip").apply { mkdirs() }
            File(dir, "z${System.currentTimeMillis()}.zip").also { it.writeBytes(bytes) }
        }, done = { f ->
            try {
                JobService.startZip(this, owner, repoName, mode, name, folder, message, skip, f)
                toast("Diproses di latar belakang. Boleh ditinggal, pantau lewat notifikasi.")
                watchBg()
            } catch (e: Exception) {
                f.delete()
                onError(e)
            }
        })
    }

    /* --------------------------- download -------------------------- */

    private fun saveFilePicker(it: Item) {
        pendingSaveFile = it.path
        pendingSaveJob = null
        val i = Intent(Intent.ACTION_CREATE_DOCUMENT)
        i.addCategory(Intent.CATEGORY_OPENABLE)
        i.type = "application/octet-stream"
        i.putExtra(Intent.EXTRA_TITLE, it.name)
        startActivityForResult(i, RC_SAVE)
    }

    private fun downloadRepo() {
        task(work = { Api.startArchive(owner, repoName) }, done = { id ->
            bgSaveName = "$repoName-$branch.zip"
            runJob(id, "Kumpulin isi repo") { j ->
                if (j.status == "done" && j.hasResult) {
                    pendingSaveJob = id
                    pendingSaveFile = null
                    val i = Intent(Intent.ACTION_CREATE_DOCUMENT)
                    i.addCategory(Intent.CATEGORY_OPENABLE)
                    i.type = "application/zip"
                    i.putExtra(Intent.EXTRA_TITLE, "$repoName-$branch.zip")
                    startActivityForResult(i, RC_SAVE)
                } else {
                    showJobSummary(j)
                }
            }
        })
    }

    private fun saveTo(uri: Uri) {
        val file = pendingSaveFile
        val job = pendingSaveJob
        pendingSaveFile = null
        pendingSaveJob = null
        task(work = {
            val out = contentResolver.openOutputStream(uri) ?: throw Exception("Ga bisa nulis ke lokasi itu")
            out.use { o ->
                when {
                    file != null -> Api.downloadFile(owner, repoName, file, o)
                    job != null -> Api.jobResult(job, o)
                    else -> Unit
                }
            }
        }, done = { toast("Tersimpan") })
    }

    /* ------------------------ hasil picker ------------------------- */

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != RESULT_OK || data == null) return
        when (requestCode) {
            RC_PICK_FILES -> {
                val uris = ArrayList<Uri>()
                val clip = data.clipData
                if (clip != null) for (n in 0 until clip.itemCount) uris.add(clip.getItemAt(n).uri)
                else data.data?.let { uris.add(it) }
                stageUris(uris)
            }
            RC_PICK_ZIP -> {
                val uri = data.data ?: return
                val name = displayName(uri)
                task(work = { readUri(uri) }, done = { bytes ->
                    if (bytes.size > MAX_UPLOAD_BYTES) toast("Zip kegedean (maks 95 MB)")
                    else askZipMode(if (name.endsWith(".zip", true)) name else "$name.zip", bytes)
                })
            }
            RC_SAVE -> data.data?.let { saveTo(it) }
        }
    }
}
