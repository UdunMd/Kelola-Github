package com.udun.github

import android.content.Context
import android.util.Base64
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.net.Inet4Address
import java.net.InetAddress
import java.net.SocketTimeoutException
import java.net.URLEncoder
import java.net.UnknownHostException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLException
import okhttp3.Dns
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okio.BufferedSink
import okio.source

class ApiException(val status: Int, val code: String, message: String) : Exception(message) {
    /** true kalau session / token GitHub sudah ga berlaku -> harus login ulang */
    val authLost: Boolean get() = code == "session_invalid" || code == "github_unauthorized"
    /** detik tunggu yang disarankan server (429), 0 = ga ada */
    var retryAfterSec: Int = 0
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
    val notes: String,
    val force: Boolean,
    val sha256: String = "",
    val size: Long = 0,
)

/** Isi halaman Info (tombol ! di aplikasi), diedit admin lewat web. */
data class AppInfo(val title: String, val body: String, val updatedAt: Long)

/** Satu baris riwayat versi, ditampilkan di tab Changelog halaman Info. */
data class ChangelogEntry(val version: String, val notes: String, val date: Long)

data class ChatMsg(val id: Long, val user: String, val name: String, val text: String, val ts: Long)

data class ChatPage(val messages: List<ChatMsg>, val last: Long, val online: Int)

/** Satu baris riwayat aktivitas (nama file lengkap + waktu). [backup] = isi lama file masih tersimpan di server. */
data class HistoryItem(
    val id: Long, val t: Long, val repo: String, val action: String, val path: String, val from: String,
    val size: Long, val backup: Boolean, val bsize: Long, val gone: String, val commit: String,
)

data class HistoryPage(val items: List<HistoryItem>, val hasMore: Boolean)

/** Laporan ringkas (hari ini / 7 hari / 30 hari). */
data class Report(
    val period: String, val from: Long, val to: Long, val total: Int,
    val added: Int, val updated: Int, val deleted: Int, val moved: Int, val folders: Int, val restored: Int,
    val uniqueFiles: Int,
    val repos: List<Pair<String, Int>>, val files: List<Pair<String, Int>>, val daily: List<Pair<String, Int>>,
    val backupCount: Int, val backupBytes: Long, val keepDays: Int, val quotaBytes: Long, val backupEnabled: Boolean,
)

/** Hasil membersihkan riwayat di server. */
data class ClearResult(val removed: Int, val backupsRemoved: Int, val freedBytes: Long)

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

/* ------------------------------ GitHub Actions ------------------------------ */

/** Satu run workflow GitHub Actions. */
data class ActionRun(
    val id: String, val name: String, val workflow: String, val branch: String,
    val status: String, val event: String, val commit: String,
    val startedAt: Long, val updatedAt: Long,
)

/** Ringkasan status run di halaman daftar (buat "cek berhasil atau eror"). */
data class ActionsSummary(val runs: List<ActionRun>, val count: Map<String, Int>)

/** Satu job (mesin build) dalam 1 run: daftar step + statusnya. */
data class ActionStep(val name: String, val number: Int, val status: String)

data class ActionJob(
    val id: String, val name: String, val status: String,
    val startedAt: Long, val completedAt: Long, val steps: List<ActionStep>,
)

data class ActionRunDetail(val run: ActionRun, val jobs: List<ActionJob>)

/** Log lengkap run/job (list baris, true = sebagian awal dipotong). */
data class ActionsLog(val lines: List<String>, val truncated: Boolean)

/**
 * Klien HTTP ke Udun Github Server. Semua fungsi BLOCKING -> panggil dari thread
 * background (lihat BaseActivity.task). Yang disimpan di HP cuma alamat server dan
 * session id acak. GitHub token TIDAK disimpan di mana pun di aplikasi.
 */
/* ------------------------------ Vercel ------------------------------- */

data class VercelTeam(val id: String, val name: String)
data class VercelStatus(val connected: Boolean, val user: String, val teamId: String)
data class VercelProject(
    val id: String, val name: String, val framework: String, val repo: String,
    val latestState: String, val latestId: String, val latestUrl: String,
)
data class VercelEnv(
    val id: String, val key: String, val type: String, val targets: List<String>,
    val gitBranch: String, val comment: String,
)
data class VercelEnvValue(val readable: Boolean, val value: String)
data class VercelDeploy(
    val id: String, val name: String, val url: String, val state: String, val target: String,
    val createdAt: Long, val commit: String, val branch: String,
)
data class VercelLog(val ts: Long, val level: String, val text: String, val status: Int, val path: String, val method: String)
data class VercelLogs(val lines: List<VercelLog>, val truncated: Boolean)

