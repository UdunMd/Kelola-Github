# Update 20 Fitur Baru (APK v1.35.0 + Server v2.15.0)

Tanggal: 2026-12-10

## Ringkasan

Dua puluh fitur baru dari daftar "ide update" diimplementasikan penuh: 16 di sisi
server (modul + route baru) dan 20 halaman baru di APK, semuanya mengikuti gaya
app yang sudah ada (tema manga, ikon vektor, job polling, notifikasi). Versi:
APK **1.35.0 (versionCode 36)**, server **2.15.0** (package.json 1.22).

Semua fitur diakses dari menu ☰ di daftar repo: entri **TOOLBOX PRO** (API Tester,
Uptime Monitor, Code Snippets, Database Manager, Akun & Multi-Login, Pengaturan
App) dan **Copilot Mini / Bug Fixer / Generator** (pilih repo dulu, lalu pilih
fitur repo: Copilot Mini, AI Bug Fixer, AI Project Generator, AI README Designer,
Backup & Restore Repo, Branch Manager Pro, Issue Manager, Web Preview, Package
Manager, Git Stash, Collaboration & Diskusi, Workflow Builder, Template Manager,
Release Manager).

## Daftar fitur & cara pakai

1. **GitHub Copilot Mini** — Tulis instruksi (mis. "buat endpoint /login + README"),
   tambahkan file konteks kalau perlu → SUSUN RENCANA → preview isi tiap file →
   TERAPKAN (1 commit). Tanpa lapis AI di server, tetap jalan dengan generator
   template statis (README, .gitignore, endpoint, halaman HTML, Python).
2. **Repository Backup Manager** — Backup isi repo jadi zip di server (maks kuota
   per user), jadwal otomatis per repo (interval jam), restore (isi repo diganti
   isi backup — wajib konfirmasi nama repo), unduh zip ke folder Download.
3. **Branch Manager Pro** — Daftar branch + status default/proteksi, buat, rename,
   hapus, banding 2 branch (ahead/behind + file berubah), merge, dan rebase
   (squash — GitHub REST tidak punya rebase asli; hasil akhirnya sama, histori
   head jadi 1 commit di atas base, SHA lama dilaporkan).
4. **GitHub Issue Manager** — Buat/edit issue, assign @user, label + milestone
   dengan deadline, filter status/label, lihat & tulis komentar. "Hapus" = tutup
   sebagai not planned (aturan GitHub: issue tidak bisa dihapus).
5. **AI Bug Fixer** — Pilih 1 file → deteksi bug (aturan statis + AI) → AI menyusun
   file perbaikan penuh → preview → commit. Tanpa AI: temuan tetap tampil + pesan
   cara perbaikan manual.
6. **API Tester** — Kirim GET/POST/PUT/DELETE/PATCH/HEAD/OPTIONS lewat server
   (bebas masalah CORS), respons lengkap (status, header, body di-pretty-print,
   waktu & ukuran), simpan koleksi request, riwayat 100 request terakhir.
   Host internal (localhost/192.168.x/metadata) sengaja ditolak.
7. **Database Manager** — Dashboard database server (db.js): tabel = koleksi
   milik akun, struktur field + tipe, query editor aman (filter per-field, sort,
   limit, preview ≤100 dokumen), monitoring tulis & ukuran file.
8. **Web Preview** — Jalankan website dari repo langsung di app: HTML/CSS/JS
   dirender WebView, semua request diarahkan ke server lewat interceptor
   (auth + signature disuntik otomatis), LIVE reload saat commit baru masuk
   (cek SHA tiap 4 detik), mode DESKTOP/MOBILE.
9. **Package Manager** — Scan 8 manifest (package.json, requirements.txt, pom.xml,
   go.mod, composer.json, Cargo.toml, build.gradle(.kts)); npm dicek langsung ke
   registry (status TERBARU/USANG + versi terbaru + saran update); ekosistem lain
   pakai heuristik lokal (PINNED/LEMBEK/CUSTOM).
10. **AI Project Generator** — Pilih tipe (node-api, node-web, static-html,
    python-cli/bot, android-empty, docs-wiki, workflow-ci) → rencana file lengkap
    + README + konfigurasi → preview → 1 commit. AI mengisi deskripsi README
    kalau lapis AI aktif.
11. **Git Stash Manager** — Simpan snapshot perubahan sementara ke server (tanpa
    push, tanpa token tersimpan), lihat daftar file, apply = commit balik ke repo
    (1 commit), hapus. Maks 30 stash / 5 MB per akun.
12. **Code Snippet Manager** — Simpan potongan kode (judul, kategori, bahasa),
    kategori otomatis + jumlah, pencarian, upload ke GitHub Gist (public/secret).
