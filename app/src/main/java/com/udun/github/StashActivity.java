package com.udun.github;

import android.widget.LinearLayout;
import android.os.Bundle;

import java.util.ArrayList;
import java.util.List;

/**
 * Git Stash Manager (v1.35): simpan perubahan sementara (snapshot file repo ke
 * server, tanpa push), lihat daftar, lihat isi, apply = commit balik, hapus.
 */
public class StashActivity extends ToolActivity {

    private List<StashItem> items = new ArrayList<>();
    private LinearLayout listBox;

    @Override
    protected String title() {
        return "GIT STASH MANAGER";
    }

    @Override
    protected void build() {
        content.addView(buttonRow(
                button("STASH SEKARANG", true, this::saveDialog),
                button("SEMUA AKUN", false, () -> load())));
        content.addView(section("STASH MILIK AKUN INI"));
        listBox = new LinearLayout(this);
        listBox.setOrientation(LinearLayout.VERTICAL);
        content.addView(listBox);
        content.addView(text("Stash = snapshot isi file di server (token TIDAK ikut disimpan).\nApply = file stash di-commit balik ke repo.", false, 11, R.color.ink_soft));
    }

    @Override
    protected void load() {
        task(() -> Api.stashes(owner == null ? "" : owner + "/" + repoName), r -> {
            items = r;
            paint();
        });
    }

    private void paint() {
        runOnUiThread(() -> {
            listBox.removeAllViews();
            if (items.isEmpty()) {
                showEmpty("Belum ada stash.\nTekan STASH SEKARANG buat menyimpan kondisi file repo saat ini.");
                return;
            }
            showContent();
            for (StashItem s : items) {
                String sub = s.repo + " · " + s.branch + " · " + s.files + " file · "
                        + Fmt.size(s.bytes) + " · " + Fmt.dateTime(s.ts)
                        + (s.applied ? "\nSUDAH DI-APPLY" : "");
                listBox.addView(row((s.applied ? "[done] " : "") + s.message, sub, () -> itemMenu(s)));
            }
        });
    }

    private void saveDialog() {
        android.widget.EditText msg = input("Pesan stash", "", true);
        android.widget.EditText paths = input("Path (koma; kosong = SEMUA file kecil)", "", true);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.addView(msg);
        box.addView(paths);
        new androidx.appcompat.app.AlertDialog.Builder(this)
                .setTitle("Simpan stash")
                .setView(box)
                .setPositiveButton("Simpan", (d, w) -> {
                    List<String> ps = new ArrayList<>();
                    for (String p : paths.getText().toString().split(",")) {
                        String t = p.trim();
                        if (!t.isEmpty()) ps.add(t);
                    }
                    task(() -> Api.stashSave(owner, repoName, msg.getText().toString().trim(), ps), r ->
                            runJob(r, "Stash " + repoName, j -> {
                                if (j.status.equals("error")) showTextDialog("Gagal", j.error);
                                else toast(j.message.isEmpty() ? "Stash tersimpan" : j.message);
                                load();
                            }));
                })
                .setNegativeButton("Batal", null)
                .show();
    }

    private void itemMenu(StashItem s) {
        List<android.util.Pair<Integer, String>> acts = new ArrayList<>();
        acts.add(new android.util.Pair<>(R.drawable.ic_info, "Lihat daftar file dalam stash"));
        acts.add(new android.util.Pair<>(R.drawable.ic_restore, "Apply ke repo ini (1 commit)"));
        acts.add(new android.util.Pair<>(R.drawable.ic_trash, "Hapus stash"));
        iconMenu(s.message, acts, w -> {
            if (w == 0) {
                task(() -> Api.stashPaths(s.id), paths -> runOnUiThread(() ->
                        showTextDialog("Isi stash #" + s.id,
                                paths.isEmpty() ? "(kosong)" : android.text.TextUtils.join("\n", paths))));
            } else if (w == 1) {
                confirm("Apply stash?", s.files + " file dari stash \"" + s.message
                        + "\" di-commit ke \"" + repoName + "\".", "Apply",
                        () -> task(() -> Api.stashApply(owner, repoName, s.id, null), r ->
                                runJob(r, "Apply stash", j -> {
                                    if (j.status.equals("error")) showTextDialog("Gagal", j.error);
                                    else toast(j.message.isEmpty() ? "Applied" : j.message);
                                    load();
                                })));
            } else if (w == 2) {
                confirm("Hapus stash?", "Stash \"" + s.message + "\" dihapus permanen dari server.", "Hapus",
                        () -> task(() -> {
                            Api.stashDelete(s.id);
                            return null;
                        }, r -> {
                            toast("Stash dihapus");
                            load();
                        }));
            }
        }).show();
    }
}
