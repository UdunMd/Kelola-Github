package com.udun.github;

import android.widget.LinearLayout;
import android.os.Bundle;

import java.util.ArrayList;
import java.util.List;

/**
 * AI Project Generator (v1.35): pilih tipe project -> rencana struktur file +
 * README + konfigurasi dibuat otomatis (AI opsional untuk deskripsi) ->
 * preview isi file -> commit semua dalam 1 commit.
 */
public class ProjectGenActivity extends ToolActivity {

    private List<android.util.Pair<String, String>> types = new ArrayList<>();
    private String chosen = "";
    private android.widget.TextView typeBtn;
    private android.widget.EditText nameIn;
    private android.widget.EditText descIn;
    private GenPlan plan;
    private LinearLayout planBox;

    @Override
    protected String title() {
        return "AI PROJECT GENERATOR";
    }

    @Override
    protected void build() {
        typeBtn = button("PILIH TIPE", true, this::typeMenu);
        content.addView(typeBtn);
        nameIn = input("Nama project", "", true);
        content.addView(nameIn);
        descIn = input("Deskripsi / kebutuhan (buat AI & README)", "", false);
        content.addView(descIn);
        content.addView(buttonRow(
                button("SUSUN RENCANA", true, this::makePlan),
                button("BUAT (1 COMMIT)", false, this::applyPlan)));
        planBox = new LinearLayout(this);
        planBox.setOrientation(LinearLayout.VERTICAL);
        content.addView(planBox);
    }

    private void typeMenu() {
        if (types.isEmpty()) {
            task(() -> Api.genTypes(), r -> {
                types = r;
                typeMenu();
            });
            return;
        }
        List<android.util.Pair<Integer, String>> entries = new ArrayList<>();
        for (android.util.Pair<String, String> t : types) {
            entries.add(new android.util.Pair<>(R.drawable.ic_folder, t.first + " — " + t.second));
        }
        iconMenu("Tipe project", entries, w -> {
            chosen = types.get(w).first;
            typeBtn.setText("TIPE: " + chosen);
        }).show();
    }

    private void makePlan() {
        if (chosen.isEmpty()) {
            toast("Pilih tipe project dulu");
            return;
        }
        final String n = nameIn.getText().toString().trim();
        if (n.isEmpty()) {
            toast("Isi nama project dulu");
            return;
        }
        task(() -> Api.genPlan(owner, repoName, chosen, n, descIn.getText().toString().trim()), r ->
                runJob(r, "Project Generator", j -> {
                    GenPlan p = Api.genOf(j);
                    if (j.status.equals("error")) {
                        showTextDialog("Gagal", j.error == null ? "Proses gagal" : j.error);
                        return;
                    }
                    if (p == null) {
                        toast("Rencana tidak bisa dibaca");
                        return;
                    }
                    plan = p;
                    paintPlan();
                }));
    }

    private void paintPlan() {
        runOnUiThread(() -> {
            planBox.removeAllViews();
            if (plan == null) return;
            planBox.addView(section("RENCANA (" + plan.files.size() + " FILE)"));
            planBox.addView(text("Sumber: " + (plan.source.contains("ai") ? "AI" : "template statis")
                    + " · tipe: " + plan.type, false, 11, R.color.ink_soft));
            for (GenFile f : plan.files) {
                planBox.addView(row(f.path, f.content.split("\n").length + " baris",
                        () -> showTextDialog(f.path, f.content)));
            }
        });
    }

    private void applyPlan() {
        if (plan == null || plan.files.isEmpty()) {
            toast("Susun rencana dulu");
            return;
        }
        StringBuilder sb = new StringBuilder("Buat file berikut di repo ini?\n\n");
        for (GenFile f : plan.files) sb.append("• ").append(f.path).append('\n');
        new androidx.appcompat.app.AlertDialog.Builder(this)
                .setTitle("Buat project")
                .setMessage(sb.toString())
                .setPositiveButton("Commit", (d, w) -> askText("Pesan commit", "udun: init project " + plan.name, msg ->
                        task(() -> Api.genApply(owner, repoName, plan.files, msg), r ->
                                runJob(r, "Buat file project", j -> {
                                    if (j.status.equals("error")) showTextDialog("Gagal", j.error);
                                    else toast(j.message.isEmpty() ? "Selesai" : j.message);
                                    plan = null;
                                    paintPlan();
                                }))))
                .setNegativeButton("Batal", null)
                .show();
    }
}
