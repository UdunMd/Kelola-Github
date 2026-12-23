package com.udun.github;

import android.os.Bundle;
import android.view.View;
import android.widget.CheckBox;
import android.widget.CompoundButton;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.Nullable;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * v1.33 — Workflow Automation per repo:
 * • Auto deploy  : commit/push → project Vercel di-redeploy otomatis.
 * • Auto build   : commit/push → workflow build (APK) di-dispatch.
 * • Jadwal       : workflow dijalankan tiap interval (5 menit s.d. 7 hari).
 * • Notifikasi   : build/otomasi gagal → notifikasi Android.
 *
 * Semua perubahan tersimpan langsung di server (PATCH per komponen).
 * Dispatch tetap pakai token session aktif — server tidak menyimpan token.
 */
public class AutomationActivity extends BaseActivity {

    private String owner;
    private String repoName;
    private AutomationInfo info;
    private boolean loading = false; // jangan balik pantau perubahan user saat mengisi UI

    private CheckBox cbDeploy;
    private TextView deployProject;
    private CheckBox cbBuild;
    private TextView buildWf;
    private CheckBox cbNotify;
    private LinearLayout schedBox;

    private final CompoundButton.OnCheckedChangeListener silent = (b, on) -> { };

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (!Api.loggedIn()) {
            goLogin();
            return;
        }
        owner = getIntent() == null ? null : getIntent().getStringExtra("owner");
        repoName = getIntent() == null ? null : getIntent().getStringExtra("name");
        if (owner == null || repoName == null) {
            finish();
            return;
        }
        setContentView(R.layout.activity_automation);
        ((TextView) findViewById(R.id.repoLabel)).setText(owner + "/" + repoName);

        cbDeploy = findViewById(R.id.cbDeploy);
        deployProject = findViewById(R.id.deployProject);
        cbBuild = findViewById(R.id.cbBuild);
        buildWf = findViewById(R.id.buildWf);
        cbNotify = findViewById(R.id.cbNotify);
        schedBox = findViewById(R.id.schedBox);

        findViewById(R.id.backBtn).setOnClickListener(v -> finish());
        findViewById(R.id.refreshBtn).setOnClickListener(v -> load());
        findViewById(R.id.pickProjectBtn).setOnClickListener(v -> pickProject());
        findViewById(R.id.pickWfBtn).setOnClickListener(v -> pickWorkflow());
        findViewById(R.id.addSchedBtn).setOnClickListener(v -> addScheduleFlow());
        findViewById(R.id.testBtn).setOnClickListener(v -> testNow());

        // toggle = simpan langsung
        cbDeploy.setOnCheckedChangeListener((b, on) -> update("autoDeploy", new AutoPatch(on, null)));
        cbBuild.setOnCheckedChangeListener((b, on) -> update("autoBuild", new AutoPatch(on, null)));
        cbNotify.setOnCheckedChangeListener((b, on) -> update("notifyFail", on));

