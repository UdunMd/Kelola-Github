package com.udun.github

import android.content.Context
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

class ApiException(val status: Int, val code: String, message: String) : Exception(message) {
    /** true kalau session / token GitHub sudah ga berlaku -> harus login ulang */
    val authLost: Boolean get() = code == "session_invalid" || code == "github_unauthorized"
}

data class Repo(val name: String, val fullName: String, val isPrivate: Boolean) {
    val owner: String get() = fullName.substringBefore('/')
}

data class Item(val name: String, val path: String, val type: String, val size: Long) {
    val isDir: Boolean get() = type == "dir"
}

data class AppUpdate(
    val code: Long,
    val name: String,
    val url: String,
    val notes: String,
    val force: Boolean,
)

data class ChatMsg(val id: Long, val user: String, val name: String, val text: String, val ts: Long)

data class ChatPage(val messages: List<ChatMsg>, val last: Long, val online: Int)

data class TreeResult(val branch: String, val items: List<Item>)

data class Job(
    val id: String,
    val label: String,
    val status: String,
    val done: Int,
    val total: Int,
    val current: String,
    val failed: List<String>,
    val failedCount: Int,
    val message: String,
    val error: String?,
    val hasResult: Boolean,
    /** "rate_limited" kalau GitHub membatasi request (proses dihentikan, jangan diulang terus). */
    val errorCode: String = "",
)

/**
 * Klien HTTP ke Udun Github Server. Semua fungsi BLOCKING -> panggil dari thread
 * background (lihat BaseActivity.task). Yang disimpan di HP cuma alamat server dan
 * session id acak. GitHub token TIDAK disimpan di mana pun di aplikasi.
 */
object Api {
    private const val PREFS = "udun_session"
    private lateinit var appCtx: Context

    var server: String = ""
        private set
    var session: String = ""
        private set
    var userLogin: String = ""
        private set
    var userId: String = ""
        private set

    // Lapis 1: identitas device (ANDROID_ID di-hash, jadi ID mentah ga keluar dari HP)
    private var deviceId: String = ""
    private var deviceName: String = ""

    private fun initDevice() {
        val raw = android.provider.Settings.Secure.getString(
            appCtx.contentResolver, android.provider.Settings.Secure.ANDROID_ID
        ) ?: ""
        deviceId = java.security.MessageDigest.getInstance("SHA-256")
            .digest(("udun-github:$raw").toByteArray())
            .joinToString("") { "%02x".format(it) }.take(32)
        val man = android.os.Build.MANUFACTURER.orEmpty().replaceFirstChar { it.uppercase() }
        deviceName = "$man ${android.os.Build.MODEL.orEmpty()}".trim()
    }

    val loggedIn: Boolean get() = session.isNotEmpty() && server.isNotEmpty()

    fun init(ctx: Context) {
        appCtx = ctx.applicationContext
        initDevice()
        val p = appCtx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        server = Config.SERVER_URL.trim().trimEnd('/')
        session = p.getString("session", "") ?: ""
        userLogin = p.getString("user", "") ?: ""
    }

    private fun save() {
        appCtx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString("session", session).putString("user", userLogin).apply()
    }

    fun clearSession() {
        session = ""
        userLogin = ""
        userId = ""
        save()
    }

    /* ----------------------------- util ----------------------------- */

    val serverConfigured: Boolean get() = !server.contains("GANTI-ALAMAT")

    private fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")

    private fun repoPath(r: Repo): String = "/api/repos/${enc(r.owner)}/${enc(r.name)}"
    private fun repoPath(owner: String, name: String): String = "/api/repos/${enc(owner)}/${enc(name)}"

    private fun conn(method: String, path: String, auth: Boolean = true): HttpURLConnection {
        val c = URL(server + path).openConnection() as HttpURLConnection
        c.requestMethod = method
        c.connectTimeout = 15_000
        c.readTimeout = 10 * 60 * 1000
        c.setRequestProperty("Accept", "application/json")
        c.setRequestProperty("X-Device-Id", deviceId)
        c.setRequestProperty("X-Device-Name", deviceName.filter { it.code in 32..126 })
        if (auth) c.setRequestProperty("Authorization", "Bearer $session")
        return c
    }

    private fun fail(c: HttpURLConnection): Nothing {
        val status = c.responseCode
        val text = try {
            (c.errorStream ?: c.inputStream).bufferedReader().use { it.readText() }
        } catch (e: Exception) { "" }
        var msg = "HTTP $status"
        var code = "error"
        try {
            val j = JSONObject(text)
            msg = j.optString("error", msg)
            code = j.optString("code", code)
        } catch (e: Exception) { /* bukan json */ }
        if (code == "session_invalid" || code == "github_unauthorized") clearSession()
        throw ApiException(status, code, msg)
    }

