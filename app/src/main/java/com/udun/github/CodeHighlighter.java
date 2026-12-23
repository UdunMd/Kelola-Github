package com.udun.github;

import android.text.Editable;
import android.text.Spannable;
import android.text.style.CharacterStyle;
import android.text.style.ForegroundColorSpan;
import android.text.style.BackgroundColorSpan;
import android.text.style.StyleSpan;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Syntax highlighting ringan untuk editor (tanpa library eksternal).
 * • Deteksi bahasa dari nama file (ekstensi): JS/TS, Java/Kotlin, Python, XML/HTML,
 *   CSS, JSON, Markdown, Shell/YAML.
 * • Pewarnaan: komentar (abu), string (hijau), angka (ungu), keyword (merah tebal),
 *   tag XML (merah), heading Markdown (besar).
 * • Ukuran aman: teks > 120 ribu karakter tidak di-highlight (editor tetap jalan).
 */
final class CodeHighlighter {

    private CodeHighlighter() {}

    static final int C_COMMENT = 0xFF8A8578;
    static final int C_STRING  = 0xFF2E7D32;
    static final int C_NUMBER  = 0xFF7B1FA2;
    static final int C_KEYWORD = 0xFFC62828;
    static final int C_TAG     = 0xFF1565C0;
    static final int C_ATTR    = 0xFFB26A00;

    private static final int MAX_HIGHLIGHT_CHARS = 120_000;

    private static final Map<String, Lang> BY_EXT = new HashMap<>();

    private static final class Lang {
        final String[] blockStart;   // pembuka komentar blok (null = ga ada)
        final String blockEnd;
        final String lineComment;    // komentar 1 baris (null = ga ada)
        final String[] quotes;
        final Set<String> keywords;
        final boolean tags;          // warnai tag <...>

        Lang(String[] blockStart, String blockEnd, String lineComment, String[] quotes,
             Set<String> keywords, boolean tags) {
            this.blockStart = blockStart;
            this.blockEnd = blockEnd;
            this.lineComment = lineComment;
            this.quotes = quotes;
            this.keywords = keywords;
            this.tags = tags;
        }
    }

    private static final Set<String> KW_C_LIKE = set(
            "abstract", "assert", "boolean", "break", "byte", "case", "catch", "char", "class",
            "const", "continue", "default", "do", "double", "else", "enum", "extends", "final",
            "finally", "float", "for", "function", "goto", "if", "implements", "import", "in",
            "instanceof", "int", "interface", "let", "long", "native", "new", "null", "package",
            "private", "protected", "public", "return", "short", "static", "super", "switch",
            "synchronized", "this", "throw", "throws", "transient", "try", "typeof", "var",
            "void", "volatile", "while", "with", "yield", "async", "await", "of", "export",
            "default", "true", "false", "undefined", "class", "interface", "type", "namespace",
            "readonly", "declare", "implements", "override", "val", "fun", "when", "object",
            "suspend", "data", "sealed", "lateinit", "is", "as");

    private static final Set<String> KW_PY = set(
            "and", "as", "assert", "async", "await", "break", "class", "continue", "def", "del",
            "elif", "else", "except", "finally", "for", "from", "global", "if", "import", "in",
            "is", "lambda", "nonlocal", "not", "or", "pass", "raise", "return", "try", "while",
            "with", "yield", "None", "True", "False", "self");

    private static final Set<String> KW_SH = set(
            "if", "then", "else", "elif", "fi", "for", "in", "do", "done", "while", "until",
            "case", "esac", "function", "return", "export", "local", "echo", "cd", "source",
            "set", "unset", "read", "exit", "trap", "shift", "true", "false", "on", "off", "runs-on", "uses", "steps", "name", "with", "needs");

