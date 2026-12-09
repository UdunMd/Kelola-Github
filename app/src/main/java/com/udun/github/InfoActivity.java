package com.udun.github;

import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.annotation.Nullable;

import java.text.DateFormat;
import java.util.Date;
import java.util.List;

/**
 * Halaman informasi aplikasi (tombol ! di daftar repo).
 * Isinya diambil dari server (GET /api/app-info) dan diedit admin lewat web /admin/info.
 */
public class InfoActivity extends BaseActivity {

    private static final int TAB_INFO = 0;
    private static final int TAB_CHANGELOG = 1;

    private TextView titleV;
    private TextView bodyV;
    private TextView changelogV;
    private TextView errV;
    private TextView metaV;
    private ProgressBar progress;
    private Button tabInfoBtn;
    private Button tabChangelogBtn;

    private int tab = TAB_INFO;
    private boolean changelogLoaded = false;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_info);
        titleV = findViewById(R.id.infoTitle);
        bodyV = findViewById(R.id.infoBody);
        changelogV = findViewById(R.id.changelogBody);
        errV = findViewById(R.id.infoError);
        metaV = findViewById(R.id.infoMeta);
        progress = findViewById(R.id.progress);
        tabInfoBtn = findViewById(R.id.tabInfoBtn);
        tabChangelogBtn = findViewById(R.id.tabChangelogBtn);

        findViewById(R.id.backBtn).setOnClickListener(v -> finish());
        findViewById(R.id.retryBtn).setOnClickListener(v -> {
            if (tab == TAB_INFO) load();
            else loadChangelog();
        });
        tabInfoBtn.setOnClickListener(v -> selectTab(TAB_INFO));
        tabChangelogBtn.setOnClickListener(v -> selectTab(TAB_CHANGELOG));

        selectTab(TAB_INFO);
        load();
    }

    private void selectTab(int t) {
        tab = t;
        tabInfoBtn.setAlpha(t == TAB_INFO ? 1f : 0.5f);
        tabChangelogBtn.setAlpha(t == TAB_CHANGELOG ? 1f : 0.5f);
        bodyV.setVisibility(t == TAB_INFO && bodyV.getText().length() > 0 ? View.VISIBLE : View.GONE);
        changelogV.setVisibility(t == TAB_CHANGELOG && changelogV.getText().length() > 0 ? View.VISIBLE : View.GONE);
        errV.setVisibility(View.GONE);
        if (t == TAB_CHANGELOG && !changelogLoaded) loadChangelog();
    }

    private void load() {
        progress.setVisibility(View.VISIBLE);
        if (tab == TAB_INFO) errV.setVisibility(View.GONE);
        POOL.execute(() -> {
            AppInfo result = null;
            Exception error = null;
            try {
                result = Api.appInfo();
            } catch (Exception e) {
                error = e;
            }
            final AppInfo r = result;
            final Exception e = error;
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                progress.setVisibility(View.GONE);
                if (r != null) {
                    show(r);
                } else if (tab == TAB_INFO) {
                    bodyV.setVisibility(View.GONE);
                    errV.setText(e instanceof ApiException ? e.getMessage() : "Gagal memuat informasi.");
                    errV.setVisibility(View.VISIBLE);
                }
            });
        });
    }

    private void loadChangelog() {
        progress.setVisibility(View.VISIBLE);
        if (tab == TAB_CHANGELOG) errV.setVisibility(View.GONE);
        POOL.execute(() -> {
            List<ChangelogEntry> result = null;
            Exception error = null;
            try {
                result = Api.appChangelog();
            } catch (Exception e) {
                error = e;
            }
            final List<ChangelogEntry> r = result;
            final Exception e = error;
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                progress.setVisibility(View.GONE);
                if (r != null) {
                    changelogLoaded = true;
                    showChangelog(r);
                } else if (tab == TAB_CHANGELOG) {
                    changelogV.setVisibility(View.GONE);
                    errV.setText(e instanceof ApiException ? e.getMessage() : "Gagal memuat changelog.");
                    errV.setVisibility(View.VISIBLE);
                }
            });
        });
    }

    private void show(AppInfo i) {
        titleV.setText(i.title.toUpperCase(java.util.Locale.ROOT));
        String text = i.body.trim();
        bodyV.setText(text.isEmpty() ? "Belum ada informasi." : text);
        if (tab == TAB_INFO) bodyV.setVisibility(View.VISIBLE);
        metaV.setText(i.updatedAt > 0
                ? "Diperbarui " + DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(new Date(i.updatedAt))
                : "");
    }

    private void showChangelog(List<ChangelogEntry> items) {
        DateFormat df = DateFormat.getDateInstance(DateFormat.MEDIUM);
        StringBuilder sb = new StringBuilder();
        for (ChangelogEntry e : items) {
            if (sb.length() > 0) sb.append("\n\n");
            String head = e.date > 0
                    ? "v" + e.version + "  ·  " + df.format(new Date(e.date))
                    : "v" + e.version;
            sb.append(e.notes.trim().isEmpty() ? head : head + "\n" + e.notes);
        }
        changelogV.setText(sb.length() == 0 ? "Belum ada riwayat versi." : sb.toString());
        if (tab == TAB_CHANGELOG) changelogV.setVisibility(View.VISIBLE);
    }
}
