package com.udun.github;

import android.graphics.Typeface;
import android.os.Bundle;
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
 * Repository Analytics: grafik commit per hari (BarChart), commit terakhir,
 * aktivitas contributor, statistik branch, jumlah issue & PR.
 * Periode: 7 / 30 / 90 hari. Semua data dari endpoint /analytics di server
 * (token GitHub tetap di server).
 */
public class StatsActivity extends BaseActivity {

    private String owner;
    private String repoName;
    private int days = 30;
    private AnalyticsData d;
    private BarChart chart;
    private TextView counts;
    private TextView summary;
    private ListView list;
    private RowAdapter adapter;
    private final List<Object[]> rows = new ArrayList<>(); // {type, text1, text2}

    private static final int T_COMMIT = 0, T_CONTRIB = 1, T_BRANCH = 2, T_LABEL = 3;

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
        setContentView(R.layout.activity_stats);

        chart = findViewById(R.id.chart);
        counts = findViewById(R.id.counts);
        summary = findViewById(R.id.summary);
        list = findViewById(R.id.list);
        adapter = new RowAdapter();
        list.setAdapter(adapter);
        summary.setText(owner + "/" + repoName);

        findViewById(R.id.backBtn).setOnClickListener(v -> finish());
        findViewById(R.id.refreshBtn).setOnClickListener(v -> load());
        findViewById(R.id.d7Btn).setOnClickListener(v -> setDays(7));
        findViewById(R.id.d30Btn).setOnClickListener(v -> setDays(30));
        findViewById(R.id.d90Btn).setOnClickListener(v -> setDays(90));

        load();
    }

    private void setDays(int d) {
        days = d;
        paintDays();
        load();
    }

    private void paintDays() {
        paintSel(findViewById(R.id.d7Btn), days == 7);
        paintSel(findViewById(R.id.d30Btn), days == 30);
        paintSel(findViewById(R.id.d90Btn), days == 90);
    }

    private void paintSel(View b, boolean active) {
        if (!(b instanceof Button)) return;
        Button btn = (Button) b;
        btn.setBackgroundResource(active ? R.drawable.bg_btn_ink : R.drawable.bg_btn_paper);
        btn.setTextColor(ContextCompat.getColor(this, active ? R.color.white : R.color.ink));
    }

    private void load() {
        task(true, () -> {}, () -> Api.analytics(owner, repoName, days), r -> {
            d = r;
            build();
        });
    }

    private void build() {
        paintDays();
        if (d == null) return;

        // grafik
        int bars = Math.min(d.days, 30);
        if (d.commitsPerDay != null) {
            chart.setData(d.commitsPerDay, bars);
        }
        chart.setVisibility(d.commitsPerDay != null ? View.VISIBLE : View.GONE);

        // jumlah atas
        String issueTxt = d.issues == null ? "-" : d.issues.first + " terbuka · " + d.issues.second + " tertutup";
        String prTxt = d.pulls == null ? "-" : d.pulls.first + " terbuka · " + d.pulls.second + " tertutup";
        counts.setText("Issue: " + issueTxt + "\nPR: " + prTxt
                + (d.totalCommits < 0 ? "" : "\nCommit " + d.days + " hari: " + d.totalCommits
                + " oleh " + d.committers + " orang"));

        // baris detail
        rows.clear();
        rows.add(new Object[]{T_LABEL, "COMMIT TERAKHIR", ""});
        if (d.recent.isEmpty()) {
            rows.add(new Object[]{T_COMMIT, "Belum ada commit dalam periode ini.", ""});
        }
        for (CommitInfo c : d.recent) {
            rows.add(new Object[]{T_COMMIT,
                    c.sha + "  " + c.msg,
                    "@" + c.user + " · " + Fmt.dateTime(c.ts), null});
        }
        rows.add(new Object[]{T_LABEL, "KONTRIBUTOR", ""});
        if (d.contributors == null) {
            rows.add(new Object[]{T_CONTRIB, "Data contributor ga bisa dimuat (GitHub membatasi).", ""});
        } else if (d.contributors.isEmpty()) {
            rows.add(new Object[]{T_CONTRIB, "Belum ada kontributor.", ""});
        } else {
            for (int i = 0; i < d.contributors.size(); i++) {
                android.util.Pair<String, Integer> p = d.contributors.get(i);
                rows.add(new Object[]{T_CONTRIB,
                        (i + 1) + ". @" + (p.first.isEmpty() ? "(tidak diketahui)" : p.first),
                        p.second + " commit", null});
            }
        }
        rows.add(new Object[]{T_LABEL, "BRANCH (" + (d.branches == null ? "-" : d.branches.size()) + ")", ""});
        if (d.branches == null) {
            rows.add(new Object[]{T_BRANCH, "Data branch ga bisa dimuat.", ""});
        } else {
            for (StatBranch b : d.branches) {
                rows.add(new Object[]{T_BRANCH,
                        b.name + (b.isProtected ? "  [protected]" : ""),
                        b.sha, null});
            }
        }
        adapter.notifyDataSetChanged();
    }

    private class RowAdapter extends ArrayAdapter<Object[]> {
        RowAdapter() {
            super(StatsActivity.this, 0, rows);
        }

        @Override
        public int getViewTypeCount() {
            return 4;
        }

        @Override
        public int getItemViewType(int position) {
            return (Integer) rows.get(position)[0];
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            Object[] r = rows.get(position);
            int type = (Integer) r[0];
            if (type == T_LABEL) {
                TextView t = (TextView) getLayoutInflater().inflate(R.layout.item_section, parent, false);
                t.setText(String.valueOf(r[1]));
                return t;
            }
            View v = convertView != null && convertView.getId() == R.id.statRow
                    ? convertView : getLayoutInflater().inflate(R.layout.item_stat, parent, false);
            TextView t1 = v.findViewById(R.id.s1);
            TextView t2 = v.findViewById(R.id.s2);
            t1.setText(String.valueOf(r[1]));
            t2.setText(String.valueOf(r[2]));
            t2.setVisibility(String.valueOf(r[2]).isEmpty() ? View.GONE : View.VISIBLE);
            if (type == T_CONTRIB) {
                t1.setTextColor(ContextCompat.getColor(StatsActivity.this, R.color.ink));
                t1.setTypeface(null, android.graphics.Typeface.NORMAL);
            } else if (type == T_BRANCH) {
                t1.setTypeface(Typeface.MONOSPACE);
                t1.setTextColor(ContextCompat.getColor(StatsActivity.this, R.color.ink_soft));
            } else {
                t1.setTypeface(Typeface.MONOSPACE);
                t1.setTextColor(ContextCompat.getColor(StatsActivity.this, R.color.ink));
            }
            return v;
        }
    }
}
