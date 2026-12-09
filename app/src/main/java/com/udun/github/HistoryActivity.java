package com.udun.github;

import android.content.Intent;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.ListView;
import android.widget.TextView;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;

import java.util.ArrayList;

/**
 * Riwayat aktivitas (nama file lengkap, repo, tanggal + jam) sekaligus tempat backup.
 * Item ber-label BACKUP masih punya isi lamanya di server -> bisa dipulihkan ke repo atau diunduh.
 * Intent extra "repo" (opsional, "owner/nama") = tampilkan satu repo saja.
 */
public class HistoryActivity extends BaseActivity {

    private static final int RC_SAVE = 211;

    private final ArrayList<HistoryItem> items = new ArrayList<>();
    private HistoryAdapter adapter;
    private ListView list;
    private EditText search;
    private Button backupBtn;
    private Button moreBtn;
    private FrameLayout footer;
    private View emptyView;

    private String repo = "";
    private String query = "";
    private boolean backupOnly = false;
    private boolean hasMore = false;
    private int gen = 0; // naik tiap muat ulang, supaya hasil request lama diabaikan
    private HistoryItem pendingSave = null;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (!Api.loggedIn()) {
            goLogin();
            return;
        }
        setContentView(R.layout.activity_history);
        repo = getIntent() == null ? "" : orEmpty(getIntent().getStringExtra("repo"));

        list = findViewById(R.id.list);
        search = findViewById(R.id.searchInput);
        backupBtn = findViewById(R.id.backupOnlyBtn);
        // emptyView bawaan ListView tidak jalan kalau ada footer, jadi diatur manual di load().
        emptyView = findViewById(R.id.empty);
        emptyView.setVisibility(View.GONE);
        ((TextView) findViewById(R.id.scopeLabel)).setText(repo.isEmpty() ? "Semua repo" : repo);

        // Tombol "muat lagi" di ujung daftar.
        moreBtn = new Button(this);
        moreBtn.setText("MUAT LAGI");
        moreBtn.setBackgroundResource(R.drawable.bg_btn_paper);
        moreBtn.setTextColor(getColor(R.color.ink));
        moreBtn.setTypeface(Typeface.create("sans-serif-black", Typeface.NORMAL));
        moreBtn.setOnClickListener(v -> load(true));
        footer = new FrameLayout(this);
        int dp16 = dp(16);
        int dp8 = dp(8);
        int dp11 = dp(11);
        footer.setPadding(dp16, dp8, dp11, dp8);
        footer.addView(moreBtn);
        footer.setVisibility(View.GONE);
        list.addFooterView(footer, null, false);
        adapter = new HistoryAdapter();
        list.setAdapter(adapter);

        list.setOnItemClickListener((parent, view, pos, id) -> {
            if (pos >= 0 && pos < items.size()) open(items.get(pos));
        });
        findViewById(R.id.backBtn).setOnClickListener(v -> finish());
        findViewById(R.id.clearBtn).setOnClickListener(v -> clearHistoryFlow(repo, () -> load(false)));
        list.setOnItemLongClickListener((parent, view, pos, id) -> {
            if (pos < 0 || pos >= items.size()) return false;
            deleteItem(items.get(pos));
            return true;
        });

