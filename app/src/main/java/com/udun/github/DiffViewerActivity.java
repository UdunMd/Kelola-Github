package com.udun.github;

import android.graphics.Typeface;
import android.os.Bundle;
import android.text.SpannableStringBuilder;
import android.text.style.ForegroundColorSpan;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.ListView;
import android.widget.TextView;

import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * Smart Diff Viewer (v1.34): bandingkan 2 ref (sha/branch) dari endpoint
 * /compare di server. Fitur:
 *  • baris + (hijau) / − (merah) / konteks dengan nomor baris
 *  • navigasi antar perubahan (SEBELUM / BERIKUT)
 *  • komentar pada perubahan (tersimpan di server per akun, Database System)
 *    — ketuk baris berubah untuk menulis, ketuk lama komentar untuk hapus.
 */
public class DiffViewerActivity extends BaseActivity {

    private static final int T_FILE = 0, T_HUNK = 1, T_CTX = 2, T_ADD = 3, T_DEL = 4, T_COMMENT = 5;

    /** Satu baris tampilan. */
    private static final class Row {
        final int type;
        final String text;       // isi baris diff / nama file / header hunk / komentar
        final String sub;        // info kedua (status file, nomor baris)
        final String path;       // file asal baris (untuk komentar)
        final int line;          // nomor baris di versi baru (0 = tidak diketahui)
        final int changeIdx;     // nomor urut perubahan (untuk navigasi), -1 = bukan perubahan
        DiffComment comment;     // untuk T_COMMENT

        Row(int type, String text, String sub, String path, int line, int changeIdx) {
            this.type = type;
            this.text = text;
            this.sub = sub;
            this.path = path;
            this.line = line;
            this.changeIdx = changeIdx;
        }
    }

    private String owner;
    private String repoName;
    private String base;
    private String head;
    private CompareResult data;
    private final List<Row> rows = new ArrayList<>();
    private final List<Integer> changePositions = new ArrayList<>(); // posisi list utk navigasi
    private int navIndex = -1;
    private ListView list;
    private TextView summary;
    private RowAdapter adapter;
    private List<DiffComment> comments = new ArrayList<>();

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (!Api.loggedIn()) {
            goLogin();
            return;
        }
        owner = getIntent() == null ? null : getIntent().getStringExtra("owner");
        repoName = getIntent() == null ? null : getIntent().getStringExtra("name");
        base = getIntent() == null ? "" : getIntent().getStringExtra("base");
        head = getIntent() == null ? "" : getIntent().getStringExtra("head");
        if (owner == null || repoName == null || base == null || head == null) {
            finish();
            return;
        }
        setContentView(R.layout.activity_diffviewer);

        list = findViewById(R.id.list);
        summary = findViewById(R.id.summary);
        adapter = new RowAdapter();
        list.setAdapter(adapter);

        findViewById(R.id.backBtn).setOnClickListener(v -> finish());
        findViewById(R.id.refreshBtn).setOnClickListener(v -> load());
        findViewById(R.id.prevBtn).setOnClickListener(v -> jump(-1));
        findViewById(R.id.nextBtn).setOnClickListener(v -> jump(1));

        list.setOnItemClickListener((p, v, pos, id) -> {
            if (pos < 0 || pos >= rows.size()) return;
            Row r = rows.get(pos);
            if (r.type == T_ADD || r.type == T_DEL) commentDialog(r);
        });
        list.setOnItemLongClickListener((p, v, pos, id) -> {
            if (pos < 0 || pos >= rows.size()) return false;
            Row r = rows.get(pos);
            if (r.type == T_COMMENT && r.comment != null) {
                confirm("Hapus komentar", r.comment.text, "Hapus", () ->
                        task(() -> {
                            Api.deleteDiffComment(owner, repoName, r.comment.id);
                            return null;
                        }, x -> {
                            toast("Komentar dihapus");
                            load();
                        }));
                return true;
            }
            return false;
        });