object Api {
    private const val PREFS = "udun_session"
    private lateinit var appCtx: Context

    /** Satu akun GitHub yang sudah login di HP ini (session id + kunci tanda tangan session itu). */
    private data class Account(val user: String, val session: String, val sk: String)

    var server: String = ""
        private set

    // Multi-akun: daftar akun tersimpan + akun yang aktif. Aman dibaca dari thread mana pun (list immutable, diganti utuh).
    @Volatile private var accounts: List<Account> = emptyList()
    @Volatile private var activeUser: String = ""
    // Thread background (mis. JobService) bisa "meminjam" akun tertentu tanpa ikut berpindah kalau user ganti akun.
    private val asUser = ThreadLocal<String?>()

    /** Akun terakhir yang dibuang karena session-nya habis / ditolak GitHub (buat pesan ke user). */
    @Volatile var lastDropped: String = ""
        private set

    private fun cur(): Account? {
        val u = asUser.get() ?: activeUser
        return accounts.firstOrNull { it.user.equals(u, ignoreCase = true) }
    }

    val session: String get() = cur()?.session.orEmpty()
    val userLogin: String get() = cur()?.user.orEmpty()
    var userId: String = ""
        private set

    /** Username semua akun yang login di HP ini (urutan = urutan login). */
    val accountNames: List<String> get() = accounts.map { it.user }

    // Kunci tanda tangan sebelum login: appKey (per-build, disegel di APK).
    private var appKey: String = ""
    @Volatile private var clockOffset = 0L
    private val rnd = java.security.SecureRandom()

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

    private fun prefs() = appCtx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun init(ctx: Context) {
        appCtx = ctx.applicationContext
        initDevice()
        val p = prefs()
        server = (Seal.open(appCtx, Config.S_URL) ?: Config.SERVER_URL).trim().trimEnd('/')
        appKey = Seal.open(appCtx, Config.S_KEY) ?: Config.APP_KEY
        var list = parseAccounts(p.getString("accounts", ""))
        var active = p.getString("active", "") ?: ""
        if (list.isEmpty()) {
            // Migrasi dari versi lama (1 akun): session/sk/user -> daftar akun.
            val s = Vault.open(p.getString("session", ""))
            val u = p.getString("user", "") ?: ""
            if (s.isNotEmpty() && u.isNotEmpty()) {
                list = listOf(Account(u, s, Vault.open(p.getString("sk", ""))))
                active = u
            }
        }
        synchronized(this) {
            accounts = list
            activeUser = if (list.any { it.user.equals(active, true) }) active else list.firstOrNull()?.user.orEmpty()
            if (p.contains("session") || p.contains("sk") || p.contains("user")) save()
        }
    }

    private fun parseAccounts(raw: String?): List<Account> {
        if (raw.isNullOrEmpty()) return emptyList()
        return try {
            val arr = org.json.JSONArray(raw)
            (0 until arr.length()).mapNotNull {
                val o = arr.getJSONObject(it)
                val u = o.optString("u")
                val s = Vault.open(o.optString("s"))
                if (u.isEmpty() || s.isEmpty()) null else Account(u, s, Vault.open(o.optString("k")))
            }
        } catch (e: Exception) { emptyList() }
    }

    @Synchronized
    private fun save() {
        val arr = org.json.JSONArray()
        accounts.forEach {
            arr.put(JSONObject().put("u", it.user).put("s", Vault.seal(it.session)).put("k", Vault.seal(it.sk)))
        }
        prefs().edit().putString("accounts", arr.toString()).putString("active", activeUser)
            .remove("session").remove("sk").remove("user").apply()
    }

    /** Pindah akun aktif (tanpa login ulang). false kalau akun itu ga ada. */
    @Synchronized
    fun switchTo(user: String): Boolean {
        val a = accounts.firstOrNull { it.user.equals(user, true) } ?: return false
        activeUser = a.user
        userId = ""
        save()
        return true
    }

    @Synchronized
    private fun removeUser(user: String) {
        if (accounts.none { it.user.equals(user, true) }) return
        accounts = accounts.filter { !it.user.equals(user, true) }
        lastDropped = user
        if (activeUser.equals(user, true)) activeUser = accounts.firstOrNull()?.user.orEmpty()
        save()
    }

    /** Buang akun yang sedang dipakai (session habis / token dicabut). Akun lain tetap login. */
    fun clearSession() { removeUser(userLogin) }

    /** Buang SEMUA akun (dipakai Guard kalau lingkungan tidak aman). */
    @Synchronized
    fun clearAll() {
        accounts = emptyList()
        activeUser = ""
        userId = ""
        save()
    }

