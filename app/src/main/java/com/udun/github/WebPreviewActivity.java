package com.udun.github;

import android.annotation.SuppressLint;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.ViewGroup;
import android.webkit.WebResourceResponse;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.EditText;
import android.widget.LinearLayout;

import java.io.ByteArrayInputStream;
import java.util.HashMap;
import java.util.Map;

/**
 * Web Preview (v1.35): jalankan website dari repo langsung di app — HTML/CSS/JS
 * dirender WebView dengan semua request diarahkan ke server (auth+signature
 * disuntik), live reload saat commit baru masuk, mode desktop & mobile.
 */
public class WebPreviewActivity extends ToolActivity {

    private static final String FAKE_HOST = "pv.udun.local";
    private String branch = "";
    private String currentPath = "index.html";
    private EditText pathIn;
    private WebView web;
    private android.widget.TextView modeBtn;
    private android.widget.TextView liveBtn;
    private boolean desktop = false;
    private boolean live = false;
    private String lastSha = "";
    private final Handler ui = new Handler(Looper.getMainLooper());
    private Runnable poll;

    @Override
    protected String title() {
        return "WEB PREVIEW";
    }

    @SuppressLint("SetJavaScriptEnabled")
    @Override
    protected void build() {
        pathIn = input("path (contoh: index.html)", "index.html", true);
        content.addView(pathIn);
        modeBtn = button("MODE: MOBILE", false, () -> {
            desktop = !desktop;
            modeBtn.setText(desktop ? "MODE: DESKTOP" : "MODE: MOBILE");
            applyMode();
        });
        liveBtn = button("LIVE: MATI", false, () -> {
            live = !live;
            liveBtn.setText(live ? "LIVE: NYALA" : "LIVE: MATI");
        });
        content.addView(buttonRow(modeBtn, liveBtn, button("BUKA", true, () -> {
            currentPath = normalize(pathIn.getText().toString());
            open(currentPath);
        })));

        web = new WebView(this);
        web.getSettings().setJavaScriptEnabled(true);
        web.getSettings().setDomStorageEnabled(true);
        web.setWebViewClient(new WebViewClient() {
            @Override
            public WebResourceResponse shouldInterceptRequest(WebView v, android.webkit.WebResourceRequest req) {
                java.net.URI u = java.net.URI.create(String.valueOf(req.getUrl()));
                if (!FAKE_HOST.equalsIgnoreCase(u.getHost())) return null;
                String rel = u.getPath() == null ? "" : u.getPath().replaceFirst("^/", "");
                if (rel.isEmpty()) return null;
                try {
                    byte[] data = Api.fetchBytes(Api.rawPath(owner, repoName, branch, rel));
                    String type = contentType(rel);
                    return new WebResourceResponse(type, "utf-8",
                            new ByteArrayInputStream(data));
                } catch (Exception e) {
                    return new WebResourceResponse("text/plain", "utf-8",
                            new ByteArrayInputStream(("Ga bisa dimuat: " + e.getMessage()).getBytes()));
                }
            }
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        int m = (int) (8 * getResources().getDisplayMetrics().density);
        lp.setMargins(m, m, m, m);
        web.setLayoutParams(lp);
        web.setBackgroundResource(R.drawable.bg_panel);
        content.addView(web);
        applyMode();

        // polling commit sha buat live reload
        poll = new Runnable() {
            @Override
            public void run() {
                if (isFinishing() || isDestroyed()) return;
                if (live && !branch.isEmpty()) {
                    BaseActivity.POOL.execute(() -> {
                        try {
                            final String sha = Api.commitSha(owner, repoName, branch);
                            if (!sha.isEmpty() && !sha.equals(lastSha)) {
                                final boolean changed = !lastSha.isEmpty();
                                lastSha = sha;
                                if (changed) runOnUiThread(() -> open(currentPath));
                            }
                        } catch (Exception ignored) { }
                    });
                }
                ui.postDelayed(this, 4000);
            }
        };
        ui.postDelayed(poll, 4000);
    }

    private void applyMode() {
        if (web == null) return;
        if (desktop) {
            web.getSettings().setUseWideViewPort(true);
            web.getSettings().setLoadWithOverviewMode(true);
            web.setInitialScale(33); // skala halaman desktop ke layar HP
        } else {
            web.getSettings().setUseWideViewPort(false);
            web.setInitialScale(0);
        }
    }

    private String normalize(String p) {
        String t = p == null ? "" : p.trim();
        if (t.isEmpty()) return "index.html";
        return t.replaceFirst("^/", "");
    }

    /** Branch kosong = minta daftar branch, pakai default-nya. */
    private void resolveBranch(Runnable then) {
        if (!branch.isEmpty()) {
            then.run();
            return;
        }
        task(() -> Api.branches(owner, repoName), bl -> runOnUiThread(() -> {
            if (bl != null && !bl.defaultBranch.isEmpty()) branch = bl.defaultBranch;
            else branch = "main";
            then.run();
        }));
    }

    private void open(String path) {
        currentPath = path;
        pathIn.setText(path);
        resolveBranch(() -> task(true, () -> { },
                () -> Api.fetchBytes(Api.rawPath(owner, repoName, branch, path)), html -> {
            String s = new String(html);
            String base = "https://" + FAKE_HOST + "/" + dirOf(path);
            // arahkan semua URL relatif ke host preview biar CSS/JS/gambar ikut lewat interceptor
            s = rewriteRelative(s, dirOf(path));
            web.loadDataWithBaseURL(base, s, "text/html", "utf-8", null);
        }));
    }

    private String dirOf(String path) {
        int ix = path.lastIndexOf('/');
        return ix < 0 ? "" : path.substring(0, ix + 1);
    }

    /** src/href relatif -> absolut ke host preview. http(s)/data/#/// tidak diubah. */
    private String rewriteRelative(String html, String dir) {
        return html.replaceAll(
                "(?i)(src|href)\\s*=\\s*\"([^\"#:][^\"]*)\"",
                "$1=\"https://" + FAKE_HOST + "/" + (dir.isEmpty() ? "" : dir) + "$2\"");
    }

    private static String contentType(String path) {
        String p = path.toLowerCase();
        Map<String, String> t = new HashMap<>();
        t.put("html", "text/html");
        t.put("htm", "text/html");
        t.put("css", "text/css");
        t.put("js", "text/javascript");
        t.put("mjs", "text/javascript");
        t.put("json", "application/json");
        t.put("svg", "image/svg+xml");
        t.put("png", "image/png");
        t.put("jpg", "image/jpeg");
        t.put("jpeg", "image/jpeg");
        t.put("gif", "image/gif");
        t.put("webp", "image/webp");
        t.put("ico", "image/x-icon");
        t.put("woff2", "font/woff2");
        t.put("woff", "font/woff");
        String ext = p.contains(".") ? p.substring(p.lastIndexOf('.') + 1) : "";
        return t.getOrDefault(ext, "application/octet-stream");
    }

    @Override
    protected void onDestroy() {
        if (poll != null) ui.removeCallbacks(poll);
        if (web != null) {
            web.loadUrl("about:blank");
            web.destroy();
        }
        super.onDestroy();
    }
}