        load();
    }

    /** Nilai patch yang sedang dipilih user (workflow/branch/project). */
    private static final class AutoPatch {
        final Boolean on;
        final String value;
        AutoPatch(Boolean on, String value) {
            this.on = on;
            this.value = value;
        }
    }

    private void load() {
        busy(true);
        task(() -> Api.automationInfo(owner, repoName), i -> {
            busy(false);
            info = i;
            paint();
        });
    }

    private AutoSettings cur() {
        return info != null ? info.settings : null;
    }

    private void paint() {
        loading = true;
        AutoSettings s = cur();
        cbDeploy.setOnCheckedChangeListener(silent);
        cbBuild.setOnCheckedChangeListener(silent);
        cbNotify.setOnCheckedChangeListener(silent);

        cbDeploy.setChecked(s != null && s.autoDeployOn);
        String proj = s != null && !s.autoDeployProject.isEmpty() ? s.autoDeployProject : "(otomatis: project yang cocok / pertama)";
        deployProject.setText("project: " + proj + (info.vercelConnected ? "" : "\n⚠ Vercel belum tersambung — sambungkan dulu di halaman VERCEL."));
        cbBuild.setChecked(s != null && s.autoBuildOn);
        buildWf.setText(s != null && !s.autoBuildWorkflow.isEmpty()
                ? "workflow: " + s.autoBuildWorkflow + (s.autoBuildBranch.isEmpty() ? "" : " · branch " + s.autoBuildBranch)
                : "workflow: belum dipilih");
        cbNotify.setChecked(s == null || s.notifyFail);

        cbDeploy.setOnCheckedChangeListener((b, on) -> update("autoDeploy", new AutoPatch(on, null)));
        cbBuild.setOnCheckedChangeListener((b, on) -> update("autoBuild", new AutoPatch(on, null)));
        cbNotify.setOnCheckedChangeListener((b, on) -> update("notifyFail", on));

        paintSchedules();
        loading = false;
    }

    private void paintSchedules() {
        schedBox.removeAllViews();
        AutoSettings s = cur();
        List<AutoSchedule> list = s == null ? new ArrayList<>() : s.schedules;
        if (list.isEmpty()) {
            TextView none = new TextView(this);
            none.setText("Belum ada jadwal.");
            none.setTextSize(12);
            none.setTextColor(getColor(R.color.ink_soft));
            schedBox.addView(none);
            return;
        }
        for (AutoSchedule sc : list) schedBox.addView(schedRow(sc));
    }

    private View schedRow(AutoSchedule sc) {
        float dp = getResources().getDisplayMetrics().density;
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setBackgroundResource(R.drawable.bg_input);
        row.setPadding((int) (10 * dp), (int) (8 * dp), (int) (10 * dp), (int) (8 * dp));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = (int) (6 * dp);
        row.setLayoutParams(lp);

        TextView t1 = new TextView(this);
        t1.setText((sc.enabled ? "● " : "○ ") + sc.name + " — " + sc.workflow
                + (sc.branch.isEmpty() ? "" : " @" + sc.branch));
        t1.setTypeface(null, android.graphics.Typeface.BOLD);
        t1.setTextSize(13);
        t1.setTextColor(getColor(R.color.ink));
        row.addView(t1);

        TextView t2 = new TextView(this);
        t2.setText("tiap " + Fmt.interval(sc.intervalMin) + " · " + sc.lastStatus
                + (sc.lastRunAt > 0 ? " · terakhir " + Fmt.dateTime(sc.lastRunAt) : ""));
        t2.setTextSize(11);
        t2.setTextColor(getColor(R.color.ink_soft));
        row.addView(t2);

        LinearLayout btns = new LinearLayout(this);
        btns.setOrientation(LinearLayout.HORIZONTAL);
        android.widget.Button tog = new android.widget.Button(this);
        tog.setText(sc.enabled ? "MATIKAN" : "NYALAKAN");
        tog.setTextSize(11);
        tog.setPadding((int) (8 * dp), 0, (int) (8 * dp), 0);
        tog.setOnClickListener(v -> {
            try {
                JSONObject p = new JSONObject().put("toggleSchedule",
                        new JSONObject().put("id", sc.id).put("enabled", !sc.enabled));
                task(() -> Api.automationUpdate(owner, repoName, p), s -> {
                    if (info != null && s != null) info = new AutomationInfo(info.repo, s, info.workflows, info.vercelProjects, info.vercelConnected);
                    toast(sc.enabled ? "Jadwal dimatikan" : "Jadwal dinyalakan");
                    paintSchedules();
                });
            } catch (Exception e) {
                onError(e);
            }
        });
        btns.addView(tog);
        android.widget.Button del = new android.widget.Button(this);
        del.setText("HAPUS");
        del.setTextSize(11);
        del.setPadding((int) (8 * dp), 0, (int) (8 * dp), 0);
        del.setOnClickListener(v -> confirm("Hapus jadwal", "Hapus jadwal \"" + sc.name + "\"?", "Hapus", () -> {
            try {
                JSONObject p = new JSONObject().put("removeSchedule", sc.id);
                task(() -> Api.automationUpdate(owner, repoName, p), s -> {
                    if (info != null && s != null) info = new AutomationInfo(info.repo, s, info.workflows, info.vercelProjects, info.vercelConnected);
                    toast("Jadwal dihapus");
                    paintSchedules();
                });
            } catch (Exception e) {
                onError(e);
            }
        }));
        btns.addView(del);
        row.addView(btns);
        return row;
    }

    /* ------------------------------ aksi ------------------------------ */

    private void update(String key, Object value) {
        if (loading) return;
        try {
            JSONObject patch = new JSONObject();
            if ("notifyFail".equals(key)) {
                patch.put("notifyFail", (Boolean) value);
            } else {
                JSONObject inner = new JSONObject();
                AutoPatch ap = (AutoPatch) value;
                if (ap.on != null) inner.put("on", ap.on);
                patch.put(key, inner);
            }
            task(() -> Api.automationUpdate(owner, repoName, patch), s -> {
                if (info != null && s != null) info = new AutomationInfo(info.repo, s, info.workflows, info.vercelProjects, info.vercelConnected);
                toast("Tersimpan");
            });
        } catch (Exception e) {
            onError(e);
        }
    }

    /** Pilih project Vercel untuk auto deploy (kosong = otomatis). */
    private void pickProject() {
        List<android.util.Pair<Integer, String>> entries = new ArrayList<>();
        entries.add(new android.util.Pair<>(R.drawable.ic_vercel, "(otomatis — cocokkan dari repo)"));
        for (String p : info.vercelProjects) entries.add(new android.util.Pair<>(R.drawable.ic_vercel, p));
        iconMenu("Project Vercel", entries, w -> {
            String val = w == 0 ? "" : info.vercelProjects.get(w - 1);
            try {
                JSONObject patch = new JSONObject().put("autoDeploy",
                        new JSONObject().put("project", val));
                task(() -> Api.automationUpdate(owner, repoName, patch), s -> {
                    if (info != null && s != null) info = new AutomationInfo(info.repo, s, info.workflows, info.vercelProjects, info.vercelConnected);
                    toast("Project: " + (val.isEmpty() ? "otomatis" : val));
                    paint();
                });
            } catch (Exception e) {
                onError(e);
            }
        }).show();
    }

    /** Pilih workflow untuk auto build (wajib punya trigger workflow_dispatch). */
    private void pickWorkflow() {
        if (info.workflows.isEmpty()) {
            toast("Repo belum punya workflow (.github/workflows)");
            return;
        }
        List<android.util.Pair<Integer, String>> entries = new ArrayList<>();
        for (Workflow wf : info.workflows) {
            entries.add(new android.util.Pair<>(R.drawable.ic_actions,
                    wf.file.isEmpty() ? wf.name : wf.file + " — " + wf.name
                            + ("active".equals(wf.state) ? "" : " [" + wf.state + "]")));
        }
        iconMenu("Workflow auto build", entries, w -> {
            Workflow wf = info.workflows.get(w);
            askText("Branch target", "kosong = branch default", "", branch -> {
                try {
                    JSONObject inner = new JSONObject().put("on", true).put("workflow", wf.file.isEmpty() ? wf.id : wf.file);
                    if (!branch.isEmpty()) inner.put("branch", branch);
                    JSONObject patch = new JSONObject().put("autoBuild", inner);
                    task(() -> Api.automationUpdate(owner, repoName, patch), s -> {
                        if (info != null && s != null) info = new AutomationInfo(info.repo, s, info.workflows, info.vercelProjects, info.vercelConnected);
                        toast("Auto build diset ke " + (wf.file.isEmpty() ? wf.name : wf.file));
                        paint();
                    });
                } catch (Exception e) {
                    onError(e);
                }
            });
        }).show();
    }

    /** Tambah jadwal: workflow -> branch -> interval (menit). */
    private void addScheduleFlow() {
        if (info.workflows.isEmpty()) {
            toast("Repo belum punya workflow (.github/workflows)");
            return;
        }
        List<android.util.Pair<Integer, String>> entries = new ArrayList<>();
        for (Workflow wf : info.workflows) {
            entries.add(new android.util.Pair<>(R.drawable.ic_actions,
                    (wf.file.isEmpty() ? wf.name : wf.file) + ("active".equals(wf.state) ? "" : " [" + wf.state + "]")));
        }
        iconMenu("Workflow yang dijadwalkan", entries, w -> {
            Workflow wf = info.workflows.get(w);
            askText("Branch", "kosong = branch default", "", branch -> {
                askText("Interval", "menit (min 5, misal 60)", "60", v -> {
                    int min;
                    try {
                        min = Integer.parseInt(v.trim());
                    } catch (Exception e) {
                        toast("Interval harus angka menit");
                        return;
                    }
                    try {
                        JSONObject sch = new JSONObject()
                                .put("workflow", wf.file.isEmpty() ? wf.id : wf.file)
                                .put("intervalMin", min);
                        if (!branch.isEmpty()) sch.put("branch", branch);
                        JSONObject patch = new JSONObject().put("addSchedule", sch);
                        task(() -> Api.automationUpdate(owner, repoName, patch), s -> {
                            if (info != null && s != null) info = new AutomationInfo(info.repo, s, info.workflows, info.vercelProjects, info.vercelConnected);
                            toast("Jadwal ditambahkan");
                            paintSchedules();
                        });
                    } catch (Exception e) {
                        onError(e);
                    }
                });
            });
        }).show();
    }

    /** Tes sekarang: picu auto deploy + auto build dengan setting sekarang. */
    private void testNow() {
        confirm("Tes otomasi", "Picu auto deploy & auto build SEKARANG untuk " + repoName
                + " (pakai pengaturan yang aktif)? Hasil lewat notifikasi.", "Tes", () -> {
            try {
                JSONObject patch = new JSONObject().put("testNow", true);
                task(() -> Api.automationUpdate(owner, repoName, patch), s -> {
                    if (info != null && s != null) info = new AutomationInfo(info.repo, s, info.workflows, info.vercelProjects, info.vercelConnected);
                    toast("Dipicu — pantau notifikasi & halaman Actions");
                });
            } catch (Exception e) {
                onError(e);
            }
        });
    }
}
