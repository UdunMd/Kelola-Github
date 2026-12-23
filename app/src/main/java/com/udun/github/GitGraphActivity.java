package com.udun.github;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.ListView;
import android.widget.TextView;

import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Git Graph (v1.34): visualisasi riwayat commit berbentuk grafik (lane seperti
 * GitKraken) tanpa library — lane dihitung dari parent tiap commit, digambar
 * GitGraphView per baris. Ketuk commit: detail + "Bandingkan dengan sebelumnya"
 * (buka Smart Diff Viewer) + salin SHA.
 */
public class GitGraphActivity extends BaseActivity {

    /** Baris yang sudah dihitung lane-nya (dipakai adapter + view). */
    private static final class Row {
        final GraphCommit c;
        final int lane;
        final int lanes;
        final List<Integer> in;
        final List<Integer> out;
        final List<Integer> parentLanes;

        Row(GraphCommit c, int lane, int lanes, List<Integer> in, List<Integer> out, List<Integer> parentLanes) {
            this.c = c;
            this.lane = lane;
            this.lanes = lanes;
            this.in = in;
            this.out = out;
            this.parentLanes = parentLanes;
        }
    }

    private String owner;
    private String repoName;
    private String branch = "";
    private List<GraphCommit> commits = new ArrayList<>();
    private List<Row> rows = new ArrayList<>();
    private ListView list;
    private TextView summary;
    private GraphAdapter adapter;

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
        setContentView(R.layout.activity_gitgraph);

        list = findViewById(R.id.list);
        summary = findViewById(R.id.summary);
        list.setEmptyView(findViewById(R.id.empty));
        adapter = new GraphAdapter();
        list.setAdapter(adapter);
        summary.setText(owner + "/" + repoName);

        findViewById(R.id.backBtn).setOnClickListener(v -> finish());
        findViewById(R.id.refreshBtn).setOnClickListener(v -> load());

        list.setOnItemClickListener((p, v, pos, id) -> {
            if (pos < 0 || pos >= rows.size()) return;
            showDetail(rows.get(pos).c);
        });

        load();
    }

    private void load() {
        task(true, () -> {}, () -> Api.commitsGraph(owner, repoName, 60, branch), r -> {
            branch = r.branch;
            commits = r.commits;
            summary.setText(r.branch + " · " + commits.size() + " commit terakhir");
            computeLanes();
            adapter.notifyDataSetChanged();
        });
    }

    /**
     * Hitung lane tiap commit (algoritma ringkas):
     * tiap lane menyimpan sha "ujung" yang ditunggu; commit mengambil lane yang
     * cocok, parent pertama melanjutkan lane-nya, parent lain buka lane baru.
     */
    private void computeLanes() {
        rows.clear();
        Set<String> present = new HashSet<>();
        for (GraphCommit c : commits) present.add(c.sha);
        List<String> tails = new ArrayList<>(); // sha per lane (null = lane mati)
        for (GraphCommit c : commits) {
            int lane = tails.indexOf(c.sha);
            if (lane < 0) {
                lane = tails.size();
                tails.add(c.sha);
            }
            List<Integer> in = activeLanes(tails);
            List<Integer> parentLanes = new ArrayList<>();
            String firstParent = null;
            for (int pi = 0; pi < c.parents.size(); pi++) {
                String sha = c.parents.get(pi);
                if (!present.contains(sha)) continue; // parent di luar batas grafik
                if (firstParent == null) firstParent = sha;
                int idx = tails.indexOf(sha);
                if (idx < 0) {
                    idx = tails.size();
                    tails.add(sha);
                }
                parentLanes.add(idx);
            }
            if (firstParent != null) {
                // parent pertama melanjutkan lane node; lane lain yang juga
                // menunjuk sha yang sama dimatikan (gabungan garis).
                for (int i = 0; i < tails.size(); i++) {
                    if (i != lane && firstParent.equals(tails.get(i))) tails.set(i, null);
                }
                tails.set(lane, firstParent);
            } else {
                tails.set(lane, null); // commit ujung (root) -> lane bebas
            }
            List<Integer> out = activeLanes(tails);
            rows.add(new Row(c, lane, tails.size(), in, out, parentLanes));
        }
        int max = 1;
        for (Row r : rows) max = Math.max(max, r.lanes);
        // samakan lebar x antar baris: lanes = max lane yang pernah terpakai
        for (int i = 0; i < rows.size(); i++) {
            Row r = rows.get(i);
            rows.set(i, new Row(r.c, r.lane, max, r.in, r.out, r.parentLanes));
        }
    }

    private static List<Integer> activeLanes(List<String> tails) {
        List<Integer> out = new ArrayList<>();
        for (int i = 0; i < tails.size(); i++) if (tails.get(i) != null) out.add(i);
        return out;
    }

    private void showDetail(GraphCommit c) {
        StringBuilder sb = new StringBuilder();
        sb.append("SHA: ").append(c.sha).append('\n');
        sb.append("Oleh: @").append(c.user.isEmpty() ? "?" : c.user).append('\n');
        sb.append("Waktu: ").append(Fmt.dateTime(c.ts)).append('\n');
        sb.append("Parent: ").append(c.parents.isEmpty() ? "-" : String.join(", ", shortShas(c.parents)));
        new androidx.appcompat.app.AlertDialog.Builder(this)
                .setTitle(c.msg.isEmpty() ? "(tanpa pesan)" : c.msg)
                .setMessage(sb.toString())
                .setPositiveButton("Tutup", null)
                .setNeutralButton("Bandingkan ±", (d2, w) ->
                        startActivity(new android.content.Intent(this, DiffViewerActivity.class)
                                .putExtra("owner", owner).putExtra("name", repoName)
                                .putExtra("base", c.sha + "~1").putExtra("head", c.sha)))
                .setNegativeButton("Salin SHA", (d2, w) -> {
                    ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                    cm.setPrimaryClip(ClipData.newPlainText("sha", c.sha));
                    toast("SHA disalin");
                })
                .show();
    }

    private static List<String> shortShas(List<String> shas) {
        List<String> out = new ArrayList<>();
        for (String s : shas) out.add(s.length() > 7 ? s.substring(0, 7) : s);
        return out;
    }

    private class GraphAdapter extends ArrayAdapter<Row> {
        GraphAdapter() {
            super(GitGraphActivity.this, 0, rows);
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            View v = convertView != null && convertView.getId() == R.id.gitRow
                    ? convertView : getLayoutInflater().inflate(R.layout.item_gitgraph, parent, false);
            Row r = rows.get(position);
            GitGraphView g = v.findViewById(R.id.graph);
            g.setData(r.lanes, r.lane, r.in, r.out, r.parentLanes, false);
            TextView msg = v.findViewById(R.id.msg);
            TextView sub = v.findViewById(R.id.sub);
            msg.setText(r.c.msg.isEmpty() ? "(tanpa pesan)" : r.c.msg);
            sub.setText(r.c.sha.length() > 7 ? r.c.sha.substring(0, 7) : r.c.sha);
            String who = r.c.user.isEmpty() ? "" : " · @" + r.c.user;
            sub.setText(sub.getText() + who + " · " + Fmt.date(r.c.ts));
            return v;
        }
    }
}
