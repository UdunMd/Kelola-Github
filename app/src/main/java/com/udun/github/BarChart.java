package com.udun.github;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.util.Pair;
import android.view.View;

import java.util.ArrayList;
import java.util.List;

/**
 * Grafik batang commit (custom View, tanpa library). Dipakai halaman Analitik.
 * • Batang = jumlah commit per hari; label tanggal tiap ~5 batang (biar ga numpuk).
 * • Ketuk batang tidak perlu — info angka ada di daftar commit terakhir di bawahnya.
 */
public class BarChart extends View {

    private List<Pair<String, Integer>> data = new ArrayList<>();
    private int barColor = 0xFF0D0D0D;
    private int softColor = 0xFFB9B5AB;
    private int maxShown = 30;

    private final Paint bar = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint label = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint value = new Paint(Paint.ANTI_ALIAS_FLAG);

    public BarChart(Context c) { this(c, null); }

    public BarChart(Context c, AttributeSet attrs) {
        super(c, attrs);
        label.setTextSize(9 * getResources().getDisplayMetrics().density);
        label.setColor(softColor);
        label.setTextAlign(Paint.Align.CENTER);
        value.setTextSize(9 * getResources().getDisplayMetrics().density);
        value.setColor(barColor);
        value.setTextAlign(Paint.Align.CENTER);
    }

    public void setData(List<Pair<String, Integer>> d, int maxBars) {
        data = d == null ? new ArrayList<>() : d;
        maxShown = Math.max(7, maxBars);
        if (data.size() > maxShown) data = data.subList(data.size() - maxShown, data.size());
        invalidate();
    }

    public void setColors(int barC, int softC) {
        barColor = barC;
        softColor = softC;
        label.setColor(softC);
        value.setColor(barC);
        invalidate();
    }

    @Override
    protected void onDraw(Canvas c) {
        super.onDraw(c);
        if (data.isEmpty()) return;
        int w = getWidth();
        int h = getHeight();
        int padB = (int) (16 * getResources().getDisplayMetrics().density);
        int padT = (int) (14 * getResources().getDisplayMetrics().density);
        int usable = h - padB - padT;
        int n = data.size();
        float gap = n <= 1 ? 0 : Math.max(2 * getResources().getDisplayMetrics().density, w * 0.012f);
        float bw = (w - gap * (n - 1)) / n;
        int max = 1;
        for (Pair<String, Integer> p : data) max = Math.max(max, p.second);

        int every = Math.max(1, n / 6);
        for (int i = 0; i < n; i++) {
            int v = data.get(i).second;
            float bh = usable * v / (float) max;
            float left = i * (bw + gap);
            float top = padT + usable - bh;
            bar.setColor(v == 0 ? softColor : barColor);
            c.drawRoundRect(new RectF(left, v == 0 ? padT + usable - 2 : top,
                    left + bw, padT + usable), 3, 3, bar);
            if (v > 0 && v == max && n > 3) {
                c.drawText(String.valueOf(v), left + bw / 2, top - 3, value);
            }
            if (i % every == 0 || i == n - 1) {
                String d = Fmt.dayShort(data.get(i).first);
                c.drawText(d, left + bw / 2, h - 3, label);
            }
        }
    }
}
