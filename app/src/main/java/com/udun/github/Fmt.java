package com.udun.github;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** Format tampilan bersama (ukuran, tanggal, jam) buat layar Laporan & Riwayat. */
public final class Fmt {
    private static final Locale ID = new Locale("id", "ID");

    private Fmt() {}

    public static String size(long n) {
        if (n < 1024) return n + " B";
        if (n < 1024 * 1024) return String.format(ID, "%.1f KB", n / 1024.0);
        if (n < 1024L * 1024 * 1024) return String.format(ID, "%.1f MB", n / 1048576.0);
        return String.format(ID, "%.2f GB", n / 1073741824.0);
    }

    /** Contoh: "Rab, 2 Des 2026" */
    public static String date(long ms) {
        return new SimpleDateFormat("EEE, d MMM yyyy", ID).format(new Date(ms));
    }

    /** Contoh: "14:32:05" (jam HP) */
    public static String time(long ms) {
        return new SimpleDateFormat("HH:mm:ss", ID).format(new Date(ms));
    }

    /** Contoh: "Rab, 2 Des 2026 · 14:32:05" */
    public static String dateTime(long ms) {
        return date(ms) + " · " + time(ms);
    }

    /** Tanggal pendek buat daftar harian, contoh: "2 Des". [ymd] = "2026-12-02". */
    public static String dayShort(String ymd) {
        String[] p = ymd.split("-");
        if (p.length != 3) return ymd;
        String[] m = {"Jan", "Feb", "Mar", "Apr", "Mei", "Jun", "Jul", "Agu", "Sep", "Okt", "Nov", "Des"};
        String day = p[2];
        String mon = p[1];
        try {
            day = String.valueOf(Integer.parseInt(p[2]));
        } catch (NumberFormatException ignored) { }
        try {
            mon = m[Integer.parseInt(p[1]) - 1];
        } catch (Exception ignored) { }
        return day + " " + mon;
    }
}
