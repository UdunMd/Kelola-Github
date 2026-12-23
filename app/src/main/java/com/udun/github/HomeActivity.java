package com.udun.github;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.GridLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Custom Home Dashboard (v1.34): halaman beranda yang BISA DIATUR pengguna —
 * pilih widget mana yang tampil dan urutannya (statistik 7 hari, jumlah repo,
 * notifikasi, chat online, kuota API, skor kesehatan, dan pintasan fitur).
 * Konfigurasi disimpan di HP (SharedPreferences "udun_home") — per akun tidak
 * perlu, cukup per perangkat. Data dimuat paralel, widget yang gagal memuat
 * tampil "-" tanpa menggagalkan halaman.
 */
public class HomeActivity extends BaseActivity {

    private static final String PREFS = "udun_home";
    private static final String KEY_ORDER = "order";

    /** Kode widget -> [judul, ikon menu]. Urutan = urutan tampil. */
    private static final Map<String, String> WIDGETS = new LinkedHashMap<>();
    static {
        WIDGETS.put("stat", "Statistik 7 hari");
        WIDGETS.put("repos", "Repository & akun");
        WIDGETS.put("notifs", "Notifikasi belum dibaca");
        WIDGETS.put("chat", "Chat global (online)");
        WIDGETS.put("rate", "Kuota GitHub API");
        WIDGETS.put("health", "Skor kesehatan server");
        WIDGETS.put("shortcuts", "Pintasan fitur");
    }

