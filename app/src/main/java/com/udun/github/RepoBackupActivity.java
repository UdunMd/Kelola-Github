package com.udun.github;

import android.widget.LinearLayout;
import android.os.Bundle;

import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * Repository Backup Manager (v1.35): backup seluruh isi repo ke server (zip),
 * jadwal otomatis per repo, restore isi repo dari backup, unduh & hapus backup.
 */
public class RepoBackupActivity extends ToolActivity {

    private BackupInfo info;
    private LinearLayout listBox;
    private android.widget.TextView summary;

    @Override
    protected String title() {
        return "BACKUP REPOSITORY";
    }

    @Override
    protected void build() {
        summary = text("Memuat...", false, 12, R.color.ink_soft);
        content.addView(summary);
        content.addView(buttonRow(
                button("BACKUP SEKARANG", true, this::backupNow),
                button("JADWAL OTOMATIS", false, this::scheduleMenu)));
        content.addView(section("DAFTAR BACKUP"));
        listBox = new LinearLayout(this);
        listBox.setOrientation(LinearLayout.VERTICAL);
        content.addView(listBox);
        content.addView(text("Restore mengganti SELURUH isi repo dengan isi backup.\nFile yang ga ada di backup ikut dihapus.", false, 11, R.color.ink_soft));
    }

    @Override
    protected void load() {
        task(() -> Api.repoBackupInfo(owner, repoName), r -> {
            info = r;
            paint();
        });
    }

    private void paint() {
        runOnUiThread(() -> {
            if (info == null) return;
            StringBuilder sb = new StringBuilder();
            sb.append("Backup tersimpan: ").append(info.count)
                    .append(" (").append(Fmt.size(info.bytes))
                    .append(" dari kuota ").append(Fmt.size(info.quotaBytes)).append(")\n");
            sb.append("Jadwal otomatis: ").append(info.auto ? "NYALA, tiap " + info.hours + " jam" : "mati")
                    .append(" · simpan ").append(info.keep).append(" backup");
            if (info.lastRun > 0) sb.append("\nBackup otomatis terakhir: ").append(Fmt.dateTime(info.lastRun));
            summary.setText(sb.toString());
            listBox.removeAllViews();
            if (info.items.isEmpty()) {
                listBox.addView(text("Belum ada backup. Tekan BACKUP SEKARANG.", false, 12, R.color.ink_soft));
                return;
            }
            for (BackupItem b : info.items) {
                listBox.addView(row(
                        (b.auto ? "[auto] " : "") + b.branch + " — " + Fmt.size(b.bytes),
                        b.files + " file · " + Fmt.dateTime(b.ts),
                        () -> itemMenu(b)));
            }
        });
    }

    private void backupNow() {
        task(() -> Api.repoBackupNow(owner, repoName), r ->
                runJob(r, "Backup " + repoName, j -> {
                    if (j.status.equals("error")) showTextDialog("Gagal", j.error);
                    else toast(j.message.isEmpty() ? "Backup selesai" : j.message);
                    load();
                }));
    }

    private void scheduleMenu() {
        BackupInfo cur = info;
        List<android.util.Pair<Integer, String>> entries = new ArrayList<>();
        entries.add(new android.util.Pair<>(R.drawable.ic_check,
                cur != null && cur.auto ? "Matikan jadwal otomatis (sekarang NYALA)" : "Nyalakan jadwal otomatis (tiap 12 jam)"));
        entries.add(new android.util.Pair<>(R.drawable.ic_history, "Ubah interval: tiap 6 jam"));
        entries.add(new android.util.Pair<>(R.drawable.ic_history, "Ubah interval: tiap 12 jam"));
        entries.add(new android.util.Pair<>(R.drawable.ic_history, "Ubah interval: tiap 24 jam"));
        entries.add(new android.util.Pair<>(R.drawable.ic_backup, "Simpan 3 backup terakhir"));
        entries.add(new android.util.Pair<>(R.drawable.ic_backup, "Simpan 10 backup terakhir"));
        iconMenu("Jadwal backup otomatis", entries, w -> {
            boolean auto = cur == null || !cur.auto;
            int hours = cur == null ? 12 : cur.hours;
            int keep = cur == null ? 3 : cur.keep;
            if (w == 0) hours = 12;
            else if (w == 1) hours = 6;
            else if (w == 2) hours = 12;
            else if (w == 3) hours = 24;
            else if (w == 4) keep = 3;
            else keep = 10;
            final boolean fAuto = w == 0 ? auto : (cur != null && cur.auto);
            final int fHours = hours;
            final int fKeep = keep;
            task(() -> {
                Api.repoBackupSettings(owner, repoName, fAuto, fHours, fKeep);
                return null;
            }, r -> {
                toast("Jadwal disimpan" + (fAuto ? " (nyala, tiap " + fHours + " jam)" : " (mati)"));
                load();
            });
        }).show();
    }

    private void itemMenu(BackupItem b) {
        List<android.util.Pair<Integer, String>> acts = new ArrayList<>();
        acts.add(new android.util.Pair<>(R.drawable.ic_download, "Unduh zip ke folder Download"));
        acts.add(new android.util.Pair<>(R.drawable.ic_restore, "Restore repo dari backup ini"));
        acts.add(new android.util.Pair<>(R.drawable.ic_trash, "Hapus backup ini"));
        iconMenu("Backup " + b.branch + " — " + Fmt.dateTime(b.ts), acts, w -> {
            if (w == 0) download(b);
            else if (w == 1) askRestore(b);
            else confirm("Hapus backup?", "Backup " + b.branch + " (" + Fmt.dateTime(b.ts) + ") dihapus permanen.", "Hapus",
                    () -> task(() -> {
                        Api.repoBackupDelete(b.id);
                        return null;
                    }, r -> {
                        toast("Backup dihapus");
                        load();
                    }));
        }).show();
    }

    private void download(BackupItem b) {
        task(true, () -> { }, () -> {
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            Api.repoBackupDownload(b.id, bos);
            return SaveFiles.save(this, "backup-" + repoName + "-" + b.branch + "-" + b.id + ".zip",
                    bos.toByteArray(), "application/zip");
        }, path -> toast("Tersimpan di " + path));
    }

    private void askRestore(BackupItem b) {
        new androidx.appcompat.app.AlertDialog.Builder(this)
                .setTitle("Restore repo?")
                .setMessage("Isi \"" + repoName + "\" akan DIGANTI dengan isi backup ini (" + b.files
                        + " file, " + Fmt.dateTime(b.ts) + ").\nFile yang ga ada di backup dihapus.\n\n"
                        + "Tulis nama repo \"" + repoName + "\" buat konfirmasi.")
                .setPositiveButton("Restore", (d, w) -> askText("Konfirmasi", "nama repo", "", null, name -> {
                    if (!name.equals(repoName)) {
                        toast("Nama ga cocok — batal");
                        return;
                    }
                    task(() -> Api.repoBackupRestore(owner, repoName, b.id, name, null), r ->
                            runJob(r, "Restore " + repoName, j -> {
                                if (j.status.equals("error")) showTextDialog("Gagal", j.error);
                                else showTextDialog("Restore selesai", j.message);
                                load();
                            }));
                }))
                .setNegativeButton("Batal", null)
                .show();
    }
}
