package com.udun.github;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Outline;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextWatcher;
import android.text.style.ForegroundColorSpan;
import android.text.style.StyleSpan;
import android.util.LruCache;
import android.view.Gravity;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.view.ViewGroup;
import android.view.inputmethod.InputMethodManager;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import com.google.android.material.bottomsheet.BottomSheetDialog;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;

/**
 * Chat global: satu ruang obrolan buat semua pengguna Udun Github.
 * Pesan baru dateng via long-poll (server nahan jawaban sampai ada pesan baru / 12 dtk),
 * jadi muncul nyaris instan tanpa jaringan sibuk bolak-balik.
 * Pesan sendiri nempel di KANAN (gelembung gelap), pesan orang lain di kiri dengan avatar.
 * Fitur: geser kanan / tahan pesan = balas (TAP BIASA TIDAK NGERESPON, biar ga kebalas nggak sengaja),
 * avatar/foto profil, tap avatar/nama = profil (bottom sheet: Balas / Tag @user), online realtime.
 */
public class ChatActivity extends BaseActivity {

    private static final Pattern MENTION = Pattern.compile("@[A-Za-z0-9][A-Za-z0-9_-]{0,38}");

    // avatar GitHub: cache bitmap kecil di memori (24 foto terakhir)
    private static final LruCache<String, Bitmap> AVATARS = new LruCache<>(24);
    private static final OkHttpClient AVATAR_HTTP = new OkHttpClient.Builder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(5, TimeUnit.SECONDS)
            .build();
    private static final int[] AVATAR_COLORS = {
            0xFFE5383B, 0xFF2E7D32, 0xFF1565C0, 0xFF6A1B9A,
            0xFFEF6C00, 0xFF00838F, 0xFF4E342E, 0xFFAD1457};

    private final ArrayList<ChatMsg> msgs = new ArrayList<>();
    private long lastId = 0L;
    private boolean polling = false;
    private boolean fetching = false;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final SimpleDateFormat clock = new SimpleDateFormat("HH:mm", Locale.getDefault());

    private ListView list;
    private TextView empty;
    private TextView online;
    private EditText input;
    private ImageButton send;
    private ChatAdapter adapter;

    // baris balasan (muncul pas pesan di-swipe kanan / tombol Balas)
    private View replyBar;
    private TextView replyLabel;
    private TextView replyText;
    private ChatMsg replyingTo;
    /** teks "@user " yang otomatis disisipkan saat balas (dihapus lagi kalau balasan dibatalkan) */
    private String autoMention = "";

    // pilihan orang pas ngetik @
    private ListView mentionList;
    private final ArrayList<ChatUser> allUsers = new ArrayList<>();
    private final ArrayList<ChatUser> shown = new ArrayList<>();
    private MentionAdapter mentionAdapter;
    private boolean usersLoading = false;
    private boolean editing = false; // true waktu kode sendiri yang ngubah isi kolom