    private fun readJson(c: HttpURLConnection): JSONObject {
        if (c.responseCode !in 200..299) fail(c)
        val t = c.inputStream.bufferedReader().use { it.readText() }
        return if (t.isBlank()) JSONObject() else JSONObject(t)
    }

    private fun <T> net(block: () -> T): T {
        try {
            return block()
        } catch (e: ApiException) {
            throw e
        } catch (e: IOException) {
            // Sengaja TANPA e.message: pesan bawaan Java memuat host/alamat server.
            throw ApiException(0, "network", "Gagal konek ke server. Cek koneksi internet lalu coba lagi.")
        }
    }

    private fun json(method: String, path: String, body: JSONObject? = null, auth: Boolean = true): JSONObject = net {
        val c = conn(method, path, auth)
        try {
            if (body != null) {
                val b = body.toString().toByteArray(Charsets.UTF_8)
                c.doOutput = true
                c.setRequestProperty("Content-Type", "application/json")
                c.setFixedLengthStreamingMode(b.size)
                c.outputStream.use { it.write(b) }
            }
            readJson(c)
        } finally {
            c.disconnect()
        }
    }

    private fun sendBytes(method: String, path: String, bytes: ByteArray): JSONObject = net {
        val c = conn(method, path)
        try {
            c.doOutput = true
            c.setRequestProperty("Content-Type", "application/octet-stream")
            c.setFixedLengthStreamingMode(bytes.size)
            c.outputStream.use { it.write(bytes) }
            readJson(c)
        } finally {
            c.disconnect()
        }
    }

    /** Kirim isi FILE (streaming, ga dimuat ke memori) — dipakai upload zip di latar belakang. */
    private fun sendFile(method: String, path: String, file: File): JSONObject = net {
        val c = conn(method, path)
        try {
            c.doOutput = true
            c.setRequestProperty("Content-Type", "application/octet-stream")
            c.setFixedLengthStreamingMode(file.length())
            file.inputStream().use { ins -> c.outputStream.use { ins.copyTo(it, 64 * 1024) } }
            readJson(c)
        } finally {
            c.disconnect()
        }
    }

    private fun download(path: String, out: OutputStream) {
        net {
            val c = conn("GET", path)
            try {
                if (c.responseCode !in 200..299) fail(c)
                c.inputStream.use { it.copyTo(out) }
            } finally {
                c.disconnect()
            }
        }
    }

    private fun msgQ(message: String): String = if (message.isBlank()) "" else "&message=${enc(message)}"

    /** Toggle skip build: server nempel tag (default [skip ci]) di pesan commit. */
    private fun skipQ(skip: Boolean): String = if (skip) "&skip_build=1" else ""

    /* ------------------------- update aplikasi ----------------------- */

    /** Ambil info versi terbaru dari server (tanpa login). */
    fun appVersion(): AppUpdate = net {
        val c = URL(server + "/api/app-version").openConnection() as HttpURLConnection
        try {
            c.requestMethod = "GET"
            c.connectTimeout = 8_000
            c.readTimeout = 8_000
            c.setRequestProperty("Accept", "application/json")
            val j = readJson(c)
            AppUpdate(
                code = j.optLong("versionCode"),
                name = j.optString("versionName"),
                url = j.optString("url"),
                notes = j.optString("notes"),
                force = j.optBoolean("force"),
            )
        } finally {
            c.disconnect()
        }
    }

    /* ---------------------------- auth ------------------------------ */

    /** Kirim GitHub token SEKALI ke server buat dapat session. Token ga disimpan. */
    fun login(token: String) {
        val j = json("POST", "/api/login", JSONObject().put("token", token.trim()), auth = false)
        session = j.getString("session")
        userLogin = j.getJSONObject("user").optString("login")
        userId = j.getJSONObject("user").optString("user_id")
        save()
    }

    fun logout() {
        try { json("POST", "/api/logout") } catch (e: Exception) { /* tetap lanjut hapus lokal */ }
        clearSession()
    }

    /* --------------------------- chat global ------------------------- */

    fun chat(after: Long): ChatPage {
        val j = json("GET", "/api/chat?after=$after")
        val arr = j.getJSONArray("messages")
        val list = (0 until arr.length()).map {
            val o = arr.getJSONObject(it)
            ChatMsg(o.getLong("id"), o.getString("user"), o.optString("name"), o.getString("text"), o.getLong("ts"))
        }
        return ChatPage(list, j.optLong("last"), j.optInt("online"))
    }

    fun sendChat(text: String) {
        json("POST", "/api/chat", JSONObject().put("text", text))
    }

    /* ---------------------------- repo ------------------------------ */

    fun repos(): List<Repo> {
        val arr = json("GET", "/api/repos").getJSONArray("repos")
        return (0 until arr.length()).map {
            val o = arr.getJSONObject(it)
            Repo(o.getString("name"), o.getString("full_name"), o.optBoolean("private"))
        }
    }

    fun createRepo(name: String, isPrivate: Boolean) {
        json("POST", "/api/repos", JSONObject().put("name", name).put("private", isPrivate))
    }

