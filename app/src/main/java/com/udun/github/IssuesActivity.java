package com.udun.github;

import android.widget.LinearLayout;
import android.os.Bundle;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * GitHub Issue Manager (v1.35): buat/edit/tutup issue, assign ke pengguna,
 * label + milestone + deadline, filter status/label, lihat & tulis komentar.
 * GitHub ga bisa menghapus issue — "hapus" = tutup sebagai not planned.
 */
public class IssuesActivity extends ToolActivity {

    private String state = "open";
    private String labelFilter = "";
    private List<Issue> issues = new ArrayList<>();
    private LinearLayout listBox;

    @Override
    protected String title() {
        return "GITHUB ISSUE MANAGER";
    }

    @Override
    protected void build() {
        content.addView(buttonRow(
                button("BUAT ISSUE", true, this::createDialog),
                button("FILTER", false, this::filterMenu),
                button("LABEL/MS", false, this::labelMenu)));
        content.addView(section("DAFTAR ISSUE (ketuk = kelola)"));
        listBox = new LinearLayout(this);
        listBox.setOrientation(LinearLayout.VERTICAL);
        content.addView(listBox);
    }

    @Override
    protected void load() {
        task(() -> Api.issues(owner, repoName, state, labelFilter, null), r -> {
            issues = r;
            paint();
        });
    }

    private void paint() {
        runOnUiThread(() -> {
            listBox.removeAllViews();
            if (issues.isEmpty()) {
                showEmpty("Tidak ada issue " + (state.equals("all") ? "" : state) + ".\nTekan BUAT ISSUE buat mulai.");
                return;
            }
            showContent();
            for (Issue i : issues) {
                String sub = "#" + i.number + " · @" + i.user + " · " + Fmt.dateTime(i.updatedAt)
                        + (i.comments > 0 ? " · " + i.comments + " komentar" : "");
                if (!i.labels.isEmpty()) sub += "\nLabel: " + android.text.TextUtils.join(", ", i.labels);
                if (!i.milestone.isEmpty()) sub += "\nMilestone: " + i.milestone;
                if (!i.assignees.isEmpty()) sub += "\nAssign: " + android.text.TextUtils.join(", ", i.assignees);
                listBox.addView(row((i.state.equals("open") ? "[BUKA] " : "[TUTUP] ") + i.title, sub,
                        () -> itemMenu(i)));
            }
        });
    }

    private void filterMenu() {
        List<android.util.Pair<Integer, String>> entries = new ArrayList<>();
        entries.add(new android.util.Pair<>(R.drawable.ic_check, "Terbuka (open)"));
        entries.add(new android.util.Pair<>(R.drawable.ic_check, "Tertutup (closed)"));
        entries.add(new android.util.Pair<>(R.drawable.ic_check, "Semua"));
        entries.add(new android.util.Pair<>(R.drawable.ic_search, "Filter by label (tulis manual)"));
        entries.add(new android.util.Pair<>(R.drawable.ic_restore, "Reset filter label"));
        iconMenu("Filter issue", entries, w -> {
            if (w == 0) { state = "open"; load(); }
            else if (w == 1) { state = "closed"; load(); }
            else if (w == 2) { state = "all"; load(); }
            else if (w == 3) askText("Filter label", "nama label (satu)", "", null, l -> {
                labelFilter = l;
                load();
            });
            else { labelFilter = ""; load(); }
        }).show();
    }

    private void createDialog() {
        android.widget.EditText title = input("Judul issue", "", true);
        android.widget.EditText body = input("Deskripsi (opsional)", "", false);
        android.widget.EditText labels = input("Label, dipisah koma", "", true);
        android.widget.EditText assignees = input("Assign ke @user, dipisah koma", "", true);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.addView(title);
        box.addView(body);
        box.addView(labels);
        box.addView(assignees);
        new androidx.appcompat.app.AlertDialog.Builder(this)
                .setTitle("Issue baru")
                .setView(box)
                .setPositiveButton("Buat", (d, w) -> {
                    if (title.getText().toString().trim().isEmpty()) {
                        toast("Judul wajib diisi");
                        return;
                    }
                    task(() -> Api.issueCreate(owner, repoName,
                            title.getText().toString().trim(),
                            body.getText().toString().trim(),
                            split(labels.getText().toString()),
                            split(assignees.getText().toString())), r -> {
                        toast("Issue #" + r.number + " dibuat");
                        load();
                    });
                })
                .setNegativeButton("Batal", null)
                .show();
    }

    private List<String> split(String csv) {
        List<String> out = new ArrayList<>();
        for (String p : (csv == null ? "" : csv).split(",")) {
            String t = p.trim();
            if (!t.isEmpty()) out.add(t);
        }
        return out;
    }

