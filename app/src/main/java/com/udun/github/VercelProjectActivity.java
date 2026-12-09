package com.udun.github;

import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.widget.ImageButton;
import android.widget.ListView;
import android.widget.TextView;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * Satu project Vercel: tab ENV (lihat / tambah / edit / hapus Environment Variable) dan
 * tab DEPLOY (daftar deployment, log build, log runtime, redeploy).
 * Intent extra: "id", "name", "sub".
 */
public class VercelProjectActivity extends VercelBase {

    private String pid;
    private String pname;
    private ListView list;
    private TextView empty;
    private ImageButton addBtn;
    private android.widget.Button tabEnv;
    private android.widget.Button tabDeploy;

    private String tab = "env";
    private List<VercelEnv> envs = new ArrayList<>();
    private List<VercelDeploy> deploys = new ArrayList<>();
    private boolean started = false;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (!Api.loggedIn()) {
            goLogin();
            return;
        }
        pid = getIntent() == null ? null : getIntent().getStringExtra("id");
        if (pid == null) {
            finish();
            return;
        }
        String n = getIntent().getStringExtra("name");
        pname = n == null ? pid : n;
        setContentView(R.layout.activity_vercel_project);

        list = findViewById(R.id.list);
        empty = findViewById(R.id.empty);
        addBtn = findViewById(R.id.addBtn);
        tabEnv = findViewById(R.id.tabEnv);
        tabDeploy = findViewById(R.id.tabDeploy);
        list.setEmptyView(empty);
        ((TextView) findViewById(R.id.title)).setText(pname);
        String sub = getIntent().getStringExtra("sub");
        sub = sub == null ? "" : sub;
        ((TextView) findViewById(R.id.sub)).setText(sub.isEmpty() ? pid : sub);

