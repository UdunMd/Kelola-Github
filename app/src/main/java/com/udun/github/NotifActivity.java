package com.udun.github;

import android.os.Bundle;
import android.util.Pair;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.ListView;
import android.widget.TextView;

import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;

import java.util.ArrayList;
import java.util.List;

/**
 * Notification Center: SEMUA notifikasi dalam satu halaman — chat, mention/@tag,
 * balasan, dan event repo dari webhook (issue, PR, diskusi, push).
 * • Tandai dibaca (satu-satu atau semua)
 * • Filter: semua | belum dibaca | chat | mention | issue | pr
 * • Pengaturan notifikasi per repository (matikan/nyalakan per jenis event)
 */
public class NotifActivity extends BaseActivity {

    private String filter = "all";
    private String repoFilter = "";   // v1.34: "" = semua repo
    private final List<NotifItem> items = new ArrayList<>();
    private NotifAdapter adapter;
    private TextView countLabel;
    private int lastUnread = -1;

    // Real-time (v1.34): cek belum dibaca tiap 15 dtk selagi halaman tampil;
    // kalau berubah -> daftar di-reload diam-diam.
    private final android.os.Handler ui = new android.os.Handler(android.os.Looper.getMainLooper());
    private boolean autoOn = false;
    private static final long AUTO_MS = 15_000L;
    private final Runnable autoTick = new Runnable() {
        @Override
        public void run() {
            if (!autoOn) return;
            // Polling latar (diam-diam): GAGAL JARINGAN TIDAK BOLEH memunculkan dialog
            // error tiap 15 detik, dan jadwal lanjutan harus tetap jalan. Dulu pakai task():
            // sekali gagal = dialog "Gagal" + rantai pengecekan mati sampai halaman dibuka ulang.
            POOL.execute(() -> {
                Integer n = null;
                try {
                    n = Api.notifsUnread();
                } catch (Exception ignored) { /* sinyal jelek -> coba lagi di tick berikutnya */ }
                final Integer res = n;
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    if (res != null && (lastUnread < 0 || res != lastUnread)) load();
                    if (autoOn) ui.postDelayed(this, AUTO_MS);
                });
            });
        }
    };

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (!Api.loggedIn()) {
            goLogin();
            return;
        }
        setContentView(R.layout.activity_notifs);

        ListView list = findViewById(R.id.list);
        countLabel = findViewById(R.id.countLabel);
        list.setEmptyView(findViewById(R.id.empty));
        adapter = new NotifAdapter();
        list.setAdapter(adapter);

        findViewById(R.id.backBtn).setOnClickListener(v -> finish());
        findViewById(R.id.refreshBtn).setOnClickListener(v -> load());
        findViewById(R.id.readAllBtn).setOnClickListener(v -> readAll());
        findViewById(R.id.settingsBtn).setOnClickListener(v -> settingsMenu());
        findViewById(R.id.fAllBtn).setOnClickListener(v -> setFilter("all"));
        findViewById(R.id.fUnreadBtn).setOnClickListener(v -> setFilter("unread"));
        findViewById(R.id.fChatBtn).setOnClickListener(v -> setFilter("chat"));
        findViewById(R.id.fMentionBtn).setOnClickListener(v -> setFilter("mention"));
        findViewById(R.id.fIssueBtn).setOnClickListener(v -> setFilter("issue"));
        findViewById(R.id.fPrBtn).setOnClickListener(v -> setFilter("pr"));
        findViewById(R.id.fRepoBtn).setOnClickListener(v -> repoMenu());
        findViewById(R.id.fGroupBtn).setOnClickListener(v -> groupsMenu());

        list.setOnItemClickListener((p, v, pos, id) -> {
            NotifItem n = items.get(pos);
            if (!n.read) {
                task(() -> {
                    List<Long> ids = new ArrayList<>();
                    ids.add(n.id);
                    Api.notifsReadIds(ids);
                    return null;
                }, x -> {
                    nRead(n.id);
                    load();
                });
            }
        });

        load();
    }

    @Override
    protected void onResume() {
        super.onResume();
        autoOn = true;
        ui.removeCallbacks(autoTick);
        ui.postDelayed(autoTick, AUTO_MS);
    }

    @Override
    protected void onPause() {
        autoOn = false;
        ui.removeCallbacks(autoTick);
        super.onPause();
    }

    // id yang sudah ditandai dibaca di sesi ini (biar tampilan langsung menyusul)
    private final List<Long> readNow = new ArrayList<>();

    private void nRead(long id) {
        readNow.add(id);
    }

    private void setFilter(String f) {
        filter = f;
        paintFilters();
        load();
    }

    private void paintFilters() {
        paintSel(findViewById(R.id.fAllBtn), "all".equals(filter));
        paintSel(findViewById(R.id.fUnreadBtn), "unread".equals(filter));
        paintSel(findViewById(R.id.fChatBtn), "chat".equals(filter));
        paintSel(findViewById(R.id.fMentionBtn), "mention".equals(filter));
        paintSel(findViewById(R.id.fIssueBtn), "issue".equals(filter));
        paintSel(findViewById(R.id.fPrBtn), "pr".equals(filter));
    }

    private void paintSel(View b, boolean active) {
        if (!(b instanceof Button)) return;
        Button btn = (Button) b;
        btn.setBackgroundResource(active ? R.drawable.bg_btn_ink : R.drawable.bg_btn_paper);
        btn.setTextColor(ContextCompat.getColor(this, active ? R.color.white : R.color.ink));
    }

    private void load() {
        task(true, () -> {}, () -> Api.notifs(filter, repoFilter, 100), r -> {
            items.clear();
            items.addAll(r.items);
            paintFilters();
            lastUnread = r.unread;
            countLabel.setText(items.size() + " notif · " + r.unread + " belum dibaca"
                    + (repoFilter.isEmpty() ? "" : " · repo: " + repoFilter));
            adapter.notifyDataSetChanged();
        });
    }

    /* ------------------- Notification Center 2.0 (v1.34) ------------------- */

    /** Filter per repo: dari daftar notif yang ada + opsi "semua". */
    private void repoMenu() {
        List<String> repos = new ArrayList<>();
        for (NotifItem n : items) {
            if (!n.repo.isEmpty() && !repos.contains(n.repo)) repos.add(n.repo);
        }
        List<Pair<Integer, String>> entries = new ArrayList<>();
        entries.add(new Pair<>(R.drawable.ic_globe, repoFilter.isEmpty() ? "SEMUA REPO ✓" : "SEMUA REPO"));
        for (String r : repos) {
            entries.add(new Pair<>(R.drawable.ic_folder,
                    r.equals(repoFilter) ? r + " ✓" : r));
        }
        if (repos.isEmpty() && !repoFilter.isEmpty()) {
            entries.add(new Pair<>(R.drawable.ic_folder, repoFilter + " ✓ (reset)"));
        }
        iconMenu("Filter per repository", entries, w -> {
            // Entri 0 = SEMUA REPO, sisanya = repo hasil filter. Entri "reset" (muncul
            // kalau daftar repo kosong) bukan repo -> WAJIB cek batas sebelum get()
            // (dulu: repos.get(w-1) saat repos kosong = IndexOutOfBoundsException = force close).
            if (w == 0) repoFilter = "";
            else if (w - 1 < repos.size()) repoFilter = repos.get(w - 1);
            else repoFilter = ""; // entri info/reset -> kembali ke semua repo
            load();
        }).show();
    }

    /** Grup per repository: jumlah notif + belum dibaca (dari server). Ketuk = filter. */
    private void groupsMenu() {
        task(() -> Api.notifGroups(), gs -> {
            List<Pair<Integer, String>> entries = new ArrayList<>();
            for (NotifGroup g : gs) {
                String name = g.repo.isEmpty() ? "Chat / mention / lainnya" : g.repo;
                entries.add(new Pair<>(R.drawable.ic_folder,
                        name + " — " + g.total + " notif, " + g.unread + " baru"));
            }
            if (gs.isEmpty()) entries.add(new Pair<>(R.drawable.ic_info, "Belum ada notif."));
            iconMenu("Grup per repository", entries, w -> {
                // Entri "Belum ada notif." (gs kosong) ikut masuk daftar -> cek batas dulu
                // (dulu: gs.get(w) = IndexOutOfBoundsException = force close).
                if (w < 0 || w >= gs.size()) return;
                NotifGroup g = gs.get(w);
                repoFilter = g.repo;
                load();
            }).show();
        });
    }

    private void readAll() {
        confirm("Tandai semua dibaca", "Semua notifikasi ditandai sudah dibaca.", "Tandai", () ->
                task(() -> {
                    Api.notifsReadAll();
                    return null;
                }, x -> {
                    toast("Semua ditandai dibaca");
                    load();
                }));
    }

    /* ---------------------- pengaturan per repository ---------------------- */

    private void settingsMenu() {
        task(() -> Api.notifSettings(), st -> {
            List<Pair<Integer, String>> entries = new ArrayList<>();
            for (NotifRepoSettings s : st.repos) {
                entries.add(new Pair<>(R.drawable.ic_signal,
                        s.repo + (s.enabled ? " (aktif)" : " (mati)")));
            }
            entries.add(new Pair<>(R.drawable.ic_folder_add, "Set pengaturan repo lain…"));
            entries.add(new Pair<>(R.drawable.ic_info,
                    "Repo tanpa pengaturan = default (issue/PR/diskusi nyala, push mati)."));
            iconMenu("Pengaturan notif per repo", entries, w -> {
                if (w < st.repos.size()) repoSettingsDialog(st.repos.get(w));
                else if (w == st.repos.size()) askText("Set repo", "owner/nama-repo", "",
                        t -> {
                            if (t.contains("/")) repoSettingsDialog(new NotifRepoSettings(t, true, true, true, true, false));
                            else toast("Format: owner/nama-repo");
                        });
            }).show();
        });
    }

    private void repoSettingsDialog(NotifRepoSettings s) {
        List<Pair<Integer, String>> entries = new ArrayList<>();
        entries.add(new Pair<>(R.drawable.ic_check, s.enabled ? "Notif repo: AKTIF ✓" : "Notif repo: MATI"));
        entries.add(new Pair<>(R.drawable.ic_info, s.issue ? "Issue: nyala ✓" : "Issue: mati"));
        entries.add(new Pair<>(R.drawable.ic_info, s.pr ? "Pull Request: nyala ✓" : "Pull Request: mati"));
        entries.add(new Pair<>(R.drawable.ic_info, s.discussion ? "Diskusi: nyala ✓" : "Diskusi: mati"));
        entries.add(new Pair<>(R.drawable.ic_info, s.push ? "Push: nyala ✓" : "Push: mati"));
        entries.add(new Pair<>(R.drawable.ic_restore, "Reset ke default"));
        iconMenu(s.repo, entries, w -> {
            boolean en = s.enabled, is = s.issue, pr = s.pr, ds = s.discussion, pu = s.push;
            if (w == 0) en = !en;
            else if (w == 1) is = !is;
            else if (w == 2) pr = !pr;
            else if (w == 3) ds = !ds;
            else if (w == 4) pu = !pu;
            else {
                task(() -> {
                    Api.notifSetRepo(s.repo, true, true, true, true, false);
                    return null;
                }, x -> {
                    toast(s.repo + " kembali ke default");
                    settingsMenu();
                });
                return;
            }
            final boolean fEn = en, fIs = is, fPr = pr, fDs = ds, fPu = pu;
            task(() -> {
                Api.notifSetRepo(s.repo, fEn, fIs, fPr, fDs, fPu);
                return null;
            }, x -> {
                toast("Pengaturan disimpan");
                settingsMenu();
            });
        }).show();
    }

    /* ------------------------------ adapter ------------------------------ */

    private class NotifAdapter extends ArrayAdapter<NotifItem> {
        NotifAdapter() {
            super(NotifActivity.this, 0, items);
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            View v = convertView != null && convertView.getId() == R.id.notifRow
                    ? convertView : getLayoutInflater().inflate(R.layout.item_notif, parent, false);
            NotifItem n = getItem(position);
            boolean unread = !n.read && !readNow.contains(n.id);

            TextView title = v.findViewById(R.id.nTitle);
            TextView text = v.findViewById(R.id.nText);
            TextView sub = v.findViewById(R.id.nSub);
            View dot = v.findViewById(R.id.nDot);
            View panel = v.findViewById(R.id.notifPanel);

            String t = n.title.isEmpty() ? labelOf(n) : n.title;
            if (n.priority >= 2 && !t.startsWith("! ")) t = "! " + t; // prioritas tinggi (v1.34)
            title.setText(t);
            title.setTypeface(null, unread ? android.graphics.Typeface.BOLD : android.graphics.Typeface.NORMAL);
            text.setText(n.text);
            text.setVisibility(n.text.isEmpty() ? View.GONE : View.VISIBLE);
            sub.setText(Fmt.dateTime(n.ts) + (n.repo.isEmpty() ? "" : " · " + n.repo)
                    + (unread ? "" : " · dibaca"));
            dot.setVisibility(unread ? View.VISIBLE : View.INVISIBLE);
            panel.setBackgroundResource(unread ? R.drawable.bg_panel_selected : R.drawable.bg_panel);
            return v;
        }
    }

    private static String labelOf(NotifItem n) {
        String who = "@" + (n.fromName.isEmpty() ? n.from : n.fromName);
        switch (n.kind) {
            case "reply": return "Balasan dari " + who;
            case "tag": return "@tag dari " + who;
            case "chat": return "Pesan baru dari " + who;
            case "hook":
                if ("issue".equals(n.ev)) return "Aktivitas issue";
                if ("pr".equals(n.ev)) return "Aktivitas PR";
                if ("discussion".equals(n.ev)) return "Aktivitas diskusi";
                if ("push".equals(n.ev)) return "Push baru";
                return "Aktivitas repo";
            case "automation": return "Otomasi / build";
            default: return "Notifikasi";
        }
    }
}
