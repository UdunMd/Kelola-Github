package com.udun.github;

import android.content.Intent;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * v1.33 — Security Center:
 * • Audit izin token GitHub (scope, jenis token, tingkat risiko + rekomendasi)
 * • Riwayat aktivitas akun (event terbaru — kenali yang bukan kamu)
 * • Pemeriksaan konfigurasi server (pass / warn / info + cara memperbaiki)
 * • Peringatan secret/credential terekspos (pindai isi repo)
 */
public class SecurityActivity extends BaseActivity {

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (!Api.loggedIn()) {
            goLogin();
            return;
        }
        setContentView(R.layout.activity_security);
        findViewById(R.id.backBtn).setOnClickListener(v -> finish());
        findViewById(R.id.refreshBtn).setOnClickListener(v -> load());
        findViewById(R.id.scanBtn).setOnClickListener(v -> pickRepoAndScan());
        load();
    }

    private void load() {
        busy(true);
        POOL.execute(() -> {
            SecurityAudit a = null;
            Exception err = null;
            try {
                a = Api.securityAudit();
            } catch (Exception e) {
                err = e;
            }
            final SecurityAudit res = a;
            final Exception e = err;
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                busy(false);
                if (e != null) {
                    onError(e);
                    return;
                }
                paint(res);
            });
        });
    }

    private void paint(SecurityAudit a) {
        // ---- token audit ----
        TokenAudit t = a.token;
        ((TextView) findViewById(R.id.tokenUser)).setText(t.user.isEmpty() ? "-" : "@" + t.user);
        TextView risk = findViewById(R.id.tokenRisk);
        risk.setText(("tinggi".equals(t.risk) ? "RISIKO TINGGI" : "sedang".equals(t.risk) ? "RISIKO SEDANG" : "RISIKO RENDAH")
                + (t.twoFactor ? " · 2FA ✓" : ""));
        risk.setBackgroundResource("tinggi".equals(t.risk) ? R.drawable.bg_chip_ink
                : "sedang".equals(t.risk) ? R.drawable.bg_chip_line : R.drawable.bg_chip_line);
        risk.setTextColor("tinggi".equals(t.risk) ? getColor(R.color.white) : getColor(R.color.ink));

        ((TextView) findViewById(R.id.tokenInfo)).setText(
                "token " + t.tokenType + " · 2FA " + (t.twoFactor ? "aktif ✓" : "TIDAK AKTIF ✗"));

        StringBuilder scopes = new StringBuilder("scope: ");
        if (t.scopes.isEmpty()) scopes.append("(fine-grained — per izin)");
        else for (int i = 0; i < t.scopes.size(); i++) scopes.append(i > 0 ? ", " : "").append(t.scopes.get(i));
        ((TextView) findViewById(R.id.tokenScopes)).setText(scopes);

        StringBuilder recs = new StringBuilder();
        for (int i = 0; i < t.recommendations.size(); i++) {
            if (recs.length() > 0) recs.append('\n');
            recs.append("• ").append(t.recommendations.get(i));
        }
        ((TextView) findViewById(R.id.tokenRecs)).setText(recs.length() == 0 ? "-" : recs);

        // ---- cek konfigurasi ----
        LinearLayout box = findViewById(R.id.checksBox);
        box.removeAllViews();
        int warn = 0;
        for (SecCheck c : a.checks) {
            box.addView(checkRow(c));
            if ("warn".equals(c.level)) warn++;
        }
        if (warn == 0) {
            TextView ok = new TextView(this);
            ok.setText("Semua pemeriksaan lolos ✓");
            ok.setTextSize(12);
            ok.setTextColor(getColor(R.color.ink_soft));
            ok.setPadding((int) (12 * getResources().getDisplayMetrics().density), 8, 12, 8);
            ok.setBackgroundResource(R.drawable.bg_panel);
            box.addView(ok);
        }

        // ---- riwayat aktivitas ----
        StringBuilder act = new StringBuilder();
        if (a.activity.isEmpty()) act.append("Belum ada event yang bisa dibaca.");
        for (SecEvent ev : a.activity) {
            if (act.length() > 0) act.append('\n');
            act.append(Fmt.dateTime(ev.ts)).append(" · ").append(ev.text)
                    .append(ev.repo.isEmpty() ? "" : " · " + ev.repo)
                    .append(ev.publik ? "" : " (privat)");
        }
        ((TextView) findViewById(R.id.activityText)).setText(act);
    }

    /** Satu baris hasil cek konfigurasi: badge pass/warn/info + judul + detail + cara perbaikan. */
    private View checkRow(SecCheck c) {
        float dp = getResources().getDisplayMetrics().density;
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setBackgroundResource(R.drawable.bg_panel);
        row.setPadding((int) (12 * dp), (int) (10 * dp), (int) (12 * dp), (int) (10 * dp));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = (int) (6 * dp);
        row.setLayoutParams(lp);

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        TextView badge = new TextView(this);
        badge.setText("warn".equals(c.level) ? "PERIKSA" : "info".equals(c.level) ? "INFO" : "PASS");
        badge.setTextSize(10);
        badge.setPadding((int) (8 * dp), (int) (2 * dp), (int) (8 * dp), (int) (2 * dp));
        badge.setBackgroundResource("warn".equals(c.level) ? R.drawable.bg_chip_ink : R.drawable.bg_chip_line);
        badge.setTextColor("warn".equals(c.level) ? getColor(R.color.white) : getColor(R.color.ink));
        top.addView(badge);
        TextView title = new TextView(this);
        title.setText("  " + c.title);
        title.setTextSize(14);
        title.setTypeface(null, android.graphics.Typeface.BOLD);
        title.setTextColor(getColor(R.color.ink));
        top.addView(title);
        row.addView(top);

        TextView detail = new TextView(this);
        detail.setText(c.detail);
        detail.setTextSize(12);
        detail.setTextColor(getColor(R.color.ink));
        detail.setPadding(0, (int) (4 * dp), 0, 0);
        row.addView(detail);

        if (c.fix != null && !c.fix.isEmpty()) {
            TextView fix = new TextView(this);
            fix.setText("→ " + c.fix);
            fix.setTextSize(12);
            fix.setTypeface(null, android.graphics.Typeface.ITALIC);
            fix.setTextColor(getColor(R.color.ink_soft));
            fix.setPadding(0, (int) (2 * dp), 0, 0);
            row.addView(fix);
        }
        return row;
    }

    /* ---------------------- pindai secret per repo ---------------------- */

    private void pickRepoAndScan() {
        task(() -> Api.repos(), rs -> {
            if (rs.isEmpty()) {
                toast("Daftar repo kosong");
                return;
            }
            List<android.util.Pair<Integer, String>> entries = new ArrayList<>();
            for (Repo r : rs) entries.add(new android.util.Pair<>(R.drawable.ic_folder, r.fullName));
            iconMenu("Pindai secret di repo mana?", entries, w -> {
                Repo r = rs.get(w);
                startScan(r.owner(), r.name);
            }).show();
        });
    }

    private void startScan(String owner, String name) {
        task(() -> Api.secretScan(owner, name, 2), jobId ->
                runJob(jobId, "Pindai secret " + name, j -> {
                    List<SecretFinding> fs = Api.scanFindings(j);
                    showScanResult(owner + "/" + name, j, fs);
                }));
    }

    private void showScanResult(String repo, Job j, List<SecretFinding> fs) {
        if ("error".equals(j.status)) {
            showJobSummary(j);
            return;
        }
        int tinggi = 0, sedang = 0;
        for (SecretFinding f : fs) {
            if ("tinggi".equals(f.severity)) tinggi++;
            else sedang++;
        }
        StringBuilder sb = new StringBuilder(fs.isEmpty()
                ? "Aman: tidak ada dugaan secret yang terdeteksi."
                : "Ditemukan " + fs.size() + " dugaan secret (tinggi " + tinggi + ", sedang " + sedang + ")."
                + "\nSegera rotasi kunci yang bocor & hapus dari repo.");
        int shown = Math.min(fs.size(), 15);
        for (int i = 0; i < shown; i++) {
            SecretFinding f = fs.get(i);
            sb.append("\n\n").append("tinggi".equals(f.severity) ? "⛔" : "⚠")
                    .append(' ').append(f.label).append('\n')
                    .append(f.path).append(':').append(f.line).append('\n')
                    .append(f.snippet.isEmpty() ? "" : f.snippet + "\n");
        }
        if (fs.size() > shown) sb.append("\n… dan ").append(fs.size() - shown).append(" lagi.");
        new androidx.appcompat.app.AlertDialog.Builder(this)
                .setTitle("Pindai secret — " + repo)
                .setMessage(sb.toString())
                .setPositiveButton("OK", null)
                .show();
    }
}
