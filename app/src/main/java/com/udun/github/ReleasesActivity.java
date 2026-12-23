package com.udun.github;

import android.widget.LinearLayout;
import android.os.Bundle;

import java.util.ArrayList;
import java.util.List;

/**
 * GitHub Release Manager (v1.35): buat release, generate changelog otomatis
 * dari commit, upload release assets, lihat riwayat versi & tag, hapus.
 */
public class ReleasesActivity extends ToolActivity {

    private Release latest;
    private List<Release> items = new ArrayList<>();
    private Release assetTarget;
    private final androidx.activity.result.ActivityResultLauncher<String> assetPicker =
            registerForActivityResult(new androidx.activity.result.contract.ActivityResultContracts.GetContent(),
                    uri -> {
                            Release r = assetTarget;
                            if (uri == null || r == null) return;
                            try {
                                android.database.Cursor cur = getContentResolver().query(uri, null, null, null, null);
                                String name = "asset.bin";
                                if (cur != null) {
                                    try {
                                        if (cur.moveToFirst()) {
                                            int ix = cur.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME);
                                            if (ix >= 0) name = cur.getString(ix);
                                        }
                                    } finally {
                                        cur.close();
                                    }
                                }
                                java.io.File tmp = new java.io.File(getCacheDir(), "release-asset-" + System.currentTimeMillis());
                                try (java.io.InputStream in = getContentResolver().openInputStream(uri);
                                     java.io.FileOutputStream out = new java.io.FileOutputStream(tmp)) {
                                    byte[] buf = new byte[64 * 1024];
                                    int n;
                                    while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                                }
                                java.io.File f = tmp;
                                String finalName = name;
                                task(true, () -> { }, () -> {
                                    Api.releaseUploadAsset(owner, repoName, r.id, f);
                                    return null;
                                }, x -> {
                                    toast("Asset \"" + finalName + "\" terunggah");
                                    f.delete();
                                    load();
                                });
                            } catch (Exception e) {
                                onError(e);
                            }
                        });
    private LinearLayout listBox;

    @Override
    protected String title() {
        return "RELEASE MANAGER";
    }

    @Override
    protected void build() {
        content.addView(buttonRow(
                button("RELEASE BARU", true, this::createDialog),
                button("TAG", false, this::tagsDialog)));
        content.addView(section("RIWAYAT RELEASE (ketuk = kelola)"));
        listBox = new LinearLayout(this);
        listBox.setOrientation(LinearLayout.VERTICAL);
        content.addView(listBox);
    }

    @Override
    protected void load() {
        task(() -> Api.releases(owner, repoName), r -> {
            latest = r.first;
            items = r.second;
            paint();
        });
    }

    private void paint() {
        runOnUiThread(() -> {
            listBox.removeAllViews();
            if (items.isEmpty()) {
                showEmpty("Belum ada release.\nTekan RELEASE BARU — isi tag (mis. v1.0.0) dan changelog bisa dibuat otomatis.");
                return;
            }
            showContent();
            for (Release r : items) {
                String sub = r.tag + (r.draft ? " · DRAFT" : "") + (r.prerelease ? " · prerelease" : "")
                        + (r.author.isEmpty() ? "" : " · @" + r.author) + " · " + Fmt.dateTime(r.publishedAt)
                        + (r.assets.isEmpty() ? "" : " · " + r.assets.size() + " asset")
                        + (r.url.isEmpty() ? "" : "\n" + r.url);
                listBox.addView(row((latest != null && r.id == latest.id ? "[TERBARU] " : "")
                        + (r.name.isEmpty() ? r.tag : r.name), sub, () -> itemMenu(r)));
            }
        });
    }

    private void createDialog() {
        android.widget.EditText tag = input("Nama tag", "v1.0.0", true);
        android.widget.EditText title = input("Judul release", "Rilis pertama", true);
        android.widget.EditText body = input("Catatan (markdown)", "", false);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.addView(tag);
        box.addView(title);
        box.addView(body);
        box.addView(text("Tips: tombol \"CHANGELOG AUTO\" menyusun catatan dari commit.", false, 11, R.color.ink_soft));
        new androidx.appcompat.app.AlertDialog.Builder(this)
                .setTitle("Release baru")
                .setView(box)
                .setPositiveButton("Buat", (d, w) -> {
                    if (tag.getText().toString().trim().isEmpty()) {
                        toast("Tag wajib diisi");
                        return;
                    }
                    task(() -> {
                        Api.releaseCreate(owner, repoName, tag.getText().toString().trim(),
                                title.getText().toString().trim(), body.getText().toString(), false, false);
                        return null;
                    }, r -> {
                        toast("Release dibuat");
                        load();
                    });
                })
                .setNeutralButton("CHANGELOG AUTO", (d, w) -> changelogDialog(tag.getText().toString().trim(), title, body))
                .setNegativeButton("Batal", null)
                .show();
    }

    private void changelogDialog(String tag, android.widget.EditText title, android.widget.EditText body) {
        if (tag.isEmpty()) {
            toast("Isi tag dulu (mis. v1.2.0)");
            return;
        }
        askText("Base (tag/branch sebelum)", "kosong = awal repo", "", null, base ->
                task(() -> Api.releaseChangelog(owner, repoName, base, tag), c ->
                        runOnUiThread(() -> {
                            body.setText(c.text);
                            toast(c.count + " commit dimasukkan ke catatan");
                        })));
    }

    private void tagsDialog() {
        task(() -> Api.releaseTags(owner, repoName), tags -> runOnUiThread(() -> {
            StringBuilder sb = new StringBuilder();
            if (tags.isEmpty()) sb.append("Belum ada tag.");
            for (TagInfo t : tags) sb.append(t.name).append(" → ").append(t.sha).append('\n');
            showTextDialog("Tag di repo ini", sb.toString());
        }));
    }

    private void itemMenu(Release r) {
        List<android.util.Pair<Integer, String>> acts = new ArrayList<>();
        acts.add(new android.util.Pair<>(R.drawable.ic_info, "Lihat catatan release"));
        acts.add(new android.util.Pair<>(R.drawable.ic_upload, "Upload asset (file)"));
        if (!r.assets.isEmpty()) {
            for (ReleaseAsset a : r.assets) {
                acts.add(new android.util.Pair<>(R.drawable.ic_file,
                        "Asset: " + a.name + " (" + Fmt.size(a.size) + ", " + a.downloads + "x) — hapus"));
            }
        }
        acts.add(new android.util.Pair<>(R.drawable.ic_trash, "Hapus release"));
        iconMenu(r.name.isEmpty() ? r.tag : r.name, acts, w -> {
            if (w == 0) {
                showTextDialog("Catatan release " + r.tag,
                        r.body.isEmpty() ? "(tanpa catatan)" : r.body);
            } else if (w == 1) {
                pickAndUploadAsset(r);
            } else if (w >= 2 && w < 2 + r.assets.size()) {
                ReleaseAsset a = r.assets.get(w - 2);
                confirm("Hapus asset?", a.name + " dihapus dari release " + r.tag + ".", "Hapus",
                        () -> task(() -> {
                            Api.releaseAssetDelete(owner, repoName, a.id);
                            return null;
                        }, x -> {
                            toast("Asset dihapus");
                            load();
                        }));
            } else {
                confirm("Hapus release?", "Release " + r.tag + " dihapus.\nTrik: hapus juga tag-nya di GitHub.", "Hapus",
                        () -> task(() -> {
                            Api.releaseDelete(owner, repoName, r.id, false);
                            return null;
                        }, x -> {
                            toast("Release dihapus");
                            load();
                        }));
            }
        }).show();
    }

    private void pickAndUploadAsset(Release r) {
        assetTarget = r;
        assetPicker.launch("*/*");
    }
}
