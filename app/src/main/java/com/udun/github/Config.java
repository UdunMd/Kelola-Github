package com.udun.github;

/**
 * Konfigurasi build. Blob terenkripsi (lihat tools/seal.py + README-KEAMANAN.md).
 * JANGAN isi URL / kunci polos di sini selain fallback di bawah.
 */
public final class Config {
    private Config() {}

    public static final String S_URL = "B9HxcgdQLCjO960vw19fOwZPpUeSvwASiS93yEAVs04Klzg8An9IgcMNeNOu45Iv+n8mGZGVuLqNaqBvzzEdMzEyWw==";
    public static final String S_KEY = "e91gH3f86apnNHYzNe18voVLqwRWVZX/x8dsiGG0A/5KI61uOSYAq0gMS4BGM24whDYk/iqs/Sf4224c6yYkENsZI30j+cz3xIH5ktoid9lesrfws54OCXtDjIg=";

    /**
     * Fallback: dipakai kalau blob di atas tidak bisa dibuka (APK ditandatangani sertifikat lain, mis. build
     * GitHub Actions). Dengan ini APK dari Releases langsung jalan tanpa setting. APP_KEY = APP_KEY di server/config.js.
     */
    public static final String SERVER_URL = "http://89.144.30.51:4021";   // <- ISI: alamat server, boleh "http://IP:PORT" (mis. "http://123.45.67.89:4021") atau "https://api.domainmu.com"
    public static final String APP_KEY = "a6631ebfdce0f2215087f1fdf94f78420d8fbe918d53751340ba206623c91bf9";

    // ---- Anti-scrape / anti-tamper (Guard.java). false = matikan pemeriksaan itu. ----
    public static final boolean BLOCK_DEBUGGER = true;
    public static final boolean BLOCK_HOOKS = true;      // Frida / Xposed / LSPosed
    public static final boolean BLOCK_ROOT = false;      // default false: user root/ROM custom yang sah jangan ikut diblok
    public static final boolean BLOCK_EMULATOR = false;   // default false: banyak HP/ROM/Parallel Space terdeteksi salah sebagai emulator

    /**
     * Blokir screenshot / rekam layar / preview app-switcher (FLAG_SECURE).
     * false = screenshot BOLEH (permintaan user: app bisa di-screenshot).
     * true  = layar app jadi hitam di screenshot / screen record / recents.
     * Keamanan lain (tanda tangan HMAC, Vault, Guard, Seal) tetap jalan apa pun nilainya.
     */
    public static final boolean BLOCK_SCREENSHOT = false;

    /**
     * Certificate pinning (opsional tapi sangat disarankan, WAJIB HTTPS). Isi host + pin SHA-256 base64
     * ("sha256/XXXX="). Minimal 2 pins (utama + cadangan). Kosong = pinning mati.
     * Cara ambil pin: lihat res/xml/network_security_config.xml.
     */
    public static final String PIN_HOST = "";
    public static final String[] PINS = {};
}
