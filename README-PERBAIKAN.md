# UDUN GITHUB APK — CATATAN PERBAIKAN (v1.23)

Pembaruan ini merombak total proyek app: **semua kode Kotlin dikonversi ke Java murni**
(tanpa plugin Kotlin lagi), plus perbaikan halaman, fitur baru, dan penguatan keamanan.
Semua perilaku lain (login token, staging 1-commit, backup, Vercel, Actions, chat,
updater) tetap sama persis dengan versi sebelumnya.

---

## 1. Kotlin → Java murni (22 file)

- Semua file `app/src/main/java/com/udun/github/*.kt` dikonversi 1:1 ke `.java`
  (22 file → 23 file Java: Api, BaseActivity, Models, Guard, Seal, Vault, JobService,
  Updater, dan semua Activity).
- `build.gradle.kts`: blok `kotlin { ... }` dihapus, `force("org.jetbrains.kotlin:kotlin-stdlib:...")`
  dihapus — proyek sekarang **Java-only**, tanpa plugin/compiler Kotlin sama sekali.
  (Sebelumnya blok `kotlin {}` tanpa plugin Kotlin bikin konfigurasi Gradle bisa gagal.)
- `gradle.properties`: `kotlin.code.style` dihapus.
- `proguard-rules.pro`: aturan `kotlin.jvm.internal.Intrinsics` dihapus (tidak ada kode Kotlin lagi).
- Catatan: `build.gradle.kts` / `settings.gradle.kts` tetap berekstensi `.kts` — itu cuma format
  skrip build Gradle, bukan bahasa aplikasi. Isi APK dipastikan **0 class kotlin/** (dicek dari dex).
- Semua logika, pesan, alur, dan API client dipertahankan persis; hanya bahasanya yang berubah.
- Sudah diuji build penuh: `./gradlew assembleRelease` → `app-release.apk` sukses (R8 + obfuscation aktif).

## 2. Screenshot sekarang BOLEH

Sebelumnya semua halaman memasang `FLAG_SECURE`, jadi screenshot / screen record /
preview recent-apps jadi hitam.

- `BaseActivity.hardenWindow()` sekarang hanya memasang `FLAG_SECURE` kalau
  `Config.BLOCK_SCREENSHOT = true` (default **false** → screenshot boleh).
- `LoginActivity` tidak lagi memasang `FLAG_SECURE` sendiri.
- Proteksi lain tetap aktif: sentuhan lewat overlay tetap ditolak
  (`filterTouchesWhenObscured`) dan konten tetap ditandai sensitif untuk service
  aksesibilitas.
- Kalau mau balik ke mode anti-screenshot, cukup ubah satu baris:
  `Config.BLOCK_SCREENSHOT = true` lalu build ulang.

## 3. Halaman Repo: daftar repo tidak terdorong ke bawah lagi

Penyebab: di `activity_repos.xml`, tombol VERCEL dan ACTIONS berada DI LUAR
LinearLayout horizontal (tag `</LinearLayout>` tertutup terlalu cepat), jadi keduanya
jadi anak langsung dari LinearLayout vertikal dengan `layout_width="0dp"` — tombolnya
melebar 0 (tak terlihat) tapi tetap memakan tempat tinggi, sehingga daftar repo
terdorong jauh ke bawah dan dua tombol itu tidak pernah kelihatan.

Perbaikan:
- Header diprapikan jadi **grid 2×2**: `LAPORAN | RIWAYAT` (baris 1), `VERCEL | ACTIONS` (baris 2).
- Semua 4 tombol pintasan sekarang tampil rapi dan fungsional.
- Teks halaman kosong ("Belum ada repo!") ikut diperbarui.

## 4. Popup tekan-lama repo diringankan

Menu tekan-lama (long-press) item repo sekarang hanya berisi:

- **Buka** (buka file manager repo)
- **Project Vercel repo ini**
- **Hapus repo permanen**

Entri *Actions repo ini*, *Riwayat & backup repo ini*, dan *Laporan repo ini* DIHAPUS
dari popup — semuanya sudah ada tombolnya sendiri: Actions/Riwayat/Laporan ada di
halaman daftar repo (grid 2×2), dan **tombol Actions baru ada di halaman file manager**.

## 5. Tombol ACTIONS di halaman File Manager

- Di baris path file manager sekarang ada tombol **ACTIONS** (ikon workflow) yang
  langsung membuka halaman GitHub Actions untuk repo yang sedang dibuka
  (daftar run, cek sukses/gagal, log, hapus log).
- Sekaligus merapikan layout: tombol "naik folder" yang tadinya sendirian di barisnya
  sendiri (menyisakan ruang kosong) kini sebaris dengan kotak path.

## 6. Kerapian semua halaman

- Halaman repo: grid tombol 2×2 (lihat poin 3), spasi antar bagian dirapikan.
- Halaman file manager: baris path = tombol naik (kalau ada) + lokasi + tombol Actions;
  baris kosong sisa dihapus.
- Halaman lain (Actions, Riwayat, Laporan, Vercel, Chat, Info, Panduan) dipakai ulang
  pola header yang sama; tidak ada lagi elemen yang bertumpuk / lebar 0.

## 7. Keamanan diperkuat

- `network_security_config.xml`: **cleartext (HTTP) kini hanya diizinkan ke alamat server
  fallback** (`89.144.30.51`, sesuai `Config.SERVER_URL`). Host lain WAJIB HTTPS.
  Sebelumnya: cleartext diizinkan ke semua host.
  **Kalau ganti alamat server HTTP, update juga domain di file ini.**
- Manifest: `android:usesCleartextTraffic="false"` (aturan network security config yang
  berlaku, manifest tidak boleh lebih longgar).
- Keamanan lain (sudah kuat, tetap dipertahankan):
  - Tanda tangan HMAC-SHA256 tiap request (kunci app pre-login / kunci session pasca-login),
    nonce acak + timestamp + `X-Device-Id` → replay attack ditolak server.
  - `Seal`: alamat server & APP_KEY disimpan sebagai blob AES-GCM yang kuncinya
    diturunkan dari sertifikat penanda tangan APK → APK yang di-repack tidak bisa
    membacanya.
  - `Vault`: session id & kunci session dienkripsi dengan Android Keystore (AES-256-GCM,
    kunci tidak bisa diekspor).
  - `Guard`: blokir debugger/tracer, Frida/Xposed (deteksi maps + port), root & emulator
    bisa dinyalakan lewat `Config`.
  - OkHttp: proxy sistem diabaikan (`Proxy.NO_PROXY`), hanya CA sistem yang dipercaya,
    DNS fallback DoH (1.1.1.1 → 8.8.8.8), certificate pinning tinggal diisi
    (`Config.PIN_HOST` + `Config.PINS`).
  - R8 agresif (obfuscation + `-repackageclasses ''` + log dibuang), backup / data
    extraction dinonaktifkan total, semua Activity non-exported kecuali launcher.
  - Updater: verifikasi SHA-256 + tanda tangan APK update sebelum install.

Detail arsitektur keamanan: lihat `README-KEAMANAN.md`.

## 8. Lain-lain

- `versionCode` 22 → **23**, `versionName` "1.22" → **"1.23"** (biar updater mengenalinya).
- Tidak ada perubahan di sisi server — zip server tidak perlu diubah.

## Cara build

```bash
# di komputer yang ada Android SDK (compileSdk 36) + JDK 17+:
./gradlew assembleRelease
# hasil: app/build/outputs/apk/release/app-release.apk
```

Tanpa keystore rilis (`~/.udun/release.properties` atau env `UDUN_STORE_*`), build rilis
otomatis pakai kunci debug supaya tetap bisa diinstall; blob `Config.S_URL/S_KEY` tidak
akan bisa dibuka pada APK seperti itu (sertifikat beda) dan app jatuh ke fallback
`Config.SERVER_URL/APP_KEY` — ini perilaku yang memang dirancang begitu.
