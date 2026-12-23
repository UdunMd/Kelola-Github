package com.udun.github;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.SystemClock;
import android.util.Base64;
import android.util.Pair;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.Proxy;
import java.net.SocketTimeoutException;
import java.net.URLEncoder;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;

import javax.net.ssl.SSLException;

import okhttp3.CertificatePinner;
import okhttp3.Dns;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Protocol;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import okhttp3.ResponseBody;
import okio.BufferedSink;
import okio.Okio;
import okio.Source;

/**
 * Klien HTTP ke Udun Github Server. Semua fungsi BLOCKING -> panggil dari thread
 * background (lihat BaseActivity.task). Yang disimpan di HP cuma alamat server dan
 * session id acak. GitHub token TIDAK disimpan di mana pun di aplikasi.
 * (Model datanya ada di Models.java. Catatan Java: JSONException di Android itu
 * checked, jadi semua parsing JSON dibungkus di dalam net() supaya pemanggil tetap
 * bersih dari checked exception — sama seperti perilaku Kotlin.)
 */
public final class Api {

    private Api() {}

    /* ------------------------- antarmuka fungsional ------------------------- */

    /** Blok kerja yang boleh melempar exception (dipakai BaseActivity.task dkk). */
    @FunctionalInterface
    public interface ThrowingSupplier<T> {
        T get() throws Exception;
    }

    /** Blok jaringan: boleh melempar apa saja (IOException & JSONException dibungkus jadi ApiException oleh net()). */
    @FunctionalInterface
    private interface NetCall<T> {
        T run() throws Exception;
    }

    /* ------------------------------ status ------------------------------ */

    private static final String PREFS = "udun_session";
    private static Context appCtx;

    /** Satu akun GitHub yang sudah login di HP ini (session id + kunci tanda tangan session itu). */
    private static final class Account {
        final String user;
        final String session;
        final String sk;

        Account(String user, String session, String sk) {
            this.user = user;
            this.session = session;
            this.sk = sk;
        }
    }

    public static String server = "";

    // Multi-akun: daftar akun tersimpan + akun yang aktif. Aman dibaca dari thread mana pun (list immutable, diganti utuh).
    private static volatile List<Account> accounts = Collections.emptyList();
    private static volatile String activeUser = "";
    // Thread background (mis. JobService) bisa "meminjam" akun tertentu tanpa ikut berpindah kalau user ganti akun.
    private static final ThreadLocal<String> asUser = new ThreadLocal<>();

    /** Akun terakhir yang dibuang karena session-nya habis / ditolak GitHub (buat pesan ke user). */
    public static volatile String lastDropped = "";

    private static String userId = "";

    // Kunci tanda tangan sebelum login: appKey (per-build, disegel di APK).
    private static String appKey = "";
    private static volatile long clockOffset = 0L;
    private static final SecureRandom rnd = new SecureRandom();

    // Lapis 1: identitas device (ANDROID_ID di-hash, jadi ID mentah ga keluar dari HP)
    private static String deviceId = "";
    private static String deviceName = "";

    public static String session() {
        Account c = cur();
        return c == null ? "" : c.session;
    }

    public static String userLogin() {
        Account c = cur();
        return c == null ? "" : c.user;
    }

    /** Username semua akun yang login di HP ini (urutan = urutan login). */
    public static List<String> accountNames() {
        List<String> out = new ArrayList<>();
        for (Account a : accounts) out.add(a.user);
        return out;
    }

    private static Account cur() {
        String u = asUser.get();
        if (u == null) u = activeUser;
        for (Account a : accounts) {
            if (a.user.equalsIgnoreCase(u)) return a;
        }
        return null;
    }

    public static boolean loggedIn() {
        return !session().isEmpty() && !server.isEmpty();
    }

    /** Server valid (blob tersegel terbuka atau fallback terisi) + kunci tanda tangan cukup panjang. */
    public static boolean serverConfigured() {
        return (server.startsWith("https://") || server.startsWith("http://")) && appKey.length() >= 32;
    }

    /* ------------------------------ init / akun ------------------------------ */

    private static SharedPreferences prefs() {
        return appCtx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public static void init(Context ctx) {
        appCtx = ctx.getApplicationContext();
        initDevice();
        SharedPreferences p = prefs();
        String s0 = Seal.open(appCtx, Config.S_URL);
        server = (s0 != null ? s0 : Config.SERVER_URL).trim();
        while (server.endsWith("/")) server = server.substring(0, server.length() - 1);
        String k0 = Seal.open(appCtx, Config.S_KEY);
        appKey = k0 != null ? k0 : Config.APP_KEY;
        List<Account> list = parseAccounts(p.getString("accounts", ""));
        String active = p.getString("active", "");
        if (active == null) active = "";
        if (list.isEmpty()) {
            // Migrasi dari versi lama (1 akun): session/sk/user -> daftar akun.
            String s = Vault.open(p.getString("session", ""));
            String u = p.getString("user", "");
            if (u == null) u = "";
            if (!s.isEmpty() && !u.isEmpty()) {
                list = new ArrayList<>();
                list.add(new Account(u, s, Vault.open(p.getString("sk", ""))));
                active = u;
            }
        }
        synchronized (Api.class) {
            accounts = list;
            activeUser = matchesUser(list, active) ? active : firstUser(list);
            if (p.contains("session") || p.contains("sk") || p.contains("user")) save();
        }
    }

    private static boolean matchesUser(List<Account> list, String user) {
        for (Account a : list) {
            if (a.user.equalsIgnoreCase(user)) return true;
        }
        return false;
    }

    private static String firstUser(List<Account> list) {
        return list.isEmpty() ? "" : list.get(0).user;
    }

    private static List<Account> parseAccounts(String raw) {
        List<Account> out = new ArrayList<>();
        if (raw == null || raw.isEmpty()) return out;
        try {
            JSONArray arr = new JSONArray(raw);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                String u = o.optString("u");
                String s = Vault.open(o.optString("s"));
                if (u.isEmpty() || s.isEmpty()) continue;
                out.add(new Account(u, s, Vault.open(o.optString("k"))));
            }
        } catch (Exception e) {
            return new ArrayList<>();
        }
        return out;
    }

    private static synchronized void save() {
        try {
            JSONArray arr = new JSONArray();
            for (Account a : accounts) {
                arr.put(new JSONObject()
                        .put("u", a.user)
                        .put("s", Vault.seal(a.session))
                        .put("k", Vault.seal(a.sk)));
            }
            prefs().edit().putString("accounts", arr.toString()).putString("active", activeUser)
                    .remove("session").remove("sk").remove("user").apply();
        } catch (JSONException ignored) { /* nilai yang dimasukkan selalu tipe dasar */ }
    }

    /** Pindah akun aktif (tanpa login ulang). false kalau akun itu ga ada. */
    public static synchronized boolean switchTo(String user) {
        Account found = null;
        for (Account a : accounts) {
            if (a.user.equalsIgnoreCase(user)) { found = a; break; }
        }
        if (found == null) return false;
        activeUser = found.user;
        userId = "";
        save();
        return true;
    }

    private static synchronized void removeUser(String user) {
        boolean exists = false;
        for (Account a : accounts) {
            if (a.user.equalsIgnoreCase(user)) { exists = true; break; }
        }
        if (!exists) return;
        List<Account> next = new ArrayList<>();
        for (Account a : accounts) {
            if (!a.user.equalsIgnoreCase(user)) next.add(a);
        }
        accounts = next;
        lastDropped = user;
        if (activeUser.equalsIgnoreCase(user)) activeUser = firstUser(accounts);
        save();
    }

    /** Buang akun yang sedang dipakai (session habis / token dicabut). Akun lain tetap login. */
    public static void clearSession() {
        removeUser(userLogin());
    }

    /** Buang SEMUA akun (dipakai Guard kalau lingkungan tidak aman). */
    public static synchronized void clearAll() {
        accounts = Collections.emptyList();
        activeUser = "";
        userId = "";
        save();
    }

    /** Jalankan [block] di thread ini dengan akun [user] (bukan akun aktif). Dipakai proses latar belakang. */
    public static <T> T asAccount(String user, ThrowingSupplier<T> block) throws Exception {
        if (user == null || user.isEmpty()) return block.get();
        String prev = asUser.get();
        asUser.set(user);
        try {
            return block.get();
        } finally {
            asUser.set(prev);
        }
    }

    private static void initDevice() {
        String raw = android.provider.Settings.Secure.getString(
                appCtx.getContentResolver(), android.provider.Settings.Secure.ANDROID_ID);
        if (raw == null) raw = "";
        try {
            byte[] d = MessageDigest.getInstance("SHA-256")
                    .digest(("udun-github:" + raw).getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (byte b : d) sb.append(String.format("%02x", b));
            deviceId = sb.substring(0, 32);
        } catch (GeneralSecurityException e) {
            deviceId = "";
        }
        String man = android.os.Build.MANUFACTURER == null ? "" : android.os.Build.MANUFACTURER;
        if (!man.isEmpty()) man = Character.toUpperCase(man.charAt(0)) + man.substring(1);
        String model = android.os.Build.MODEL == null ? "" : android.os.Build.MODEL;
        deviceName = (man + " " + model).trim();
    }

    /* ----------------------------- util ----------------------------- */

    private static String enc(String s) {
        try {
            return URLEncoder.encode(s, "UTF-8");
        } catch (java.io.UnsupportedEncodingException e) {
            return s; // "UTF-8" selalu ada
        }
    }

    private static String repoPath(Repo r) {
        return "/api/repos/" + enc(r.owner()) + "/" + enc(r.name);
    }

    private static String repoPath(String owner, String name) {
        return "/api/repos/" + enc(owner) + "/" + enc(name);
    }

    private static String b64u(byte[] b) {
        return Base64.encodeToString(b, Base64.URL_SAFE | Base64.NO_WRAP | Base64.NO_PADDING);
    }

    private static String sign(String key, String text) {
        try {
            javax.crypto.Mac m = javax.crypto.Mac.getInstance("HmacSHA256");
            m.init(new javax.crypto.spec.SecretKeySpec(
                    (key.isEmpty() ? "x" : key).getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return b64u(m.doFinal(text.getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException e) {
            throw new RuntimeException(e);
        }
    }

    /** Nama device yang aman dikirim: cuma karakter cetak ASCII. */
    private static String printable(String s) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c >= 32 && c <= 126) sb.append(c);
        }
        return sb.toString();
    }

    /* ------------------------- jaringan (OkHttp) ------------------------- */

    /**
     * DNS dengan cadangan. Masalah klasik di wifi: DNS bawaan router/ISP gagal atau diblokir
     * (data seluler normal). Urutan: DNS sistem -> DNS-over-HTTPS (1.1.1.1, lalu 8.8.8.8).
     * Alamat IPv4 didahulukan karena IPv6 yang rusak di wifi bikin koneksi menggantung.
     */
    private static final class FallbackDns implements Dns {
        private static final long TTL_MS = 60_000L;
        private final ConcurrentHashMap<String, Pair<Long, List<InetAddress>>> cache = new ConcurrentHashMap<>();

        private static OkHttpClient plain() {
            return PlainHolder.HTTP;
        }

        private static final class PlainHolder {
            static final OkHttpClient HTTP = new OkHttpClient.Builder()
                    .connectTimeout(5, TimeUnit.SECONDS).readTimeout(5, TimeUnit.SECONDS).build();
        }

        @Override
        public List<InetAddress> lookup(String hostname) throws UnknownHostException {
            long now = System.currentTimeMillis();
            Pair<Long, List<InetAddress>> c = cache.get(hostname);
            if (c != null && now - c.first < TTL_MS) return c.second;
            List<InetAddress> list;
            try {
                list = Dns.SYSTEM.lookup(hostname);
            } catch (UnknownHostException e) {
                list = new ArrayList<>();
            }
            if (list.isEmpty()) list = doh(hostname);
            if (list.isEmpty()) throw new UnknownHostException(hostname);
            List<InetAddress> sorted = new ArrayList<>(list);
            sorted.sort((a, b) -> (a instanceof Inet4Address ? 0 : 1) - (b instanceof Inet4Address ? 0 : 1));
            cache.put(hostname, new Pair<>(now, sorted));
            return sorted;
        }

        private List<InetAddress> doh(String host) {
            String h = enc(host);
            String[] urls = {
                    "https://1.1.1.1/dns-query?name=" + h + "&type=A",
                    "https://8.8.8.8/resolve?name=" + h + "&type=A",
            };
            for (String u : urls) {
                try {
                    Request req = new Request.Builder().url(u).header("Accept", "application/dns-json").build();
                    try (Response r = plain().newCall(req).execute()) {
                        if (!r.isSuccessful()) continue;
                        ResponseBody b = r.body();
                        if (b == null) continue;
                        JSONArray arr = new JSONObject(b.string()).optJSONArray("Answer");
                        if (arr == null) continue;
                        List<InetAddress> out = new ArrayList<>();
                        for (int i = 0; i < arr.length(); i++) {
                            JSONObject o = arr.getJSONObject(i);
                            if (o.optInt("type") == 1) {
                                out.add(InetAddress.getByName(o.getString("data"))); // literal IP, tanpa DNS
                            }
                        }
                        if (!out.isEmpty()) return out;
                    }
                } catch (Exception ignored) { /* coba penyedia berikutnya */ }
            }
            return Collections.emptyList();
        }
    }

    private static final class HttpHolder {
        static final OkHttpClient HTTP = build();
        static final OkHttpClient UPLOAD = HTTP.newBuilder().retryOnConnectionFailure(false).build();

        private static OkHttpClient build() {
            OkHttpClient.Builder b = new OkHttpClient.Builder()
                    .dns(new FallbackDns())
                    // Abaikan proxy sistem (Burp / mitmproxy / Charles lewat setelan Wi-Fi) -> trafik ga bisa disadap lewat proxy.
                    .proxy(Proxy.NO_PROXY)
                    .protocols(Collections.singletonList(Protocol.HTTP_1_1))
                    .connectTimeout(15, TimeUnit.SECONDS)
                    .readTimeout(10, TimeUnit.MINUTES)
                    .writeTimeout(10, TimeUnit.MINUTES)
                    .retryOnConnectionFailure(true);
            if (!Config.PIN_HOST.isEmpty() && Config.PINS.length >= 2) {
                CertificatePinner.Builder cp = new CertificatePinner.Builder();
                for (String pin : Config.PINS) cp.add(Config.PIN_HOST, pin);
                b.certificatePinner(cp.build());
            }
            return b.build();
        }
    }

    /** Upload: OkHttp TIDAK boleh mengulang sendiri (tanda tangan + nonce sama = ditolak server sbg replay). Retry diurus JobService dgn tanda tangan baru. */
    private static OkHttpClient httpUpload() {
        return HttpHolder.UPLOAD;
    }

    private static final MediaType OCTET = MediaType.parse("application/octet-stream");
    private static final MediaType JSON_TYPE = MediaType.parse("application/json; charset=utf-8");

    private static final class FileBody extends RequestBody {
        private final File f;

        FileBody(File f) {
            this.f = f;
        }

        @Override
        public MediaType contentType() {
            return OCTET;
        }

        @Override
        public long contentLength() {
            return f.length();
        }

        @Override
        public void writeTo(BufferedSink sink) throws IOException {
            try (Source src = Okio.source(f)) {
                sink.writeAll(src);
            }
        }
    }

    private static void syncClock(Response r) {
        String t = r.header("X-Server-Time");
        if (t == null) return;
        try {
            clockOffset = Long.parseLong(t.trim()) - System.currentTimeMillis();
        } catch (NumberFormatException ignored) { }
    }

    /** Kirim request bertanda tangan. Pemanggil WAJIB menutup Response (try-with-resources). */
    private static Response call(String method, String path) throws IOException {
        return call(method, path, true, null, 0, null);
    }

    private static Response call(String method, String path, boolean auth, RequestBody body,
                                 long len, OkHttpClient client) throws IOException {
        if (!serverConfigured()) {
            throw new ApiException(0, "not_configured", "Aplikasi ini tidak valid atau belum dikonfigurasi. Pasang APK resmi.");
        }
        if (Guard.tripped != null) {
            throw new ApiException(0, "env_blocked", "Perangkat atau lingkungan ini tidak didukung.");
        }
        Account acc = null;
        if (auth) {
            acc = cur();
            if (acc == null) throw new ApiException(401, "session_invalid", "Belum login.");
        }
        long ts = System.currentTimeMillis() + clockOffset;
        byte[] nb = new byte[16];
        rnd.nextBytes(nb);
        String nonce = b64u(nb);
        boolean needsBody = "POST".equals(method) || "PUT".equals(method) || "PATCH".equals(method);
        RequestBody rb = body;
        if (rb == null && needsBody) rb = RequestBody.create(new byte[0], (MediaType) null);
        Request.Builder rq = new Request.Builder().url(server + path).method(method, rb)
                .header("Accept", "application/json")
                .header("User-Agent", "UdunGithub/1")
                .header("X-Device-Id", deviceId)
                .header("X-Device-Name", printable(deviceName))
                .header("X-T", String.valueOf(ts))
                .header("X-N", nonce)
                .header("X-S", sign(acc == null ? appKey : acc.sk,
                        method + "\n" + path + "\n" + ts + "\n" + nonce + "\n" + deviceId + "\n" + len));
        if (acc != null) rq.header("Authorization", "Bearer " + acc.session);
        if (client == null) client = HttpHolder.HTTP;
        return client.newCall(rq.build()).execute();
    }

    private static ApiException fail(Response r, boolean drop) {
        int status = r.code();
        syncClock(r);
        String text;
        try {
            ResponseBody b = r.body();
            text = b == null ? "" : b.string();
        } catch (IOException e) {
            text = "";
        }
        String msg = "HTTP " + status;
        String code = "error";
        int retryAfter = 0;
        try {
            JSONObject j = new JSONObject(text);
            msg = j.optString("error", msg);
            code = j.optString("code", code);
            retryAfter = j.optInt("retryAfter", 0);
        } catch (JSONException ignored) { /* bukan json */ }
        if (drop && ("session_invalid".equals(code) || "github_unauthorized".equals(code))) clearSession();
        ApiException ex = new ApiException(status, code, msg);
        if (retryAfter <= 0 && r.header("Retry-After") != null) {
            try {
                retryAfter = Integer.parseInt(r.header("Retry-After").trim());
            } catch (NumberFormatException ignored) { }
        }
        ex.retryAfterSec = Math.max(retryAfter, 0);
        throw ex;
    }

    private static JSONObject readJson(Response r, boolean drop) throws IOException {
        try (Response resp = r) {
            if (!resp.isSuccessful()) throw fail(resp, drop);
            syncClock(resp);
            ResponseBody b = resp.body();
            String t = b == null ? "" : b.string();
            try {
                return t.trim().isEmpty() ? new JSONObject() : new JSONObject(t);
            } catch (JSONException e) {
                // Biasanya halaman login wifi (captive portal) atau wifi yang memblokir koneksi.
                throw new ApiException(0, "network",
                        "Jawaban tidak valid. Wifi mungkin minta login atau memblokir koneksi. Coba buka browser dulu, atau pakai data seluler.");
            }
        }
    }

    /**
     * Bungkus blok jaringan: ulangi sekali kalau jam HP melenceng (clock_skew), terjemahkan
     * error teknis jadi ApiException dengan pesan yang aman (tanpa alamat host/IP).
     */
    private static <T> T net(NetCall<T> block) {
        boolean retried = false;
        while (true) {
            try {
                return block.run();
            } catch (ApiException e) {
                // Jam HP melenceng: jam server sudah dipelajari dari respons, coba sekali lagi.
                if ("clock_skew".equals(e.code) && !retried) {
                    retried = true;
                    continue;
                }
                throw e;
            } catch (IOException e) {
                // Sengaja TANPA e.getMessage(): pesan bawaan Java memuat host/alamat tujuan.
                String msg;
                if (e instanceof UnknownHostException) {
                    msg = "Koneksi tidak ditemukan (DNS jaringan ini bermasalah). Matikan Private DNS/VPN, ganti wifi, atau pakai data seluler.";
                } else if (e instanceof SocketTimeoutException) {
                    msg = "Koneksi terlalu lambat atau diblokir jaringan ini. Coba ganti wifi atau pakai data seluler.";
                } else if (e instanceof SSLException) {
                    msg = "Koneksi aman gagal. Cek tanggal/jam HP dan jaringan, lalu coba lagi.";
                } else {
                    msg = "Gagal konek. Cek koneksi internet lalu coba lagi.";
                }
                throw new ApiException(0, "network", msg);
            } catch (JSONException e) {
                throw new ApiException(0, "bad_json", "Jawaban server tidak bisa dibaca. Coba lagi nanti.");
            } catch (Exception e) {
                if (e instanceof RuntimeException) throw (RuntimeException) e;
                throw new RuntimeException(e);
            }
        }
    }

    /** Request JSON (pemanggil HARUS di dalam blok net()). */
    private static JSONObject json(String method, String path, JSONObject body, boolean auth)
            throws IOException {
        byte[] payload = body == null ? null : body.toString().getBytes(StandardCharsets.UTF_8);
        RequestBody rb = payload == null ? null : RequestBody.create(payload, JSON_TYPE);
        return readJson(call(method, path, auth, rb, payload == null ? 0 : payload.length, null), auth);
    }

    private static JSONObject sendBytes(String method, String path, byte[] bytes) {
        return net(() -> readJson(call(method, path, true, RequestBody.create(bytes, OCTET), bytes.length,
                httpUpload()), true));
    }

    /** Kirim isi FILE (streaming, ga dimuat ke memori) — dipakai upload zip di latar belakang. */
    private static JSONObject sendFile(String method, String path, File file) {
        return net(() -> readJson(call(method, path, true, new FileBody(file), file.length(),
                httpUpload()), true));
    }

    private static void download(String path, OutputStream out) {
        net(() -> {
            try (Response r = call("GET", path)) {
                if (!r.isSuccessful()) throw fail(r, true);
                ResponseBody b = r.body();
                if (b == null) throw new IOException("kosong");
                try (InputStream in = b.byteStream()) {
                    byte[] buf = new byte[32 * 1024];
                    int n;
                    while ((n = in.read(buf)) >= 0) out.write(buf, 0, n);
                }
            }
            return null;
        });
    }

    private static String msgQ(String message) {
        return message == null || message.trim().isEmpty() ? "" : "&message=" + enc(message);
    }

    /** Toggle skip build: server nempel tag (default [skip ci]) di pesan commit. */
    private static String skipQ(boolean skip) {
        return skip ? "&skip_build=1" : "";
    }

    /* ------------------------- update aplikasi ----------------------- */

    /** Ambil info versi terbaru dari server (tanpa login). */
    public static AppUpdate appVersion() {
        return net(() -> {
            OkHttpClient client = HttpHolder.HTTP.newBuilder()
                    .connectTimeout(8, TimeUnit.SECONDS).readTimeout(8, TimeUnit.SECONDS).build();
            JSONObject j = readJson(call("GET", "/api/app-version", false, null, 0, client), false);
            return new AppUpdate(
                    j.optLong("versionCode"),
                    j.optString("versionName"),
                    j.optString("notes"),
                    j.optBoolean("force"),
                    j.optString("sha256"),
                    j.optLong("size"));
        });
    }

    /** Isi halaman Info (tombol !). Tanpa login; diedit admin lewat web (/admin/info). */
    public static AppInfo appInfo() {
        return net(() -> {
            JSONObject j = readJson(call("GET", "/api/app-info", false, null, 0, null), false);
            return new AppInfo(j.optString("title", "Info Aplikasi"), j.optString("body"), j.optLong("updatedAt"));
        });
    }

    /** Riwayat versi (tab Changelog di halaman Info). Tanpa login; diedit admin lewat web (/admin/info). */
    public static List<ChangelogEntry> appChangelog() {
        return net(() -> {
            JSONArray arr = readJson(call("GET", "/api/app-changelog", false, null, 0, null), false)
                    .getJSONArray("items");
            List<ChangelogEntry> out = new ArrayList<>();
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                out.add(new ChangelogEntry(o.optString("version"), o.optString("notes"), o.optLong("date")));
            }
            return out;
        });
    }

    /**
     * Unduh APK update langsung dari server (request ditandatangani seperti biasa).
     * [cancelled] dicek tiap potongan data; [onProgress] dipanggil (terunduh, total).
     * Return false kalau dibatalkan.
     */
    public static boolean downloadApp(File out, BooleanSupplier cancelled, BiConsumer<Long, Long> onProgress) {
        return net(() -> {
            OkHttpClient client = HttpHolder.HTTP.newBuilder()
                    .connectTimeout(15, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS).build();
            try (Response r = call("GET", "/api/app-download", false, null, 0, client)) {
                if (!r.isSuccessful()) throw fail(r, false);
                syncClock(r);
                ResponseBody body = r.body();
                if (body == null) throw new ApiException(0, "empty", "File update kosong.");
                long total = body.contentLength();
                long done = 0L;
                long lastUi = 0L;
                try (InputStream ins = body.byteStream();
                     OutputStream os = new java.io.FileOutputStream(out)) {
                    byte[] buf = new byte[32 * 1024];
                    while (true) {
                        if (cancelled.getAsBoolean()) return false;
                        int n = ins.read(buf);
                        if (n < 0) break;
                        os.write(buf, 0, n);
                        done += n;
                        long now = System.currentTimeMillis();
                        if (now - lastUi > 150) {
                            lastUi = now;
                            onProgress.accept(done, total);
                        }
                    }
                }
                onProgress.accept(done, total);
                if (done == 0L) throw new ApiException(0, "empty", "File update kosong.");
                if (total > 0 && done < total) throw new IOException("terputus");
                return true;
            }
        });
    }

    /* ---------------------------- auth ------------------------------ */

    /** Kirim GitHub token SEKALI ke server buat dapat session. Token ga disimpan. Akun baru jadi akun aktif; akun lain tetap login. */
    public static void login(String token) {
        JSONObject j = net(() -> json("POST", "/api/login",
                new JSONObject().put("token", token.trim()), false));
        JSONObject user = j.optJSONObject("user");
        String u = user == null ? "" : user.optString("login");
        if (u.isEmpty()) throw new ApiException(0, "bad_login", "Jawaban login tidak lengkap.");
        Account acc = new Account(u, j.optString("session"), j.optString("sk"));
        synchronized (Api.class) {
            // login ulang akun yang sama = ganti session lamanya
            List<Account> next = new ArrayList<>();
            for (Account a : accounts) {
                if (!a.user.equalsIgnoreCase(u)) next.add(a);
            }
            next.add(acc);
            accounts = next;
            activeUser = u;
            userId = user == null ? "" : user.optString("user_id");
            save();
        }
    }

    /** Keluar dari akun aktif SAJA (session di server dihapus). Akun lain tetap login. */
    public static void logout() {
        String u = userLogin();
        try {
            net(() -> json("POST", "/api/logout", null, true));
        } catch (Exception ignored) { /* tetap lanjut hapus lokal */ }
        removeUser(u);
    }

    /* --------------------------- chat global ------------------------- */

    private static ChatMsg parseChatMsg(JSONObject o) throws JSONException {
        ChatReply reply = null;
        JSONObject r = o.optJSONObject("replyTo");
        if (r != null) {
            reply = new ChatReply(r.optLong("id"), r.optString("user"), r.optString("text"));
        }
        return new ChatMsg(o.getLong("id"), o.getString("user"), o.optString("name"),
                o.optString("avatar"), o.getString("text"), o.getLong("ts"), reply);
    }

    private static List<ChatNotif> parseNotifs(JSONObject j) {
        List<ChatNotif> out = new ArrayList<>();
        JSONArray arr = j.optJSONArray("notifs");
        if (arr != null) {
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                out.add(new ChatNotif(o.optLong("id"), o.optString("kind"), o.optString("from"),
                        o.optString("fromName"), o.optString("title"), o.optString("text"), o.optLong("ts")));
            }
        }
        return out;
    }