        load();
    }

    private void load() {
        task(true, () -> {}, () -> {
            List<DiffComment> c = Api.diffComments(owner, repoName, base, head);
            CompareResult d2 = Api.compare(owner, repoName, base, head);
            return new Pair<>(c, d2);
        }, r -> {
            comments = r.first;
            data = r.second;
            build();
        });
    }

    private void build() {
        if (data == null) return;
        String shortBase = base.length() > 10 ? base.substring(0, 10) : base;
        String shortHead = head.length() > 10 ? head.substring(0, 10) : head;
        summary.setText(shortBase + " → " + shortHead
                + " · " + data.files.size() + " file · +" + totalAdd() + " −" + totalDel()
                + (data.truncated ? " (terpotong)" : ""));
        rows.clear();
        changePositions.clear();
        int changeIdx = 0;
        for (CompareFile f : data.files) {
            rows.add(new Row(T_FILE, f.path, statusLabel(f.status) + "  +" + f.additions + " −" + f.deletions, "", 0, -1));
            if (f.patch == null || f.patch.isEmpty()) {
                rows.add(new Row(T_HUNK, "(tanpa patch — file biner / terlalu besar)", "", f.path, 0, -1));
                continue;
            }
            int newLine = 0;
            int oldLine = 0;
            String[] lines = f.patch.split("\n");
            for (String ln : lines) {
                if (ln.startsWith("@@")) {
                    int[] pos = parseHunk(ln);
                    oldLine = pos[0];
                    newLine = pos[1];
                    rows.add(new Row(T_HUNK, ln, "", f.path, newLine, -1));
                    continue;
                }
                if (ln.startsWith("+++") || ln.startsWith("---")) continue;
                if (ln.startsWith("+")) {
                    int ci = changeIdx++;
                    rows.add(new Row(T_ADD, ln.substring(1), "+" + newLine, f.path, newLine, ci));
                    changePositions.add(rows.size() - 1);
                    newLine++;
                    attachComments(f.path, newLine - 1);
                } else if (ln.startsWith("-")) {
                    int ci = changeIdx++;
                    rows.add(new Row(T_DEL, ln.substring(1), "-" + oldLine, f.path, 0, ci));
                    changePositions.add(rows.size() - 1);
                    oldLine++;
                } else {
                    String text = ln.startsWith(" ") ? ln.substring(1) : ln;
                    rows.add(new Row(T_CTX, text, " " + newLine, f.path, newLine, -1));
                    newLine++;
                    oldLine++;
                    attachComments(f.path, newLine - 1);
                }
            }
        }
        navIndex = changePositions.isEmpty() ? -1 : 0;
        adapter.notifyDataSetChanged();
        findViewById(R.id.empty).setVisibility(data.files.isEmpty() ? View.VISIBLE : View.GONE);
    }

    /** Sisipkan baris komentar (kalau ada) setelah baris terakhir file itu di line itu. */
    private void attachComments(String path, int line) {
        for (DiffComment c : comments) {
            if (path.equals(c.path) && c.line == line) {
                Row cm = new Row(T_COMMENT, c.text, "@" + (c.ts > 0 ? Fmt.date(c.ts) : ""), c.path, c.line, -1);
                cm.comment = c;
                rows.add(cm);
            }
        }
    }

    /** Komentar harus nempel persis setelah baris yang dimaksud — cek posisi saat build. */
    private int[] parseHunk(String h) {
        // "@@ -12,3 +12,5 @@" -> [12, 12]
        try {
            int a = h.indexOf('-');
            int b = h.indexOf(',', a);
            int c = h.indexOf('+');
            int d2 = h.indexOf(',', c);
            int oldStart = Integer.parseInt(h.substring(a + 1, b > 0 ? b : h.indexOf(' ', a)).trim());
            int newStart = Integer.parseInt(h.substring(c + 1, d2 > 0 ? d2 : h.indexOf(' ', c)).trim());
            return new int[]{oldStart, newStart};
        } catch (Exception e) {
            return new int[]{0, 0};
        }
    }

    private int totalAdd() {
        int n = 0;
        for (CompareFile f : data.files) n += f.additions;
        return n;
    }

    private int totalDel() {
        int n = 0;
        for (CompareFile f : data.files) n += f.deletions;
        return n;
    }

    private static String statusLabel(String s) {
        switch (s) {
            case "added": return "baru";
            case "removed": return "dihapus";
            case "renamed": return "di-rename";
            default: return "diubah";
        }
    }

    private void jump(int dir) {
        if (changePositions.isEmpty()) return;
        navIndex = navIndex < 0 ? 0 : Math.max(0, Math.min(changePositions.size() - 1, navIndex + dir));
        list.setSelection(changePositions.get(navIndex));
        list.smoothScrollToPosition(changePositions.get(navIndex));
        toast("Perubahan " + (navIndex + 1) + "/" + changePositions.size());
    }

    /* ------------------------- komentar perubahan ------------------------- */

    private void commentDialog(Row lineRow) {
        StringBuilder existing = new StringBuilder();
        for (DiffComment c : comments) {
            if (lineRow.path.equals(c.path) && c.line == lineRow.line) {
                existing.append("• ").append(c.text).append('\n');
            }
        }
        android.widget.EditText et = new android.widget.EditText(this);
        et.setHint("Komentar untuk baris ini");
        et.setSingleLine(false);
        et.setMinLines(2);
        int pad = (int) (20 * getResources().getDisplayMetrics().density);
        android.widget.FrameLayout box = new android.widget.FrameLayout(this);
        box.setPadding(pad, pad / 2, pad, 0);
        box.addView(et);
        new androidx.appcompat.app.AlertDialog.Builder(this)
                .setTitle(lineRow.path + (lineRow.line > 0 ? ":" + lineRow.line : ""))
                .setMessage(existing.length() > 0
                        ? "Komentar tersimpan:\n" + existing + "\nTulis baru di bawah:"
                        : "Tulis komentar untuk perubahan ini (ketuk lama komentar untuk hapus):")
                .setView(box)
                .setPositiveButton("Simpan", (d2, w) -> {
                    String text = et.getText().toString().trim();
                    if (text.isEmpty()) return;
                    task(() -> {
                        Api.addDiffComment(owner, repoName, base, head, lineRow.path, lineRow.line, text);
                        return null;
                    }, x -> {
                        toast("Komentar tersimpan");
                        load();
                    });
                })
                .setNegativeButton("Batal", null)
                .show();
    }

    /* ------------------------------ adapter ------------------------------ */

    private class RowAdapter extends ArrayAdapter<Row> {
        RowAdapter() {
            super(DiffViewerActivity.this, 0, rows);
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
            if (r.type == T_FILE) {
                TextView t = (TextView) getLayoutInflater().inflate(R.layout.item_section, parent, false);
                t.setText(r.text + "  (" + r.sub + ")");
                return t;
            }
            View v = convertView != null && convertView.getId() == R.id.diffRow
                    ? convertView : getLayoutInflater().inflate(R.layout.item_diffline, parent, false);
            TextView tv = v.findViewById(R.id.lineText);
            TextView badge = v.findViewById(R.id.commentBadge);
            int color = R.color.ink;
            if (r.type == T_ADD) {
                color = 0xFF2E7D32;
                tv.setText("+" + (r.line > 0 ? r.line + ": " : "") + r.text);
            } else if (r.type == T_DEL) {
                color = 0xFFC62828;
                tv.setText("−" + r.sub.replace("-", "") + ": " + r.text);
            } else if (r.type == T_HUNK) {
                color = 0xFF546E7A;
                tv.setText(r.text);
                tv.setTypeface(null, Typeface.BOLD);
            } else if (r.type == T_COMMENT) {
                color = 0xFF6A1B9A;
                tv.setText("✎ " + r.text + "   (" + r.sub.replace("@", "") + ")");
                badge.setVisibility(View.VISIBLE);
            } else {
                tv.setText(" " + (r.line > 0 ? r.line + ": " : "") + r.text);
                color = R.color.ink_soft;
            }
            if (r.type != T_HUNK && r.type != T_COMMENT) tv.setTypeface(Typeface.MONOSPACE);
            // baris dipakai ulang (convertView) -> badge harus direset
            badge.setVisibility(r.type == T_COMMENT ? View.VISIBLE : View.GONE);
            tv.setTextColor(color);
            return v;
        }
    }

    /** Pair helper bawaan android.util.Pair sudah tersedia via import di file lain. */
    private static final class Pair<A, B> {
        final A first;
        final B second;

        Pair(A a, B b) {
            first = a;
            second = b;
        }
    }
}
