package com.udun.github;

import android.Manifest;
import android.content.ClipData;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.OpenableColumns;
import android.text.InputFilter;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.activity.OnBackPressedCallback;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.core.content.ContextCompat;

import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

public class BrowseActivity extends BaseActivity {

    private static final int RC_PICK_FILES = 101;
    private static final int RC_PICK_ZIP = 102;
    private static final int RC_SAVE = 103;
    private static final int RC_PICK_IMAGES = 104;
    private static final long MAX_EDIT_BYTES = 512 * 1024;
    private static final long MAX_UPLOAD_BYTES = 95L * 1024 * 1024;
    private static final long REFRESH_MS = 10_000L;

    private String owner;
    private String repoName;
    private String branch = "main";
    private String path = "";
    private final ArrayList<Item> items = new ArrayList<>();
    private ItemAdapter adapter;
    private TextView pathLabel;
    private View upBtn;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private boolean started = false;
    private boolean refreshing = false;
    private final Runnable ticker = new Runnable() {
        @Override
        public void run() {
            autoRefresh();
            ui.postDelayed(this, REFRESH_MS);
        }
    };
    private View selBar;
    private TextView selCount;

    /** Satu perubahan yang dikumpulin di staging dulu, baru dikirim sebagai SATU commit. */
    private static final class Staged {
        final String path;
        final Uri uri;
        final long size;
        final boolean delete;
        final boolean dir;
        /** Isi sudah siap (mis. hasil kompres gambar) — kalau diisi, uri diabaikan. */
        final byte[] bytes;

        Staged(String path, Uri uri, long size, boolean delete) {
            this(path, uri, size, delete, false, null);
        }

        Staged(String path, Uri uri, long size, boolean delete, boolean dir) {
            this(path, uri, size, delete, dir, null);
        }

        Staged(String path, Uri uri, long size, boolean delete, boolean dir, byte[] bytes) {
            this.path = path;
            this.uri = uri;
            this.size = size;
            this.delete = delete;
            this.dir = dir;
            this.bytes = bytes;
        }
    }

    private final LinkedHashMap<String, Staged> staged = new LinkedHashMap<>();
    private View stageBar;
    private TextView stageCount;
    private android.content.SharedPreferences prefs;

    // proses latar belakang (JobService): strip status + refresh pas selesai
    private TextView bgStatus;
    private boolean bgWasBusy = false;
    private boolean notifAsked = false;
    private final Runnable statusTick = new Runnable() {
        @Override
        public void run() {
            renderBg();
            if (JobService.busy()) ui.postDelayed(this, 1000);
        }
    };

    // dialog proses dapat tombol "Latar belakang"
    @Override
    protected android.util.Pair<String, String> bgRepo() {
        return new android.util.Pair<>(owner, repoName);
    }

    // mode pilih banyak: path item yang dipilih
    private final LinkedHashSet<String> selected = new LinkedHashSet<>();
    private boolean selecting() {
        return !selected.isEmpty();
    }

    // clipboard file manager (v1.34): salin/potong path -> tempel ke folder lain (1 commit)
    private final ArrayList<String> clipPaths = new ArrayList<>();
    private String clipRepo = "";
    private boolean clipCut = false;

    // yang lagi nunggu pilihan lokasi simpan (CreateDocument)
    private String pendingSaveFile = null;
    private String pendingSaveJob = null;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (!Api.loggedIn()) {
            goLogin();
            return;
        }
        owner = getIntent() == null ? null : getIntent().getStringExtra("owner");
        if (owner == null) {
            finish();
            return;
        }
        repoName = getIntent() == null ? null : getIntent().getStringExtra("name");
        if (repoName == null) {
            finish();
            return;
        }
        setContentView(R.layout.activity_browse);

        prefs = getSharedPreferences("udun_ui", Context.MODE_PRIVATE);
        pathLabel = findViewById(R.id.pathLabel);
        upBtn = findViewById(R.id.upFolderBtn);
        selBar = findViewById(R.id.selBar);
        selCount = findViewById(R.id.selCount);
        bgStatus = findViewById(R.id.bgStatus);
        stageBar = findViewById(R.id.stageBar);
        stageCount = findViewById(R.id.stageCount);
        findViewById(R.id.stageCommitBtn).setOnClickListener(v -> openStageCommit());
        findViewById(R.id.stageClearBtn).setOnClickListener(v ->
                confirm("Kosongkan staging", "Buang " + staged.size() + " perubahan yang belum di-commit?", "Buang", () -> {
                    staged.clear();
                    refreshStageBar();
                }));
        ListView list = findViewById(R.id.list);
        list.setEmptyView(findViewById(R.id.empty));
        adapter = new ItemAdapter();
        list.setAdapter(adapter);

        list.setOnItemClickListener((parent, view, pos, id) -> {
            Item it = items.get(pos);
            if (selecting()) toggle(it);
            else if (it.isDir()) {
                path = it.path;
                load();
            } else fileMenu(it);
        });
        list.setOnItemLongClickListener((parent, view, pos, id) -> {
            toggle(items.get(pos)); // tahan lama = mulai / lanjut pilih banyak
            return true;
        });

