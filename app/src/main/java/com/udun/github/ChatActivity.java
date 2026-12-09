package com.udun.github;

import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

import androidx.annotation.Nullable;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.Locale;

/** Chat global: satu ruang obrolan buat semua pengguna Udun Github (polling tiap ~2.5 detik). */
public class ChatActivity extends BaseActivity {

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

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            if (!polling) return;
            fetch();
            ui.postDelayed(this, 2500);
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
        adapter = new ChatAdapter();
        list.setAdapter(adapter);

        findViewById(R.id.backBtn).setOnClickListener(v -> finish());
        send.setOnClickListener(v -> sendNow());
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (!Api.loggedIn()) return;
        polling = true;
        ui.removeCallbacks(tick);
        ui.post(tick);
    }

    @Override
    protected void onPause() {
        polling = false;
        ui.removeCallbacks(tick);
        super.onPause();
    }

    private void fetch() {
        if (fetching) return;
        fetching = true;
        POOL.execute(() -> {
            try {
                final ChatPage page = Api.chat(lastId);
                runOnUiThread(() -> {
                    fetching = false;
                    if (isFinishing() || isDestroyed()) return;
                    online.setText("● " + page.online + " online");
                    if (!page.messages.isEmpty()) {
                        boolean stick = list.getLastVisiblePosition() >= msgs.size() - 2;
                        for (ChatMsg m : page.messages) {
                            if (m.id > lastId) {
                                msgs.add(m);
                                lastId = m.id;
                            }
                        }
                        adapter.notifyDataSetChanged();
                        if (stick) list.setSelection(msgs.size() - 1);
                    }
                    empty.setVisibility(msgs.isEmpty() ? View.VISIBLE : View.GONE);
                });
            } catch (final Exception e) {
                runOnUiThread(() -> {
                    fetching = false;
                    if (isFinishing() || isDestroyed()) return;
                    if (e instanceof ApiException && ((ApiException) e).authLost()) onError(e);
                    // lainnya: diam-diam coba lagi
                });
            }
        });
    }

    private void sendNow() {
        final String text = input.getText().toString().trim();
        if (text.isEmpty()) return;
        send.setEnabled(false);
        task(false, () -> send.setEnabled(true),
                () -> {
                    Api.sendChat(text);
                    return null;
                },
                x -> {
                    send.setEnabled(true);
                    input.setText("");
                    fetch();
                });
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density);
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
            LinearLayout bubble = v.findViewById(R.id.bubble);
            TextView who = v.findViewById(R.id.who);
            TextView text = v.findViewById(R.id.text);
            TextView time = v.findViewById(R.id.time);

            who.setText(mine ? "Kamu" : "@" + m.user);
            text.setText(m.text);
            time.setText(clock.format(new Date(m.ts)));

            int fg = getColor(mine ? R.color.white : R.color.ink);
            bubble.setBackgroundResource(mine ? R.drawable.bg_msg_me : R.drawable.bg_msg_other);
            who.setTextColor(getColor(mine ? R.color.gray : R.color.accent));
            text.setTextColor(fg);
            time.setTextColor(getColor(mine ? R.color.gray : R.color.ink_soft));

            LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) bubble.getLayoutParams();
            lp.gravity = mine ? Gravity.END : Gravity.START;
            bubble.setLayoutParams(lp);
            bubble.requestLayout();
            return v;
        }
    }
}