    /** Jalankan [block] di thread ini dengan akun [user] (bukan akun aktif). Dipakai proses latar belakang. */
    fun <T> asAccount(user: String, block: () -> T): T {
        if (user.isEmpty()) return block()
        val prev = asUser.get()
        asUser.set(user)
        try { return block() } finally { asUser.set(prev) }
    }

    /* ----------------------------- util ----------------------------- */

    /** Hanya HTTPS, dan hanya kalau APK ini asli (blob berhasil dibuka dengan sertifikat penanda tangan). */
    val serverConfigured: Boolean get() = (server.startsWith("https://") || server.startsWith("http://")) && appKey.length >= 32

    private fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")

    private fun repoPath(r: Repo): String = "/api/repos/${enc(r.owner)}/${enc(r.name)}"
    private fun repoPath(owner: String, name: String): String = "/api/repos/${enc(owner)}/${enc(name)}"

    private fun b64u(b: ByteArray): String =
        Base64.encodeToString(b, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)

    private fun sign(key: String, text: String): String {
        val m = javax.crypto.Mac.getInstance("HmacSHA256")
        m.init(javax.crypto.spec.SecretKeySpec((if (key.isEmpty()) "x" else key).toByteArray(Charsets.UTF_8), "HmacSHA256"))
        return b64u(m.doFinal(text.toByteArray(Charsets.UTF_8)))
    }

    /* ------------------------- jaringan (OkHttp) ------------------------- */

    /**
     * DNS dengan cadangan. Masalah klasik di wifi: DNS bawaan router/ISP gagal atau diblokir
     * (data seluler normal). Urutan: DNS sistem -> DNS-over-HTTPS (1.1.1.1, lalu 8.8.8.8).
     * Alamat IPv4 didahulukan karena IPv6 yang rusak di wifi bikin koneksi menggantung.
     */
    private object FallbackDns : Dns {
        private const val TTL_MS = 60_000L
        private val cache = ConcurrentHashMap<String, Pair<Long, List<InetAddress>>>()
        private val plain: OkHttpClient by lazy {
            OkHttpClient.Builder()
                .connectTimeout(5, TimeUnit.SECONDS).readTimeout(5, TimeUnit.SECONDS).build()
        }

        override fun lookup(hostname: String): List<InetAddress> {
            val now = System.currentTimeMillis()
            cache[hostname]?.let { if (now - it.first < TTL_MS) return it.second }
            var list: List<InetAddress> = try { Dns.SYSTEM.lookup(hostname) } catch (e: UnknownHostException) { emptyList() }
            if (list.isEmpty()) list = doh(hostname)
            if (list.isEmpty()) throw UnknownHostException(hostname)
            val sorted = list.sortedBy { if (it is Inet4Address) 0 else 1 }
            cache[hostname] = now to sorted
            return sorted
        }

        private fun doh(host: String): List<InetAddress> {
            val h = URLEncoder.encode(host, "UTF-8")
            for (u in listOf("https://1.1.1.1/dns-query?name=$h&type=A", "https://8.8.8.8/resolve?name=$h&type=A")) {
                try {
                    val req = Request.Builder().url(u).header("Accept", "application/dns-json").build()
                    plain.newCall(req).execute().use { r ->
                        if (!r.isSuccessful) return@use
                        val arr = JSONObject(r.body?.string().orEmpty()).optJSONArray("Answer") ?: return@use
                        val out = ArrayList<InetAddress>()
                        for (i in 0 until arr.length()) {
                            val o = arr.getJSONObject(i)
                            if (o.optInt("type") == 1) out.add(InetAddress.getByName(o.getString("data"))) // literal IP, tanpa DNS
                        }
                        if (out.isNotEmpty()) return out
                    }
                } catch (e: Exception) { /* coba penyedia berikutnya */ }
            }
            return emptyList()
        }
    }

