package com.udun.github;

import android.widget.LinearLayout;
import android.os.Bundle;

import java.util.ArrayList;
import java.util.List;

/**
 * Repository Template Manager (v1.35): simpan struktur repo sebagai template
 * pribadi, bikin repo baru dari template, dan terapkan 10 template konfigurasi
 * siap pakai (.gitignore, vercel.json, Dockerfile, LICENSE, CI, dll).
 */
public class TemplateActivity extends ToolActivity {

    private LinearLayout listBox;

    @Override
    protected String title() {
        return "REPOSITORY TEMPLATE";
    }

    @Override
    protected void build() {
        content.addView(buttonRow(
                button("SIMPAN REPO SEBAGAI TEMPLATE", true, this::saveTemplate),
                button("TEMPLATE KONFIGURASI", false, this::configMenu)));
        content.addView(section("TEMPLATE PRIBADI (ketuk = pakai)"));
        listBox = new LinearLayout(this);
        listBox.setOrientation(LinearLayout.VERTICAL);
        content.addView(listBox);
    }

    @Override
    protected void load() {
        task(() -> Api.repoTemplates(), r -> runOnUiThread(() -> {
            listBox.removeAllViews();
            if (r.isEmpty()) {
                showEmpty("Belum ada template.\nBuka sebuah repo lalu tekan \"SIMPAN REPO SEBAGAI TEMPLATE\".");
                return;
            }
            showContent();
            for (RepoTemplate t : r) {
                String flags = (t.hasReadme ? "README " : "") + (t.hasGitignore ? ".gitignore " : "")
                        + (t.hasLicense ? "LICENSE" : "");
                listBox.addView(row(t.name, t.from + " · " + t.files + " file · " + Fmt.size(t.bytes)
                        + " · " + Fmt.dateTime(t.ts) + (flags.isEmpty() ? "" : "\n" + flags),
                        () -> itemMenu(t)));
            }
        }));
    }

    private void saveTemplate() {
        askText("Nama template", "contoh: template-kelola-api", repoName, null, name ->
                task(() -> Api.templateSave(owner, repoName, name), r ->
                        runJob(r, "Simpan template", j -> {
                            if (j.status.equals("error")) showTextDialog("Gagal", j.error);
                            else toast(j.message.isEmpty() ? "Template tersimpan" : j.message);
                        })));
    }

    private void itemMenu(RepoTemplate t) {
        List<android.util.Pair<Integer, String>> acts = new ArrayList<>();
        acts.add(new android.util.Pair<>(R.drawable.ic_info, "Lihat daftar file"));
        acts.add(new android.util.Pair<>(R.drawable.ic_add, "Buat repo BARU dari template"));
        acts.add(new android.util.Pair<>(R.drawable.ic_restore, "Salin ke repo ini (timpa file sama nama)"));
        acts.add(new android.util.Pair<>(R.drawable.ic_trash, "Hapus template"));
        iconMenu(t.name, acts, w -> {
            if (w == 0) {
                task(() -> Api.templatePaths(t.id), paths -> runOnUiThread(() ->
                        showTextDialog("Template " + t.name,
                                paths.isEmpty() ? "(kosong)" : android.text.TextUtils.join("\n", paths))));
            } else if (w == 1) {
                askText("Nama repo baru", "huruf, angka, titik, minus", "", null, name -> {
                    if (name.isEmpty()) return;
                    confirm("Buat repo?", "Repo \"" + name + "\" dibuat (privat) lalu diisi "
                            + t.files + " file template.", "Buat",
                            () -> task(() -> Api.templateCreateRepo(t.id, name, true), r ->
                                    runJob(r, "Buat repo dari template", j -> {
                                        if (j.status.equals("error")) showTextDialog("Gagal", j.error);
                                        else {
                                            toast(j.message.isEmpty() ? "Repo dibuat" : j.message);
                                            // segarkan daftar repo
                                            task(() -> Api.repos(), rs -> { });
                                        }
                                    })));
                });
            } else if (w == 2) {
                confirm("Salin ke repo ini?", "Semua " + t.files + " file template ditulis ke \""
                        + repoName + "\" dalam 1 commit. File dengan nama sama DITIMPA (yang lain tidak dihapus).", "Salin",
                        () -> task(() -> Api.templateApplyRepo(t.id, owner, repoName, null), r ->
                                runJob(r, "Salin template", j -> {
                                    if (j.status.equals("error")) showTextDialog("Gagal", j.error);
                                    else toast(j.message.isEmpty() ? "Selesai" : j.message);
                                })));
            } else if (w == 3) {
                confirm("Hapus template?", "\"" + t.name + "\" dihapus permanen dari server.", "Hapus",
                        () -> task(() -> {
                            Api.templateDelete(t.id);
                            return null;
                        }, r -> {
                            toast("Template dihapus");
                            load();
                        }));
            }
        }).show();
    }

    private void configMenu() {
        task(() -> Api.configTemplates(), tpls -> runOnUiThread(() -> {
            List<android.util.Pair<Integer, String>> entries = new ArrayList<>();
            for (ConfigTemplate t : tpls) entries.add(new android.util.Pair<>(R.drawable.ic_file, t.name + " → " + t.path));
            iconMenu("Template konfigurasi siap pakai", entries, w -> {
                ConfigTemplate t = tpls.get(w);
                confirm("Terapkan konfigurasi?", "File " + t.path + " ditulis ke \"" + repoName
                        + "\" (ditimpa kalau sudah ada).", "Terapkan",
                        () -> task(() -> {
                            Api.configApply(owner, repoName, t.id);
                            return null;
                        }, r -> {
                            toast(t.path + " ditambahkan");
                        }));
            }).show();
        }));
    }
}