13. **Repository Collaboration** — Daftar collaborator + izin (tambah/hapus),
    aktivitas anggota (siapa push/PR/issue terakhir), riwayat kontribusi 30 hari,
    dan diskusi per project yang DIBAGI antar pengguna server ini.
14. **Advanced Workflow Builder** — 8 template Actions siap pakai, editor YAML,
    validasi konfigurasi (tab, kutip, on:/jobs:/runs-on:, nama job), simpan
    (bisa paksa kalau validator ragu), hapus. Butuh token berizin Workflow.
15. **Website Uptime Monitor** — Server cek tiap target yang jatuh tempo (interval
    per target, min 1 menit) TANPA butuh app online; status DOWN → notifikasi
    prioritas, kembali ONLINE → notifikasi; uptime % 24 jam & 7 hari; cek manual.
16. **AI README Designer** — Generate README.md dari isi repo (badge shields.io
    otomatis: bahasa/license/version/file/CI/star), preview Markdown di WebView,
    lihat markdown mentah, commit langsung.
17. **Multi Account Manager** — Halaman AKUN & MULTI-LOGIN: semua akun di HP,
    pindah akun 1 ketukan (repo & notif ikut pindah), tambah akun, logout akun
    aktif. Session tetap hanya id acak + kunci tanda tangan (token GitHub tetap
    tidak pernah disimpan di HP).
18. **Repository Template Manager** — Simpan struktur repo sebagai template
    pribadi, buat repo BARU dari template (createRepo + isi file, 1 job), salin
    template ke repo lain (1 commit), dan 10 template konfigurasi siap pakai
    (.gitignore Node/Python/Android/Web, vercel.json x2, Dockerfile,
    .editorconfig, LICENSE MIT, workflow CI Node).
19. **GitHub Release Manager** — Daftar release + tag, buat release (tag, judul,
    catatan), CHANGELOG AUTO dari commit antara base..head (dikelompokkan
    feat/fix/perf/...), upload asset dari file HP (maks 100 MB), hapus asset &
    release.
20. **Advanced App Settings** — PENGATURAN APP: ukuran font (85-130%, berlaku
    seluruh app), animasi transisi nyala/mati, getar, backup konfigurasi app
    (export/import JSON via SAF — tanpa session/token), cache & performa
    (bersihkan cache lokal + cache server).

## File baru di APK

- Java: `ToolActivity.java` (dasar halaman fitur), `AppSettings.java`,
  `SaveFiles.java`, `ModelsV35.java`, dan 20 activity:
  Copilot, RepoBackup, Branch, Issues, BugFixer, ApiTester, DbManager,
  WebPreview, PackageManager, ProjectGen, Stash, Snippets, Collab,
  WorkflowBuilder, Uptime, Readme, Accounts, Template, Releases, Settings.
- Layout: `activity_tool.xml` (layout bersama semua halaman baru).
- `Api.java` +~60 method baru, `BaseActivity.java` (font scale + animasi +
  getar), `ReposActivity.java` (menu ☰ + Toolbox), `AndroidManifest.xml`
  (20 activity), `build.gradle.kts` (versionCode 36 / 1.35.0).

## Catatan penting

- **Lapis AI (Copilot Mini, Bug Fixer, README AI, Project Generator)**: aktif
  otomatis kalau `LLM_BASE_URL` + `LLM_API_KEY` diisi di server `config.js`.
  Tanpa itu semua fitur TETAP jalan dengan mode statis/template + pesan jelas.
- **Rebase** di Branch Manager = squash (1 commit di atas base). GitHub REST
  tidak menyediakan rebase asli; pesan di app menjelaskan ini tiap kali dipakai.
- **Hapus issue** = tutup sebagai "not planned" (aturan GitHub).
- **Backup repo otomatis** jalan saat ada session aktif di server (token GitHub
  hanya hidup di memori session — pola sama dengan otomasi v2.13).
- **Web Preview** memuat HTML dari repo sendiri lewat server dengan header auth;
  CSP khusus dilepas untuk route /raw agar halaman bisa jalan normal.
- Semua endpoint baru menandatangani request dengan kunci session yang sama
  (skema HMAC app yang sudah ada) — tidak ada perubahan keamanan lama.
- Uji yang sudah dilakukan: server boot + endpoint kesehatan 200 (v2.15.0),
  signed request OK, uji logika Copilot/validator YAML/API Tester (SSRF guard
  menolak localhost & metadata)/db query/stash/snippets/uptime; seluruh file
  Java lulus parse sintaks penuh; XML layout & manifest valid.

## Perbaikan kecil yang dibawa dari v1.34.1

Tidak ada perubahan pada perbaikan force-close v1.34.1 — semua tetap berlaku.


---

# Perbaikan Force Close (APK v1.34.1)

Tanggal: 2026-12-10

## Ringkasan

