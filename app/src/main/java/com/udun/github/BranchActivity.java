package com.udun.github;

import android.widget.LinearLayout;
import android.os.Bundle;

import java.util.ArrayList;
import java.util.List;

/**
 * Branch Manager Pro (v1.35): kelola branch dari HP — buat, rename, hapus,
 * banding dua branch, merge, dan rebase (squash). GitHub REST ga punya rebase
 * asli: hasil akhir sama, tapi histori head jadi 1 commit di atas base.
 */
public class BranchActivity extends ToolActivity {

    private BranchList bl;
    private LinearLayout listBox;

    @Override
    protected String title() {
        return "BRANCH MANAGER PRO";
    }

    @Override
    protected void build() {
        content.addView(buttonRow(
                button("BRANCH BARU", true, this::create),
                button("MERGE", false, this::mergeMenu),
                button("REBASE", false, this::rebaseMenu)));
        content.addView(buttonRow(button("BANDING 2 BRANCH", false, this::compareMenu)));
        content.addView(section("DAFTAR BRANCH (ketuk = kelola)"));
        listBox = new LinearLayout(this);
        listBox.setOrientation(LinearLayout.VERTICAL);
        content.addView(listBox);
    }

    @Override
    protected void load() {
        task(() -> Api.branches(owner, repoName), r -> {
            bl = r;
            paint();
        });
    }

    private void paint() {
        runOnUiThread(() -> {
            listBox.removeAllViews();
            if (bl == null || bl.branches.isEmpty()) {
                showEmpty("Belum ada branch (repo kosong?)");
                return;
            }
            showContent();
            for (BranchInfo b : bl.branches) {
                String tag = b.isDefault ? "DEFAULT · " : "";
                if (b.isProtected) tag += "terproteksi · ";
                listBox.addView(row(b.name, tag + "commit " + b.sha, () -> itemMenu(b)));
            }
        });
    }

    private void itemMenu(BranchInfo b) {
        List<android.util.Pair<Integer, String>> acts = new ArrayList<>();
        acts.add(new android.util.Pair<>(R.drawable.ic_add, "Buat branch baru dari \"" + b.name + "\""));
        acts.add(new android.util.Pair<>(R.drawable.ic_edit, "Rename branch"));
        if (!b.isDefault) {
            acts.add(new android.util.Pair<>(R.drawable.ic_merge, "Merge \"" + b.name + "\" ke default (" + bl.defaultBranch + ")"));
            acts.add(new android.util.Pair<>(R.drawable.ic_move, "Rebase (squash) ke default"));
            acts.add(new android.util.Pair<>(R.drawable.ic_trash, "Hapus branch"));
        }
        iconMenu("Branch " + b.name, acts, w -> {
            int i = 0;
            if (w == i++) askText("Branch baru", "nama branch", "", null, n -> {
                if (n.isEmpty()) return;
                task(() -> {
                    Api.branchCreate(owner, repoName, n, b.name);
                    return null;
                }, r -> {
                    toast("Branch \"" + n + "\" dibuat dari " + b.name);
                    load();
                });
            });
            else if (w == i++) askText("Rename " + b.name, "nama baru", b.name, null, n -> {
                if (n.isEmpty() || n.equals(b.name)) return;
                task(() -> {
                    Api.branchRename(owner, repoName, b.name, n);
                    return null;
                }, r -> {
                    toast("Branch di-rename jadi " + n);
                    load();
                });
            });
            else if (w == i++) doMerge(b.name, bl.defaultBranch);
            else if (w == i++) doRebase(b.name, bl.defaultBranch);
            else if (w == i) confirm("Hapus branch?", "Branch \"" + b.name + "\" dan commit-nya yang belum di-merge bisa hilang.", "Hapus",
                    () -> task(() -> {
                        Api.branchDelete(owner, repoName, b.name);
                        return null;
                    }, r -> {
                        toast("Branch dihapus");
                        load();
                    }));
        }).show();
    }

    private void create() {
        askText("Branch baru", "nama branch", "", null, n -> {
            if (n.isEmpty()) return;
            String from = bl == null ? "" : bl.defaultBranch;
            task(() -> {
                Api.branchCreate(owner, repoName, n, from);
                return null;
            }, r -> {
                toast("Branch \"" + n + "\" dibuat dari " + from);
                load();
            });
        });
    }

    private void mergeMenu() {
        askText("Merge: branch ASAL", "contoh: feature-x", "", null, head ->
                askText("Merge: branch TUJUAN", "default: " + (bl == null ? "main" : bl.defaultBranch),
                        bl == null ? "main" : bl.defaultBranch, null, base -> doMerge(head, base)));
    }

    private void doMerge(String head, String base) {
        if (head == null || head.isEmpty() || base == null || base.isEmpty()) return;
        task(() -> Api.branchMerge(owner, repoName, base, head, null), msg -> {
            showTextDialog("Merge", msg);
            load();
        });
    }

    private void rebaseMenu() {
        askText("Rebase (squash): branch", "contoh: feature-x", "", null, head ->
                askText("Rebase ke ATAS branch", "default: " + (bl == null ? "main" : bl.defaultBranch),
                        bl == null ? "main" : bl.defaultBranch, null, base -> doRebase(head, base)));
    }

    private void doRebase(String head, String base) {
        if (head == null || head.isEmpty() || base == null || base.isEmpty()) return;
        confirm("Rebase (squash)?", "Semua isi \"" + head + "\" jadi SATU commit di atas \"" + base
                + "\". SHA lama tetap bisa diakses dari jawaban proses ini.", "Rebase",
                () -> task(() -> Api.branchRebase(owner, repoName, base, head, null), msg -> {
                    showTextDialog("Rebase selesai", msg);
                    load();
                }));
    }

    private void compareMenu() {
        askText("Banding: branch BASE", "contoh: main", bl == null ? "main" : bl.defaultBranch, null, base ->
                askText("Banding: branch HEAD", "contoh: feature-x", "", null, head -> {
                    if (head.isEmpty()) return;
                    task(() -> Api.branchCompare(owner, repoName, base, head), r -> {
                        StringBuilder sb = new StringBuilder();
                        sb.append(base).append(" ... ").append(head).append('\n')
                                .append("Ahead: ").append(r.ahead).append(" commit · Behind: ").append(r.behind)
                                .append(" commit\nStatus: ").append(r.status).append('\n');
                        sb.append("\n== COMMIT ==\n");
                        if (r.commits.isEmpty()) sb.append("(ga ada)\n");
                        for (CmpCommit c : r.commits) sb.append(c.sha).append(" ").append(c.msg)
                                .append(c.user.isEmpty() ? "" : " @" + c.user).append('\n');
                        sb.append("\n== FILE BERUBAH ==\n");
                        if (r.files.isEmpty()) sb.append("(ga ada)\n");
                        for (CmpFile f : r.files) sb.append(f.status).append(" ").append(f.path)
                                .append(" (+").append(f.additions).append(" -").append(f.deletions).append(")\n");
                        showTextDialog("Perbandingan branch", sb.toString());
                    });
                }));
    }
}
