package com.udun.github;

import android.content.Intent;
import android.os.Bundle;
import android.util.Pair;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.ListView;
import android.widget.TextView;

import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;

import java.util.ArrayList;
import java.util.List;

/**
 * Repository Dashboard (v1.34): satu layar untuk kondisi repo — grafik commit,
 * branch, issue & PR terbuka, status build Actions terakhir, dan deployment
 * Vercel kalau tersambung. Data dari endpoint /dashboard di server (cache 5
 * menit) supaya hemat kuota GitHub API.
 */
public class DashboardActivity extends BaseActivity {

    /** Satu baris daftar: type 0=commit 1=kontributor 2=judul seksi; tag = aksi ketukan. */
    private static final class DashRow {
        final int type;
        final String t1;
        final String t2;
        final String tag;

        DashRow(int type, String t1, String t2, String tag) {
            this.type = type;
            this.t1 = t1;
            this.t2 = t2;
            this.tag = tag;
        }
    }

    private static final int T_COMMIT = 0, T_CONTRIB = 1, T_LABEL = 2;

    private String owner;
    private String repoName;
    private int days = 14;
    private DashboardData d;
    private BarChart chart;
    private TextView summary;
    private TextView counts;
    private ListView list;
    private RowAdapter adapter;
    private final List<DashRow> rows = new ArrayList<>();

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (!Api.loggedIn()) {
            goLogin();
            return;
        }
        owner = getIntent() == null ? null : getIntent().getStringExtra("owner");
        repoName = getIntent() == null ? null : getIntent().getStringExtra("name");
        if (owner == null || repoName == null) {
            finish();
            return;
        }
        setContentView(R.layout.activity_dashboard);

        chart = findViewById(R.id.chart);
        summary = findViewById(R.id.summary);
        counts = findViewById(R.id.counts);
        list = findViewById(R.id.list);
        adapter = new RowAdapter();
        list.setAdapter(adapter);
        summary.setText(owner + "/" + repoName);

        findViewById(R.id.backBtn).setOnClickListener(v -> finish());
        findViewById(R.id.refreshBtn).setOnClickListener(v -> load());
        findViewById(R.id.d7Btn).setOnClickListener(v -> setDays(7));
        findViewById(R.id.d14Btn).setOnClickListener(v -> setDays(14));
        findViewById(R.id.d30Btn).setOnClickListener(v -> setDays(30));

        list.setOnItemClickListener((p, v, pos, id) -> {
            if (pos < 0 || pos >= rows.size()) return;
            String tag = rows.get(pos).tag;
            if ("actions".equals(tag)) {
                startActivity(new Intent(this, ActionsActivity.class)
                        .putExtra("owner", owner).putExtra("name", repoName));
            } else if ("diff".equals(tag) && d != null && d.lastCommit != null) {
                // Bandingkan commit terakhir dengan commit sebelumnya (Smart Diff Viewer)
                startActivity(new Intent(this, DiffViewerActivity.class)
                        .putExtra("owner", owner).putExtra("name", repoName)
                        .putExtra("base", d.lastCommit.sha + "~1")
                        .putExtra("head", d.lastCommit.sha));
            }
        });

