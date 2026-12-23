package com.udun.github;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.text.InputType;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;

import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;

/** Satu baris daftar (project / env / deployment). Dipakai layout item_repo. */
class VRow {
    public final String chapter;
    public final String name;
    public final String sub;
    public final String chip;
    public final int chipStyle;

    VRow(String chapter, String name, String sub, String chip, int chipStyle) {
        this.chapter = chapter;
        this.name = name;
        this.sub = sub;
        this.chip = chip;
        this.chipStyle = chipStyle;
    }
}

final class VStyle {
    static final int LINE = 0;   // abu / netral
    static final int INK = 1;    // hitam (sukses / rahasia)
    static final int ERROR = 2;  // merah (gagal)

    private VStyle() {}
}

/** Status deployment yang masih berjalan -> layar log terus refresh sampai selesai. */
class VercelUi {
    private VercelUi() {}

    static boolean isBuilding(String state) {
        String s = state.toUpperCase(java.util.Locale.ROOT);
        return s.equals("QUEUED") || s.equals("INITIALIZING") || s.equals("BUILDING");
    }

    static String stateLabel(String state) {
        String s = state.toUpperCase(java.util.Locale.ROOT);
        switch (s) {
            case "READY": return "READY";
            case "ERROR": return "ERROR";
            case "CANCELED": return "BATAL";
            case "QUEUED":
            case "INITIALIZING":
            case "BUILDING": return "BUILD…";
            case "": return "-";
            default: return s;
        }
    }

    static int stateStyle(String state) {
        String s = state.toUpperCase(java.util.Locale.ROOT);
        if (s.equals("READY")) return VStyle.INK;
        if (s.equals("ERROR")) return VStyle.ERROR;
        return VStyle.LINE;
    }
}

/**
 * Dasar semua layar Vercel. Kalau koneksi Vercel di server hilang (session server habis / token dicabut),
 * balik ke layar Vercel buat sambung ulang, tanpa ikut logout GitHub.
 */
abstract class VercelBase extends BaseActivity {

    protected int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density);
    }

    protected <T> void vtask(boolean showBusy, Runnable onFail, Api.ThrowingSupplier<T> work, Consumer<T> done) {
        if (showBusy) busy(true);
        POOL.execute(() -> {
            try {
                T r = work.get();
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    if (showBusy) busy(false);
                    done.accept(r);
                });
            } catch (final Exception e) {
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    if (showBusy) busy(false);
                    onFail.run();
                    if (e instanceof ApiException && ("vercel_not_connected".equals(((ApiException) e).code)
                            || "vercel_unauthorized".equals(((ApiException) e).code))) {
                        toast("Koneksi Vercel habis. Hubungkan lagi pakai token Vercel.");
                        startActivity(new Intent(this, VercelActivity.class)
                                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP));
                        if (!(this instanceof VercelActivity)) finish();
                    } else {
                        onError(e);
                    }
                });
            }
        });
    }

    protected <T> void vtask(Api.ThrowingSupplier<T> work, Consumer<T> done) {
        vtask(true, () -> {}, work, done);
    }

    protected ArrayAdapter<VRow> rowAdapter(final List<VRow> rows) {
        return new ArrayAdapter<VRow>(this, 0, rows) {
            @Override
            public View getView(int position, View convertView, ViewGroup parent) {
                View v = convertView != null ? convertView
                        : getLayoutInflater().inflate(R.layout.item_repo, parent, false);
                VRow r = rows.get(position);
                ((TextView) v.findViewById(R.id.chapter)).setText(r.chapter);
                ((TextView) v.findViewById(R.id.name)).setText(r.name);
                ((TextView) v.findViewById(R.id.sub)).setText(r.sub);
                TextView chip = v.findViewById(R.id.chip);
                chip.setText(r.chip);
                if (r.chipStyle == VStyle.INK) {
                    chip.setBackgroundResource(R.drawable.bg_chip_ink);
                    chip.setTextColor(getColor(R.color.white));
                } else if (r.chipStyle == VStyle.ERROR) {
                    chip.setBackgroundResource(R.drawable.bg_chip_ink);
                    chip.getBackground().mutate().setTint(getColor(R.color.accent));
                    chip.setTextColor(getColor(R.color.white));
                } else {
                    chip.setBackgroundResource(R.drawable.bg_chip_line);
                    chip.setTextColor(getColor(R.color.ink));
                }
                chip.setPadding(dp(8), dp(3), dp(8), dp(3));
                return v;
            }
        };
    }

    /** Input teks (boleh banyak baris, mis. private key). [secret] = disamarkan seperti password. */
    protected void askLong(String title, String hint, String initial, String message, boolean secret,
                           Runnable onCancel, Consumer<String> onOk) {
        final EditText et = new EditText(this);
        et.setHint(hint);
        et.setText(initial);
        et.setHorizontallyScrolling(false);
        et.setMaxLines(8);
        et.setInputType(secret
                ? InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
                : InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        int pad = dp(20);
        FrameLayout box = new FrameLayout(this);
        box.setPadding(pad, pad / 2, pad, 0);
        box.addView(et);
        AlertDialog.Builder b = new AlertDialog.Builder(this).setTitle(title);
        if (message != null) b.setMessage(message);
        b.setView(box)
                .setPositiveButton("OK", (d, w) -> onOk.accept(et.getText().toString()))
                .setNegativeButton("Batal", (d, w) -> {
                    if (onCancel != null) onCancel.run();
                })
                .setOnCancelListener(d -> {
                    if (onCancel != null) onCancel.run();
                })
                .show();
    }

    protected void copyText(String label, String text) {
        ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        cm.setPrimaryClip(ClipData.newPlainText(label, text));
        toast("Disalin");
    }
}
