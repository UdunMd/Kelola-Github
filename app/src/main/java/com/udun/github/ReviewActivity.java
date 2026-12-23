package com.udun.github;

import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.ListView;
import android.widget.TextView;

import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * v1.33 — AI Code Reviewer: analisis file SEBELUM commit.
 * Server menganalisis pakai aturan statis per-bahasa (selalu) + lapis AI
 * (kalau diaktifkan di server). Temuan: bug, potensi error, keamanan,
 * dan saran perbaikan, diurut dari yang paling berisiko.
 *
 * Dibuka dari: menu ☰ beranda (pilih repo), menu file di file manager
 * ("AI Review"), dan pilih-banyak di file manager (review semua terpilih).
 */
public class ReviewActivity extends BaseActivity {

    private String owner;
    private String repoName;
    private String startPath = "";
    private final ArrayList<String> paths = new ArrayList<>();
    private final ArrayList<ReviewFinding> findings = new ArrayList<>();

    private TextView repoLabel;
    private View summaryCard;
    private TextView verdictText;
    private TextView chipTinggi;
    private TextView chipSedang;
    private TextView chipRendah;
    private TextView summaryText;
    private FindingAdapter adapter;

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
            // dibuka dari menu beranda tanpa repo -> pilih dulu
            pickRepoThenInit();
            return;
        }
        startPath = getIntent().getStringExtra("path") == null ? "" : getIntent().getStringExtra("path");
        ArrayList<String> given = getIntent().getStringArrayListExtra("paths");
        if (given != null) paths.addAll(given);
        initUi();
    }

    private void pickRepoThenInit() {
        task(() -> Api.repos(), rs -> {
            if (rs.isEmpty()) {
                toast("Daftar repo kosong");
                finish();
                return;
            }
            List<android.util.Pair<Integer, String>> entries = new ArrayList<>();
            for (Repo r : rs) entries.add(new android.util.Pair<>(R.drawable.ic_folder, r.fullName));
            iconMenu("Review repo mana?", entries, w -> {
                Repo r = rs.get(w);
                owner = r.owner();
                repoName = r.name;
                startPath = "";
                initUi();
            }).setOnCancelListener(d -> finish()).show();
        });
    }

    private void initUi() {
        setContentView(R.layout.activity_review);
        repoLabel = findViewById(R.id.repoLabel);
        summaryCard = findViewById(R.id.summaryCard);
        verdictText = findViewById(R.id.verdictText);
        chipTinggi = findViewById(R.id.chipTinggi);
        chipSedang = findViewById(R.id.chipSedang);
        chipRendah = findViewById(R.id.chipRendah);
        summaryText = findViewById(R.id.summaryText);
        ListView list = findViewById(R.id.list);
        TextView empty = findViewById(R.id.empty);
        list.setEmptyView(empty);
        adapter = new FindingAdapter();
        list.setAdapter(adapter);
        repoLabel.setText(owner + "/" + repoName + (startPath.isEmpty() ? "" : " · /" + startPath));

        findViewById(R.id.backBtn).setOnClickListener(v -> finish());
        findViewById(R.id.pickBtn).setOnClickListener(v -> pickFiles());
        findViewById(R.id.runBtn).setOnClickListener(v -> {
            if (paths.isEmpty()) {
                pickFiles();
                return;
            }
            runReview();
        });

        if (!paths.isEmpty()) runReview();
        else pickFiles();
    }

    /** Pilih file yang direview: multi-pilih file di folder sekarang; subfolder bisa dibuka. */
    private void pickFiles() {
        task(() -> Api.tree(owner, repoName, startPath), t -> {
            final ArrayList<Item> files = new ArrayList<>();
            final ArrayList<String> dirs = new ArrayList<>();
            for (Item it : t.items) {
                if (it.isDir()) dirs.add(it.path);
                else files.add(it);
            }
            if (files.isEmpty() && dirs.isEmpty()) {
                toast("Folder kosong");
                return;
            }
            List<String> labels = new ArrayList<>();
            boolean[] checked = new boolean[files.size()];
            for (int i = 0; i < files.size(); i++) {
                labels.add(files.get(i).name);
                checked[i] = paths.contains(files.get(i).path);
            }
            androidx.appcompat.app.AlertDialog.Builder b = new androidx.appcompat.app.AlertDialog.Builder(this)
                    .setTitle("Pilih file di /" + startPath)
                    .setMultiChoiceItems(labels.toArray(new String[0]), checked, (d, which, isChecked) -> {
                        String p = files.get(which).path;
                        if (isChecked) {
                            if (!paths.contains(p)) paths.add(p);
                        } else paths.remove(p);
                    })
                    .setPositiveButton("OK", (d, w) -> repoLabel.setText(owner + "/" + repoName
                            + " · " + paths.size() + " file dipilih"))
                    .setNegativeButton("Batal", null);
            if (!dirs.isEmpty()) {
                b.setNeutralButton("Buka subfolder…", (d, w) -> {
                    List<android.util.Pair<Integer, String>> entries = new ArrayList<>();
                    for (String x : dirs) entries.add(new android.util.Pair<>(R.drawable.ic_folder, x));
                    iconMenu("Masuk folder", entries, w2 -> {
                        startPath = dirs.get(w2);
                        repoLabel.setText(owner + "/" + repoName + " · /" + startPath);
                        pickFiles();
                    }).show();
                });
            }
            b.show();
        });
    }

    private void runReview() {
        if (paths.isEmpty()) {
            toast("Pilih minimal 1 file dulu");
            return;
        }
        task(() -> Api.review(owner, repoName, new ArrayList<>(paths), null), jobId ->
                runJob(jobId, "AI review", j -> {
                    ReviewResult res = Api.reviewOf(j);
                    if (res == null) {
                        if (!"error".equals(j.status)) toast(j.message.isEmpty() ? "Selesai" : j.message);
                        return;
                    }
                    showResult(res);
                }));
    }

    private void showResult(ReviewResult res) {
        findings.clear();
        findings.addAll(res.findings);
        adapter.notifyDataSetChanged();

        verdictText.setText(res.verdict);
        int color = res.tinggi > 0 ? R.color.accent : res.sedang > 0 ? R.color.ink : R.color.ink_soft;
        verdictText.setTextColor(getColor(color));
        chipTinggi.setText("tinggi " + res.tinggi);
        chipTinggi.setVisibility(res.tinggi > 0 ? View.VISIBLE : View.GONE);
        chipSedang.setText("sedang " + res.sedang);
        chipSedang.setVisibility(res.sedang > 0 ? View.VISIBLE : View.GONE);
        chipRendah.setText("rendah " + res.rendah);
        chipRendah.setVisibility(res.rendah > 0 ? View.VISIBLE : View.GONE);
        String ai = res.aiUsed ? " (analis: aturan statis + AI)" : " (analis: aturan statis)";
        summaryText.setText(res.summary + ai);
        summaryCard.setVisibility(View.VISIBLE);
        if (findings.isEmpty()) toast("Tidak ada temuan — kode bersih ✓");
    }

    private class FindingAdapter extends ArrayAdapter<ReviewFinding> {
        FindingAdapter() {
            super(ReviewActivity.this, 0, findings);
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            View v = convertView != null ? convertView
                    : getLayoutInflater().inflate(R.layout.item_finding, parent, false);
            ReviewFinding f = findings.get(position);
            TextView sev = v.findViewById(R.id.sevBadge);
            sev.setText(f.severity.toUpperCase());
            sev.setBackgroundResource("tinggi".equals(f.severity) ? R.drawable.bg_chip_ink : R.drawable.bg_chip_line);
            sev.setTextColor("tinggi".equals(f.severity)
                    ? getColor(R.color.white) : getColor("sedang".equals(f.severity) ? R.color.ink : R.color.ink_soft));
            ((TextView) v.findViewById(R.id.fTitle)).setText(f.title);
            String loc = f.path + (f.line > 0 ? ":" + f.line : "") + " · " + f.source;
            ((TextView) v.findViewById(R.id.fLoc)).setText(loc);
            TextView msg = v.findViewById(R.id.fMsg);
            msg.setText(f.message.isEmpty() ? f.title : f.message);
            msg.setVisibility(f.message.isEmpty() ? View.GONE : View.VISIBLE);
            TextView sn = v.findViewById(R.id.fSnippet);
            sn.setText(f.snippet);
            sn.setVisibility(f.snippet.isEmpty() ? View.GONE : View.VISIBLE);
            TextView tip = v.findViewById(R.id.fTip);
            tip.setText(f.suggestion);
            tip.setVisibility(f.suggestion.isEmpty() ? View.GONE : View.VISIBLE);
            return v;
        }
    }
}