    /** Ambil pesan baru. [wait]=long-poll: server nahan sampai 12 dtk sampai ada pesan baru
     *  -> pesan langsung muncul tanpa jaringan sibuk bolak-balik. */
    public static ChatPage chat(long after, boolean wait) {
        return net(() -> {
            JSONObject j = json("GET", "/api/chat?after=" + after + (wait ? "&wait=1" : ""), null, true);
            JSONArray arr = j.optJSONArray("messages");
            List<ChatMsg> list = new ArrayList<>();
            if (arr != null) {
                for (int i = 0; i < arr.length(); i++) {
                    list.add(parseChatMsg(arr.getJSONObject(i)));
                }
            }
            return new ChatPage(list, j.optLong("last"), j.optInt("online"), parseNotifs(j));
        });
    }

    /** Daftar orang buat pilihan @tag (akun yang pernah login / chat). */
    public static List<ChatUser> chatUsers() {
        return net(() -> {
            JSONArray arr = json("GET", "/api/chat/users", null, true).optJSONArray("users");
            List<ChatUser> out = new ArrayList<>();
            if (arr != null) {
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject o = arr.optJSONObject(i);
                    if (o == null) continue;
                    String u = o.optString("user");
                    if (!u.isEmpty()) out.add(new ChatUser(u, o.optString("name", u)));
                }
            }
            return out;
        });
    }

    public static void sendChat(String text, long replyTo) {
        JSONObject b = new JSONObject();
        try {
            b.put("text", text);
            if (replyTo > 0) b.put("replyTo", replyTo);
        } catch (JSONException e) {
            throw new RuntimeException(e);
        }
        net(() -> json("POST", "/api/chat", b, true));
    }

    /**
     * Ping ringan buat ikon sinyal + dot merah tombol chat di beranda: latensi (diukur di HP),
     * jumlah online, dan jumlah pesan chat yang belum dibaca. notifs selalu kosong (peek) —
     * beranda tidak memakan notif @tag/balasan, biar notifikasi Android tetap muncul nanti.
     */
    public static ChatPing chatPing() {
        return net(() -> {
            long t0 = SystemClock.elapsedRealtime();
            JSONObject j = json("GET", "/api/chat/ping?peek=1", null, true);
            long ms = SystemClock.elapsedRealtime() - t0;
            return new ChatPing(j.optInt("online"), j.optInt("unread"), ms, parseNotifs(j));
        });
    }

    /**
     * Ambil notifikasi dari antrian server TANPA long-poll — dipakai WatchJob (JobScheduler)
     * yang jalan tiap ~15 menit selagi app ditutup. peek=0: notif @tag/balasan/pesannya diambil
     * sekali lalu dikosongkan di server, lalu ditampilkan sebagai notifikasi Android.
     */
    public static ChatPing chatSync() {
        return net(() -> {
            JSONObject j = json("GET", "/api/chat/ping?peek=0", null, true);
            return new ChatPing(j.optInt("online"), j.optInt("unread"), 0, parseNotifs(j));
        });
    }

    /* ---------------------------- webhook repo ------------------------------ */

    /**
     * Status webhook repo: terpasang di server ini atau belum. Terpasang -> tiap issue baru /
     * komentar / PR / diskusi (oleh orang lain) muncul notifikasi Android di app.
     */
    public static WebhookInfo webhookInfo(String owner, String name) {
        return net(() -> {
            JSONObject j = json("GET", repoPath(owner, name) + "/webhook", null, true);
            JSONObject h = j.optJSONObject("hook");
            if (h == null) {
                return new WebhookInfo(false, 0, j.optString("url"), j.optString("secret"), "");
            }
            return new WebhookInfo(true, h.optLong("id"), h.optString("url", j.optString("url")),
                    j.optString("secret"), h.optString("events"));
        });
    }

    /** Pasang webhook repo ke server (dipasang di GitHub lewat akunmu, butuh izin hook). */
    public static WebhookInfo webhookAdd(String owner, String name) {
        return net(() -> {
            JSONObject j = json("POST", repoPath(owner, name) + "/webhook", new JSONObject(), true);
            JSONObject h = j.optJSONObject("hook");
            return new WebhookInfo(true, h == null ? 0 : h.optLong("id"),
                    h == null ? "" : h.optString("url"), j.optString("secret"),
                    h == null ? "" : h.optString("events"));
        });
    }

    /** Copot webhook repo dari server. */
    public static void webhookRemove(String owner, String name) {
        net(() -> json("DELETE", repoPath(owner, name) + "/webhook", null, true));
    }

    /* ---------------------------- repo ------------------------------ */

    public static List<Repo> repos() {
        return net(() -> {
            JSONArray arr = json("GET", "/api/repos", null, true).getJSONArray("repos");
            List<Repo> out = new ArrayList<>();
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                out.add(new Repo(o.getString("name"), o.getString("full_name"), o.optBoolean("private")));
            }
            return out;
        });
    }

    public static void createRepo(String name, boolean isPrivate) {
        net(() -> json("POST", "/api/repos",
                new JSONObject().put("name", name).put("private", isPrivate), true));
    }

    /** Ganti nama repo (PATCH /api/repos/{owner}/{repo}). Isi file & commit tidak berubah. */
    public static void renameRepo(String owner, String name, String newName) {
        net(() -> json("PATCH", repoPath(owner, name),
                new JSONObject().put("name", newName), true));
    }

    public static void deleteRepo(Repo r) {
        net(() -> json("DELETE", repoPath(r) + "?confirm=" + enc(r.name), null, true));
    }

    /* ---------------------------- files ----------------------------- */

    public static TreeResult tree(String owner, String name, String path) {
        return net(() -> {
            JSONObject j = json("GET", repoPath(owner, name) + "/tree?path=" + enc(path), null, true);
            JSONArray arr = j.getJSONArray("items");
            List<Item> items = new ArrayList<>();
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                items.add(new Item(o.getString("name"), o.getString("path"), o.getString("type"), o.optLong("size")));
            }
            return new TreeResult(j.optString("branch", "main"), items);
        });
    }

    public static void upload(String owner, String name, String path, byte[] bytes, String message) {
        sendBytes("PUT", repoPath(owner, name) + "/file?path=" + enc(path) + msgQ(message), bytes);
    }

    public static void downloadFile(String owner, String name, String path, OutputStream out) {
        download(repoPath(owner, name) + "/file?path=" + enc(path), out);
    }

    public static byte[] readFile(String owner, String name, String path) {
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        downloadFile(owner, name, path, bo);
        return bo.toByteArray();
    }

    public static void deleteFile(String owner, String name, String path, String message) {
        net(() -> json("DELETE", repoPath(owner, name) + "/file?path=" + enc(path) + msgQ(message), null, true));
    }

    /**
     * Hapus banyak file/folder SEKALIGUS dalam SATU commit (1 commit = 1 build di Vercel).
     * Return job id; pantau lewat job().
     */
    public static String deletePaths(String owner, String name, List<String> paths, String message, boolean skipBuild) {
        return net(() -> json("POST", repoPath(owner, name) + "/delete",
                new JSONObject()
                        .put("paths", new JSONArray(paths))
                        .put("message", message)
                        .put("skip_build", skipBuild), true).getString("job"));
    }

    public static void mkdir(String owner, String name, String path, String message) {
        net(() -> json("POST", repoPath(owner, name) + "/mkdir",
                new JSONObject().put("path", path).put("message", message), true));
    }

    /** return job id kalau proses panjang (folder), null kalau langsung selesai (file). */
    public static String deleteFolder(String owner, String name, String path, String message) {
        return net(() -> json("DELETE", repoPath(owner, name) + "/folder?path=" + enc(path) + msgQ(message),
                null, true).getString("job"));
    }

    /** return job id kalau proses panjang, null kalau langsung selesai. */
    public static String move(String owner, String name, String from, String to, String message) {
        return net(() -> {
            JSONObject j = json("POST", repoPath(owner, name) + "/move",
                    new JSONObject().put("from", from).put("to", to).put("message", message), true);
            return j.has("job") ? j.getString("job") : null;
        });
    }

    /* ------------------- riwayat, backup & laporan ------------------ */

    public static HistoryPage history(String repo, String query, boolean backupOnly, long before) {
        return net(() -> {
            StringBuilder q = new StringBuilder("limit=50");
            if (repo != null && !repo.isEmpty()) q.append("&repo=").append(enc(repo));
            if (query != null && !query.trim().isEmpty()) q.append("&q=").append(enc(query.trim()));
            if (backupOnly) q.append("&backup=1");
            if (before > 0) q.append("&before=").append(before);
            JSONObject j = json("GET", "/api/history?" + q, null, true);
            JSONArray arr = j.getJSONArray("items");
            List<HistoryItem> items = new ArrayList<>();
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                items.add(new HistoryItem(
                        o.getLong("id"), o.getLong("t"), o.optString("repo"), o.optString("action"), o.optString("path"),
                        o.optString("from"), o.optLong("size"), o.optBoolean("backup"), o.optLong("bsize"),
                        o.optString("gone"), o.optString("commit")));
            }
            return new HistoryPage(items, j.optBoolean("hasMore"));
        });
    }

    /** Balikin file dari backup ke repo. Isi yang sekarang di repo ikut di-backup dulu. */
    public static void restoreBackup(long id, boolean skipBuild) {
        net(() -> json("POST", "/api/history/" + id + "/restore" + (skipBuild ? "?skip_build=1" : ""), null, true));
    }

    public static void downloadBackup(long id, OutputStream out) {
        download("/api/history/" + id + "/file", out);
    }

    /** Hapus 1 catatan riwayat (beserta backup-nya). */
    public static void deleteHistoryItem(long id) {
        net(() -> json("DELETE", "/api/history/" + id, null, true));
    }

    /**
     * Bersihkan riwayat milik akun ini di server (laporan ikut reset karena dihitung dari riwayat).
     * scope: all | older (butuh [days]) | backups (buang isi backup saja). [repo] kosong = semua repo.
     */
    public static ClearResult clearHistory(String scope, int days, String repo) {
        return net(() -> {
            JSONObject b = new JSONObject().put("scope", scope);
            if (days > 0) b.put("days", days);
            if (repo != null && !repo.isEmpty()) b.put("repo", repo);
            JSONObject j = json("POST", "/api/history/clear", b, true);
            return new ClearResult(j.optInt("removed"), j.optInt("backupsRemoved"), j.optLong("freedBytes"));
        });
    }

    public static Report report(String period, String repo) {
        return net(() -> {
            long tz = java.util.TimeZone.getDefault().getOffset(System.currentTimeMillis()) / 60000;
            StringBuilder q = new StringBuilder("period=").append(enc(period)).append("&tz=").append(tz);
            if (repo != null && !repo.isEmpty()) q.append("&repo=").append(enc(repo));
            JSONObject j = json("GET", "/api/report?" + q, null, true);
            JSONObject bk = j.optJSONObject("backup");
            if (bk == null) bk = new JSONObject();
            return new Report(
                    j.optString("period"), j.optLong("from"), j.optLong("to"), j.optInt("total"),
                    j.optInt("added"), j.optInt("updated"), j.optInt("deleted"),
                    j.optInt("moved"), j.optInt("folders"), j.optInt("restored"),
                    j.optInt("uniqueFiles"),
                    pairs(j, "repos", "name", "count"), pairs(j, "files", "path", "count"), pairs(j, "daily", "date", "count"),
                    bk.optInt("count"), bk.optLong("bytes"), bk.optInt("keepDays"),
                    bk.optLong("quotaBytes"), bk.optBoolean("enabled", true));
        });
    }

    private static List<Pair<String, Integer>> pairs(JSONObject j, String key, String a, String b) throws JSONException {
        JSONArray arr = j.optJSONArray(key);
        List<Pair<String, Integer>> out = new ArrayList<>();
        if (arr == null) return out;
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.getJSONObject(i);
            out.add(new Pair<>(o.optString(a), o.optInt(b)));
        }
        return out;
    }

    /* ----------------------- zip / archive / job -------------------- */

    public static String startArchive(String owner, String name) {
        return net(() -> json("POST", repoPath(owner, name) + "/archive", null, true).getString("job"));
    }

    public static String uploadZip(String owner, String name, String mode, String zipName,
                                   String folder, String message, byte[] bytes) {
        return net(() -> {
            StringBuilder q = new StringBuilder("mode=").append(enc(mode)).append("&name=").append(enc(zipName));
            if ("folder".equals(mode) && folder != null && !folder.isEmpty()) q.append("&folder=").append(enc(folder));
            q.append(msgQ(message));
            return sendBytes("POST", repoPath(owner, name) + "/zip?" + q, bytes).getString("job");
        });
    }

    /**
     * Sama seperti uploadZip tapi dari file di cache (streaming). Semua mode = SATU commit.
     * mode: deploy | folder | root | commit (commit = staging dari app).
     */
    public static String uploadZipFile(String owner, String name, String mode, String zipName,
                                       String folder, String message, boolean skipBuild, File file) {
        return net(() -> {
            StringBuilder q = new StringBuilder("mode=").append(enc(mode)).append("&name=").append(enc(zipName));
            if ("folder".equals(mode) && folder != null && !folder.isEmpty()) q.append("&folder=").append(enc(folder));
            q.append(msgQ(message)).append(skipQ(skipBuild));
            return sendFile("POST", repoPath(owner, name) + "/zip?" + q, file).getString("job");
        });
    }

    public static Job job(String id) {
        return net(() -> {
            JSONObject j = json("GET", "/api/jobs/" + id, null, true);
            JSONArray f = j.optJSONArray("failed");
            List<String> failed = new ArrayList<>();
            if (f != null) {
                for (int i = 0; i < f.length(); i++) failed.add(f.getString(i));
            }
            Job job = new Job(
                    j.getString("id"),
                    j.optString("label"),
                    j.getString("status"),
                    j.optInt("done"),
                    j.optInt("total"),
                    j.optString("current"),
                    failed,
                    j.optInt("failedCount"),
                    j.optString("message"),
                    j.isNull("error") ? null : j.optString("error"),
                    j.optBoolean("hasResult"),
                    j.isNull("errorCode") ? "" : j.optString("errorCode"));
            job.stats = j.optJSONObject("stats"); // v1.33: hasil AI review / secret scan
            return job;
        });
    }

    public static void jobResult(String id, OutputStream out) {
        download("/api/jobs/" + id + "/result", out);
    }

    /* ----------------------------- Vercel ----------------------------- */

    private static String vp(String project) {
        return "/api/vercel/projects/" + enc(project);
    }

    private static VercelLogs logsOf(JSONObject j) throws JSONException {
        JSONArray a = j.optJSONArray("lines");
        List<VercelLog> list = new ArrayList<>();
        if (a != null) {
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                list.add(new VercelLog(
                        o.optLong("ts"), o.optString("level", "info"), o.optString("text"),
                        o.optInt("status"), o.optString("path"), o.optString("method")));
            }
        }
        return new VercelLogs(list, j.optBoolean("truncated"));
    }

    public static VercelStatus vercelStatus() {
        return net(() -> {
            JSONObject j = json("GET", "/api/vercel/status", null, true);
            JSONObject u = j.optJSONObject("user");
            return new VercelStatus(
                    j.optBoolean("connected"),
                    u == null ? "" : u.optString("username", ""),
                    j.optString("teamId"));
        });
    }

    /** Kirim token Vercel SEKALI ke server (disimpan di memori session server, bukan di HP). Balikan: daftar tim. */
    public static List<VercelTeam> vercelConnect(String token, String teamId) {
        return net(() -> {
            JSONObject b = new JSONObject().put("token", token.trim());
            if (teamId != null && !teamId.trim().isEmpty()) b.put("teamId", teamId.trim());
            JSONArray a = json("POST", "/api/vercel/connect", b, true).optJSONArray("teams");
            List<VercelTeam> out = new ArrayList<>();
            if (a != null) {
                for (int i = 0; i < a.length(); i++) {
                    JSONObject o = a.getJSONObject(i);
                    out.add(new VercelTeam(o.getString("id"), o.optString("name")));
                }
            }
            return out;
        });
    }

    public static List<VercelTeam> vercelTeams() {
        return net(() -> {
            JSONArray a = json("GET", "/api/vercel/teams", null, true).optJSONArray("teams");
            List<VercelTeam> out = new ArrayList<>();
            if (a != null) {
                for (int i = 0; i < a.length(); i++) {
                    JSONObject o = a.getJSONObject(i);
                    out.add(new VercelTeam(o.getString("id"), o.optString("name")));
                }
            }
            return out;
        });
    }

    public static void vercelSetTeam(String teamId) {
        net(() -> json("POST", "/api/vercel/team", new JSONObject().put("teamId", teamId), true));
    }

    public static void vercelDisconnect() {
        net(() -> json("POST", "/api/vercel/disconnect", null, true));
    }

    public static List<VercelProject> vercelProjects() {
        return net(() -> {
            JSONArray a = json("GET", "/api/vercel/projects", null, true).getJSONArray("projects");
            List<VercelProject> out = new ArrayList<>();
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                JSONObject l = o.optJSONObject("latest");
                out.add(new VercelProject(
                        o.getString("id"), o.getString("name"), o.optString("framework"), o.optString("repo"),
                        l == null ? "" : l.optString("state"),
                        l == null ? "" : l.optString("id"),
                        l == null ? "" : l.optString("url")));
            }
            return out;
        });
    }

    public static List<VercelEnv> vercelEnvs(String project) {
        return net(() -> {
            JSONArray a = json("GET", vp(project) + "/env", null, true).getJSONArray("envs");
            List<VercelEnv> out = new ArrayList<>();
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                JSONArray t = o.optJSONArray("target");
                List<String> targets = new ArrayList<>();
                if (t != null) {
                    for (int k = 0; k < t.length(); k++) targets.add(t.getString(k));
                }
                out.add(new VercelEnv(
                        o.getString("id"), o.getString("key"), o.optString("type"),
                        targets, o.optString("gitBranch"), o.optString("comment")));
            }
            return out;
        });
    }

    public static VercelEnvValue vercelEnvValue(String project, String envId) {
        return net(() -> {
            JSONObject j = json("GET", vp(project) + "/env/" + enc(envId), null, true);
            return new VercelEnvValue(j.optBoolean("readable"), j.optString("value"));
        });
    }

    private static JSONObject envBody(String key, String value, List<String> targets, String type) throws JSONException {
        JSONObject b = new JSONObject();
        if (key != null) b.put("key", key);
        if (value != null) b.put("value", value);
        if (targets != null && !targets.isEmpty()) b.put("target", new JSONArray(targets));
        if (type != null) b.put("type", type);
        return b;
    }

    /** Tambah env baru (kalau nama + environment yang sama sudah ada, Vercel menimpa nilainya). */
    public static void vercelAddEnv(String project, String key, String value, List<String> targets, String type) {
        net(() -> json("POST", vp(project) + "/env", envBody(key, value, targets, type), true));
    }

    /** Edit env. [value] null = nilai tidak diubah (cuma environment / tipe). */
    public static void vercelEditEnv(String project, String envId, String value, List<String> targets) {
        net(() -> json("PATCH", vp(project) + "/env/" + enc(envId), envBody(null, value, targets, null), true));
    }

    public static void vercelDeleteEnv(String project, String envId) {
        net(() -> json("DELETE", vp(project) + "/env/" + enc(envId), null, true));
    }

    public static List<VercelDeploy> vercelDeployments(String project) {
        return net(() -> {
            JSONArray a = json("GET", vp(project) + "/deployments?limit=20", null, true).getJSONArray("deployments");
            List<VercelDeploy> out = new ArrayList<>();
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                out.add(new VercelDeploy(
                        o.getString("id"), o.optString("name"), o.optString("url"), o.optString("state"),
                        o.optString("target"), o.optLong("createdAt"), o.optString("commit"), o.optString("branch")));
            }
            return out;
        });
    }

    public static String vercelDeployState(String id) {
        return net(() -> json("GET", "/api/vercel/deployments/" + enc(id), null, true)
                .getJSONObject("deployment").optString("state"));
    }

    public static VercelLogs vercelBuildLogs(String id) {
        return net(() -> logsOf(json("GET", "/api/vercel/deployments/" + enc(id) + "/build-logs?max=400", null, true)));
    }

    public static VercelLogs vercelRuntimeLogs(String project, String id) {
        return net(() -> logsOf(json("GET", vp(project) + "/deployments/" + enc(id) + "/runtime-logs?max=200", null, true)));
    }

    public static String vercelRedeploy(String id, String projectName, boolean production) {
        return net(() -> json("POST", "/api/vercel/deployments/" + enc(id) + "/redeploy",
                new JSONObject()
                        .put("name", projectName)
                        .put("target", production ? "production" : "preview"), true)
                .getJSONObject("deployment").optString("id"));
    }

    /* ---------------------------- GitHub Actions ----------------------------- */

    /** Daftar workflow runs + hitungan per status ("sukses", "gagal", dll). [status] kosong = semua. */
    public static ActionsSummary actionsRuns(String owner, String name, String status, int limit) {
        return net(() -> {
            StringBuilder q = new StringBuilder("limit=").append(limit);
            if (status != null && !status.isEmpty()) q.append("&status=").append(enc(status));
            JSONObject j = json("GET", repoPath(owner, name) + "/actions/runs?" + q, null, true);
            JSONArray arr = j.getJSONArray("runs");
            List<ActionRun> runs = new ArrayList<>();
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                runs.add(new ActionRun(
                        o.getString("id"), o.optString("name"), o.optString("workflow"), o.optString("branch"),
                        o.optString("status"), o.optString("event"), o.optString("commit"),
                        o.optLong("startedAt"), o.optLong("updatedAt")));
            }
            Map<String, Integer> count = new HashMap<>();
            JSONObject cj = j.optJSONObject("count");
            if (cj != null) {
                java.util.Iterator<String> it = cj.keys();
                while (it.hasNext()) {
                    String k = it.next();
                    count.put(k, cj.optInt(k));
                }
            }
            return new ActionsSummary(runs, count);
        });
    }

    /** Detail 1 run: status final + daftar job + step (buat cek berhasil atau eror). */
    public static ActionRunDetail actionsRun(String owner, String name, String runId) {
        return net(() -> {
            JSONObject j = json("GET", repoPath(owner, name) + "/actions/runs/" + enc(runId), null, true);
            JSONObject o = j.getJSONObject("run");
            ActionRun r = new ActionRun(
                    o.getString("id"), o.optString("name"), o.optString("workflow"), o.optString("branch"),
                    o.optString("status"), o.optString("event"), o.optString("commit"),
                    o.optLong("startedAt"), o.optLong("updatedAt"));
            JSONArray aj = o.optJSONArray("jobs");
            if (aj == null) aj = new JSONArray();
            List<ActionJob> jobs = new ArrayList<>();
            for (int i = 0; i < aj.length(); i++) {
                JSONObject jo = aj.getJSONObject(i);
                JSONArray st = jo.optJSONArray("steps");
                if (st == null) st = new JSONArray();
                List<ActionStep> steps = new ArrayList<>();
                for (int s = 0; s < st.length(); s++) {
                    JSONObject so = st.getJSONObject(s);
                    steps.add(new ActionStep(so.optString("name"), so.optInt("number"), so.optString("status")));
                }
                jobs.add(new ActionJob(
                        jo.getString("id"), jo.optString("name"), jo.optString("status"),
                        jo.optLong("startedAt"), jo.optLong("completedAt"), steps));
            }
            return new ActionRunDetail(r, jobs);
        });
    }

    /** Log LENGKAP 1 run (semua job digabung) — pas eror, ini yang dibuka. */
    public static ActionsLog actionsRunLog(String owner, String name, String runId) {
        return net(() -> {
            JSONObject j = json("GET", repoPath(owner, name) + "/actions/runs/" + enc(runId) + "/log", null, true);
            JSONArray arr = j.getJSONArray("lines");
            List<String> lines = new ArrayList<>();
            for (int i = 0; i < arr.length(); i++) lines.add(arr.getString(i));
            return new ActionsLog(lines, j.optBoolean("truncated"));
        });
    }

    /** Hapus 1 log run terpilih. */
    public static void actionsDeleteRun(String owner, String name, String runId) {
        net(() -> json("DELETE", repoPath(owner, name) + "/actions/runs/" + enc(runId), null, true));
    }

    /**
     * Hapus SEMUA log run sekaligus -> job di background (return job id).
     * keep: "" = semua, "berjalan" = biarkan yang lagi jalan, "sukses" = biarkan yang sukses.
     */
    public static String actionsClear(String owner, String name, String keep, int limit) {
        return net(() -> json("POST", repoPath(owner, name) + "/actions/clear",
                new JSONObject().put("keep", keep).put("limit", limit), true).getString("job"));
    }

    /* ------------------------ Pull Request Manager --------------------------- */

    /** Daftar PR 1 repo. state: "open" (default) | "closed" | "all". */
    public static List<Pull> pulls(String owner, String name, String state) {
        return net(() -> {
            String q = state == null || state.isEmpty() ? "" : "&state=" + enc(state);
            JSONArray arr = json("GET", repoPath(owner, name) + "/pulls?limit=50" + q, null, true)
                    .getJSONArray("pulls");
            List<Pull> out = new ArrayList<>();
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                JSONArray lb = o.optJSONArray("labels");
                List<String> labels = new ArrayList<>();
                if (lb != null) {
                    for (int k = 0; k < lb.length(); k++) labels.add(lb.optString(k));
                }
                out.add(new Pull(
                        o.getInt("number"), o.optString("title"), o.optString("user"),
                        o.optString("state", "open"), o.optBoolean("merged"), o.optBoolean("draft"),
                        o.optInt("comments"), o.optInt("commits"), o.optInt("additions"),
                        o.optInt("deletions"), o.optInt("changedFiles"), labels,
                        o.optString("head"), o.optString("headSha"), o.optString("base"),
                        o.optLong("createdAt"), o.optLong("updatedAt")));
            }
            return out;
        });
    }

    /** Detail 1 PR: overview + review + komentar + file berubah (dengan patch). */
    public static PullDetail pullDetail(String owner, String name, int number) {
        return net(() -> {
            JSONObject o = json("GET", repoPath(owner, name) + "/pulls/" + number, null, true)
                    .getJSONObject("pull");
            Pull p = new Pull(
                    o.getInt("number"), o.optString("title"), o.optString("user"),
                    o.optString("state", "open"), o.optBoolean("merged"), o.optBoolean("draft"),
                    o.optInt("comments"), o.optInt("commits"), o.optInt("additions"),
                    o.optInt("deletions"), o.optInt("changedFiles"), new ArrayList<>(),
                    o.optString("head"), o.optString("headSha"), o.optString("base"),
                    o.optLong("createdAt"), o.optLong("updatedAt"));
            List<PullReview> reviews = new ArrayList<>();
            JSONArray rv = o.optJSONArray("reviews");
            if (rv != null) {
                for (int i = 0; i < rv.length(); i++) {
                    JSONObject x = rv.getJSONObject(i);
                    reviews.add(new PullReview(x.optLong("id"), x.optString("user"),
                            x.optString("state"), x.optString("body"), x.optLong("submittedAt")));
                }
            }
            List<PullComment> comments = new ArrayList<>();
            JSONArray cm = o.optJSONArray("comments");
            if (cm != null) {
                for (int i = 0; i < cm.length(); i++) {
                    JSONObject x = cm.getJSONObject(i);
                    comments.add(new PullComment(x.optLong("id"), x.optString("user"),
                            x.optString("body"), x.optLong("createdAt"), x.optString("path")));
                }
            }
            List<PullFile> files = new ArrayList<>();
            JSONArray fl = o.optJSONArray("files");
            if (fl != null) {
                for (int i = 0; i < fl.length(); i++) {
                    JSONObject x = fl.getJSONObject(i);
                    files.add(new PullFile(x.optString("path"), x.optString("status", "modified"),
                            x.optInt("additions"), x.optInt("deletions"), x.optString("patch")));
                }
            }
            return new PullDetail(p, o.optString("body"),
                    o.isNull("mergeable") ? null : o.optBoolean("mergeable"),
                    o.optString("mergeableState"), o.optLong("mergedAt"), o.optString("mergeCommit"),
                    reviews, comments, files);
        });
    }

    /**
     * Buat review 1 PR. event: "APPROVE" (approve) | "REQUEST_CHANGES" (request changes)
     * | "COMMENT" (komentar review). body boleh kosong kecuali request changes (disarankan isi).
     */
    public static void pullReview(String owner, String name, int number, String event, String body) {
        net(() -> {
            JSONObject b = new JSONObject().put("event", event);
            if (body != null && !body.trim().isEmpty()) b.put("body", body.trim());
            return json("POST", repoPath(owner, name) + "/pulls/" + number + "/review", b, true);
        });
    }

    /** Kirim komentar umum di PR. */
    public static void pullComment(String owner, String name, int number, String body) {
        net(() -> json("POST", repoPath(owner, name) + "/pulls/" + number + "/comment",
                new JSONObject().put("body", body), true));
    }

    /**
     * Merge PR dari HP. method: "merge" | "squash" | "rebase".
     * Return SHA commit hasil merge (server balas error jelas kalau GitHub menolak).
     */
    public static String pullMerge(String owner, String name, int number, String method, String message) {
        return net(() -> {
            JSONObject b = new JSONObject().put("method", method);
            if (message != null && !message.trim().isEmpty()) b.put("message", message.trim());
            JSONObject j = json("PUT", repoPath(owner, name) + "/pulls/" + number + "/merge", b, true);
            return j.optString("sha");
        });
    }

    /** Tutup ("closed") / buka ulang ("open") PR. */
    public static void pullSetState(String owner, String name, int number, String state) {
        net(() -> json("PATCH", repoPath(owner, name) + "/pulls/" + number,
                new JSONObject().put("state", state), true));
    }

    /* --------------------------- Repository Analytics ------------------------ */

    /** Statistik repo: grafik commit, contributor, branch, jumlah issue & PR. days: 7|30|90. */
    public static AnalyticsData analytics(String owner, String name, int days) {
        return net(() -> {
            long tz = java.util.TimeZone.getDefault().getOffset(System.currentTimeMillis()) / 60000;
            JSONObject j = json("GET", repoPath(owner, name) + "/analytics?days=" + days + "&tz=" + tz,
                    null, true);
            List<Pair<String, Integer>> perDay = new ArrayList<>();
            JSONArray d = j.optJSONArray("commitsPerDay");
            if (d != null) {
                for (int i = 0; i < d.length(); i++) {
                    JSONObject x = d.getJSONObject(i);
                    perDay.add(new Pair<>(x.optString("day"), x.optInt("count")));
                }
            }
            List<CommitInfo> recent = new ArrayList<>();
            JSONArray rc = j.optJSONArray("recent");
            if (rc != null) {
                for (int i = 0; i < rc.length(); i++) {
                    JSONObject x = rc.getJSONObject(i);
                    recent.add(new CommitInfo(x.optString("sha"), x.optString("msg"),
                            x.optString("user"), x.optLong("ts")));
                }
            }
            List<Pair<String, Integer>> contrib = new ArrayList<>();
            JSONArray ct = j.optJSONArray("contributors");
            if (ct != null) {
                for (int i = 0; i < ct.length(); i++) {
                    JSONObject x = ct.getJSONObject(i);
                    contrib.add(new Pair<>(x.optString("user"), x.optInt("commits")));
                }
            }
            List<StatBranch> branches = new ArrayList<>();
            JSONArray br = j.optJSONArray("branches");
            if (br != null) {
                for (int i = 0; i < br.length(); i++) {
                    JSONObject x = br.getJSONObject(i);
                    branches.add(new StatBranch(x.optString("name"), x.optBoolean("protected"),
                            x.optString("sha")));
                }
            }
            Pair<Integer, Integer> issues = null;
            JSONObject ij = j.optJSONObject("issues");
            if (ij != null) issues = new Pair<>(ij.optInt("open"), ij.optInt("closed"));
            Pair<Integer, Integer> prs = null;
            JSONObject pj = j.optJSONObject("pulls");
            if (pj != null) prs = new Pair<>(pj.optInt("open"), pj.optInt("closed"));
            return new AnalyticsData(j.optInt("days", days),
                    j.isNull("totalCommits") ? -1 : j.optInt("totalCommits", -1),
                    j.optInt("committers"), perDay, recent, contrib, branches, issues, prs);
        });
    }

    /* --------------------------- Notification Center ------------------------- */

    /** Log notifikasi (riwayat). filter: all | unread | chat | mention | issue | pr. [repo] kosong = semua. */
    public static NotifPage notifs(String filter, String repo, int limit) {
        return net(() -> {
            StringBuilder q = new StringBuilder("filter=").append(enc(filter == null ? "all" : filter));
            if (repo != null && !repo.isEmpty()) q.append("&repo=").append(enc(repo));
            if (limit > 0) q.append("&limit=").append(limit);
            JSONObject j = json("GET", "/api/notifs?" + q, null, true);
            JSONArray arr = j.optJSONArray("items");
            List<NotifItem> items = new ArrayList<>();
            if (arr != null) {
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                items.add(new NotifItem(o.optLong("id"), o.optString("kind"), o.optString("ev"),
                        o.optString("repo"), o.optString("from"), o.optString("fromName"),
                        o.optString("title"), o.optString("text"), o.optLong("ts"),
                        o.optBoolean("read"), o.optInt("priority", 1)));
            }
            }
            return new NotifPage(items, j.optInt("unread"));
        });
    }

    /** Tandai SEMUA notif dibaca. */
    public static void notifsReadAll() {
        net(() -> json("POST", "/api/notifs/read", new JSONObject().put("all", true), true));
    }

    /** Tandai notif tertentu (id) dibaca. */
    public static void notifsReadIds(List<Long> ids) {
        net(() -> {
            JSONArray a = new JSONArray();
            for (long id : ids) a.put(id);
            return json("POST", "/api/notifs/read", new JSONObject().put("ids", a), true);
        });
    }

    /** Jumlah notif belum dibaca (buat dot merah tombol Notifikasi di beranda). */
    public static int notifsUnread() {
        return net(() -> json("GET", "/api/notifs/unread", null, true).optInt("unread"));
    }

    /** Pengaturan notif per repo (semua repo yang pernah di-set; sisanya default). */
    public static NotifSettings notifSettings() {
        return net(() -> {
            JSONObject j = json("GET", "/api/notifs/settings", null, true);
            JSONObject repos = j.optJSONObject("repos");
            List<NotifRepoSettings> out = new ArrayList<>();
            if (repos != null) {
                java.util.Iterator<String> it = repos.keys();
                while (it.hasNext()) {
                    String repo = it.next();
                    JSONObject o = repos.optJSONObject(repo);
                    if (o == null) continue;
                    out.add(new NotifRepoSettings(repo, o.optBoolean("enabled", true),
                            o.optBoolean("issue", true), o.optBoolean("pr", true),
                            o.optBoolean("discussion", true), o.optBoolean("push", false)));
                }
            }
            java.util.Collections.sort(out, (a, b) -> a.repo.compareToIgnoreCase(b.repo));
            return new NotifSettings(out);
        });
    }

    /** Set pengaturan notif 1 repo (owner/name). */
    public static void notifSetRepo(String repo, boolean enabled, boolean issue, boolean pr,
                                    boolean discussion, boolean push) {
        net(() -> json("POST", "/api/notifs/settings/repo", new JSONObject()
                .put("repo", repo)
                .put("enabled", enabled)
                .put("issue", issue)
                .put("pr", pr)
                .put("discussion", discussion)
                .put("push", push), true));
    }

    /* ------------------------------ Mini Terminal ----------------------------- */

    /** Status awal terminal: proses berjalan, vercel, versi server, daftar perintah. */
    public static TermStatus termStatus() {
        return net(() -> {
            JSONObject j = json("GET", "/api/terminal/status", null, true);
            List<TermJob> jobs = new ArrayList<>();
            JSONArray arr = j.optJSONArray("jobs");
            if (arr != null) {
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject o = arr.getJSONObject(i);
                    jobs.add(new TermJob(o.optString("id"), o.optString("label"), o.optString("status"),
                            o.optInt("done"), o.optInt("total"), o.optString("current"),
                            o.optLong("startedAt"), o.isNull("error") ? "" : o.optString("error"),
                            o.optString("message")));
                }
            }
            JSONArray wl = j.optJSONArray("whitelist");
            List<String> whitelist = new ArrayList<>();
            if (wl != null) {
                for (int i = 0; i < wl.length(); i++) whitelist.add(wl.optString(i));
            }
            return new TermStatus(j.optString("serverVersion"), j.optInt("online"),
                    j.optBoolean("vercel"), j.optString("activeJob"), jobs, whitelist);
        });
    }

    /** Jalankan 1 perintah terminal (whitelist di server). Return baris-baris output. */
    public static TermResult termCmd(String cmd) {
        return net(() -> {
            JSONObject j = json("POST", "/api/terminal", new JSONObject().put("cmd", cmd), true);
            JSONArray arr = j.optJSONArray("lines");
            List<String> lines = new ArrayList<>();
            if (arr != null) {
                for (int i = 0; i < arr.length(); i++) lines.add(arr.optString(i));
            }
            return new TermResult(lines);
        });
    }

    /* --------------------- Workflows (list + dispatch) ------------------------ */

    /** Daftar workflow repo (buat pilihan "Jalankan workflow"). */
    public static List<Workflow> workflows(String owner, String name) {
        return net(() -> {
            JSONArray arr = json("GET", repoPath(owner, name) + "/actions/workflows", null, true)
                    .getJSONArray("workflows");
            List<Workflow> out = new ArrayList<>();
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                out.add(new Workflow(o.optString("id"), o.optString("name"),
                        o.optString("file"), o.optString("state")));
            }
            return out;
        });
    }

    /** Jalankan workflow di branch tertentu (kosong = branch default). */
    public static void dispatchWorkflow(String owner, String name, String workflow, String branch) {
        net(() -> {
            JSONObject b = new JSONObject().put("workflow", workflow);
            if (branch != null && !branch.trim().isEmpty()) b.put("branch", branch.trim());
            return json("POST", repoPath(owner, name) + "/actions/dispatch", b, true);
        });
    }

    /* ============== v1.33: AI Review / Health / Security / Automation ============== */

    /** Download FOLDER sebagai ZIP (job di server; result diambil lewat jobResult). */
    public static String startArchiveFolder(String owner, String name, String folder) {
        return net(() -> json("POST", repoPath(owner, name) + "/archive?folder=" + enc(folder), null, true).getString("job"));
    }

    /**
     * AI Code Reviewer: review file SEBELUM commit. [paths] = file di repo
     * (isi diambil server), [contents] = isi staging dari app (belum di-commit).
     * Return job id; hasilnya jadi Job.stats (lihat reviewOf).
     */
    public static String review(String owner, String name, List<String> paths, Map<String, String> contents) {
        return net(() -> {
            JSONObject b = new JSONObject();
            JSONArray arr = new JSONArray();
            for (String p : paths) arr.put(p);
            b.put("paths", arr);
            if (contents != null && !contents.isEmpty()) {
                JSONObject c = new JSONObject();
                for (Map.Entry<String, String> e : contents.entrySet()) c.put(e.getKey(), e.getValue());
                b.put("contents", c);
            }
            return json("POST", repoPath(owner, name) + "/review", b, true).getString("job");
        });
    }

    /** Uraikan hasil AI review dari Job.stats (null kalau job bukan review / belum selesai). */
    public static ReviewResult reviewOf(Job j) {
        if (j == null || j.stats == null || !j.stats.has("review")) return null;
        try {
            return parseReview(j.stats.getJSONObject("review"));
        } catch (JSONException e) {
            return null;
        }
    }

    /** Uraikan hasil "AI cari bug" dari Job.stats (bentuk data sama dengan review). */
    public static ReviewResult bugsOf(Job j) {
        if (j == null || j.stats == null || !j.stats.has("bugs")) return null;
        try {
            return parseReview(j.stats.getJSONObject("bugs"));
        } catch (JSONException e) {
            return null;
        }
    }

    private static ReviewResult parseReview(JSONObject rv) throws JSONException {
        JSONArray arr = rv.optJSONArray("findings");
        List<ReviewFinding> findings = new ArrayList<>();
        if (arr != null) {
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                findings.add(new ReviewFinding(
                        o.optString("path"), o.optInt("line"), o.optString("severity", "sedang"),
                        o.optString("rule"), o.optString("title"), o.optString("message"),
                        o.optString("suggestion"), o.optString("snippet"), o.optString("source", "statis")));
            }
        }
        JSONObject c = rv.optJSONObject("count");
        JSONObject st = rv.optJSONObject("stats");
        return new ReviewResult(findings, rv.optString("summary"), rv.optString("verdict"),
                c == null ? 0 : c.optInt("tinggi"), c == null ? 0 : c.optInt("sedang"),
                c == null ? 0 : c.optInt("rendah"), st != null && st.optBoolean("aiUsed"));
    }

    /** Project Health Monitor: server + API GitHub + Vercel + kesehatan tiap repo. */
    public static HealthOverview healthOverview() {
        return net(() -> {
            JSONObject j = json("GET", "/api/health/overview", null, true);
            JSONObject o = j.optJSONObject("overall");
            JSONObject sv = j.optJSONObject("server");
            int memPct = 0;
            if (sv != null) {
                JSONObject m = sv.optJSONObject("memory");
                memPct = m == null ? 0 : m.optInt("pct");
            }
            HealthServer server = new HealthServer(
                    sv == null ? "" : sv.optString("version"), sv == null ? "" : sv.optString("node"),
                    sv == null ? "" : sv.optString("uptimeHuman"), memPct,
                    sv == null ? 0 : sv.optInt("sessions"), sv == null ? 0 : sv.optInt("online"),
                    sv == null ? 0 : sv.optInt("runningJobs"), sv == null ? 0 : sv.optInt("score"),
                    sv == null ? "" : sv.optString("status"));
            JSONObject gh = j.optJSONObject("github");
            HealthGithub github = new HealthGithub(
                    gh == null || gh.isNull("latencyMs") ? null : gh.optInt("latencyMs"),
                    gh == null || gh.isNull("remaining") ? null : gh.optInt("remaining"),
                    gh == null || gh.isNull("limit") ? null : gh.optInt("limit"),
                    gh == null ? "" : gh.optString("status"), gh == null ? "" : gh.optString("error"));
            JSONObject vc = j.optJSONObject("vercel");
            List<String> failing = new ArrayList<>();
            JSONArray fl = vc == null ? null : vc.optJSONArray("failing");
            if (fl != null) {
                for (int i = 0; i < fl.length(); i++) failing.add(fl.optString(i));
            }
            HealthVercel vercel = new HealthVercel(vc != null && vc.optBoolean("connected"),
                    vc == null || vc.isNull("projects") ? null : vc.optInt("projects"), failing);
            JSONArray arr = j.optJSONArray("repos");
            List<HealthRepo> repos = new ArrayList<>();
            if (arr != null) {
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject ro = arr.getJSONObject(i);
                    JSONObject ac = ro.optJSONObject("actions");
                    JSONObject dp = ro.optJSONObject("deploy");
                    List<String> problems = new ArrayList<>();
                    JSONArray pr = ro.optJSONArray("problems");
                    if (pr != null) {
                        for (int k = 0; k < pr.length(); k++) problems.add(pr.optString(k));
                    }
                    repos.add(new HealthRepo(
                            ro.optString("repo"), ro.optString("branch"), ro.optInt("lastPushDays", -1),
                            ro.isNull("issuesOpen") ? null : ro.optInt("issuesOpen"),
                            ro.isNull("prsOpen") ? null : ro.optInt("prsOpen"),
                            ac == null ? 0 : ac.optInt("pass"), ac == null ? 0 : ac.optInt("fail"),
                            ac == null ? 0 : ac.optInt("running"), ac == null ? "" : ac.optString("lastStatus"),
                            dp == null ? "" : dp.optString("project"),
                            dp == null ? "" : dp.optString("latestState"),
                            ro.optBoolean("webhookOn"), ro.optInt("score"), problems));
                }
            }
            List<String> priorities = new ArrayList<>();
            JSONArray pj = j.optJSONArray("priorities");
            if (pj != null) {
                for (int i = 0; i < pj.length(); i++) priorities.add(pj.optString(i));
            }
            return new HealthOverview(o == null ? 0 : o.optInt("score"), o == null ? "" : o.optString("label"),
                    server, github, vercel, repos, priorities);
        });
    }

    /** Security Center: audit token + riwayat aktivitas akun + cek konfigurasi server. */
    public static SecurityAudit securityAudit() {
        return net(() -> {
            JSONObject j = json("GET", "/api/security/audit", null, true);
            JSONObject t = j.optJSONObject("token");
            List<String> scopes = new ArrayList<>();
            JSONArray sc = t == null ? null : t.optJSONArray("scopes");
            if (sc != null) {
                for (int i = 0; i < sc.length(); i++) scopes.add(sc.optString(i));
            }
            List<String> recs = new ArrayList<>();
            JSONArray rc = t == null ? null : t.optJSONArray("recommendations");
            if (rc != null) {
                for (int i = 0; i < rc.length(); i++) recs.add(rc.optString(i));
            }
            TokenAudit token = new TokenAudit(
                    t == null ? "" : t.optString("user"), t == null ? "" : t.optString("tokenType"),
                    scopes, t == null ? "" : t.optString("risk"), recs,
                    t != null && t.optBoolean("twoFactor"));
            JSONArray ac = j.optJSONArray("activity");
            List<SecEvent> activity = new ArrayList<>();
            if (ac != null) {
                for (int i = 0; i < ac.length(); i++) {
                    JSONObject o = ac.getJSONObject(i);
                    activity.add(new SecEvent(o.optString("text"), o.optString("repo"),
                            o.optLong("ts"), o.optBoolean("public")));
                }
            }
            JSONArray cc = j.optJSONArray("checks");
            List<SecCheck> checks = new ArrayList<>();
            if (cc != null) {
                for (int i = 0; i < cc.length(); i++) {
                    JSONObject o = cc.getJSONObject(i);
                    checks.add(new SecCheck(o.optString("area"), o.optString("level"),
                            o.optString("title"), o.optString("detail"), o.optString("fix")));
                }
            }
            return new SecurityAudit(token, activity, checks);
        });
    }

    /** Pindai repo cari secret/kredensial terekspos. depth 1 = file kredensial saja. Return job id. */
    public static String secretScan(String owner, String name, int depth) {
        return net(() -> json("POST", repoPath(owner, name) + "/secret-scan",
                new JSONObject().put("depth", depth), true).getString("job"));
    }

    /** Uraikan hasil secret scan dari Job.stats (null kalau bukan scan / belum selesai). */
    public static List<SecretFinding> scanFindings(Job j) {
        List<SecretFinding> out = new ArrayList<>();
        if (j == null || j.stats == null || !j.stats.has("scan")) return out;
        try {
            JSONArray arr = j.stats.getJSONObject("scan").optJSONArray("findings");
            if (arr == null) return out;
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                out.add(new SecretFinding(o.optString("path"), o.optInt("line"),
                        o.optString("severity", "sedang"), o.optString("label"),
                        o.optString("rule"), o.optString("snippet")));
            }
        } catch (JSONException ignored) { /* jawaban rusak -> daftar kosong */ }
        return out;
    }

    /** Pengaturan otomasi 1 repo + daftar workflow & project Vercel buat pilihan. */
    public static AutomationInfo automationInfo(String owner, String name) {
        return net(() -> {
            JSONObject j = json("GET", repoPath(owner, name) + "/automation", null, true);
            AutoSettings settings = parseAutoSettings(j.optJSONObject("settings"));
            JSONArray wf = j.optJSONArray("workflows");
            List<Workflow> workflows = new ArrayList<>();
            if (wf != null) {
                for (int i = 0; i < wf.length(); i++) {
                    JSONObject o = wf.getJSONObject(i);
                    workflows.add(new Workflow(o.optString("id"), o.optString("name"),
                            o.optString("file"), o.optString("state")));
                }
            }
            JSONArray vp = j.optJSONArray("vercelProjects");
            List<String> projects = new ArrayList<>();
            if (vp != null) {
                for (int i = 0; i < vp.length(); i++) projects.add(vp.optString(i));
            }
            return new AutomationInfo(j.optString("repo"), settings, workflows, projects,
                    j.optBoolean("vercelConnected"));
        });
    }

    private static AutoSettings parseAutoSettings(JSONObject o) throws JSONException {
        if (o == null) return null;
        List<AutoSchedule> schedules = new ArrayList<>();
        JSONArray sc = o.optJSONArray("schedules");
        if (sc != null) {
            for (int i = 0; i < sc.length(); i++) {
                JSONObject x = sc.getJSONObject(i);
                schedules.add(new AutoSchedule(x.optString("id"), x.optString("name"),
                        x.optString("workflow"), x.optString("branch"), x.optInt("intervalMin"),
                        x.optLong("lastRunAt"), x.optString("lastStatus"), x.optLong("nextRunAt"),
                        x.optBoolean("enabled", true)));
            }
        }
        JSONObject ad = o.optJSONObject("autoDeploy");
        JSONObject ab = o.optJSONObject("autoBuild");
        return new AutoSettings(
                ad != null && ad.optBoolean("on"), ad == null ? "" : ad.optString("project"),
                ab != null && ab.optBoolean("on"), ab == null ? "" : ab.optString("workflow"),
                ab == null ? "" : ab.optString("branch"), o.optBoolean("notifyFail", true), schedules);
    }

    /**
     * Update pengaturan otomasi. Isi patch sesuai kebutuhan:
     * {autoDeploy:{on,project}, autoBuild:{on,workflow,branch}, notifyFail,
     *  addSchedule:{name,workflow,branch,intervalMin}, removeSchedule:id,
     *  toggleSchedule:{id,enabled}, testNow:true}
     * Return settings terbaru (null = belum ada).
     */
    public static AutoSettings automationUpdate(String owner, String name, JSONObject patch) {
        return net(() -> parseAutoSettings(json("POST", repoPath(owner, name) + "/automation", patch, true)
                .optJSONObject("settings")));
    }

    /* ===================== v1.34: fitur baru (server v2.14) ===================== */

    /* ---------------------- Repository Dashboard ---------------------------- */

    /** Dashboard 1 repo: aktivitas commit, branch, issue, PR, build, deploy. days: 7|14|30. */
    public static DashboardData dashboard(String owner, String name, int days) {
        return net(() -> {
            long tz = java.util.TimeZone.getDefault().getOffset(System.currentTimeMillis()) / 60000;
            JSONObject j = json("GET", repoPath(owner, name) + "/dashboard?days=" + days + "&tz=" + tz, null, true);
            List<Pair<String, Integer>> series = new ArrayList<>();
            JSONArray sr = j.optJSONArray("series");
            if (sr != null) {
                for (int i = 0; i < sr.length(); i++) {
                    JSONObject x = sr.getJSONObject(i);
                    series.add(new Pair<>(x.optString("day"), x.optInt("count")));
                }
            }
            CommitInfo last = null;
            JSONObject lc = j.optJSONObject("lastCommit");
            if (lc != null) {
                last = new CommitInfo(lc.optString("sha"), lc.optString("msg"), lc.optString("user"), lc.optLong("ts"));
            }
            List<Pair<String, Integer>> top = new ArrayList<>();
            JSONArray tc = j.optJSONArray("topContributors");
            if (tc != null) {
                for (int i = 0; i < tc.length(); i++) {
                    JSONObject x = tc.getJSONObject(i);
                    top.add(new Pair<>(x.optString("user"), x.optInt("commits")));
                }
            }
            DashBuilds builds;
            JSONObject bj = j.optJSONObject("builds");
            if (bj == null) {
                builds = new DashBuilds(0, 0, 0, 0, "", "", 0);
            } else {
                JSONObject bl = bj.optJSONObject("last");
                builds = new DashBuilds(bj.optInt("sukses"), bj.optInt("gagal"), bj.optInt("jalan"),
                        bj.optInt("lain"), bl == null ? "" : bl.optString("status"),
                        bl == null ? "" : bl.optString("name"), bl == null ? 0 : bl.optLong("ts"));
            }
            Pair<String, String> deploy = null;
            JSONObject dj = j.optJSONObject("deploy");
            if (dj != null) deploy = new Pair<>(dj.optString("project"), dj.optString("state"));
            return new DashboardData(j.optString("repo"), j.optString("branch"),
                    j.isNull("commits30") ? null : j.optInt("commits30"),
                    series, last, j.optInt("committers"), top,
                    j.isNull("branches") ? null : j.optInt("branches"),
                    j.isNull("issuesOpen") ? null : j.optInt("issuesOpen"),
                    j.isNull("prsOpen") ? null : j.optInt("prsOpen"),
                    builds, deploy);
        });
    }

    /* -------------------------------- Git Graph ------------------------------ */

    /** Riwayat commit + parent (buat grafik). limit 1-100, branch kosong = default. */
    public static GraphResult commitsGraph(String owner, String name, int limit, String branch) {
        return net(() -> {
            StringBuilder q = new StringBuilder("?limit=").append(limit);
            if (branch != null && !branch.trim().isEmpty()) q.append("&branch=").append(enc(branch.trim()));
            JSONObject j = json("GET", repoPath(owner, name) + "/commits/graph" + q, null, true);
            JSONArray arr = j.optJSONArray("commits");
            List<GraphCommit> commits = new ArrayList<>();
            if (arr != null) {
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject o = arr.getJSONObject(i);
                    List<String> parents = new ArrayList<>();
                    JSONArray pa = o.optJSONArray("parents");
                    if (pa != null) {
                        for (int k = 0; k < pa.length(); k++) parents.add(pa.optString(k));
                    }
                    commits.add(new GraphCommit(o.optString("sha"), parents,
                            o.optString("msg"), o.optString("user"), o.optLong("ts")));
                }
            }
            return new GraphResult(j.optString("branch"), commits);
        });
    }

    /* ---------------------------- Smart Diff Viewer --------------------------- */

    /** Banding 2 ref (sha/branch): file berubah + patch. */
    public static CompareResult compare(String owner, String name, String base, String head) {
        return net(() -> {
            JSONObject j = json("GET", repoPath(owner, name) + "/compare?base=" + enc(base)
                    + "&head=" + enc(head), null, true);
            JSONArray arr = j.optJSONArray("files");
            List<CompareFile> files = new ArrayList<>();
            if (arr != null) {
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject o = arr.getJSONObject(i);
                    files.add(new CompareFile(o.optString("path"), o.optString("status", "modified"),
                            o.optInt("additions"), o.optInt("deletions"), o.optString("patch"),
                            o.optString("previous")));
                }
            }
            return new CompareResult(j.optString("base"), j.optString("head"), j.optString("status"),
                    j.optInt("ahead"), j.optInt("behind"), j.optInt("totalCommits"), files,
                    j.optBoolean("truncated"));
        });
    }

    /** Komentar diff milik user ini untuk pasangan ref tertentu ("" = semua). */
    public static List<DiffComment> diffComments(String owner, String name, String base, String head) {
        return net(() -> {
            StringBuilder q = new StringBuilder("?");
            if (base != null && !base.isEmpty()) q.append("base=").append(enc(base)).append('&');
            if (head != null && !head.isEmpty()) q.append("head=").append(enc(head)).append('&');
            JSONArray arr = json("GET", repoPath(owner, name) + "/diff-comments" + q, null, true)
                    .optJSONArray("comments");
            List<DiffComment> out = new ArrayList<>();
            if (arr != null) {
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject o = arr.getJSONObject(i);
                    out.add(new DiffComment(o.optLong("id"), o.optString("repo"), o.optString("base"),
                            o.optString("head"), o.optString("path"), o.optInt("line"),
                            o.optString("text"), o.optLong("ts")));
                }
            }
            return out;
        });
    }

    /** Tambah komentar di 1 perubahan diff. */
    public static void addDiffComment(String owner, String name, String base, String head,
                                      String path, int line, String text) {
        net(() -> json("POST", repoPath(owner, name) + "/diff-comments",
                new JSONObject()
                        .put("base", base == null ? "" : base)
                        .put("head", head == null ? "" : head)
                        .put("path", path)
                        .put("line", line)
                        .put("text", text), true));
    }

    /** Hapus komentar diff milik sendiri. */
    public static void deleteDiffComment(String owner, String name, long id) {
        net(() -> json("DELETE", repoPath(owner, name) + "/diff-comments/" + id, null, true));
    }

    /* ------------------------------ AI (v1.34) ------------------------------- */

    /** Analisis struktur project → job (hasil di Job.stats.structure → structureOf). */
    public static String aiStructure(String owner, String name) {
        return net(() -> json("POST", repoPath(owner, name) + "/ai/structure", new JSONObject(), true)
                .getString("job"));
    }

    /** Uraikan hasil struktur dari Job.stats (null kalau bukan/belum). */
    public static AiStructure structureOf(Job j) {
        if (j == null || j.stats == null || !j.stats.has("structure")) return null;
        try {
            JSONObject st = j.stats.getJSONObject("structure");
            List<Pair<String, Integer>> langs = new ArrayList<>();
            JSONArray la = st.optJSONArray("langs");
            if (la != null) {
                for (int i = 0; i < la.length(); i++) {
                    JSONObject x = la.getJSONObject(i);
                    langs.add(new Pair<>(x.optString("name"), x.optInt("files")));
                }
            }
            List<String> ci = strList(st, "ci");
            List<String> manifest = strList(st, "manifest");
            List<String> entries = strList(st, "entries");
            List<String> docs = strList(st, "docs");
            List<String> big = strList(st, "bigFiles");
            return new AiStructure(st.optString("summary"), st.optString("aiSummary"),
                    st.optInt("fileCount"), langs, ci, manifest, entries, docs, st.optInt("tests"), big);
        } catch (JSONException e) {
            return null;
        }
    }

    private static List<String> strList(JSONObject o, String key) throws JSONException {
        List<String> out = new ArrayList<>();
        JSONArray a = o.optJSONArray(key);
        if (a != null) {
            for (int i = 0; i < a.length(); i++) out.add(a.optString(i));
        }
        return out;
    }

    /** Penjelasan 1 file (AI + outline statis). */
    public static AiExplain aiExplain(String owner, String name, String path) {
        return net(() -> {
            JSONObject x = json("POST", repoPath(owner, name) + "/ai/explain",
                    new JSONObject().put("path", path), true).getJSONObject("explain");
            return new AiExplain(x.optString("path"), x.optInt("lines"), x.optLong("bytes"),
                    x.optString("outline"), x.optString("explanation"), x.optBoolean("aiUsed"));
        });
    }

    /** AI cari bug → job (hasil di Job.stats.bugs; bentuknya sama dengan review). */
    public static String aiBugs(String owner, String name, List<String> paths, Map<String, String> contents) {
        return net(() -> {
            JSONObject b = new JSONObject();
            JSONArray arr = new JSONArray();
            for (String p : paths) arr.put(p);
            b.put("paths", arr);
            if (contents != null && !contents.isEmpty()) {
                JSONObject c = new JSONObject();
                for (Map.Entry<String, String> e : contents.entrySet()) c.put(e.getKey(), e.getValue());
                b.put("contents", c);
            }
            return json("POST", repoPath(owner, name) + "/ai/bugs", b, true).getString("job");
        });
    }

    /** AI sarankan pesan commit. contents boleh null (cuma nama file). */
    public static AiCommitMsg aiCommitMsg(String owner, String name, List<String> paths,
                                          Map<String, String> contents, int added, int changed, int removed) {
        return net(() -> {
            JSONObject b = new JSONObject();
            JSONArray arr = new JSONArray();
            for (String p : paths) arr.put(p);
            b.put("paths", arr);
            b.put("counts", new JSONObject().put("added", added).put("changed", changed).put("removed", removed));
            if (contents != null && !contents.isEmpty()) {
                JSONObject c = new JSONObject();
                for (Map.Entry<String, String> e : contents.entrySet()) c.put(e.getKey(), e.getValue());
                b.put("contents", c);
            }
            JSONObject r = json("POST", repoPath(owner, name) + "/ai/commit-msg", b, true).getJSONObject("commit");
            return new AiCommitMsg(r.optString("message"), r.optString("source", "statis"));
        });
    }

    /** Chat AI dengan konteks repo. history = pesan sebelumnya (maks 8). */
    public static AiAnswer aiChat(String owner, String name, String question,
                                  List<AiMsg> history, String path) {
        return net(() -> {
            JSONObject b = new JSONObject().put("question", question);
            if (history != null && !history.isEmpty()) {
                JSONArray h = new JSONArray();
                int start = Math.max(0, history.size() - 8);
                for (int i = start; i < history.size(); i++) {
                    AiMsg m = history.get(i);
                    h.put(new JSONObject().put("role", "ai".equals(m.role) ? "assistant" : "user")
                            .put("content", m.text));
                }
                b.put("history", h);
            }
            if (path != null && !path.trim().isEmpty()) b.put("path", path.trim());
            JSONObject r = json("POST", repoPath(owner, name) + "/ai/chat", b, true).getJSONObject("chat");
            return new AiAnswer(r.optString("answer"), r.optBoolean("aiUsed"));
        });
    }

    /* ---------------------------- Pencarian global --------------------------- */

    /** Cari nama file + isi file (server membatasi blob yang dibaca). */
    public static SearchResult searchRepo(String owner, String name, String query) {
        return net(() -> {
            JSONObject j = json("GET", repoPath(owner, name) + "/search?q=" + enc(query), null, true);
            JSONArray arr = j.optJSONArray("results");
            List<SearchHit> results = new ArrayList<>();
            if (arr != null) {
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject o = arr.getJSONObject(i);
                    results.add(new SearchHit(o.optString("path"), o.optInt("line"), o.optString("text"),
                            o.optLong("size"), o.optString("match", "isi")));
                }
            }
            return new SearchResult(j.optString("query"), results, j.optInt("scanned"), j.optBoolean("more"));
        });
    }

    /* ------------------------------ Copy paths ------------------------------- */

    /**
     * Salin / pindah (cut) banyak path ke folder tujuan dalam 1 commit.
     * dest kosong = root repo. Return job id.
     */
    public static String copyPaths(String owner, String name, List<String> paths, String dest,
                                   boolean cut, String message, boolean skipBuild) {
        return net(() -> {
            JSONObject b = new JSONObject()
                    .put("paths", new JSONArray(paths))
                    .put("dest", dest == null ? "" : dest)
                    .put("cut", cut)
                    .put("message", message == null ? "" : message)
                    .put("skip_build", skipBuild);
            return json("POST", repoPath(owner, name) + "/copy", b, true).getString("job");
        });
    }

    /* ---------------------------- Webhook Manager ---------------------------- */

    /** SEMUA hook di repo (bukan cuma milik server) + URL & secret server. */
    public static Pair<List<RepoHook>, Pair<String, String>> hookManager(String owner, String name) {
        return net(() -> {
            JSONObject j = json("GET", repoPath(owner, name) + "/webhooks", null, true);
            JSONArray arr = j.optJSONArray("hooks");
            List<RepoHook> hooks = new ArrayList<>();
            if (arr != null) {
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject o = arr.getJSONObject(i);
                    List<String> events = new ArrayList<>();
                    JSONArray ev = o.optJSONArray("events");
                    if (ev != null) {
                        for (int k = 0; k < ev.length(); k++) events.add(ev.optString(k));
                    }
                    hooks.add(new RepoHook(o.optLong("id"), o.optBoolean("active"), o.optString("url"),
                            o.optString("type"), events));
                }
            }
            return new Pair<>(hooks, new Pair<>(j.optString("serverUrl"), j.optString("serverHookSecret")));
        });
    }

    /** Kirim ping ke 1 hook (GitHub mengirim event ping ke URL hook itu). */
    public static void hookPing(String owner, String name, long hookId) {
        net(() -> json("POST", repoPath(owner, name) + "/webhooks/" + hookId + "/ping", new JSONObject(), true));
    }

    /** Hapus 1 hook repo (id dari hookManager). */
    public static void hookDelete(String owner, String name, long hookId) {
        net(() -> json("DELETE", repoPath(owner, name) + "/webhooks/" + hookId, null, true));
    }

    /** Log pengiriman webhook ke server (terbaru dulu). */
    public static List<HookLog> webhookLogs(String repo, String ev, int limit) {
        return net(() -> {
            StringBuilder q = new StringBuilder("limit=").append(Math.max(1, limit));
            if (repo != null && !repo.isEmpty()) q.append("&repo=").append(enc(repo));
            if (ev != null && !ev.isEmpty()) q.append("&ev=").append(enc(ev));
            JSONArray arr = json("GET", "/api/webhooks/logs?" + q, null, true).optJSONArray("logs");
            List<HookLog> out = new ArrayList<>();
            if (arr != null) {
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject o = arr.getJSONObject(i);
                    out.add(new HookLog(o.optLong("id"), o.optString("repo"), o.optString("ev"),
                            o.optString("delivery"), o.optLong("ts"), o.optString("status"),
                            o.optString("note"), o.optInt("notifs"), o.optBoolean("hasPayload")));
                }
            }
            return out;
        });
    }

    /** Jalankan ulang payload webhook tercatat. Return true kalau berhasil diputar. */
    public static boolean webhookRetry(long logId) {
        return net(() -> json("POST", "/api/webhooks/logs/" + logId + "/retry", new JSONObject(), true)
                .optBoolean("ok"));
    }

    /* ------------------------------ Build Queue ------------------------------ */

    /** Daftar job antrean milik akun ini + statistik server. */
    public static Pair<List<QueueJob>, QueueStats> queueList(String status) {
        return net(() -> {
            String q = status == null || status.isEmpty() ? "" : "&status=" + enc(status);
            JSONObject j = json("GET", "/api/queue?limit=50" + q, null, true);
            JSONArray arr = j.optJSONArray("jobs");
            List<QueueJob> jobs = new ArrayList<>();
            if (arr != null) {
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject o = arr.getJSONObject(i);
                    jobs.add(new QueueJob(o.optString("id"), o.optString("kind"), o.optString("label"),
                            o.optJSONObject("payload"), o.optInt("priority", 5), o.optString("status"),
                            o.optString("note"), o.optLong("createdAt"), o.optLong("startedAt"),
                            o.optLong("finishedAt"), o.optString("error")));
                }
            }
            return new Pair<>(jobs, queueStatsOf(j.optJSONObject("stats")));
        });
    }

    private static QueueStats queueStatsOf(JSONObject o) {
        if (o == null) o = new JSONObject();
        return new QueueStats(o.optInt("queued"), o.optInt("waiting"), o.optInt("running"),
                o.optInt("done"), o.optInt("error"), o.optInt("canceled"),
                o.optInt("concurrency"), o.optInt("total"));
    }

    /** Masukkan job ke antrean build server. payload = {"owner":..,"repo":..,...}. Return job id. */
    public static String queueEnqueue(String kind, JSONObject payload, int priority) {
        return net(() -> json("POST", "/api/queue", new JSONObject()
                .put("kind", kind).put("payload", payload).put("priority", priority), true)
                .getJSONObject("job").optString("id"));
    }

    /** Batalkan job antrean yang belum jalan. */
    public static void queueCancel(String id) {
        net(() -> json("POST", "/api/queue/" + id + "/cancel", new JSONObject(), true));
    }

    /* ------------------------------ Rate Monitor ----------------------------- */

    /** Kuota GitHub API + peringatan + riwayat pemakaian. */
    public static RateStatus rateStatus() {
        return net(() -> {
            JSONObject j = json("GET", "/api/rate", null, true);
            List<String> warnings = new ArrayList<>();
            JSONArray w = j.optJSONArray("warnings");
            if (w != null) {
                for (int i = 0; i < w.length(); i++) warnings.add(w.optString(i));
            }
            List<Pair<Long, Integer>> history = new ArrayList<>();
            JSONArray h = j.optJSONArray("history");
            if (h != null) {
                for (int i = 0; i < h.length(); i++) {
                    JSONObject x = h.getJSONObject(i);
                    history.add(new Pair<>(x.optLong("t"), x.optInt("remaining")));
                }
            }
            JSONObject req = j.optJSONObject("requests");
            return new RateStatus(
                    j.isNull("limit") ? null : j.optInt("limit"),
                    j.isNull("remaining") ? null : j.optInt("remaining"),
                    j.isNull("used") ? null : j.optInt("used"),
                    j.optLong("resetAt"),
                    j.isNull("pct") ? null : j.optInt("pct"),
                    j.optString("level", "unknown"),
                    warnings,
                    req == null ? 0 : req.optInt("session"),
                    req == null ? 0 : req.optInt("serverToday"),
                    req == null ? "" : req.optString("lastPath"),
                    history);
        });
    }

    /* --------------------------- Deployment Dashboard ------------------------- */

    /** Overview Vercel: project, chart deployment, domain, jumlah env. */
    public static VercelOverview vercelOverview() {
        return net(() -> {
            JSONObject j = json("GET", "/api/vercel/overview", null, true);
            JSONArray pa = j.optJSONArray("projects");
            List<VercelProject> projects = new ArrayList<>();
            if (pa != null) {
                for (int i = 0; i < pa.length(); i++) {
                    JSONObject o = pa.getJSONObject(i);
                    JSONObject l = o.optJSONObject("latest");
                    projects.add(new VercelProject(o.optString("id"), o.optString("name"),
                            o.optString("framework"), o.optString("repo"),
                            l == null ? "" : l.optString("state"),
                            l == null ? "" : l.optString("id"),
                            l == null ? "" : l.optString("url")));
                }
            }
            List<Pair<String, Integer>> perDay = new ArrayList<>();
            JSONArray d = j.optJSONArray("deploysPerDay");
            if (d != null) {
                for (int i = 0; i < d.length(); i++) {
                    JSONObject x = d.getJSONObject(i);
                    perDay.add(new Pair<>(x.optString("day"), x.optInt("count")));
                }
            }
            JSONObject st = j.optJSONObject("deployStats");
            List<VercelDomain> domains = new ArrayList<>();
            JSONArray da = j.optJSONArray("domains");
            if (da != null) {
                for (int i = 0; i < da.length(); i++) {
                    JSONObject x = da.getJSONObject(i);
                    domains.add(new VercelDomain(x.optString("name"), x.optLong("createdAt"),
                            x.optBoolean("verified", true)));
                }
            }
            List<Pair<String, Integer>> envs = new ArrayList<>();
            JSONArray ec = j.optJSONArray("envCounts");
            if (ec != null) {
                for (int i = 0; i < ec.length(); i++) {
                    JSONObject x = ec.getJSONObject(i);
                    envs.add(new Pair<>(x.optString("project"), x.optInt("envs")));
                }
            }
            return new VercelOverview(projects, perDay,
                    st == null ? 0 : st.optInt("total"), st == null ? 0 : st.optInt("ok"),
                    st == null ? 0 : st.optInt("error"), domains, envs);
        });
    }

    /* ------------------------- Security scan (deep) --------------------------- */

    /** Advanced Security Scanner: secret + dependensi + konfigurasi + permission → job. */
    public static String securityScan(String owner, String name) {
        return net(() -> json("POST", repoPath(owner, name) + "/security-scan", new JSONObject(), true)
                .getString("job"));
    }

    /** Uraikan hasil security scan dari Job.stats (null kalau bukan/belum selesai). */
    public static List<SecFinding> secFindingsOf(Job j) {
        List<SecFinding> out = new ArrayList<>();
        if (j == null || j.stats == null || !j.stats.has("sec")) return out;
        try {
            JSONObject sec = j.stats.getJSONObject("sec");
            JSONArray arr = sec.optJSONArray("findings");
            if (arr != null) {
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject o = arr.getJSONObject(i);
                    out.add(new SecFinding(o.optString("area"), o.optString("severity"),
                            o.optString("title"), o.optString("detail"), o.optString("fix"),
                            o.optString("path")));
                }
            }
        } catch (JSONException ignored) { /* jawaban rusak */ }
        return out;
    }

    /* ---------------------------- Notification 2.0 ---------------------------- */

    /** Grup notif per repo: [repo, total, unread]. repo "" = chat/mention. */
    public static List<NotifGroup> notifGroups() {
        return net(() -> {
            JSONArray arr = json("GET", "/api/notifs/groups", null, true).optJSONArray("groups");
            List<NotifGroup> out = new ArrayList<>();
            if (arr != null) {
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject o = arr.getJSONObject(i);
                    out.add(new NotifGroup(o.optString("repo"), o.optInt("total"), o.optInt("unread")));
                }
            }
            return out;
        });
    }

    /* ===================== v1.35 — 20 FITUR BARU ========================= */
    /* Semua method BLOCKING, panggil dari BaseActivity.task(). Pemetaan path
     * mengikuti konvensi lama: repoPath() + endpoint server v2.15.           */

    /* ------------------------------- 1. Copilot Mini --------------------- */

    /** Copilot Mini: susun rencana perubahan dari instruksi -> jobId (poll job). */
    public static String copilotPlan(String owner, String name, String instruction,
                                     List<String> contextPaths, Map<String, String> contents) {
        return net(() -> {
            JSONObject b = new JSONObject().put("instruction", instruction);
            if (contextPaths != null && !contextPaths.isEmpty()) {
                JSONArray arr = new JSONArray();
                for (String p : contextPaths) arr.put(p);
                b.put("contextPaths", arr);
            }
            if (contents != null && !contents.isEmpty()) {
                JSONObject c = new JSONObject();
                for (Map.Entry<String, String> e : contents.entrySet()) c.put(e.getKey(), e.getValue());
                b.put("contents", c);
            }
            return json("POST", repoPath(owner, name) + "/ai/copilot", b, true).getString("job");
        });
    }

    /** Uraikan rencana Copilot Mini dari Job.stats. */
    public static CopilotPlan copilotPlanOf(Job j) {
        if (j == null || j.stats == null || !j.stats.has("copilot")) return null;
        try {
            JSONObject p = j.stats.getJSONObject("copilot");
            return new CopilotPlan(parseGenFiles(p.optJSONArray("files")),
                    p.optString("notes"), p.optString("source", "statis"));
        } catch (JSONException e) {
            return null;
        }
    }

    /** Copilot Mini: terapkan rencana (1 commit) -> jobId. */
    public static String copilotApply(String owner, String name, List<GenFile> files, String message) {
        return net(() -> json("POST", repoPath(owner, name) + "/ai/copilot/apply",
                planBody(files, message), true).getString("job"));
    }

    private static JSONObject planBody(List<GenFile> files, String message) throws JSONException {
        JSONArray arr = new JSONArray();
        for (GenFile f : files) {
            JSONObject o = new JSONObject().put("path", f.path).put("action", f.action);
            if (f.content != null) o.put("content", f.content);
            arr.put(o);
        }
        JSONObject b = new JSONObject().put("files", arr);
        if (message != null && !message.trim().isEmpty()) b.put("message", message.trim());
        return b;
    }

    private static List<GenFile> parseGenFiles(JSONArray arr) throws JSONException {
        List<GenFile> out = new ArrayList<>();
        if (arr != null) {
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                out.add(new GenFile(o.optString("path"), o.optString("action", "update"),
                        o.isNull("content") ? "" : o.optString("content")));
            }
        }
        return out;
    }

    /* --------------------------- 2. Backup Repository -------------------- */

    public static BackupInfo repoBackupInfo(String owner, String name) {
        return net(() -> {
            JSONObject j = json("GET", repoPath(owner, name) + "/repobackup", null, true);
            JSONObject st = j.optJSONObject("settings");
            List<BackupItem> items = new ArrayList<>();
            JSONArray arr = j.optJSONArray("items");
            if (arr != null) {
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject o = arr.getJSONObject(i);
                    items.add(new BackupItem(o.optLong("id"), o.optString("repo"), o.optString("branch"),
                            o.optLong("bytes"), o.optInt("files"), o.optLong("ts"), o.optBoolean("auto")));
                }
            }
            return new BackupInfo(st != null && st.optBoolean("auto"),
                    st == null ? 12 : st.optInt("hours", 12), st == null ? 3 : st.optInt("keep", 3),
                    st == null ? 0 : st.optLong("lastRun"), j.optInt("count"), j.optLong("bytes", 0),
                    j.optLong("quotaBytes", 0), items);
        });
    }

    public static String repoBackupNow(String owner, String name) {
        return net(() -> json("POST", repoPath(owner, name) + "/repobackup", new JSONObject(), true).getString("job"));
    }

    /** Jadwal otomatis backup repo (auto, interval jam, jumlah simpan). */
    public static void repoBackupSettings(String owner, String name, boolean auto, int hours, int keep) {
        net(() -> json("POST", repoPath(owner, name) + "/repobackup/settings",
                new JSONObject().put("auto", auto).put("hours", hours).put("keep", keep), true));
    }

    public static String repoBackupRestore(String owner, String name, long backupId, String confirm, String message) {
        return net(() -> {
            JSONObject b = new JSONObject().put("id", backupId).put("confirm", confirm);
            if (message != null && !message.trim().isEmpty()) b.put("message", message.trim());
            return json("POST", repoPath(owner, name) + "/repobackup/restore", b, true).getString("job");
        });
    }

    public static void repoBackupDownload(long id, OutputStream out) {
        download("/api/repobackup/download?id=" + id, out);
    }

    public static void repoBackupDelete(long id) {
        net(() -> json("DELETE", "/api/repobackup?id=" + id, null, true));
    }

    /* ----------------------------- 3. Branch Manager Pro ----------------- */

    public static BranchList branches(String owner, String name) {
        return net(() -> {
            JSONObject j = json("GET", repoPath(owner, name) + "/branches", null, true);
            List<BranchInfo> list = new ArrayList<>();
            JSONArray arr = j.optJSONArray("branches");
            if (arr != null) {
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject o = arr.getJSONObject(i);
                    list.add(new BranchInfo(o.optString("name"), o.optString("sha"),
                            o.optBoolean("protected"), o.optBoolean("isDefault")));
                }
            }
            return new BranchList(j.optString("defaultBranch", "main"), list);
        });
    }

    public static void branchCreate(String owner, String name, String newName, String from) {
        net(() -> json("POST", repoPath(owner, name) + "/branches",
                new JSONObject().put("name", newName).put("from", from), true));
    }

    public static void branchRename(String owner, String name, String oldName, String newName) {
        net(() -> json("PATCH", repoPath(owner, name) + "/branch",
                new JSONObject().put("oldName", oldName).put("newName", newName), true));
    }

    public static void branchDelete(String owner, String name, String branch) {
        net(() -> json("DELETE", repoPath(owner, name) + "/branch?name=" + enc(branch), null, true));
    }

    public static BranchCompare branchCompare(String owner, String name, String base, String head) {
        return net(() -> {
            JSONObject j = json("GET", repoPath(owner, name) + "/branches/compare?base=" + enc(base)
                    + "&head=" + enc(head), null, true);
            List<CmpCommit> commits = new ArrayList<>();
            JSONArray ca = j.optJSONArray("commits");
            if (ca != null) {
                for (int i = 0; i < ca.length(); i++) {
                    JSONObject o = ca.getJSONObject(i);
                    commits.add(new CmpCommit(o.optString("sha"), o.optString("msg"),
                            o.optString("user"), o.optLong("ts")));
                }
            }
            List<CmpFile> files = new ArrayList<>();
            JSONArray fa = j.optJSONArray("files");
            if (fa != null) {
                for (int i = 0; i < fa.length(); i++) {
                    JSONObject o = fa.getJSONObject(i);
                    files.add(new CmpFile(o.optString("path"), o.optString("status"),
                            o.optInt("additions"), o.optInt("deletions")));
                }
            }
            return new BranchCompare(j.optString("base"), j.optString("head"),
                    j.optInt("ahead"), j.optInt("behind"), j.optString("status"), commits, files);
        });
    }

    public static String branchMerge(String owner, String name, String base, String head, String message) {
        return net(() -> {
            JSONObject b = new JSONObject().put("base", base).put("head", head);
            if (message != null && !message.trim().isEmpty()) b.put("message", message.trim());
            return json("POST", repoPath(owner, name) + "/branches/merge", b, true)
                    .optString("message", "Merge selesai");
        });
    }

    public static String branchRebase(String owner, String name, String base, String head, String message) {
        return net(() -> {
            JSONObject b = new JSONObject().put("base", base).put("head", head);
            if (message != null && !message.trim().isEmpty()) b.put("message", message.trim());
            return json("POST", repoPath(owner, name) + "/branches/rebase", b, true)
                    .optString("message", "Rebase selesai");
        });
    }

    /* ------------------------------ 4. Issue Manager ---------------------- */

    public static List<Issue> issues(String owner, String name, String state,
                                     String labels, String assignee) {
        return net(() -> {
            StringBuilder q = new StringBuilder("?state=").append(enc(state == null ? "open" : state));
            if (labels != null && !labels.trim().isEmpty()) q.append("&labels=").append(enc(labels.trim()));
            if (assignee != null && !assignee.trim().isEmpty()) q.append("&assignee=").append(enc(assignee.trim()));
            JSONArray arr = json("GET", repoPath(owner, name) + "/issues" + q, null, true).optJSONArray("issues");
            List<Issue> out = new ArrayList<>();
            if (arr != null) {
                for (int i = 0; i < arr.length(); i++) out.add(parseIssue(arr.getJSONObject(i)));
            }
            return out;
        });
    }

    private static Issue parseIssue(JSONObject o) throws JSONException {
        return new Issue(o.optInt("number"), o.optString("title"), o.optString("state"),
                o.optString("reason"), o.optString("user"), strList(o, "labels"),
                o.optString("milestone"), strList(o, "assignees"), o.optInt("comments"),
                o.optLong("createdAt"), o.optLong("updatedAt"), o.optString("body"), o.optString("url"));
    }

    public static Issue issueCreate(String owner, String name, String title, String body,
                                    List<String> labels, List<String> assignees) {
        return net(() -> {
            JSONObject b = new JSONObject().put("title", title);
            if (body != null && !body.trim().isEmpty()) b.put("body", body);
            if (labels != null && !labels.isEmpty()) {
                JSONArray la = new JSONArray();
                for (String l : labels) if (!l.trim().isEmpty()) la.put(l.trim());
                if (la.length() > 0) b.put("labels", la);
            }
            if (assignees != null && !assignees.isEmpty()) {
                JSONArray aa = new JSONArray();
                for (String a : assignees) if (!a.trim().isEmpty()) aa.put(a.trim().replaceFirst("^@", ""));
                if (aa.length() > 0) b.put("assignees", aa);
            }
            return parseIssue(json("POST", repoPath(owner, name) + "/issues", b, true).getJSONObject("issue"));
        });
    }

    /** Detail issue + komentar. */
    public static Pair<Issue, List<IssueComment>> issueDetail(String owner, String name, int number) {
        return net(() -> {
            JSONObject j = json("GET", repoPath(owner, name) + "/issues/" + number, null, true);
            List<IssueComment> comments = new ArrayList<>();
            JSONArray arr = j.optJSONArray("comments");
            if (arr != null) {
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject c = arr.getJSONObject(i);
                    comments.add(new IssueComment(c.optLong("id"), c.optString("user"),
                            c.optString("body"), c.optLong("createdAt")));
                }
            }
            return new Pair<>(parseIssue(j.getJSONObject("issue")), comments);
        });
    }

    /** Edit issue: patch = {title?, body?, state?, labels?, assignees?, milestone?} */
    public static Issue issueEdit(String owner, String name, int number, JSONObject patch) {
        return net(() -> parseIssue(json("PATCH", repoPath(owner, name) + "/issues/" + number, patch, true).getJSONObject("issue")));
    }

    public static void issueComment(String owner, String name, int number, String text) {
        net(() -> json("POST", repoPath(owner, name) + "/issues/" + number + "/comments",
                new JSONObject().put("text", text), true));
    }

    public static Issue issueAssign(String owner, String name, int number, List<String> logins, boolean remove) {
        return net(() -> {
            JSONArray arr = new JSONArray();
            for (String l : logins) if (!l.trim().isEmpty()) arr.put(l.trim().replaceFirst("^@", ""));
            JSONObject b = new JSONObject().put("assignees", arr).put("remove", remove);
            return parseIssue(json("POST", repoPath(owner, name) + "/issues/" + number + "/assign", b, true).getJSONObject("issue"));
        });
    }

    public static List<Label> labels(String owner, String name) {
        return net(() -> {
            JSONArray arr = json("GET", repoPath(owner, name) + "/labels", null, true).optJSONArray("labels");
            List<Label> out = new ArrayList<>();
            if (arr != null) {
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject o = arr.getJSONObject(i);
                    out.add(new Label(o.optString("name"), o.optString("color"), o.optString("description")));
                }
            }
            return out;
        });
    }

    public static void labelCreate(String owner, String name, String labelName, String color) {
        net(() -> json("POST", repoPath(owner, name) + "/labels",
                new JSONObject().put("name", labelName).put("color", color == null ? "666666" : color), true));
    }

    public static List<Milestone> milestones(String owner, String name) {
        return net(() -> {
            JSONArray arr = json("GET", repoPath(owner, name) + "/milestones", null, true).optJSONArray("milestones");
            List<Milestone> out = new ArrayList<>();
            if (arr != null) {
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject o = arr.getJSONObject(i);
                    out.add(new Milestone(o.optInt("number"), o.optString("title"), o.optBoolean("open"),
                            o.optInt("openIssues"), o.optInt("closedIssues"), o.optLong("dueOn"),
                            o.optString("description")));
                }
            }
            return out;
        });
    }

    /** Bikin milestone; deadline 0 = tanpa deadline. */
    public static void milestoneCreate(String owner, String name, String title, long deadline) {
        net(() -> {
            JSONObject b = new JSONObject().put("title", title);
            if (deadline > 0) b.put("deadline", deadline);
            return json("POST", repoPath(owner, name) + "/milestones", b, true);
        });
    }

    /* ------------------------------- 5. AI Bug Fixer ---------------------- */

    /** Deteksi + saran perbaikan 1 file -> jobId. Hasil: fixOf(Job). */
    public static String bugFix(String owner, String name, String path) {
        return net(() -> json("POST", repoPath(owner, name) + "/ai/fix",
                new JSONObject().put("path", path), true).getString("job"));
    }

    public static FixResult fixOf(Job j) {
        if (j == null || j.stats == null || !j.stats.has("fix")) return null;
        try {
            JSONObject f = j.stats.getJSONObject("fix");
            JSONObject rv = j.stats.optJSONObject("review");
            List<ReviewFinding> findings = new ArrayList<>();
            if (rv != null && rv.has("findings")) {
                JSONArray arr = rv.optJSONArray("findings");
                if (arr != null) {
                    for (int i = 0; i < arr.length(); i++) {
                        JSONObject o = arr.getJSONObject(i);
                        findings.add(new ReviewFinding(o.optString("path"), o.optInt("line"),
                                o.optString("severity", "sedang"), o.optString("rule"),
                                o.optString("title"), o.optString("message"), o.optString("suggestion"),
                                o.optString("snippet"), o.optString("source", "statis")));
                    }
                }
            }
            return new FixResult(f.optString("path"), f.isNull("fixed") ? null : f.optString("fixed"),
                    f.optString("explanation"), f.optBoolean("aiUsed"),
                    rv == null ? 0 : rv.optInt("count"), findings);
        } catch (JSONException e) {
            return null;
        }
    }

    /** Terapkan perbaikan (isi file baru) -> 1 commit. */
    public static void fixApply(String owner, String name, String path, String content, String message) {
        net(() -> {
            JSONObject b = new JSONObject().put("path", path).put("content", content);
            if (message != null && !message.trim().isEmpty()) b.put("message", message.trim());
            return json("POST", repoPath(owner, name) + "/ai/fix/apply", b, true);
        });
    }

    /** Bersihkan cache sisi server (struktur repo/dashboard/search). */
    public static void cacheClear() {
        net(() -> json("POST", "/api/cache/clear", new JSONObject(), true));
    }

    /* ------------------------------- 6. API Tester ------------------------ */

    public static ApiTestResult apiTest(String method, String url, Map<String, String> headers, String body) {
        return net(() -> {
            JSONObject b = new JSONObject().put("method", method).put("url", url);
            if (headers != null && !headers.isEmpty()) {
                JSONObject h = new JSONObject();
                for (Map.Entry<String, String> e : headers.entrySet()) h.put(e.getKey(), e.getValue());
                b.put("headers", h);
            }
            if (body != null && !body.isEmpty()) b.put("body", body);
            JSONObject r = json("POST", "/api/apitest", b, true);
            Map<String, String> hdrs = new HashMap<>();
            JSONObject hj = r.optJSONObject("headers");
            if (hj != null) {
                java.util.Iterator<String> it = hj.keys();
                while (it.hasNext()) {
                    String k = it.next();
                    hdrs.put(k, hj.optString(k));
                }
            }
            return new ApiTestResult(r.optBoolean("ok"), r.optInt("status"), r.optString("statusText"),
                    r.optLong("timeMs"), r.optLong("size", 0), r.optBoolean("truncated"), hdrs,
                    r.optString("body"), r.optString("contentType"), r.optString("error"));
        });
    }

    public static List<ApiCollection> apiCollections() {
        return net(() -> {
            JSONArray arr = json("GET", "/api/apitest/collections", null, true).optJSONArray("collections");
            List<ApiCollection> out = new ArrayList<>();
            if (arr != null) {
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject o = arr.getJSONObject(i);
                    out.add(new ApiCollection(o.optLong("id"), o.optString("name"),
                            o.optString("method", "GET"), o.optString("url"), o.optString("body")));
                }
            }
            return out;
        });
    }

    public static void apiCollectionSave(String name, String method, String url, String body) {
        net(() -> {
            JSONObject b = new JSONObject().put("name", name).put("method", method).put("url", url);
            if (body != null && !body.isEmpty()) b.put("body", body);
            return json("POST", "/api/apitest/collections", b, true);
        });
    }

    public static void apiCollectionDelete(long id) {
        net(() -> json("DELETE", "/api/apitest/collections/" + id, null, true));
    }

    public static List<ApiHistoryItem> apiHistory() {
        return net(() -> {
            JSONArray arr = json("GET", "/api/apitest/history", null, true).optJSONArray("history");
            List<ApiHistoryItem> out = new ArrayList<>();
            if (arr != null) {
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject o = arr.getJSONObject(i);
                    out.add(new ApiHistoryItem(o.optLong("id"), o.optString("method"), o.optString("url"),
                            o.optInt("status"), o.optLong("timeMs"), o.optBoolean("ok"), o.optLong("ts")));
                }
            }
            return out;
        });
    }

    public static void apiHistoryClear() {
        net(() -> json("DELETE", "/api/apitest/history", null, true));
    }

    /* ---------------------------- 7. Database Manager --------------------- */

    public static DbDash dbDashboard() {
        return net(() -> {
            JSONObject j = json("GET", "/api/db/dashboard", null, true);
            return new DbDash(j.optInt("collections"), j.optInt("myCollections"), j.optInt("docs"),
                    j.optLong("bytes", 0), parseDbTables(j.optJSONArray("tables")),
                    parseDbTables(j.optJSONArray("global")));
        });
    }

    private static List<DbTable> parseDbTables(JSONArray arr) throws JSONException {
        List<DbTable> out = new ArrayList<>();
        if (arr != null) {
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                out.add(new DbTable(o.optString("name"), o.optInt("docs"), o.optLong("bytes", 0)));
            }
        }
        return out;
    }

    public static DbTableInfo dbTable(String name) {
        return net(() -> {
            JSONObject j = json("GET", "/api/db/table?name=" + enc(name), null, true);
            List<DbField> schema = new ArrayList<>();
            JSONArray sa = j.optJSONArray("schema");
            if (sa != null) {
                for (int i = 0; i < sa.length(); i++) {
                    JSONObject o = sa.getJSONObject(i);
                    schema.add(new DbField(o.optString("name"), o.optString("types"), o.optInt("filledPct")));
                }
            }
            List<String> sample = strList(j, "sample");
            return new DbTableInfo(j.optString("name"), j.optInt("docs"), schema, sample);
        });
    }

    /** Query editor. filter = [{field, op, value}] (JSON). sortField boleh kosong. */
    public static DbQueryResult dbQuery(String table, JSONArray filter, String sortField, boolean sortDesc, int limit) {
        return net(() -> {
            JSONObject b = new JSONObject().put("table", table).put("limit", limit);
            if (filter != null && filter.length() > 0) b.put("filter", filter);
            if (sortField != null && !sortField.trim().isEmpty()) {
                b.put("sort", new JSONObject().put("field", sortField.trim())
                        .put("dir", sortDesc ? "desc" : "asc"));
            }
            JSONObject r = json("POST", "/api/db/query", b, true);
            List<JSONObject> docs = new ArrayList<>();
            JSONArray arr = r.optJSONArray("docs");
            if (arr != null) {
                for (int i = 0; i < arr.length(); i++) docs.add(arr.getJSONObject(i));
            }
            return new DbQueryResult(r.optString("table"), r.optInt("total"), r.optInt("returned"), docs);
        });
    }

    public static DbMonitor dbMonitor() {
        return net(() -> {
            JSONObject j = json("GET", "/api/db/monitor", null, true);
            return new DbMonitor(j.optInt("files"), j.optLong("bytes", 0), j.optBoolean("writeOk", true),
                    j.optString("dataDir"), j.optInt("myCollections"), j.optString("engine"));
        });
    }

    /* ------------------------------ 8. Web Preview ------------------------ */

    /** GET bertanda tangan ke path server mana pun -> bytes mentah (dipakai WebView preview). */
    public static byte[] fetchBytes(String path) throws IOException {
        return net(() -> {
            try (Response r = call("GET", path)) {
                if (!r.isSuccessful()) throw fail(r, true);
                ResponseBody b = r.body();
                return b == null ? new byte[0] : b.bytes();
            }
        });
    }

    /** File mentah repo buat preview (bytes + path server lengkap). */
    public static String rawPath(String owner, String name, String branch, String path) {
        return repoPath(owner, name) + "/raw?branch=" + enc(branch) + "&path=" + enc(path);
    }

    public static String commitSha(String owner, String name, String branch) {
        return net(() -> json("GET", repoPath(owner, name) + "/commit-sha?branch=" + enc(branch),
                null, true).optString("sha"));
    }

    /* ----------------------------- 9. Package Manager --------------------- */

    public static String packagesScan(String owner, String name) {
        return net(() -> json("POST", repoPath(owner, name) + "/packages", new JSONObject(), true).getString("job"));
    }

    public static PkgScan packagesOf(Job j) {
        if (j == null || j.stats == null || !j.stats.has("packages")) return null;
        try {
            JSONObject p = j.stats.getJSONObject("packages");
            List<PkgManifest> manifests = new ArrayList<>();
            JSONArray ma = p.optJSONArray("manifests");
            if (ma != null) {
                for (int i = 0; i < ma.length(); i++) {
                    JSONObject m = ma.getJSONObject(i);
                    List<PkgDep> rows = new ArrayList<>();
                    JSONArray ra = m.optJSONArray("rows");
                    if (ra != null) {
                        for (int k = 0; k < ra.length(); k++) {
                            JSONObject d = ra.getJSONObject(k);
                            rows.add(new PkgDep(d.optString("name"), d.optString("spec"), d.optString("kind"),
                                    d.optString("eco"), d.optString("status"), d.optString("latest"),
                                    d.optString("note"), d.optString("recommend")));
                        }
                    }
                    manifests.add(new PkgManifest(m.optString("file"), m.optString("eco"),
                            m.optString("error"), rows));
                }
            }
            return new PkgScan(manifests, p.optInt("total"), p.optInt("outdated"), p.optInt("loose"),
                    p.optString("summary"));
        } catch (JSONException e) {
            return null;
        }
    }

    /* --------------------------- 10. AI Project Generator ----------------- */

    /** Daftar tipe project: [id, deskripsi]. */
    public static List<Pair<String, String>> genTypes() {
        return net(() -> {
            JSONObject j = json("GET", "/api/projectgen/types", null, true);
            JSONObject types = j.optJSONObject("types");
            List<Pair<String, String>> out = new ArrayList<>();
            if (types != null) {
                java.util.Iterator<String> it = types.keys();
                while (it.hasNext()) {
                    String k = it.next();
                    out.add(new Pair<>(k, types.optString(k)));
                }
            }
            return out;
        });
    }

    public static String genPlan(String owner, String name, String type, String projectName, String description) {
        return net(() -> json("POST", repoPath(owner, name) + "/projectgen/plan",
                new JSONObject().put("type", type).put("name", projectName).put("description", description),
                true).getString("job"));
    }

    public static GenPlan genOf(Job j) {
        if (j == null || j.stats == null || !j.stats.has("gen")) return null;
        try {
            JSONObject p = j.stats.getJSONObject("gen");
            return new GenPlan(p.optString("type"), p.optString("name"), p.optString("source", "statis"),
                    parseGenFiles(p.optJSONArray("files")));
        } catch (JSONException e) {
            return null;
        }
    }

    public static String genApply(String owner, String name, List<GenFile> files, String message) {
        return net(() -> json("POST", repoPath(owner, name) + "/projectgen/apply",
                planBody(files, message), true).getString("job"));
    }

    /* ----------------------------- 11. Git Stash Manager ------------------ */

    public static List<StashItem> stashes(String repoFilter) {
        return net(() -> {
            String q = (repoFilter == null || repoFilter.isEmpty()) ? "" : "?repo=" + enc(repoFilter);
            JSONArray arr = json("GET", "/api/stash" + q, null, true).optJSONArray("stashes");
            List<StashItem> out = new ArrayList<>();
            if (arr != null) {
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject o = arr.getJSONObject(i);
                    out.add(new StashItem(o.optLong("id"), o.optString("repo"), o.optString("branch"),
                            o.optString("message"), o.optInt("files"), o.optLong("bytes"),
                            o.optLong("ts"), o.optBoolean("applied")));
                }
            }
            return out;
        });
    }

    public static String stashSave(String owner, String name, String message, List<String> paths) {
        return net(() -> {
            JSONObject b = new JSONObject();
            if (message != null && !message.trim().isEmpty()) b.put("message", message.trim());
            if (paths != null && !paths.isEmpty()) {
                JSONArray arr = new JSONArray();
                for (String p : paths) arr.put(p);
                b.put("paths", arr);
            }
            return json("POST", repoPath(owner, name) + "/stash", b, true).getString("job");
        });
    }

    public static List<String> stashPaths(long id) {
        return net(() -> strList(json("GET", "/api/stash/" + id + "/paths", null, true), "paths"));
    }

    public static String stashApply(String owner, String name, long id, String message) {
        return net(() -> {
            JSONObject b = new JSONObject();
            if (message != null && !message.trim().isEmpty()) b.put("message", message.trim());
            return json("POST", repoPath(owner, name) + "/stash/" + id + "/apply", b, true).getString("job");
        });
    }

    public static void stashDelete(long id) {
        net(() -> json("DELETE", "/api/stash/" + id, null, true));
    }

    /* ----------------------------- 12. Code Snippets ---------------------- */

    /** Daftar snippet + kategori. q = pencarian, category = "" untuk semua. */
    public static Pair<List<Snippet>, List<SnipCategory>> snippets(String q, String category) {
        return net(() -> {
            StringBuilder path = new StringBuilder("/api/snippets?");
            if (q != null && !q.trim().isEmpty()) path.append("q=").append(enc(q.trim())).append('&');
            if (category != null && !category.isEmpty()) path.append("category=").append(enc(category));
            JSONObject j = json("GET", path.toString(), null, true);
            List<Snippet> out = new ArrayList<>();
            JSONArray arr = j.optJSONArray("snippets");
            if (arr != null) {
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject o = arr.getJSONObject(i);
                    out.add(new Snippet(o.optLong("id"), o.optString("title"), o.optString("category"),
                            o.optString("language"), o.optString("code"), o.optString("gistUrl"),
                            o.optLong("updatedAt")));
                }
            }
            List<SnipCategory> cats = new ArrayList<>();
            JSONArray ca = j.optJSONArray("categories");
            if (ca != null) {
                for (int i = 0; i < ca.length(); i++) {
                    JSONObject o = ca.getJSONObject(i);
                    cats.add(new SnipCategory(o.optString("name"), o.optInt("count")));
                }
            }
            return new Pair<>(out, cats);
        });
    }

    public static Snippet snippetSave(long id, String title, String category, String language, String code) {
        return net(() -> {
            JSONObject b = new JSONObject().put("title", title).put("category", category)
                    .put("language", language).put("code", code);
            JSONObject o = id <= 0
                    ? json("POST", "/api/snippets", b, true).getJSONObject("snippet")
                    : json("PATCH", "/api/snippets/" + id, b, true).getJSONObject("snippet");
            return new Snippet(o.optLong("id"), o.optString("title"), o.optString("category"),
                    o.optString("language"), o.optString("code"), o.optString("gistUrl"), o.optLong("updatedAt"));
        });
    }

    public static void snippetDelete(long id) {
        net(() -> json("DELETE", "/api/snippets/" + id, null, true));
    }

    public static String snippetGist(long id, boolean isPublic) {
        return net(() -> json("POST", "/api/snippets/" + id + "/gist",
                new JSONObject().put("public", isPublic), true).optString("url"));
    }

    /* --------------------------- 13. Repository Collab -------------------- */

    public static List<CollabMember> collabMembers(String owner, String name) {
        return net(() -> {
            JSONArray arr = json("GET", repoPath(owner, name) + "/collab/members", null, true).optJSONArray("members");
            List<CollabMember> out = new ArrayList<>();
            if (arr != null) {
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject o = arr.getJSONObject(i);
                    out.add(new CollabMember(o.optString("login"), o.optString("avatar"), o.optString("role", "read")));
                }
            }
            return out;
        });
    }

    public static void collabAdd(String owner, String name, String login, String permission) {
        net(() -> json("POST", repoPath(owner, name) + "/collab/members",
                new JSONObject().put("login", login).put("permission",
                        permission == null || permission.isEmpty() ? "push" : permission), true));
    }

    public static void collabRemove(String owner, String name, String login) {
        net(() -> json("DELETE", repoPath(owner, name) + "/collab/members/" + enc(login), null, true));
    }

    public static List<CollabStat> collabActivity(String owner, String name) {
        return net(() -> {
            JSONArray arr = json("GET", repoPath(owner, name) + "/collab/activity", null, true).optJSONArray("activity");
            List<CollabStat> out = new ArrayList<>();
            if (arr != null) {
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject o = arr.getJSONObject(i);
                    out.add(new CollabStat(o.optString("login"), o.optInt("events"),
                            o.optLong("lastTs"), o.optString("top")));
                }
            }
            return out;
        });
    }

    public static List<CollabHistory> collabHistory(String owner, String name) {
        return net(() -> {
            JSONObject j = json("GET", repoPath(owner, name) + "/collab/history", null, true);
            JSONArray arr = j.optJSONArray("members");
            List<CollabHistory> out = new ArrayList<>();
            if (arr != null) {
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject o = arr.getJSONObject(i);
                    out.add(new CollabHistory(o.optString("login"), o.optInt("commits"),
                            o.optInt("additions"), o.optInt("deletions"), o.optLong("lastTs")));
                }
            }
            return out;
        });
    }

    public static List<DiscussMsg> discuss(String owner, String name, int limit) {
        return net(() -> {
            JSONArray arr = json("GET", repoPath(owner, name) + "/discuss?limit=" + Math.max(1, limit),
                    null, true).optJSONArray("messages");
            List<DiscussMsg> out = new ArrayList<>();
            if (arr != null) {
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject o = arr.getJSONObject(i);
                    out.add(new DiscussMsg(o.optLong("id"), o.optString("user"), o.optString("name"),
                            o.optString("text"), o.optLong("ts")));
                }
            }
            return out;
        });
    }

    public static void discussSend(String owner, String name, String text) {
        net(() -> json("POST", repoPath(owner, name) + "/discuss",
                new JSONObject().put("text", text), true));
    }

    /* --------------------------- 14. Workflow Builder --------------------- */

    public static List<WfFile> wfbList(String owner, String name) {
        return net(() -> {
            JSONArray arr = json("GET", repoPath(owner, name) + "/wfb", null, true).optJSONArray("items");
            List<WfFile> out = new ArrayList<>();
            if (arr != null) {
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject o = arr.getJSONObject(i);
                    out.add(new WfFile(o.optString("file"), o.optString("state"),
                            o.optString("workflowName"), o.optInt("size")));
                }
            }
            return out;
        });
    }

    public static List<WfTemplate> wfbTemplates() {
        return net(() -> {
            JSONArray arr = json("GET", "/api/wfb/templates", null, true).optJSONArray("templates");
            List<WfTemplate> out = new ArrayList<>();
            if (arr != null) {
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject o = arr.getJSONObject(i);
                    out.add(new WfTemplate(o.optString("id"), o.optString("name"),
                            o.optString("desc"), o.optString("yaml")));
                }
            }
            return out;
        });
    }

    public static String wfbGet(String owner, String name, String file) {
        return net(() -> json("GET", repoPath(owner, name) + "/wfb/file?name=" + enc(file), null, true)
                .optString("content"));
    }

    public static WfValidation wfbValidate(String content) {
        return net(() -> {
            JSONObject v = json("POST", "/api/wfb/validate",
                    new JSONObject().put("content", content), true);
            return new WfValidation(v.optBoolean("ok"), strList(v, "errors"), strList(v, "warnings"));
        });
    }

    public static WfValidation wfbSave(String owner, String name, String file, String content, boolean force) {
        return net(() -> {
            JSONObject r = json("POST", repoPath(owner, name) + "/wfb",
                    new JSONObject().put("name", file).put("content", content).put("force", force), true);
            JSONObject v = r.optJSONObject("validation");
            List<String> errors = new ArrayList<>();
            List<String> warnings = new ArrayList<>();
            if (v != null) {
                errors = strList(v, "errors");
                warnings = strList(v, "warnings");
            }
            return new WfValidation(v == null || v.optBoolean("ok", true), errors, warnings);
        });
    }

    public static void wfbDelete(String owner, String name, String file) {
        net(() -> json("DELETE", repoPath(owner, name) + "/wfb?name=" + enc(file), null, true));
    }

    /* ----------------------------- 15. Uptime Monitor --------------------- */

    private static UptimeTarget parseTarget(JSONObject o) throws JSONException {
        Boolean up = o.isNull("up") ? null : o.optBoolean("up");
        Integer u24 = o.isNull("uptime24") ? null : o.optInt("uptime24");
        Integer u7 = o.isNull("uptime7") ? null : o.optInt("uptime7");
        return new UptimeTarget(o.optLong("id"), o.optString("url"), o.optString("label"),
                o.optInt("intervalMin", 5), o.optBoolean("active", true), up, o.optLong("lastTs"),
                o.optLong("lastMs"), o.optInt("lastStatus"), o.optString("lastError"), u24, u7,
                o.optInt("checks"));
    }

    public static List<UptimeTarget> uptimeList() {
        return net(() -> {
            JSONArray arr = json("GET", "/api/uptime", null, true).optJSONArray("targets");
            List<UptimeTarget> out = new ArrayList<>();
            if (arr != null) {
                for (int i = 0; i < arr.length(); i++) out.add(parseTarget(arr.getJSONObject(i)));
            }
            return out;
        });
    }

    public static UptimeTarget uptimeAdd(String url, String label, int intervalMin) {
        return net(() -> parseTarget(json("POST", "/api/uptime",
                new JSONObject().put("url", url).put("label", label).put("intervalMin", intervalMin),
                true).getJSONObject("target")));
    }

    public static UptimeTarget uptimePatch(long id, JSONObject patch) {
        return net(() -> parseTarget(json("PATCH", "/api/uptime/" + id, patch, true).getJSONObject("target")));
    }

    public static void uptimeDelete(long id) {
        net(() -> json("DELETE", "/api/uptime/" + id, null, true));
    }

    public static Pair<UptimeTarget, List<UptimeSample>> uptimeHistory(long id, int limit) {
        return net(() -> {
            JSONObject j = json("GET", "/api/uptime/" + id + "/history?limit=" + Math.max(1, limit), null, true);
            List<UptimeSample> samples = new ArrayList<>();
            JSONArray arr = j.optJSONArray("samples");
            if (arr != null) {
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject o = arr.getJSONObject(i);
                    samples.add(new UptimeSample(o.optLong("ts"), o.optBoolean("up"), o.optLong("ms"), o.optInt("status")));
                }
            }
            return new Pair<>(parseTarget(j.getJSONObject("target")), samples);
        });
    }

    public static UptimeTarget uptimeCheck(long id) {
        return net(() -> parseTarget(json("POST", "/api/uptime/" + id + "/check", new JSONObject(), true).getJSONObject("target")));
    }

    /* ----------------------------- 16. README Designer -------------------- */

    public static String readmePlan(String owner, String name) {
        return net(() -> json("POST", repoPath(owner, name) + "/readme/plan", new JSONObject(), true).getString("job"));
    }

    public static ReadmePlan readmeOf(Job j) {
        if (j == null || j.stats == null || !j.stats.has("readme")) return null;
        try {
            JSONObject r = j.stats.getJSONObject("readme");
            return new ReadmePlan(r.optString("markdown"), r.optString("source"), r.optBoolean("aiUsed"));
        } catch (JSONException e) {
            return null;
        }
    }

    public static String mdRender(String markdown) {
        return net(() -> json("POST", "/api/md/render",
                new JSONObject().put("markdown", markdown), true).optString("html"));
    }

    /** Commit README.md (dipakai juga Copilot/README apply file tunggal). */
    public static void writeText(String owner, String name, String path, String content, String message) {
        net(() -> json("POST", repoPath(owner, name) + "/ai/fix/apply",
                new JSONObject().put("path", path).put("content", content).put("message", message), true));
    }

    /* --------------------------- 18. Repository Templates ----------------- */

    public static List<RepoTemplate> repoTemplates() {
        return net(() -> {
            JSONArray arr = json("GET", "/api/repo-templates", null, true).optJSONArray("templates");
            List<RepoTemplate> out = new ArrayList<>();
            if (arr != null) {
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject o = arr.getJSONObject(i);
                    out.add(new RepoTemplate(o.optLong("id"), o.optString("name"), o.optString("from"),
                            o.optInt("files"), o.optLong("bytes"), o.optLong("ts"),
                            o.optBoolean("hasReadme"), o.optBoolean("hasGitignore"), o.optBoolean("hasLicense")));
                }
            }
            return out;
        });
    }

    public static String templateSave(String owner, String name, String templateName) {
        return net(() -> {
            JSONObject b = new JSONObject();
            if (templateName != null && !templateName.trim().isEmpty()) b.put("name", templateName.trim());
            return json("POST", repoPath(owner, name) + "/repo-templates", b, true).getString("job");
        });
    }

    public static List<String> templatePaths(long id) {
        return net(() -> strList(json("GET", "/api/repo-templates/" + id + "/paths", null, true), "paths"));
    }

    /** Salin isi template ke repo yang sedang aktif (1 commit; file sama nama ditimpa). */
    public static String templateApplyRepo(long id, String owner, String name, String message) {
        return net(() -> {
            JSONObject b = new JSONObject();
            if (message != null && !message.trim().isEmpty()) b.put("message", message.trim());
            return json("POST", "/api/repo-templates/" + id + "/apply-repo", b, true).getString("job");
        });
    }

    public static void templateDelete(long id) {
        net(() -> json("DELETE", "/api/repo-templates/" + id, null, true));
    }

    public static String templateCreateRepo(long id, String newName, boolean isPrivate) {
        return net(() -> json("POST", "/api/repo-templates/" + id + "/create-repo",
                new JSONObject().put("name", newName).put("private", isPrivate), true).getString("job"));
    }

    public static List<ConfigTemplate> configTemplates() {
        return net(() -> {
            JSONArray arr = json("GET", "/api/repo-templates/config", null, true).optJSONArray("templates");
            List<ConfigTemplate> out = new ArrayList<>();
            if (arr != null) {
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject o = arr.getJSONObject(i);
                    out.add(new ConfigTemplate(o.optString("id"), o.optString("name"), o.optString("path")));
                }
            }
            return out;
        });
    }

    public static void configApply(String owner, String name, String configId) {
        net(() -> json("POST", repoPath(owner, name) + "/repo-templates/config/" + enc(configId) + "/apply",
                new JSONObject(), true));
    }

    /* ----------------------------- 19. Release Manager -------------------- */

    private static Release parseRelease(JSONObject o) throws JSONException {
        List<ReleaseAsset> assets = new ArrayList<>();
        JSONArray arr = o.optJSONArray("assets");
        if (arr != null) {
            for (int i = 0; i < arr.length(); i++) {
                JSONObject a = arr.getJSONObject(i);
                assets.add(new ReleaseAsset(a.optLong("id"), a.optString("name"), a.optLong("size"), a.optInt("downloads")));
            }
        }
        return new Release(o.optLong("id"), o.optString("name"), o.optString("tag"),
                o.optBoolean("draft"), o.optBoolean("prerelease"), o.optString("author"),
                o.optString("body"), o.optLong("publishedAt"), o.optString("url"), assets);
    }

    public static Pair<Release, List<Release>> releases(String owner, String name) {
        return net(() -> {
            JSONObject j = json("GET", repoPath(owner, name) + "/releases", null, true);
            List<Release> out = new ArrayList<>();
            JSONArray arr = j.optJSONArray("releases");
            if (arr != null) {
                for (int i = 0; i < arr.length(); i++) out.add(parseRelease(arr.getJSONObject(i)));
            }
            JSONObject latest = j.optJSONObject("latest");
            return new Pair<>(latest == null ? null : parseRelease(latest), out);
        });
    }

    public static List<TagInfo> releaseTags(String owner, String name) {
        return net(() -> {
            JSONArray arr = json("GET", repoPath(owner, name) + "/releases/tags", null, true).optJSONArray("tags");
            List<TagInfo> out = new ArrayList<>();
            if (arr != null) {
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject o = arr.getJSONObject(i);
                    out.add(new TagInfo(o.optString("name"), o.optString("sha")));
                }
            }
            return out;
        });
    }

    public static Changelog releaseChangelog(String owner, String name, String base, String head) {
        return net(() -> {
            JSONObject j = json("GET", repoPath(owner, name) + "/releases/changelog?base="
                    + enc(base == null ? "" : base) + "&head=" + enc(head == null ? "" : head), null, true);
            return new Changelog(j.optString("base"), j.optString("head"), j.optInt("count"), j.optString("text"));
        });
    }

    public static void releaseCreate(String owner, String name, String tag, String title, String body,
                                     boolean draft, boolean prerelease) {
        net(() -> {
            JSONObject b = new JSONObject().put("tag", tag);
            if (title != null && !title.trim().isEmpty()) b.put("name", title.trim());
            if (body != null && !body.trim().isEmpty()) b.put("body", body);
            b.put("draft", draft).put("prerelease", prerelease);
            return json("POST", repoPath(owner, name) + "/releases", b, true);
        });
    }

    /** Upload asset release dari file (maks ~100 MB; dibaca ke memori dulu). */
    public static void releaseUploadAsset(String owner, String name, long releaseId, File file) throws Exception {
        long max = 100L * 1024 * 1024;
        if (file.length() > max) throw new ApiException(413, "too_big",
                "File " + Fmt.size(file.length()) + " melebihi batas upload asset 100 MB");
        java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
        try (java.io.FileInputStream fin = new java.io.FileInputStream(file)) {
            byte[] buf = new byte[64 * 1024];
            int n;
            while ((n = fin.read(buf)) > 0) bos.write(buf, 0, n);
        }
        byte[] bytes = bos.toByteArray();
        net(() -> sendBytes("POST", repoPath(owner, name) + "/releases/" + releaseId
                + "/assets?name=" + enc(file.getName()), bytes));
    }

    public static void releaseDelete(String owner, String name, long releaseId, boolean deleteTag) {
        net(() -> json("DELETE", repoPath(owner, name) + "/releases/" + releaseId
                + (deleteTag ? "?tag=1" : ""), null, true));
    }

    public static void releaseAssetDelete(String owner, String name, long assetId) {
        net(() -> json("DELETE", repoPath(owner, name) + "/releases/assets/" + assetId, null, true));
    }
}

/** Grup notifikasi per repository (Notification Center 2.0). */
final class NotifGroup {
    public final String repo;   // "" = chat / mention / lainnya
    public final int total;
    public final int unread;

    NotifGroup(String repo, int total, int unread) {
        this.repo = repo;
        this.total = total;
        this.unread = unread;
    }
}

/** Temuan Advanced Security Scanner (secret / dependensi / konfigurasi / permission). */
final class SecFinding {
    public final String area;     // secret | dependensi | konfigurasi | permission
    public final String severity; // tinggi | sedang | rendah
    public final String title;
    public final String detail;
    public final String fix;
    public final String path;

    SecFinding(String area, String severity, String title, String detail, String fix, String path) {
        this.area = area;
        this.severity = severity;
        this.title = title;
        this.detail = detail;
        this.fix = fix;
        this.path = path;
    }
}
