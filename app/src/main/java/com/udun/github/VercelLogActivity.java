package com.udun.github;

import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.widget.Button;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.annotation.Nullable;

import java.util.ArrayList;

/**
 * Log satu deployment. Intent extra: "mode" ("build" | "runtime"), "project", "dep", "state", "title".
 * Log build ikut refresh otomatis selama deployment masih berjalan. Log runtime adalah potret
 * log terbaru (bukan live tail): tekan REFRESH untuk mengambil lagi.
 */
public class VercelLogActivity extends VercelBase {

    private String mode;
    private String project;
    private String dep;
    private String state = "";
    private TextView logView;
    private ScrollView scroll;
    private TextView statusView;
    private String plain = "";
    private boolean loading = false;
    private boolean firstRender = true;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable tick = () -> refresh(true);

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (!Api.loggedIn()) {
            goLogin();
            return;
        }
        String m = getIntent() == null ? null : getIntent().getStringExtra("mode");
        mode = m == null ? "build" : m;
        project = getIntent() == null ? null : getIntent().getStringExtra("project");
        if (project == null) {
            finish();
            return;
        }
        dep = getIntent() == null ? null : getIntent().getStringExtra("dep");
        if (dep == null) {
            finish();
            return;
        }
        String s = getIntent().getStringExtra("state");
        state = s == null ? "" : s;
        setContentView(R.layout.activity_vercel_log);

        logView = findViewById(R.id.log);
        scroll = findViewById(R.id.scroll);
        statusView = findViewById(R.id.status);
        ((TextView) findViewById(R.id.title)).setText("build".equals(mode) ? "LOG BUILD" : "LOG RUNTIME");
        findViewById(R.id.backBtn).setOnClickListener(v -> finish());
        findViewById(R.id.refreshBtn).setOnClickListener(v -> refresh(false));
        findViewById(R.id.copyBtn).setOnClickListener(v -> {
            if (plain.isEmpty()) toast("Belum ada log");
            else copyText("log vercel", plain);
        });
        showStatus();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (Api.loggedIn()) refresh(false);
    }

    @Override
    protected void onPause() {
        super.onPause();
        handler.removeCallbacks(tick);
    }

    private void showStatus() {
        String t = getIntent() == null ? "" : orEmpty(getIntent().getStringExtra("title"));
        ArrayList<String> parts = new ArrayList<>();
        String label = VercelUi.stateLabel(state);
        if (!label.isEmpty() && !"-".equals(label)) parts.add(label);
        if (!t.isEmpty() && !"-".equals(t)) parts.add(t);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < parts.size(); i++) {
            if (i > 0) sb.append(" · ");
            sb.append(parts.get(i));
        }
        statusView.setText(sb.toString());
    }

    private static String orEmpty(String s) {
        return s == null ? "" : s;
    }

    private void refresh(boolean auto) {
        if (loading) return;
        loading = true;
        handler.removeCallbacks(tick);
        // Refresh otomatis jalan diam-diam (tanpa progress bar) supaya layar ga berkedip.
        final String fMode = mode;
        final String fState = state;
        vtask(!auto, () -> loading = false, () -> {
            String st = "build".equals(fMode) ? Api.vercelDeployState(dep) : fState;
            VercelLogs logs = "build".equals(fMode)
                    ? Api.vercelBuildLogs(dep)
                    : Api.vercelRuntimeLogs(project, dep);
            return new android.util.Pair<>(st, logs);
        }, p -> {
            loading = false;
            state = p.first;
            showStatus();
            render(p.second);
            if ("build".equals(mode) && VercelUi.isBuilding(state)) handler.postDelayed(tick, 4000);
        });
    }

    private void render(VercelLogs logs) {
        SpannableStringBuilder sb = new SpannableStringBuilder();
        StringBuilder txt = new StringBuilder();
        if (logs.truncated) {
            String note = "… (sebagian log lama dipotong)\n\n";
            sb.append(note);
            txt.append(note);
        }
        for (VercelLog l : logs.lines) {
            String head = l.ts > 0 ? Fmt.time(l.ts) + "  " : "";
            String req = "";
            if (!l.method.isEmpty() || !l.path.isEmpty()) {
                ArrayList<String> parts = new ArrayList<>();
                if (!l.method.isEmpty()) parts.add(l.method);
                if (!l.path.isEmpty()) parts.add(l.path);
                if (l.status > 0) parts.add(String.valueOf(l.status));
                req = String.join(" ", parts) + "  ";
            }
            String line = head + req + l.text + "\n";
            boolean bad = l.level.equalsIgnoreCase("error") || l.level.equalsIgnoreCase("fatal") || l.status >= 500;
            int start = sb.length();
            sb.append(line);
            if (bad) {
                sb.setSpan(new ForegroundColorSpan(Color.parseColor("#E5383B")),
                        start, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
            txt.append(line);
        }
        if (logs.lines.isEmpty()) {
            String hint = "build".equals(mode)
                    ? "Belum ada log build."
                    : "Belum ada log runtime untuk deployment ini.\nBuka situsnya dulu, lalu tekan REFRESH.";
            sb.append(hint);
        }
        plain = txt.toString();
        // Ikuti log ke bawah hanya kalau ini tampilan pertama atau user memang lagi di dasar (jangan ganggu yang lagi baca ke atas).
        boolean follow = firstRender || !scroll.canScrollVertically(1);
        firstRender = false;
        logView.setText(sb);
        if (follow) scroll.post(() -> scroll.fullScroll(ScrollView.FOCUS_DOWN));
    }
}
