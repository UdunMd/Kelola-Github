package com.udun.github;

import android.content.Intent;
import android.content.Context;
import android.content.res.ColorStateList;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.widget.Toast;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Pair;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.ListView;
import android.widget.TextView;

import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public class ReposActivity extends BaseActivity {

    /** jeda cek sinyal + dot chat (ms) */
    private static final long PING_MS = 5_000L;

    private List<Repo> repos = new ArrayList<>();
    private ListView list;
    private TextView empty;
    private View signalBtn;
    private ImageView signalIcon;
    private TextView signalMs;
    /** dot merah kecil di ujung tombol chat: nyala pas ada pesan chat yang belum dibaca */
    private View chatDot;

    // ikon sinyal + angka ping di kanannya: latensi ke server + online + dot chat belum dibaca
    private final Handler ui = new Handler(Looper.getMainLooper());
    private boolean running = false;
    private long lastMs = -1L;
    private boolean lastOk = false;
    private int lastOnline = 0;

    // sinyal HP sendiri (realtime dari sistem): Wi-Fi / seluler
    private ConnectivityManager cm;
    private ConnectivityManager.NetworkCallback netCb;
    private boolean netUp = false;
    private String netType = "";
    private int netDbm = Integer.MIN_VALUE; // tidak diketahui

    private final Runnable pingTick = new Runnable() {
        @Override
        public void run() {
            if (!running) return;
            pingOnce();
            ui.postDelayed(this, PING_MS);
        }
    };

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (!Api.loggedIn()) {
            goLogin();
            return;
        }
        setContentView(R.layout.activity_repos);

        list = findViewById(R.id.list);
        empty = findViewById(R.id.empty);
        signalBtn = findViewById(R.id.signalBtn);
        signalIcon = findViewById(R.id.signalIcon);
        signalMs = findViewById(R.id.signalMs);
        chatDot = findViewById(R.id.chatDot);
        chatDot.setVisibility(View.GONE);
        list.setEmptyView(empty);
        refreshLabel();
        findViewById(R.id.userLabel).setOnClickListener(v -> accountMenu());

        list.setOnItemClickListener((parent, view, pos, id) -> open(repos.get(pos)));
        list.setOnItemLongClickListener((parent, view, pos, id) -> {
            repoMenu(repos.get(pos));
            return true;
        });

        findViewById(R.id.newRepoBtn).setOnClickListener(v -> newRepo());
        findViewById(R.id.menuBtn).setOnClickListener(v -> hamburgerMenu());
        // ketuk ikon sinyal = cek ulang diam-diam (angka ping ikut diperbarui)
        findViewById(R.id.signalBtn).setOnClickListener(v -> {
            pingOnce();
            Toast.makeText(this, (netUp ? netType + (netDbm != Integer.MIN_VALUE ? " " + netDbm + " dBm" : "") : "Tidak ada koneksi")
                    + (lastOk ? " · ping " + lastMs + " ms" : ""), Toast.LENGTH_SHORT).show();
        });
        findViewById(R.id.vercelBtn).setOnClickListener(v ->
                startActivity(new Intent(this, VercelActivity.class)));
        findViewById(R.id.actionsBtn).setOnClickListener(v -> actionsMenu());
        findViewById(R.id.infoBtn).setOnClickListener(v ->
                startActivity(new Intent(this, InfoActivity.class)));
        findViewById(R.id.chatBtn).setOnClickListener(v ->
                startActivity(new Intent(this, ChatActivity.class)));

        // Notifikasi chat: minta izin (Android 13+) lalu jadwalkan pemantau latar belakang.
        if (android.os.Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)
                != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS}, 779);
        }
        WatchJob.schedule(this);
    }

    private void refreshLabel() {
        int n = Api.accountNames().size();
        ((TextView) findViewById(R.id.userLabel)).setText(
                "Login sebagai @" + Api.userLogin() + (n > 1 ? " · " + n + " akun" : "") + " · ganti akun");
    }

    /** Menu akun ala WhatsApp: pilih akun, tambah akun, atau keluar dari akun ini. */
    private void accountMenu() {
        List<String> names = Api.accountNames();
        String me = Api.userLogin();
        List<Pair<Integer, String>> entries = new ArrayList<>();
        for (String u : names) {
            entries.add(new Pair<>(u.equalsIgnoreCase(me) ? R.drawable.ic_check : R.drawable.ic_arrow_forward, "@" + u));
        }
        entries.add(new Pair<>(R.drawable.ic_add, "Tambah akun"));
        entries.add(new Pair<>(R.drawable.ic_logout, "Keluar dari @" + me));
        iconMenu("Akun GitHub", entries, w -> {
            if (w < names.size()) {
                if (!names.get(w).equalsIgnoreCase(me) && Api.switchTo(names.get(w))) restartForAccount();
            } else if (w == names.size()) {
                startActivity(new Intent(this, LoginActivity.class).putExtra("add", true));
            } else {
                logoutCurrent();
            }
        }).show();
    }

    /** Buka ulang daftar repo untuk akun aktif yang baru (halaman lain dibuang, datanya milik akun sebelumnya). */
    private void restartForAccount() {
        startActivity(new Intent(this, ReposActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK));
        finish();
    }

    private void logoutCurrent() {
        List<String> others = new ArrayList<>();
        for (String u : Api.accountNames()) {
            if (!u.equalsIgnoreCase(Api.userLogin())) others.add(u);
        }
        String msg = others.isEmpty()
                ? "Session dihapus dan kamu harus masukin GitHub token lagi."
                : "Akun @" + Api.userLogin() + " dikeluarkan dari HP ini (session-nya dihapus). Akun lain tetap login, kamu pindah ke @" + others.get(0) + ".";
        confirm("Keluar", msg, "Keluar", () ->
                task(() -> {
                    Api.logout();
                    return null;
                }, r -> goLogin()));
    }

    /* ------------------- sinyal (ikon + angka ping ms di kanannya) ------------------- */

    @Override
    protected void onResume() {
        super.onResume();
        if (!Api.loggedIn()) return;
        load();
        running = true;
        ui.removeCallbacks(pingTick);
        ui.post(pingTick);
        startNetWatch();
    }

    @Override
    protected void onPause() {
        running = false;
        ui.removeCallbacks(pingTick);
        stopNetWatch();
        super.onPause();
    }

    /** Ukur latensi ke server + tarik status chat (online + jumlah belum dibaca buat dot merah). */
    private void pingOnce() {
        POOL.execute(() -> {
            ChatPing p = null;
            try {
                p = Api.chatPing();
            } catch (Exception ignored) { /* sinyal mati -> dibalas warna merah */ }
            final ChatPing res = p;
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                lastOk = res != null;
                if (res != null) {
                    lastMs = res.ms;
                    lastOnline = res.online;
                }
                paintSignal();
                // Dot merah di ujung tombol chat: nyala pas ada pesan yang belum dibaca.
                if (chatDot != null) chatDot.setVisibility(res != null && res.unread > 0 ? View.VISIBLE : View.GONE);
                // Catatan: notif @tag/balasan sengaja TIDAK diambil di sini (ping peek).
                // Banner notifikasi yang nempel di atas app (foto) dihapus — notifikasi Android
                // kaya WA tetap jalan pas app ditutup, lewat WatchJob + ChatNotifs.
            });
        });
    }

    /** Pantau sinyal HP sendiri secara realtime (Wi-Fi / seluler), tanpa nunggu ping server. */
    private void startNetWatch() {
        if (netCb != null) return;
        try {
            cm = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm == null) return;
            netCb = new ConnectivityManager.NetworkCallback() {
                @Override public void onCapabilitiesChanged(Network n, NetworkCapabilities c) {
                    boolean wifi = c.hasTransport(NetworkCapabilities.TRANSPORT_WIFI);
                    boolean cell = c.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR);
                    int dbm = Integer.MIN_VALUE;
                    if (android.os.Build.VERSION.SDK_INT >= 29) {
                        int ss = c.getSignalStrength();
                        if (ss != NetworkCapabilities.SIGNAL_STRENGTH_UNSPECIFIED) dbm = ss;
                    }
                    final String type = wifi ? "Wi-Fi" : cell ? "Seluler" : "Jaringan";
                    final int d = dbm;
                    runOnUiThread(() -> { netUp = true; netType = type; netDbm = d; paintSignal(); });
                }
                @Override public void onLost(Network n) {
                    runOnUiThread(() -> { netUp = false; netDbm = Integer.MIN_VALUE; paintSignal(); });
                }
            };
            cm.registerDefaultNetworkCallback(netCb);
        } catch (Exception e) {
            netCb = null; // izin/OS menolak -> pakai ping saja
        }
    }

    private void stopNetWatch() {
        try { if (cm != null && netCb != null) cm.unregisterNetworkCallback(netCb); } catch (Exception ignored) { }
        netCb = null;
    }

    /** Ikon + teks = sinyal HP sendiri (realtime). Tanpa data dBm -> pakai ping server. */
    private void paintSignal() {
        int color;
        String label;
        if (netCb != null && !netUp) {
            color = 0xFFE5383B;         // merah: HP tidak punya koneksi
            label = "×";
        } else if (netCb != null && netDbm != Integer.MIN_VALUE) {
            // Wi-Fi: -50 bagus, -70 sedang; seluler: -90 bagus, -110 lemah
            boolean wifi = "Wi-Fi".equals(netType);
            int good = wifi ? -60 : -95, mid = wifi ? -75 : -105;
            color = netDbm >= good ? 0xFF2E7D32 : netDbm >= mid ? 0xFFF9A825 : 0xFFE5383B;
            label = netDbm + "dB";
        } else if (!lastOk && lastMs < 0) {
            color = 0xFFB9B5AB;
            label = "…";
        } else if (lastOk) {
            color = lastMs <= 400 ? 0xFF2E7D32 : lastMs <= 1200 ? 0xFFF9A825 : 0xFFE5383B;
            label = lastMs + "ms";
        } else {
            color = 0xFFE5383B;
            label = "×";
        }
        signalIcon.setImageTintList(ColorStateList.valueOf(color));
        signalMs.setText(label);
        signalMs.setTextColor(color);
    }

    /** Dot merah di ujung tombol chat dipantau di pingOnce; notifikasi Android diurus WatchJob. */

    /* -------------------------- menu ☰ (popup) -------------------------- */

    /**
     * ☰ di pojok kanan atas: popup di tengah layar (bukan dropdown kecil nempel tombol),
     * jadi semua teks menu kelihatan penuh. Isinya: Notifikasi, Terminal, AI Review,
     * Health Monitor, Security Center, Laporan, Riwayat, dan Keluar.
     */
    private void hamburgerMenu() {
        iconMenu("Menu", Arrays.asList(
                        new Pair<>(R.drawable.ic_menu, "Beranda Saya (widget)"),
                        new Pair<>(R.drawable.ic_bell, "Notifikasi"),
                        new Pair<>(R.drawable.ic_terminal, "Terminal"),
                        new Pair<>(R.drawable.ic_robot, "AI Code Reviewer"),
                        new Pair<>(R.drawable.ic_pulse, "Health Monitor"),
                        new Pair<>(R.drawable.ic_lock, "Security Center"),
                        new Pair<>(R.drawable.ic_report, "Laporan"),
                        new Pair<>(R.drawable.ic_history, "Riwayat"),
                        new Pair<>(R.drawable.ic_robot, "Bug Fixer / Generator"),
                        new Pair<>(R.drawable.ic_pulse, "Uptime Monitor"),
                        new Pair<>(R.drawable.ic_chart, "Database Manager"),
                        new Pair<>(R.drawable.ic_at, "Akun & Multi-Login"),
                        new Pair<>(R.drawable.ic_edit, "Pengaturan App"),
                        new Pair<>(R.drawable.ic_logout, "Keluar")),
                which -> {
                    if (which == 0) {
                        startActivity(new Intent(this, HomeActivity.class));
                    } else if (which == 1) {
                        startActivity(new Intent(this, NotifActivity.class));
                    } else if (which == 2) {
                        startActivity(new Intent(this, TerminalActivity.class));
                    } else if (which == 3) {
                        startActivity(new Intent(this, ReviewActivity.class));
                    } else if (which == 4) {
                        startActivity(new Intent(this, HealthActivity.class));
                    } else if (which == 5) {
                        startActivity(new Intent(this, SecurityActivity.class));
                    } else if (which == 6) {
                        startActivity(new Intent(this, ReportActivity.class));
                    } else if (which == 7) {
                        startActivity(new Intent(this, HistoryActivity.class));
                    } else if (which == 8) {
                        // fitur repo (Bug Fixer, Generator, README, dst): pilih repo dulu
                        toolboxRepo();
                    } else if (which == 9) {
                        startActivity(new Intent(this, UptimeActivity.class));
                    } else if (which == 10) {
                        startActivity(new Intent(this, DbManagerActivity.class));
                    } else if (which == 11) {
                        startActivity(new Intent(this, AccountsActivity.class));
                    } else if (which == 12) {
                        startActivity(new Intent(this, SettingsActivity.class));
                    } else if (which == 13) {
                        logoutCurrent();
                    }
                }).show();
    }

    /** Toolbox repo (v1.35): pilih repo, lalu pilih fitur repo-scoped. */
    private void toolboxRepo() {
        if (repos.isEmpty()) {
            toast("Daftar repo belum termuat / kosong. Tunggu sebentar lalu coba lagi.");
            load();
            return;
        }
        List<Pair<Integer, String>> repos2 = new ArrayList<>();
        for (Repo r : repos) repos2.add(new Pair<>(R.drawable.ic_folder, r.fullName));
        iconMenu("Toolbox: repo mana?", repos2, wr -> {
            Repo r = repos.get(wr);
            String o = r.owner();
            String n = r.name;
            List<Pair<Integer, String>> tools = Arrays.asList(
                    new Pair<>(R.drawable.ic_warning, "AI Bug Fixer"),
                    new Pair<>(R.drawable.ic_folder_add, "AI Project Generator"),
                    new Pair<>(R.drawable.ic_book, "AI README Designer"),
                    new Pair<>(R.drawable.ic_backup, "Backup & Restore Repo"),
                    new Pair<>(R.drawable.ic_merge, "Branch Manager Pro"),
                    new Pair<>(R.drawable.ic_report, "Issue Manager"),
                    new Pair<>(R.drawable.ic_globe, "Web Preview"),
                    new Pair<>(R.drawable.ic_zip, "Package Manager"),
                    new Pair<>(R.drawable.ic_move, "Git Stash"),
                    new Pair<>(R.drawable.ic_at, "Collaboration & Diskusi"),
                    new Pair<>(R.drawable.ic_actions, "Workflow Builder"),
                    new Pair<>(R.drawable.ic_folder, "Template Manager"),
                    new Pair<>(R.drawable.ic_download, "Release Manager"));
            iconMenu("Toolbox — " + r.fullName, tools, w -> {
                if (w == 0) {
                    startActivity(new Intent(this, BugFixerActivity.class).putExtra("owner", o).putExtra("name", n));
                } else if (w == 1) {
                    startActivity(new Intent(this, ProjectGenActivity.class).putExtra("owner", o).putExtra("name", n));
                } else if (w == 2) {
                    startActivity(new Intent(this, ReadmeActivity.class).putExtra("owner", o).putExtra("name", n));
                } else if (w == 3) {
                    startActivity(new Intent(this, RepoBackupActivity.class).putExtra("owner", o).putExtra("name", n));
                } else if (w == 4) {
                    startActivity(new Intent(this, BranchActivity.class).putExtra("owner", o).putExtra("name", n));
                } else if (w == 5) {
                    startActivity(new Intent(this, IssuesActivity.class).putExtra("owner", o).putExtra("name", n));
                } else if (w == 6) {
                    // branch kosong = Web Preview pakai branch default repo (server yang memutuskannya)
                    startActivity(new Intent(this, WebPreviewActivity.class).putExtra("owner", o).putExtra("name", n));
                } else if (w == 7) {
                    startActivity(new Intent(this, PackageManagerActivity.class).putExtra("owner", o).putExtra("name", n));
                } else if (w == 8) {
                    startActivity(new Intent(this, StashActivity.class).putExtra("owner", o).putExtra("name", n));
                } else if (w == 9) {
                    startActivity(new Intent(this, CollabActivity.class).putExtra("owner", o).putExtra("name", n));
                } else if (w == 10) {
                    startActivity(new Intent(this, WorkflowBuilderActivity.class).putExtra("owner", o).putExtra("name", n));
                } else if (w == 11) {
                    startActivity(new Intent(this, TemplateActivity.class).putExtra("owner", o).putExtra("name", n));
                } else if (w == 12) {
                    startActivity(new Intent(this, ReleasesActivity.class).putExtra("owner", o).putExtra("name", n));
                }
            }).show();
        }).show();
    }

    /** Tombol Actions: pilih repo dulu, baru lihat run/log workflow-nya. */
    private void actionsMenu() {
        if (repos.isEmpty()) {
            toast("Daftar repo belum termuat / kosong. Tunggu sebentar lalu coba lagi.");
            load();
            return;
        }
        List<Pair<Integer, String>> entries = new ArrayList<>();
        for (Repo r : repos) entries.add(new Pair<>(R.drawable.ic_actions, r.fullName));
        iconMenu("Actions repo mana?", entries, w -> {
            Repo r = repos.get(w);
            startActivity(new Intent(this, ActionsActivity.class)
                    .putExtra("owner", r.owner())
                    .putExtra("name", r.name));
        }).show();
    }

    /* ------------------------------ daftar repo ------------------------------ */

    private void load() {
        task(() -> Api.repos(), r -> {
            repos = r;
            list.setAdapter(new RepoAdapter(r));
        });
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density);
    }

    private class RepoAdapter extends ArrayAdapter<Repo> {
        RepoAdapter(List<Repo> data) {
            super(ReposActivity.this, 0, data);
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            View v = convertView != null ? convertView
                    : getLayoutInflater().inflate(R.layout.item_repo, parent, false);
            Repo r = getItem(position);
            ((TextView) v.findViewById(R.id.chapter)).setText("#" + String.format("%02d", position + 1));
            ((TextView) v.findViewById(R.id.name)).setText(r.name);
            ((TextView) v.findViewById(R.id.sub)).setText(r.fullName);
            TextView chip = v.findViewById(R.id.chip);
            if (r.isPrivate) {
                chip.setText("PRIVAT");
                chip.setBackgroundResource(R.drawable.bg_chip_ink);
                chip.setTextColor(getColor(R.color.white));
            } else {
                chip.setText("PUBLIK");
                chip.setBackgroundResource(R.drawable.bg_chip_line);
                chip.setTextColor(getColor(R.color.ink));
            }
            chip.setPadding(dp(8), dp(3), dp(8), dp(3));
            return v;
        }
    }

    private void open(Repo r) {
        Intent i = new Intent(this, BrowseActivity.class);
        i.putExtra("owner", r.owner());
        i.putExtra("name", r.name);
        startActivity(i);
    }

    /**
     * Menu tekan-lama repo: buka / PR / analitik / actions / ganti nama / hapus.
     * (Actions juga ada di tombolnya; Vercel lewat tombol VERCEL di atas.
     * Laporan / Riwayat / Notifikasi / Terminal ada di menu ☰.)
     */
    private void repoMenu(Repo r) {
        iconMenu(r.fullName, Arrays.asList(
                        new Pair<>(R.drawable.ic_folder, "Buka"),
                        new Pair<>(R.drawable.ic_chart, "Dashboard repo"),
                        new Pair<>(R.drawable.ic_merge, "Git Graph (riwayat visual)"),
                        new Pair<>(R.drawable.ic_pr, "Pull Requests"),
                        new Pair<>(R.drawable.ic_chart, "Analitik repo"),
                        new Pair<>(R.drawable.ic_actions, "Automasi (auto deploy/build/jadwal)"),
                        new Pair<>(R.drawable.ic_edit, "Ganti nama repo"),
                        new Pair<>(R.drawable.ic_trash, "Hapus repo permanen")),
                which -> {
                    if (which == 0) {
                        open(r);
                    } else if (which == 1) {
                        startActivity(new Intent(this, DashboardActivity.class)
                                .putExtra("owner", r.owner())
                                .putExtra("name", r.name));
                    } else if (which == 2) {
                        startActivity(new Intent(this, GitGraphActivity.class)
                                .putExtra("owner", r.owner())
                                .putExtra("name", r.name));
                    } else if (which == 3) {
                        startActivity(new Intent(this, PullsActivity.class)
                                .putExtra("owner", r.owner())
                                .putExtra("name", r.name));
                    } else if (which == 4) {
                        startActivity(new Intent(this, StatsActivity.class)
                                .putExtra("owner", r.owner())
                                .putExtra("name", r.name));
                    } else if (which == 5) {
                        startActivity(new Intent(this, AutomationActivity.class)
                                .putExtra("owner", r.owner())
                                .putExtra("name", r.name));
                    } else if (which == 6) {
                        renameRepo(r);
                    } else {
                        deleteRepo(r);
                    }
                }).show();
    }

    /** Ganti nama repo (isi file, commit, star tetap aman). Setelah berhasil daftar dimuat ulang. */
    private void renameRepo(Repo r) {
        askText("Ganti nama repo", "nama-repo-baru", r.name,
                "Nama baru untuk " + r.fullName + ". Isi file, commit, dan riwayat tidak berubah — " +
                        "cuma namanya. Aturan nama: huruf, angka, titik, minus, underscore.",
                typed -> {
                    if (typed.isEmpty() || typed.equals(r.name)) return;
                    task(() -> {
                        Api.renameRepo(r.owner(), r.name, typed);
                        return null;
                    }, x -> {
                        toast("Repo diganti nama jadi " + typed);
                        load();
                    });
                });
    }

    private void deleteRepo(Repo r) {
        askText("Hapus repo PERMANEN", r.name, "", "Semua file + riwayat commit ilang dan ga bisa dibalikin. Ketik nama repo persis: " + r.name + "\n" +
                "(Token butuh scope delete_repo.)", typed -> {
            if (!typed.equals(r.name)) {
                toast("Nama repo ga cocok, batal");
                return;
            }
            task(() -> {
                Api.deleteRepo(r);
                return null;
            }, x -> {
                toast("Repo " + r.name + " dihapus");
                load();
            });
        });
    }

    private void newRepo() {
        askText("Repo baru", "nama-repo", name -> {
            if (name.isEmpty()) return;
            iconMenu("Jenis repo", Arrays.asList(
                            new Pair<>(R.drawable.ic_lock, "Privat"),
                            new Pair<>(R.drawable.ic_globe, "Publik")),
                    which -> task(() -> {
                        Api.createRepo(name, which == 0);
                        return null;
                    }, x -> {
                        toast("Repo " + name + " dibuat");
                        load();
                    })).show();
        });
    }
}