        ((ImageButton) findViewById(R.id.upFolderBtn)).setOnClickListener(v -> goUp());
        findViewById(R.id.addBtn).setOnClickListener(v -> showAddMenu(v));
        findViewById(R.id.closeBtn).setOnClickListener(v -> leave(() -> goRepos()));
        findViewById(R.id.selActionBtn).setOnClickListener(v -> {
            Item it = null;
            for (Item i : items) {
                if (selected.contains(i.path)) {
                    it = i;
                    break;
                }
            }
            if (it == null) return;
            clearSelection();
            if (it.isDir()) folderMenu(it);
            else fileMenu(it);
        });
        findViewById(R.id.selAllBtn).setOnClickListener(v -> selectAll());
        findViewById(R.id.selCancelBtn).setOnClickListener(v -> clearSelection());
        findViewById(R.id.selDeleteBtn).setOnClickListener(v -> deleteSelected());
        findViewById(R.id.selReviewBtn).setOnClickListener(v -> reviewSelected());
        findViewById(R.id.selCopyBtn).setOnClickListener(v -> clipSelected(false));
        findViewById(R.id.selCutBtn).setOnClickListener(v -> clipSelected(true));
        findViewById(R.id.pasteBtn).setOnClickListener(v -> pasteHere());
        findViewById(R.id.archiveBtn).setOnClickListener(v -> downloadRepo());
        // Tombol Actions (run/log workflow) sekarang ada di halaman Repo Saya;
        // file manager fokus ke file-file di repo yang lagi dibuka.

        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                if (selecting()) clearSelection();
                else if (!path.isEmpty()) goUp();
                else leave(() -> finish());
            }
        });

        load();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (started) autoRefresh(); // balik dari app lain / layar mati -> segarkan
        started = true;
        ui.removeCallbacks(ticker);
        ui.postDelayed(ticker, REFRESH_MS);
        watchBg();
    }

    @Override
    protected void onPause() {
        ui.removeCallbacks(ticker);
        ui.removeCallbacks(statusTick);
        super.onPause();
    }

    /* ----------------------- proses latar belakang ----------------------- */

    private void watchBg() {
        ui.removeCallbacks(statusTick);
        ui.post(statusTick);
    }

    /** Strip status di atas daftar file; kalau proses baru selesai -> segarkan daftar + tampilkan ringkasan. */
    private void renderBg() {
        if (isFinishing() || isDestroyed()) return;
        boolean busyNow = JobService.busy();
        String s = JobService.status;
        bgStatus.setVisibility(busyNow && !s.isEmpty() ? View.VISIBLE : View.GONE);
        bgStatus.setText(s);
        if (bgWasBusy && !busyNow) {
            load();
            String sum = JobService.takeSummary();
            if (sum != null) {
                new AlertDialog.Builder(this).setTitle("Proses latar belakang selesai").setMessage(sum)
                        .setPositiveButton("OK", null).show();
            }
        }
        bgWasBusy = busyNow;
    }

    /** Android 13+: minta izin notifikasi sekali, supaya progress di latar belakang kelihatan. */
    private void askNotifPermission() {
        if (notifAsked || Build.VERSION.SDK_INT < 33) return;
        notifAsked = true;
        if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 778);
        }
    }

    /** Refresh diam-diam (tanpa loading / dialog error), dilewati kalau lagi pilih banyak. */
    private void autoRefresh() {
        if (selecting() || refreshing || isFinishing() || isDestroyed()) return;
        final String reqPath = path;
        refreshing = true;
        POOL.execute(() -> {
            Object res;
            try {
                res = Api.tree(owner, repoName, reqPath);
            } catch (Exception e) {
                res = e;
            }
            final Object result = res;
            runOnUiThread(() -> {
                refreshing = false;
                if (isFinishing() || isDestroyed()) return;
                if (result instanceof TreeResult) {
                    TreeResult t = (TreeResult) result;
                    if (reqPath.equals(path) && !selecting() && !t.items.equals(items)) {
                        branch = t.branch;
                        items.clear();
                        items.addAll(t.items);
                        refreshSelection();
                        pathLabel.setText(owner + "/" + repoName + " · " + branch + "\n/" + path);
                    }
                } else if (result instanceof ApiException) {
                    if (((ApiException) result).authLost()) onError((ApiException) result);
                }
                // gagal sementara (sinyal jelek): abaikan, coba lagi nanti
            });
        });
    }

    /* --------------------------- helpers --------------------------- */

    /** Pesan commit selalu kosong -> server bikin otomatis. */
    private String msg() {
        return "";
    }

    private String join(String dir, String name) {
        return dir.isEmpty() ? name : dir + "/" + name;
    }

    private void goUp() {
        if (path.isEmpty()) {
            finish();
            return;
        }
        int i = path.lastIndexOf('/');
        path = i < 0 ? "" : path.substring(0, i);
        load();
    }

    private void load() {
        upBtn.setVisibility(path.isEmpty() ? View.GONE : View.VISIBLE);
        paintPaste();
        task(() -> Api.tree(owner, repoName, path), t -> {
            branch = t.branch;
            items.clear();
            items.addAll(t.items);
            selected.retainAll(pathsOf(items));
            refreshSelection();
            pathLabel.setText(owner + "/" + repoName + " · " + branch + "\n/" + path);
        });
    }

    private static LinkedHashSet<String> pathsOf(Iterable<Item> items) {
        LinkedHashSet<String> out = new LinkedHashSet<>();
        for (Item i : items) out.add(i.path);
        return out;
    }

    private String humanSize(long n) {
        if (n < 1024) return n + " B";
        if (n < 1024 * 1024) return String.format("%.1f KB", n / 1024.0);
        return String.format("%.1f MB", n / 1048576.0);
    }

    private String displayName(Uri uri) {
        try (android.database.Cursor c = getContentResolver().query(uri,
                new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                String n = c.getString(0);
                if (n != null && !n.trim().isEmpty()) return n;
            }
        }
        String last = uri.getLastPathSegment();
        if (last == null) return "file";
        int i = last.lastIndexOf('/');
        return i < 0 ? last : last.substring(i + 1);
    }

    private byte[] readUri(Uri uri) throws Exception {
        InputStream ins = getContentResolver().openInputStream(uri);
        if (ins == null) throw new Exception("Ga bisa baca file");
        try (InputStream in = ins) {
            java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[32 * 1024];
            int n;
            while ((n = in.read(buf)) >= 0) bo.write(buf, 0, n);
            return bo.toByteArray();
        }
    }

    private java.util.function.Consumer<Job> afterJob(String title) {
        return j -> {
            showJobSummary(j, title);
            load();
        };
    }

    /* ---------------------------- adapter -------------------------- */

    private class ItemAdapter extends ArrayAdapter<Item> {
        ItemAdapter() {
            super(BrowseActivity.this, 0, items);
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            View v = convertView != null ? convertView
                    : getLayoutInflater().inflate(R.layout.item_row, parent, false);
            Item item = items.get(position);
            ImageView icon = v.findViewById(R.id.icon);
            View panel = v.findViewById(R.id.rowPanel);
            if (selected.contains(item.path)) {
                icon.setImageResource(R.drawable.ic_check);
                icon.setImageTintList(ColorStateList.valueOf(ContextCompat.getColor(getContext(), R.color.white)));
                icon.setBackgroundResource(R.drawable.bg_chip_ink);
                panel.setBackgroundResource(R.drawable.bg_panel_selected);
            } else {
                icon.setImageResource(item.isDir() ? R.drawable.ic_folder : R.drawable.ic_file);
                icon.setImageTintList(ColorStateList.valueOf(ContextCompat.getColor(getContext(), R.color.ink)));
                icon.setBackgroundResource(R.drawable.bg_icon_box);
                panel.setBackgroundResource(R.drawable.bg_panel);
            }
            ((TextView) v.findViewById(R.id.name)).setText(item.name);
            ((TextView) v.findViewById(R.id.sub)).setText(item.isDir() ? "folder" : humanSize(item.size));
            return v;
        }
    }

    /* ------------------------ + menu & navigasi -------------------- */

    private void showAddMenu(View anchor) {
        iconMenu(null, Arrays.asList(
                        new android.util.Pair<>(R.drawable.ic_folder_add, "Folder baru"),
                        new android.util.Pair<>(R.drawable.ic_file, "Pilih file (staging, 1 commit)"),
                        new android.util.Pair<>(R.drawable.ic_upload, "Upload gambar (kompres otomatis)"),
                        new android.util.Pair<>(R.drawable.ic_zip, "Upload zip")),
                which -> {
                    if (which == 0) makeFolder();
                    else if (which == 1) pickFiles();
                    else if (which == 2) pickImages();
                    else pickZip();
                }).show();
    }

    /** Tombol X: balik ke daftar repo (halaman repo). */
    private void goRepos() {
        startActivity(new Intent(this, ReposActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP));
        finish();
    }

    /* --------------------------- pilih banyak ---------------------- */

    private void toggle(Item it) {
        if (!selected.remove(it.path)) selected.add(it.path);
        refreshSelection();
    }

    private void selectAll() {
        if (selected.size() == items.size()) selected.clear();
        else for (Item i : items) selected.add(i.path);
        refreshSelection();
    }

    private void clearSelection() {
        selected.clear();
        refreshSelection();
    }

    private void refreshSelection() {
        selBar.setVisibility(selecting() ? View.VISIBLE : View.GONE);
        selCount.setText(selected.size() + " dipilih");
        // satu item terpilih -> tombol MENU buat download / edit / rename
        findViewById(R.id.selActionBtn).setVisibility(selected.size() == 1 ? View.VISIBLE : View.GONE);
        adapter.notifyDataSetChanged();
    }

    /* ------------------- clipboard: salin / potong / tempel (v1.34) ------------------- */

    /** Masukkan semua item terpilih ke clipboard (salin atau potong). */
    private void clipSelected(boolean cut) {
        if (selected.isEmpty()) return;
        clipPaths.clear();
        clipPaths.addAll(selected);
        clipRepo = owner + "/" + repoName;
        clipCut = cut;
        selected.clear();
        refreshSelection();
        paintPaste();
        toast((cut ? "Dipotong: " : "Disalin: ") + clipPaths.size() + " item — buka folder tujuan lalu TEMPEL");
    }

    /** Tampilkan/sembunyikan tombol TEMPEL di header sesuai isi clipboard. */
    private void paintPaste() {
        View b = findViewById(R.id.pasteBtn);
        if (b == null) return;
        boolean mine = clipPaths.size() > 0 && clipRepo.equalsIgnoreCase(owner + "/" + repoName);
        b.setVisibility(mine ? View.VISIBLE : View.GONE);
    }

    /** Tempel isi clipboard ke folder yang lagi dibuka (1 commit lewat job server). */
    private void pasteHere() {
        if (clipPaths.isEmpty()) {
            toast("Clipboard kosong — salin / potong dulu");
            return;
        }
        if (!clipRepo.equalsIgnoreCase(owner + "/" + repoName)) {
            toast("Clipboard dari repo lain (" + clipRepo + ") ga bisa ditempel di sini");
            return;
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < clipPaths.size() && i < 8; i++) {
            sb.append(clipCut ? "→ pindah: " : "→ salin: ").append(clipPaths.get(i)).append('\n');
        }
        if (clipPaths.size() > 8) sb.append("… +").append(clipPaths.size() - 8).append(" lagi\n");
        String dest = path.isEmpty() ? "(root repo)" : path + "/";
        confirm(clipCut ? "Potong — tempel di sini?" : "Tempel di sini?",
                (clipCut ? "PINDAH " : "SALIN ") + clipPaths.size() + " item ke " + dest
                        + "\n\n" + sb + "\nSemuanya 1 commit.",
                clipCut ? "Pindah" : "Salin",
                () -> task(() -> Api.copyPaths(owner, repoName, new ArrayList<>(clipPaths), path, clipCut, "", false),
                        id -> {
                            if (clipCut) {
                                clipPaths.clear();
                                paintPaste();
                            }
                            runJob(id, clipCut ? "Pindah item" : "Salin item", afterJob("Selesai"));
                        }));
    }


    private void deleteSelected() {
        ArrayList<Item> targets = new ArrayList<>();
        for (Item i : items) {
            if (selected.contains(i.path)) targets.add(i);
        }
        if (targets.isEmpty()) return;
        int dirs = 0;
        for (Item t : targets) {
            if (t.isDir()) dirs++;
        }
        StringBuilder warn = new StringBuilder("Hapus " + targets.size() + " item?");
        if (dirs > 0) warn.append("\n\n").append(dirs).append(" folder akan dihapus beserta SELURUH isinya.");
        warn.append("\n\nSemuanya dihapus dalam 1 commit (1 build), bukan satu-satu.");
        new AlertDialog.Builder(this).setTitle("Hapus yang dipilih").setMessage(warn.toString())
                .setPositiveButton("Hapus", (d, w) -> {
                    StringBuilder sb = new StringBuilder();
                    ArrayList<String> paths = new ArrayList<>();
                    for (Item t : targets) {
                        sb.append("− ").append(t.path).append(t.isDir() ? "/" : "").append('\n');
                        paths.add(t.path);
                    }
                    commitDialog("Hapus " + targets.size() + " item", sb.toString().trim(), "Hapus", null,
                            paths, 0, paths.size(),
                            (message, skip) -> task(() -> Api.deletePaths(owner, repoName, paths, message, skip), id -> {
                                selected.clear();
                                runJob(id, "Hapus item", afterJob("Dihapus"));
                            }));
                })
                .setNeutralButton("Masuk staging", (d, w) -> {
                    for (Item t : targets) staged.put(t.path, new Staged(t.path, null, 0, true, t.isDir()));
                    selected.clear();
                    refreshSelection();
                    refreshStageBar();
                })
                .setNegativeButton("Batal", null).show();
    }

    /* ------------------------- menu file/folder -------------------- */

    private void fileMenu(final Item it) {
        iconMenu(it.name, Arrays.asList(
                        new android.util.Pair<>(R.drawable.ic_download, "Download"),
                        new android.util.Pair<>(R.drawable.ic_edit, "Edit isi (teks)"),
                        new android.util.Pair<>(R.drawable.ic_robot, "AI Review file ini"),
                        new android.util.Pair<>(R.drawable.ic_move, "Rename / Pindah"),
                        new android.util.Pair<>(R.drawable.ic_restore, "Salin ke clipboard"),
                        new android.util.Pair<>(R.drawable.ic_move, "Potong (pindah ke clipboard)"),
                        new android.util.Pair<>(R.drawable.ic_trash, "Hapus")),
                w -> {
                    if (w == 0) saveFilePicker(it);
                    else if (w == 1) editFile(it);
                    else if (w == 2) reviewFiles(new ArrayList<>(java.util.Collections.singletonList(it.path)));
                    else if (w == 3) renameItem(it);
                    else if (w == 4) {
                        clipPaths.clear();
                        clipPaths.add(it.path);
                        clipRepo = owner + "/" + repoName;
                        clipCut = false;
                        paintPaste();
                        toast("Disalin — buka folder tujuan lalu TEMPEL");
                    } else if (w == 5) {
                        clipPaths.clear();
                        clipPaths.add(it.path);
                        clipRepo = owner + "/" + repoName;
                        clipCut = true;
                        paintPaste();
                        toast("Dipotong — buka folder tujuan lalu TEMPEL");
                    } else confirm("Hapus file", "Hapus " + it.path + "?", "Hapus", () ->
                            task(() -> {
                                Api.deleteFile(owner, repoName, it.path, msg());
                                return null;
                            }, x -> {
                                toast("Dihapus");
                                load();
                            }));
                }).show();
    }

    private void folderMenu(final Item it) {
        iconMenu(it.name, Arrays.asList(
                        new android.util.Pair<>(R.drawable.ic_zip, "Download folder (ZIP)"),
                        new android.util.Pair<>(R.drawable.ic_move, "Rename / Pindah"),
                        new android.util.Pair<>(R.drawable.ic_robot, "AI Review isi folder"),
                        new android.util.Pair<>(R.drawable.ic_restore, "Salin folder ke clipboard"),
                        new android.util.Pair<>(R.drawable.ic_move, "Potong folder ke clipboard"),
                        new android.util.Pair<>(R.drawable.ic_trash, "Hapus folder + isinya")),
                w -> {
                    if (w == 0) downloadFolder(it);
                    else if (w == 1) renameItem(it);
                    else if (w == 2) reviewFolder(it);
                    else if (w == 3) {
                        clipPaths.clear();
                        clipPaths.add(it.path);
                        clipRepo = owner + "/" + repoName;
                        clipCut = false;
                        paintPaste();
                        toast("Disalin — buka folder tujuan lalu TEMPEL");
                    } else if (w == 4) {
                        clipPaths.clear();
                        clipPaths.add(it.path);
                        clipRepo = owner + "/" + repoName;
                        clipCut = true;
                        paintPaste();
                        toast("Dipotong — buka folder tujuan lalu TEMPEL");
                    } else confirm("Hapus folder", "Hapus " + it.path + "/ beserta SELURUH isinya?", "Hapus", () ->
                            task(() -> Api.deleteFolder(owner, repoName, it.path, msg()), id ->
                                    runJob(id, "Hapus folder", afterJob("Folder dihapus"))));
                }).show();
    }

    private void renameItem(final Item it) {
        askText("Rename / Pindah", "path baru", it.path, to -> {
            if (to.isEmpty() || to.equals(it.path)) return;
            task(() -> Api.move(owner, repoName, it.path, to, msg()), jobId -> {
                if (jobId == null) {
                    toast("Dipindah");
                    load();
                } else {
                    runJob(jobId, "Pindah folder", afterJob("Folder dipindah"));
                }
            });
        });
    }

    /**
     * Edit file lewat editor lengkap (v1.32): syntax highlighting, undo/redo,
     * cari & ganti, dan perbandingan perubahan sebelum commit. Halaman daftar
     * otomatis segarkan pas balik dari editor (autoRefresh di onResume).
     */
    private void editFile(final Item it) {
        if (it.size > MAX_EDIT_BYTES) {
            toast("File kegedean buat diedit di HP (maks 512 KB)");
            return;
        }
        startActivity(new Intent(this, EditorActivity.class)
                .putExtra("owner", owner)
                .putExtra("name", repoName)
                .putExtra("path", it.path));
    }

    private void makeFolder() {
        askText("Folder baru", "nama (boleh api/v2)", name -> {
            if (name.isEmpty()) return;
            final String target = join(path, name.trim());
            task(() -> {
                Api.mkdir(owner, repoName, target, msg());
                return null;
            }, x -> {
                path = target;
                while (path.startsWith("/")) path = path.substring(1);
                while (path.endsWith("/")) path = path.substring(0, path.length() - 1);
                toast("Folder dibuat");
                load();
            });
        });
    }

    /* --------------------- AI review (v1.33) -------------------- */

    /** Review semua file yang dipilih (pilih banyak di daftar). */
    private void reviewSelected() {
        ArrayList<String> targets = new ArrayList<>();
        for (Item i : items) {
            if (selected.contains(i.path) && !i.isDir()) targets.add(i.path);
        }
        if (targets.isEmpty()) {
            toast("Pilih minimal 1 file (bukan folder)");
            return;
        }
        reviewFiles(targets);
    }

    private void reviewFiles(ArrayList<String> targets) {
        clearSelection();
        startActivity(new Intent(this, ReviewActivity.class)
                .putExtra("owner", owner)
                .putExtra("name", repoName)
                .putExtra("path", path)
                .putStringArrayListExtra("paths", targets));
    }

    /** Review isi 1 folder: daftar file langsung di folder itu dikirim ke reviewer. */
    private void reviewFolder(final Item it) {
        task(() -> Api.tree(owner, repoName, it.path), t -> {
            ArrayList<String> targets = new ArrayList<>();
            for (Item i : t.items) {
                if (!i.isDir()) targets.add(i.path);
            }
            if (targets.isEmpty()) {
                toast("Folder ga punya file langsung (cuma subfolder)");
                return;
            }
            reviewFiles(targets);
        });
    }

    /* ------------------ download folder (ZIP, v1.33) ------------------ */

    /** Download 1 folder sebagai ZIP: job archive?folder=... lalu simpan via picker. */
    private void downloadFolder(final Item it) {
        task(() -> Api.startArchiveFolder(owner, repoName, it.path), id -> {
            bgSaveName = it.name + "-" + branch + ".zip";
            runJob(id, "Kumpulin folder " + it.name, j -> {
                if ("done".equals(j.status) && j.hasResult) {
                    pendingSaveJob = id;
                    pendingSaveFile = null;
                    Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
                    i.addCategory(Intent.CATEGORY_OPENABLE);
                    i.setType("application/zip");
                    i.putExtra(Intent.EXTRA_TITLE, it.name + "-" + branch + ".zip");
                    launchForResult(i, RC_SAVE);
                } else {
                    showJobSummary(j);
                }
            });
        });
    }

    /* ------------------ upload gambar (v1.33) ------------------ */

    /** Pilih gambar dari galeri (banyak sekaligus) -> dikompres -> staging -> 1 commit. */
    private void pickImages() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("image/*");
        i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        launchForResult(i, RC_PICK_IMAGES);
    }

    /**
     * Kompres 1 gambar: sisi terpanjang maks 1600 px. PNG dipertahankan
     * (transparansi aman), lainnya jadi JPEG kualitas 85. Return null kalau
     * ga bisa dibaca sebagai gambar.
     */
    private byte[] compressImage(Uri uri, boolean asPng) throws Exception {
        android.graphics.BitmapFactory.Options o = new android.graphics.BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        try (InputStream in = getContentResolver().openInputStream(uri)) {
            if (in == null) throw new Exception("Ga bisa baca gambar");
            android.graphics.BitmapFactory.decodeStream(in, null, o);
        }
        if (o.outWidth <= 0 || o.outHeight <= 0) return null;
        int sample = 1;
        while (Math.max(o.outWidth, o.outHeight) / (sample * 2) >= 1600) sample *= 2;
        android.graphics.BitmapFactory.Options opt = new android.graphics.BitmapFactory.Options();
        opt.inSampleSize = sample;
        android.graphics.Bitmap bmp;
        try (InputStream in = getContentResolver().openInputStream(uri)) {
            if (in == null) throw new Exception("Ga bisa baca gambar");
            bmp = android.graphics.BitmapFactory.decodeStream(in, null, opt);
        }
        if (bmp == null) return null;
        int maxSide = Math.max(bmp.getWidth(), bmp.getHeight());
        if (maxSide > 1600) {
            float scale = 1600f / maxSide;
            bmp = android.graphics.Bitmap.createScaledBitmap(bmp,
                    Math.max(1, Math.round(bmp.getWidth() * scale)),
                    Math.max(1, Math.round(bmp.getHeight() * scale)), true);
        }
        java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
        bmp.compress(asPng ? android.graphics.Bitmap.CompressFormat.PNG : android.graphics.Bitmap.CompressFormat.JPEG,
                asPng ? 100 : 85, bo);
        bmp.recycle();
        return bo.toByteArray();
    }

    /** Gambar terpilih dikompres lalu masuk staging (dikirim 1 commit bareng file lain). */
    private void stageImages(java.util.List<Uri> uris) {
        if (uris.isEmpty()) return;
        final String dir = path;
        int idx = 0;
        int failed = 0;
        ArrayList<String> added = new ArrayList<>();
        for (Uri uri : uris) {
            idx++;
            String name;
            try {
                name = displayName(uri);
            } catch (Exception e) {
                name = "gambar" + idx + ".jpg";
            }
            boolean isPng = name.toLowerCase(java.util.Locale.ROOT).endsWith(".png");
            if (!name.toLowerCase(java.util.Locale.ROOT).matches(".*\\.(jpe?g|png|webp)$")) {
                name = name + ".jpg";
                isPng = false;
            }
            byte[] bytes;
            try {
                bytes = compressImage(uri, isPng);
            } catch (Exception e) {
                bytes = null;
            }
            if (bytes == null) {
                failed++;
                continue;
            }
            String target = join(dir, name);
            int n = 2;
            while (staged.containsKey(target)) { // jangan timpa file lain di staging
                int dot = name.lastIndexOf('.');
                String base = dot > 0 ? name.substring(0, dot) : name;
                String ext = dot > 0 ? name.substring(dot) : ".jpg";
                target = join(dir, base + "-" + n + ext);
                n++;
            }
            staged.put(target, new Staged(target, uri, bytes.length, false, false, bytes));
            added.add(target);
        }
        refreshStageBar();
        if (failed > 0) toast(failed + " gambar gagal dibaca (dilewati)");
        if (!added.isEmpty()) toast(added.size() + " gambar dikompres & masuk staging");
        openStageCommit();
    }


    /* ------------------------ upload file biasa -------------------- */

    private void pickFiles() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        launchForResult(i, RC_PICK_FILES);
    }

    /** File yang dipilih dikumpulin ke staging (BELUM dikirim). Dikirim sekaligus jadi 1 commit. */
    private void stageUris(java.util.List<Uri> uris) {
        if (uris.isEmpty()) return;
        final String dir = path;
        ArrayList<String> tooBig = new ArrayList<>();
        int idx = 0;
        for (Uri uri : uris) {
            idx++;
            String name;
            try {
                name = displayName(uri);
            } catch (Exception e) {
                name = "file" + idx;
            }
            long size;
            try {
                size = uriSize(uri);
            } catch (Exception e) {
                size = 0L;
            }
            if (size > MAX_UPLOAD_BYTES) {
                tooBig.add(name);
                continue;
            }
            String target = join(dir, name);
            staged.put(target, new Staged(target, uri, size, false));
        }
        refreshStageBar();
        if (!tooBig.isEmpty()) toast("Dilewati (maks 95 MB): " + joinNames(tooBig));
        openStageCommit();
    }

    private static String joinNames(java.util.List<String> names) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < names.size(); i++) {
            if (i > 0) sb.append(", ");
            sb.append(names.get(i));
        }
        return sb.toString();
    }

    private long uriSize(Uri uri) {
        try (android.database.Cursor c = getContentResolver().query(uri,
                new String[]{OpenableColumns.SIZE}, null, null, null)) {
            if (c != null && c.moveToFirst() && !c.isNull(0)) return c.getLong(0);
        }
        return 0L;
    }

    private void refreshStageBar() {
        stageBar.setVisibility(staged.isEmpty() ? View.GONE : View.VISIBLE);
        int dels = 0, adds = 0;
        for (Staged s : staged.values()) {
            if (s.delete) dels++;
            else adds++;
        }
        ArrayList<String> t = new ArrayList<>();
        if (adds > 0) t.add(adds + " file");
        if (dels > 0) t.add(dels + " dihapus");
        stageCount.setText("Staging: " + joinDot(t) + "\nbelum di-commit");
    }

    private static String joinDot(java.util.List<String> t) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < t.size(); i++) {
            if (i > 0) sb.append(" · ");
            sb.append(t.get(i));
        }
        return sb.toString();
    }

    private String stageSummary() {
        StringBuilder sb = new StringBuilder();
        for (Staged st : staged.values()) {
            if (st.delete) {
                sb.append("− ").append(st.path).append(st.dir ? "/  (folder + isinya)" : "").append('\n');
            } else {
                sb.append("+ ").append(st.path).append("  ").append(humanSize(st.size)).append('\n');
            }
        }
        String s = sb.toString();
        return s.isEmpty() ? s : s.substring(0, s.length() - 1);
    }

    private void openStageCommit() {
        if (staged.isEmpty()) return;
        int dels = 0, adds = 0;
        for (Staged s : staged.values()) {
            if (s.delete) dels++;
            else adds++;
        }
        ArrayList<String> aiPaths = new ArrayList<>();
        for (Staged s : staged.values()) {
            if (!s.delete) aiPaths.add(s.path);
        }
        String head = adds + " file tambah/timpa, " + dels + " hapus. Semuanya jadi 1 commit.\n\n";
        commitDialog("Commit " + staged.size() + " perubahan", head + stageSummary(), "Commit",
                new android.util.Pair<>("Tambah file", (Runnable) this::pickFiles),
                aiPaths, adds, dels,
                (message, skip) -> commitStaged(message, skip));
    }

    /** Gabung semua perubahan staging jadi 1 zip sementara -> server bikin SATU commit. */
    private void commitStaged(final String message, final boolean skip) {
        final java.util.List<Staged> changes = new ArrayList<>(staged.values());
        askNotifPermission();
        task(() -> {
            File dir = new File(getCacheDir(), "pending-zip");
            dir.mkdirs();
            File f = new File(dir, "c" + System.currentTimeMillis() + ".zip");
            try {
                ZipOutputStream zo = new ZipOutputStream(new BufferedOutputStream(new FileOutputStream(f)));
                try {
                    ArrayList<Staged> dels = new ArrayList<>();
                    for (Staged c : changes) {
                        if (c.delete) dels.add(c);
                    }
                    if (!dels.isEmpty()) {
                        zo.putNextEntry(new ZipEntry("__udun_deletes__.txt"));
                        StringBuilder sb = new StringBuilder();
                        for (Staged d : dels) {
                            if (sb.length() > 0) sb.append('\n');
                            sb.append(d.path);
                        }
                        zo.write(sb.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
                        zo.closeEntry();
                    }
                    for (Staged c : changes) {
                        if (c.delete) continue;
                        if (c.bytes != null) {
                            // isi sudah siap (hasil kompres gambar) -> langsung tulis
                            zo.putNextEntry(new ZipEntry(c.path));
                            zo.write(c.bytes);
                            zo.closeEntry();
                            continue;
                        }
                        InputStream in = getContentResolver().openInputStream(c.uri);
                        if (in == null) throw new Exception("Ga bisa baca " + c.path);
                        try (InputStream src = in) {
                            zo.putNextEntry(new ZipEntry(c.path));
                            byte[] buf = new byte[64 * 1024];
                            int n;
                            while ((n = src.read(buf)) >= 0) zo.write(buf, 0, n);
                            zo.closeEntry();
                        }
                    }
                } finally {
                    zo.close();
                }
                if (f.length() > MAX_UPLOAD_BYTES) {
                    f.delete();
                    throw new Exception("Total perubahan kegedean (maks 95 MB per commit). Kurangi file-nya.");
                }
            } catch (Exception e) {
                f.delete();
                throw e;
            }
            return f;
        }, f -> {
            try {
                JobService.startZip(this, owner, repoName, "commit", "perubahan.zip", "", message, skip, f);
                staged.clear();
                refreshStageBar();
                toast("Commit diproses di latar belakang. Pantau lewat notifikasi.");
                watchBg();
            } catch (Exception e) {
                f.delete();
                onError(e);
            }
        });
    }

    /** Kalau masih ada staging, tanya dulu sebelum keluar supaya perubahan ga hilang diam-diam. */
    private void leave(Runnable action) {
        if (staged.isEmpty()) {
            action.run();
            return;
        }
        confirm("Ada perubahan belum di-commit", staged.size() + " perubahan di staging akan hilang kalau keluar.", "Keluar & buang", () -> {
            staged.clear();
            action.run();
        });
    }

    /** Toggle-able opsional commit (dipakai dialog). */
    interface CommitOk {
        void ok(String message, boolean skip);
    }

    /**
     * Dialog opsi commit: ringkasan perubahan + kolom pesan commit + toggle skip build.
     * [neutral] = tombol tambahan (mis. "Tambah file"). Pilihan skip build diingat.
     */
    private void commitDialog(String title, String summary, String positive,
                              android.util.Pair<String, Runnable> neutral, CommitOk onOk) {
        commitDialog(title, summary, positive, neutral, null, 0, 0, onOk);
    }

    /**
     * Versi dengan tombol PESAN AI (v1.34): server menyaran pesan commit dari
     * daftar path yang berubah (AI kalau dikonfigurasi, heuristik kalau tidak).
     * [aiPaths] boleh null = tanpa tombol AI.
     */
    private void commitDialog(String title, String summary, String positive,
                              android.util.Pair<String, Runnable> neutral,
                              java.util.List<String> aiPaths, int added, int removed, CommitOk onOk) {
        float dp = getResources().getDisplayMetrics().density;
        int pad = (int) (20 * dp);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(pad, pad / 2, pad, 0);

        TextView tv = new TextView(this);
        tv.setText(summary);
        tv.setTypeface(Typeface.MONOSPACE);
        tv.setTextSize(12f);
        tv.setTextColor(ContextCompat.getColor(this, R.color.ink));
        ScrollView sv = new ScrollView(this);
        sv.addView(tv);
        int lines = summary.split("\n").length;
        int h = (int) Math.min((lines * 18 + 12) * dp, 200 * dp);
        box.addView(sv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, h));

        final EditText et = new EditText(this);
        et.setHint("Pesan commit (kosong = otomatis)");
        et.setFilters(new InputFilter[]{new InputFilter.LengthFilter(200)});
        et.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        box.addView(et);

        if (aiPaths != null && !aiPaths.isEmpty()) {
            android.widget.Button aiBtn = new android.widget.Button(this, null, 0);
            aiBtn.setText("PESAN AI");
            aiBtn.setBackgroundResource(R.drawable.bg_btn_paper);
            aiBtn.setTextColor(ContextCompat.getColor(this, R.color.ink));
            aiBtn.setOnClickListener(v -> {
                aiBtn.setEnabled(false);
                task(false, () -> aiBtn.setEnabled(true),
                        () -> Api.aiCommitMsg(owner, repoName,
                                new ArrayList<>(aiPaths.subList(0, Math.min(aiPaths.size(), 30))),
                                null, added, 0, removed),
                        res -> {
                            aiBtn.setEnabled(true);
                            if (res.message.isEmpty()) {
                                toast("AI ga bisa menyaran pesan sekarang");
                                return;
                            }
                            et.setText(res.message);
                            et.setSelection(et.getText().length());
                            toast(res.source.equals("ai") ? "Saran dari AI diisi" : "Saran otomatis diisi");
                        });
            });
            box.addView(aiBtn, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }

        final android.widget.CheckBox cb = new android.widget.CheckBox(this);
        cb.setText("Skip build (tambah [skip ci] di pesan)");
        cb.setChecked(prefs.getBoolean("skip_build", false));
        box.addView(cb);

        AlertDialog.Builder b = new AlertDialog.Builder(this).setTitle(title).setView(box)
                .setPositiveButton(positive, (d, w) -> {
                    prefs.edit().putBoolean("skip_build", cb.isChecked()).apply();
                    onOk.ok(et.getText().toString().trim(), cb.isChecked());
                })
                .setNegativeButton("Batal", null);
        if (neutral != null) {
            b.setNeutralButton(neutral.first, (d, w) -> neutral.second.run());
        }
        b.show();
    }

    /* ------------------------------ ZIP ----------------------------- */

    private void pickZip() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        i.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{
                "application/zip", "application/x-zip-compressed", "application/octet-stream"});
        launchForResult(i, RC_PICK_ZIP);
    }

    private void askZipMode(String name, byte[] bytes) {
        String base = name.toLowerCase(java.util.Locale.ROOT).endsWith(".zip")
                ? name.substring(0, name.length() - 4) : name;
        iconMenu("Mode untuk " + name, Arrays.asList(
                        new android.util.Pair<>(R.drawable.ic_upload,
                                "Deploy: sinkron repo = zip (cuma file baru/berubah, file lama yang ga ada di zip dihapus; semuanya 1 commit)"),
                        new android.util.Pair<>(R.drawable.ic_folder_add, "Ekstrak ke folder baru: " + join(path, base) + "/"),
                        new android.util.Pair<>(R.drawable.ic_download, "Ekstrak ke root repo, tanpa hapus apa pun")),
                w -> {
                    if (w == 0) {
                        confirm("Deploy — bahaya",
                                "File di repo yang TIDAK ada di zip akan dihapus (setelah upload sukses semua). Lanjut?",
                                "Deploy", () -> zipOptions("deploy", name, "", bytes));
                    } else if (w == 1) {
                        zipOptions("folder", name, join(path, base), bytes);
                    } else {
                        zipOptions("root", name, "", bytes);
                    }
                }).setNegativeButton("Batal", null).show();
    }

    /** Pesan commit + skip build dulu, baru zip dikirim. Berapa pun isi zip, hasilnya 1 commit. */
    private void zipOptions(String mode, String name, String folder, byte[] bytes) {
        commitDialog("Opsi commit", "Zip: " + name + "\nSemua isinya jadi 1 commit (1 build).", "Mulai", null,
                (message, skip) -> startZip(mode, name, folder, bytes, message, skip));
    }

    /** Zip diproses JobService (upload + pantau + notifikasi), jadi aman ditinggal / layar dimatiin. */
    private void startZip(final String mode, final String name, final String folder,
                          final byte[] bytes, final String message, final boolean skip) {
        askNotifPermission();
        task(() -> {
            File dir = new File(getCacheDir(), "pending-zip");
            dir.mkdirs();
            File f = new File(dir, "z" + System.currentTimeMillis() + ".zip");
            try (OutputStream o = new FileOutputStream(f)) {
                o.write(bytes);
            }
            return f;
        }, f -> {
            try {
                JobService.startZip(this, owner, repoName, mode, name, folder, message, skip, f);
                toast("Diproses di latar belakang. Boleh ditinggal, pantau lewat notifikasi.");
                watchBg();
            } catch (Exception e) {
                f.delete();
                onError(e);
            }
        });
    }

    /* --------------------------- download -------------------------- */

    private void saveFilePicker(Item it) {
        pendingSaveFile = it.path;
        pendingSaveJob = null;
        Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("application/octet-stream");
        i.putExtra(Intent.EXTRA_TITLE, it.name);
        launchForResult(i, RC_SAVE);
    }

    private void downloadRepo() {
        task(() -> Api.startArchive(owner, repoName), id -> {
            bgSaveName = repoName + "-" + branch + ".zip";
            runJob(id, "Kumpulin isi repo", j -> {
                if ("done".equals(j.status) && j.hasResult) {
                    pendingSaveJob = id;
                    pendingSaveFile = null;
                    Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
                    i.addCategory(Intent.CATEGORY_OPENABLE);
                    i.setType("application/zip");
                    i.putExtra(Intent.EXTRA_TITLE, repoName + "-" + branch + ".zip");
                    launchForResult(i, RC_SAVE);
                } else {
                    showJobSummary(j);
                }
            });
        });
    }

    private void saveTo(Uri uri) {
        final String file = pendingSaveFile;
        final String job = pendingSaveJob;
        pendingSaveFile = null;
        pendingSaveJob = null;
        task(() -> {
            OutputStream out = getContentResolver().openOutputStream(uri);
            if (out == null) throw new Exception("Ga bisa nulis ke lokasi itu");
            try (OutputStream o = out) {
                if (file != null) {
                    Api.downloadFile(owner, repoName, file, o);
                } else if (job != null) {
                    Api.jobResult(job, o);
                }
            }
            return null;
        }, x -> toast("Tersimpan"));
    }

    /* ------------------------ hasil picker ------------------------- */

    @SuppressWarnings("deprecation")
    @Override
    protected void onResult(int requestCode, int resultCode, Intent data) {
        if (resultCode != RESULT_OK || data == null) return;
        if (requestCode == RC_PICK_FILES) {
            ArrayList<Uri> uris = new ArrayList<>();
            ClipData clip = data.getClipData();
            if (clip != null) {
                for (int n = 0; n < clip.getItemCount(); n++) uris.add(clip.getItemAt(n).getUri());
            } else if (data.getData() != null) {
                uris.add(data.getData());
            }
            stageUris(uris);
        } else if (requestCode == RC_PICK_IMAGES) {
            ArrayList<Uri> uris = new ArrayList<>();
            ClipData clip = data.getClipData();
            if (clip != null) {
                for (int n = 0; n < clip.getItemCount(); n++) uris.add(clip.getItemAt(n).getUri());
            } else if (data.getData() != null) {
                uris.add(data.getData());
            }
            stageImages(uris);
        } else if (requestCode == RC_PICK_ZIP) {
            Uri uri = data.getData();
            if (uri == null) return;
            final String name = displayName(uri);
            task(() -> readUri(uri), bytes -> {
                if (bytes.length > MAX_UPLOAD_BYTES) toast("Zip kegedean (maks 95 MB)");
                else askZipMode(name.toLowerCase(java.util.Locale.ROOT).endsWith(".zip") ? name : name + ".zip", bytes);
            });
        } else if (requestCode == RC_SAVE) {
            if (data.getData() != null) saveTo(data.getData());
        }
    }
}
