package com.udun.github;

import android.content.Intent;
import android.graphics.Typeface;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;

/**
 * Laporan ringkas aktivitas file: harian (hari ini), mingguan (7 hari), bulanan (30 hari).
 * Dihitung server dari riwayat akun ini. Intent extra "repo" (opsional) = batasi ke satu repo.
 */
public class ReportActivity extends BaseActivity {

    private LinearLayout sections;
    private TextView rangeLabel;
    private Map<String, Button> tabs = new HashMap<>();
    private String repo = "";
    private String period = "day";

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (!Api.loggedIn()) {
            goLogin();
            return;
        }
        setContentView(R.layout.activity_report);
        repo = getIntent() == null ? "" : (getIntent().getStringExtra("repo") == null ? "" : getIntent().getStringExtra("repo"));
        sections = findViewById(R.id.sections);
        rangeLabel = findViewById(R.id.rangeLabel);
        tabs.put("day", findViewById(R.id.tabDay));
        tabs.put("week", findViewById(R.id.tabWeek));
        tabs.put("month", findViewById(R.id.tabMonth));
        findViewById(R.id.backBtn).setOnClickListener(v -> finish());
        findViewById(R.id.historyBtn).setOnClickListener(v ->
                startActivity(new Intent(this, HistoryActivity.class).putExtra("repo", repo)));
        findViewById(R.id.clearBtn).setOnClickListener(v -> clearHistoryFlow(repo, this::load));
        for (Map.Entry<String, Button> e : tabs.entrySet()) {
            e.getValue().setOnClickListener(v -> select(e.getKey()));
        }
        select("day");
    }

    private void select(String p) {
        period = p;
        for (Map.Entry<String, Button> e : tabs.entrySet()) {
            e.getValue().setAlpha(e.getKey().equals(p) ? 1f : 0.5f);
        }
        load();
    }

    private void load() {
        final String asked = period;
        task(() -> Api.report(asked, repo), r -> {
            if (asked.equals(period)) render(r);
        });
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density);
    }

    private void section(String title, String body, boolean mono) {
        TextView head = new TextView(this);
        head.setText(title);
        head.setBackgroundResource(R.drawable.bg_chip_ink);
        head.setTextColor(getColor(R.color.white));
        head.setTypeface(Typeface.create("sans-serif-black", Typeface.NORMAL));
        head.setTextSize(11f);
        head.setPadding(dp(10), dp(3), dp(10), dp(3));
        LinearLayout.LayoutParams lp1 = new LinearLayout.LayoutParams(-2, -2);
        lp1.topMargin = dp(18);
        sections.addView(head, lp1);
        TextView tv = new TextView(this);
        tv.setText(body);
        tv.setBackgroundResource(R.drawable.bg_panel);
        tv.setTextColor(getColor(R.color.ink));
        tv.setTextSize(13f);
        tv.setLineSpacing(dp(2), 1f);
        tv.setPadding(dp(14), dp(12), dp(19), dp(17));
        if (mono) tv.setTypeface(Typeface.MONOSPACE);
        tv.setTextIsSelectable(true);
        LinearLayout.LayoutParams lp2 = new LinearLayout.LayoutParams(-1, -2);
        lp2.topMargin = dp(8);
        lp2.rightMargin = dp(5);
        sections.addView(tv, lp2);
    }

    private String row(String label, int n) {
        return String.format(java.util.Locale.ROOT, "%-14s %5d", label, n);
    }

    private void render(Report r) {
        sections.removeAllViews();
        String title;
        if ("day".equals(r.period)) {
            title = "Hari ini · " + Fmt.date(r.to);
        } else if ("week".equals(r.period)) {
            title = "7 hari terakhir · " + Fmt.date(r.from) + " – " + Fmt.date(r.to);
        } else {
            title = "30 hari terakhir · " + Fmt.date(r.from) + " – " + Fmt.date(r.to);
        }
        rangeLabel.setText(repo.isEmpty() ? title : title + "\nRepo: " + repo);

        if (r.total == 0) {
            section("AKTIVITAS", "Belum ada aktivitas di periode ini.", false);
        } else {
            section("AKTIVITAS", String.join("\n",
                    row("Total", r.total), row("Ditambah", r.added), row("Diubah", r.updated),
                    row("Dihapus", r.deleted), row("Dipindah", r.moved), row("Folder baru", r.folders),
                    row("Dipulihkan", r.restored), row("File berbeda", r.uniqueFiles)), true);
            if (!r.repos.isEmpty() && repo.isEmpty()) {
                section("REPO PALING AKTIF", indexed(r.repos), false);
            }
            if (!r.files.isEmpty()) {
                section("FILE PALING SERING BERUBAH", indexed(r.files), false);
            }
            if (!r.daily.isEmpty()) {
                int max = 1;
                for (android.util.Pair<String, Integer> p : r.daily) {
                    max = Math.max(max, p.second);
                }
                // Dari hari terbaru ke terlama; hari tanpa aktivitas tetap ditampilkan supaya jelas.
                ArrayList<String> lines = new ArrayList<>();
                for (int i = r.daily.size() - 1; i >= 0; i--) {
                    android.util.Pair<String, Integer> p = r.daily.get(i);
                    StringBuilder bar = new StringBuilder();
                    int n = p.second == 0 ? 0 : Math.max(p.second * 12 / max, 1);
                    for (int b = 0; b < n; b++) bar.append('█');
                    lines.add(String.format(java.util.Locale.ROOT, "%-7s %4d %s", Fmt.dayShort(p.first), p.second, bar.toString()));
                }
                section("PER HARI", String.join("\n", lines), true);
            }
        }

        section("BACKUP", !r.backupEnabled
                ? "Backup isi file dimatikan. Aktivitas tetap tercatat di Riwayat."
                : r.backupCount + " file lama tersimpan · " + Fmt.size(r.backupBytes) + "\n" +
                "Disimpan " + r.keepDays + " hari, kuota " + Fmt.size(r.quotaBytes) + ". Dienkripsi dan aman.\n" +
                "Buka Riwayat lalu ketuk item ber-label BACKUP buat memulihkan.\n" +
                "Laporan dihitung dari Riwayat. Mau mulai dari nol? Ketuk BERSIHKAN di bawah.", false);
        sections.setVisibility(View.VISIBLE);
    }

    private static String indexed(java.util.List<android.util.Pair<String, Integer>> list) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < list.size(); i++) {
            if (i > 0) sb.append('\n');
            sb.append(i + 1).append(". ").append(list.get(i).first).append("  (").append(list.get(i).second).append(")");
        }
        return sb.toString();
    }
}
