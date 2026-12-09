# Kelola Github

Aplikasi Android (Java) untuk mengelola repository GitHub langsung dari HP, dengan tampilan bergaya manga: kertas krem, garis tinta tebal, aksen merah.

![Android](https://img.shields.io/badge/Android-8.0%2B-3DDC84?logo=android&logoColor=white)
![Java](https://img.shields.io/badge/Java-Android-orange)
![Version](https://img.shields.io/badge/version-1.29-black)

## Fitur

- **Login pakai GitHub token** (classic token, scope `repo`; tambah `delete_repo` kalau ingin menghapus repo). Token dikirim sekali ke server untuk membuat session pribadi dan tidak disimpan di HP.
- **Repo saya**: lihat, buat, buka, dan hapus repo (tahan lama pada repo untuk pilihan Buka / Hapus).
- **Penjelajah file**: telusuri isi repo, buat folder, upload, unduh, pindah, edit, dan hapus file. Mendukung operasi ZIP.
- **Riwayat** aktivitas dan **Laporan**.
- **Backup & restore** repo.
- **Vercel**: kelola ENV dan lihat log deploy.
- **GitHub Actions**: lihat log workflow.
- **Chat Global**: ruang obrolan untuk semua pengguna, dengan reply (geser pesan) dan @tag.
- **Notifikasi** saat ada pesan baru, balasan, atau tag, juga ketika aplikasi ditutup.
- **Update dalam aplikasi** lewat server.
- **Panduan** cara mengambil GitHub token dan halaman **Info Aplikasi** yang bisa diedit admin.

## Keamanan

- Komunikasi ke server memakai tanda tangan HMAC dan session per pengguna.
- URL server dan kunci aplikasi disimpan terenkripsi (`Seal`) dan hanya terbuka di APK yang ditandatangani keystore rilis.
- Penyimpanan session memakai `Vault` (Android Keystore).
- Pemeriksaan anti-tamper (`Guard`): debugger dan hook (Frida/Xposed). Root dan emulator bisa diaktifkan lewat `Config.java`.
- Certificate pinning opsional (lihat `res/xml/network_security_config.xml`).

## Kebutuhan

- Android 8.0 (API 26) atau lebih baru
- Server pendamping **Udun Github Server** (Node.js) yang sedang berjalan
- Untuk build: Android Studio dengan JDK 17, compileSdk / targetSdk 36

## Pasang (pengguna)

1. Unduh APK terbaru dari halaman **Releases**.
2. Buka file APK, lalu izinkan "Install dari sumber tidak dikenal" jika diminta.
3. Buka aplikasi, izinkan notifikasi, lalu login dengan GitHub token.

Cara membuat token: buka <https://github.com/settings/tokens/new?scopes=repo,delete_repo&description=Kelola%20Github>, pilih masa berlaku, lalu salin tokennya.

## Build (developer)

```bash
git clone https://github.com/<username>/<repo>.git
cd "Kelola Github"
./gradlew assembleRelease
```

Konfigurasi ada di `app/src/main/java/com/udun/github/Config.java`:

| Pengaturan | Fungsi |
|---|---|
| `SERVER_URL` | Alamat server (`http://IP:PORT` atau `https://api.domainmu.com`) |
| `APP_KEY` | Harus sama dengan `APP_KEY` di `config.js` server |
| `BLOCK_DEBUGGER` / `BLOCK_HOOKS` | Blokir debugger dan Frida/Xposed |
| `BLOCK_ROOT` / `BLOCK_EMULATOR` | Blokir root / emulator (default mati) |
| `BLOCK_SCREENSHOT` | Blokir screenshot dan rekam layar |

Untuk menyegel URL dan kunci, ikuti petunjuk di `tools/seal.py`. Kalau ganti keystore, semua blob harus disegel ulang.

## Struktur project

```
app/src/main/java/com/udun/github/
├── LoginActivity, ReposActivity, BrowseActivity   # login, daftar repo, penjelajah file
├── ChatActivity, ChatWatchService, ChatNotifs     # Chat Global + notifikasi
├── VercelActivity, ActionsActivity                # Vercel dan GitHub Actions
├── HistoryActivity, ReportActivity, InfoActivity  # riwayat, laporan, info
├── JobService, Updater                            # proses latar belakang, update app
└── Api, Config, Vault, Seal, Guard                # jaringan, konfigurasi, keamanan
```

## Catatan keamanan untuk repo publik

Jangan commit file berikut ke repo publik:

- `app/signing/*.keystore` dan password-nya
- `APP_KEY` dan alamat server asli di `Config.java`
- Token GitHub apa pun

Simpan di GitHub Secrets atau file lokal yang masuk `.gitignore`, dan ganti `APP_KEY` jika pernah ikut terunggah.

## Changelog singkat

- **1.29**: notifikasi "Memantau Chat Global" tidak lagi menetap; teks "Udun Github" diganti "Kelola Github".
- **1.28**: nama app jadi Kelola Github, ikon baru, notifikasi Chat Global saat app ditutup.

Riwayat lengkap ada di `README-v1.28.md` dan `README-PERBAIKAN.md`.

## Lisensi

Tentukan sendiri sebelum dipublikasikan (mis. MIT).