    // ===== Mode AI (v1.34): asisten AI dengan konteks struktur repo =====
    private boolean aiMode = false;
    private String aiOwner = "";
    private String aiRepo = "";
    private final ArrayList<AiMsg> aiMsgs = new ArrayList<>();
    private AiAdapter aiAdapter;

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            if (!polling) return;
            fetch(true); // long-poll: pesan baru langsung muncul
        }
    };

    // Status online REALTIME: ping ringan tiap 2 dtk, cuma buat mutakhirin "● N online".
    // Long-poll pesan baru tidak selalu balasan cepat (nunggu pesan masuk, maks 12 dtk),
    // makanya jumlah online di-refresh terpisah biar angkanya hidup, bukan beku.
    private static final long PRESENCE_MS = 2_000L;
    private final Runnable presenceTick = new Runnable() {
        @Override
        public void run() {
            if (!polling) return;
            POOL.execute(() -> {
                ChatPing p = null;
                try {
                    p = Api.chatPing(); // peek: tidak memakan notif @tag/balasan
                } catch (Exception ignored) { /* sinyal mati -> angka ditunggu lapisan berikutnya */ }
                final ChatPing res = p;
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    if (!aiMode && res != null) online.setText("● " + res.online + " online");
                    if (polling) ui.postDelayed(presenceTick, PRESENCE_MS);
                });
            });
        }
    };

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (!Api.loggedIn()) {
            goLogin();
            return;
        }
        setContentView(R.layout.activity_chat);

        list = findViewById(R.id.list);
        empty = findViewById(R.id.empty);
        online = findViewById(R.id.onlineLabel);
        input = findViewById(R.id.input);
        send = findViewById(R.id.sendBtn);
        replyBar = findViewById(R.id.replyBar);
        replyLabel = findViewById(R.id.replyLabel);
        replyText = findViewById(R.id.replyText);
        adapter = new ChatAdapter();
        list.setAdapter(adapter);

        findViewById(R.id.backBtn).setOnClickListener(v -> finish());
        send.setOnClickListener(v -> sendNow());
        findViewById(R.id.replyCancel).setOnClickListener(v -> cancelReply());
        aiAdapter = new AiAdapter();
        findViewById(R.id.aiBtn).setOnClickListener(v -> aiMenu());

        mentionList = findViewById(R.id.mentionList);
        mentionAdapter = new MentionAdapter();
        mentionList.setAdapter(mentionAdapter);
        mentionList.setOnItemClickListener((p, v, pos, id) -> {
            if (pos >= 0 && pos < shown.size()) pickMention(shown.get(pos));
        });
        input.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void afterTextChanged(Editable e) {
                if (!editing) updateMentions();
            }
        });
        loadUsers();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (!Api.loggedIn()) return;
        polling = true;
        ui.removeCallbacks(tick);
        ui.removeCallbacks(presenceTick);
        ui.post(tick);
        ui.post(presenceTick); // angka online langsung di-refresh, terus tiap 2 dtk
    }

    @Override
    protected void onPause() {
        polling = false;
        ui.removeCallbacks(tick);
        ui.removeCallbacks(presenceTick);
        super.onPause();
    }

    /**
     * Ambil pesan baru. [wait]=long-poll: request ditahan server sampai ada pesan baru
     * (maks 12 dtk), makanya pesan baru kerasa instan. Selesai -> jeda sebentar -> ulang.
     */
    private void fetch(final boolean wait) {
        if (fetching) return;
        fetching = true;
        final long after = lastId;
        // long-poll cuma kalau riwayat awal udah kebaca (biar halaman kosong ga nunggu 12 dtk)
        final boolean doWait = wait && after > 0;
        POOL.execute(() -> {
            ChatPage page = null;
            Exception err = null;
            try {
                page = Api.chat(after, doWait);
            } catch (Exception e) {
                err = e;
            }
            final ChatPage p = page;
            final Exception e = err;
            runOnUiThread(() -> {
                fetching = false;
                if (isFinishing() || isDestroyed()) return;
                if (p != null) {
                    if (!aiMode) online.setText("● " + p.online + " online");
                    if (!p.notifs.isEmpty()) toastNotifs(p.notifs);
                    if (!p.messages.isEmpty()) {
                        boolean stick = list.getLastVisiblePosition() >= msgs.size() - 2;
                        for (ChatMsg m : p.messages) {
                            if (m.id > lastId) {
                                msgs.add(m);
                                lastId = m.id;
                            }
                        }
                        adapter.notifyDataSetChanged();
                        if (stick) list.setSelection(msgs.size() - 1);
                    }
                    empty.setVisibility(msgs.isEmpty() ? View.VISIBLE : View.GONE);
                } else if (e instanceof ApiException && ((ApiException) e).authLost()) {
                    onError(e);
                    return;
                }
                // berhasil -> lanjut cepat; error (sinyal jelek) -> jeda 3 dtk
                if (polling) ui.postDelayed(tick, p != null ? 600L : 3000L);
            });
        });
    }

    private void toastNotifs(List<ChatNotif> ns) {
        for (ChatNotif n : ns) {
            if (!"reply".equals(n.kind) && !"tag".equals(n.kind)) continue; // chat biasa sudah kelihatan di layar
            Toast.makeText(this, "reply".equals(n.kind)
                    ? "Pesanmu dibalas @" + n.from
                    : "Kamu di-tag @" + n.from, Toast.LENGTH_SHORT).show();
        }
    }

    private void sendNow() {
        if (aiMode) {
            aiSend();
            return;
        }
        final String text = input.getText().toString().trim();
        if (text.isEmpty()) return;
        final ChatMsg reply = replyingTo;
        send.setEnabled(false);
        task(false, () -> send.setEnabled(true),
                () -> {
                    Api.sendChat(text, reply == null ? 0L : reply.id);
                    return null;
                },
                x -> {
                    send.setEnabled(true);
                    editing = true;
                    input.setText("");
                    editing = false;
                    autoMention = "";
                    cancelReply();
                    hideMentions();
                    ui.removeCallbacks(tick);
                    ui.post(tick); // langsung ambil pesan sendiri
                });
    }

    /* ------------------------- balasan & tag ------------------------- */

    /** Siapin balasan: bar "Membalas @" muncul (kolom ketik TIDAK diisi @nama). */
    private void startReply(ChatMsg m) {
        // ganti balasan sebelumnya: buang mention otomatis lama dulu
        removeAutoMention();
        replyingTo = m;
        replyBar.setVisibility(View.VISIBLE);
        replyLabel.setText("Membalas @" + m.user);
        String snip = m.text.replace("\n", " ");
        replyText.setText(snip.length() > 90 ? snip.substring(0, 90) + "…" : snip);

        autoMention = "";
        hideMentions();
        focusInput(true);
        input.setSelection(input.getText().length());
    }

    private void cancelReply() {
        removeAutoMention();
        replyingTo = null;
        replyBar.setVisibility(View.GONE);
    }

    /** Hapus "@nama " otomatis di awal kolom, tapi cuma kalau belum diubah pengguna. */
    private void removeAutoMention() {
        if (autoMention.isEmpty()) return;
        Editable e = input.getText();
        if (e.toString().startsWith(autoMention)) {
            editing = true;
            e.delete(0, autoMention.length());
            editing = false;
        }
        autoMention = "";
    }

    private void focusInput(boolean showKeyboard) {
        input.requestFocus();
        if (showKeyboard) {
            InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
            if (imm != null) imm.showSoftInput(input, InputMethodManager.SHOW_IMPLICIT);
        }
    }

    /** Sisipkan @user di posisi kursor (buat tag pas nulis / ngebalas). */
    private void insertTag(String user) {
        int at = Math.max(0, input.getSelectionEnd());
        input.getText().insert(at, "@" + user + " ");
        focusInput(true);
    }

    /* --------------------------- pilihan @tag ------------------------- */

    /** Tarik daftar orang dari server (sekali; gagal ya sudah, nanti dipakai nama dari pesan). */
    private void loadUsers() {
        if (usersLoading) return;
        usersLoading = true;
        POOL.execute(() -> {
            List<ChatUser> got = null;
            try {
                got = Api.chatUsers();
            } catch (Exception ignored) { /* server lama / sinyal jelek -> pakai nama dari pesan */ }
            final List<ChatUser> res = got;
            runOnUiThread(() -> {
                usersLoading = false;
                if (isFinishing() || isDestroyed()) return;
                if (res != null) {
                    allUsers.clear();
                    allUsers.addAll(res);
                    updateMentions();
                }
            });
        });
    }

    /** Gabungan: daftar server + orang yang muncul di pesan (biar tetap jalan walau server lama). */
    private List<ChatUser> candidates() {
        LinkedHashMap<String, ChatUser> map = new LinkedHashMap<>();
        for (ChatUser u : allUsers) map.put(u.user.toLowerCase(Locale.ROOT), u);
        for (ChatMsg m : msgs) {
            String k = m.user.toLowerCase(Locale.ROOT);
            if (!map.containsKey(k)) map.put(k, new ChatUser(m.user, m.name.isEmpty() ? m.user : m.name));
        }
        return new ArrayList<>(map.values());
    }

    /** Kalau kursor ada tepat setelah "@abc", tampilkan orang yang cocok. */
    private void updateMentions() {
        int cur = input.getSelectionStart();
        String t = input.getText().toString();
        if (cur < 0 || cur > t.length()) { hideMentions(); return; }
        int i = cur;
        while (i > 0) {
            char c = t.charAt(i - 1);
            if (Character.isLetterOrDigit(c) || c == '_' || c == '-') i--; else break;
        }
        // harus ada "@" persis sebelum kata, dan "@" itu di awal teks / setelah spasi
        if (i == 0 || t.charAt(i - 1) != '@' || (i - 1 > 0 && !Character.isWhitespace(t.charAt(i - 2)))) {
            hideMentions();
            return;
        }
        final String q = t.substring(i, cur).toLowerCase(Locale.ROOT);
        final String me = Api.userLogin();
        shown.clear();
        for (ChatUser u : candidates()) {
            if (u.user.equalsIgnoreCase(me)) continue;
            if (q.isEmpty() || u.user.toLowerCase(Locale.ROOT).contains(q)
                    || u.name.toLowerCase(Locale.ROOT).contains(q)) {
                shown.add(u);
            }
        }
        // yang namanya diawali ketikan ditaruh paling atas
        java.util.Collections.sort(shown, (a, b) -> {
            boolean pa = a.user.toLowerCase(Locale.ROOT).startsWith(q);
            boolean pb = b.user.toLowerCase(Locale.ROOT).startsWith(q);
            return pa == pb ? a.user.compareToIgnoreCase(b.user) : (pa ? -1 : 1);
        });
        if (shown.isEmpty()) { hideMentions(); return; }
        mentionAdapter.notifyDataSetChanged();
        int rows = Math.min(shown.size(), 4);
        ViewGroup.LayoutParams lp = mentionList.getLayoutParams();
        lp.height = dp(52) * rows + (rows - 1);
        mentionList.setLayoutParams(lp);
        mentionList.setVisibility(View.VISIBLE);
        mentionList.setSelection(0);
    }

    private void hideMentions() {
        if (mentionList != null) mentionList.setVisibility(View.GONE);
    }

    /** Ganti "@abc" yang lagi diketik jadi "@login " pilihan. */
    private void pickMention(ChatUser u) {
        int cur = input.getSelectionStart();
        Editable e = input.getText();
        int i = cur;
        while (i > 0) {
            char c = e.charAt(i - 1);
            if (Character.isLetterOrDigit(c) || c == '_' || c == '-') i--; else break;
        }
        int atPos = i - 1;
        if (atPos < 0 || e.charAt(atPos) != '@') { hideMentions(); return; }
        editing = true;
        e.replace(atPos, cur, "@" + u.user + " ");
        editing = false;
        input.setSelection(Math.min(atPos + u.user.length() + 2, input.getText().length()));
        hideMentions();
        focusInput(false);
    }

    private class MentionAdapter extends ArrayAdapter<ChatUser> {
        MentionAdapter() {
            super(ChatActivity.this, 0, shown);
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            LinearLayout row;
            TextView ini, name, login;
            if (convertView == null) {
                row = new LinearLayout(ChatActivity.this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(dp(12), dp(6), dp(12), dp(6));
                row.setMinimumHeight(dp(52));
                ini = new TextView(ChatActivity.this);
                ini.setId(android.R.id.icon);
                ini.setGravity(Gravity.CENTER);
                ini.setTextColor(getColor(R.color.white));
                ini.setTypeface(Typeface.DEFAULT_BOLD);
                ini.setTextSize(14f);
                ini.setBackgroundResource(R.drawable.bg_avatar);
                row.addView(ini, new LinearLayout.LayoutParams(dp(34), dp(34)));
                LinearLayout col = new LinearLayout(ChatActivity.this);
                col.setOrientation(LinearLayout.VERTICAL);
                LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(
                        0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                cl.setMarginStart(dp(10));
                name = new TextView(ChatActivity.this);
                name.setId(android.R.id.text1);
                name.setTypeface(Typeface.DEFAULT_BOLD);
                name.setTextSize(14f);
                name.setSingleLine(true);
                name.setTextColor(getColor(R.color.ink));
                login = new TextView(ChatActivity.this);
                login.setId(android.R.id.text2);
                login.setTypeface(Typeface.MONOSPACE);
                login.setTextSize(12f);
                login.setSingleLine(true);
                login.setTextColor(getColor(R.color.ink_soft));
                col.addView(name);
                col.addView(login);
                row.addView(col, cl);
                row.setTag(new TextView[]{ini, name, login});
            } else {
                row = (LinearLayout) convertView;
            }
            TextView[] t = (TextView[]) row.getTag();
            ChatUser u = shown.get(position);
            String key = u.user.toLowerCase(Locale.ROOT);
            t[0].setText(u.user.isEmpty() ? "?" : u.user.substring(0, 1).toUpperCase(Locale.ROOT));
            t[0].getBackground().mutate().setTint(colorFor(key));
            t[1].setText(u.name);
            t[2].setText("@" + u.user);
            return row;
        }
    }

    /** Scroll ke pesan yang dibalas (kalau masih kebaca). */
    private void scrollToMsg(long id) {
        for (int i = 0; i < msgs.size(); i++) {
            if (msgs.get(i).id == id) {
                list.setSelection(i);
                return;
            }
        }
        toast("Pesan aslinya sudah kejauhan (lebih dari 100 pesan lalu)");
    }

    /* --------------------------- profil user -------------------------- */

    /**
     * Tap avatar / nama: profil ringkas dalam BOTTOM SHEET (muncul dari bawah layar, bukan
     * popup di tengah) berisi avatar, nama, dan tombol Balas + Tag.
     */
    private void showProfile(final ChatMsg m) {
        final float dp = getResources().getDisplayMetrics().density;
        final boolean mine = m.user.equalsIgnoreCase(Api.userLogin());

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        int pad = (int) (20 * dp);
        box.setPadding(pad, (int) (10 * dp), pad, (int) (20 * dp));

        // avatar besar: foto GitHub (kalau sudah ke-load) atau inisial warna
        FrameLayout fl = new FrameLayout(this);
        TextView initial = new TextView(this);
        initial.setGravity(Gravity.CENTER);
        initial.setTextColor(getColor(R.color.white));
        initial.setTypeface(Typeface.DEFAULT_BOLD);
        initial.setTextSize(22f);
        initial.setBackgroundResource(R.drawable.bg_avatar);
        String key = m.user.toLowerCase(Locale.ROOT);
        Bitmap bmp = AVATARS.get(key);
        ImageView photo = new ImageView(this);
        photo.setScaleType(ImageView.ScaleType.CENTER_CROP);
        if (bmp != null) {
            photo.setImageBitmap(bmp);
            photo.setOutlineProvider(new ViewOutlineProvider() {
                @Override
                public void getOutline(View view, Outline outline) {
                    outline.setOval(0, 0, view.getWidth(), view.getHeight());
                }
            });
            photo.setClipToOutline(true);
            initial.setVisibility(View.GONE);
        } else {
            photo.setVisibility(View.GONE);
            initial.setText(m.user.isEmpty() ? "?" : m.user.substring(0, 1).toUpperCase(Locale.ROOT));
            initial.getBackground().mutate().setTint(colorFor(key));
        }
        int sz = (int) (56 * dp);
        fl.addView(initial, new FrameLayout.LayoutParams(sz, sz, Gravity.CENTER));
        fl.addView(photo, new FrameLayout.LayoutParams(sz, sz, Gravity.CENTER));
        box.addView(fl, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView name = new TextView(this);
        name.setText(mine ? m.name + " (kamu)" : m.name);
        name.setTypeface(Typeface.DEFAULT_BOLD);
        name.setTextSize(17f);
        name.setTextColor(getColor(R.color.ink));
        name.setGravity(Gravity.CENTER);
        name.setPadding(0, (int) (10 * dp), 0, 0);
        box.addView(name);

        TextView login = new TextView(this);
        login.setText("@" + m.user);
        login.setTypeface(Typeface.MONOSPACE);
        login.setTextSize(13f);
        login.setTextColor(getColor(R.color.ink_soft));
        login.setGravity(Gravity.CENTER);
        box.addView(login);

        TextView hint = new TextView(this);
        hint.setText("Geser kanan / tahan pesannya buat balas.\nTAG = sebut @" + m.user
                + " di pesanmu, dia dapat notifikasi.");
        hint.setTextSize(12f);
        hint.setTextColor(getColor(R.color.ink_soft));
        hint.setGravity(Gravity.CENTER);
        hint.setPadding(0, (int) (10 * dp), 0, 0);
        box.addView(hint);

        // tombol aksi ala tombol manga: BALAS (tinta) + TAG (kertas) sejajar, Tutup di bawahnya
        final BottomSheetDialog sheet = new BottomSheetDialog(this);
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER);
        row.setPadding(0, (int) (14 * dp), 0, 0);

        LinearLayout.LayoutParams lpBtn = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lpBtn.setMargins((int) (4 * dp), 0, (int) (4 * dp), 0);

        TextView replyBtn = sheetButton("Balas", R.drawable.bg_btn_ink, R.color.white, dp);
        replyBtn.setOnClickListener(x -> {
            sheet.dismiss();
            startReply(m);
        });
        row.addView(replyBtn, lpBtn);

        TextView tagBtn = sheetButton("Tag @" + m.user, R.drawable.bg_btn_paper, R.color.ink, dp);
        tagBtn.setOnClickListener(x -> {
            sheet.dismiss();
            insertTag(m.user);
        });
        row.addView(tagBtn, lpBtn);
        box.addView(row, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView closeBtn = sheetButton("Tutup", null, R.color.ink_soft, dp);
        closeBtn.setOnClickListener(x -> sheet.dismiss());
        box.addView(closeBtn, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, (int) (44 * dp)));

        sheet.setContentView(box);
        sheet.show();
        // Timpa latar putih bawaan sheet jadi kertas manga bersudut atas membulat.
        View panel = sheet.findViewById(com.google.android.material.R.id.design_bottom_sheet);
        if (panel != null) panel.setBackgroundResource(R.drawable.bg_sheet_top);
    }

    /** Tombol polos gaya manga buat sheet profil (tanpa XML, biar konsisten sama sisa chat). */
    private TextView sheetButton(String label, Integer bgRes, int textColorRes, float dp) {
        TextView b = new TextView(this);
        b.setText(label);
        b.setTextColor(getColor(textColorRes));
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setTextSize(14f);
        b.setGravity(Gravity.CENTER);
        // drawable tombol punya bayangan 4dp di kiri-atas -> butuh ruang vertikal biar teks ga nempel
        b.setPadding((int) (14 * dp), (int) (10 * dp), (int) (14 * dp), (int) (12 * dp));
        b.setMinHeight((int) (48 * dp));
        if (bgRes != null) b.setBackgroundResource(bgRes);
        else b.setBackgroundColor(getColor(R.color.paper));
        return b;
    }

    /* ----------------------------- avatar ----------------------------- */

    private static int colorFor(String key) {
        return AVATAR_COLORS[Math.abs(key.hashCode()) % AVATAR_COLORS.length];
    }

    private void setAvatar(TextView avatarTxt, ImageView avatarImg, ChatMsg m) {
        final String key = m.user.toLowerCase(Locale.ROOT);
        Bitmap b = AVATARS.get(key);
        if (b != null) {
            avatarImg.setImageBitmap(b);
            avatarImg.setVisibility(View.VISIBLE);
            avatarTxt.setVisibility(View.INVISIBLE);
            return;
        }
        avatarTxt.setText(m.user.isEmpty() ? "?" : m.user.substring(0, 1).toUpperCase(Locale.ROOT));
        avatarTxt.getBackground().mutate().setTint(colorFor(key));
        avatarTxt.setVisibility(View.VISIBLE);
        avatarImg.setVisibility(View.GONE);
        if (!m.avatar.isEmpty()) loadAvatar(key, m.avatar);
    }

    /** Ambil foto profil GitHub (publik, tanpa login) -> cache -> tampilkan di pesan. */
    private void loadAvatar(final String key, String url) {
        String u = url + (url.contains("?") ? "&" : "?") + "s=96";
        POOL.execute(() -> {
            try (Response r = AVATAR_HTTP.newCall(new Request.Builder().url(u).build()).execute()) {
                ResponseBody b = r.body();
                if (r.isSuccessful() && b != null) {
                    byte[] bytes = b.bytes();
                    Bitmap bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.length);
                    if (bmp != null) {
                        AVATARS.put(key, bmp);
                        runOnUiThread(() -> {
                            if (!isFinishing() && !isDestroyed()) adapter.notifyDataSetChanged();
                        });
                    }
                }
            } catch (Exception ignored) { /* avatar gagal -> inisial tetap tampil */ }
        });
    }

    /* ---------------------------- teks pesan -------------------------- */

    /** Bikiin @mention keliatan (aksen merah); yang nyebut kamu = tebal + merah. */
    private CharSequence highlight(String s, boolean mine) {
        SpannableStringBuilder sb = new SpannableStringBuilder(s);
        String me = Api.userLogin();
        Matcher ma = MENTION.matcher(s);
        while (ma.find()) {
            boolean hit = !mine && me.length() > 0 && ma.group().substring(1).equalsIgnoreCase(me);
            sb.setSpan(new ForegroundColorSpan(getColor(hit
                    ? R.color.accent : (mine ? R.color.gray : R.color.ink_soft))),
                    ma.start(), ma.end(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            if (hit) {
                sb.setSpan(new StyleSpan(Typeface.BOLD), ma.start(), ma.end(),
                        Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
        }
        return sb;
    }

    /** Tahan pesan: Balas / Salin teks / Tag pengirim. */
    private void msgMenu(final ChatMsg m) {
        new AlertDialog.Builder(this)
                .setItems(new String[]{"Balas", "Salin teks", "Tag @" + m.user}, (d, w) -> {
                    if (w == 0) startReply(m);
                    else if (w == 1) {
                        android.content.ClipboardManager cm = (android.content.ClipboardManager)
                                getSystemService(CLIPBOARD_SERVICE);
                        if (cm != null) cm.setPrimaryClip(android.content.ClipData.newPlainText("pesan", m.text));
                        Toast.makeText(this, "Disalin", Toast.LENGTH_SHORT).show();
                    } else insertTag(m.user);
                })
                .show();
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density);
    }

    /* ======================= Mode AI (v1.34) ======================= */

    /** Menu tombol robot di header: masuk / keluar mode AI. */
    private void aiMenu() {
        if (aiMode) {
            confirm("Keluar mode AI", "Riwayat percakapan AI di sesi ini dihapus.", "Keluar AI", this::exitAiMode);
            return;
        }
        task(() -> Api.repos(), r -> {
            List<android.util.Pair<Integer, String>> entries = new ArrayList<>();
            for (Repo repo : r) entries.add(new android.util.Pair<>(R.drawable.ic_folder, repo.fullName));
            if (r.isEmpty()) {
                toast("Belum ada repo buat diobrolin sama AI");
                return;
            }
            iconMenu("Mode AI — obrolan tentang repo mana?", entries, w -> enterAiMode(r.get(w))).show();
        });
    }

    private void enterAiMode(Repo repo) {
        aiMode = true;
        aiOwner = repo.owner();
        aiRepo = repo.name;
        aiMsgs.clear();
        aiMsgs.add(new AiMsg("ai",
                "Mode AI aktif untuk " + repo.fullName + ".\n\nTanya apa saja: struktur repo, cara kerja kode, "
                        + "atau cari bug. AI membaca struktur repo di server.\n\n"
                        + "(Lapis AI butuh LLM_BASE_URL + LLM_API_KEY di config.js server — kalau belum "
                        + "diisi, jawaban memakai analisis statis/penjelasan cara menyalakan.)"));
        list.setAdapter(aiAdapter);
        aiAdapter.notifyDataSetChanged();
        list.setSelection(0);
        online.setText("AI · " + aiOwner + "/" + aiRepo + " — ketuk robot untuk keluar");
        input.setHint("Tanya AI tentang repo…");
        cancelReply();
        hideMentions();
        focusInput(true);
    }

    private void exitAiMode() {
        aiMode = false;
        aiMsgs.clear();
        aiAdapter.notifyDataSetChanged();
        list.setAdapter(adapter);
        adapter.notifyDataSetChanged();
        input.setHint("Pesan…");
        list.setSelection(Math.max(0, msgs.size() - 1));
        ui.removeCallbacks(presenceTick);
        ui.post(presenceTick);
    }

    /** Kirim pertanyaan ke AI (konteks repo dibaca server). */
    private void aiSend() {
        final String text = input.getText().toString().trim();
        if (text.isEmpty()) return;
        send.setEnabled(false);
        aiMsgs.add(new AiMsg("user", text));
        aiAdapter.notifyDataSetChanged();
        list.setSelection(aiMsgs.size() - 1);
        editing = true;
        input.setText("");
        editing = false;
        task(false, () -> send.setEnabled(true),
                () -> Api.aiChat(aiOwner, aiRepo, text, aiMsgs, null),
                res -> {
                    aiMsgs.add(new AiMsg("ai", res.answer));
                    aiAdapter.notifyDataSetChanged();
                    list.setSelection(aiMsgs.size() - 1);
                });
    }

    /** Adapter baris obrolan AI (dibangun programatik — tanpa XML baru). */
    private class AiAdapter extends ArrayAdapter<AiMsg> {
        AiAdapter() {
            super(ChatActivity.this, 0, aiMsgs);
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            AiMsg m = getItem(position);
            LinearLayout row = new LinearLayout(ChatActivity.this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            boolean mine = "user".equals(m.role);
            row.setGravity(mine ? Gravity.END : Gravity.START);
            TextView bubble = new TextView(ChatActivity.this);
            bubble.setText(m.text);
            bubble.setTextSize(14f);
            bubble.setTextColor(getColor(mine ? R.color.white : R.color.ink));
            bubble.setBackgroundResource(mine ? R.drawable.bg_msg_me : R.drawable.bg_msg_other);
            int pad = dp(10);
            bubble.setPadding(pad, pad / 2 + dp(2), pad, pad / 2 + dp(2));
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            blp.setMargins(mine ? dp(48) : 0, dp(4), mine ? 0 : dp(48), dp(4));
            row.addView(bubble, blp);
            row.setOnLongClickListener(v -> {
                android.content.ClipboardManager cm = (android.content.ClipboardManager)
                        getSystemService(android.content.Context.CLIPBOARD_SERVICE);
                cm.setPrimaryClip(android.content.ClipData.newPlainText("ai", m.text));
                toast("Disalin");
                return true;
            });
            return row;
        }
    }

    private class ChatAdapter extends ArrayAdapter<ChatMsg> {
        ChatAdapter() {
            super(ChatActivity.this, 0, msgs);
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            View v = convertView != null ? convertView
                    : getLayoutInflater().inflate(R.layout.item_chat, parent, false);
            ChatMsg m = msgs.get(position);
            boolean mine = m.user.equalsIgnoreCase(Api.userLogin());

            // geser kanan = balas pesan ini
            SwipeReplyLayout rowView = (SwipeReplyLayout) v;
            rowView.setOnSwipeRight(() -> startReply(m));
            // pesan sendiri nempel di KANAN, pesan orang lain di kiri
            // (layout_gravity di LinearLayout horizontal tidak menggeser ke kanan, jadi pakai gravity root)
            rowView.setGravity(mine ? Gravity.END : Gravity.START);

            View avatarBox = v.findViewById(R.id.avatarBox);
            TextView avatarTxt = v.findViewById(R.id.avatarTxt);
            ImageView avatarImg = v.findViewById(R.id.avatarImg);
            LinearLayout bubble = v.findViewById(R.id.bubble);
            TextView quote = v.findViewById(R.id.quote);
            TextView who = v.findViewById(R.id.who);
            TextView text = v.findViewById(R.id.text);
            TextView time = v.findViewById(R.id.time);

            // avatar cuma buat pesan orang lain (punya profile: bisa di-tap)
            avatarBox.setVisibility(mine ? View.GONE : View.VISIBLE);
            if (!mine) {
                setAvatar(avatarTxt, avatarImg, m);
                avatarBox.setOnClickListener(x -> showProfile(m));
            } else {
                avatarBox.setOnClickListener(null);
            }

            // kutipan pesan yang dibalas
            if (m.replyTo != null) {
                quote.setVisibility(View.VISIBLE);
                quote.setText("↩ @" + m.replyTo.user + ": " + m.replyTo.text);
                quote.setTextColor(getColor(mine ? R.color.gray : R.color.ink_soft));
                quote.setOnClickListener(x -> scrollToMsg(m.replyTo.id));
            } else {
                quote.setVisibility(View.GONE);
                quote.setOnClickListener(null);
            }

            who.setText(mine ? "Kamu" : "@" + m.user);
            who.setOnClickListener(x -> showProfile(m));
            text.setText(highlight(m.text, mine));
            // PERBAIKAN: tap biasa di pesan TIDAK memicu balas lagi (dulu sering kebalas
            // nggak sengaja pas cuma mau baca). Balas cukup lewat GESER KANAN pesan atau
            // TAHAN pesan -> menu Balas / Salin / Tag.
            text.setTextIsSelectable(false);
            View.OnLongClickListener menuLong = x -> { msgMenu(m); return true; };
            for (View t : new View[]{bubble, text, time}) {
                t.setOnClickListener(null);
                t.setOnLongClickListener(menuLong);
            }
            time.setText(clock.format(new Date(m.ts)));

            int fg = getColor(mine ? R.color.white : R.color.ink);
            bubble.setBackgroundResource(mine ? R.drawable.bg_msg_me : R.drawable.bg_msg_other);
            who.setTextColor(getColor(mine ? R.color.gray : R.color.accent));
            text.setTextColor(fg);
            time.setTextColor(getColor(mine ? R.color.gray : R.color.ink_soft));

            LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) bubble.getLayoutParams();
            lp.gravity = Gravity.TOP;
            lp.setMarginStart(mine ? dp(48) : 0);
            lp.setMarginEnd(mine ? 0 : dp(48));
            bubble.setLayoutParams(lp);
            return v;
        }
    }
}