    static {
        Lang cLike = new Lang(new String[]{"/*"}, "*/", "//", new String[]{"\"", "'", "`"}, KW_C_LIKE, false);
        Lang py = new Lang(null, null, "#", new String[]{"\"", "'"}, KW_PY, false);
        Lang sh = new Lang(null, null, "#", new String[]{"\"", "'"}, KW_SH, false);
        Lang xml = new Lang(new String[]{"<!--"}, "-->", null, new String[]{"\"", "'"},
                set(), true);
        Lang css = new Lang(new String[]{"/*"}, "*/", null, new String[]{"\"", "'"},
                set("important", "media", "keyframes", "import", "supports", "root", "var"), false);
        Lang json = new Lang(null, null, null, new String[]{"\""},
                set("true", "false", "null"), false);
        Lang md = new Lang(new String[]{"```"}, "```", null, new String[]{"\"", "'"}, set(), false);

        String[][] exts = {
                {"js", "mjs", "cjs", "ts", "tsx", "jsx", "java", "kt", "c", "h", "cpp", "cs",
                        "go", "php", "swift", "rs", "dart", "scala", "groovy"},
                {"py", "pyw"}, {"sh", "bash", "zsh", "yml", "yaml", "toml", "ini", "properties", "conf", "env"},
                {"xml", "html", "htm", "svg", "vue", "xhtml"}, {"css", "scss", "less"},
                {"json", "jsonc", "webmanifest"},
        };
        Lang[] langs = {cLike, py, sh, xml, css, json};
        for (int i = 0; i < exts.length; i++) {
            for (String e : exts[i]) BY_EXT.put(e, langs[i]);
        }
        // Markdown beda perlakuan (heading) tapi tetap 1 entri
        for (String e : new String[]{"md", "markdown", "txt", "gitignore", "dockerfile"}) BY_EXT.put(e, md);
    }

    /** Bahasa didukung buat file ini? (selain itu editor tetap jalan tanpa warna) */
    static boolean supports(String fileName) {
        return langOf(fileName) != null;
    }

    private static Lang langOf(String fileName) {
        if (fileName == null) return null;
        String n = fileName.toLowerCase(java.util.Locale.ROOT);
        int i = n.lastIndexOf('.');
        String ext = i < 0 ? n : n.substring(i + 1);
        return BY_EXT.get(ext);
    }

    private static Set<String> set(String... xs) {
        return new HashSet<>(java.util.Arrays.asList(xs));
    }

    private static final Pattern NUMBER = Pattern.compile("(?<![\\w.])(\\d+(?:\\.\\d+)?)");

    /** Bersihin warna lama lalu terapkan yang baru di [e]. Panggil di UI thread. */
    static void highlight(Editable e, String fileName) {
        // Bersihkan span milik highlighter (warna, latar, dan tebal) supaya posisi lama
        // ga nyangkut setelah teks berubah.
        CharacterStyle[] spans = e.getSpans(0, e.length(), CharacterStyle.class);
        for (CharacterStyle s : spans) {
            if (s instanceof ForegroundColorSpan || s instanceof BackgroundColorSpan
                    || s instanceof StyleSpan) e.removeSpan(s);
        }
        if (e.length() > MAX_HIGHLIGHT_CHARS) return;
        Lang lang = langOf(fileName);
        if (lang == null) return;
        if ("md".equals(firstExt(fileName)) || "markdown".equals(firstExt(fileName))) {
            highlightMd(e);
            return;
        }
        String text = e.toString();

        // 1) Komentar blok, 2) komentar baris, 3) string, 4) keyword, 5) angka, 6) tag.
        //    Yang diproses duluan menang (span di dalam span komentar/string di-skip
        //    karena kita cek apakah posisi sudah berwarna).
        boolean[] colored = new boolean[text.length()];
        if (lang.blockStart != null) {
            for (String bs : lang.blockStart) {
                int from = 0;
                while (from < text.length()) {
                    int s = text.indexOf(bs, from);
                    if (s < 0) break;
                    int en = text.indexOf(lang.blockEnd, s + bs.length());
                    en = en < 0 ? text.length() : en + lang.blockEnd.length();
                    paint(e, colored, s, en, C_COMMENT, false);
                    from = en;
                }
            }
        }
        if (lang.lineComment != null) {
            int from = 0;
            while (from < text.length()) {
                int s = text.indexOf(lang.lineComment, from);
                if (s < 0) break;
                int en = text.indexOf('\n', s);
                if (en < 0) en = text.length();
                paint(e, colored, s, en, C_COMMENT, false);
                from = en;
            }
        }
        for (String q : lang.quotes) {
            int from = 0;
            while (from < text.length()) {
                int s = text.indexOf(q, from);
                if (s < 0) break;
                int en = s + q.length();
                while (en < text.length()) {
                    int nx = text.indexOf(q, en);
                    if (nx < 0) break;
                    // hitung backslash sebelum nx: ganjil = escaped
                    int bs = 0;
                    for (int k = nx - 1; k >= s + q.length() && text.charAt(k) == '\\'; k--) bs++;
                    en = nx + q.length();
                    if (bs % 2 == 0) break;
                }
                if (en > s + q.length()) paint(e, colored, s, en, C_STRING, false);
                from = en;
            }
        }
        if (lang.tags) {
            Matcher m = Pattern.compile("</?[A-Za-z][\\w:.-]*").matcher(text);
            while (m.find()) paint(e, colored, m.start(), m.end(), C_TAG, false);
            m = Pattern.compile("\\s[A-Za-z_:-][\\w:.-]*(?==)").matcher(text);
            while (m.find()) paint(e, colored, m.start(), m.end(), C_ATTR, false);
        }
        if (!lang.keywords.isEmpty()) {
            for (String kw : lang.keywords) {
                int from = 0;
                while (from < text.length()) {
                    int s = indexOfWord(text, kw, from);
                    if (s < 0) break;
                    paint(e, colored, s, s + kw.length(), C_KEYWORD, true);
                    from = s + kw.length();
                }
            }
        }
        Matcher nm = NUMBER.matcher(text);
        while (nm.find()) paint(e, colored, nm.start(), nm.end(), C_NUMBER, false);
    }