Bedah menyeluruh seluruh kode APK (46 file Java + semua layout/manifest) mencari
penyebab force close. Ditemukan dan diperbaiki 7 bug: 5 crash pasti (bisa dipicu
dengan ketukan biasa di halaman Webhook/Notifikasi/Detail PR), 1 crash saat
download update, dan 1 bug rantai auto-refresh notifikasi. TIDAK ADA perubahan
server — semua endpoint sudah ada dan bentuk datanya cocok.

## Bug yang diperbaiki

1. **Webhook Manager (menu tekan-lama repo → Webhook Manager) — CRASH**
   Repo tanpa hook menampilkan entri "Belum ada hook di repo ini" di daftar menu.
   Entri itu ikut terhitung sebagai pilihan, tapi handler langsung `hooks.get(w - 1)`
   → **IndexOutOfBoundsException** = force close setiap kali entri info ditekan.
   Sekarang indeks dicek batasnya dulu.

2. **Log pengiriman webhook — CRASH**
   Pola sama: log kosong menampilkan "Belum ada pengiriman." lalu handler
   `logs.get(w)` tanpa cek batas → **IndexOutOfBoundsException** = force close.

3. **Notification Center — grup per repo — CRASH**
   Tombol GRUP dengan notif kosong menampilkan "Belum ada notif." lalu handler
   `gs.get(w)` → **IndexOutOfBoundsException** = force close.

4. **Notification Center — filter per repo — CRASH**
   Saat daftar repo kosong tapi filter repo masih terpasang, muncul entri
   "… ✓ (reset)"; menekannya memanggil `repos.get(w - 1)` pada daftar kosong
   → **IndexOutOfBoundsException** = force close.

5. **Detail Pull Request — tombol Lainnya — CRASH**
   Tombol LAINNYA aktif sebelum detail PR selesai dimuat. Pilih "Lihat diff
   semua file" selagi memuat → `d.files` pada objek null → **NullPointerException**
   = force close. Sekarang tombol menampilkan pesan "Masih memuat detail PR".

6. **Download update aplikasi — CRASH di kondisi tertentu**
   Kalau halaman yang memulai download sudah ditutup tepat saat unduhan selesai
   (pindah halaman, session habis), dialog/install tetap dijalankan di halaman mati
   → **WindowManager$BadTokenException** = force close. Sekarang ada guard
   `isFinishing/isDestroyed` sebelum menyentuh dialog maupun installer.

7. **Notification Center — auto-refresh 15 detik mati + dialog spam (bukan crash)**
   Pengecekan "belum dibaca" tiap 15 detik memakai `task()`: sekali gagal jaringan,
   dialog "Gagal" muncul DAN rantai pengecekan mati sampai halaman dibuka ulang.
   Sekarang polling berjalan diam-diam (tanpa dialog) dan jadwalnya selalu lanjut.

## Yang juga diperiksa (aman, tanpa perubahan)

- Semua `findViewById` vs ID di layout — cocok semua (cek otomatis 27 activity).
- Semua drawable/string/style/color/mipmap yang direferensikan — ada semua.
- Semua activity/service/receiver/provider sudah terdaftar di AndroidManifest.
- Thread: tidak ada request jaringan / update UI dari background thread yang salah.
- JSON parsing: field yang wajib sudah dibungkus `net()` → jadi dialog error, bukan crash.
- Kontrak API APK ↔ server v2.14.0: semua endpoint yang dipanggil ada di server.
- Guard/Vault/Seal/JobService/WatchJob/ChatNotifs: pemeriksaan & try/catch sudah tertutup.

## Versi

- versionCode 34 → **35**, versionName "1.34" → **1.34.1** (biar bisa didorong
  sebagai update lewat /admin seperti biasa).

---

# Perubahan APK (v1.34) + Server (v2.14.0)

Tanggal: 2026-12-10

## Ringkasan

10 fitur baru sesuai daftar "ide update apk" (pola sama: semua request lewat server,
token GitHub tetap TIDAK disimpan di HP atau disk server):
1. **AI Chat Assistant** — chat AI yang membaca struktur repo, menjelaskan kode, dan membantu mencari bug.
2. **Repository Dashboard** — dashboard visual: aktivitas commit, branch, issues, PR, dan status build.
3. **Advanced Code Editor** — multi-tab, autocomplete, pencarian global, syntax highlighting lebih lengkap.
4. **Git Graph** — visualisasi riwayat commit berbentuk grafik (ala GitKraken, tanpa library).
5. **Smart Diff Viewer** — perbandingan kode dengan highlight perubahan, komentar, dan navigasi antar perubahan.
6. **AI Commit Generator** — pesan commit otomatis dari perubahan kode.
7. **Notification Center 2.0** — filter per repo, grup per repo, prioritas, dan pembaruan real-time.
8. **Project File Manager** — multi-select salin/potong/tempel, rename/pindah (sudah ada), upload banyak file (sudah ada).
9. **Deployment Dashboard** — dashboard Vercel dengan grafik deployment, status project, domain, dan environment.
10. **Custom Home Dashboard** — widget beranda bisa diatur: statistik, shortcut, tampilan.

