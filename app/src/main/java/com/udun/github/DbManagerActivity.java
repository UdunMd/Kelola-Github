package com.udun.github;

import android.widget.LinearLayout;
import android.os.Bundle;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * Database Manager (v1.35): dashboard database server (db.js) — statistik,
 * tabel (koleksi) + struktur field, query editor aman, monitoring tulis.
 * Query hanya membuka koleksi milik akun yang login ini.
 */
public class DbManagerActivity extends ToolActivity {

    private android.widget.TextView summary;
    private LinearLayout tablesBox;
    private android.widget.TextView monitorView;

    @Override
    protected String title() {
        return "DATABASE MANAGER";
    }

    @Override
    protected void build() {
subtitle.setText("Database server (db.js): tabel & struktur, query editor aman, monitoring tulis.");
        content.addView(buttonRow(
                button("MONITORING", false, this::monitorDialog)));
        summary = text("Memuat...", false, 12, R.color.ink_soft);
        content.addView(summary);
        content.addView(section("TABEL (koleksi milik akun ini)"));
        tablesBox = new LinearLayout(this);
        tablesBox.setOrientation(LinearLayout.VERTICAL);
        content.addView(tablesBox);
        monitorView = text("", false, 11, R.color.ink_soft);
        content.addView(monitorView);
    }

    @Override
    protected void load() {
        task(() -> Api.dbDashboard(), d -> {
            if (d == null) {
                showEmpty("Dashboard ga bisa dimuat");
                return;
            }
            showContent();
            summary.setText(d.myCollections + " tabel milikmu · " + d.docs + " dokumen total · "
                    + Fmt.size(d.bytes) + " di disk");
            tablesBox.removeAllViews();
            if (d.tables.isEmpty()) {
                tablesBox.addView(text("Belum ada data. Mulai pakai Stash —\nnanti tabelnya muncul di sini.", false, 12, R.color.ink_soft));
            } else {
                for (DbTable t : d.tables) {
                    tablesBox.addView(row(t.name, t.docs + " dokumen · " + Fmt.size(t.bytes),
                            () -> openTable(t.name)));
                }
            }
            task(() -> Api.dbMonitor(), m -> runOnUiThread(() ->
                    monitorView.setText("Monitoring: " + m.files + " file koleksi · " + Fmt.size(m.bytes)
                            + " · tulis " + (m.writeOk ? "SEHAT" : "GAGAL") + " (" + m.dataDir + ")")));
        });
    }

    private void monitorDialog() {
        task(() -> Api.dbMonitor(), m -> runOnUiThread(() -> showTextDialog("Monitoring koneksi",
                "File koleksi : " + m.files + "\nUkuran total : " + Fmt.size(m.bytes)
                        + "\nTulis/flush  : " + (m.writeOk ? "SEHAT" : "GAGAL")
                        + "\nFolder data  : " + m.dataDir
                        + "\nKoleksiku    : " + m.myCollections
                        + "\n\nEngine:\n" + m.engine)));
    }

    private void openTable(String name) {
        task(() -> Api.dbTable(name), info -> runOnUiThread(() -> {
            StringBuilder sb = new StringBuilder();
            sb.append("Tabel: ").append(info.name).append(" — ").append(info.docs).append(" dokumen\n\n== STRUKTUR FIELD ==\n");
            if (info.schema.isEmpty()) sb.append("(kosong)\n");
            for (DbField f : info.schema) {
                sb.append("• ").append(f.name).append(" : ").append(f.types)
                        .append(" (").append(f.filledPct).append("% terisi)\n");
            }
            sb.append("\n== CONTOH DOKUMEN ==\n");
            for (String s : info.sample) sb.append(s).append("\n\n");
            new androidx.appcompat.app.AlertDialog.Builder(this)
                    .setTitle("Tabel " + info.name)
                    .setMessage(sb.toString())
                    .setPositiveButton("Query editor", (d, w) -> queryDialog(name, info))
                    .setNeutralButton("Tutup", null)
                    .show();
        }));
    }

    private void queryDialog(String table, DbTableInfo info) {
        android.widget.EditText field = input("Field filter (kosong = tanpa filter)", info.schema.isEmpty() ? "" : info.schema.get(0).name, true);
        android.widget.EditText op = input("Operator: eq ne has gt lt gte lte in contains", "eq", true);
        android.widget.EditText value = input("Nilai", "", true);
        android.widget.EditText sort = input("Sort by field (kosong = terbaru dulu)", "", true);
        android.widget.EditText limit = input("Limit (maks 100)", "50", true);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.addView(section("FILTER"));
        box.addView(field);
        box.addView(op);
        box.addView(value);
        box.addView(section("SORT & LIMIT"));
        box.addView(sort);
        box.addView(limit);
        new androidx.appcompat.app.AlertDialog.Builder(this)
                .setTitle("Query " + table)
                .setView(box)
                .setPositiveButton("JALANKAN", (d, w) -> runQuery(table, field, op, value, sort, limit))
                .setNegativeButton("Batal", null)
                .show();
    }

    private void runQuery(String table, android.widget.EditText field, android.widget.EditText op,
                          android.widget.EditText value, android.widget.EditText sort, android.widget.EditText limit) {
        int lim = 50;
        try { lim = Math.max(1, Math.min(100, Integer.parseInt(limit.getText().toString().trim()))); }
        catch (NumberFormatException ignored) { }
        JSONArray filter = new JSONArray();
        String f = field.getText().toString().trim();
        if (!f.isEmpty()) {
            try {
                filter.put(new JSONObject().put("field", f)
                        .put("op", op.getText().toString().trim().isEmpty() ? "eq" : op.getText().toString().trim())
                        .put("value", value.getText().toString().trim()));
            } catch (Exception ignored) { }
        }
        final int fLim = lim;
        task(() -> Api.dbQuery(table, filter, sort.getText().toString(), true, fLim), r ->
                runOnUiThread(() -> {
                    StringBuilder sb = new StringBuilder();
                    sb.append("Hasil ").append(r.returned).append(" dari ").append(r.total)
                            .append(" dokumen (maks ").append(fLim).append(")\n\n");
                    if (r.docs.isEmpty()) sb.append("(ga ada yang cocok)");
                    for (JSONObject doc : r.docs) sb.append(doc.toString()).append("\n\n");
                    showTextDialog("Hasil query: " + r.table, sb.toString());
                }));
    }
}
