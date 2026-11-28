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
        findViewById<ImageButton>(R.id.closeBtn).setOnClickListener { goRepos() }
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
                else if (path.isNotEmpty()) goUp() else finish()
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
                R.drawable.ic_file to "Upload file",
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
        confirm("Hapus yang dipilih", warn.toString(), "Hapus") {
            val p = progressDialog("Menghapus", "Mulai...")
            val message = msg()
            pool.execute {
                val failed = ArrayList<String>()
                var ok = 0
                var authError: ApiException? = null
                for ((idx, it) in targets.withIndex()) {
                    p.set("${idx + 1}/${targets.size}: ${it.name}")
                    try {
                        if (it.isDir) {
                            val jobId = Api.deleteFolder(owner, repoName, it.path, message)
                            var errs = 0
                            while (true) {
                                try {
                                    val j = Api.job(jobId)
                                    errs = 0
                                    if (j.status == "error") throw Exception(j.error ?: "gagal")
                                    if (j.status != "running") break
                                } catch (e: ApiException) {
                                    throw e
                                } catch (e: Exception) {
                                    if (++errs >= 5) throw e
                                }
                                Thread.sleep(800)
                            }
                        } else {
                            Api.deleteFile(owner, repoName, it.path, message)
                        }
                        ok++
                    } catch (e: Exception) {
                        failed.add("${it.name} — ${safeMsg(e)}")
                        if (e is ApiException && e.authLost) { authError = e; break }
                    }
                }
                p.dismiss()
                val authErr = authError
                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    if (authErr != null) { onError(authErr); return@runOnUiThread }
                    selected.clear()
                    val t = StringBuilder("$ok/${targets.size} item dihapus")
                    if (failed.isNotEmpty()) t.append("\n\nGagal:\n• ").append(failed.take(8).joinToString("\n• "))
                    AlertDialog.Builder(this).setTitle("Selesai").setMessage(t.toString())
                        .setPositiveButton("OK", null).show()
                    load()
                }
            }
        }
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

    private fun uploadUris(uris: List<Uri>) {
        if (uris.isEmpty()) return
        val p = progressDialog("Upload ke /$path", "Mulai...")
        val dir = path
        val message = msg()
        pool.execute {
            val failed = ArrayList<String>()
            var ok = 0
            var authError: ApiException? = null
            for ((idx, uri) in uris.withIndex()) {
                val name = try { displayName(uri) } catch (e: Exception) { "file${idx + 1}" }
                p.set("${idx + 1}/${uris.size}: $name")
                try {
                    val bytes = readUri(uri)
                    if (bytes.size > MAX_UPLOAD_BYTES) throw Exception("kegedean (maks 95 MB)")
                    Api.upload(owner, repoName, join(dir, name), bytes, message)
                    ok++
                } catch (e: Exception) {
                    failed.add("$name — ${safeMsg(e)}")
                    if (e is ApiException && e.authLost) { authError = e; break }
                }
            }
            p.dismiss()
            val authErr = authError
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                if (authErr != null) { onError(authErr); return@runOnUiThread }
                val t = StringBuilder("$ok/${uris.size} file masuk ke /$dir")
                if (failed.isNotEmpty()) t.append("\n\nGagal:\n• ").append(failed.take(8).joinToString("\n• "))
                AlertDialog.Builder(this).setTitle("Upload selesai").setMessage(t.toString())
                    .setPositiveButton("OK", null).show()
                load()
            }
        }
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
            R.drawable.ic_upload to "Deploy: sinkron repo = zip (cuma file baru/berubah yang di-upload, sisanya dilewati; file lama yang ga ada di zip dihapus)",
            R.drawable.ic_folder_add to "Ekstrak ke folder baru: ${join(path, base)}/",
            R.drawable.ic_download to "Ekstrak ke root repo, tanpa hapus apa pun",
        )
        iconMenu("Mode untuk $name", labels) { w ->
                when (w) {
                    0 -> confirm(
                        "Deploy — bahaya",
                        "File di repo yang TIDAK ada di zip akan dihapus (setelah upload sukses semua). Lanjut?",
                        "Deploy",
                    ) { startZip("deploy", name, "", bytes) }
                    1 -> startZip("folder", name, join(path, base), bytes)
                    else -> startZip("root", name, "", bytes)
                }
            }.setNegativeButton("Batal", null).show()
    }

    /** Zip diproses JobService (upload + pantau + notifikasi), jadi aman ditinggal / layar dimatiin. */
    private fun startZip(mode: String, name: String, folder: String, bytes: ByteArray) {
        askNotifPermission()
        task(work = {
            val dir = File(cacheDir, "pending-zip").apply { mkdirs() }
            File(dir, "z${System.currentTimeMillis()}.zip").also { it.writeBytes(bytes) }
        }, done = { f ->
            try {
                JobService.startZip(this, owner, repoName, mode, name, folder, msg(), f)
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
                uploadUris(uris)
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