## 1. AI Chat Assistant (baru)
- ChatActivity kini punya tombol robot (ikon AI) di header: pilih repo → mode AI aktif.
- Pertanyaan dikirim ke `POST /api/repos/:o/:n/ai/chat` — server menyuntikkan
  struktur repo (peta bahasa, folder, entry point, CI) + isi file opsional ke prompt.
- Riwayat percakapan (8 pesan terakhir) ikut dikirim biar konteks nyambung.
- Balasan AI tampil sebagai gelembung chat; tekan lama gelembung = salin.
- Tanpa `LLM_*` di server, jawaban tetap muncul (penjelasan cara menyalakan + analisis statis).

## 2. Repository Dashboard (baru)
- Halaman **DashboardActivity** (menu tekan-lama repo → "Dashboard repo").
- Grafik commit 7/14/30 hari (BarChart) + kartu angka: commit, branch, issue & PR
  terbuka, ringkasan build Actions (sukses/gagal/jalan), dan deployment Vercel
  kalau project-nya terhubung.
- Data dari endpoint `/dashboard` di server (cache 5 menit) — hemat kuota GitHub.
- Ketuk baris build → Actions; ketuk commit terakhir → Smart Diff Viewer.

## 3. Advanced Code Editor (upgrade EditorActivity)
- **Multi-tab**: tombol "+" membuka dialog navigasi folder repo → file masuk tab
  baru (maks 8 tab). Baris tab tampil kalau > 1 file; ketuk = pindah (keadaan
  edit/undo per tab disimpan), tekan lama = tutup (konfirmasi kalau ada perubahan).
- **Autocomplete**: saran dari kata di dokumen + keyword bahasa (JS/TS, Java/Kotlin,
  Python, CSS, SQL); maks 5 saran di panel bawah editor; ketuk untuk melengkapi.
- **Pencarian global**: tombol globe → cari nama file + isi file di seluruh repo
  (server membatasi blob yang dibaca biar cepat) → hasil langsung dibuka di tab
  dan kursor melompat ke barisnya.
- **Pesan commit AI**: dialog diff sebelum commit kini punya tombol "PESAN AI".
- Syntax highlighting, find & replace, undo/redo (100 langkah) tetap seperti v1.32.

## 4. Git Graph (baru)
- Halaman **GitGraphActivity** + custom view **GitGraphView** (tanpa library):
  lane dihitung dari parent tiap commit (branch/merge tergambar sebagai garis
  berwarna), node + diagonal ke parent.
- Data dari `GET /api/repos/:o/:n/commits/graph` (60 commit terakhir).
- Ketuk commit: detail (SHA, penulis, waktu, parent), tombol "Bandingkan ±"
  (buka Smart Diff Viewer dengan `sha~1 → sha`), dan salin SHA.

## 5. Smart Diff Viewer (baru)
- Halaman **DiffViewerActivity**: input 2 ref (sha/branch) dari
  `GET .../compare?base=&head=` — file berubah + patch unified.
- Baris + hijau / − merah dengan nomor baris; navigasi SEBELUM/BERIKUT antar
  perubahan (ada hitungan "Perubahan 3/17").
- **Komentar**: ketuk baris berubah → tulis komentar (tersimpan di server per
  akun lewat Database System; tahan lama komentar = hapus). Komentar muncul
  lagi setiap kali diff yang sama dibuka.
- Masuk dari Git Graph dan Dashboard (commit terakhir).

## 6. AI Commit Generator (baru)
- Server `POST .../ai/commit-msg`: AI menyusun pesan gaya conventional commit
  dari daftar file + isi (jika dikirim); tanpa AI → heuristik statis
  (`feat: ...`, `fix: ...`, `chore: ...` dari jenis path + hitungan perubahan).
- Dipasang di 3 tempat: tombol "PESAN AI" pada dialog diff editor, dialog commit
  staging di file manager, dan dialog hapus massal.

## 7. Notification Center 2.0 (upgrade NotifActivity)
- **Filter per repo**: tombol REPO → pilih repo dari daftar notif; server kini
  menerima `?repo=`.
- **Grup per repo**: tombol GRUP → ringkasan per repo (jumlah notif + belum
  dibaca) dari `GET /api/notifs/groups`; ketuk grup = filter repo itu.
- **Prioritas**: server menandai prioritas (2 = mention/balasan/issue baru/gagal
  build) — item prioritas tampil berprefix "! " dan selalu tebal.
- **Real-time**: selagi halaman tampil, jumlah belum dibaca dicek tiap 15 detik;
  kalau berubah, daftar di-reload diam-diam.