    private void itemMenu(Issue i) {
        List<android.util.Pair<Integer, String>> acts = new ArrayList<>();
        acts.add(new android.util.Pair<>(R.drawable.ic_info, "Buka detail + komentar"));
        acts.add(new android.util.Pair<>(R.drawable.ic_edit, "Edit judul / isi"));
        acts.add(new android.util.Pair<>(R.drawable.ic_at, "Assign / unassign"));
        acts.add(new android.util.Pair<>(R.drawable.ic_check, i.state.equals("open") ? "Tandai label / milestone" : "Buka ulang"));
        if (i.state.equals("open")) {
            acts.add(new android.util.Pair<>(R.drawable.ic_check, "Tutup sebagai selesai"));
            acts.add(new android.util.Pair<>(R.drawable.ic_trash, "Hapus (tutup: not planned)"));
        }
        iconMenu("#" + i.number + " " + i.title, acts, w -> {
            int idx = 0;
            if (w == idx++) detail(i);
            else if (w == idx++) editDialog(i);
            else if (w == idx++) assignDialog(i);
            else if (w == idx++) labelDialog(i);
            else if (w == idx++) task(() -> Api.issueEdit(owner, repoName, i.number,
                    new JSONObject().put("state", "closed").put("reason", "completed")), r -> {
                toast("Issue #" + i.number + " ditutup");
                load();
            });
            else if (w == idx) confirm("Hapus issue?", "GitHub ga bisa menghapus issue.\n#" + i.number
                    + " akan ditutup sebagai \"not planned\".", "Tutup",
                    () -> task(() -> Api.issueEdit(owner, repoName, i.number,
                            new JSONObject().put("state", "closed").put("reason", "not_planned")), r -> {
                        toast("Issue #" + i.number + " ditutup (not planned)");
                        load();
                    }));
        }).show();
    }

    private void detail(Issue i) {
        task(() -> Api.issueDetail(owner, repoName, i.number), res -> {
            Issue full = res.first;
            List<IssueComment> comments = res.second;
            StringBuilder sb = new StringBuilder();
            sb.append("#").append(full.number).append(" ").append(full.title).append('\n')
                    .append("Status: ").append(full.state)
                    .append(full.reason.isEmpty() ? "" : " (" + full.reason + ")")
                    .append(" · @").append(full.user).append('\n');
            if (!full.body.isEmpty()) sb.append('\n').append(full.body).append('\n');
            sb.append("\n== KOMENTAR (").append(comments.size()).append(") ==\n");
            for (IssueComment c : comments) {
                sb.append("\n@").append(c.user).append(" · ").append(Fmt.dateTime(c.createdAt)).append('\n')
                        .append(c.body).append('\n');
            }
            new androidx.appcompat.app.AlertDialog.Builder(this)
                    .setTitle("Detail issue")
                    .setMessage(sb.toString())
                    .setPositiveButton("Komentar", (d, w) -> askText("Tulis komentar", "isi komentar", "", null, t -> {
                        if (t.isEmpty()) return;
                        task(() -> {
                            Api.issueComment(owner, repoName, full.number, t);
                            return null;
                        }, r -> {
                            toast("Komentar terkirim");
                            load();
                        });
                    }))
                    .setNeutralButton("Tutup", null)
                    .show();
        });
    }

    private void editDialog(Issue i) {
        android.widget.EditText title = input("Judul", i.title, true);
        android.widget.EditText body = input("Deskripsi", i.body, false);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.addView(title);
        box.addView(body);
        new androidx.appcompat.app.AlertDialog.Builder(this)
                .setTitle("Edit #" + i.number)
                .setView(box)
                .setPositiveButton("Simpan", (d, w) -> {
                    try {
                        JSONObject patch = new JSONObject()
                                .put("title", title.getText().toString().trim())
                                .put("body", body.getText().toString());
                        task(() -> Api.issueEdit(owner, repoName, i.number, patch), r -> {
                            toast("Issue diperbarui");
                            load();
                        });
                    } catch (Exception e) {
                        toast("Ga bisa menyimpan");
                    }
                })
                .setNegativeButton("Batal", null)
                .show();
    }

    private void assignDialog(Issue i) {
        android.widget.EditText who = input("Username GitHub", "", true);
        new androidx.appcompat.app.AlertDialog.Builder(this)
                .setTitle("Assign / unassign #" + i.number)
                .setMessage("Assign saat ini: " + (i.assignees.isEmpty() ? "-" : android.text.TextUtils.join(", ", i.assignees)))
                .setView(who)
                .setPositiveButton("Assign", (d, w) -> {
                    List<String> who2 = split(who.getText().toString());
                    if (who2.isEmpty()) {
                        toast("Username kosong");
                        return;
                    }
                    task(() -> Api.issueAssign(owner, repoName, i.number, who2, false), r -> {
                        toast("Assignee ditambahkan");
                        load();
                    });
                })
                .setNeutralButton("Unassign", (d, w) -> {
                    List<String> who3 = split(who.getText().toString());
                    if (who3.isEmpty()) {
                        toast("Username kosong");
                        return;
                    }
                    task(() -> Api.issueAssign(owner, repoName, i.number, who3, true), r -> {
                        toast("Assignee dilepas");
                        load();
                    });
                })
                .setNegativeButton("Batal", null)
                .show();
    }

