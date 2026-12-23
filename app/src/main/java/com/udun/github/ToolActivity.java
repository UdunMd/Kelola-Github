package com.udun.github;

import android.content.Intent;
import android.graphics.Typeface;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;

import java.util.List;

/**
 * Dasar halaman fitur v1.35: layout activity_tool.xml + pembangun UI ringkas
 * (kartu, tombol, baris info, label seksi, input). Semua halaman fitur baru
 * extend ini supaya kodenya pendek dan gayanya konsisten (tema manga).
 */
abstract class ToolActivity extends BaseActivity {

    protected LinearLayout content;
    protected TextView subtitle;
    protected TextView empty;
    protected String owner;
    protected String repoName;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (!Api.loggedIn()) {
            goLogin();
            return;
        }
        Intent i = getIntent();
        owner = i == null ? null : i.getStringExtra("owner");
        repoName = i == null ? null : i.getStringExtra("name");
        setContentView(R.layout.activity_tool);
        content = findViewById(R.id.toolContent);
        empty = findViewById(R.id.toolEmpty);
        subtitle = findViewById(R.id.toolSubtitle);
        ((TextView) findViewById(R.id.toolTitle)).setText(title());
        findViewById(R.id.backBtn).setOnClickListener(v -> finish());
        findViewById(R.id.refreshBtn).setOnClickListener(v -> onRefresh());
        if (owner != null && repoName != null) {
            subtitle.setText(owner + "/" + repoName);
        }
        build();
        load();
    }

    /** Judul besar di header. */
    protected abstract String title();

    /** Susun skeleton UI (dipanggil sekali di onCreate). */
    protected void build() {
    }

    /** Muat data (dipanggil onCreate & tombol SEGARKAN). */
    protected void load() {
    }

    protected void onRefresh() {
        load();
    }

    /* ------------------------------ UI helpers ------------------------------ */

    protected LinearLayout card() {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) (12 * getResources().getDisplayMetrics().density);
        c.setPadding(pad, pad, pad, pad);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        int m = (int) (5 * getResources().getDisplayMetrics().density);
        lp.setMargins(0, m, 0, m);
        c.setLayoutParams(lp);
        c.setBackgroundResource(R.drawable.bg_panel);
        return c;
    }

    protected TextView text(String value, boolean bold, float sp, int colorRes) {
        TextView t = new TextView(this);
        t.setText(value);
        t.setTextSize(sp);
        t.setTextColor(ContextCompat.getColor(this, colorRes));
        if (bold) t.setTypeface(null, Typeface.BOLD);
        return t;
    }

    protected TextView section(String label) {
        TextView t = new TextView(this);
        t.setText(label);
        t.setTypeface(null, Typeface.BOLD);
        t.setTextSize(12);
        t.setTextColor(ContextCompat.getColor(this, R.color.ink));
        int m = (int) (10 * getResources().getDisplayMetrics().density);
        t.setPadding(m, m, 0, (int) (2 * getResources().getDisplayMetrics().density));
        return t;
    }

    /** Tombol gaya manga: paper ( outline ) atau ink (solid). */
    protected TextView button(String label, boolean solid, Runnable onClick) {
        TextView b = new TextView(this);
        b.setText(label);
        b.setGravity(Gravity.CENTER);
        b.setTypeface(null, Typeface.BOLD);
        b.setTextSize(12);
        int pad = (int) (10 * getResources().getDisplayMetrics().density);
        b.setPadding(pad, pad, pad, pad);
        b.setBackgroundResource(solid ? R.drawable.bg_btn_ink : R.drawable.bg_btn_paper);
        b.setTextColor(ContextCompat.getColor(this, solid ? R.color.white : R.color.ink));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        int m = (int) (4 * getResources().getDisplayMetrics().density);
        lp.setMargins(m, m, m, m);
        b.setLayoutParams(lp);
        b.setOnClickListener(v -> {
            buzz();
            onClick.run();
        });
        return b;
    }

    /** Baris tombol berisi 1-3 tombol sama lebar. */
    protected LinearLayout buttonRow(TextView... buttons) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        for (TextView b : buttons) row.addView(b);
        return row;
    }

    /** Baris daftar sederhana (monospace, dua teks) dengan aksi ketukan. */
    protected LinearLayout row(String main, String sub, Runnable onClick) {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) (12 * getResources().getDisplayMetrics().density);
        r.setPadding(pad, pad / 2, pad, pad / 2);
        r.setBackgroundResource(R.drawable.bg_panel);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        int m = (int) (4 * getResources().getDisplayMetrics().density);
        lp.setMargins(0, m, 0, m);
        r.setLayoutParams(lp);
        TextView t1 = text(main, true, 13, R.color.ink);
        t1.setTypeface(Typeface.MONOSPACE);
        r.addView(t1);
        if (sub != null && !sub.isEmpty()) {
            TextView t2 = text(sub, false, 11, R.color.ink_soft);
            t2.setTypeface(Typeface.MONOSPACE);
            r.addView(t2);
        }
        if (onClick != null) r.setOnClickListener(v -> {
            buzz();
            onClick.run();
        });
        return r;
    }

    /** Kotak input 1 baris. */
    protected EditText input(String hint, String initial, boolean singleLine) {
        EditText et = new EditText(this);
        et.setHint(hint);
        et.setText(initial);
        et.setTextSize(13);
        et.setTextColor(ContextCompat.getColor(this, R.color.ink));
        et.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        if (!singleLine) et.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        et.setBackgroundResource(R.drawable.bg_input);
        int pad = (int) (10 * getResources().getDisplayMetrics().density);
        et.setPadding(pad, pad / 2, pad, pad / 2);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        int m = (int) (4 * getResources().getDisplayMetrics().density);
        lp.setMargins(0, m, 0, m);
        et.setLayoutParams(lp);
        return et;
    }

    /** Tampilkan empty state vs konten. */
    protected void showEmpty(String msg) {
        empty.setText(msg);
        empty.setVisibility(View.VISIBLE);
        findViewById(R.id.toolScroll).setVisibility(View.GONE);
    }

    protected void showContent() {
        empty.setVisibility(View.GONE);
        findViewById(R.id.toolScroll).setVisibility(View.VISIBLE);
    }

    /** Dialog monospace buat lihat isi teks panjang (kode / markdown / JSON). */
    protected void showTextDialog(String title, String body) {
        TextView tv = new TextView(this);
        tv.setText(body);
        tv.setTypeface(Typeface.MONOSPACE);
        tv.setTextSize(12);
        tv.setTextColor(ContextCompat.getColor(this, R.color.ink));
        int pad = (int) (18 * getResources().getDisplayMetrics().density);
        tv.setPadding(pad, pad, pad, 0);
        android.widget.ScrollView sc = new android.widget.ScrollView(this);
        sc.addView(tv);
        new androidx.appcompat.app.AlertDialog.Builder(this)
                .setTitle(title)
                .setView(sc)
                .setPositiveButton("Tutup", null)
                .show();
    }

    /** Buka file teks di editor bawaan (re-charge konteks repo). */
    protected void openInEditor(String path) {
        startActivity(new Intent(this, EditorActivity.class)
                .putExtra("owner", owner).putExtra("name", repoName)
                .putExtra("path", path));
    }
}
