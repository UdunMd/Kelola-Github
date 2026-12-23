package com.udun.github;

import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Bundle;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.ListView;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Map;

/**
 * GitHub Actions milik 1 repo: daftar workflow run (sukses / gagal / jalan),
 * cek hasil, log lengkap pas eror, hapus 1 log run, atau bersihin semua log.
 * Intent extra: "owner", "name" (wajib).
 */
public class ActionsActivity extends BaseActivity {

    private String owner;
    private String repoName;
    private ListView list;
    private TextView emptyView;
    private TextView summaryLabel;
    private Button filterAll;
    private Button filterFail;
    private Button filterOk;

    private final ArrayList<ActionRun> items = new ArrayList<>();
    private String filter = "";   // "", "gagal", "sukses"
    private boolean started = false;
    private int gen = 0;       // naik tiap muat ulang -> hasil request lama diabaikan

    private RunsAdapter adapter;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (!Api.loggedIn()) {
            goLogin();
            return;
        }
        owner = getIntent() == null ? null : getIntent().getStringExtra("owner");
        if (owner == null) {
            finish();
            return;
        }
        repoName = getIntent() == null ? null : getIntent().getStringExtra("name");
        if (repoName == null) {
            finish();
            return;
        }
        setContentView(R.layout.activity_actions);

        list = findViewById(R.id.list);
        emptyView = findViewById(R.id.empty);
        summaryLabel = findViewById(R.id.summaryLabel);
        filterAll = findViewById(R.id.filterAllBtn);
        filterFail = findViewById(R.id.filterFailBtn);
        filterOk = findViewById(R.id.filterOkBtn);
        ((TextView) findViewById(R.id.repoLabel)).setText(owner + "/" + repoName);

        list.setEmptyView(emptyView);
        adapter = new RunsAdapter();
        list.setAdapter(adapter);
        list.setOnItemClickListener((parent, view, pos, id) -> {
            if (pos >= 0 && pos < items.size()) open(items.get(pos));
        });
        findViewById(R.id.backBtn).setOnClickListener(v -> finish());
        findViewById(R.id.refreshBtn).setOnClickListener(v -> load());
        filterAll.setOnClickListener(v -> setFilter(""));
        filterFail.setOnClickListener(v -> setFilter("gagal"));
        filterOk.setOnClickListener(v -> setFilter("sukses"));
        findViewById(R.id.clearAllBtn).setOnClickListener(v -> askClearAll());