    private void labelDialog(Issue i) {
        android.widget.EditText lb = input("Label (koma)", android.text.TextUtils.join(",", i.labels), true);
        android.widget.EditText ms = input("Milestone (nomor, kosong = hapus)", i.milestone, true);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.addView(section("LABEL"));
        box.addView(lb);
        box.addView(section("MILESTONE"));
        box.addView(ms);
        new androidx.appcompat.app.AlertDialog.Builder(this)
                .setTitle("Label & milestone #" + i.number)
                .setView(box)
                .setPositiveButton("Simpan", (d, w) -> task(() -> {
                    try {
                        JSONObject patch = new JSONObject();
                        JSONArray la = new JSONArray();
                        for (String l : split(lb.getText().toString())) la.put(l);
                        patch.put("labels", la);
                        String m = ms.getText().toString().trim();
                        patch.put("milestone", m.isEmpty() ? JSONObject.NULL : Integer.parseInt(m));
                        return Api.issueEdit(owner, repoName, i.number, patch);
                    } catch (NumberFormatException e) {
                        throw new ApiException(400, "bad_input", "Milestone harus nomor");
                    }
                }, r -> {
                    toast("Label/milestone tersimpan");
                    load();
                }))
                .setNeutralButton("Buat milestone…", (d, w) -> milestoneDialog())
                .setNegativeButton("Batal", null)
                .show();
    }

    private void milestoneDialog() {
        android.widget.EditText title = input("Judul milestone", "", true);
        android.widget.EditText days = input("Deadline (hari dari sekarang, kosong = tanpa)", "", true);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.addView(title);
        box.addView(days);
        new androidx.appcompat.app.AlertDialog.Builder(this)
                .setTitle("Milestone baru (+deadline)")
                .setView(box)
                .setPositiveButton("Buat", (d, w) -> {
                    long deadline = 0;
                    String dv = days.getText().toString().trim();
                    if (!dv.isEmpty()) {
                        try {
                            deadline = System.currentTimeMillis() + Long.parseLong(dv) * 24L * 3600 * 1000;
                        } catch (NumberFormatException e) {
                            toast("Hari harus angka — deadline dilewati");
                        }
                    }
                    final long dl = deadline;
                    task(() -> {
                        Api.milestoneCreate(owner, repoName, title.getText().toString().trim(), dl);
                        return null;
                    }, r -> toast("Milestone dibuat"));
                })
                .setNegativeButton("Batal", null)
                .show();
    }

    private void labelMenu() {
        task(() -> Api.labels(owner, repoName), labels -> runOnUiThread(() -> {
            StringBuilder sb = new StringBuilder("Label di repo ini:\n\n");
            for (Label l : labels) sb.append("• ").append(l.name).append(l.description.isEmpty() ? "" : " — " + l.description).append('\n');
            new androidx.appcompat.app.AlertDialog.Builder(this)
                    .setTitle("Label")
                    .setMessage(sb.toString())
                    .setPositiveButton("Buat label", (d, w) -> {
                        android.widget.EditText name = input("Nama label", "", true);
                        android.widget.EditText color = input("Warna hex (tanpa #, contoh: e5383b)", "666666", true);
                        LinearLayout box = new LinearLayout(this);
                        box.setOrientation(LinearLayout.VERTICAL);
                        box.addView(name);
                        box.addView(color);
                        new androidx.appcompat.app.AlertDialog.Builder(this)
                                .setTitle("Label baru")
                                .setView(box)
                                .setPositiveButton("Buat", (dd, ww) -> task(() -> {
                                    Api.labelCreate(owner, repoName, name.getText().toString().trim(),
                                            color.getText().toString().trim());
                                    return null;
                                }, r -> toast("Label dibuat")))
                                .setNegativeButton("Batal", null)
                                .show();
                    })
                    .setNeutralButton("Daftar milestone", (d, w) -> task(() -> Api.milestones(owner, repoName), ms -> runOnUiThread(() -> {
                        StringBuilder sb2 = new StringBuilder();
                        if (ms.isEmpty()) sb2.append("Belum ada milestone.");
                        for (Milestone m : ms) {
                            sb2.append("• #").append(m.number).append(" ").append(m.title)
                                    .append(" (").append(m.openIssues).append(" buka / ").append(m.closedIssues).append(" tutup)");
                            if (m.dueOn > 0) sb2.append(" deadline ").append(Fmt.date(m.dueOn));
                            sb2.append('\n');
                        }
                        showTextDialog("Milestone", sb2.toString());
                    })))
                    .setNegativeButton("Tutup", null)
                    .show();
        }));
    }
}
