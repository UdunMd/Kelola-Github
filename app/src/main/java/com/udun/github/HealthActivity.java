package com.udun.github;

import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.ListView;
import android.widget.TextView;

import androidx.annotation.Nullable;

import java.util.ArrayList;

/**
 * v1.33 — Project Health Monitor: satu halaman ringkasan kesehatan project.
 * • Status server (versi, uptime, memori, sesi, job jalan)
 * • Status API GitHub (latensi + sisa kuota)
 * • Monitoring deployment Vercel (project gagal ditandai)
 * • Deteksi build gagal (GitHub Actions per repo)
 * • Pemantauan repository (issue/PR, commit terakhir)
 * • Skor kesehatan 0-100 + daftar masalah prioritas
 */
public class HealthActivity extends BaseActivity {

    private final ArrayList<HealthRepo> repos = new ArrayList<>();
    private RepoHealthAdapter adapter;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (!Api.loggedIn()) {
            goLogin();
            return;
        }
        setContentView(R.layout.activity_health);
        findViewById(R.id.backBtn).setOnClickListener(v -> finish());
        findViewById(R.id.refreshBtn).setOnClickListener(v -> load());
        ListView list = findViewById(R.id.list);
        adapter = new RepoHealthAdapter();
        list.setAdapter(adapter);
        load();
    }

    private void load() {
        busy(true);
        POOL.execute(() -> {
            HealthOverview h = null;
            Exception err = null;
            try {
                h = Api.healthOverview();
            } catch (Exception e) {
                err = e;
            }
            final HealthOverview res = h;
            final Exception e = err;
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                busy(false);
                if (e != null) {
                    onError(e);
                    return;
                }
                paint(res);
            });
        });
    }

    private void paint(HealthOverview h) {
        TextView score = findViewById(R.id.scoreText);
        score.setText(String.valueOf(h.score));
        TextView label = findViewById(R.id.labelText);
        label.setText(h.label);
        int color = h.score >= 70 ? R.color.ink : R.color.accent;
        label.setTextColor(getColor(color));
        score.setTextColor(color);
        ((TextView) findViewById(R.id.checkedAt)).setText("Dicek " + Fmt.dateTime(System.currentTimeMillis())
                + " · " + h.repos.size() + " repo dipantau");

        HealthServer s = h.server;
        ((TextView) findViewById(R.id.serverCard)).setText(
                "SERVER  (" + s.status + " · skor " + s.score + ")\n"
                        + "v" + s.version + " · node " + s.node + "\n"
                        + "uptime " + s.uptimeHuman + " · memori " + s.memPct + "%\n"
                        + s.online + " online · " + s.sessions + " sesi · " + s.runningJobs + " job jalan");

        HealthGithub g = h.github;
        StringBuilder gb = new StringBuilder("GITHUB API  (").append(g.status).append(")");
        if (g.error != null && !g.error.isEmpty()) {
            gb.append("\n").append(g.error);
        } else {
            gb.append("\nlatensi ").append(g.latencyMs == null ? "-" : g.latencyMs + " ms");
            if (g.remaining != null) gb.append(" · kuota ").append(g.remaining).append("/").append(g.limit == null ? "?" : g.limit);
        }
        ((TextView) findViewById(R.id.githubCard)).setText(gb.toString());

        HealthVercel v = h.vercel;
        String vb = v.connected
                ? "VERCEL  (tersambung)\n" + (v.projects == null ? "-" : v.projects) + " project"
                + (v.failing.isEmpty() ? " · semua deployment aman ✓"
                : " · gagal deploy: " + android.text.TextUtils.join(", ", v.failing))
                : "VERCEL  (belum tersambung)\nSambungkan di halaman VERCEL untuk monitoring deployment.";
        ((TextView) findViewById(R.id.vercelCard)).setText(vb);

        TextView pr = findViewById(R.id.prioritiesText);
        if (h.priorities.isEmpty()) {
            pr.setText("Tidak ada masalah mendesak. Semua sistem aman ✓");
        } else {
            StringBuilder sb = new StringBuilder();
            for (String p : h.priorities) {
                if (sb.length() > 0) sb.append('\n');
                sb.append("• ").append(p);
            }
            pr.setText(sb.toString());
        }

        repos.clear();
        repos.addAll(h.repos);
        adapter.notifyDataSetChanged();
    }

    private class RepoHealthAdapter extends ArrayAdapter<HealthRepo> {
        RepoHealthAdapter() {
            super(HealthActivity.this, 0, repos);
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            View v = convertView != null ? convertView
                    : getLayoutInflater().inflate(R.layout.item_health_repo, parent, false);
            HealthRepo r = repos.get(position);
            ((TextView) v.findViewById(R.id.hRepo)).setText(r.repo);
            TextView score = v.findViewById(R.id.hScore);
            score.setText(String.valueOf(r.score));
            score.setBackgroundResource(r.score >= 85 ? R.drawable.bg_chip_ink : R.drawable.bg_chip_line);
            score.setTextColor(r.score >= 85 ? getColor(R.color.white) : getColor(R.color.ink));

            StringBuilder b = new StringBuilder("build: ");
            if (r.fail > 0) b.append(r.fail).append(" gagal").append(r.pass > 0 ? " · " + r.pass + " sukses" : "");
            else if (r.running > 0) b.append(r.running).append(" jalan");
            else if (r.pass > 0) b.append(r.pass).append(" sukses ✓");
            else b.append("belum ada run");
            b.append(" · commit terakhir ").append(r.lastPushDays < 0 ? "-" : r.lastPushDays + " hari lalu");
            if (r.issuesOpen != null) b.append(" · ").append(r.issuesOpen).append(" issue terbuka");
            
            ((TextView) v.findViewById(R.id.hBuild)).setText(b.toString());

            String dep = r.deployProject.isEmpty()
                    ? "deployment: tidak tersambung / tidak ada project cocok"
                    : "deployment: " + r.deployProject + " = " + r.deployState;
            ((TextView) v.findViewById(R.id.hDeploy)).setText(dep);

            TextView problems = v.findViewById(R.id.hProblems);
            if (r.problems.isEmpty()) {
                problems.setText("aman ✓");
            } else {
                StringBuilder sb = new StringBuilder();
                for (String p : r.problems) {
                    if (sb.length() > 0) sb.append('\n');
                    sb.append("⚠ ").append(p);
                }
                problems.setText(sb.toString());
            }
            return v;
        }
    }
}
