package com.udun.github

object Config {
    // Blob terenkripsi (lihat tools/seal.py + README-KEAMANAN.md). JANGAN isi URL / kunci polos di sini.
    const val S_URL = "B9HxcgdQLCjO960vw19fOwZPpUeSvwASiS93yEAVs04Klzg8An9IgcMNeNOu45Iv+n8mGZGVuLqNaqBvzzEdMzEyWw=="
    const val S_KEY = "e91gH3f86apnNHYzNe18voVLqwRWVZX/x8dsiGG0A/5KI61uOSYAq0gMS4BGM24whDYk/iqs/Sf4224c6yYkENsZI30j+cz3xIH5ktoid9lesrfws54OCXtDjIg="

    // Fallback: dipakai kalau blob di atas tidak bisa dibuka (APK ditandatangani sertifikat lain, mis. build
    // GitHub Actions). Dengan ini APK dari Releases langsung jalan tanpa setting. APP_KEY = APP_KEY di server/config.js.
    const val SERVER_URL = "http://89.144.30.51:4021"   // <- ISI: alamat server, boleh "http://IP:PORT" (mis. "http://123.45.67.89:4021") atau "https://api.domainmu.com"
    const val APP_KEY = "a6631ebfdce0f2215087f1fdf94f78420d8fbe918d53751340ba206623c91bf9"

    // ---- Anti-scrape / anti-tamper (Guard.kt). false = matikan pemeriksaan itu. ----
    const val BLOCK_DEBUGGER = true
    const val BLOCK_HOOKS = true      // Frida / Xposed / LSPosed
    const val BLOCK_ROOT = false      // default false: user root/ROM custom yang sah jangan ikut diblok
    const val BLOCK_EMULATOR = false  // default false: banyak HP/ROM/Parallel Space terdeteksi salah sebagai emulator

    // Certificate pinning (opsional tapi sangat disarankan, WAJIB HTTPS). Isi host + pin SHA-256 base64
    // ("sha256/XXXX="). Minimal 2 pin (utama + cadangan). Kosong = pinning mati. Cara ambil pin: lihat network_security_config.xml.
    const val PIN_HOST = ""
    val PINS: List<String> = emptyList()
}