    private val http: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .dns(FallbackDns)
            // Abaikan proxy sistem (Burp / mitmproxy / Charles lewat setelan Wi-Fi) -> trafik ga bisa disadap lewat proxy.
            .proxy(java.net.Proxy.NO_PROXY)
            .apply {
                if (Config.PIN_HOST.isNotEmpty() && Config.PINS.size >= 2) {
                    certificatePinner(
                        okhttp3.CertificatePinner.Builder().apply { Config.PINS.forEach { add(Config.PIN_HOST, it) } }.build()
                    )
                }
            }
            .protocols(listOf(Protocol.HTTP_1_1))
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.MINUTES)
            .writeTimeout(10, TimeUnit.MINUTES)
            .retryOnConnectionFailure(true)
            .build()
    }

    /** Upload: OkHttp TIDAK boleh mengulang sendiri (tanda tangan + nonce sama = ditolak server sbg replay). Retry diurus JobService dgn tanda tangan baru. */
    private val httpUpload: OkHttpClient by lazy { http.newBuilder().retryOnConnectionFailure(false).build() }

    private val OCTET = "application/octet-stream".toMediaType()

    private class FileBody(private val f: File) : RequestBody() {
        override fun contentType() = "application/octet-stream".toMediaType()
        override fun contentLength() = f.length()
        override fun writeTo(sink: BufferedSink) { f.source().use { sink.writeAll(it) } }
    }

    private fun syncClock(r: Response) {
        val t = r.header("X-Server-Time")?.toLongOrNull() ?: return
        clockOffset = t - System.currentTimeMillis()
    }

    /** Kirim request bertanda tangan. Pemanggil WAJIB menutup Response (use { }). */
    private fun call(
        method: String, path: String, auth: Boolean = true, body: RequestBody? = null,
        len: Long = 0, client: OkHttpClient = http,
    ): Response {
        if (!serverConfigured) throw ApiException(0, "not_configured", "Aplikasi ini tidak valid atau belum dikonfigurasi. Pasang APK resmi.")
        if (Guard.tripped != null) throw ApiException(0, "env_blocked", "Perangkat atau lingkungan ini tidak didukung.")
        val acc = if (auth) (cur() ?: throw ApiException(401, "session_invalid", "Belum login.")) else null
        val ts = System.currentTimeMillis() + clockOffset
        val nonce = b64u(ByteArray(16).also { rnd.nextBytes(it) })
        val needsBody = method == "POST" || method == "PUT" || method == "PATCH"
        val rb = body ?: if (needsBody) ByteArray(0).toRequestBody(null) else null
        val rq = Request.Builder().url(server + path).method(method, rb)
            .header("Accept", "application/json")
            .header("User-Agent", "UdunGithub/1")
            .header("X-Device-Id", deviceId)
            .header("X-Device-Name", deviceName.filter { it.code in 32..126 })
            .header("X-T", ts.toString())
            .header("X-N", nonce)
            .header("X-S", sign(acc?.sk ?: appKey, "$method\n$path\n$ts\n$nonce\n$deviceId\n$len"))
        if (acc != null) rq.header("Authorization", "Bearer ${acc.session}")
        return client.newCall(rq.build()).execute()
    }

    private fun fail(r: Response, drop: Boolean = true): Nothing {
        val status = r.code
        syncClock(r)
        val text = try { r.body?.string().orEmpty() } catch (e: Exception) { "" }
        var msg = "HTTP $status"
        var code = "error"
        try {
            val j = JSONObject(text)
            msg = j.optString("error", msg)
            code = j.optString("code", code)
        } catch (e: Exception) { /* bukan json */ }
        if (drop && (code == "session_invalid" || code == "github_unauthorized")) clearSession()
        val ex = ApiException(status, code, msg)
        ex.retryAfterSec = try { JSONObject(text).optInt("retryAfter", 0) } catch (e: Exception) { 0 }
            .takeIf { it > 0 } ?: (r.header("Retry-After")?.toIntOrNull() ?: 0)
        throw ex
    }

    private fun readJson(r: Response, drop: Boolean = true): JSONObject = r.use {
        if (!it.isSuccessful) fail(it, drop)
        syncClock(it)
        val t = it.body?.string().orEmpty()
        try {
            if (t.isBlank()) JSONObject() else JSONObject(t)
        } catch (e: org.json.JSONException) {
            // Biasanya halaman login wifi (captive portal) atau wifi yang memblokir koneksi.
            throw ApiException(0, "network", "Jawaban tidak valid. Wifi mungkin minta login atau memblokir koneksi. Coba buka browser dulu, atau pakai data seluler.")
        }
    }

    private fun <T> net(block: () -> T): T {
        var retried = false
        while (true) {
            try {
                return block()
            } catch (e: ApiException) {
                // Jam HP melenceng: jam server sudah dipelajari dari respons, coba sekali lagi.
                if (e.code == "clock_skew" && !retried) { retried = true; continue }
                throw e
            } catch (e: IOException) {
                // Sengaja TANPA e.message: pesan bawaan Java memuat host/alamat tujuan.
                val msg = when (e) {
                    is UnknownHostException ->
                        "Koneksi tidak ditemukan (DNS jaringan ini bermasalah). Matikan Private DNS/VPN, ganti wifi, atau pakai data seluler."
                    is SocketTimeoutException ->
                        "Koneksi terlalu lambat atau diblokir jaringan ini. Coba ganti wifi atau pakai data seluler."
                    is SSLException ->
                        "Koneksi aman gagal. Cek tanggal/jam HP dan jaringan, lalu coba lagi."
                    else -> "Gagal konek. Cek koneksi internet lalu coba lagi."
                }
                throw ApiException(0, "network", msg)
            }
        }
    }

    private fun json(method: String, path: String, body: JSONObject? = null, auth: Boolean = true): JSONObject = net {
        val payload = body?.toString()?.toByteArray(Charsets.UTF_8)
        val rb = payload?.toRequestBody("application/json".toMediaType())
        readJson(call(method, path, auth, rb, (payload?.size ?: 0).toLong()), drop = auth)
    }

    private fun sendBytes(method: String, path: String, bytes: ByteArray): JSONObject = net {
        readJson(call(method, path, true, bytes.toRequestBody(OCTET), bytes.size.toLong(), client = httpUpload))
    }

    /** Kirim isi FILE (streaming, ga dimuat ke memori) — dipakai upload zip di latar belakang. */
    private fun sendFile(method: String, path: String, file: File): JSONObject = net {
        readJson(call(method, path, true, FileBody(file), file.length(), client = httpUpload))
    }

    private fun download(path: String, out: OutputStream) {
        net {
            call("GET", path).use { r ->
                if (!r.isSuccessful) fail(r)
                (r.body ?: throw IOException("kosong")).byteStream().use { it.copyTo(out) }
            }
        }
    }

    private fun msgQ(message: String): String = if (message.isBlank()) "" else "&message=${enc(message)}"

    /** Toggle skip build: server nempel tag (default [skip ci]) di pesan commit. */
    private fun skipQ(skip: Boolean): String = if (skip) "&skip_build=1" else ""

    /* ------------------------- update aplikasi ----------------------- */

    /** Ambil info versi terbaru dari server (tanpa login). */
    fun appVersion(): AppUpdate = net {
        val client = http.newBuilder().connectTimeout(8, TimeUnit.SECONDS).readTimeout(8, TimeUnit.SECONDS).build()
        val j = readJson(call("GET", "/api/app-version", auth = false, client = client), drop = false)
        AppUpdate(
            code = j.optLong("versionCode"),
            name = j.optString("versionName"),
            notes = j.optString("notes"),
            force = j.optBoolean("force"),
            sha256 = j.optString("sha256"),
            size = j.optLong("size"),
        )
    }

    /** Isi halaman Info (tombol !). Tanpa login; diedit admin lewat web (/admin/info). */
    fun appInfo(): AppInfo = net {
        val j = readJson(call("GET", "/api/app-info", auth = false), drop = false)
        AppInfo(j.optString("title", "Info Aplikasi"), j.optString("body"), j.optLong("updatedAt"))
    }

    /** Riwayat versi (tab Changelog di halaman Info). Tanpa login; diedit admin lewat web (/admin/info). */
    fun appChangelog(): List<ChangelogEntry> = net {
        val arr = readJson(call("GET", "/api/app-changelog", auth = false), drop = false).getJSONArray("items")
        (0 until arr.length()).map {
            val o = arr.getJSONObject(it)
            ChangelogEntry(o.optString("version"), o.optString("notes"), o.optLong("date"))
        }
    }

    /**
     * Unduh APK update langsung dari server (request ditandatangani seperti biasa).
     * [onProgress] dipanggil (terunduh, total); [cancelled] dicek tiap potongan data.
     * Return false kalau dibatalkan.
     */
    fun downloadApp(out: File, cancelled: () -> Boolean, onProgress: (Long, Long) -> Unit): Boolean = net {
        val client = http.newBuilder().connectTimeout(15, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS).build()
        call("GET", "/api/app-download", auth = false, client = client).use { r ->
            if (!r.isSuccessful) fail(r, drop = false)
            syncClock(r)
            val body = r.body ?: throw ApiException(0, "empty", "File update kosong.")
            val total = body.contentLength()
            var done = 0L
            var lastUi = 0L
            body.byteStream().use { ins ->
                out.outputStream().use { os ->
                    val buf = ByteArray(32 * 1024)
                    while (true) {
                        if (cancelled()) return@net false
                        val n = ins.read(buf)
                        if (n < 0) break
                        os.write(buf, 0, n)
                        done += n
                        val now = System.currentTimeMillis()
                        if (now - lastUi > 150) { lastUi = now; onProgress(done, total) }
                    }
                }
            }
            onProgress(done, total)
            if (done == 0L) throw ApiException(0, "empty", "File update kosong.")
            if (total > 0 && done < total) throw IOException("terputus")
            true
        }
    }

    /* ---------------------------- auth ------------------------------ */

    /** Kirim GitHub token SEKALI ke server buat dapat session. Token ga disimpan. Akun baru jadi akun aktif; akun lain tetap login. */
    fun login(token: String) {
        val j = json("POST", "/api/login", JSONObject().put("token", token.trim()), auth = false)
        val u = j.getJSONObject("user").optString("login")
        if (u.isEmpty()) throw ApiException(0, "bad_login", "Jawaban login tidak lengkap.")
        val acc = Account(u, j.getString("session"), j.optString("sk"))
        synchronized(this) {
            // login ulang akun yang sama = ganti session lamanya
            accounts = accounts.filter { !it.user.equals(u, true) } + acc
            activeUser = u
            userId = j.getJSONObject("user").optString("user_id")
            save()
        }
    }

    /** Keluar dari akun aktif SAJA (session di server dihapus). Akun lain tetap login. */
    fun logout() {
        val u = userLogin
        try { json("POST", "/api/logout") } catch (e: Exception) { /* tetap lanjut hapus lokal */ }
        removeUser(u)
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

    /* ------------------- riwayat, backup & laporan ------------------ */

    fun history(repo: String, query: String, backupOnly: Boolean, before: Long): HistoryPage {
        var q = "limit=50"
        if (repo.isNotEmpty()) q += "&repo=${enc(repo)}"
        if (query.isNotBlank()) q += "&q=${enc(query.trim())}"
        if (backupOnly) q += "&backup=1"
        if (before > 0) q += "&before=$before"
        val j = json("GET", "/api/history?$q")
        val arr = j.getJSONArray("items")
        val items = (0 until arr.length()).map {
            val o = arr.getJSONObject(it)
            HistoryItem(
                o.getLong("id"), o.getLong("t"), o.optString("repo"), o.optString("action"), o.optString("path"),
                o.optString("from"), o.optLong("size"), o.optBoolean("backup"), o.optLong("bsize"),
                o.optString("gone"), o.optString("commit"),
            )
        }
        return HistoryPage(items, j.optBoolean("hasMore"))
    }

    /** Balikin file dari backup ke repo. Isi yang sekarang di repo ikut di-backup dulu. */
    fun restoreBackup(id: Long, skipBuild: Boolean = false) {
        json("POST", "/api/history/$id/restore${if (skipBuild) "?skip_build=1" else ""}")
    }

    fun downloadBackup(id: Long, out: OutputStream) {
        download("/api/history/$id/file", out)
    }

    /** Hapus 1 catatan riwayat (beserta backup-nya). */
    fun deleteHistoryItem(id: Long) {
        json("DELETE", "/api/history/$id")
    }

    /**
     * Bersihkan riwayat milik akun ini di server (laporan ikut reset karena dihitung dari riwayat).
     * scope: all | older (butuh [days]) | backups (buang isi backup saja). [repo] kosong = semua repo.
     */
    fun clearHistory(scope: String, days: Int = 0, repo: String = ""): ClearResult {
        val b = JSONObject().put("scope", scope)
        if (days > 0) b.put("days", days)
        if (repo.isNotEmpty()) b.put("repo", repo)
        val j = json("POST", "/api/history/clear", b)
        return ClearResult(j.optInt("removed"), j.optInt("backupsRemoved"), j.optLong("freedBytes"))
    }

    fun report(period: String, repo: String = ""): Report {
        val tz = java.util.TimeZone.getDefault().getOffset(System.currentTimeMillis()) / 60000
        var q = "period=${enc(period)}&tz=$tz"
        if (repo.isNotEmpty()) q += "&repo=${enc(repo)}"
        val j = json("GET", "/api/report?$q")
        fun pairs(key: String, a: String, b: String): List<Pair<String, Int>> {
            val arr = j.optJSONArray(key) ?: return emptyList()
            return (0 until arr.length()).map { arr.getJSONObject(it).let { o -> o.optString(a) to o.optInt(b) } }
        }
        val bk = j.optJSONObject("backup") ?: JSONObject()
        return Report(
            period = j.optString("period"), from = j.optLong("from"), to = j.optLong("to"), total = j.optInt("total"),
            added = j.optInt("added"), updated = j.optInt("updated"), deleted = j.optInt("deleted"),
            moved = j.optInt("moved"), folders = j.optInt("folders"), restored = j.optInt("restored"),
            uniqueFiles = j.optInt("uniqueFiles"),
            repos = pairs("repos", "name", "count"), files = pairs("files", "path", "count"),
            daily = pairs("daily", "date", "count"),
            backupCount = bk.optInt("count"), backupBytes = bk.optLong("bytes"), keepDays = bk.optInt("keepDays"),
            quotaBytes = bk.optLong("quotaBytes"), backupEnabled = bk.optBoolean("enabled", true),
        )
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

    /* ----------------------------- Vercel ----------------------------- */

    private fun vp(project: String) = "/api/vercel/projects/${enc(project)}"

    private fun logs(j: JSONObject): VercelLogs {
        val a = j.optJSONArray("lines")
        val list = if (a == null) emptyList() else (0 until a.length()).map {
            val o = a.getJSONObject(it)
            VercelLog(
                o.optLong("ts"), o.optString("level", "info"), o.optString("text"),
                o.optInt("status"), o.optString("path"), o.optString("method"),
            )
        }
        return VercelLogs(list, j.optBoolean("truncated"))
    }

    fun vercelStatus(): VercelStatus {
        val j = json("GET", "/api/vercel/status")
        return VercelStatus(
            j.optBoolean("connected"),
            j.optJSONObject("user")?.optString("username").orEmpty(),
            j.optString("teamId"),
        )
    }

    /** Kirim token Vercel SEKALI ke server (disimpan di memori session server, bukan di HP). Balikan: daftar tim. */
    fun vercelConnect(token: String, teamId: String = ""): List<VercelTeam> {
        val b = JSONObject().put("token", token.trim())
        if (teamId.isNotBlank()) b.put("teamId", teamId.trim())
        val a = json("POST", "/api/vercel/connect", b).optJSONArray("teams")
        return if (a == null) emptyList() else (0 until a.length()).map {
            val o = a.getJSONObject(it); VercelTeam(o.getString("id"), o.optString("name"))
        }
    }

    fun vercelTeams(): List<VercelTeam> {
        val a = json("GET", "/api/vercel/teams").optJSONArray("teams")
        return if (a == null) emptyList() else (0 until a.length()).map {
            val o = a.getJSONObject(it); VercelTeam(o.getString("id"), o.optString("name"))
        }
    }

    fun vercelSetTeam(teamId: String) { json("POST", "/api/vercel/team", JSONObject().put("teamId", teamId)) }

    fun vercelDisconnect() { json("POST", "/api/vercel/disconnect") }

    fun vercelProjects(): List<VercelProject> {
        val a = json("GET", "/api/vercel/projects").getJSONArray("projects")
        return (0 until a.length()).map {
            val o = a.getJSONObject(it)
            val l = o.optJSONObject("latest")
            VercelProject(
                o.getString("id"), o.getString("name"), o.optString("framework"), o.optString("repo"),
                l?.optString("state").orEmpty(), l?.optString("id").orEmpty(), l?.optString("url").orEmpty(),
            )
        }
    }

    fun vercelEnvs(project: String): List<VercelEnv> {
        val a = json("GET", "${vp(project)}/env").getJSONArray("envs")
        return (0 until a.length()).map {
            val o = a.getJSONObject(it)
            val t = o.optJSONArray("target")
            VercelEnv(
                o.getString("id"), o.getString("key"), o.optString("type"),
                if (t == null) emptyList() else (0 until t.length()).map { i -> t.getString(i) },
                o.optString("gitBranch"), o.optString("comment"),
            )
        }
    }

    fun vercelEnvValue(project: String, envId: String): VercelEnvValue {
        val j = json("GET", "${vp(project)}/env/${enc(envId)}")
        return VercelEnvValue(j.optBoolean("readable"), j.optString("value"))
    }

    private fun envBody(key: String?, value: String?, targets: List<String>, type: String?): JSONObject {
        val b = JSONObject()
        if (key != null) b.put("key", key)
        if (value != null) b.put("value", value)
        if (targets.isNotEmpty()) b.put("target", org.json.JSONArray(targets))
        if (type != null) b.put("type", type)
        return b
    }

    /** Tambah env baru (kalau nama + environment yang sama sudah ada, Vercel menimpa nilainya). */
    fun vercelAddEnv(project: String, key: String, value: String, targets: List<String>, type: String) {
        json("POST", "${vp(project)}/env", envBody(key, value, targets, type))
    }

    /** Edit env. [value] null = nilai tidak diubah (cuma environment / tipe). */
    fun vercelEditEnv(project: String, envId: String, value: String?, targets: List<String>) {
        json("PATCH", "${vp(project)}/env/${enc(envId)}", envBody(null, value, targets, null))
    }

    fun vercelDeleteEnv(project: String, envId: String) { json("DELETE", "${vp(project)}/env/${enc(envId)}") }

    fun vercelDeployments(project: String): List<VercelDeploy> {
        val a = json("GET", "${vp(project)}/deployments?limit=20").getJSONArray("deployments")
        return (0 until a.length()).map {
            val o = a.getJSONObject(it)
            VercelDeploy(
                o.getString("id"), o.optString("name"), o.optString("url"), o.optString("state"),
                o.optString("target"), o.optLong("createdAt"), o.optString("commit"), o.optString("branch"),
            )
        }
    }

    fun vercelDeployState(id: String): String =
        json("GET", "/api/vercel/deployments/${enc(id)}").getJSONObject("deployment").optString("state")

    fun vercelBuildLogs(id: String): VercelLogs = logs(json("GET", "/api/vercel/deployments/${enc(id)}/build-logs?max=400"))

    fun vercelRuntimeLogs(project: String, id: String): VercelLogs =
        logs(json("GET", "${vp(project)}/deployments/${enc(id)}/runtime-logs?max=200"))

    fun vercelRedeploy(id: String, projectName: String, production: Boolean): String {
        val b = JSONObject().put("name", projectName).put("target", if (production) "production" else "preview")
        return json("POST", "/api/vercel/deployments/${enc(id)}/redeploy", b).getJSONObject("deployment").optString("id")
    }

    /* ---------------------------- GitHub Actions ----------------------------- */

    /** Daftar workflow runs + hitungan per status ("sukses", "gagal", dll). [status] kosong = semua. */
    fun actionsRuns(owner: String, name: String, status: String, limit: Int = 30): ActionsSummary {
        var q = "limit=$limit"
        if (status.isNotEmpty()) q += "&status=${enc(status)}"
        val j = json("GET", "${repoPath(owner, name)}/actions/runs?$q")
        val arr = j.getJSONArray("runs")
        val runs = (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            ActionRun(
                o.getString("id"), o.optString("name"), o.optString("workflow"), o.optString("branch"),
                o.optString("status"), o.optString("event"), o.optString("commit"),
                o.optLong("startedAt"), o.optLong("updatedAt"),
            )
        }
        val count = HashMap<String, Int>()
        val cj = j.optJSONObject("count")
        if (cj != null) {
            val it = cj.keys()
            while (it.hasNext()) { val k = it.next(); count[k] = cj.optInt(k) }
        }
        return ActionsSummary(runs, count)
    }

    /** Detail 1 run: status final + daftar job + step (buat cek berhasil atau eror). */
    fun actionsRun(owner: String, name: String, runId: String): ActionRunDetail {
        val j = json("GET", "${repoPath(owner, name)}/actions/runs/${enc(runId)}")
        val o = j.getJSONObject("run")
        val r = ActionRun(
            o.getString("id"), o.optString("name"), o.optString("workflow"), o.optString("branch"),
            o.optString("status"), o.optString("event"), o.optString("commit"),
            o.optLong("startedAt"), o.optLong("updatedAt"),
        )
        val aj = o.optJSONArray("jobs") ?: org.json.JSONArray()
        val jobs = (0 until aj.length()).map {
            val jo = aj.getJSONObject(it)
            val st = jo.optJSONArray("steps") ?: org.json.JSONArray()
            ActionJob(
                jo.getString("id"), jo.optString("name"), jo.optString("status"),
                jo.optLong("startedAt"), jo.optLong("completedAt"),
                (0 until st.length()).map { s ->
                    val so = st.getJSONObject(s)
                    ActionStep(so.optString("name"), so.optInt("number"), so.optString("status"))
                },
            )
        }
        return ActionRunDetail(r, jobs)
    }

    /** Log LENGKAP 1 run (semua job digabung) — pas eror, ini yang dibuka. */
    fun actionsRunLog(owner: String, name: String, runId: String): ActionsLog {
        val j = json("GET", "${repoPath(owner, name)}/actions/runs/${enc(runId)}/log")
        val arr = j.getJSONArray("lines")
        return ActionsLog((0 until arr.length()).map { arr.getString(it) }, j.optBoolean("truncated"))
    }

    /** Hapus 1 log run terpilih. */
    fun actionsDeleteRun(owner: String, name: String, runId: String) {
        json("DELETE", "${repoPath(owner, name)}/actions/runs/${enc(runId)}")
    }

    /**
     * Hapus SEMUA log run sekaligus -> job di background (return job id).
     * keep: "" = semua, "berjalan" = biarkan yang lagi jalan, "sukses" = biarkan yang sukses.
     */
    fun actionsClear(owner: String, name: String, keep: String, limit: Int = 50): String {
        val b = JSONObject().put("keep", keep).put("limit", limit)
        return json("POST", "${repoPath(owner, name)}/actions/clear", b).getString("job")
    }
}