    private static String firstExt(String fileName) {
        if (fileName == null) return "";
        String n = fileName.toLowerCase(java.util.Locale.ROOT);
        int i = n.lastIndexOf('.');
        return i < 0 ? n : n.substring(i + 1);
    }

    private static int indexOfWord(String text, String word, int from) {
        while (true) {
            int s = text.indexOf(word, from);
            if (s < 0) return -1;
            boolean okBefore = s == 0 || !isWordChar(text.charAt(s - 1));
            int after = s + word.length();
            boolean okAfter = after >= text.length() || !isWordChar(text.charAt(after));
            if (okBefore && okAfter) return s;
            from = s + 1;
        }
    }

    private static boolean isWordChar(char c) {
        return Character.isLetterOrDigit(c) || c == '_' || c == '-';
    }

    private static void paint(Editable e, boolean[] colored, int s, int en, int color, boolean bold) {
        for (int i = s; i < en && i < colored.length; i++) {
            if (colored[i]) return; // sudah dipakai token lain (string di dalam komentar dll)
        }
        for (int i = s; i < en && i < colored.length; i++) colored[i] = true;
        e.setSpan(new ForegroundColorSpan(color), s, en, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
        if (bold) e.setSpan(new StyleSpan(android.graphics.Typeface.BOLD), s, en, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
    }

    private static void highlightMd(Editable e) {
        String text = e.toString();
        // Heading (# .. ######)
        Matcher m = Pattern.compile("(?m)^#{1,6} .*$").matcher(text);
        while (m.find()) {
            e.setSpan(new ForegroundColorSpan(C_KEYWORD), m.start(), m.end(), Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
            e.setSpan(new StyleSpan(android.graphics.Typeface.BOLD), m.start(), m.end(), Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        // `code`
        m = Pattern.compile("`[^`\\n]+`").matcher(text);
        while (m.find()) e.setSpan(new ForegroundColorSpan(C_STRING), m.start(), m.end(), Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
        // **bold**
        m = Pattern.compile("\\*\\*[^*\\n]+\\*\\*").matcher(text);
        while (m.find()) e.setSpan(new StyleSpan(android.graphics.Typeface.BOLD), m.start(), m.end(), Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
        // link [..](..)
        m = Pattern.compile("\\[[^\\]\\n]*\\]\\([^)\\n]*\\)").matcher(text);
        while (m.find()) e.setSpan(new ForegroundColorSpan(C_TAG), m.start(), m.end(), Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
    }
}