## 8. Project File Manager (upgrade BrowseActivity)
- **Multi-select SALIN / POTONG**: pilih banyak → tombol SALIN/POTONG di bar
  pilihan; menu file/folder juga punya "Salin ke clipboard" / "Potong".
- **TEMPEL**: tombol clipboard di header (muncul saat clipboard berisi item repo
  ini) → server menyalin/memindah SEMUA item ke folder yang dibuka dalam
  **1 commit** (`POST .../copy`, job dengan progress; potong = hapus asal di
  commit yang sama). Rename/pindah dan upload banyak file tetap seperti sebelumnya.

## 9. Deployment Dashboard (baru)
- Halaman **VercelDashboardActivity** (Vercel → menu → "Dashboard deployment").
- Grafik deployment 14 hari + tingkat sukses, daftar project dengan status
  terakhir (ketuk → detail project), daftar DOMAIN, dan jumlah environment
  variable per project. Data dari `GET /api/vercel/overview` (cache 5 menit).

## 10. Custom Home Dashboard (baru)
- Halaman **HomeActivity** (menu ☰ → "Beranda Saya (widget)").
- Widget: Statistik 7 hari, Repository & akun, Notifikasi, Chat online, Kuota
  GitHub API, Skor kesehatan server, dan Pintasan fitur (grid 8 tombol).
- Tombol ATUR: sembunyikan widget, tambah yang disembunyikan, urutkan, atau
  reset. Konfigurasi disimpan di HP (SharedPreferences `udun_home`).
- Semua widget dimuat paralel; yang gagal tampil "Ga bisa dimuat" tanpa
  menggagalkan halaman.

## File yang berubah / baru (APK)
- Baru: `DashboardActivity.java`, `GitGraphActivity.java`, `GitGraphView.java`,
  `DiffViewerActivity.java`, `VercelDashboardActivity.java`, `HomeActivity.java`,
  `ModelsAi.java`
- Berubah: `Api.java` (+25 endpoint/model parser), `EditorActivity.java`
  (multi-tab/autocomplete/global search/AI), `BrowseActivity.java` (clipboard +
  AI), `ChatActivity.java` (mode AI), `NotifActivity.java` (2.0),
  `ReposActivity.java` (menu dashboard/git graph/webhook manager + Beranda),
  `VercelActivity.java` (menu dashboard), `ModelsPlus.java` (NotifItem.priority),
  `AndroidManifest.xml` (5 activity baru), `app/build.gradle.kts` (versionCode 34)
- Layout baru: `activity_dashboard`, `activity_gitgraph`, `item_gitgraph`,
  `activity_diffviewer`, `item_diffline`, `activity_vercel_dashboard`,
  `activity_home`; layout berubah: `activity_editor` (tab bar + saran + globe +
  +), `activity_browse` (tempel + salin/potong), `activity_chat` (tombol AI),
  `activity_notifs` (REPO + GRUP)

## Server (v2.14.0) — ringkas
- 10 modul baru: `aicoder.js`, `webhooks.js`, `cache.js`, `buildqueue.js`, `db.js`,
  `ratemonitor.js`, `backup.js`, `secscan.js`, `adminanalytics.js`, `plugins.js`
  (rincian di PERUBAHAN.md server).
- Web admin punya halaman baru **/admin/analytics** (statistik user + plugin +
  backup otomatis).
- Versi server `2.14.0` (dipakai `/api/health`); app menampilkan fitur baru hanya
  kalau server sudah di-upgrade.

## Catatan upgrade
- Jalankan server baru dulu (`npm install` tidak perlu tambahan), lalu pasang APK.
- Untuk lapis AI (chat AI, penjelasan, pesan commit, bug): isi `LLM_BASE_URL` +
  `LLM_API_KEY` (+ `LLM_MODEL`) di `config.js` server. Tanpa itu semua fitur AI
  tetap berjalan dengan analisis statis.
- Pencarian global & dashboard aman untuk kuota: ada cache di server dan batas
  blob yang dibaca.
- Aktifkan plugin: taruh file di `server/data/plugins/nama.js` lalu muat ulang
  dari /admin/analytics (contoh template tersedia).

---

# Perubahan APK (v1.33) + Server (v2.13.0)

Tanggal: 2026-12-10

## Ringkasan