        backupBtn.setAlpha(0.5f);
        backupBtn.setOnClickListener(v -> {
            backupOnly = !backupOnly;
            backupBtn.setAlpha(backupOnly ? 1f : 0.5f);
            load(false);
        });
        search.setOnEditorActionListener((v, action, ev) -> {
            if (action == EditorInfo.IME_ACTION_SEARCH || (ev != null && ev.getKeyCode() == KeyEvent.KEYCODE_ENTER)) {
                query = search.getText().toString().trim();
                load(false);
                return true;
            }
            return false;
        });
        load(false);
    }

    private static String orEmpty(String s) {
        return s == null ? "" : s;
    }

    private void load(boolean more) {
        final int my = more ? gen : ++gen;
        long before = 0L;
        if (more && !items.isEmpty()) before = items.get(items.size() - 1).id;
        final long fBefore = before;
        final boolean fMore = more;
        task(() -> Api.history(repo, query, backupOnly, fBefore), page -> {
            if (my != gen) return;
            if (!fMore) items.clear();
            items.addAll(page.items);
            hasMore = page.hasMore;
            footer.setVisibility(hasMore ? View.VISIBLE : View.GONE);
            emptyView.setVisibility(items.isEmpty() ? View.VISIBLE : View.GONE);
            adapter.notifyDataSetChanged();
        });
    }

    /* --------------------------- tampilan baris --------------------------- */

    private String actionLabel(String a) {
        switch (a) {
            case "add": return "DITAMBAH";
            case "update": return "DIUBAH / DITIMPA";
            case "delete": return "DIHAPUS";
            case "move": return "DIPINDAH";
            case "mkdir": return "FOLDER BARU";
            case "restore": return "DIPULIHKAN";
            default: return a.toUpperCase(java.util.Locale.ROOT);
        }
    }

    private int actionIcon(String a) {
        switch (a) {
            case "add": return R.drawable.ic_add;
            case "update": return R.drawable.ic_edit;
            case "delete": return R.drawable.ic_trash;
            case "move": return R.drawable.ic_move;
            case "mkdir": return R.drawable.ic_folder_add;
            case "restore": return R.drawable.ic_restore;
            default: return R.drawable.ic_file;
        }
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density);
    }

    private class HistoryAdapter extends ArrayAdapter<HistoryItem> {
        HistoryAdapter() {
            super(HistoryActivity.this, 0, items);
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            View v = convertView != null ? convertView
                    : getLayoutInflater().inflate(R.layout.item_history, parent, false);
            HistoryItem h = items.get(position);
            ImageView icon = v.findViewById(R.id.icon);
            icon.setImageResource(actionIcon(h.action));
            icon.setColorFilter(getColor(R.color.ink));
            ((TextView) v.findViewById(R.id.action)).setText(actionLabel(h.action));
            ((TextView) v.findViewById(R.id.name)).setText(
                    "move".equals(h.action) && !h.from.isEmpty() ? h.from + " → " + h.path : h.path);
            ((TextView) v.findViewById(R.id.sub)).setText(
                    h.size > 0 ? h.repo + " · " + Fmt.size(h.size) : h.repo);
            ((TextView) v.findViewById(R.id.time)).setText(Fmt.dateTime(h.t));
            TextView chip = v.findViewById(R.id.chip);
            if (h.backup) {
                chip.setText("BACKUP");
                chip.setBackgroundResource(R.drawable.bg_chip_ink);
                chip.setTextColor(getColor(R.color.white));
                chip.setVisibility(View.VISIBLE);
            } else if ("expired".equals(h.gone) || "quota".equals(h.gone) || "cleared".equals(h.gone)) {
                chip.setText("BACKUP HABIS");
                chip.setBackgroundResource(R.drawable.bg_chip_line);
                chip.setTextColor(getColor(R.color.ink_soft));
                chip.setVisibility(View.VISIBLE);
            } else {
                chip.setVisibility(View.GONE);
            }
            chip.setPadding(dp(8), dp(3), dp(8), dp(3));
            return v;
        }
    }

    /* ----------------------------- aksi item ------------------------------ */

    private String detail(HistoryItem h) {
        StringBuilder sb = new StringBuilder();
        sb.append("File: ").append(h.path).append('\n');
        if (!h.from.isEmpty()) sb.append("Asal: ").append(h.from).append('\n');
        sb.append("Repo: ").append(h.repo).append('\n');
        sb.append("Aksi: ").append(actionLabel(h.action)).append('\n');
        sb.append("Tanggal: ").append(Fmt.date(h.t)).append('\n');
        sb.append("Jam: ").append(Fmt.time(h.t));
        if (h.size > 0) sb.append("\nUkuran: ").append(Fmt.size(h.size));
        if (!h.commit.isEmpty()) sb.append("\nCommit: ").append(take7(h.commit));
        sb.append("\n\n").append(backupNote(h));
        return sb.toString();
    }

    private static String take7(String s) {
        return s.length() <= 7 ? s : s.substring(0, 7);
    }

    private String backupNote(HistoryItem h) {
        if (h.backup) return "Backup isi lama tersimpan (" + Fmt.size(h.bsize) + ").";
        if ("expired".equals(h.gone)) return "Backup sudah dihapus otomatis karena melewati masa simpan.";
        if ("quota".equals(h.gone)) return "Backup dibuang karena kuota penyimpanan penuh.";
        if ("cleared".equals(h.gone)) return "Backup sudah kamu bersihkan.";
        if ("toobig".equals(h.gone)) return "File terlalu besar untuk di-backup.";
        if ("add".equals(h.action) || "mkdir".equals(h.action)) {
            return "Tidak ada isi lama yang perlu di-backup.";
        }
        return "Tidak ada backup untuk entri ini.";
    }

    private void open(HistoryItem h) {
        Runnable showDetail = () ->
                new AlertDialog.Builder(this).setTitle("Detail").setMessage(detail(h))
                        .setPositiveButton("OK", null).show();
        String name = h.path.substring(h.path.lastIndexOf('/') + 1);
        if (!h.backup) {
            iconMenu(name, java.util.Arrays.asList(
                            new android.util.Pair<>(R.drawable.ic_info, "Detail"),
                            new android.util.Pair<>(R.drawable.ic_trash, "Hapus dari riwayat")),
                    w -> {
                        if (w == 0) showDetail.run();
                        else deleteItem(h);
                    }).show();
            return;
        }
        iconMenu(name, java.util.Arrays.asList(
                        new android.util.Pair<>(R.drawable.ic_restore, "Pulihkan ke repo"),
                        new android.util.Pair<>(R.drawable.ic_download, "Unduh file backup"),
                        new android.util.Pair<>(R.drawable.ic_info, "Detail"),
                        new android.util.Pair<>(R.drawable.ic_trash, "Hapus dari riwayat")),
                w -> {
                    if (w == 0) restore(h);
                    else if (w == 1) pickSaveLocation(h);
                    else if (w == 2) showDetail.run();
                    else deleteItem(h);
                }).show();
    }

    /** Hapus satu catatan (dan backup-nya, kalau ada) dari riwayat. File di GitHub tidak berubah. */
    private void deleteItem(final HistoryItem h) {
        String msg = "Hapus catatan ini dari riwayat?\n\n" + h.path + "\n" + Fmt.dateTime(h.t) +
                (h.backup ? "\n\nBackup isi lamanya ikut dihapus dan tidak bisa dipulihkan lagi." : "");
        confirm("Hapus dari riwayat", msg, "Hapus", () ->
                task(() -> {
                    Api.deleteHistoryItem(h.id);
                    return null;
                }, x -> {
                    items.remove(h);
                    emptyView.setVisibility(items.isEmpty() && !hasMore ? View.VISIBLE : View.GONE);
                    adapter.notifyDataSetChanged();
                    toast("Dihapus dari riwayat");
                }));
    }

    private void restore(final HistoryItem h) {
        String msg = "Kembalikan " + h.path + " di " + h.repo + " ke isi backup " + Fmt.dateTime(h.t) + "?\n\n" +
                "Kalau file itu sekarang ada di repo, isinya ditimpa. Isi yang sekarang di-backup dulu, jadi bisa dibatalkan lewat Riwayat.";
        confirm("Pulihkan file", msg, "Pulihkan", () ->
                task(() -> {
                    Api.restoreBackup(h.id, false);
                    return null;
                }, x -> {
                    toast("Dipulihkan: " + h.path.substring(h.path.lastIndexOf('/') + 1));
                    load(false);
                }));
    }

    private void pickSaveLocation(HistoryItem h) {
        pendingSave = h;
        Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("application/octet-stream");
        i.putExtra(Intent.EXTRA_TITLE, h.path.substring(h.path.lastIndexOf('/') + 1));
        startActivityForResult(i, RC_SAVE);
    }

    private void saveTo(Uri uri) {
        final HistoryItem h = pendingSave;
        if (h == null) return;
        pendingSave = null;
        task(() -> {
            java.io.OutputStream out = getContentResolver().openOutputStream(uri);
            if (out == null) throw new Exception("Ga bisa nulis ke lokasi itu");
            try (java.io.OutputStream o = out) {
                Api.downloadBackup(h.id, o);
            }
            return null;
        }, x -> toast("Tersimpan"));
    }

    @SuppressWarnings("deprecation")
    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == RC_SAVE && resultCode == RESULT_OK && data != null && data.getData() != null) {
            saveTo(data.getData());
        }
    }
}
