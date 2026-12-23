package com.udun.github;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Line diff sederhana buat "perbandingan perubahan sebelum commit".
 * • Prefix/suffix sama dipangkas dulu, LCS (dynamic programming) cuma di tengah,
 *   dengan batas: kalau tengahnya > 800 baris di tiap sisi -> dipakai mode
 *   "hitung doang" (jumlah baris + dan − dari kemiripan baris, tanpa posisi).
 * Hasil: daftar {@link Line} berurutan (konteks / ditambah / dihapus) + ringkasan.
 */
final class Diff {

    static final int CTX = 2; // baris konteks di sekeliling perubahan

    static final class Line {
        static final int SAME = 0, ADD = 1, DEL = 2;
        final int type;
        final String text;

        Line(int type, String text) {
            this.type = type;
            this.text = text;
        }
    }

    static final class Result {
        public final List<Line> lines;    // penuh (SAME/ADD/DEL)
        public final int added;
        public final int removed;
        public final boolean approx;      // true = cuma hitungan (file terlalu besar buat diff posisi)

        Result(List<Line> lines, int added, int removed, boolean approx) {
            this.lines = lines;
            this.added = added;
            this.removed = removed;
            this.approx = approx;
        }
    }

    /** Teks (atau null kalau file belum ada di repo = semua ADD). */
    static Result compute(String oldText, String newText) {
        String[] a = oldText == null ? new String[0] : oldText.split("\n", -1);
        String[] b = newText == null ? new String[0] : newText.split("\n", -1);
        // buang trailing "" akibat split di teks berakhir newline
        if (a.length > 0 && a[a.length - 1].isEmpty()) a = java.util.Arrays.copyOf(a, a.length - 1);
        if (b.length > 0 && b[b.length - 1].isEmpty()) b = java.util.Arrays.copyOf(b, b.length - 1);

        if (oldText == null) {
            List<Line> out = new ArrayList<>();
            for (String x : b) out.add(new Line(Line.ADD, x));
            return new Result(out, b.length, 0, false);
        }

        // pangkas prefix & suffix sama
        int pre = 0;
        while (pre < a.length && pre < b.length && a[pre].equals(b[pre])) pre++;
        int suf = 0;
        while (suf < a.length - pre && suf < b.length - pre
                && a[a.length - 1 - suf].equals(b[b.length - 1 - suf])) suf++;
        String[] am = java.util.Arrays.copyOfRange(a, pre, a.length - suf);
        String[] bm = java.util.Arrays.copyOfRange(b, pre, b.length - suf);

        if (am.length == 0 && bm.length == 0) {
            return new Result(contextOnly(a), 0, 0, false);
        }

        if (am.length > 800 || bm.length > 800) {
            return approx(a, b, am, bm, pre, suf);
        }

        // LCS di bagian tengah
        int n = am.length, m = bm.length;
        int[][] dp = new int[n + 1][m + 1];
        for (int i = n - 1; i >= 0; i--) {
            for (int j = m - 1; j >= 0; j--) {
                dp[i][j] = am[i].equals(bm[j]) ? dp[i + 1][j + 1] + 1 : Math.max(dp[i + 1][j], dp[i][j + 1]);
            }
        }
        List<Line> mid = new ArrayList<>();
        int added = 0, removed = 0;
        int i = 0, j = 0;
        while (i < n && j < m) {
            if (am[i].equals(bm[j])) {
                mid.add(new Line(Line.SAME, am[i]));
                i++; j++;
            } else if (dp[i + 1][j] >= dp[i][j + 1]) {
                mid.add(new Line(Line.DEL, am[i]));
                removed++;
                i++;
            } else {
                mid.add(new Line(Line.ADD, bm[j]));
                added++;
                j++;
            }
        }
        while (i < n) { mid.add(new Line(Line.DEL, am[i])); removed++; i++; }
        while (j < m) { mid.add(new Line(Line.ADD, bm[j])); added++; j++; }

        // sisip konteks di sekeliling bagian yang berubah
        List<Line> out = new ArrayList<>();
        if (pre > 0) addCtx(out, a, Math.max(0, pre - CTX), pre);
        out.addAll(mid);
        if (suf > 0) addCtx(out, a, a.length - suf, Math.min(a.length, a.length - suf + CTX));
        return new Result(out, added, removed, false);
    }

    private static void addCtx(List<Line> out, String[] a, int from, int to) {
        for (int k = from; k < to; k++) out.add(new Line(Line.SAME, a[k]));
    }

    private static List<Line> contextOnly(String[] a) {
        List<Line> out = new ArrayList<>();
        int take = Math.min(a.length, 6);
        for (int k = 0; k < take; k++) out.add(new Line(Line.SAME, a[k]));
        if (out.isEmpty()) out.add(new Line(Line.SAME, "(file sama persis)"));
        return out;
    }

    /** File besar: hitung +/− dari kemiripan baris (multiset), tanpa posisi. */
    private static Result approx(String[] a, String[] b, String[] am, String[] bm, int pre, int suf) {
        Map<String, Integer> cnt = new HashMap<>();
        for (String x : am) cnt.merge(x, 1, Integer::sum);
        for (String x : bm) cnt.merge(x, -1, Integer::sum);
        int removed = 0, added = 0;
        for (Integer v : cnt.values()) {
            if (v > 0) removed += v;
            else if (v < 0) added -= v;
        }
        List<Line> out = new ArrayList<>();
        out.add(new Line(Line.SAME, "(file besar — ditampilkan ringkasan, bukan posisi baris)"));
        if (pre > 0) out.add(new Line(Line.SAME, pre + " baris awal sama"));
        if (suf > 0) out.add(new Line(Line.SAME, suf + " baris akhir sama"));
        boolean first = true;
        for (Map.Entry<String, Integer> e : cnt.entrySet()) {
            int v = e.getValue();
            if (v == 0 || out.size() > 60) continue;
            if (first) { out.add(new Line(Line.SAME, "")); first = false; }
            String sign = v > 0 ? "− x" + v + "  " : "+ x" + (-v) + "  ";
            out.add(new Line(v > 0 ? Line.DEL : Line.ADD, sign + e.getKey()));
        }
        return new Result(out, added, removed, true);
    }
}
