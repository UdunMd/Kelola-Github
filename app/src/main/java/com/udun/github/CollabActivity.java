package com.udun.github;

import android.widget.LinearLayout;
import android.os.Bundle;

import java.util.ArrayList;
import java.util.List;

/**
 * Repository Collaboration (v1.35): berbagi repo dengan tim (tambah/hapus
 * collaborator), aktivitas anggota, riwayat perubahan, dan diskusi per project.
 */
public class CollabActivity extends ToolActivity {

    private LinearLayout listBox;

    @Override
    protected String title() {
        return "REPO COLLABORATION";
    }

    @Override
    protected void build() {
        content.addView(buttonRow(
                button("ANGGOTA", true, this::membersDialog),
                button("AKTIVITAS", false, this::activityDialog),
                button("RIWAYAT", false, this::historyDialog)));
        content.addView(section("DISKUSI PROJECT (dibagi antar pengguna server ini)"));
        listBox = new LinearLayout(this);
        listBox.setOrientation(LinearLayout.VERTICAL);
        content.addView(listBox);
        android.widget.EditText msg = input("Tulis pesan diskusi...", "", false);
        content.addView(msg);
        content.addView(buttonRow(button("KIRIM DISKUSI", true, () -> {
            String t = msg.getText().toString().trim();
            if (t.isEmpty()) {
                toast("Pesan kosong");
                return;
            }
            msg.setText("");
            task(() -> {
                Api.discussSend(owner, repoName, t);
                return null;
            }, r -> load());
        })));
    }

    @Override
    protected void load() {
        task(() -> Api.discuss(owner, repoName, 50), r -> runOnUiThread(() -> {
            listBox.removeAllViews();
            if (r.isEmpty()) {
                listBox.addView(text("Belum ada diskusi. Pesan pertama dari tim kamu muncul di sini.", false, 12, R.color.ink_soft));
                return;
            }
            for (DiscussMsg m : r) {
                listBox.addView(row(m.name + " (@'" + m.user + "')", m.text + "\n" + Fmt.dateTime(m.ts), null));
            }
        }));
    }

    private void membersDialog() {
        task(() -> Api.collabMembers(owner, repoName), members -> runOnUiThread(() -> {
            if (members.isEmpty()) {
                toast("Belum ada collaborator / tidak ada akses");
                return;
            }
            List<android.util.Pair<Integer, String>> entries = new ArrayList<>();
            for (CollabMember m : members) entries.add(new android.util.Pair<>(R.drawable.ic_at, "@" + m.login + " (" + m.role + ")"));
            entries.add(new android.util.Pair<>(R.drawable.ic_add, "+ Tambah collaborator"));
            iconMenu("Anggota repo (" + members.size() + ")", entries, w -> {
                if (w < members.size()) {
                    CollabMember m = members.get(w);
                    confirm("Hapus collaborator?", "@" + m.login + " dilepas dari repo ini.", "Lepas",
                            () -> task(() -> {
                                Api.collabRemove(owner, repoName, m.login);
                                return null;
                            }, r -> {
                                toast("@" + m.login + " dilepas");
                                membersDialog();
                            }));
                } else {
                    askText("Tambah collaborator", "username GitHub", "", null, login -> {
                        if (login.isEmpty()) return;
                        List<String> perms = new ArrayList<>();
                        perms.add("push (bisa push)");
                        perms.add("pull (read-only)");
                        perms.add("admin (semua)");
                        iconMenu("Izin untuk @" + login.replaceFirst("^@", ""), toPairs(perms), w2 -> {
                            String perm = w2 == 0 ? "push" : w2 == 1 ? "pull" : "admin";
                            task(() -> {
                                Api.collabAdd(owner, repoName, login.replaceFirst("^@", ""), perm);
                                return null;
                            }, r -> {
                                toast("@" + login.replaceFirst("^@", "") + " diundang (" + perm + ")");
                                membersDialog();
                            });
                        }).show();
                    });
                }
            }).show();
        }));
    }

    private List<android.util.Pair<Integer, String>> toPairs(List<String> texts) {
        List<android.util.Pair<Integer, String>> entries = new ArrayList<>();
        for (String t : texts) entries.add(new android.util.Pair<>(R.drawable.ic_check, t));
        return entries;
    }

    private void activityDialog() {
        task(() -> Api.collabActivity(owner, repoName), act -> runOnUiThread(() -> {
            StringBuilder sb = new StringBuilder();
            if (act.isEmpty()) sb.append("Belum ada aktivitas terdeteksi (100 event terakhir kosong).");
            for (CollabStat a : act) {
                sb.append("@" + a.login).append(" — ").append(a.events).append(" event\n  ")
                        .append(a.top).append(a.lastTs > 0 ? " · terakhir " + Fmt.dateTime(a.lastTs) : "").append("\n\n");
            }
            showTextDialog("Aktivitas anggota", sb.toString());
        }));
    }

    private void historyDialog() {
        task(() -> Api.collabHistory(owner, repoName), hist -> runOnUiThread(() -> {
            StringBuilder sb = new StringBuilder();
            if (hist.isEmpty()) sb.append("Belum ada kontribusi tercatat / statistik sedang dihitung GitHub — coba lagi nanti.");
            for (CollabHistory h : hist) {
                sb.append("@" + h.login).append(" — ").append(h.commits).append(" commit (")
                        .append(h.additions).append("+ / ").append(h.deletions).append("-)\n");
            }
            showTextDialog("Riwayat perubahan anggota", sb.toString());
        }));
    }
}
