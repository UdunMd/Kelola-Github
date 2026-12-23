package com.udun.github;

import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.ListView;
import android.widget.TextView;

import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;

import java.util.ArrayList;
import java.util.List;

/**
 * Pull Request Manager: daftar PR 1 repo (terbuka / ditutup / semua).
 * Ketuk = detail PR (review, komentar, file berubah, merge).
 */
public class PullsActivity extends BaseActivity {

    private String owner;
    private String repoName;
    private String state = "open";
    private final List<Pull> pulls = new ArrayList<>();
    private PullAdapter adapter;
    private ListView list;
    private TextView repoLabel;
    private TextView summaryLabel;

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
        setContentView(R.layout.activity_pulls);

        list = findViewById(R.id.list);
        repoLabel = findViewById(R.id.repoLabel);
        summaryLabel = findViewById(R.id.summaryLabel);
        list.setEmptyView(findViewById(R.id.empty));
        adapter = new PullAdapter();
        list.setAdapter(adapter);
        repoLabel.setText(owner + "/" + repoName);

        findViewById(R.id.backBtn).setOnClickListener(v -> finish());
        findViewById(R.id.filterOpenBtn).setOnClickListener(v -> setState("open"));
        findViewById(R.id.filterClosedBtn).setOnClickListener(v -> setState("closed"));
        findViewById(R.id.filterAllBtn).setOnClickListener(v -> setState("all"));
        findViewById(R.id.refreshBtn).setOnClickListener(v -> load());

        list.setOnItemClickListener((p, v, pos, id) -> open(pos));

        paintFilters();
        load();
    }

    private void setState(String s) {
        state = s;
        paintFilters();
        load();
    }

    private void paintFilters() {
        paintFilter(findViewById(R.id.filterOpenBtn), "open".equals(state));
        paintFilter(findViewById(R.id.filterClosedBtn), "closed".equals(state));
        paintFilter(findViewById(R.id.filterAllBtn), "all".equals(state));
    }

    /** Tombol filter: yang aktif ditandai solid ink, yang tidak kertas. */
    private void paintFilter(View b, boolean active) {
        if (!(b instanceof android.widget.Button)) return;
        android.widget.Button btn = (android.widget.Button) b;
        btn.setBackgroundResource(active ? R.drawable.bg_btn_ink : R.drawable.bg_btn_paper);
        btn.setTextColor(ContextCompat.getColor(this, active ? R.color.white : R.color.ink));
    }

    private void load() {
        task(true, () -> {}, () -> Api.pulls(owner, repoName, state), r -> {
            pulls.clear();
            pulls.addAll(r);
            adapter.notifyDataSetChanged();
            int open = 0, draft = 0, merged = 0;
            for (Pull p : pulls) {
                if (p.merged) merged++;
                else if (p.draft) draft++;
                else if ("open".equals(p.state)) open++;
            }
            summaryLabel.setText(pulls.size() + " PR · " + open + " aktif · " + draft + " draft · " + merged + " merge");
        });
    }

    private void open(int pos) {
        Pull p = pulls.get(pos);
        startActivity(new Intent(this, PullDetailActivity.class)
                .putExtra("owner", owner)
                .putExtra("name", repoName)
                .putExtra("number", p.number));
    }

    private class PullAdapter extends ArrayAdapter<Pull> {
        PullAdapter() {
            super(PullsActivity.this, 0, pulls);
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            View v = convertView != null ? convertView
                    : getLayoutInflater().inflate(R.layout.item_pull, parent, false);
            Pull p = getItem(position);
            ((TextView) v.findViewById(R.id.num)).setText("#" + p.number);
            ((TextView) v.findViewById(R.id.title)).setText(p.title);
            TextView sub = v.findViewById(R.id.sub);
            StringBuilder sb = new StringBuilder("@").append(p.user)
                    .append(" · ").append(p.head).append(" → ").append(p.base);
            if (p.additions > 0 || p.deletions > 0) {
                sb.append("  +").append(p.additions).append("/−").append(p.deletions);
            }
            sub.setText(sb.toString());
            TextView chip = v.findViewById(R.id.chip);
            if (p.merged) {
                chip.setText("MERGE");
                chip.setBackgroundResource(R.drawable.bg_chip_ink);
                chip.setTextColor(getColor(R.color.white));
            } else if (p.draft) {
                chip.setText("DRAFT");
                chip.setBackgroundResource(R.drawable.bg_chip_line);
                chip.setTextColor(getColor(R.color.ink_soft));
            } else if ("closed".equals(p.state)) {
                chip.setText("TUTUP");
                chip.setBackgroundResource(R.drawable.bg_chip_line);
                chip.setTextColor(getColor(R.color.ink_soft));
            } else {
                chip.setText("TERBUKA");
                chip.setBackgroundResource(R.drawable.bg_btn_ink);
                chip.setTextColor(getColor(R.color.white));
            }
            chip.setPadding(dp(8), dp(3), dp(8), dp(3));
            View panel = v.findViewById(R.id.rowPanel);
            panel.setBackgroundResource(R.drawable.bg_panel);
            return v;
        }
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density);
    }
}
