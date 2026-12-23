package com.udun.github;

import android.widget.LinearLayout;
import android.os.Bundle;

import java.util.List;

/**
 * AI Bug Fixer (v1.35): pilih 1 file -> deteksi bug (aturan statis + AI) ->
 * AI menyusun file perbaikan -> preview -> terapkan dalam 1 commit.
 * Tanpa lapis AI, halaman tetap menampilkan temuan + saran teks.
 */
public class BugFixerActivity extends ToolActivity {

    private android.widget.EditText pathInput;
    private FixResult fix;
    private LinearLayout resultBox;

    @Override
    protected String title() {
        return "AI BUG FIXER";
    }

    @Override
    protected void build() {
        content.addView(section("FILE YANG MAU DIPERIKSA"));
        pathInput = input("contoh: src/app.js", "", true);
        content.addView(pathInput);
        content.addView(buttonRow(
                button("DETEKSI + PERBAIKI", true, this::run),
                button("TERAPKAN PERBAIKAN", false, this::apply)));
        resultBox = new LinearLayout(this);
        resultBox.setOrientation(LinearLayout.VERTICAL);
        content.addView(resultBox);
        content.addView(text("Perbaikan menyusun ulang SELURUH file. Selalu cek hasil sebelum commit.", false, 11, R.color.ink_soft));
    }

    private void run() {
        final String path = pathInput.getText().toString().trim();
        if (path.isEmpty()) {
            toast("Tulis path file dulu");
            return;
        }
        task(() -> Api.bugFix(owner, repoName, path), r ->
                runJob(r, "Bug Fixer: " + path, j -> {
                    FixResult f = Api.fixOf(j);
                    if (f == null) {
                        showTextDialog(j.status.equals("error") ? "Gagal" : "Hasil",
                                j.status.equals("error") ? (j.error == null ? "Proses gagal" : j.error)
                                        : "Hasil tidak bisa dibaca");
                        return;
                    }
                    fix = f;
                    paint();
                }));
    }

    private void paint() {
        runOnUiThread(() -> {
            resultBox.removeAllViews();
            if (fix == null) return;
            resultBox.addView(section("TEMUAN (" + fix.findings + ")"));
            if (fix.findingsList.isEmpty()) {
                resultBox.addView(text("Tidak ada temuan dari aturan statis.", false, 12, R.color.ink_soft));
            } else {
                for (ReviewFinding f : fix.findingsList) {
                    resultBox.addView(row("[" + f.severity + "] " + f.title,
                            "baris " + f.line + " · " + f.message, null));
                }
            }
            resultBox.addView(section("PERBAIKAN"));
            if (fix.fixed == null) {
                resultBox.addView(text(fix.explanation, false, 12, R.color.ink_soft));
            } else {
                resultBox.addView(text(fix.explanation, false, 12, R.color.ink_soft));
                resultBox.addView(buttonRow(button("LIHAT FILE PERBAIKAN", true, () ->
                        showTextDialog(fix.path + " (versi perbaikan)", fix.fixed))));
            }
        });
    }

    private void apply() {
        if (fix == null || fix.fixed == null || fix.fixed.trim().isEmpty()) {
            toast("Belum ada perbaikan. Tekan DETEKSI + PERBAIKI dulu.");
            return;
        }
        confirm("Terapkan perbaikan?", "File \"" + fix.path + "\" ditimpa dengan versi perbaikan dalam 1 commit.", "Commit",
                () -> askText("Pesan commit", "fix: perbaiki " + fix.path, null, msg ->
                        task(() -> {
                            Api.fixApply(owner, repoName, fix.path, fix.fixed, msg);
                            return null;
                        }, r -> {
                            toast("Perbaikan di-commit");
                            fix = null;
                            paint();
                        })));
    }
}
