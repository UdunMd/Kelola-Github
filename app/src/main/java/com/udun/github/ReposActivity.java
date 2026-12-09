package com.udun.github;

import android.content.Intent;
import android.os.Bundle;
import android.util.Pair;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.ImageButton;
import android.widget.ListView;
import android.widget.TextView;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.Consumer;

public class ReposActivity extends BaseActivity {

    private List<Repo> repos = new ArrayList<>();
    private ListView list;
    private TextView empty;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (!Api.loggedIn()) {
            goLogin();
            return;
        }
        setContentView(R.layout.activity_repos);

        list = findViewById(R.id.list);
        empty = findViewById(R.id.empty);
        list.setEmptyView(empty);
        refreshLabel();
        findViewById(R.id.userLabel).setOnClickListener(v -> accountMenu());

        list.setOnItemClickListener((parent, view, pos, id) -> open(repos.get(pos)));
        list.setOnItemLongClickListener((parent, view, pos, id) -> {
            repoMenu(repos.get(pos));
            return true;
        });

        findViewById(R.id.newRepoBtn).setOnClickListener(v -> newRepo());
        findViewById(R.id.reportBtn).setOnClickListener(v ->
                startActivity(new Intent(this, ReportActivity.class)));
        findViewById(R.id.historyBtn).setOnClickListener(v ->
                startActivity(new Intent(this, HistoryActivity.class)));
        findViewById(R.id.vercelBtn).setOnClickListener(v ->
                startActivity(new Intent(this, VercelActivity.class)));
        findViewById(R.id.actionsBtn).setOnClickListener(v ->
                startActivity(new Intent(this, ActionsActivity.class)));
        findViewById(R.id.infoBtn).setOnClickListener(v ->
                startActivity(new Intent(this, InfoActivity.class)));
        findViewById(R.id.chatBtn).setOnClickListener(v ->
                startActivity(new Intent(this, ChatActivity.class)));
        findViewById(R.id.logoutBtn).setOnClickListener(v -> logoutCurrent());
    }

    private void refreshLabel() {
        int n = Api.accountNames().size();
        ((TextView) findViewById(R.id.userLabel)).setText(
                "Login sebagai @" + Api.userLogin() + (n > 1 ? " · " + n + " akun" : "") + " · ganti akun");
    }

    /** Menu akun ala WhatsApp: pilih akun, tambah akun, atau keluar dari akun ini. */
    private void accountMenu() {
        List<String> names = Api.accountNames();
        String me = Api.userLogin();
        List<Pair<Integer, String>> entries = new ArrayList<>();
        for (String u : names) {
            entries.add(new Pair<>(u.equalsIgnoreCase(me) ? R.drawable.ic_check : R.drawable.ic_arrow_forward, "@" + u));
        }
        entries.add(new Pair<>(R.drawable.ic_add, "Tambah akun"));
        entries.add(new Pair<>(R.drawable.ic_logout, "Keluar dari @" + me));
        iconMenu("Akun GitHub", entries, w -> {
            if (w < names.size()) {
                if (!names.get(w).equalsIgnoreCase(me) && Api.switchTo(names.get(w))) restartForAccount();
            } else if (w == names.size()) {
                startActivity(new Intent(this, LoginActivity.class).putExtra("add", true));
            } else {
                logoutCurrent();
            }
        }).show();
    }

    /** Buka ulang daftar repo untuk akun aktif yang baru (halaman lain dibuang, datanya milik akun sebelumnya). */
    private void restartForAccount() {
        startActivity(new Intent(this, ReposActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK));
        finish();
    }

    private void logoutCurrent() {
        List<String> others = new ArrayList<>();
        for (String u : Api.accountNames()) {
            if (!u.equalsIgnoreCase(Api.userLogin())) others.add(u);
        }
        String msg = others.isEmpty()
                ? "Session dihapus dan kamu harus masukin GitHub token lagi."
                : "Akun @" + Api.userLogin() + " dikeluarkan dari HP ini (session-nya dihapus). Akun lain tetap login, kamu pindah ke @" + others.get(0) + ".";
        confirm("Keluar", msg, "Keluar", () ->
                task(() -> {
                    Api.logout();
                    return null;
                }, r -> goLogin()));
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (Api.loggedIn()) load();
    }

    private void load() {
        task(() -> Api.repos(), r -> {
            repos = r;
            list.setAdapter(new RepoAdapter(r));
        });
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density);
    }

    private class RepoAdapter extends ArrayAdapter<Repo> {
        RepoAdapter(List<Repo> data) {
            super(ReposActivity.this, 0, data);
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            View v = convertView != null ? convertView
                    : getLayoutInflater().inflate(R.layout.item_repo, parent, false);
            Repo r = getItem(position);
            ((TextView) v.findViewById(R.id.chapter)).setText("#" + String.format("%02d", position + 1));
            ((TextView) v.findViewById(R.id.name)).setText(r.name);
            ((TextView) v.findViewById(R.id.sub)).setText(r.fullName);
            TextView chip = v.findViewById(R.id.chip);
            if (r.isPrivate) {
                chip.setText("PRIVAT");
                chip.setBackgroundResource(R.drawable.bg_chip_ink);
                chip.setTextColor(getColor(R.color.white));
            } else {
                chip.setText("PUBLIK");
                chip.setBackgroundResource(R.drawable.bg_chip_line);
                chip.setTextColor(getColor(R.color.ink));
            }
            chip.setPadding(dp(8), dp(3), dp(8), dp(3));
            return v;
        }
    }

    private void open(Repo r) {
        Intent i = new Intent(this, BrowseActivity.class);
        i.putExtra("owner", r.owner());
        i.putExtra("name", r.name);
        startActivity(i);
    }

    /**
     * Menu tekan-lama repo: BUKA saja + Vercel + hapus.
     * Actions / Riwayat / Laporan untuk repo dipindah jadi TOMBOL di halaman utama
     * dan halaman file manager (biar ga kepanjangan popup-nya).
     */
    private void repoMenu(Repo r) {
        iconMenu(r.fullName, Arrays.asList(
                        new Pair<>(R.drawable.ic_folder, "Buka"),
                        new Pair<>(R.drawable.ic_vercel, "Project Vercel repo ini (env & log)"),
                        new Pair<>(R.drawable.ic_trash, "Hapus repo permanen")),
                which -> {
                    if (which == 0) {
                        open(r);
                    } else if (which == 1) {
                        startActivity(new Intent(this, VercelActivity.class).putExtra("repo", r.fullName));
                    } else {
                        deleteRepo(r);
                    }
                }).show();
    }

    private void deleteRepo(Repo r) {
        askText("Hapus repo PERMANEN", r.name, "", "Semua file + riwayat commit ilang dan ga bisa dibalikin. Ketik nama repo persis: " + r.name + "\n" +
                "(Token butuh scope delete_repo.)", typed -> {
            if (!typed.equals(r.name)) {
                toast("Nama repo ga cocok, batal");
                return;
            }
            task(() -> {
                Api.deleteRepo(r);
                return null;
            }, x -> {
                toast("Repo " + r.name + " dihapus");
                load();
            });
        });
    }

    private void newRepo() {
        askText("Repo baru", "nama-repo", name -> {
            if (name.isEmpty()) return;
            iconMenu("Jenis repo", Arrays.asList(
                            new Pair<>(R.drawable.ic_lock, "Privat"),
                            new Pair<>(R.drawable.ic_globe, "Publik")),
                    which -> task(() -> {
                        Api.createRepo(name, which == 0);
                        return null;
                    }, x -> {
                        toast("Repo " + name + " dibuat");
                        load();
                    })).show();
        });
    }
}