5 fitur baru + 1 perbaikan bug sesuai daftar permintaan (pola sama: semua request
lewat server, token GitHub tetap TIDAK disimpan di HP atau disk server):
1. **AI Code Reviewer** — analisis file SEBELUM commit: bug, potensi error, keamanan, saran perbaikan.
2. **File Manager Upgrade** — upload gambar langsung (kompres otomatis), download folder sebagai ZIP; upload banyak file, pindah/rename, dan buat folder sudah ada dan kini lebih lengkap dengan pintasan AI review.
3. **Workflow Automation** — auto deploy saat commit/push, jadwal workflow otomatis, auto-build APK, notifikasi saat build gagal.
4. **Project Health Monitor** — status server & API GitHub, monitoring deployment Vercel, deteksi build gagal, pemantauan repo, skor kesehatan + ringkasan masalah.
5. **Security Center** — audit izin token GitHub, riwayat aktivitas akun, pemeriksaan konfigurasi server, peringatan secret/credential terekspos (pemindai isi repo).
6. **Perbaikan Mini Terminal** — output tidak lagi "spam" baris `── OUTPUT` setiap 3 detik, dan kolom input dibesarkan (46dp, teks 14sp, enter = kirim).

## 1. AI Code Reviewer (baru)
- Server: `review.js` — analisis statis per-bahasa (JS/TS, Java/Kotlin, Python, PHP,
  YAML workflow, HTML, JSON, .env, umum): kredensial hardcoded, eval/exec/shell,
  empty catch, printStackTrace, bare except, TODO/FIXME, action CI pihak ketiga, dll.
- Lapis AI (opsional): isi `LLM_BASE_URL` + `LLM_API_KEY` + `LLM_MODEL` di
  `config.js` (endpoint OpenAI-compatible). Tanpa kunci, review tetap jalan penuh
  dengan analisis statis — fitur tidak pernah gagal total.
- App: halaman **ReviewActivity** — pilih repo/file (multi-pilih), hasil ringkasan
  (verdict + jumlah temuan per tingkat), daftar temuan dengan lokasi `path:line`,
  potongan kode, dan saran perbaikan.
- Pintasan di file manager: menu file → "AI Review file ini", pilih banyak →
  tombol "REVIEW AI", menu folder → "AI Review isi folder"; juga di menu ☰ beranda.

## 2. File Manager Upgrade
- **Upload gambar langsung**: menu "+" → "Upload gambar (kompres otomatis)" →
  pilih banyak gambar dari galeri → dikompres di HP (sisi terpanjang maks 1600 px;
  JPEG 85 / PNG tetap PNG) → masuk staging → **1 commit** bareng file lain.
- **Download folder sebagai ZIP**: menu folder → "Download folder (ZIP)". Server
  kini pakai Git Trees API (1 request, jauh lebih cepat) dan mendukung `?folder=...`;
  isi zip = isi folder tanpa prefix. Download repo utuh tetap ada.
- Upload banyak file sekaligus, pindah/rename (termasuk folder), buat folder:
  sudah didukung v1.32 — kini ditambah pintasan review & status staging yang sama.

## 3. Workflow Automation (baru)
- Server: `automation.js` — pengaturan per user + per repo (`data/automation.json`,
  tanpa kredensial). Pemicu: webhook `push` GitHub **dan** commit dari app
  (upload/mkdir/move/hapus/zip) lewat `afterCommit()`.
- **Auto deploy**: commit/push → project Vercel yang dipetakan di-redeploy
  (production). Pilih project eksplisit atau biarkan otomatis dicocokkan.
- **Auto build APK**: commit/push → dispatch workflow build (`workflow_dispatch`).
- **Jadwal workflow**: tiap workflow bisa dijadwalkan per interval (5 menit s.d.
  7 hari). Jalan saat session user aktif (token hanya hidup di memori session —
  tidak pernah ditulis ke disk); kalau offline ditandai "skip (session offline)".
- **Notifikasi build gagal**: workflow hasil dispatch dipantau maks 60 menit;
  gagal/sukses → notifikasi Android + log Notification Center. Webhook juga kini
  mengirim event `workflow_run` (build gagal/sukses) dan `push`.
- App: halaman **AutomationActivity** (menu tekan-lama repo → "Automasi"):
  toggle auto deploy/build/notif, pilih workflow & project, kelola jadwal,
  tombol "TES SEKARANG".

## 4. Project Health Monitor (baru)
- Server: `health.js` + `GET /api/health/overview` — status server (versi, uptime,
  memori, sesi, job), API GitHub (latensi + sisa kuota via /rate_limit), deployment
  Vercel (project gagal ditandai), build Actions per repo (pass/fail/jalan),
  aktivitas repo (commit terakhir, issue/PR, webhook), skor 0–100 + daftar prioritas.
- App: halaman **HealthActivity** (menu ☰ → "Health Monitor") — kartu skor,
  status server/GitHub/Vercel, daftar masalah, dan kesehatan tiap repo.

## 5. Security Center (baru)
- Server: `security.js` + `GET /api/security/audit`:
  - Audit token: scope (`x-oauth-scopes`), jenis classic/fine-grained, klasifikasi
    risiko + rekomendasi. Token tidak pernah dikirim balik ke app.
  - Riwayat aktivitas akun: 30 event terbaru (push/PR/issue, publik & privat).
  - Cek konfigurasi server: 11 pemeriksaan (tanda tangan, proxy, admin, device,
    backup, batas upload) dengan status pass/warn/info + cara memperbaiki.
