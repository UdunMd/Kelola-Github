package com.udun.github;

import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.method.ScrollingMovementMethod;
import android.util.Pair;
import android.view.KeyEvent;
import android.view.inputmethod.EditorInfo;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.TextView;

import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * Mini Terminal: jalanin perintah WHITELIST ke server (ga ada shell / system).
 * • Lihat output & status proses (job server) secara langsung (auto-refresh)
 * • Jalankan workflow GitHub Actions (dispatch)
 * • Pantau deployment Vercel + log build
 * • Perintah di luar daftar ditolak server (keamanan command)
 *
 * v1.33: perbaikan spam output — blok STATUS digambar ulang tiap refresh
 * dari buffer terpisah (dulu header "── OUTPUT" ikut ditumpuk setiap 3 detik
 * karena hanya blok STATUS yang dihapus), output perintah tetap punya sejarah.
 * Kolom input juga dibesarkan (tinggi 46dp + tombol kirim sejajar) dan bisa
 * kirim langsung dari tombol enter keyboard.
 */
public class TerminalActivity extends BaseActivity {

    private static final long REFRESH_MS = 3000L;
    private static final int MAX_OUT_CHARS = 60_000; // sejarah output terpotong di sini

    private TextView out;
    private EditText input;
    private final StringBuilder statusBuf = new StringBuilder(); // blok STATUS (digambar ulang penuh tiap refresh)
    private final StringBuilder outBuf = new StringBuilder();    // sejarah perintah + jawaban (append saja)
    private final Handler ui = new Handler(Looper.getMainLooper());
    private boolean running = false;
    private String lastStatus = "";
    private List<Repo> repos = new ArrayList<>();

    private final Runnable statusTick = new Runnable() {
        @Override
        public void run() {
            if (!running) return;
            refreshStatus();
            ui.postDelayed(this, REFRESH_MS);
        }
    };

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (!Api.loggedIn()) {
            goLogin();
            return;
        }
        setContentView(R.layout.activity_terminal);

        out = findViewById(R.id.output);
        out.setMovementMethod(ScrollingMovementMethod.getInstance());
        input = findViewById(R.id.input);

        findViewById(R.id.backBtn).setOnClickListener(v -> finish());
        findViewById(R.id.sendBtn).setOnClickListener(v -> runTyped());
        findViewById(R.id.helpBtn).setOnClickListener(v -> runCmd("help"));
        findViewById(R.id.statusBtn).setOnClickListener(v -> runCmd("status"));
        findViewById(R.id.jobsBtn).setOnClickListener(v -> runCmd("jobs"));
        findViewById(R.id.deployBtn).setOnClickListener(v -> runCmd("deployments"));
        findViewById(R.id.runWfBtn).setOnClickListener(v -> dispatchFlow());
        findViewById(R.id.clearBtn).setOnClickListener(v -> {
            outBuf.setLength(0);
            paint();
        });