    private LinearLayout box;
    private final Map<String, TextView> valueViews = new LinkedHashMap<>();
    private List<String> order = new ArrayList<>();

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (!Api.loggedIn()) {
            goLogin();
            return;
        }
        setContentView(R.layout.activity_home);
        box = findViewById(R.id.widgetBox);
        findViewById(R.id.backBtn).setOnClickListener(v -> finish());
        findViewById(R.id.refreshBtn).setOnClickListener(v -> loadAll());
        findViewById(R.id.editBtn).setOnClickListener(v -> editWidgets());
        loadOrder();
        buildWidgets();
        loadAll();
    }

    @Override
    protected void onResume() {
        super.onResume();
        loadAll();
    }

    /* ----------------------------- konfigurasi ----------------------------- */

    private SharedPreferences prefs() {
        return getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    private void loadOrder() {
        String saved = prefs().getString(KEY_ORDER, "");
        order = new ArrayList<>();
        if (!saved.isEmpty()) {
            for (String k : saved.split(",")) {
                if (WIDGETS.containsKey(k)) order.add(k);
            }
        }
        if (order.isEmpty()) order = new ArrayList<>(WIDGETS.keySet()); // default semua
    }

    private void saveOrder() {
        prefs().edit().putString(KEY_ORDER, String.join(",", order)).apply();
    }

    private void editWidgets() {
        List<android.util.Pair<Integer, String>> entries = new ArrayList<>();
        for (String k : order) {
            entries.add(new android.util.Pair<>(R.drawable.ic_check,
                    WIDGETS.get(k) + " — tampil (ketuk untuk sembunyikan)"));
        }
        entries.add(new android.util.Pair<>(R.drawable.ic_add, "Tambah widget…"));
        entries.add(new android.util.Pair<>(R.drawable.ic_restore, "Reset ke default"));
        iconMenu("Atur widget beranda", entries, w -> {
            if (w < order.size()) {
                order.remove(w);
                saveOrder();
                buildWidgets();
                loadAll();
            } else if (w == order.size()) {
                pickNewWidget();
            } else {
                order = new ArrayList<>(WIDGETS.keySet());
                saveOrder();
                buildWidgets();
                loadAll();
            }
        }).show();
    }

    private void pickNewWidget() {
        List<String> missing = new ArrayList<>();
        for (String k : WIDGETS.keySet()) if (!order.contains(k)) missing.add(k);
        if (missing.isEmpty()) {
            toast("Semua widget sudah tampil");
            return;
        }
        List<android.util.Pair<Integer, String>> entries = new ArrayList<>();
        for (String k : missing) entries.add(new android.util.Pair<>(R.drawable.ic_folder_add, WIDGETS.get(k)));
        iconMenu("Tambah widget", entries, w -> {
            order.add(missing.get(w));
            saveOrder();
            buildWidgets();
            loadAll();
        }).show();
    }

    /* ------------------------------ widgets -------------------------------- */

    private void buildWidgets() {
        box.removeAllViews();
        valueViews.clear();
        for (String key : order) {
            LinearLayout card = card();
            TextView title = new TextView(this);
            title.setText(WIDGETS.get(key).toUpperCase(java.util.Locale.ROOT));
            title.setTypeface(null, android.graphics.Typeface.BOLD);
            title.setTextSize(12);
            title.setTextColor(ContextCompat.getColor(this, R.color.ink));
            TextView value = new TextView(this);
            value.setTypeface(android.graphics.Typeface.MONOSPACE);
            value.setTextSize(13);
            value.setTextColor(ContextCompat.getColor(this, R.color.ink));
            value.setPadding(0, (int) (8 * getResources().getDisplayMetrics().density), 0, 0);
            value.setText("Memuat…");
            card.addView(title);
            card.addView(value);
            box.addView(card);
            valueViews.put(key, value);
        }
    }

    private LinearLayout card() {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) (14 * getResources().getDisplayMetrics().density);
        c.setPadding(pad, pad, pad, pad);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        int m = (int) (6 * getResources().getDisplayMetrics().density);
        lp.setMargins(0, m, 0, m);
        c.setLayoutParams(lp);
        c.setBackgroundResource(R.drawable.bg_panel);
        return c;
    }

    private void setValue(String key, String text) {
        TextView v = valueViews.get(key);
        if (v != null) runOnUiThread(() -> v.setText(text));
    }

    private void loadAll() {
        if (order.contains("stat")) loadStat();
        if (order.contains("repos")) loadRepos();
        if (order.contains("notifs")) loadNotifs();
        if (order.contains("chat")) loadChat();
        if (order.contains("rate")) loadRate();
        if (order.contains("health")) loadHealth();
        if (order.contains("shortcuts")) loadShortcuts();
    }

    private void loadStat() {
        task(false, () -> setValue("stat", "Ga bisa dimuat — coba refresh."), () -> Api.report("week", ""), r -> {
            StringBuilder sb = new StringBuilder();
            sb.append("Total aksi: ").append(r.total).append('\n')
                    .append("Tambah: ").append(r.added).append(" · Ubah: ").append(r.updated)
                    .append(" · Hapus: ").append(r.deleted).append('\n')
                    .append("Pindah: ").append(r.moved).append(" · Folder: ").append(r.folders)
                    .append(" · Pulih: ").append(r.restored).append('\n')
                    .append("File unik: ").append(r.uniqueFiles);
            setValue("stat", sb.toString());
        });
    }

    private void loadRepos() {
        task(false, () -> setValue("repos", "Ga bisa dimuat — coba refresh."), () -> Api.repos(), r -> {
            int priv = 0;
            for (Repo x : r) if (x.isPrivate) priv++;
            setValue("repos", r.size() + " repo (" + priv + " privat)\nAkun login: "
                    + Api.accountNames().size() + " (" + Api.userLogin() + ")");
        });
    }

    private void loadNotifs() {
        task(false, () -> setValue("notifs", "Ga bisa dimuat — coba refresh."), () -> Api.notifsUnread(), n ->
                setValue("notifs", n + " belum dibaca"));
    }

    private void loadChat() {
        task(false, () -> setValue("chat", "Ga bisa dimuat — coba refresh."), () -> Api.chatPing(), r ->
                setValue("chat", r.online + " online · " + r.unread + " pesan baru\nPing " + r.ms + " ms"));
    }

    private void loadRate() {
        task(false, () -> setValue("rate", "Ga bisa dimuat — coba refresh."), () -> Api.rateStatus(), r -> {
            String core = (r.remaining == null || r.limit == null)
                    ? "Kuota ga diketahui"
                    : r.remaining + "/" + r.limit + " sisa (" + (r.pct == null ? "-" : r.pct) + "%)";
            setValue("rate", core + "\nLevel: " + r.level + "\nReq session ini: " + r.sessionRequests);
        });
    }

    private void loadHealth() {
        task(false, () -> setValue("health", "Ga bisa dimuat — coba refresh."), () -> Api.healthOverview(), r ->
                setValue("health", "Skor: " + r.score + "/100 — " + r.label + "\n"
                        + (r.github.remaining == null ? "Kuota GitHub: -" :
                        "Kuota GitHub: " + r.github.remaining + "/" + r.github.limit)
                        + (r.priorities.isEmpty() ? "" : "\nPrioritas: " + r.priorities.get(0))));
    }

    private void loadShortcuts() {
        TextView v = valueViews.get("shortcuts");
        if (v == null) return;
        runOnUiThread(() -> {
            // ganti TextView pintasan dengan grid tombol
            LinearLayout card = (LinearLayout) v.getParent();
            int idx = card.indexOfChild(v);
            card.removeView(v);
            GridLayout grid = new GridLayout(this);
            grid.setColumnCount(2);
            int pad = (int) (4 * getResources().getDisplayMetrics().density);
            addShortcut(grid, "Terminal", () -> startActivity(new Intent(this, TerminalActivity.class)));
            addShortcut(grid, "Notifikasi", () -> startActivity(new Intent(this, NotifActivity.class)));
            addShortcut(grid, "Vercel", () -> startActivity(new Intent(this, VercelActivity.class)));
            addShortcut(grid, "Vercel Dash", () -> startActivity(new Intent(this, VercelDashboardActivity.class)));
            addShortcut(grid, "AI Reviewer", () -> startActivity(new Intent(this, ReviewActivity.class)));
            addShortcut(grid, "Health", () -> startActivity(new Intent(this, HealthActivity.class)));
            addShortcut(grid, "Security", () -> startActivity(new Intent(this, SecurityActivity.class)));
            addShortcut(grid, "Beranda Repo", () -> startActivity(new Intent(this, ReposActivity.class)));
            grid.setPadding(0, pad, 0, 0);
            card.addView(grid, idx);
        });
    }

    private void addShortcut(GridLayout grid, String label, Runnable go) {
        TextView b = new TextView(this, null, 0);
        b.setText(label);
        b.setGravity(Gravity.CENTER);
        int pad = (int) (10 * getResources().getDisplayMetrics().density);
        b.setPadding(pad, pad, pad, pad);
        b.setBackgroundResource(R.drawable.bg_btn_paper);
        b.setTextColor(ContextCompat.getColor(this, R.color.ink));
        b.setTypeface(null, android.graphics.Typeface.BOLD);
        b.setTextSize(12);
        GridLayout.LayoutParams lp = new GridLayout.LayoutParams();
        lp.width = 0;
        lp.columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1, 1f);
        int m = (int) (4 * getResources().getDisplayMetrics().density);
        lp.setMargins(m, m, m, m);
        b.setLayoutParams(lp);
        b.setOnClickListener(v -> go.run());
        grid.addView(b);
    }
}
