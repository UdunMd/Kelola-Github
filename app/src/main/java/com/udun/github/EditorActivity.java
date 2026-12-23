package com.udun.github;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.InputType;
import android.text.SpannableStringBuilder;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.annotation.Nullable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Editor kode (v1.34 — multi-tab + autocomplete + pencarian global):
 * • Syntax highlighting (CodeHighlighter — deteksi bahasa dari ekstensi file)
 * • Undo & redo (riwayat snapshot, maks 100 langkah)
 * • Cari teks + ganti (per satu / ganti semua) DALAM FILE
 * • Pencarian GLOBAL seluruh repo (nama file + isi) → langsung buka file
 * • MULTI-TAB: buka banyak file sekaligus (tombol +), status edit per tab
 * • Autocomplete: kata dari dokumen + keyword bahasa (maks 5 saran)
 * • Perbandingan perubahan (diff) SEBELUM commit + SARAN PESAN COMMIT AI
 * • Simpan = 1 commit lewat Api.upload
 * Mode viewer (showViewer): buka teks read-only + cari (dipakai lihat diff PR).
 */
public class EditorActivity extends BaseActivity {

    private static final long HIGHLIGHT_DELAY = 350L;
    private static final int UNDO_MAX = 100;
    private static final int UNDO_CHARS_MAX = 8_000_000;
    private static final int MAX_OPEN_TABS = 8;

    /** Keadaan 1 tab (file terbuka). Tab aktif disinkron ke field class. */
    private static final class Tab {
        final String path;
        final String fileName;
        String text = "";
        String original = "";
        boolean loaded;
        boolean dirty;
        final ArrayDeque<String> undoStack = new ArrayDeque<>();
        final ArrayDeque<String> redoStack = new ArrayDeque<>();
        String lastSnapshot;

        Tab(String path) {
            this.path = path;
            this.fileName = path.substring(path.lastIndexOf('/') + 1);
        }
    }

    private String owner;
    private String repoName;
    private String path;           // path tab awal (dari BrowseActivity)
    private String fileName;
    private boolean viewer;
    private boolean readOnly;

    // Tab aktif (field disinkron dengan tabs.get(activePath))
    private final LinkedHashMap<String, Tab> tabs = new LinkedHashMap<>();
    private String activePath;

    private EditText editor;
    private TextView status;
    private TextView title;
    private LinearLayout tabBar;
    private HorizontalScrollView tabScroll;
    private ListView suggestionList;

    private String original = null;
    private boolean loaded = false;
    private boolean dirty = false;

    private final ArrayDeque<String> undoStack = new ArrayDeque<>();
    private final ArrayDeque<String> redoStack = new ArrayDeque<>();
    private boolean undoBusy = false;
    private String lastSnapshot = null;

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final Runnable highlightTick = this::applyHighlight;

    private View undoBtn;
    private View redoBtn;

    // autocomplete
    private int suggestionStart = 0;
    private String suggestionPrefix = "";

    /** Buka mode viewer (read-only) — dipakai PullDetailActivity untuk lihat diff. */
    public static void showViewer(Activity from, String name, String content) {
        Intent i = new Intent(from, EditorActivity.class);
        i.putExtra("viewer", true);
        i.putExtra("fileName", name);
        i.putExtra("content", content);
        from.startActivity(i);
    }

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (!Api.loggedIn() && getIntent().getStringExtra("owner") != null) {
            goLogin();
            return;
        }
        Intent it = getIntent();
        owner = it.getStringExtra("owner");
        repoName = it.getStringExtra("name");
        path = it.getStringExtra("path");
        fileName = it.getStringExtra("fileName");
        viewer = it.getBooleanExtra("viewer", false);
        if (fileName == null) {
            fileName = path == null ? "file" : path.substring(path.lastIndexOf('/') + 1);
        }
        setContentView(R.layout.activity_editor);

        title = findViewById(R.id.fileTitle);
        editor = findViewById(R.id.editor);
        status = findViewById(R.id.status);
        tabBar = findViewById(R.id.tabBar);
        tabScroll = findViewById(R.id.tabScroll);
        suggestionList = findViewById(R.id.suggestionList);
        undoBtn = findViewById(R.id.undoBtn);
        redoBtn = findViewById(R.id.redoBtn);
        editor.setTypeface(Typeface.MONOSPACE);
        editor.setTextSize(13f);
        editor.setGravity(Gravity.TOP | Gravity.START);
        editor.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE
                | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        editor.addTextChangedListener(watcher);

        findViewById(R.id.backBtn).setOnClickListener(v -> confirmLeave());
        findViewById(R.id.findBtn).setOnClickListener(v -> showFindDialog());
        findViewById(R.id.globalBtn).setOnClickListener(v -> showGlobalSearch());
        findViewById(R.id.addTabBtn).setOnClickListener(v -> showOpenFileDialog());
        findViewById(R.id.saveBtn).setOnClickListener(v -> saveFlow());
        undoBtn.setOnClickListener(v -> undo());
        redoBtn.setOnClickListener(v -> redo());

