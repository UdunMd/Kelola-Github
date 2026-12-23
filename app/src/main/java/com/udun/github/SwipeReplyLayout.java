package com.udun.github;

import android.content.Context;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.ViewConfiguration;
import android.widget.LinearLayout;

/**
 * Baris chat yang bisa DIGESER KE KANAN buat balas (kayak WhatsApp).
 * Deteksinya di dispatchTouchEvent, bukan onTouch biasa, supaya tetap jalan
 * walau sentuhan mulai di atas teks yang bisa diseleksi (textIsSelectable).
 */
public class SwipeReplyLayout extends LinearLayout {

    /** Dipanggil pas baris ini digeser cukup jauh ke kanan lalu dilepas. */
    public interface OnSwipeRight {
        void onSwipeRight();
    }

    private static final float MAX_DRAG_DP = 48f;

    private OnSwipeRight listener;
    private float downX, downY, maxDx;
    private boolean decided, swiping;
    private final int slop;

    public SwipeReplyLayout(Context c, AttributeSet a) {
        super(c, a);
        slop = ViewConfiguration.get(c).getScaledTouchSlop() * 3;
    }

    public void setOnSwipeRight(OnSwipeRight l) {
        listener = l;
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent ev) {
        switch (ev.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = ev.getRawX();
                downY = ev.getRawY();
                maxDx = 0f;
                decided = false;
                swiping = false;
                break;

            case MotionEvent.ACTION_MOVE: {
                float dx = ev.getRawX() - downX;
                float dy = ev.getRawY() - downY;
                if (!decided && Math.abs(dx) > slop && Math.abs(dx) > Math.abs(dy) * 2) {
                    decided = true;
                    if (dx > 0) {
                        swiping = true;
                        // ListView jangan ikut rebut (biar vertikal ga dobel)
                        if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
                        // batalin tekan yang lagi nempel di anak (mis. teks) biar ga nyangkut
                        MotionEvent c = MotionEvent.obtain(ev.getDownTime(), ev.getEventTime(),
                                MotionEvent.ACTION_CANCEL, ev.getX(), ev.getY(), 0);
                        super.dispatchTouchEvent(c);
                        c.recycle();
                    }
                }
                if (swiping) {
                    maxDx = Math.max(maxDx, dx);
                    float pull = Math.max(0, Math.min(dx, MAX_DRAG_DP * getResources().getDisplayMetrics().density));
                    setTranslationX(pull * 0.5f); // umpan balik: bubble ikut dorong dikit
                    return true;
                }
                break;
            }

            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL: {
                if (swiping) {
                    boolean fire = ev.getActionMasked() == MotionEvent.ACTION_UP && maxDx > getWidth() / 4f;
                    setTranslationX(0);
                    swiping = false;
                    if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(false);
                    if (fire && listener != null) listener.onSwipeRight();
                    return true;
                }
                break;
            }
        }
        return super.dispatchTouchEvent(ev);
    }
}
