package com.udun.github;

import android.graphics.Typeface;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.ListView;
import android.widget.TextView;

import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;

import java.util.ArrayList;
import java.util.List;

/**
 * Detail 1 Pull Request: ringkasan + review + komentar + file berubah (patch bisa
 * dibuka-tutup), plus aksi dari HP: review (setujui / minta perubahan / komentar
 * review), merge (merge/squash/rebase), komentar umum, tutup / buka ulang.
 */
public class PullDetailActivity extends BaseActivity {

    private String owner;
    private String repoName;
    private int number;
    private PullDetail d;

    /** Satu baris tampilan (banyak jenis dalam 1 ListView). */
    private static final class Row {
        static final int META = 0, SECTION = 1, REVIEW = 2, COMMENT = 3, FILE = 4, BODY = 5;
        final int type;
        final String a;
        final String b;
        boolean open;
        final Object obj;

        Row(int type, String a, String b, Object obj) {
            this.type = type;
            this.a = a;
            this.b = b;
            this.obj = obj;
        }
    }

    private final List<Row> rows = new ArrayList<>();
    private RowAdapter adapter;
    private TextView titleLabel;
    private TextView stateChip;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (!Api.loggedIn()) {
            goLogin();
            return;
        }
        owner = getIntent() == null ? null : getIntent().getStringExtra("owner");
        repoName = getIntent() == null ? null : getIntent().getStringExtra("name");
        number = getIntent() == null ? -1 : getIntent().getIntExtra("number", -1);
        if (owner == null || repoName == null || number <= 0) {
            finish();
            return;
        }
        setContentView(R.layout.activity_pull_detail);

        titleLabel = findViewById(R.id.titleLabel);
        stateChip = findViewById(R.id.stateChip);
        ListView list = findViewById(R.id.list);
        adapter = new RowAdapter();
        list.setAdapter(adapter);
        // Ketuk baris file = buka/tutup patch (diff)-nya.
        list.setOnItemClickListener((p, v, pos, id) -> {
            if (pos < rows.size() && rows.get(pos).type == Row.FILE) {
                rows.get(pos).open = !rows.get(pos).open;
                adapter.notifyDataSetChanged();
            }
        });
        findViewById(R.id.backBtn).setOnClickListener(v -> finish());
        findViewById(R.id.refreshBtn).setOnClickListener(v -> load());
        findViewById(R.id.reviewBtn).setOnClickListener(v -> reviewMenu());
        findViewById(R.id.mergeBtn).setOnClickListener(v -> mergeFlow());
        findViewById(R.id.moreBtn).setOnClickListener(v -> moreMenu());

