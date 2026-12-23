package com.udun.github;

import android.widget.LinearLayout;
import android.os.Bundle;

import java.util.ArrayList;
import java.util.List;

/**
 * Package Manager (v1.35): lihat dependensi project (8 manifest), deteksi
 * paket usang (npm dicek ke registry), versi terpasang vs terbaru, dan
 * rekomendasi update.
 */
public class PackageManagerActivity extends ToolActivity {

    private LinearLayout listBox;
    private android.widget.TextView summary;

    @Override
    protected String title() {
        return "PACKAGE MANAGER";
    }

    @Override
    protected void build() {
        content.addView(buttonRow(button("SCAN DEPENDENSI", true, this::scan)));
        summary = text("Tekan SCAN untuk menganalisis manifest project\n(package.json, requirements.txt, go.mod, pom.xml, dll).",
                false, 12, R.color.ink_soft);
        content.addView(summary);
        content.addView(section("HASIL"));
        listBox = new LinearLayout(this);
        listBox.setOrientation(LinearLayout.VERTICAL);
        content.addView(listBox);
    }

    private void scan() {
        task(() -> Api.packagesScan(owner, repoName), r ->
                runJob(r, "Scan dependensi", j -> {
                    PkgScan s = Api.packagesOf(j);
                    if (j.status.equals("error")) {
                        showTextDialog("Gagal", j.error == null ? "Proses gagal" : j.error);
                        return;
                    }
                    if (s == null) {
                        toast("Hasil scan tidak bisa dibaca");
                        return;
                    }
                    paint(s);
                }));
    }

    private void paint(PkgScan s) {
        runOnUiThread(() -> {
            listBox.removeAllViews();
            summary.setText(s.summary);
            if (s.manifests.isEmpty()) {
                listBox.addView(text("Tidak ada manifest dikenal di repo ini.", false, 12, R.color.ink_soft));
                return;
            }
            for (PkgManifest m : s.manifests) {
                listBox.addView(section(m.file.toUpperCase() + (m.eco.isEmpty() ? "" : " · " + m.eco)));
                if (!m.error.isEmpty()) {
                    listBox.addView(text(m.error, false, 12, R.color.ink_soft));
                    continue;
                }
                if (m.rows == null || m.rows.isEmpty()) {
                    listBox.addView(text("(tidak ada dependensi)", false, 12, R.color.ink_soft));
                    continue;
                }
                for (PkgDep d : m.rows) {
                    String badge;
                    int color;
                    switch (d.status) {
                        case "ok": badge = "TERBARU"; color = R.color.ink_soft; break;
                        case "outdated": badge = "USANG"; color = R.color.ink; break;
                        case "unknown": badge = "???"; color = R.color.ink_soft; break;
                        case "loose": badge = "LEMBEK"; color = R.color.ink; break;
                        case "custom": badge = "CUSTOM"; color = R.color.ink_soft; break;
                        default: badge = "PINNED"; color = R.color.ink_soft; break;
                    }
                    String sub = d.spec + (d.latest.isEmpty() ? "" : " → terbaru " + d.latest)
                            + " · " + d.note;
                    if (!d.recommend.isEmpty()) sub += "\nSaran: " + d.recommend;
                    listBox.addView(row("[" + badge + "] " + d.name + "  (" + d.kind + ")", sub, null));
                }
            }
        });
    }
}