        setFilter("");
    }

    @Override
    protected void onResume() {
        super.onResume();
        // Balik dari layar log / dialog hapus -> status run mungkin berubah (tapi jangan dobel-load saat pertama kali buka).
        if (started && Api.loggedIn()) load();
        started = true;
    }

    private void setFilter(String f) {
        filter = f;
        filterAll.setAlpha(f.isEmpty() ? 1f : 0.5f);
        filterFail.setAlpha("gagal".equals(f) ? 1f : 0.5f);
        filterOk.setAlpha("sukses".equals(f) ? 1f : 0.5f);
        load();
    }

    private void load() {
        final int my = ++gen;
        final String f = filter;
        task(() -> Api.actionsRuns(owner, repoName, f, 30), p -> {
            if (my != gen) return;
            items.clear();
            items.addAll(p.runs);
            summaryLabel.setText(summaryText(p.count));
            adapter.notifyDataSetChanged();
            if (f.isEmpty()) {
                emptyView.setText("Belum ada run workflow.\nCommit / upload lewat app memicu build kalau repo punya workflow (.github/workflows).");
            } else if ("gagal".equals(f)) {
                emptyView.setText("Tidak ada run yang gagal.\nSemua build sukses — bagus!");
            } else {
                emptyView.setText("Tidak ada run yang sukses.");
            }
        });
    }

    /** Strip hitungan status: "12 sukses · 3 gagal · 1 jalan" (buat cek berhasil/eror sekali lihat). */
    private String summaryText(Map<String, Integer> count) {
        if (count.isEmpty()) return "";
        ArrayList<String> parts = new ArrayList<>();
        String[] order = {"sukses", "gagal", "jalan", "antre", "batal", "dilewati"};
        for (String k : order) {
            Integer v = count.get(k);
            if (v != null && v > 0) parts.add(v + " " + k);
        }
        for (Map.Entry<String, Integer> e : count.entrySet()) {
            if (!Arrays.asList(order).contains(e.getKey()) && e.getValue() > 0) {
                parts.add(e.getValue() + " " + e.getKey());
            }
        }
        if (parts.isEmpty()) return "";
        StringBuilder sb = new StringBuilder("30 terakhir: ");
        for (int i = 0; i < parts.size(); i++) {
            if (i > 0) sb.append(" · ");
            sb.append(parts.get(i));
        }
        return sb.toString();
    }

    /* --------------------------- tampilan baris --------------------------- */

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density);
    }

    private int statusChipStyle(String s) {
        if ("sukses".equals(s)) return VStyle.INK;
        if ("gagal".equals(s)) return VStyle.ERROR;
        return VStyle.LINE;
    }

    private class RunsAdapter extends ArrayAdapter<ActionRun> {
        RunsAdapter() {
            super(ActionsActivity.this, 0, items);
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            View v = convertView != null ? convertView
                    : getLayoutInflater().inflate(R.layout.item_repo, parent, false);
            ActionRun r = items.get(position);
            ((TextView) v.findViewById(R.id.chapter)).setText("#" + String.format("%02d", position + 1));
            ((TextView) v.findViewById(R.id.name)).setText(r.name.isEmpty() ? r.workflow : r.name);
            ArrayList<String> subParts = new ArrayList<>();
            subParts.add(r.workflow.isEmpty() ? "-" : r.workflow);
            StringBuilder mid = new StringBuilder();
            for (String s : new String[]{r.branch, r.event, r.commit}) {
                if (s != null && !s.isEmpty()) {
                    if (mid.length() > 0) mid.append('/');
                    mid.append(s);
                }
            }
            if (mid.length() > 0) subParts.add(mid.toString());
            if (r.startedAt > 0) subParts.add(Fmt.dateTime(r.startedAt));
            StringBuilder sub = new StringBuilder();
            for (int i = 0; i < subParts.size(); i++) {
                if (i > 0) sub.append(" · ");
                sub.append(subParts.get(i));
            }
            ((TextView) v.findViewById(R.id.sub)).setText(sub.toString());
            TextView chip = v.findViewById(R.id.chip);
            chip.setText(r.status.toUpperCase(java.util.Locale.ROOT));
            int style = statusChipStyle(r.status);
            if (style == VStyle.INK) {
                chip.setBackgroundResource(R.drawable.bg_chip_ink);
                chip.setTextColor(getColor(R.color.white));
            } else if (style == VStyle.ERROR) {
                chip.setBackgroundResource(R.drawable.bg_chip_ink);
                chip.getBackground().mutate().setTint(getColor(R.color.accent));
                chip.setTextColor(getColor(R.color.white));
            } else {
                chip.setBackgroundResource(R.drawable.bg_chip_line);
                chip.setTextColor(getColor(R.color.ink));
            }
            chip.setPadding(dp(8), dp(3), dp(8), dp(3));
            return v;
        }
    }

    /* ------------------------- menu per run ------------------------------- */

    /** Detail 1 run: status tiap job + langkah (cek berhasil atau eror). */
    private String detailText(ActionRunDetail d) {
        ActionRun r = d.run;
        StringBuilder sb = new StringBuilder();
        sb.append("Run #").append(r.id).append('\n');
        sb.append("Workflow: ").append(r.workflow.isEmpty() ? "-" : r.workflow).append('\n');
        sb.append("Judul: ").append(r.name).append('\n');
        sb.append("Branch: ").append(r.branch.isEmpty() ? "-" : r.branch)
                .append(" · trigger: ").append(r.event.isEmpty() ? "-" : r.event).append('\n');
        sb.append("Status: ").append(r.status.toUpperCase(java.util.Locale.ROOT)).append('\n');
        if (r.startedAt > 0) sb.append("Mulai: ").append(Fmt.dateTime(r.startedAt)).append('\n');
        if (r.updatedAt > 0 && r.updatedAt != r.startedAt) {
            sb.append("Selesai: ").append(Fmt.dateTime(r.updatedAt)).append('\n');
        }
        if (d.jobs.isEmpty()) {
            sb.append("\nBelum ada info job buat run ini.");
        } else {
            for (ActionJob j : d.jobs) {
                sb.append("\n■ JOB: ").append(j.name).append("  [").append(j.status).append(']');
                for (ActionStep s : j.steps) {
                    sb.append("\n    ").append(s.number).append(". ").append(s.name)
                            .append("  — ").append(s.status);
                }
            }
        }
        return sb.toString();
    }

    private void open(ActionRun r) {
        task(() -> Api.actionsRun(owner, repoName, r.id), d -> {
            String title = "Run " + r.status.toUpperCase(java.util.Locale.ROOT) + " · #" + takeLast(r.id, 6);
            iconMenu(title, Arrays.asList(
                            new android.util.Pair<>(R.drawable.ic_file, "Detail & status tiap langkah"),
                            new android.util.Pair<>(R.drawable.ic_report, "Log lengkap (urutan penuh)"),
                            new android.util.Pair<>(R.drawable.ic_trash, "Hapus log run ini")),
                    w -> {
                        if (w == 0) showDetail(d);
                        else if (w == 1) openLog(r);
                        else deleteOne(r);
                    }).show();
        });
    }

    private static String takeLast(String s, int n) {
        return s.length() <= n ? s : s.substring(s.length() - n);
    }

    private void showDetail(ActionRunDetail d) {
        new AlertDialog.Builder(this).setTitle("Detail run").setMessage(detailText(d))
                .setPositiveButton("OK", null)
                .setNeutralButton("Salin", (dlg, w) -> copy(detailText(d)))
                .show();
    }

    private void openLog(ActionRun r) {
        task(() -> Api.actionsRunLog(owner, repoName, r.id),
                log -> showLog("LOG RUN #" + takeLast(r.id, 6), r.status, log));
    }

    /** Layar log monospace, baris eror diberi warna merah, bisa disalin. */
    private void showLog(String title, String status, ActionsLog log) {
        SpannableStringBuilder sb = new SpannableStringBuilder();
        StringBuilder txt = new StringBuilder();
        if (log.truncated) {
            String note = "… (log panjang: hanya " + log.lines.size() + " baris terakhir yang ditampilkan)\n\n";
            sb.append(note);
            txt.append(note);
        }
        for (String line : log.lines) {
            String low = line.toLowerCase(java.util.Locale.ROOT);
            boolean bad = low.contains("error") || low.contains("fatal")
                    || low.contains("##[error") || low.contains("failed");
            int start = sb.length();
            sb.append(line).append('\n');
            if (bad) {
                sb.setSpan(new ForegroundColorSpan(Color.parseColor("#E5383B")),
                        start, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
            txt.append(line).append('\n');
        }
        if (log.lines.isEmpty()) sb.append("Log kosong / sudah dihapus dari GitHub.");

        TextView tv = new TextView(this);
        tv.setText(sb);
        tv.setTypeface(Typeface.MONOSPACE);
        tv.setTextSize(11f);
        tv.setTextColor(getColor(R.color.ink));
        tv.setTextIsSelectable(true);
        ScrollView sv = new ScrollView(this);
        sv.addView(tv);
        int pad = dp(16);
        sv.setPadding(pad, pad / 2, pad, pad / 2);
        new AlertDialog.Builder(this)
                .setTitle(title + " · " + status.toUpperCase(java.util.Locale.ROOT))
                .setView(sv)
                .setPositiveButton("Tutup", null)
                .setNeutralButton("Salin semua", (dlg, w) -> copy(txt.toString()))
                .show();
    }

    /** Salin teks ke clipboard (dipakai tombol "Salin" di detail & log). */
    private void copy(String text) {
        android.content.ClipboardManager cm =
                (android.content.ClipboardManager) getSystemService(android.content.Context.CLIPBOARD_SERVICE);
        cm.setPrimaryClip(android.content.ClipData.newPlainText("actions", text));
        toast("Disalin");
    }

    /* ------------------------------ hapus --------------------------------- */

    /** Fitur 2: hapus 1 log run yang dipilih. */
    private void deleteOne(ActionRun r) {
        String msg = "Hapus log run ini?\n\n#" + takeLast(r.id, 6) + " · " + r.workflow + "\n" +
                r.status.toUpperCase(java.util.Locale.ROOT) + " · " +
                (r.startedAt > 0 ? Fmt.dateTime(r.startedAt) : "-") + "\n\n" +
                "Log build run ini ikut terhapus dari GitHub dan tidak bisa dilihat lagi.";
        confirm("Hapus log run", msg, "Hapus", () ->
                task(() -> {
                    Api.actionsDeleteRun(owner, repoName, r.id);
                    return null;
                }, x -> {
                    toast("Log run #" + takeLast(r.id, 6) + " dihapus");
                    load();
                }));
    }

    /** Fitur 1: hapus semua log run sekaligus (job di background, ada progress). */
    private void askClearAll() {
        iconMenu("Hapus semua log", Arrays.asList(
                        new android.util.Pair<>(R.drawable.ic_trash, "Semua run (maks 50 terbaru)"),
                        new android.util.Pair<>(R.drawable.ic_check, "Biarkan yang sukses (hapus gagal & lainnya)"),
                        new android.util.Pair<>(R.drawable.ic_history, "Biarkan yang lagi jalan")),
                w -> {
                    final String keep;
                    if (w == 1) keep = "sukses";
                    else if (w == 2) keep = "berjalan";
                    else keep = "";
                    String msg = keep.isEmpty()
                            ? "Hapus log SEMUA run workflow (maksimal 50 run terbaru) di " + owner + "/" + repoName + "?\n\nLog yang sudah dihapus tidak bisa dibalikin."
                            : "Hapus log semua run KECUALI yang " + ("sukses".equals(keep)
                            ? "sukses — biasanya buat bersihin yang gagal doang" : "masih berjalan") +
                            ", di " + owner + "/" + repoName + "?\n\nLog yang sudah dihapus tidak bisa dibalikin.";
                    confirm("Hapus semua log", msg, "Hapus semua", () ->
                            task(() -> Api.actionsClear(owner, repoName, keep, 50), id ->
                                    runJob(id, "Hapus log Actions", j -> load())));
                }).show();
    }
}