        load();
    }

    private void load() {
        task(true, () -> {}, () -> Api.pullDetail(owner, repoName, number), r -> {
            d = r;
            build();
        });
    }

    /* --------------------------- susun baris --------------------------- */

    private void build() {
        rows.clear();
        Pull p = d.p;
        titleLabel.setText("#" + p.number + " " + p.title);

        String chip;
        if (p.merged) chip = "MERGED";
        else if (p.draft) chip = "DRAFT";
        else if ("closed".equals(p.state)) chip = "TUTUP";
        else chip = "TERBUKA";
        stateChip.setText(chip);
        boolean hot = p.merged || "TERBUKA".equals(chip);
        stateChip.setBackgroundResource(hot ? R.drawable.bg_btn_ink : R.drawable.bg_chip_line);
        stateChip.setTextColor(ContextCompat.getColor(this, hot ? R.color.white : R.color.ink_soft));

        rows.add(new Row(Row.META, "@" + p.user + " · " + Fmt.dateTime(p.createdAt),
                p.head + " → " + p.base + (p.headSha.isEmpty() ? "" : " (" + p.headSha + ")"), null));

        if (d.mergeable != null && !p.merged && "open".equals(p.state)) {
            rows.add(new Row(Row.META,
                    d.mergeable ? "✓ Siap di-merge" : "× Konflik / belum bisa di-merge",
                    "ci: " + (d.mergeableState.isEmpty() ? "-" : d.mergeableState), null));
        }
        rows.add(new Row(Row.META,
                p.changedFiles + " file · +" + p.additions + " −" + p.deletions
                        + " · " + p.commits + " commit · " + d.comments.size() + " komentar · "
                        + d.reviews.size() + " review", "", null));

        if (d.body != null && !d.body.trim().isEmpty()) {
            rows.add(new Row(Row.BODY, d.body.length() > 2000 ? d.body.substring(0, 2000) : d.body, "", null));
        }

        rows.add(new Row(Row.SECTION, "REVIEW", "", null));
        if (d.reviews.isEmpty()) rows.add(new Row(Row.META, "Belum ada review.", "", null));
        for (PullReview r : d.reviews) {
            rows.add(new Row(Row.REVIEW, reviewLabel(r.state) + " — @" + r.user, r.body, r));
        }

        rows.add(new Row(Row.SECTION, "KOMENTAR", "", null));
        if (d.comments.isEmpty()) rows.add(new Row(Row.META, "Belum ada komentar.", "", null));
        for (PullComment c : d.comments) {
            String head = "@" + c.user + (c.path.isEmpty() ? "" : "  di " + c.path);
            rows.add(new Row(Row.COMMENT, head, c.body, c));
        }

        rows.add(new Row(Row.SECTION, "FILE BERUBAH (" + p.changedFiles + ")", "", null));
        if (d.files.isEmpty()) {
            rows.add(new Row(Row.META, "Detail file ga bisa dimuat (token mungkin tanpa izin baca diff).", "", null));
        }
        for (PullFile f : d.files) {
            Row r = new Row(Row.FILE, f.path,
                    f.status + "  +" + f.additions + " −" + f.deletions, f);
            r.open = false;
            rows.add(r);
        }
        adapter.notifyDataSetChanged();
    }

    private static String reviewLabel(String state) {
        switch (state == null ? "" : state) {
            case "APPROVED": return "✓ DISETUJUI";
            case "CHANGES_REQUESTED": return "× MINTA PERUBAHAN";
            case "COMMENTED": return "KOMENTAR";
            case "PENDING": return "PENDING";
            default: return state.isEmpty() ? "REVIEW" : state;
        }
    }

    /* ------------------------------ aksi ------------------------------ */

    private void reviewMenu() {
        iconMenu("Review PR #" + number, java.util.Arrays.asList(
                        new android.util.Pair<>(R.drawable.ic_check, "Setujui (approve)"),
                        new android.util.Pair<>(R.drawable.ic_warning, "Minta perubahan (request changes)"),
                        new android.util.Pair<>(R.drawable.ic_chat, "Komentar review"),
                        new android.util.Pair<>(R.drawable.ic_edit, "Tulis komentar umum")),
                w -> {
                    if (w == 0) askText("Setujui PR #" + number, "catatan (boleh kosong)", "",
                            t -> doReview("APPROVE", t));
                    else if (w == 1) askText("Minta perubahan", "apa yang perlu diubah?", "",
                            t -> doReview("REQUEST_CHANGES", t));
                    else if (w == 2) askText("Komentar review", "komentar", "",
                            t -> doReview("COMMENT", t));
                    else askText("Komentar di PR #" + number, "tulis komentar", "",
                            t -> {
                                if (t.isEmpty()) return;
                                task(() -> {
                                    Api.pullComment(owner, repoName, number, t);
                                    return null;
                                }, x -> {
                                    toast("Komentar terkirim");
                                    load();
                                });
                            });
                }).show();
    }

    private void doReview(String event, String body) {
        if ("REQUEST_CHANGES".equals(event) && (body == null || body.trim().isEmpty())) {
            toast("Kasih keterangan apa yang perlu diubah");
            return;
        }
        task(() -> {
            Api.pullReview(owner, repoName, number, event, body);
            return null;
        }, x -> {
            toast("APPROVE".equals(event) ? "PR disetujui" : "Review terkirim");
            load();
        });
    }

    private void mergeFlow() {
        if (d == null) return;
        Pull p = d.p;
        if (p.merged) {
            toast("PR ini sudah di-merge");
            return;
        }
        if (!"open".equals(p.state)) {
            toast("PR sudah ditutup, buka ulang dulu kalau mau merge");
            return;
        }
        if (d.mergeable != null && !d.mergeable) {
            confirm("Belum bisa di-merge", "GitHub melaporkan konflik / checks belum lulus. " +
                    "Merge sekarang biasanya ditolak GitHub. Tetap coba?", "Coba merge", this::mergeMethodMenu);
            return;
        }
        mergeMethodMenu();
    }

    private void mergeMethodMenu() {
        iconMenu("Merge PR #" + number + " — metode", java.util.Arrays.asList(
                        new android.util.Pair<>(R.drawable.ic_merge, "Merge (commit gabungan + merge commit)"),
                        new android.util.Pair<>(R.drawable.ic_zip, "Squash (semua commit jadi 1)"),
                        new android.util.Pair<>(R.drawable.ic_move, "Rebase (commit di-replay, tanpa merge commit)")),
                w -> {
                    String m = w == 1 ? "squash" : w == 2 ? "rebase" : "merge";
                    String label = m;
                    confirm("Merge PR #" + number,
                            "Metode: " + label + "\nBranch " + d.p.head + " digabung ke " + d.p.base
                                    + ". Commit di branch sumber tidak dihapus. Lanjut?",
                            "Merge", () -> task(() ->
                                    Api.pullMerge(owner, repoName, number, m, ""), sha -> {
                                toast("PR #" + number + " di-merge" + (sha.isEmpty() ? "" : " · " + sha));
                                load();
                            }));
                }).show();
    }

    private void moreMenu() {
        // Tombol bisa ditekan SEBELUM detail PR selesai dimuat (d masih null).
        // Dulu: d.files langsung diakses -> NullPointerException = force close.
        if (d == null) {
            toast("Masih memuat detail PR, coba lagi sebentar");
            return;
        }
        boolean open = "open".equals(d.p.state);
        iconMenu("Lainnya", java.util.Arrays.asList(
                        new android.util.Pair<>(open ? R.drawable.ic_close : R.drawable.ic_restore,
                                open ? "Tutup PR" : "Buka ulang PR"),
                        new android.util.Pair<>(R.drawable.ic_download, "Lihat diff semua file")),
                w -> {
                    if (w == 0) {
                        confirm(open ? "Tutup PR" : "Buka ulang PR",
                                "PR #" + number + " akan " + (open ? "ditutup." : "dibuka lagi."),
                                open ? "Tutup" : "Buka", () -> task(() -> {
                            Api.pullSetState(owner, repoName, number, open ? "closed" : "open");
                            return null;
                        }, x -> {
                            toast(open ? "PR ditutup" : "PR dibuka ulang");
                            load();
                        }));
                    } else {
                        StringBuilder sb = new StringBuilder();
                        for (PullFile f : d.files) {
                            if (!f.patch.isEmpty()) {
                                sb.append("──── ").append(f.path).append(" ────\n").append(f.patch).append('\n');
                            }
                        }
                        if (sb.length() == 0) {
                            toast("Patch ga ada / ga bisa dimuat");
                            return;
                        }
                        EditorActivity.showViewer(this, "diff-pr-" + number + ".diff", sb.toString());
                    }
                }).show();
    }

    /* ----------------------------- adapter ----------------------------- */

    private class RowAdapter extends ArrayAdapter<Row> {
        RowAdapter() {
            super(PullDetailActivity.this, 0, rows);
        }

        @Override
        public int getViewTypeCount() {
            return 6;
        }

        @Override
        public int getItemViewType(int position) {
            return rows.get(position).type;
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            Row r = rows.get(position);
            switch (r.type) {
                case Row.META: {
                    View v = convertView != null && convertView.getId() == R.id.metaRow
                            ? convertView : getLayoutInflater().inflate(R.layout.item_meta, parent, false);
                    ((TextView) v.findViewById(R.id.m1)).setText(r.a);
                    TextView m2 = v.findViewById(R.id.m2);
                    m2.setVisibility(r.b.isEmpty() ? View.GONE : View.VISIBLE);
                    m2.setText(r.b);
                    return v;
                }
                case Row.SECTION: {
                    TextView t = (TextView) getLayoutInflater().inflate(R.layout.item_section, parent, false);
                    t.setText(r.a);
                    return t;
                }
                case Row.BODY: {
                    View v = getLayoutInflater().inflate(R.layout.item_body, parent, false);
                    ((TextView) v.findViewById(R.id.body)).setText(r.a);
                    return v;
                }
                case Row.REVIEW:
                case Row.COMMENT: {
                    View v = convertView != null && convertView.getId() == R.id.bubbleRow
                            ? convertView : getLayoutInflater().inflate(R.layout.item_bubble, parent, false);
                    boolean approved = r.a.startsWith("✓");
                    boolean changes = r.a.startsWith("×");
                    TextView h = v.findViewById(R.id.bHead);
                    h.setText(r.a);
                    h.setTextColor(ContextCompat.getColor(PullDetailActivity.this,
                            approved ? R.color.ink : changes ? R.color.accent : R.color.ink_soft));
                    TextView b = v.findViewById(R.id.bBody);
                    b.setVisibility(r.b == null || r.b.isEmpty() ? View.GONE : View.VISIBLE);
                    b.setText(r.b);
                    v.findViewById(R.id.bubble).setBackgroundResource(
                            approved ? R.drawable.bg_panel : R.drawable.bg_bubble);
                    return v;
                }
                default: { // FILE: path + meta + patch (kalau dibuka)
                    View v = convertView != null && convertView.getId() == R.id.fileRow
                            ? convertView : getLayoutInflater().inflate(R.layout.item_pfile, parent, false);
                    ((TextView) v.findViewById(R.id.fPath)).setText(r.a);
                    TextView fMeta = v.findViewById(R.id.fMeta);
                    PullFile f = r.obj instanceof PullFile ? (PullFile) r.obj : null;
                    boolean hasPatch = f != null && !f.patch.isEmpty();
                    fMeta.setText(r.b + (hasPatch ? (r.open ? "   ▲ tutup diff" : "   ▼ lihat diff") : ""));
                    TextView patch = v.findViewById(R.id.fPatch);
                    if (hasPatch && r.open) {
                        patch.setVisibility(View.VISIBLE);
                        patch.setText(highlightPatch(f.patch));
                    } else {
                        patch.setVisibility(View.GONE);
                    }
                    v.findViewById(R.id.rowPanel).setBackgroundResource(R.drawable.bg_panel);
                    return v;
                }
            }
        }
    }

    /** Warna diff sederhana: baris + hijau, baris − merah, @@ / header abu-abu. */
    private android.text.SpannableStringBuilder highlightPatch(String patch) {
        android.text.SpannableStringBuilder sb = new android.text.SpannableStringBuilder();
        int ok = 0xFF2E7D32, bad = 0xFFC62828, meta = 0xFF8A8578;
        for (String line : patch.split("\n", -1)) {
            int start = sb.length();
            sb.append(line).append('\n');
            int end = sb.length();
            android.text.style.ForegroundColorSpan c;
            if (line.startsWith("+++") || line.startsWith("---") || line.startsWith("@@")) {
                c = new android.text.style.ForegroundColorSpan(meta);
            } else if (line.startsWith("+")) {
                c = new android.text.style.ForegroundColorSpan(ok);
            } else if (line.startsWith("-")) {
                c = new android.text.style.ForegroundColorSpan(bad);
            } else {
                continue;
            }
            sb.setSpan(c, start, end, android.text.Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        return sb;
    }
}