        // Enter di keyboard = kirim (biar ga harus pindah tangan ke tombol)
        input.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_SEND
                    || (event != null && event.getAction() == KeyEvent.ACTION_DOWN
                    && event.getKeyCode() == KeyEvent.KEYCODE_ENTER)) {
                runTyped();
                return true;
            }
            return false;
        });

        outBuf.append("MINI TERMINAL — perintah whitelist (ga ada shell/system di server).\n");
        outBuf.append("Ketik perintah lalu kirim, atau pakai tombol cepat di bawah. \"help\" = daftar perintah.\n\n");
        paint();
        refreshStatus();
    }

    @Override
    protected void onResume() {
        super.onResume();
        running = true;
        ui.removeCallbacks(statusTick);
        ui.postDelayed(statusTick, REFRESH_MS);
    }

    @Override
    protected void onPause() {
        running = false;
        ui.removeCallbacks(statusTick);
        super.onPause();
    }

    /* ------------------------------ output ------------------------------ */

    /** Tampilkan teks ke layar: STATUS di atas (segarkan tiap 3 dtk) + OUTPUT di bawah (sejarah). */
    private void paint() {
        StringBuilder sb = new StringBuilder(statusBuf.length() + outBuf.length() + 48);
        if (statusBuf.length() > 0) {
            sb.append(statusBuf);
            sb.append("── OUTPUT ─────────────────────────────\n");
        }
        sb.append(outBuf);
        out.setText(sb.toString());
    }

    private StringBuilder appendOut(String s) {
        if (s == null) s = "";
        outBuf.append(s);
        // jaga sejarah output tetap kecil (blok STATUS ga ikut terpotong)
        if (outBuf.length() > MAX_OUT_CHARS) {
            outBuf.delete(0, outBuf.length() - (MAX_OUT_CHARS - 20_000));
        }
        return outBuf;
    }

    /* --------------------------- status proses --------------------------- */

    /** Status proses (job) + server + vercel; blok STATUS digambar ulang penuh (ga numpuk). */
    private void refreshStatus() {
        POOL.execute(() -> {
            TermStatus st = null;
            try {
                st = Api.termStatus();
            } catch (Exception ignored) { /* sinyal mati -> coba lagi nanti */ }
            final TermStatus res = st;
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed() || res == null) return;
                StringBuilder sb = new StringBuilder();
                sb.append("── STATUS ─────────────────────────────\n");
                sb.append("server v").append(res.serverVersion).append(" · ").append(res.online)
                        .append(" online · vercel ").append(res.vercelConnected ? "tersambung" : "belum").append('\n');
                if (res.jobs.isEmpty()) {
                    sb.append("proses: ga ada job di sesi ini\n");
                } else {
                    sb.append("proses (").append(res.jobs.size()).append("):\n");
                    for (TermJob j : res.jobs) {
                        String mark = "running".equals(j.status) ? "▶" : "error".equals(j.status) ? "×" : "✓";
                        sb.append("  ").append(mark).append(' ').append(j.label).append(" — ").append(j.status);
                        if (j.total > 0) sb.append(" (").append(j.done).append('/').append(j.total).append(')');
                        if (!j.current.isEmpty()) sb.append(" · ").append(j.current);
                        sb.append('\n');
                    }
                }
                sb.append("whitelist: ").append(join(res.whitelist)).append('\n');
                String block = sb.toString();
                if (block.equals(lastStatus)) return; // ga ada perubahan -> ga perlu repaint
                lastStatus = block;
                statusBuf.setLength(0);
                statusBuf.append(block);
                paint();
            });
        });
    }

    private static String join(List<String> xs) {
        StringBuilder sb = new StringBuilder();
        for (String x : xs) {
            if (sb.length() > 0) sb.append(' ');
            sb.append(x);
        }
        return sb.toString();
    }

    /* ----------------------------- jalankan ----------------------------- */

    private void runTyped() {
        String cmd = input.getText().toString().trim();
        if (cmd.isEmpty()) return;
        input.setText("");
        runCmd(cmd);
    }

    private void runCmd(String cmd) {
        appendOut("$ " + cmd + "\n");
        paint();
        task(false, () -> {}, () -> Api.termCmd(cmd), r -> {
            for (String l : r.lines) appendOut(l).append('\n');
            appendOut("\n");
            paint();
        });
    }

    /** Jalankan workflow: pilih repo -> pilih workflow -> branch (opsional) -> dispatch. */
    private void dispatchFlow() {
        task(() -> Api.repos(), rs -> {
            repos = rs;
            if (repos.isEmpty()) {
                toast("Daftar repo kosong");
                return;
            }
            List<Pair<Integer, String>> entries = new ArrayList<>();
            for (Repo r : repos) entries.add(new Pair<>(R.drawable.ic_folder, r.fullName));
            iconMenu("Workflow di repo mana?", entries, w -> {
                Repo r = repos.get(w);
                pickWorkflow(r);
            }).show();
        });
    }

    private void pickWorkflow(Repo r) {
        task(() -> Api.workflows(r.owner(), r.name), ws -> {
            if (ws.isEmpty()) {
                toast(r.name + " belum punya workflow (.github/workflows)");
                return;
            }
            List<Pair<Integer, String>> entries = new ArrayList<>();
            for (Workflow wf : ws) {
                entries.add(new Pair<>(R.drawable.ic_actions,
                        wf.name + (wf.file.isEmpty() ? "" : " (" + wf.file + ")")
                                + ("active".equals(wf.state) ? "" : " [" + wf.state + "]")));
            }
            iconMenu("Workflow yang dijalankan", entries, w -> {
                Workflow wf = ws.get(w);
                askBranch(r, wf);
            }).show();
        });
    }

    private void askBranch(Repo r, Workflow wf) {
        askText("Branch", "kosong = branch default", "", branch -> {
            if (branch.contains(" ")) {
                toast("Nama branch ga boleh ada spasi");
                return;
            }
            runCmd("dispatch " + r.fullName + " " + (wf.file.isEmpty() ? wf.id : wf.file)
                    + (branch.isEmpty() ? "" : " " + branch));
        });
    }
}