    fun deleteRepo(r: Repo) {
        json("DELETE", "${repoPath(r)}?confirm=${enc(r.name)}")
    }

    /* ---------------------------- files ----------------------------- */

    fun tree(owner: String, name: String, path: String): TreeResult {
        val j = json("GET", "${repoPath(owner, name)}/tree?path=${enc(path)}")
        val arr = j.getJSONArray("items")
        val items = (0 until arr.length()).map {
            val o = arr.getJSONObject(it)
            Item(o.getString("name"), o.getString("path"), o.getString("type"), o.optLong("size"))
        }
        return TreeResult(j.optString("branch", "main"), items)
    }

    fun upload(owner: String, name: String, path: String, bytes: ByteArray, message: String) {
        sendBytes("PUT", "${repoPath(owner, name)}/file?path=${enc(path)}${msgQ(message)}", bytes)
    }

    fun downloadFile(owner: String, name: String, path: String, out: OutputStream) {
        download("${repoPath(owner, name)}/file?path=${enc(path)}", out)
    }

    fun readFile(owner: String, name: String, path: String): ByteArray {
        val bo = ByteArrayOutputStream()
        downloadFile(owner, name, path, bo)
        return bo.toByteArray()
    }

    fun deleteFile(owner: String, name: String, path: String, message: String) {
        json("DELETE", "${repoPath(owner, name)}/file?path=${enc(path)}${msgQ(message)}")
    }

    /**
     * Hapus banyak file/folder SEKALIGUS dalam SATU commit (1 commit = 1 build di Vercel).
     * Return job id; pantau lewat [job].
     */
    fun deletePaths(owner: String, name: String, paths: List<String>, message: String, skipBuild: Boolean): String {
        val body = JSONObject()
            .put("paths", org.json.JSONArray(paths))
            .put("message", message)
            .put("skip_build", skipBuild)
        return json("POST", "${repoPath(owner, name)}/delete", body).getString("job")
    }

    fun mkdir(owner: String, name: String, path: String, message: String) {
        json("POST", "${repoPath(owner, name)}/mkdir", JSONObject().put("path", path).put("message", message))
    }

    /** return job id kalau proses panjang (folder), null kalau langsung selesai (file). */
    fun deleteFolder(owner: String, name: String, path: String, message: String): String {
        return json("DELETE", "${repoPath(owner, name)}/folder?path=${enc(path)}${msgQ(message)}").getString("job")
    }

    fun move(owner: String, name: String, from: String, to: String, message: String): String? {
        val j = json(
            "POST", "${repoPath(owner, name)}/move",
            JSONObject().put("from", from).put("to", to).put("message", message)
        )
        return if (j.has("job")) j.getString("job") else null
    }

    /* ----------------------- zip / archive / job -------------------- */

    fun startArchive(owner: String, name: String): String =
        json("POST", "${repoPath(owner, name)}/archive").getString("job")

    fun uploadZip(
        owner: String, name: String, mode: String, zipName: String,
        folder: String, message: String, bytes: ByteArray,
    ): String {
        var q = "mode=${enc(mode)}&name=${enc(zipName)}"
        if (mode == "folder" && folder.isNotEmpty()) q += "&folder=${enc(folder)}"
        q += msgQ(message)
        return sendBytes("POST", "${repoPath(owner, name)}/zip?$q", bytes).getString("job")
    }

    /**
     * Sama seperti [uploadZip] tapi dari file di cache (streaming). Semua mode = SATU commit.
     * mode: deploy | folder | root | commit (commit = staging dari app).
     */
    fun uploadZipFile(
        owner: String, name: String, mode: String, zipName: String,
        folder: String, message: String, skipBuild: Boolean, file: File,
    ): String {
        var q = "mode=${enc(mode)}&name=${enc(zipName)}"
        if (mode == "folder" && folder.isNotEmpty()) q += "&folder=${enc(folder)}"
        q += msgQ(message) + skipQ(skipBuild)
        return sendFile("POST", "${repoPath(owner, name)}/zip?$q", file).getString("job")
    }

    fun job(id: String): Job {
        val j = json("GET", "/api/jobs/$id")
        val f = j.optJSONArray("failed")
        return Job(
            id = j.getString("id"),
            label = j.optString("label"),
            status = j.getString("status"),
            done = j.optInt("done"),
            total = j.optInt("total"),
            current = j.optString("current"),
            failed = if (f == null) emptyList() else (0 until f.length()).map { f.getString(it) },
            failedCount = j.optInt("failedCount"),
            message = j.optString("message"),
            error = if (j.isNull("error")) null else j.optString("error"),
            hasResult = j.optBoolean("hasResult"),
            errorCode = if (j.isNull("errorCode")) "" else j.optString("errorCode"),
        )
    }

    fun jobResult(id: String, out: OutputStream) {
        download("/api/jobs/$id/result", out)
    }
}
