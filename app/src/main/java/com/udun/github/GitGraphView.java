package com.udun.github;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.util.AttributeSet;
import android.view.View;

import java.util.List;

/**
 * Menggambar SATU BARIS grafik commit (Git Graph ala GitKraken) — dipakai
 * per baris ListView di GitGraphActivity. Lanes dihitung di activity; view ini
 * cuma menggambar:
 *  • garis vertikal lane yang lewat (masuk dari atas, keluar ke bawah)
 *  • node (bulatan) di lane commit
 *  • garis diagonal dari node ke lane tiap parent (branch / merge)
 * Tanpa library eksternal.
 */
public class GitGraphView extends View {

    private static final int[] PALETTE = {
            0xFF0D0D0D, 0xFF1565C0, 0xFF2E7D32, 0xFF6A1B9A, 0xFFEF6C00, 0xFF00838F
    };

    private int laneCount = 1;
    private int lane = 0;
    private List<Integer> throughIn;    // lane yang aktif di atas baris
    private List<Integer> throughOut;   // lane yang aktif di bawah baris
    private List<Integer> parentLanes;  // lane tujuan tiap parent (bisa kosong)
    private boolean dead;               // node tidak ada (baris kosong) -> cuma garis

    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dot = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dotIn = new Paint(Paint.ANTI_ALIAS_FLAG);

    public GitGraphView(Context c) { this(c, null); }

    public GitGraphView(Context c, AttributeSet attrs) {
        super(c, attrs);
        line.setStyle(Paint.Style.STROKE);
        line.setStrokeWidth(3 * getResources().getDisplayMetrics().density);
        dot.setStyle(Paint.Style.FILL);
        dotIn.setStyle(Paint.Style.FILL);
        dotIn.setColor(0xFFFFFFFF);
    }

    public void setData(int lanes, int nodeLane, List<Integer> in, List<Integer> out,
                        List<Integer> parents, boolean empty) {
        laneCount = Math.max(1, lanes);
        lane = nodeLane;
        throughIn = in;
        throughOut = out;
        parentLanes = parents;
        dead = empty;
        invalidate();
    }

    private float x(int l) {
        int pad = (int) (10 * getResources().getDisplayMetrics().density);
        float usable = Math.max(1, getWidth() - 2 * pad);
        return pad + (laneCount <= 1 ? usable / 2 : usable * l / (laneCount - 1));
    }

    private int color(int l) {
        return PALETTE[l % PALETTE.length];
    }

    @Override
    protected void onDraw(Canvas c) {
        super.onDraw(c);
        float mid = getHeight() / 2f;
        // lane lewat: atas -> tengah, tengah -> bawah (hindari area node utk lane node)
        if (throughIn != null) {
            for (int l : throughIn) {
                if (l == lane && !dead) continue; // node digambar terpisah
                line.setColor(color(l));
                c.drawLine(x(l), 0, x(l), mid, line);
            }
        }
        if (throughOut != null) {
            for (int l : throughOut) {
                if (l == lane && !dead) continue;
                line.setColor(color(l));
                c.drawLine(x(l), mid, x(l), getHeight(), line);
            }
        }
        if (dead) return;
        // garis node -> parent (diagonal kalau lane beda)
        if (parentLanes != null) {
            for (int pl : parentLanes) {
                line.setColor(color(lane));
                if (pl == lane) {
                    c.drawLine(x(lane), mid, x(lane), getHeight(), line);
                } else {
                    Path p = new Path();
                    p.moveTo(x(lane), mid);
                    p.quadTo(x(lane), (mid + getHeight()) / 2f, x(pl), getHeight());
                    c.drawPath(p, line);
                }
            }
        }
        // node
        float r = 7 * getResources().getDisplayMetrics().density;
        dot.setColor(color(lane));
        c.drawCircle(x(lane), mid, r, dot);
        c.drawCircle(x(lane), mid, r * 0.45f, dotIn);
    }
}