        load();
    }

    private void setDays(int v) {
        days = v;
        paintDays();
        load();
    }

    private void paintDays() {
        paintSel(findViewById(R.id.d7Btn), days == 7);
        paintSel(findViewById(R.id.d14Btn), days == 14);
        paintSel(findViewById(R.id.d30Btn), days == 30);
    }

    private void paintSel(View b, boolean active) {
        if (!(b instanceof Button)) return;
        Button btn = (Button) b;
        btn.setBackgroundResource(active ? R.drawable.bg_btn_ink : R.drawable.bg_btn_paper);
        btn.setTextColor(ContextCompat.getColor(this, active ? R.color.white : R.color.ink));
    }

    private void load() {
        task(true, () -> {}, () -> Api.dashboard(owner, repoName, days), r -> {
            d = r;
            build();
        });
    }

    private void build() {
        paintDays();
        if (d == null) return;
        summary.setText(d.repo + " · " + d.branch);

        if (d.series != null) chart.setData(d.series, Math.min(days, 30));
        chart.setVisibility(d.series != null && !d.series.isEmpty() ? View.VISIBLE : View.GONE);

        String issueTxt = d.issuesOpen == null ? "-" : String.valueOf(d.issuesOpen);
        String prTxt = d.prsOpen == null ? "-" : String.valueOf(d.prsOpen);
        String commitTxt = d.commits30 == null ? "-" : String.valueOf(d.commits30);
        String branchTxt = d.branches == null ? "-" : String.valueOf(d.branches);
        DashBuilds b = d.builds;
        StringBuilder sb = new StringBuilder();
        sb.append("Commit ").append(days).append(" hari: ").append(commitTxt)
                .append(" · Branch: ").append(branchTxt).append('\n')
                .append("Issue terbuka: ").append(issueTxt).append(" · PR terbuka: ").append(prTxt).append('\n')
                .append("Build: ").append(b.sukses).append(" sukses · ").append(b.gagal).append(" gagal")
                .append(b.jalan > 0 ? " · " + b.jalan + " jalan" : "");
        if (d.deploy != null && !d.deploy.first.isEmpty()) {
            sb.append('\n').append("Deploy: ").append(d.deploy.first).append(" — ")
                    .append(d.deploy.second.isEmpty() ? "-" : d.deploy.second);
        }
        counts.setText(sb.toString());

        rows.clear();
        rows.add(new DashRow(T_LABEL, "BUILD TERAKHIR (ketuk = buka Actions)", "", "x"));
        if (b.lastStatus.isEmpty()) {
            rows.add(new DashRow(T_COMMIT, "Belum ada run workflow dalam waktu dekat.", "", "actions"));
        } else {
            rows.add(new DashRow(T_COMMIT,
                    b.lastName.isEmpty() ? b.lastStatus : b.lastName + " — " + b.lastStatus,
                    b.lastTs > 0 ? Fmt.dateTime(b.lastTs) : "", "actions"));
        }
        rows.add(new DashRow(T_LABEL, "COMMIT TERAKHIR (ketuk = lihat diff)", "", "x"));
        if (d.lastCommit == null) {
            rows.add(new DashRow(T_COMMIT, "Belum ada commit dalam periode ini.", "", "x"));
        } else {
            rows.add(new DashRow(T_COMMIT, d.lastCommit.sha + "  " + d.lastCommit.msg,
                    "@" + d.lastCommit.user + " · " + Fmt.dateTime(d.lastCommit.ts), "diff"));
        }
        rows.add(new DashRow(T_LABEL, "KONTRIBUTOR TERATAS", "", "x"));
        if (d.topContributors.isEmpty()) {
            rows.add(new DashRow(T_CONTRIB, "Belum ada kontributor.", "", "x"));
        } else {
            for (int i = 0; i < d.topContributors.size(); i++) {
                Pair<String, Integer> p = d.topContributors.get(i);
                rows.add(new DashRow(T_CONTRIB,
                        (i + 1) + ". @" + (p.first.isEmpty() ? "(tidak diketahui)" : p.first),
                        p.second + " commit", "x"));
            }
        }
        adapter.notifyDataSetChanged();
    }

    private class RowAdapter extends ArrayAdapter<DashRow> {
        RowAdapter() {
            super(DashboardActivity.this, 0, rows);
        }

        @Override
        public int getViewTypeCount() {
            return 3;
        }

        @Override
        public int getItemViewType(int position) {
            return rows.get(position).type;
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            DashRow r = rows.get(position);
            if (r.type == T_LABEL) {
                TextView t = (TextView) getLayoutInflater().inflate(R.layout.item_section, parent, false);
                t.setText(r.t1);
                return t;
            }
            View v = convertView != null && convertView.getId() == R.id.statRow
                    ? convertView : getLayoutInflater().inflate(R.layout.item_stat, parent, false);
            TextView t1 = v.findViewById(R.id.s1);
            TextView t2 = v.findViewById(R.id.s2);
            t1.setText(r.t1);
            t2.setText(r.t2);
            t2.setVisibility(r.t2.isEmpty() ? View.GONE : View.VISIBLE);
            t1.setTypeface(android.graphics.Typeface.MONOSPACE);
            t1.setTextColor(ContextCompat.getColor(DashboardActivity.this, R.color.ink));
            return v;
        }
    }
}