        findViewById(R.id.backBtn).setOnClickListener(v -> finish());
        addBtn.setOnClickListener(v -> addEnv());
        tabEnv.setOnClickListener(v -> select("env"));
        tabDeploy.setOnClickListener(v -> select("deploy"));
        list.setOnItemClickListener((parent, view, pos, id) -> {
            if ("env".equals(tab)) {
                if (pos >= 0 && pos < envs.size()) envMenu(envs.get(pos));
            } else {
                if (pos >= 0 && pos < deploys.size()) deployMenu(deploys.get(pos));
            }
        });
        select("env");
    }

    @Override
    protected void onResume() {
        super.onResume();
        // Balik dari layar log: status deployment mungkin sudah berubah.
        if (started && "deploy".equals(tab) && Api.loggedIn()) loadDeploys();
        started = true;
    }

    private void select(String t) {
        tab = t;
        tabEnv.setAlpha("env".equals(t) ? 1f : 0.5f);
        tabDeploy.setAlpha("deploy".equals(t) ? 1f : 0.5f);
        addBtn.setVisibility("env".equals(t) ? View.VISIBLE : View.GONE);
        empty.setText("env".equals(t)
                ? "Belum ada Environment Variable.\nTekan + untuk menambah."
                : "Belum ada deployment.");
        if ("env".equals(t)) loadEnv();
        else loadDeploys();
    }

    /* ---------------------------- Environment ---------------------------- */

    private String targetsText(VercelEnv e) {
        StringBuilder t = new StringBuilder();
        for (String s : e.targets) {
            String v;
            switch (s) {
                case "production": v = "Prod"; break;
                case "preview": v = "Preview"; break;
                case "development": v = "Dev"; break;
                default: v = s; break;
            }
            if (t.length() > 0) t.append(" · ");
            t.append(v);
        }
        if (t.length() == 0) t.append("custom env");
        return !e.gitBranch.isEmpty() ? t + " · branch " + e.gitBranch : t.toString();
    }

    private void loadEnv() {
        vtask(() -> Api.vercelEnvs(pid), r -> {
            if (!"env".equals(tab)) return;
            final List<VercelEnv> sorted = new ArrayList<>(r);
            Collections.sort(sorted, (a, b) -> a.key.toLowerCase(java.util.Locale.ROOT)
                    .compareTo(b.key.toLowerCase(java.util.Locale.ROOT)));
            envs = sorted;
            ArrayList<VRow> rows = new ArrayList<>();
            for (int i = 0; i < sorted.size(); i++) {
                VercelEnv e = sorted.get(i);
                rows.add(new VRow(
                        "#" + String.format("%02d", i + 1),
                        e.key,
                        targetsText(e),
                        e.type.toUpperCase(java.util.Locale.ROOT).isEmpty() ? "-" : e.type.toUpperCase(java.util.Locale.ROOT),
                        "sensitive".equals(e.type) ? VStyle.INK : VStyle.LINE));
            }
            list.setAdapter(rowAdapter(rows));
        });
    }

    private void envMenu(final VercelEnv e) {
        iconMenu(e.key, Arrays.asList(
                        new android.util.Pair<>(R.drawable.ic_lock, "Lihat nilai"),
                        new android.util.Pair<>(R.drawable.ic_edit, "Edit nilai"),
                        new android.util.Pair<>(R.drawable.ic_globe, "Ubah environment (Prod / Preview / Dev)"),
                        new android.util.Pair<>(R.drawable.ic_trash, "Hapus variabel")),
                w -> {
                    if (w == 0) showValue(e);
                    else if (w == 1) editValue(e);
                    else if (w == 2) editTargets(e);
                    else confirm("Hapus " + e.key, "Variabel dihapus dari Vercel. Deployment yang sedang jalan tetap pakai nilai lamanya sampai di-redeploy.", "Hapus", () ->
                            vtask(() -> {
                                Api.vercelDeleteEnv(pid, e.id);
                                return null;
                            }, x -> {
                                toast(e.key + " dihapus");
                                loadEnv();
                                offerRedeploy();
                            }));
                }).show();
    }

    private void showValue(final VercelEnv e) {
        vtask(() -> Api.vercelEnvValue(pid, e.id), v -> {
            if (!v.readable) {
                new AlertDialog.Builder(VercelProjectActivity.this).setTitle(e.key)
                        .setMessage("Variabel bertipe " + e.type + ": nilainya sengaja ga bisa dibaca lagi (aturan Vercel). Kamu masih bisa menimpanya lewat Edit nilai.")
                        .setPositiveButton("OK", null).show();
            } else {
                new AlertDialog.Builder(VercelProjectActivity.this).setTitle(e.key)
                        .setMessage(v.value.isEmpty() ? "(kosong)" : v.value)
                        .setPositiveButton("Tutup", null)
                        .setNeutralButton("Salin", (d, w) -> copyText(e.key, v.value))
                        .show();
            }
        });
    }

    private void editValue(final VercelEnv e) {
        vtask(() -> Api.vercelEnvValue(pid, e.id), v -> askLong(
                "Edit " + e.key,
                v.readable ? "Nilai" : "Nilai baru",
                v.readable ? v.value : "",
                v.readable ? null : "Nilai lama ga bisa dilihat (tipe " + e.type + "). Isi nilai baru untuk menimpanya.",
                false, null,
                text -> {
                    if (!v.readable && text.isEmpty()) {
                        toast("Ga ada yang diubah");
                        return;
                    }
                    vtask(() -> {
                        Api.vercelEditEnv(pid, e.id, text, e.targets);
                        return null;
                    }, x -> {
                        toast(e.key + " disimpan");
                        loadEnv();
                        offerRedeploy();
                    });
                }));
    }

    private void editTargets(final VercelEnv e) {
        pickTargets("Berlaku di…", new java.util.HashSet<>(e.targets), sel ->
                vtask(() -> {
                    Api.vercelEditEnv(pid, e.id, null, sel);
                    return null;
                }, x -> {
                    toast("Environment " + e.key + " diubah");
                    loadEnv();
                    offerRedeploy();
                }));
    }

    private interface TargetsOk {
        void ok(List<String> sel);
    }

    private void pickTargets(String title, java.util.Set<String> initial, TargetsOk onOk) {
        final String[] names = {"Production", "Preview", "Development"};
        final String[] keys = {"production", "preview", "development"};
        final boolean[] checked = {initial.contains(keys[0]), initial.contains(keys[1]), initial.contains(keys[2])};
        new AlertDialog.Builder(this).setTitle(title)
                .setMultiChoiceItems(names, checked, (d, i, on) -> checked[i] = on)
                .setPositiveButton("OK", (d, w) -> {
                    ArrayList<String> sel = new ArrayList<>();
                    for (int i = 0; i < 3; i++) {
                        if (checked[i]) sel.add(keys[i]);
                    }
                    if (sel.isEmpty()) toast("Pilih minimal satu environment");
                    else onOk.ok(sel);
                })
                .setNegativeButton("Batal", null)
                .show();
    }

    private interface TypeOk {
        void ok(String type);
    }

    private void pickType(final List<String> targets, final TypeOk onPick) {
        final ArrayList<String[]> opts = new ArrayList<>();
        opts.add(new String[]{"encrypted", "Encrypted (disarankan, nilai masih bisa dilihat di app)"});
        // Vercel menolak "sensitive" untuk Development.
        if (!targets.contains("development")) {
            opts.add(new String[]{"sensitive", "Sensitive (nilai ga bisa dilihat lagi)"});
        }
        opts.add(new String[]{"plain", "Plain (terlihat jelas di dashboard Vercel)"});
        ArrayList<android.util.Pair<Integer, String>> entries = new ArrayList<>();
        for (String[] o : opts) {
            entries.add(new android.util.Pair<>(
                    "sensitive".equals(o[0]) ? R.drawable.ic_lock : R.drawable.ic_file, o[1]));
        }
        iconMenu("Tipe variabel", entries, w -> onPick.ok(opts.get(w)[0])).show();
    }

    private void addEnv() {
        askText("Variabel baru", "NAMA_VARIABEL", key -> {
            if (!key.matches("^[A-Za-z_][A-Za-z0-9_]*$")) {
                toast("Nama cuma boleh huruf, angka, underscore, dan ga boleh diawali angka");
                return;
            }
            boolean exists = false;
            for (VercelEnv e : envs) {
                if (e.key.equals(key)) {
                    exists = true;
                    break;
                }
            }
            final Runnable proceed = () -> askLong("Nilai untuk " + key, "Isi nilai", "", null, false, null,
                    value -> pickTargets("Berlaku di…", new java.util.HashSet<>(Arrays.asList("production", "preview", "development")),
                            sel -> pickType(sel, type -> vtask(() -> {
                                Api.vercelAddEnv(pid, key, value, sel, type);
                                return null;
                            }, x -> {
                                toast(key + " disimpan");
                                loadEnv();
                                offerRedeploy();
                            }))));
            if (exists) {
                confirm(key + " sudah ada", "Kalau environment-nya sama, nilai lama ditimpa. Lanjut?", "Lanjut", proceed);
            } else {
                proceed.run();
            }
        });
    }

    /** Env baru cuma berlaku di deployment berikutnya, jadi tawarkan build ulang. */
    private void offerRedeploy() {
        confirm("Redeploy sekarang?",
                "Perubahan env baru berlaku di deployment berikutnya, bukan yang sedang jalan. Build ulang deployment terakhir yang READY?",
                "Redeploy", this::redeployLatest);
    }

    private void redeployLatest() {
        vtask(() -> {
            List<VercelDeploy> d = Api.vercelDeployments(pid);
            VercelDeploy pick = null;
            for (VercelDeploy x : d) {
                if ("READY".equals(x.state) && "production".equals(x.target)) {
                    pick = x;
                    break;
                }
            }
            if (pick == null) {
                for (VercelDeploy x : d) {
                    if ("READY".equals(x.state)) {
                        pick = x;
                        break;
                    }
                }
            }
            if (pick == null) return null;
            return Api.vercelRedeploy(pick.id, pname, "production".equals(pick.target));
        }, id -> {
            if (id == null) {
                toast("Belum ada deployment READY untuk di-redeploy");
            } else {
                toast("Redeploy dimulai");
                select("deploy");
            }
        });
    }

    /* ----------------------------- Deployment ---------------------------- */

    private void loadDeploys() {
        vtask(() -> Api.vercelDeployments(pid), r -> {
            if (!"deploy".equals(tab)) return;
            deploys = r;
            ArrayList<VRow> rows = new ArrayList<>();
            for (int i = 0; i < r.size(); i++) {
                VercelDeploy d = r.get(i);
                String name = !d.commit.isEmpty() ? d.commit : (!d.url.isEmpty() ? d.url : d.id);
                ArrayList<String> parts = new ArrayList<>();
                if (!d.branch.isEmpty()) parts.add(d.branch);
                if (!d.target.isEmpty()) parts.add(d.target);
                if (d.createdAt > 0) parts.add(Fmt.dateTime(d.createdAt));
                StringBuilder sub = new StringBuilder();
                for (int k = 0; k < parts.size(); k++) {
                    if (k > 0) sub.append(" · ");
                    sub.append(parts.get(k));
                }
                rows.add(new VRow("#" + String.format("%02d", i + 1), name, sub.toString(),
                        VercelUi.stateLabel(d.state), VercelUi.stateStyle(d.state)));
            }
            list.setAdapter(rowAdapter(rows));
        });
    }

    private void deployMenu(final VercelDeploy d) {
        String name = !d.commit.isEmpty() ? d.commit : (!d.url.isEmpty() ? d.url : d.id);
        iconMenu(name, Arrays.asList(
                        new android.util.Pair<>(R.drawable.ic_file, "Log build"),
                        new android.util.Pair<>(R.drawable.ic_report, "Log runtime (request & error)"),
                        new android.util.Pair<>(R.drawable.ic_upload, "Redeploy deployment ini"),
                        new android.util.Pair<>(R.drawable.ic_globe, "Buka di browser")),
                w -> {
                    if (w == 0) openLog("build", d);
                    else if (w == 1) openLog("runtime", d);
                    else if (w == 2) {
                        confirm("Redeploy", "Build ulang dengan setting & env yang sekarang. Lanjut?", "Redeploy", () ->
                                vtask(() -> Api.vercelRedeploy(d.id, pname, "production".equals(d.target)), x -> {
                                    toast("Redeploy dimulai");
                                    loadDeploys();
                                }));
                    } else {
                        openBrowser(d);
                    }
                }).show();
    }

    private void openLog(String mode, VercelDeploy d) {
        String name = !d.commit.isEmpty() ? d.commit : (!d.url.isEmpty() ? d.url : d.id);
        startActivity(new Intent(this, VercelLogActivity.class)
                .putExtra("mode", mode).putExtra("project", pid).putExtra("dep", d.id)
                .putExtra("state", d.state).putExtra("title", name));
    }

    private void openBrowser(VercelDeploy d) {
        // URL deployment dari server cuma hostname; pastikan bentuknya wajar sebelum dibuka.
        if (!d.url.matches("^[A-Za-z0-9.-]{3,200}$")) {
            toast("URL deployment ga tersedia");
            return;
        }
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("https://" + d.url)));
        } catch (Exception e) {
            toast("Ga ada aplikasi browser");
        }
    }
}
