package com.udun.github;

import android.Manifest;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;

import androidx.core.app.NotificationCompat;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Kirim notifikasi Android tiap ada pesan baru di Chat Global (termasuk di-@tag / pesannya dibalas).
 * Id notif diingat di memori supaya ga dobel antar halaman (beranda + chat).
 * NOTIF HANYA MUNCUL PAS APP SEDANG DITUTUP / DI LATAR BELAKANG (kayak WA): app lagi dibuka ->
 * pesan kelihatan di layar, jadi banner munculan (heads-up) yang nempel di atas app dihapus.
 */
final class ChatNotifs {

    private static final String CHANNEL = "chat_global_v2";
    private static final Set<Long> shown = new HashSet<>();

    private ChatNotifs() {}

    static void deliver(Context ctx, List<ChatNotif> ns) {
        if (ns == null || ns.isEmpty()) return;
        // App lagi tampil di layar -> jangan ganggu pake banner (pesan/notifnya diambil
        // halaman yang lagi buka). Notifikasi tetap jalan normal pas app ditutup.
        if (BaseActivity.visible > 0) return;
        NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return;
        if (Build.VERSION.SDK_INT >= 33
                && ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            return; // belum dikasih izin -> cukup kelihatan di dalam chat
        }
        if (Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(new NotificationChannel(CHANNEL,
                    "Chat Global", NotificationManager.IMPORTANCE_HIGH));
        }
        // Banyak sekaligus (HP baru nyala) -> tampilkan 8 terbaru saja.
        int from = Math.max(0, ns.size() - 8);
        for (ChatNotif n : ns.subList(from, ns.size())) {
            if (!shown.add(n.id)) continue; // udah pernah muncul
            String title;
            if (n.title != null && !n.title.isEmpty()) {
                // Judul khusus dari server (mis. notif webhook repo: "GitHub · Issue #12").
                title = n.title;
            } else if ("reply".equals(n.kind)) {
                title = "@" + n.from + " membalas pesanmu";
            } else if ("tag".equals(n.kind)) {
                title = "@" + n.from + " men-tag kamu";
            } else {
                title = "@" + n.from + " di Chat Global";
            }
            Intent open = new Intent(ctx, ChatActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            PendingIntent pi = PendingIntent.getActivity(ctx, (int) (n.id % 100000), open,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            try {
                nm.notify((int) (n.id % 100000), new NotificationCompat.Builder(ctx, CHANNEL)
                        .setSmallIcon(R.drawable.ic_chat)
                        .setContentTitle(title)
                        .setContentText(n.text)
                        .setStyle(new NotificationCompat.BigTextStyle().bigText(n.text))
                        .setCategory(NotificationCompat.CATEGORY_MESSAGE)
                        .setPriority(NotificationCompat.PRIORITY_HIGH)
                        .setDefaults(NotificationCompat.DEFAULT_ALL)
                        .setWhen(n.ts > 0 ? n.ts : System.currentTimeMillis())
                        .setContentIntent(pi)
                        .setAutoCancel(true)
                        .build());
            } catch (Exception ignored) { /* device aneh / notif dimatikan */ }
        }
    }
}
