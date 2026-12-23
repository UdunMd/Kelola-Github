package com.udun.github;

import android.content.Intent;
import android.os.Bundle;
import android.util.Pair;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.ListView;
import android.widget.TextView;

import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * Deployment Dashboard (v1.34): ringkasan semua project Vercel — grafik
 * deployment 14 hari, tingkat sukses, daftar domain, jumlah env per project.
 * Data dari endpoint /api/vercel/overview (cache 5 menit di server).
 */
public class VercelDashboardActivity extends VercelBase {

    private static final int T_LABEL = 0, T_PROJECT = 1, T_DOMAIN = 2, T_ENV = 3;

    /** Baris daftar. chip = label status (kosong = baris teks biasa). */
    private static final class Row {
        final int type;
        final String name;
        final String sub;
        final String chip;
        final int chipStyle;
        final String projectId; // T_PROJECT: id untuk buka detail project

        Row(int type, String name, String sub, String chip, int chipStyle, String projectId) {
            this.type = type;
            this.name = name;
            this.sub = sub;
            this.chip = chip;
            this.chipStyle = chipStyle;
            this.projectId = projectId;
        }
    }

    private BarChart chart;
    private TextView summary;
    private TextView counts;
    private ListView list;
    private RowAdapter adapter;
    private final List<Row> rows = new ArrayList<>();

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (!Api.loggedIn()) {
            goLogin();
            return;
        }
        setContentView(R.layout.activity_vercel_dashboard);

        chart = findViewById(R.id.chart);
        summary = findViewById(R.id.summary);
        counts = findViewById(R.id.counts);
        list = findViewById(R.id.list);
        adapter = new RowAdapter();
        list.setAdapter(adapter);

        findViewById(R.id.backBtn).setOnClickListener(v -> finish());
        findViewById(R.id.refreshBtn).setOnClickListener(v -> load());

        list.setOnItemClickListener((p, v, pos, id) -> {
            if (pos < 0 || pos >= rows.size()) return;
            Row r = rows.get(pos);
            if (r.type == T_PROJECT && r.projectId != null && !r.projectId.isEmpty()) {
                startActivity(new Intent(this, VercelProjectActivity.class)
                        .putExtra("id", r.projectId).putExtra("name", r.name).putExtra("sub", r.sub));
            }
        });

        load();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (Api.loggedIn()) load();
    }

    private void load() {
        vtask(() -> Api.vercelOverview(), r -> build(r));
    }

    private void build(VercelOverview d) {
        if (d == null) return;
        summary.setText("Vercel · " + d.projects.size() + " project · " + d.domains.size() + " domain");
        if (d.deploysPerDay != null) chart.setData(d.deploysPerDay, 14);
        chart.setVisibility(d.deploysPerDay == null || d.deploysPerDay.isEmpty() ? View.GONE : View.VISIBLE);
        int base2 = d.deployOk + d.deployError;
        int rate = base2 > 0 ? Math.round(d.deployOk * 100f / base2) : -1;
        counts.setText("Deployment (100 terakhir): " + d.deployTotal
                + " · sukses: " + d.deployOk + " · gagal: " + d.deployError
                + (rate < 0 ? "" : " · tingkat sukses " + rate + "%"));

        rows.clear();
        rows.add(new Row(T_LABEL, "PROJECT", "", "", VStyle.LINE, null));
        if (d.projects.isEmpty()) {
            rows.add(new Row(T_ENV, "Belum ada project Vercel.", "", "", VStyle.LINE, null));
        }
        for (VercelProject p : d.projects) {
            rows.add(new Row(T_PROJECT, p.name,
                    (p.framework.isEmpty() ? "-" : p.framework) + (p.repo.isEmpty() ? "" : " · " + p.repo),
                    VercelUi.stateLabel(p.latestState), VercelUi.stateStyle(p.latestState), p.id));
        }
        rows.add(new Row(T_LABEL, "DOMAIN (" + d.domains.size() + ")", "", "", VStyle.LINE, null));
        if (d.domains.isEmpty()) {
            rows.add(new Row(T_ENV, "Belum ada domain di akun/tim ini.", "", "", VStyle.LINE, null));
        } else {
            for (VercelDomain dm : d.domains) {
                rows.add(new Row(T_DOMAIN, dm.name, Fmt.date(dm.createdAt),
                        dm.verified ? "OK" : "?", dm.verified ? VStyle.INK : VStyle.LINE, null));
            }
        }
        rows.add(new Row(T_LABEL, "ENVIRONMENT VARIABLE", "", "", VStyle.LINE, null));
        if (d.envCounts.isEmpty()) {
            rows.add(new Row(T_ENV, "Belum ada data env.", "", "", VStyle.LINE, null));
        } else {
            for (Pair<String, Integer> e : d.envCounts) {
                rows.add(new Row(T_ENV, e.first, e.second < 0 ? "ga bisa dibaca" : e.second + " env",
                        "", VStyle.LINE, null));
            }
        }
        adapter.notifyDataSetChanged();
    }

    private class RowAdapter extends ArrayAdapter<Row> {
        RowAdapter() {
            super(VercelDashboardActivity.this, 0, rows);
        }

        @Override
        public int getViewTypeCount() {
            return 4;
        }

        @Override
        public int getItemViewType(int position) {
            return rows.get(position).type;
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            Row r = rows.get(position);
            if (r.type == T_LABEL) {
                TextView t = (TextView) getLayoutInflater().inflate(R.layout.item_section, parent, false);
                t.setText(r.name);
                return t;
            }
            View v = convertView != null ? convertView
                    : getLayoutInflater().inflate(R.layout.item_repo, parent, false);
            TextView chapter = v.findViewById(R.id.chapter);
            TextView name = v.findViewById(R.id.name);
            TextView sub = v.findViewById(R.id.sub);
            TextView chip = v.findViewById(R.id.chip);
            chapter.setText("");
            name.setText(r.name);
            sub.setText(r.sub);
            sub.setVisibility(r.sub.isEmpty() ? View.GONE : View.VISIBLE);
            name.setTypeface(null, android.graphics.Typeface.NORMAL);
            name.setTextSize(15);
            chip.setText(r.chip);
            if (r.chip.isEmpty()) {
                chip.setVisibility(View.GONE);
            } else {
                chip.setVisibility(View.VISIBLE);
                if (r.chipStyle == VStyle.INK) {
                    chip.setBackgroundResource(R.drawable.bg_chip_ink);
                    chip.setTextColor(getColor(R.color.white));
                } else if (r.chipStyle == VStyle.ERROR) {
                    chip.setBackgroundResource(R.drawable.bg_chip_ink);
                    chip.getBackground().mutate().setTint(getColor(R.color.accent));
                    chip.setTextColor(getColor(R.color.white));
                } else {
                    chip.setBackgroundResource(R.drawable.bg_chip_line);
                    chip.setTextColor(getColor(R.color.ink));
                }
                chip.setPadding(dp(8), dp(3), dp(8), dp(3));
            }
            return v;
        }
    }
}
