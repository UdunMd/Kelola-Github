package com.udun.github;

import android.widget.LinearLayout;
import android.os.Bundle;

import java.util.ArrayList;
import java.util.List;

/**
 * Advanced Workflow Builder (v1.35): bikin & kelola workflow GitHub Actions
 * dari HP — 8 template siap pakai, editor YAML, validasi konfigurasi,
 * aktif/nonaktif, hapus.
 */
public class WorkflowBuilderActivity extends ToolActivity {

    private List<WfFile> files = new ArrayList<>();
    private LinearLayout listBox;

    @Override
    protected String title() {
        return "WORKFLOW BUILDER";
    }

    @Override
    protected void build() {
        content.addView(buttonRow(
                button("BARU DARI TEMPLATE", true, this::templateMenu),
                button("BUAT KOSONG", false, () -> editorDialog("new-workflow.yml",
                        "name: Workflow Baru\n\non:\n  push:\n    branches: [ main ]\n\njobs:\n  job-1:\n    runs-on: ubuntu-latest\n    steps:\n      - uses: actions/checkout@v4\n      - run: echo \"Halo dari Actions!\"\n"))));
        content.addView(section("WORKFLOW DI REPO INI (ketuk = kelola)"));
        listBox = new LinearLayout(this);
        listBox.setOrientation(LinearLayout.VERTICAL);
        content.addView(listBox);
        content.addView(text("Simpan file .github/workflows/<nama>.yml butuh token dengan izin Workflow.", false, 11, R.color.ink_soft));
    }

    @Override
    protected void load() {
        task(() -> Api.wfbList(owner, repoName), r -> {
            files = r;
            paint();
        });
    }

    private void paint() {
        runOnUiThread(() -> {
            listBox.removeAllViews();
            if (files.isEmpty()) {
                showEmpty("Belum ada workflow di repo ini.\nMulai dari BARU DARI TEMPLATE.");
                return;
            }
            showContent();
            for (WfFile f : files) {
                String sub = "status: " + f.state + (f.workflowName.isEmpty() ? "" : " · " + f.workflowName)
                        + " · " + Fmt.size(f.size);
                listBox.addView(row(f.file, sub, () -> itemMenu(f)));
            }
        });
    }

    private void itemMenu(WfFile f) {
        List<android.util.Pair<Integer, String>> acts = new ArrayList<>();
        acts.add(new android.util.Pair<>(R.drawable.ic_info, "Lihat YAML"));
        acts.add(new android.util.Pair<>(R.drawable.ic_edit, "Edit YAML"));
        acts.add(new android.util.Pair<>(R.drawable.ic_trash, "Hapus workflow"));
        iconMenu(f.file, acts, w -> {
            if (w == 0) {
                task(() -> Api.wfbGet(owner, repoName, f.file), c -> runOnUiThread(() ->
                        showTextDialog(f.file, c.isEmpty() ? "(kosong)" : c)));
            } else if (w == 1) {
                task(() -> Api.wfbGet(owner, repoName, f.file), c -> runOnUiThread(
                        () -> editorDialog(f.file, c)));
            } else if (w == 2) {
                confirm("Hapus workflow?", "File " + f.file + " dihapus dari repo (1 commit).", "Hapus",
                        () -> task(() -> {
                            Api.wfbDelete(owner, repoName, f.file);
                            return null;
                        }, r -> {
                            toast("Workflow dihapus");
                            load();
                        }));
            }
        }).show();
    }

    private void templateMenu() {
        task(() -> Api.wfbTemplates(), tpls -> runOnUiThread(() -> {
            List<android.util.Pair<Integer, String>> entries = new ArrayList<>();
            for (WfTemplate t : tpls) entries.add(new android.util.Pair<>(R.drawable.ic_actions, t.name + " — " + t.desc));
            iconMenu("Template workflow", entries, w -> {
                WfTemplate t = tpls.get(w);
                askText("Nama file", "contoh: ci.yml", t.id.equals("node-ci") ? "ci.yml" : t.id + ".yml", null,
                        name -> editorDialog(name.endsWith(".yml") || name.endsWith(".yaml") ? name : name + ".yml", t.yaml));
            }).show();
        }));
    }

    private void editorDialog(String fileName, String content) {
        android.widget.EditText name = input("Nama file (.yml)", fileName, true);
        android.widget.EditText yaml = input("Isi YAML", content, false);
        yaml.setTextSize(12);
        yaml.setTypeface(android.graphics.Typeface.MONOSPACE);
        yaml.setMinHeight((int) (260 * getResources().getDisplayMetrics().density));
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.addView(name);
        box.addView(section("YAML"));
        box.addView(yaml);
        new androidx.appcompat.app.AlertDialog.Builder(this)
                .setTitle("Workflow editor")
                .setView(box)
                .setPositiveButton("VALIDASI", (d, w) -> validate(fileName(name), yaml.getText().toString(), content))
                .setNegativeButton("Batal", null)
                .setNeutralButton("SIMPAN", (d, w) -> save(fileName(name), yaml.getText().toString(), false))
                .show();
    }

    private String fileName(android.widget.EditText nameField) {
        return nameField.getText().toString().trim();
    }

    private void validate(String file, String content, String original) {
        task(() -> Api.wfbValidate(content), v -> runOnUiThread(() -> {
            StringBuilder sb = new StringBuilder();
            sb.append(v.ok ? "VALID — siap disimpan." : "GA VALID:").append('\n');
            for (String e : v.errors) sb.append("✗ ").append(e).append('\n');
            for (String w : v.warnings) sb.append("! ").append(w).append('\n');
            new androidx.appcompat.app.AlertDialog.Builder(this)
                    .setTitle("Hasil validasi")
                    .setMessage(sb.toString())
                    .setPositiveButton("Simpan", (d, w) -> save(file, content, false))
                    .setNeutralButton(v.ok ? "Tutup" : "Simpan paksa", (d, w) -> {
                        if (v.ok) return;
                        save(file, content, true);
                    })
                    .setNegativeButton("Batal", null)
                    .show();
        }));
    }

    private void save(String file, String content, boolean force) {
        if (file.isEmpty() || !(file.endsWith(".yml") || file.endsWith(".yaml"))) {
            toast("Nama file harus berakhiran .yml / .yaml");
            return;
        }
        task(() -> Api.wfbSave(owner, repoName, file, content, force), v -> {
            if (v.ok) {
                toast("Workflow \"" + file + "\" tersimpan");
                load();
            } else {
                StringBuilder sb = new StringBuilder("Validasi gagal:\n");
                for (String e : v.errors) sb.append("✗ ").append(e).append('\n');
                confirm("Simpan paksa?", sb + "\nSimpan tetap? GitHub bisa menolak file yang salah.", "Simpan paksa",
                        () -> save(file, content, true));
            }
        });
    }
}
