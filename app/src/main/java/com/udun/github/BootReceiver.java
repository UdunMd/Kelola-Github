package com.udun.github;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** HP baru nyala / aplikasi baru di-update -> jadwalkan lagi pemantau Chat Global kalau masih login. */
public class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context ctx, Intent intent) {
        try {
            Api.init(ctx);
            if (Api.loggedIn()) WatchJob.schedule(ctx.getApplicationContext());
        } catch (Exception ignored) { /* abaikan */ }
    }
}