- **Pemindai secret**: `POST /repos/:owner/:name/secret-scan` (job) — pindai isi
  repo: AWS/GitHub/Google/Slack/Stripe/Telegram token, private key, kredensial di
  .env, password literal, JWT, URI database dengan password. File kredensial
  (.env, *.pem, keystore) diprioritaskan; nilai rahasia tidak dikirim utuh ke app.
- App: halaman **SecurityActivity** (menu ☰ → "Security Center") + tombol
  "PINDAI REPO".

## 6. Perbaikan Mini Terminal
- **Bug spam output**: dulu blok STATUS diganti tiap 3 detik tapi header
  `── OUTPUT ──…` ikut ditambah ulang setiap refresh — layar penuh baris berulang.
  Sekarang STATUS digambar dari buffer terpisah (digambar ulang penuh, tidak
  di-repaint kalau isinya sama) dan sejarah output append saja.
- **Kolom input kekecilan**: `minHeight 46dp`, teks 14sp, sejajar tombol kirim,
  enter di keyboard langsung mengirim (`imeOptions=actionSend`).

## Catatan upgrade
- Jalankan server baru: `npm install` tidak perlu tambahan (dependensi sama),
  versi `/api/health` kini `2.13.0`.
- App: versionCode 33 / versionName 1.33. Layar baru: Review, Health, Security,
  Automation (semua terdaftar di AndroidManifest).
- Aktifkan lapis AI reviewer: isi `LLM_BASE_URL` & `LLM_API_KEY` di `config.js`.

---

# Perubahan APK (v1.32) + Server (v2.12.0)

Tanggal: 2026-12-10

## Ringkasan

5 fitur baru sesuai daftar permintaan, dibangun di atas pola yang sudah ada
(semua request lewat server, token GitHub tetap TIDAK disimpan di HP):
1. **Pull Request Manager** — daftar PR, approve / request changes, merge dari HP, review & komentar.
2. **Code Editor Upgrade** — syntax highlighting, pencarian teks, find & replace, undo/redo, perbandingan perubahan sebelum commit.
3. **Repository Analytics** — grafik commit, aktivitas contributor, statistik branch, jumlah issue & PR.
4. **Notification Center** — semua notifikasi satu halaman, tandai dibaca, filter issue/PR/chat/mention, pengaturan per repository.
5. **Mini Terminal** — output proses, jalankan workflow, pantau deployment, status proses langsung, dengan pembatasan akses & keamanan command (whitelist, TANPA shell).

## 1. Pull Request Manager (baru)
- **Menu repo (tekan lama di daftar repo) → "Pull Requests"** → halaman daftar PR
  dengan filter TERBUKA / DITUTUP / SEMUA + ringkasan (aktif / draft / merge).
- Detail PR: status (terbuka/draft/tutup/merged), branch asal → tujuan, jumlah
  file/±baris/commit, siap-merge atau konflik (dari GitHub), isi deskripsi,
  daftar review, komentar, dan **file berubah dengan diff yang bisa dibuka-tutup**
  (baris `+` hijau, `−` merah).
- **Review**: Setujui (approve), Minta perubahan (request changes — wajib isi
  keterangan), Komentar review, dan komentar umum di PR.
- **Merge dari HP**: pilih metode merge / squash / rebase, konfirmasi, lalu server
  minta GitHub merge-kan. Kalau GitHub menolak (konflik, checks belum lulus, token
  tanpa izin push, branch protection) pesannya dijelaskan apa adanya.
- Tutup / buka ulang PR + lihat diff semua file (mode viewer).

## 2. Code Editor Upgrade (pengganti dialog edit lama)
- Menu file → "Edit isi (teks)" sekarang membuka **halaman editor penuh**, bukan dialog:
  - **Syntax highlighting** tanpa library: JS/TS, Java/Kotlin/C/Go/PHP/Rust/DLL,
    Python, XML/HTML/SVG/Vue, CSS/SCSS, JSON, Shell/YAML/TOML, Markdown
    (komentar, string, angka, keyword, tag, heading). File > 120 ribu karakter
    tetap bisa diedit, cuma tanpa warna.
  - **Pencarian teks dalam file** + **Find & replace** (ganti satu / ganti semua,
    opsi huruf besar-kecil, hitungan hasil).
  - **Undo & redo** (riwayat sampai 100 langkah; tombol redup kalau kosong).
  - **Perbandingan perubahan sebelum commit**: sebelum commit, editor menampilkan
    diff berwarna (+baris baru / −baris dihapus) lewat LCS per baris (file besar
    pakai ringkasan hitungan) + tombol "Lihat penuh". Commit baru jalan setelah kamu setuju.
  - Keluar saat ada perubahan → ditanya dulu (Commit & keluar / Buang / Tetap).

