package com.udun.github;

import android.app.Activity;
import android.os.Handler;
import android.os.Looper;

import com.discord.socialsdk.DiscordSocialSdkInit;

/** Status "Playing" di profil Discord (aplikasi Discord harus terpasang dan login di HP ini). */
final class DiscordPresence {

    private static final Handler HANDLER = new Handler(Looper.getMainLooper());
    private static boolean loaded;
    private static boolean looping;
    private static long lastUpdate;

    private static final Runnable LOOP = new Runnable() {
        @Override
        public void run() {
            nativeRunCallbacks();
            HANDLER.postDelayed(this, 500);
        }
    };

    static void start(Activity activity) {
        try {
            DiscordSocialSdkInit.setEngineActivity(activity);
            if (!loaded) {
                System.loadLibrary("udundiscord");
                loaded = true;
            }
            long now = System.currentTimeMillis();
            if (lastUpdate == 0 || now - lastUpdate > 30000) {
                lastUpdate = now;
                nativeStart();
            }
            if (!looping) {
                looping = true;
                HANDLER.post(LOOP);
            }
        } catch (Throwable ignored) {
            // HP/ABI tidak didukung: app tetap jalan tanpa status Discord
        }
    }

    private static native void nativeStart();

    private static native void nativeRunCallbacks();
}
