package com.udun.github;

import android.content.Intent;
import android.os.Bundle;
import android.widget.ListView;
import android.widget.TextView;

import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Hubungkan akun Vercel (token dikirim sekali ke server, disimpan di memori session server) lalu
 * pilih project. Intent extra "repo" (opsional, "owner/nama") = langsung buka project Vercel yang
 * terhubung ke repo GitHub itu.
 */
public class VercelActivity extends VercelBase {

    private List<VercelProject> projects = new ArrayList<>();
    private ListView list;
    private TextView empty;
    private TextView label;
    private String teamName = "";
    private String vercelUser = "";
    private String wantRepo = "";
    private boolean connected = false;
    private boolean prompting = false;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (!Api.loggedIn()) {
            goLogin();
            return;
        }
        setContentView(R.layout.activity_vercel);
        list = findViewById(R.id.list);
        empty = findViewById(R.id.empty);
        label = findViewById(R.id.userLabel);
        list.setEmptyView(empty);
        wantRepo = getIntent() == null ? "" : orEmpty(getIntent().getStringExtra("repo"));
        findViewById(R.id.backBtn).setOnClickListener(v -> finish());
        label.setOnClickListener(v -> {
            if (connected) accountMenu();
            else connectFlow();
        });
        list.setOnItemClickListener((parent, view, pos, id) -> open(projects.get(pos)));
    }

    private static String orEmpty(String s) {
        return s == null ? "" : s;
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        wantRepo = intent == null ? "" : orEmpty(intent.getStringExtra("repo"));
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (Api.loggedIn()) start();
    }

    private void start() {
        vtask(() -> Api.vercelStatus(), st -> {
            connected = st.connected;
            if (st.connected) {
                vercelUser = st.user;
                loadTeamName(st.teamId);
            } else {
                refreshLabel();
                projects = new ArrayList<>();
                list.setAdapter(null);
                connectFlow();
            }
        });
    }

    private void loadTeamName(String teamId) {
        if (teamId.isEmpty()) {
            teamName = "";
            refreshLabel();
            load();
            return;
        }
        vtask(false, () -> {}, () -> Api.vercelTeams(), teams -> {
            teamName = "tim";
            for (VercelTeam t : teams) {
                if (t.id.equals(teamId)) {
                    teamName = t.name;
                    break;
                }
            }
            refreshLabel();
            load();
        });
    }

    private void refreshLabel() {
        label.setText(!connected
                ? "Vercel belum terhubung · tap untuk hubungkan"
                : "Vercel: @" + vercelUser + (teamName.isEmpty() ? " · pribadi" : " · " + teamName) + " · menu");
    }

    /** Minta token Vercel. Batal = kembali ke daftar repo. */
    private void connectFlow() {
        if (prompting) return;
        prompting = true;
        askLong("Hubungkan Vercel", "Token Vercel", "", "Buat token di vercel.com → Account Settings → Tokens (pilih akun/tim yang mau dikelola).\n\n" +
                        "Token dikirim sekali dan cuma disimpan di memori selama kamu login. " +
                        "Ga ditulis ke disk, ga disimpan di HP.",
                true,
                () -> {
                    prompting = false;
                    if (!connected) finish();
                },
                token -> {
                    prompting = false;
                    if (token.trim().isEmpty()) {
                        finish();
                        return;
                    }
                    vtask(() -> Api.vercelConnect(token, ""), teams -> {
                        if (teams.isEmpty()) start();
                        else pickScope(teams);
                    });
                });
    }

    /** Token bisa mengakses akun pribadi + beberapa tim. Pilih yang mau dikelola. */
    private void pickScope(List<VercelTeam> teams) {
        ArrayList<android.util.Pair<Integer, String>> entries = new ArrayList<>();
        entries.add(new android.util.Pair<>(R.drawable.ic_vercel, "Akun pribadi"));
        for (VercelTeam t : teams) {
            entries.add(new android.util.Pair<>(R.drawable.ic_folder, "Tim: " + t.name));
        }
        iconMenu("Kelola project milik…", entries, w -> {
            final String id = w == 0 ? "" : teams.get(w - 1).id;
            vtask(() -> {
                Api.vercelSetTeam(id);
                return null;
            }, x -> start());
        }).setOnCancelListener(d -> start()).show();
    }

    private void accountMenu() {
        iconMenu("Vercel", Arrays.asList(
                        new android.util.Pair<>(R.drawable.ic_chart, "Dashboard deployment (grafik + domain)"),
                        new android.util.Pair<>(R.drawable.ic_folder, "Ganti akun pribadi / tim"),
                        new android.util.Pair<>(R.drawable.ic_history, "Refresh daftar project"),
                        new android.util.Pair<>(R.drawable.ic_logout, "Putuskan Vercel (hapus token)")),
                w -> {
                    if (w == 0) {
                        startActivity(new Intent(this, VercelDashboardActivity.class));
                    } else if (w == 1) {
                        vtask(() -> Api.vercelTeams(), t -> {
                            if (t.isEmpty()) toast("Token ini cuma punya akun pribadi");
                            else pickScope(t);
                        });
                    } else if (w == 2) {
                        load();
                    } else {
                        confirm("Putuskan Vercel", "Token Vercel dihapus dari memori. Kamu perlu memasukkannya lagi untuk membuka menu ini.", "Putuskan", () ->
                                vtask(() -> {
                                    Api.vercelDisconnect();
                                    return null;
                                }, x -> finish()));
                    }
                }).show();
    }

    private void load() {
        vtask(() -> Api.vercelProjects(), p -> {
            projects = p;
            ArrayList<VRow> rows = new ArrayList<>();
            for (int i = 0; i < p.size(); i++) {
                VercelProject x = p.get(i);
                String framework = x.framework.isEmpty() ? "-" : x.framework;
                String repo = x.repo.isEmpty() ? "tanpa repo Git" : x.repo;
                rows.add(new VRow(
                        "#" + String.format("%02d", i + 1),
                        x.name,
                        framework + " · " + repo,
                        VercelUi.stateLabel(x.latestState),
                        VercelUi.stateStyle(x.latestState)));
            }
            list.setAdapter(rowAdapter(rows));
            // Datang dari menu repo: langsung loncat ke project yang terhubung ke repo itu.
            if (!wantRepo.isEmpty()) {
                final String want = wantRepo;
                wantRepo = "";
                VercelProject hit = null;
                for (VercelProject x : p) {
                    if (x.repo.equalsIgnoreCase(want)) {
                        hit = x;
                        break;
                    }
                }
                if (hit != null) open(hit);
                else toast("Belum ada project Vercel yang terhubung ke repo " + want);
            }
        });
    }

    private void open(VercelProject p) {
        String sub = "";
        if (!p.framework.isEmpty()) sub = p.framework;
        if (!p.repo.isEmpty()) sub = sub.isEmpty() ? p.repo : sub + " · " + p.repo;
        startActivity(new Intent(this, VercelProjectActivity.class)
                .putExtra("id", p.id).putExtra("name", p.name)
                .putExtra("sub", sub));
    }
}
