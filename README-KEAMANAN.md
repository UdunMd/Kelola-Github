# KEAMANAN APK UDUN GITHUB

Ringkasan lapisan keamanan app (semuanya sudah aktif; yang perlu Anda isi sendiri
dijelaskan di bawah). Proyek ini sekarang **Java murni** — arsitektur keamanannya
tidak berubah dari versi Kotlin.

## Lapisan di HP (APK)

| Lapisan | File | Fungsi |
| --- | --- | --- |
| Tanda tangan request | `Api.java` | Setiap request ditandatangani HMAC-SHA256 (`X-T` timestamp, `X-N` nonce, `X-Device-Id`, `X-S` signature). Server menolak replay & request tanpa kunci. |
| Kunci app tersegel | `Config.java` + `Seal.java` + `tools/seal.py` | Alamat server & APP_KEY disimpan sebagai blob AES-GCM; kuncinya = SHA-256 dari sertifikat penanda tangan APK. APK yang di-repack/di-sign ulang otomatis tidak bisa membukanya, dan decompiler hanya melihat blob acak. |
| Session terenkripsi | `Vault.java` | Session id + kunci tanda tangan session disimpan terenkripsi AES-256-GCM dengan kunci Android Keystore yang tidak bisa diekspor. Token GitHub **tidak pernah** disimpan di HP. |
| Anti-tamper runtime | `Guard.java` + `Config.java` | Blokir debugger/tracer (ptrace), hooking Frida/Xposed (scan `/proc/self/maps` + port Frida), opsional root & emulator. Semua toggle ada di `Config`. |
| Kerasakan window | `BaseActivity.hardenWindow()` | Sentuhan lewat overlay ditolak (`filterTouchesWhenObscured`), konten ditandai sensitif untuk aksesibilitas. `FLAG_SECURE` (blokir screenshot) sekarang opsional lewat `Config.BLOCK_SCREENSHOT` — default MATI sesuai permintaan (app bisa di-screenshot). |
| Jaringan | `network_security_config.xml` + `Api.java` | HTTP cleartext HANYA ke IP server fallback; host lain wajib HTTPS. Proxy sistem diabaikan (`Proxy.NO_PROXY`). CA user (Burp/Charles) tidak dipercaya. DNS fallback DoH 1.1.1.1 → 8.8.8.8 (anti DNS-block wifi). |
| Obfuscation | `proguard-rules.pro` | R8: rename semua class/method/field, package diratakan, log dihapus, stack trace tidak terbaca. |
| Data | manifest + `res/xml/backup_rules.xml` | `allowBackup=false`, cloud-backup & device-transfer dikeluarkan total. |
| Updater | `Updater.java` | Sebelum install: cek SHA-256 dari server + tanda tangan APK harus sama dengan yang terpasang. |

## Lapisan di server (tidak berubah)

- Session per device, rate limit, HMAC (APP_KEY sama dengan `Config.APP_KEY` /
  `Config.S_KEY`), token GitHub hanya disimpan di memori session.
- Backup file lama terenkripsi di server.

## Yang perlu Anda isi sendiri

1. **Certificate pinning HTTPS (sangat disarankan kalau API sudah punya domain):**
   - Ambil pin intermediate + cadangan (cara: komentar di `network_security_config.xml`).
   - Isi `Config.PIN_HOST` dan minimal 2 `Config.PINS` (`"sha256/XXXX="`).
2. **Blob tersegel untuk build rilis resmi:**
   - `keytool -list -v -keystore release.keystore -alias ALIAS | grep SHA256:`
   - `python3 tools/seal.py --cert AB:CD:... --value "https://api.domainmu.com"` → `Config.S_URL`
   - Ulangi untuk APP_KEY → `Config.S_KEY` (APP_KEY harus sama dengan `APP_KEY` di `server/config.js`).
3. **Ganti alamat server HTTP:** update `Config.SERVER_URL` **dan** domain di
   `network_security_config.xml` (bagian `HTTP SERVER`).

## Catatan FLAG_SECURE / screenshot

- `Config.BLOCK_SCREENSHOT = false` (default sekarang) → screenshot, screen record, dan
  preview recent-apps **diizinkan**.
- `Config.BLOCK_SCREENSHOT = true` → layar app jadi hitam di screenshot/recents
  (mode anti-scrape). Keamanan lain tidak terpengaruh pilihan ini.
