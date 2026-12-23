package com.udun.github;

import android.widget.LinearLayout;
import android.os.Bundle;
import android.webkit.WebView;

/**
 * AI README Designer (v1.35): generate README.md profesional dari isi repo
 * (AI opsional + template per bahasa), badge otomatis, preview Markdown di
 * WebView, lalu commit langsung ke repo.
 */
public class ReadmeActivity extends ToolActivity {

    private ReadmePlan plan;
    private String renderedHtml = "";
    private android.widget.TextView meta;
    private LinearLayout listBox;

    @Override
    protected String title() {
        return "AI README DESIGNER";
    }

    @Override
    protected void build() {
        meta = text("Tekan GENERATE untuk menyusun README dari isi repo.\nBadge (bahasa, license, CI, star) dibuat otomatis.",
                false, 12, R.color.ink_soft);
        content.addView(meta);
        content.addView(buttonRow(
                button("GENERATE", true, this::generate),
                button("LIHAT MARKDOWN", false, () -> {
                    if (plan == null) toast("Generate dulu");
                    else showTextDialog("README.md", plan.markdown);
                }),
                button("COMMIT", false, this::apply)));
        content.addView(section("PREVIEW"));
        listBox = new LinearLayout(this);
        listBox.setOrientation(LinearLayout.VERTICAL);
        WebView wv = new WebView(this);
        wv.getSettings().setJavaScriptEnabled(false);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, (int) (420 * getResources().getDisplayMetrics().density));
        int m = (int) (6 * getResources().getDisplayMetrics().density);
        lp.setMargins(0, m, 0, m);
        wv.setLayoutParams(lp);
        wv.setBackgroundResource(R.drawable.bg_panel);
        wv.setId(Integer.MAX_VALUE); // id unik supaya bisa dicari ulang
        listBox.addView(wv);
        content.addView(listBox);
    }

    private void generate() {
        task(() -> Api.readmePlan(owner, repoName), r ->
                runJob(r, "AI README Designer", j -> {
                    ReadmePlan p = Api.readmeOf(j);
                    if (j.status.equals("error")) {
                        showTextDialog("Gagal", j.error == null ? "Proses gagal" : j.error);
                        return;
                    }
                    if (p == null) {
                        toast("README tidak bisa dibaca");
                        return;
                    }
                    plan = p;
                    paint();
                }));
    }

    private void paint() {
        runOnUiThread(() -> {
            if (plan == null) return;
            meta.setText("Sumber: " + (plan.aiUsed ? "AI" : "template struktur")
                    + " · " + plan.markdown.length() + " karakter");
            task(() -> Api.mdRender(plan.markdown), html -> runOnUiThread(() -> {
                renderedHtml = html;
                WebView wv = findViewById(Integer.MAX_VALUE);
                if (wv != null) {
                    String styled = "<html><head><meta charset=\"utf-8\">" +
                            "<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">" +
                            "<style>body{font-family:sans-serif;padding:16px;line-height:1.55;color:#222}" +
                            "h1{border-bottom:2px solid #333}code{background:#eee;padding:1px 4px;border-radius:3px}" +
                            "pre{background:#111;color:#eee;padding:10px;overflow-x:auto;border-radius:6px}" +
                            "img{max-width:100%}</style></head><body>" + html + "</body></html>";
                    wv.loadDataWithBaseURL(null, styled, "text/html", "utf-8", null);
                }
            }));
        });
    }

    private void apply() {
        if (plan == null || plan.markdown.trim().isEmpty()) {
            toast("Generate dulu");
            return;
        }
        confirm("Commit README?", "README.md " + (plan.aiUsed ? "(lapis AI) " : "")
                + "ditulis ke repo \"" + repoName + "\".\nFile README yang sudah ada akan ditimpa.", "Commit",
                () -> askText("Pesan commit", "docs: generate README", null, msg -> task(() -> {
                    Api.writeText(owner, repoName, "README.md", plan.markdown,
                            msg == null || msg.trim().isEmpty() ? "docs: generate README" : msg);
                    return null;
                }, r -> {
                    toast("README.md di-commit");
                    toast("Buka BrowseActivity buat melihat file-nya");
                })));
    }
}