        readOnly = viewer;
        if (readOnly) {
            // Tetap bisa di-scroll & dipilih, cuma ga bisa diketik.
            editor.setKeyListener(null);
            findViewById(R.id.saveBtn).setVisibility(View.GONE);
            findViewById(R.id.addTabBtn).setVisibility(View.GONE);
            findViewById(R.id.globalBtn).setVisibility(View.GONE);
            status.setText("Mode lihat — perubahan ga bisa disimpan");
        } else if (path == null) {
            findViewById(R.id.addTabBtn).setVisibility(View.GONE);
            findViewById(R.id.globalBtn).setVisibility(View.GONE);
        }

        getOnBackPressedDispatcher().addCallback(this, new androidx.activity.OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                confirmLeave();
            }
        });

        String content = getIntent().getStringExtra("content");
        if (content != null) {
            setLoaded(content);
        } else if (path != null) {
            openTab(path, 0);
        }
    }

    /* ------------------------------- multi-tab ------------------------------- */

    private Tab cur() {
        return activePath == null ? null : tabs.get(activePath);
    }

    /** Sinkron keadaan editor sekarang ke objek tab aktif. */
    private void saveToTab() {
        Tab t = cur();
        if (t == null) return;
        t.text = editor.getText().toString();
        t.original = original == null ? "" : original;
        t.loaded = loaded;
        t.dirty = dirty;
        t.lastSnapshot = lastSnapshot;
        t.undoStack.clear();
        t.undoStack.addAll(undoStack);
        t.redoStack.clear();
        t.redoStack.addAll(redoStack);
    }

    /** Terapkan keadaan tab ke editor. */
    private void applyTab(Tab t) {
        activePath = t.path;
        original = t.loaded ? t.original : null;
        loaded = t.loaded;
        dirty = t.dirty;
        lastSnapshot = t.lastSnapshot;
        undoStack.clear();
        undoStack.addAll(t.undoStack);
        redoStack.clear();
        redoStack.addAll(t.redoStack);
        fileName = t.fileName;
        title.setText(t.fileName + "\n" + owner + "/" + repoName + " · " + t.path);
        // undoBusy: setText memicu watcher — jangan sampai tab dianggap "diubah"
        // dan redo-stack-nya kehapus setiap kali pindah tab.
        undoBusy = true;
        editor.setText(new SpannableStringBuilder(t.text));
        undoBusy = false;
        paintUndoRedo();
        paintTabs();
        applyHighlight();
        hideSuggestions();
    }

    /** Buka file sebagai tab baru (atau pindah kalau sudah terbuka) + lompat ke baris. */
    private void openTab(String target, int jumpLine) {
        if (readOnly) return;
        Tab existing = tabs.get(target);
        if (existing != null) {
            if (activePath != null) saveToTab();
            applyTab(existing);
            if (jumpLine > 0) jumpToLine(jumpLine);
            return;
        }
        if (tabs.size() >= MAX_OPEN_TABS) {
            toast("Maks " + MAX_OPEN_TABS + " tab terbuka. Tutup dulu yang tidak dipakai.");
            return;
        }
        Tab t = new Tab(target);
        tabs.put(target, t);
        busy(true);
        task(true, () -> {}, () -> {
            byte[] bytes = Api.readFile(owner, repoName, target);
            for (byte b : bytes) {
                if (b == 0) throw new IllegalArgumentException("File ini bukan teks.");
            }
            return new String(bytes, java.nio.charset.StandardCharsets.UTF_8);
        }, content -> {
            if (activePath != null && !activePath.equals(target)) saveToTab();
            t.text = content;
            t.original = content;
            t.lastSnapshot = content;
            t.loaded = true;
            applyTab(t);
            if (jumpLine > 0) jumpToLine(jumpLine);
        });
    }

    private void closeTab(final Tab t) {
        if (t == null) return;
        Runnable doClose = () -> {
            int idx = new ArrayList<>(tabs.keySet()).indexOf(t.path);
            tabs.remove(t.path);
            if (activePath != null && activePath.equals(t.path)) {
                activePath = null;
                if (tabs.isEmpty()) {
                    finish();
                    return;
                }
                List<String> keys = new ArrayList<>(tabs.keySet());
                int next = Math.max(0, Math.min(idx - 1, keys.size() - 1));
                applyTab(tabs.get(keys.get(next)));
            } else {
                paintTabs();
            }
        };
        if (t.dirty && t.loaded) {
            confirm("Tutup tab " + t.fileName + "?",
                    "Ada perubahan belum di-commit di tab ini. Perubahan akan hilang.",
                    "Tutup & buang", doClose);
        } else {
            doClose.run();
        }
    }

    private void paintTabs() {
        if (readOnly || path == null) {
            tabScroll.setVisibility(View.GONE);
            return;
        }
        tabScroll.setVisibility(tabs.size() > 1 ? View.VISIBLE : View.GONE);
        tabBar.removeAllViews();
        int pad = (int) (10 * getResources().getDisplayMetrics().density);
        for (final Tab t : tabs.values()) {
            TextView tv = new TextView(this);
            boolean active = t.path.equals(activePath);
            tv.setText((t.dirty ? "● " : "") + t.fileName);
            tv.setTypeface(Typeface.MONOSPACE);
            tv.setTextSize(12f);
            tv.setPadding(pad, (int) (6 * getResources().getDisplayMetrics().density),
                    pad, (int) (6 * getResources().getDisplayMetrics().density));
            tv.setBackgroundResource(active ? R.drawable.bg_btn_ink : R.drawable.bg_chip_line);
            tv.setTextColor(ContextCompatCompat.color(this, active ? R.color.white : R.color.ink));
            tv.setOnClickListener(v -> {
                if (activePath != null && activePath.equals(t.path)) return;
                saveToTab();
                applyTab(t);
            });
            tv.setOnLongClickListener(v -> {
                closeTab(t);
                return true;
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            int m = (int) (3 * getResources().getDisplayMetrics().density);
            if (tabBar.getChildCount() > 0) lp.setMarginStart(m);
            tabBar.addView(tv, lp);
        }
    }

    /** Alias kecil supaya import ContextCompat tidak numpuk di file ini. */
    private static final class ContextCompatCompat {
        static int color(Activity a, int res) {
            return androidx.core.content.ContextCompat.getColor(a, res);
        }
    }

    private void jumpToLine(int line) {
        String t = editor.getText().toString();
        int idx = 0;
        for (int i = 1; i < line && idx < t.length(); i++) {
            idx = t.indexOf('\n', idx);
            if (idx < 0) break;
            idx++;
        }
        if (idx >= 0 && idx <= t.length()) editor.setSelection(idx);
    }

    /** Dialog pilih file dari repo (navigasi folder sederhana) → buka tab. */
    private void showOpenFileDialog() {
        browseRepo("");
    }

    private void browseRepo(final String dir) {
        task(false, () -> {}, () -> Api.tree(owner, repoName, dir), r -> {
            List<Item> items = new ArrayList<>(r.items);
            List<Object[]> rows = new ArrayList<>(); // {Item|null, label}
            if (!dir.isEmpty()) rows.add(new Object[]{null, ".."});
            for (Item i : items) rows.add(new Object[]{i, i.name});
            ArrayAdapter<Object[]> ad = new ArrayAdapter<Object[]>(this, android.R.layout.simple_list_item_1, rows) {
                @Override
                public View getView(int position, View convertView, ViewGroup parent) {
                    TextView tv = (TextView) super.getView(position, convertView, parent);
                    Object[] row = getItem(position);
                    Item i = (Item) row[0];
                    String label = String.valueOf(row[1]);
                    if (i == null) label = "↩ " + label;
                    tv.setText((i == null || i.isDir() ? "📁 " : "") + label);
                    tv.setTypeface(Typeface.MONOSPACE);
                    return tv;
                }
            };
            new androidx.appcompat.app.AlertDialog.Builder(this)
                    .setTitle("Buka file" + (dir.isEmpty() ? "" : " — " + dir))
                    .setAdapter(ad, (d, w) -> {
                        Item i = (Item) rows.get(w)[0];
                        if (i == null) {
                            int cut = dir.lastIndexOf('/');
                            browseRepo(cut < 0 ? "" : dir.substring(0, cut));
                        } else if (i.isDir()) {
                            browseRepo(i.path);
                        } else {
                            openTab(i.path, 0);
                        }
                    })
                    .setNegativeButton("Tutup", null)
                    .show();
        });
    }

    /* ----------------------------- pencarian global ----------------------------- */

    private void showGlobalSearch() {
        EditText et = input("Cari nama file / isi (min 2 huruf)");
        int pad = (int) (20 * getResources().getDisplayMetrics().density);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(pad, pad / 2, pad, 0);
        box.addView(et);
        new androidx.appcompat.app.AlertDialog.Builder(this)
                .setTitle("Cari di seluruh repo")
                .setView(box)
                .setPositiveButton("Cari", (d, w) -> {
                    String q = et.getText().toString().trim();
                    if (q.length() < 2) {
                        toast("Minimal 2 huruf");
                        return;
                    }
                    runSearch(q);
                })
                .setNegativeButton("Batal", null)
                .show();
    }

    private void runSearch(final String q) {
        busy(true);
        task(false, () -> {}, () -> Api.searchRepo(owner, repoName, q), r -> {
            busy(false);
            if (r.results.isEmpty()) {
                toast("Ga ketemu: " + q);
                return;
            }
            ArrayAdapter<SearchHit> ad = new ArrayAdapter<SearchHit>(this,
                    android.R.layout.simple_list_item_2, r.results) {
                @Override
                public View getView(int position, View convertView, ViewGroup parent) {
                    View v = super.getView(position, convertView, parent);
                    SearchHit h = getItem(position);
                    TextView t1 = v.findViewById(android.R.id.text1);
                    TextView t2 = v.findViewById(android.R.id.text2);
                    t1.setText(h.path + (h.line > 0 ? ":" + h.line : ""));
                    t1.setTypeface(Typeface.MONOSPACE);
                    t1.setTextSize(13f);
                    t2.setText(h.text.isEmpty() ? "(cocok nama file)" : h.text);
                    t2.setTextSize(11f);
                    t2.setMaxLines(1);
                    return v;
                }
            };
            new androidx.appcompat.app.AlertDialog.Builder(this)
                    .setTitle(r.results.size() + " hasil untuk \"" + q + "\""
                            + (r.more ? " (lebih banyak, perkecil kata kunci)" : ""))
                    .setAdapter(ad, (d, w) -> {
                        SearchHit h = r.results.get(w);
                        openTab(h.path, h.line);
                    })
                    .setNegativeButton("Tutup", null)
                    .show();
        });
    }

    /* ------------------------------ autocomplete ------------------------------ */

    private static final Map<String, String[]> KEYWORDS = new HashMap<>();

    static {
        KEYWORDS.put("js", new String[]{"function", "const", "let", "var", "return", "if", "else", "for", "while",
                "class", "extends", "import", "export", "default", "async", "await", "try", "catch", "finally",
                "throw", "new", "this", "typeof", "instanceof", "switch", "case", "break", "continue", "true", "false", "null"});
        KEYWORDS.put("java", new String[]{"public", "private", "protected", "static", "final", "void", "class",
                "interface", "extends", "implements", "return", "if", "else", "for", "while", "new", "try", "catch",
                "finally", "throw", "throws", "this", "super", "switch", "case", "break", "continue", "package", "import", "true", "false", "null"});
        KEYWORDS.put("py", new String[]{"def", "class", "return", "if", "elif", "else", "for", "while", "import",
                "from", "as", "try", "except", "finally", "raise", "with", "lambda", "yield", "pass", "break",
                "continue", "True", "False", "None", "self", "in", "is", "not", "and", "or"});
        KEYWORDS.put("css", new String[]{"color", "background", "margin", "padding", "border", "display", "flex",
                "grid", "width", "height", "position", "absolute", "relative", "fixed", "important", "font-size",
                "font-weight", "align-items", "justify-content", "transition", "transform"});
        KEYWORDS.put("sql", new String[]{"SELECT", "FROM", "WHERE", "INSERT", "INTO", "UPDATE", "SET", "DELETE",
                "JOIN", "LEFT", "INNER", "GROUP", "BY", "ORDER", "LIMIT", "CREATE", "TABLE", "ALTER", "INDEX"});
    }

    private static String[] keywordsFor(String fileName) {
        String f = fileName.toLowerCase(Locale.ROOT);
        if (f.endsWith(".java") || f.endsWith(".kt") || f.endsWith(".kts") || f.endsWith(".cs")) return KEYWORDS.get("java");
        if (f.endsWith(".py")) return KEYWORDS.get("py");
        if (f.endsWith(".css") || f.endsWith(".scss")) return KEYWORDS.get("css");
        if (f.endsWith(".sql")) return KEYWORDS.get("sql");
        return KEYWORDS.get("js"); // js/ts/php/c/go/... pakai set umum
    }

    private static boolean wordChar(char c) {
        return Character.isLetterOrDigit(c) || c == '_';
    }

    private void updateSuggestions() {
        if (readOnly || !loaded || editor == null) return;
        Editable s = editor.getText();
        if (s == null) return;
        int pos = editor.getSelectionEnd();
        if (pos < 0 || pos > s.length()) {
            hideSuggestions();
            return;
        }
        int start = pos;
        while (start > 0 && wordChar(s.charAt(start - 1))) start--;
        int len = pos - start;
        if (len < 2 || len > 30) {
            hideSuggestions();
            return;
        }
        String prefix = s.toString().substring(start, pos);
        if (prefix.equals(suggestionPrefix) && suggestionList.getVisibility() == View.VISIBLE) return;

        Set<String> candidates = new HashSet<>();
        String[] kw = keywordsFor(fileName);
        if (kw != null) {
            for (String k : kw) {
                if (k.toLowerCase(Locale.ROOT).startsWith(prefix.toLowerCase(Locale.ROOT))
                        && !k.equals(prefix)) candidates.add(k);
            }
        }
        // kata dari dokumen (maks 120 ribu karakter awal, biar responsif)
        String doc = s.toString();
        int cap = Math.min(doc.length(), 120_000);
        Set<String> seen = new HashSet<>();
        int i = 0;
        while (i < cap && candidates.size() < 40) {
            while (i < cap && !wordChar(doc.charAt(i))) i++;
            int e = i;
            while (e < cap && wordChar(doc.charAt(e))) e++;
            if (e - i >= 3) {
                String w = doc.substring(i, e);
                if (!seen.contains(w)) {
                    seen.add(w);
                    if (w.length() > len && w.regionMatches(true, 0, prefix, 0, len) && !w.equals(prefix)) {
                        candidates.add(w);
                    }
                }
            }
            i = e + 1;
        }
        List<String> top = new ArrayList<>(candidates);
        top.sort((a, b) -> {
            boolean ap = a.toLowerCase(Locale.ROOT).startsWith(prefix.toLowerCase(Locale.ROOT));
            boolean bp = b.toLowerCase(Locale.ROOT).startsWith(prefix.toLowerCase(Locale.ROOT));
            if (ap != bp) return ap ? -1 : 1;
            return Integer.compare(a.length(), b.length());
        });
        if (top.size() > 5) top = top.subList(0, 5);
        if (top.isEmpty()) {
            hideSuggestions();
            return;
        }
        suggestionStart = start;
        suggestionPrefix = prefix;
        final List<String> shown = top;
        ArrayAdapter<String> ad = new ArrayAdapter<>(this, android.R.layout.simple_list_item_1, shown) {
            @Override
            public View getView(int position, View convertView, ViewGroup parent) {
                TextView tv = (TextView) super.getView(position, convertView, parent);
                tv.setTypeface(Typeface.MONOSPACE);
                tv.setTextSize(13f);
                tv.setPadding((int) (14 * getResources().getDisplayMetrics().density), tv.getPaddingTop(),
                        tv.getPaddingRight(), tv.getPaddingBottom());
                return tv;
            }
        };
        suggestionList.setAdapter(ad);
        suggestionList.setOnItemClickListener((p, v, pos2, id) -> pickSuggestion(shown.get(pos2)));
        ViewGroup.LayoutParams lp = suggestionList.getLayoutParams();
        lp.height = (int) (Math.min(top.size(), 5) * 44 * getResources().getDisplayMetrics().density);
        suggestionList.setLayoutParams(lp);
        suggestionList.setVisibility(View.VISIBLE);
    }

    private void pickSuggestion(String word) {
        if (word == null || word.isEmpty()) {
            hideSuggestions();
            return;
        }
        int pos = editor.getSelectionEnd();
        if (pos < suggestionStart || pos > editor.length()) {
            hideSuggestions();
            return;
        }
        undoBusy = true;
        String rest = word.length() > suggestionPrefix.length()
                ? word.substring(suggestionPrefix.length()) : "";
        editor.getText().replace(suggestionStart, pos, rest);
        editor.setSelection(suggestionStart + rest.length());
        undoBusy = false;
        hideSuggestions();
    }

    private void hideSuggestions() {
        suggestionPrefix = "";
        suggestionList.setVisibility(View.GONE);
    }

    /* --------------------------- watcher & highlight --------------------------- */

    private final TextWatcher watcher = new TextWatcher() {
        @Override
        public void beforeTextChanged(CharSequence s, int start, int count, int after) { }

        @Override
        public void onTextChanged(CharSequence s, int start, int before, int count) { }

        @Override
        public void afterTextChanged(Editable s) {
            if (undoBusy) return;
            dirty = true;
            redoStack.clear();
            ui.removeCallbacks(snapshotTick);
            ui.postDelayed(snapshotTick, 600L);
            ui.removeCallbacks(highlightTick);
            ui.postDelayed(highlightTick, HIGHLIGHT_DELAY);
            paintUndoRedo();
            paintTabs();
            updateSuggestions();
        }
    };

    private final Runnable snapshotTick = () -> {
        String now = editor.getText().toString();
        if (lastSnapshot != null && lastSnapshot.equals(now)) return;
        if (lastSnapshot != null) {
            undoStack.push(lastSnapshot);
            while (undoStack.size() > UNDO_MAX
                    || totalUndoChars() > UNDO_CHARS_MAX && undoStack.size() > 1) {
                undoStack.removeLast();
            }
        }
        lastSnapshot = now;
        paintUndoRedo();
    };

    private int totalUndoChars() {
        int n = 0;
        for (String s : undoStack) n += s.length();
        return n;
    }

    private void applyHighlight() {
        if (editor == null || editor.getText() == null) return;
        CodeHighlighter.highlight(editor.getText(), fileName);
        String now = editor.getText().toString();
        status.setText(now.split("\n", -1).length + " baris · " + Fmt.size(now.length())
                + (dirty && !readOnly ? " · diubah" : "")
                + (CodeHighlighter.supports(fileName) ? "" : " · tanpa highlight"));
    }

    /* -------------------------------- undo/redo -------------------------------- */

    private void undo() {
        if (undoStack.isEmpty()) {
            toast("Ga ada lagi yang bisa di-undo");
            return;
        }
        String target = undoStack.pop();
        undoBusy = true;
        redoStack.push(editor.getText().toString());
        lastSnapshot = target;
        editor.setText(new SpannableStringBuilder(target));
        undoBusy = false;
        applyHighlight();
        paintUndoRedo();
        hideSuggestions();
    }

    private void redo() {
        if (redoStack.isEmpty()) {
            toast("Ga ada lagi yang bisa di-redo");
            return;
        }
        String target = redoStack.pop();
        undoBusy = true;
        undoStack.push(editor.getText().toString());
        lastSnapshot = target;
        editor.setText(new SpannableStringBuilder(target));
        undoBusy = false;
        applyHighlight();
        paintUndoRedo();
        hideSuggestions();
    }

    private void paintUndoRedo() {
        undoBtn.setEnabled(!undoStack.isEmpty());
        redoBtn.setEnabled(!redoStack.isEmpty());
        undoBtn.setAlpha(undoStack.isEmpty() ? 0.4f : 1f);
        redoBtn.setAlpha(redoStack.isEmpty() ? 0.4f : 1f);
    }

    /* ------------------------------ cari & ganti ------------------------------ */

    private void showFindDialog() {
        final android.widget.LinearLayout box = new android.widget.LinearLayout(this);
        box.setOrientation(android.widget.LinearLayout.VERTICAL);
        int pad = (int) (20 * getResources().getDisplayMetrics().density);
        box.setPadding(pad, pad / 2, pad, 0);

        findEt = input("Cari teks");
        replEt = input("Ganti dengan (kosong = hapus)");
        findCs = new android.widget.CheckBox(this);
        findCs.setText("Cocokkan huruf besar-kecil");
        final android.widget.TextView info = new android.widget.TextView(this);
        info.setTextSize(12f);
        info.setPadding(0, (int) (4 * getResources().getDisplayMetrics().density), 0, 0);

        box.addView(findEt);
        box.addView(replEt);
        box.addView(findCs);
        box.addView(info);

        android.text.TextWatcher countWatcher = new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void afterTextChanged(Editable s) {
                int c = matchCount(findEt.getText().toString());
                info.setText(c == 0 ? "Ga ketemu" : c + " hasil ditemukan");
            }
        };
        findEt.addTextChangedListener(countWatcher);

        androidx.appcompat.app.AlertDialog dlg = new androidx.appcompat.app.AlertDialog.Builder(this)
                .setTitle("Cari & ganti")
                .setView(box)
                .setPositiveButton("Tutup", null)
                .setNeutralButton("Ganti semua", (d, w) -> replaceAllNow())
                .setNegativeButton("Cari berikutnya", (d, w) -> findAndJump())
                .create();
        dlg.show();
        dlg.getButton(androidx.appcompat.app.AlertDialog.BUTTON_POSITIVE).setText("Tutup");
        dlg.getButton(androidx.appcompat.app.AlertDialog.BUTTON_NEGATIVE).setText("Cari berikutnya");
        dlg.getButton(androidx.appcompat.app.AlertDialog.BUTTON_NEUTRAL).setText("Ganti semua");
    }

    private EditText findEt;
    private EditText replEt;
    private android.widget.CheckBox findCs;

    /** Berapa kali teks dicari muncul di file (ikut pilihan besar-kecil huruf). */
    private int matchCount(String needle) {
        if (needle.isEmpty()) return 0;
        String t = editor.getText().toString();
        String tt = t, nn = needle;
        if (findCs == null || !findCs.isChecked()) {
            tt = t.toLowerCase(Locale.ROOT);
            nn = needle.toLowerCase(Locale.ROOT);
        }
        int c = 0, idx = 0;
        while ((idx = tt.indexOf(nn, idx)) >= 0) { c++; idx += nn.length(); }
        return c;
    }

    private void findAndJump() {
        String needle = findEt.getText().toString();
        if (needle.isEmpty()) {
            toast("Isi dulu teks yang dicari");
            return;
        }
        String t = editor.getText().toString();
        int pos = findNext(t, needle, editor.getSelectionEnd(), findCs.isChecked());
        if (pos < 0) {
            toast("Ga ketemu");
            return;
        }
        editor.setSelection(pos, pos + needle.length());
        editor.requestFocus();
    }

    private void replaceAllNow() {
        String needle = findEt.getText().toString();
        if (needle.isEmpty()) {
            toast("Isi dulu teks yang dicari");
            return;
        }
        String t = editor.getText().toString();
        String res = replaceAll(t, needle, replEt.getText().toString(), findCs.isChecked());
        if (res.equals(t)) {
            toast("Ga ada yang diganti");
            return;
        }
        int c = matchCount(needle);
        undoBusy = true;
        editor.setText(new SpannableStringBuilder(res));
        undoBusy = false;
        lastSnapshot = res;
        dirty = true;
        applyHighlight();
        toast(c + " hasil diganti");
    }

    private EditText input(String hint) {
        EditText et = new EditText(this);
        et.setHint(hint);
        et.setSingleLine();
        return et;
    }

    /** Cari hasil berikutnya dari posisi [from] (dibungkus ke awal). Return posisi atau -1. */
    private static int findNext(String t, String needle, int from, boolean caseSensitive) {
        String tt = caseSensitive ? t : t.toLowerCase(Locale.ROOT);
        String nn = caseSensitive ? needle : needle.toLowerCase(Locale.ROOT);
        int p = tt.indexOf(nn, Math.max(0, from));
        if (p < 0 && from > 0) p = tt.indexOf(nn, 0); // wrap
        return p;
    }

    private static String replaceAll(String t, String needle, String repl, boolean caseSensitive) {
        String tt = caseSensitive ? t : t.toLowerCase(Locale.ROOT);
        String nn = caseSensitive ? needle : needle.toLowerCase(Locale.ROOT);
        StringBuilder sb = new StringBuilder();
        int idx = 0, found;
        while ((found = tt.indexOf(nn, idx)) >= 0) {
            sb.append(t, idx, found).append(repl);
            idx = found + needle.length();
        }
        sb.append(t.substring(idx));
        return sb.toString();
    }

    /* ----------------------------- simpan + diff ----------------------------- */

    private void setLoaded(String content) {
        busy(false);
        loaded = true;
        original = content;
        lastSnapshot = content;
        editor.setText(new SpannableStringBuilder(content));
        paintUndoRedo();
        status.setText(content.split("\n", -1).length + " baris · " + Fmt.size(content.length()));
        applyHighlight();
    }

    private void saveFlow() {
        if (!loaded || readOnly) return;
        String now = editor.getText().toString();
        if (now.equals(original)) {
            toast("Ga ada perubahan");
            return;
        }
        busy(true);
        task(false, () -> {}, () -> Diff.compute(original, now), r -> {
            showDiffDialog(r);
        });
    }

    /** Dialog perbandingan sebelum commit: diff berwarna + tombol commit + saran AI. */
    private void showDiffDialog(Diff.Result r) {
        busy(false); // diff selesai dihitung
        float dp = getResources().getDisplayMetrics().density;
        int pad = (int) (18 * dp);

        TextView head = new TextView(this);
        head.setText("+" + r.added + " baris baru  ·  −" + r.removed + " baris dihapus"
                + (r.approx ? "\n(file besar, ringkasan)" : ""));
        head.setTypeface(Typeface.MONOSPACE);
        head.setTextSize(12f);

        TextView tv = new TextView(this);
        tv.setTypeface(Typeface.MONOSPACE);
        tv.setTextSize(12f);
        tv.setText(paintDiff(r));
        tv.setPadding(pad / 2, pad / 2, pad / 2, pad / 2);

        ScrollView sv = new ScrollView(this);
        sv.addView(tv);

        android.widget.LinearLayout box = new android.widget.LinearLayout(this);
        box.setOrientation(android.widget.LinearLayout.VERTICAL);
        box.setPadding(pad, pad / 2, pad, 0);
        box.addView(head);
        box.addView(sv, new android.widget.LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, (int) (240 * dp)));

        final String active = activePath == null ? fileName : activePath;
        final Diff.Result fr = r;

        // Tombol "PESAN AI" sebagai tombol biasa (dialog cuma punya 3 slot tombol,
        // dan Lihat penuh sudah memakai satu slot).
        android.widget.Button aiBtn = new android.widget.Button(this, null, 0);
        aiBtn.setText("PESAN AI");
        aiBtn.setBackgroundResource(R.drawable.bg_btn_paper);
        aiBtn.setTextColor(ContextCompatCompat.color(this, R.color.ink));
        aiBtn.setOnClickListener(v -> suggestCommitMessage(active, fr));
        android.widget.LinearLayout.LayoutParams aiLp = new android.widget.LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        aiLp.topMargin = (int) (8 * dp);
        box.addView(aiBtn, aiLp);

        new androidx.appcompat.app.AlertDialog.Builder(this)
                .setTitle("Perubahan sebelum commit")
                .setView(box)
                .setPositiveButton("Commit", (d, w) -> doCommit(active, ""))
                .setNegativeButton("Batal", null)
                .setNeutralButton("Lihat penuh", (d, w) -> {
                    StringBuilder sb = new StringBuilder();
                    for (Diff.Line l : fr.lines) {
                        sb.append(l.type == Diff.Line.ADD ? "+ " : l.type == Diff.Line.DEL ? "− " : "  ")
                                .append(l.text).append('\n');
                    }
                    EditorActivity.showViewer(this, fileName + ".diff", sb.toString());
                })
                .show();
    }

    /** Minta saran pesan commit ke server (AI kalau aktif, heuristik kalau tidak). */
    private void suggestCommitMessage(String target, Diff.Result r) {
        busy(true);
        task(false, () -> busy(false),
                () -> Api.aiCommitMsg(owner, repoName,
                        java.util.Collections.singletonList(target),
                        java.util.Collections.singletonMap(target,
                                editor.getText().toString()),
                        r.added, r.removed, 0),
                res -> askCommitMessage(target, res));
    }

    /** Dialog tulis pesan commit (prefill dari AI) lalu commit. */
    private void askCommitMessage(String name, AiCommitMsg prefill) {
        busy(false);
        EditText et = new EditText(this);
        et.setHint("Pesan commit");
        et.setSingleLine();
        et.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        if (prefill != null && !prefill.message.isEmpty()) et.setText(prefill.message);
        et.setSelection(et.getText().length());
        int pad = (int) (20 * getResources().getDisplayMetrics().density);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(pad, pad / 2, pad, 0);
        box.addView(et);
        String hint = prefill == null ? "" : prefill.message.isEmpty() ? "" :
                (prefill.source.equals("ai") ? "saran dari AI" : "saran otomatis");
        new androidx.appcompat.app.AlertDialog.Builder(this)
                .setTitle("Pesan commit" + (hint.isEmpty() ? "" : " — " + hint))
                .setView(box)
                .setPositiveButton("Commit", (d, w) -> doCommit(name, et.getText().toString().trim()))
                .setNegativeButton("Batal", null)
                .show();
    }

    private android.text.SpannableStringBuilder paintDiff(Diff.Result r) {
        android.text.SpannableStringBuilder sb = new android.text.SpannableStringBuilder();
        int shown = 0;
        for (Diff.Line l : r.lines) {
            if (shown++ > 160) {
                sb.append("… (").append(String.valueOf(r.lines.size() - shown + 1)).append(" baris lagi)\n");
                break;
            }
            int start = sb.length();
            String sign = l.type == Diff.Line.ADD ? "+ " : l.type == Diff.Line.DEL ? "− " : "  ";
            sb.append(sign).append(l.text).append('\n');
            int end = sb.length();
            int color = l.type == Diff.Line.ADD ? 0xFF2E7D32 : l.type == Diff.Line.DEL ? 0xFFC62828 : R.color.ink_soft;
            sb.setSpan(new android.text.style.ForegroundColorSpan(color), start, end,
                    android.text.Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        return sb;
    }

    private void doCommit(String target, String message) {
        String now = editor.getText().toString();
        String targetPath = target == null ? activePath : target;
        if (targetPath == null) return;
        task(() -> {
            byte[] data = now.getBytes(java.nio.charset.StandardCharsets.UTF_8);
            Api.upload(owner, repoName, targetPath, data, message == null ? "" : message);
            return null;
        }, x -> {
            original = now;
            dirty = false;
            undoStack.clear();
            lastSnapshot = now;
            Tab t = cur();
            if (t != null) {
                t.dirty = false;
                t.original = now;
            }
            paintUndoRedo();
            paintTabs();
            toast("Tersimpan — 1 commit baru");
            setResult(RESULT_OK);
            applyHighlight();
        });
    }

    /* ------------------------------ keluar ------------------------------ */

    private void confirmLeave() {
        int dirtyTabs = 0;
        if (!readOnly) {
            for (Tab t : tabs.values()) {
                if (t.dirty && t.loaded) dirtyTabs++;
            }
            if (dirtyTabs == 0 && loaded && dirty
                    && !editor.getText().toString().equals(original)) dirtyTabs = 1;
        }
        if (dirtyTabs == 0) {
            finish();
            return;
        }
        new androidx.appcompat.app.AlertDialog.Builder(this)
                .setTitle("Ada perubahan belum di-commit")
                .setMessage(dirtyTabs > 1
                        ? dirtyTabs + " tab punya perubahan belum di-commit. Perubahan akan hilang kalau keluar."
                        : "Perubahan di editor akan hilang kalau keluar. Commit dulu?")
                .setPositiveButton("Commit & keluar", (d, w) -> {
                    if (cur() != null) {
                        doCommit(activePath, "");
                    }
                    finish();
                })
                .setNegativeButton("Buang & keluar", (d, w) -> finish())
                .setNeutralButton("Tetap di sini", null)
                .show();
    }
}