## 3. Repository Analytics (baru)
- Menu repo (tekan lama) → "Analitik repo".
- **Grafik commit** per hari (7/30/90 hari) digambar custom (tanpa library chart).
- **Aktivitas contributor**: top 10 kontributor + jumlah commit.
- **Statistik branch**: nama + tanda [protected] + commit terakhir per branch.
- **Jumlah issue & PR**: terbuka / tertutup (dari GitHub Search API).
- Commit terakhir + siapa + kapan.

## 4. Notification Center (baru)
- Menu ☰ → "Notifikasi": SEMUA notifikasi dalam satu halaman — chat, balasan,
  @tag, dan event repo dari webhook (issue, PR, diskusi, push).
- **Tandai dibaca** satu-satu (ketuk) atau semua (tombol DIBACA).
- **Filter**: SEMUA / BARU / CHAT / @tag / ISSUE / PR.
- **Pengaturan notifikasi per repository** (tombol ATUR): matikan/nyalakan per repo
  dan per jenis event (issue / PR / diskusi / push), reset ke default. Yang dimatikan
  tidak bikin notif sama sekali (difilter di server sebelum notif dibuat).
- Log notif disimpan di server (maks 300 entri per user, 30 hari) — riwayat bisa
  dibuka lagi, beda dengan antrian notifikasi Android yang habis dimakan sekali ambil.

## 5. Mini Terminal (baru)
- Menu ☰ → "Terminal".
- **Output proses & status langsung**: blok STATUS auto-refresh tiap 3 detik
  (job server yang jalan, progress, vercel, jumlah online).
- **Jalankan workflow**: tombol JALANKAN WORKFLOW → pilih repo → pilih workflow →
  branch (kosong = default) → dispatch ke GitHub Actions. Pantau dengan `runs`.
- **Pantau deployment**: `deployments` (daftar project + deployment Vercel),
  `deploy <id>`, `dlogs <id>` (log build), `redeploy <id> <project> [production]`.
- **Pembatasan akses & keamanan command** (permintaan khusus):
  - TIDAK ADA shell / exec / child_process di server — perintah hanya MAPPED ke
    panggilan API GitHub/Vercel/job yang sudah ada.
  - Daftar perintah tertutup (whitelist): help, status, jobs, job, cancel, runs,
    run, log, dispatch, deployments, deploy, dlogs, redeploy, prs, stats, branches.
    Perintah lain (`rm`, `sudo`, `echo`, dst.) DITOLAK server.
  - Format argumen divalidasi regex ketat; batas 30 perintah/menit per session,
    perintah maks 200 karakter, output maks 60 baris.
  - Tetap butuh session + tanda tangan HMAC seperti semua endpoint; aksi hanya
    boleh menyentuh repo/token milik user itu sendiri.

## Server (v2.12.0)
- Modul baru: `pulls.js` (PR: list/detail/review/merge/state), `analytics.js`
  (grafik commit, contributor, branch, issue & PR), `notifcenter.js` (log notif +
  pengaturan per repo), `terminal.js` (mesin perintah whitelist).
- Route baru: `GET/POST/PUT/PATCH .../pulls...`, `GET .../analytics`,
  `GET/POST .../actions/workflows|dispatch`, `/api/notifs*`, `/api/terminal*`.
- Webhook kini menghormati pengaturan per-repo; semua notif juga dicatat ke log
  Notification Center. Versi `/api/health` naik ke `2.12.0`.

## File yang berubah / baru (APK)
- Baru: `PullsActivity.java`, `PullDetailActivity.java`, `StatsActivity.java`,
  `NotifActivity.java`, `TerminalActivity.java`, `EditorActivity.java`,
  `CodeHighlighter.java`, `Diff.java`, `BarChart.java`, `ModelsPlus.java`
- Berubah: `Api.java` (endpoint baru), `ReposActivity.java` (menu), `BrowseActivity.java`
  (editor), `AndroidManifest.xml` (6 activity baru), `app/build.gradle.kts`
  (versionCode 32, versionName 1.32)
- Resource baru: 14 layout + 8 ikon vector (`ic_pr`, `ic_merge`, `ic_search`,
  `ic_undo`, `ic_redo`, `ic_bell`, `ic_terminal`, `ic_chart`)

## Catatan
- Merge PR & jalankan workflow butuh token dengan izin push / Workflow — kalau
  tidak, pesan error GitHub diteruskan apa adanya di app.
- Angka di Analytics bergantung endpoint GitHub; kalau GitHub membatasi (rate
  limit), bagian itu tampil "-" tanpa menggagalkan halaman.
- Perubahan sebelumnya (v1.31: WatchJob + webhook repo) tidak berubah dan tetap jalan.
