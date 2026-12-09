package com.udun.github;

import android.content.Context;
import android.content.SharedPreferences;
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
        if (rb == null && needsBody) rb = RequestBody.create(null, new byte[0]);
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
        RequestBody rb = payload == null ? null : RequestBody.create(JSON_TYPE, payload);
        return readJson(call(method, path, auth, rb, payload == null ? 0 : payload.length, null), auth);
    }

    private static JSONObject sendBytes(String method, String path, byte[] bytes) {
        return net(() -> readJson(call(method, path, true, RequestBody.create(OCTET, bytes), bytes.length,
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

    public static ChatPage chat(long after) {
        return net(() -> {
            JSONObject j = json("GET", "/api/chat?after=" + after, null, true);
            JSONArray arr = j.optJSONArray("messages");
            List<ChatMsg> list = new ArrayList<>();
            if (arr != null) {
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject o = arr.getJSONObject(i);
                    list.add(new ChatMsg(o.getLong("id"), o.getString("user"), o.optString("name"),
                            o.getString("text"), o.getLong("ts")));
                }
            }
            return new ChatPage(list, j.optLong("last"), j.optInt("online"));
        });
    }

    public static void sendChat(String text) {
        net(() -> json("POST", "/api/chat", new JSONObject().put("text", text), true));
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
            return new Job(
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
}
