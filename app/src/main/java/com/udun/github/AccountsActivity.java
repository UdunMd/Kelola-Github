package com.udun.github;

import android.widget.LinearLayout;
import android.content.Intent;
import android.os.Bundle;

import java.util.ArrayList;
import java.util.List;

/**
 * Multi Account Manager (v1.35): daftar semua akun GitHub yang login di HP,
 * pindah akun 1 ketukan, tambah akun, hapus akun. Repo & notifikasi otomatis
 * mengikuti akun aktif (token cuma di server — HP hanya menyimpan session id).
 */
public class AccountsActivity extends ToolActivity {

    private LinearLayout listBox;

    @Override
    protected String title() {
        return "AKUN & MULTI-LOGIN";
    }

    @Override
    protected void build() {
subtitle.setText("Semua akun GitHub di HP ini — pindah akun 1 ketukan, repo terpisah per akun.");
        content.addView(buttonRow(
                button("TAMBAH AKUN", true, this::addAccount),
                button("LOGOUT AKUN INI", false, this::logoutCurrent)));
        content.addView(section("AKUN DI HP INI (ketuk = pindah)"));
        listBox = new LinearLayout(this);
        listBox.setOrientation(LinearLayout.VERTICAL);
        content.addView(listBox);
        content.addView(text("Pengaturan notif per-akun diatur di halaman Notifikasi saat akun itu aktif.\nData repo otomatis terpisah per akun.", false, 11, R.color.ink_soft));
    }

    @Override
    protected void load() {
        paint();
    }

    private void paint() {
        runOnUiThread(() -> {
            listBox.removeAllViews();
            List<String> accounts = Api.accountNames();
            if (accounts.isEmpty()) {
                showEmpty("Belum ada akun yang login.");
                return;
            }
            showContent();
            String active = Api.userLogin();
            for (String a : accounts) {
                boolean isActive = a.equalsIgnoreCase(active);
                listBox.addView(row((isActive ? "[AKTIF] " : "") + "@" + a,
                        isActive ? "repo, notifikasi, dan aksi pakai akun ini" : "ketuk buat pindah",
                        () -> {
                            if (!isActive) {
                                if (Api.switchTo(a)) {
                                    toast("Pindah ke @" + a);
                                    paint();
                                }
                            }
                        }));
            }
        });
    }

    private void addAccount() {
        startActivity(new Intent(this, LoginActivity.class).putExtra("add", true));
    }

    private void logoutCurrent() {
        confirm("Logout akun ini?", "Session @" + Api.userLogin() + " dihapus dari server.\n"
                + "Akun lain di HP tetap bisa dipakai.", "Logout", () -> {
            Api.logout();
            if (!Api.loggedIn()) goLogin();
            else paint();
        });
    }
}
