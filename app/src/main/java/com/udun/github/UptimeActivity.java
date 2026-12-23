package com.udun.github;

import android.widget.LinearLayout;
import android.os.Bundle;

import java.util.ArrayList;
import java.util.List;

/**
 * Website Uptime Monitor (v1.35): server memantau website tiap N menit,
 * deteksi DOWN, riwayat uptime 24 jam & 7 hari, dan notifikasi saat website
 * mati / kembali online (masuk Notification Center di HP).
 */
public class UptimeActivity extends ToolActivity {

    private List<UptimeTarget> targets = new ArrayList<>();
    private LinearLayout listBox;

    @Override
    protected String title() {
        return "UPTIME MONITOR";
    }

    @Override
    protected void build() {
subtitle.setText("Server memantau website tiap N menit — DOWN/ONLINE masuk notifikasi app.");
        content.addView(buttonRow(button("TAMBAH TARGET", true, this::addDialog)));
        content.addView(section("TARGET PANTAUAN (server cek otomatis)"));
        listBox = new LinearLayout(this);
        listBox.setOrientation(LinearLayout.VERTICAL);
        content.addView(listBox);
        content.addView(text("Notifikasi DOWN / ONLINE masuk ke halaman Notifikasi app.\nHost internal (localhost/192.168.x) tidak boleh dimonitor.", false, 11, R.color.ink_soft));
    }

    @Override
    protected void load() {
        task(() -> Api.uptimeList(), r -> {
            targets = r;
            paint();
        });
    }

    private void paint() {
        runOnUiThread(() -> {
            listBox.removeAllViews();
            if (targets.isEmpty()) {
                showEmpty("Belum ada target.\nTambahkan URL website yang mau dipantau.");
                return;
            }
            showContent();
            for (UptimeTarget t : targets) {
                String status = t.up == null ? "BELUM DICEK" : t.up ? "ONLINE" : "DOWN";
                String sub = t.url + "\nInterval " + t.intervalMin + " menit"
                        + (t.up == null ? "" : " · HTTP " + t.lastStatus + " · " + t.lastMs + " ms")
                        + (t.uptime24 == null ? "" : "\nUptime 24 jam: " + t.uptime24 + "% · 7 hari: " + t.uptime7 + "%")
                        + (t.lastError.isEmpty() ? "" : "\nError: " + t.lastError)
                        + (!t.active ? "\n[PAUSED]" : "");
                listBox.addView(row("[" + status + "] " + (t.label.isEmpty() ? t.url : t.label), sub,
                        () -> itemMenu(t)));
            }
        });
    }

    private void addDialog() {
        android.widget.EditText url = input("URL (https://contoh.com)", "", true);
        android.widget.EditText label = input("Label (opsional)", "", true);
        android.widget.EditText min = input("Interval menit (min 1)", "5", true);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.addView(url);
        box.addView(label);
        box.addView(min);
        new androidx.appcompat.app.AlertDialog.Builder(this)
                .setTitle("Target baru")
                .setView(box)
                .setPositiveButton("Tambah", (d, w) -> {
                    int iv = 5;
                    try { iv = Integer.parseInt(min.getText().toString().trim()); } catch (NumberFormatException ignored) { }
                    final int fIv = iv;
                    task(() -> Api.uptimeAdd(url.getText().toString().trim(),
                            label.getText().toString().trim(), fIv), r -> {
                        toast("Target ditambahkan — dicek tiap " + r.intervalMin + " menit");
                        load();
                    });
                })
                .setNegativeButton("Batal", null)
                .show();
    }

    private void itemMenu(UptimeTarget t) {
        List<android.util.Pair<Integer, String>> acts = new ArrayList<>();
        acts.add(new android.util.Pair<>(R.drawable.ic_pulse, "Cek sekarang juga"));
        acts.add(new android.util.Pair<>(R.drawable.ic_history, "Lihat riwayat uptime"));
        acts.add(new android.util.Pair<>(R.drawable.ic_edit, "Ubah interval / label"));
        acts.add(new android.util.Pair<>(R.drawable.ic_check, t.active ? "Jeda (pause)" : "Lanjutkan"));
        acts.add(new android.util.Pair<>(R.drawable.ic_trash, "Hapus target"));
        iconMenu((t.label.isEmpty() ? t.url : t.label), acts, w -> {
            if (w == 0) task(() -> Api.uptimeCheck(t.id), r -> {
                toast(r.up == null ? "Belum ada hasil" : r.up ? "ONLINE (HTTP " + r.lastStatus + ", " + r.lastMs + " ms)" : "DOWN — " + r.lastError);
                load();
            });
            else if (w == 1) task(() -> Api.uptimeHistory(t.id, 40), res -> runOnUiThread(() -> {
                StringBuilder sb = new StringBuilder();
                UptimeTarget cur = res.first;
                sb.append(cur.url).append('\n');
                if (cur.uptime24 != null) sb.append("Uptime 24 jam: ").append(cur.uptime24).append("% · 7 hari: ")
                        .append(cur.uptime7 == null ? "-" : cur.uptime7 + "%").append('\n');
                sb.append("\n== PEMERIKSAAN TERAKHIR ==\n");
                if (res.second.isEmpty()) sb.append("(kosong)");
                for (UptimeSample s : res.second) {
                    sb.append(Fmt.dateTime(s.ts)).append(" — ").append(s.up ? "UP" : "DOWN")
                            .append(" · ").append(s.status > 0 ? "HTTP " + s.status : "gagal")
                            .append(" · ").append(s.ms).append(" ms\n");
                }
                showTextDialog("Riwayat uptime", sb.toString());
            }));
            else if (w == 2) {
                android.widget.EditText label = input("Label", t.label, true);
                android.widget.EditText min = input("Interval menit", String.valueOf(t.intervalMin), true);
                LinearLayout box = new LinearLayout(this);
                box.setOrientation(LinearLayout.VERTICAL);
                box.addView(label);
                box.addView(min);
                new androidx.appcompat.app.AlertDialog.Builder(this)
                        .setTitle("Ubah target")
                        .setView(box)
                        .setPositiveButton("Simpan", (d, w2) -> {
                            try {
                                org.json.JSONObject patch = new org.json.JSONObject()
                                        .put("label", label.getText().toString().trim())
                                        .put("intervalMin", Integer.parseInt(min.getText().toString().trim()));
                                task(() -> Api.uptimePatch(t.id, patch), r -> {
                                    toast("Target diubah");
                                    load();
                                });
                            } catch (NumberFormatException e) {
                                toast("Interval harus angka");
                            } catch (org.json.JSONException e) {
                                toast("Data tidak valid");
                            }
                        })
                        .setNegativeButton("Batal", null)
                        .show();
            } else if (w == 3) task(() -> Api.uptimePatch(t.id,
                    new org.json.JSONObject().put("active", !t.active)), r -> {
                toast(t.active ? "Dijeda" : "Dilanjutkan");
                load();
            });
            else if (w == 4) confirm("Hapus target?", (t.label.isEmpty() ? t.url : t.label)
                    + " berhenti dimonitor.", "Hapus", () -> task(() -> {
                Api.uptimeDelete(t.id);
                return null;
            }, r -> {
                toast("Target dihapus");
                load();
            }));
        }).show();
    }
}
