package com.udun.github;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.os.Build;
import android.os.Debug;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * Pemeriksaan lingkungan saat runtime. Tujuannya mempersulit scraping otomatis:
 * debugger, hooking (Frida / Xposed), emulator, dan perangkat root biasanya dipakai
 * untuk menyadap trafik atau mengotomatisasi aplikasi.
 *
 * Ini PENGHALANG, bukan tembok: penyerang yang cukup ahli bisa mengakalinya. Pertahanan
 * utamanya tetap di server (tanda tangan HMAC, kunci device, rate limit).
 */
public final class Guard {

    /** Alasan pertama yang terdeteksi, atau null kalau lingkungan bersih. Hasil di-cache setelah pemeriksaan penuh. */
    public static volatile String tripped = null;

    private static volatile boolean fullDone = false;

    private static final String[] HOOK_MARKERS = {
        "frida-agent", "frida-gadget", "gum-js-loop", "linjector", "lsposed", "edxposed",
    };

    private static final String[] SU_PATHS = {
        "/system/bin/su", "/system/xbin/su", "/sbin/su", "/system/su", "/su/bin/su",
        "/data/local/xbin/su", "/data/local/bin/su", "/system/sd/xbin/su",
        "/system/app/Superuser.apk",
    };

    private Guard() {}

    /** Pemeriksaan murah (aman di main thread): dipanggil tiap onResume. */
    public static String quick(Context ctx) {
        if (tripped != null) return tripped;
        String r = debuggerCheck(ctx);
        if (r == null) r = hookCheck();
        if (r == null) r = rootCheck();
        if (r == null) r = emulatorCheck();
        if (r != null) tripped = r;
        return r;
    }

    /** Pemeriksaan penuh termasuk port Frida (socket) -> HARUS di background thread. */
    public static String full(Context ctx) {
        String q = quick(ctx);
        if (q != null) return q;
        if (fullDone) return null;
        String r = (Config.BLOCK_HOOKS && fridaPortOpen()) ? "hook" : null;
        if (r != null) tripped = r;
        else fullDone = true;
        return r;
    }

    /* ------------------------------ debugger ------------------------------ */

    private static String debuggerCheck(Context ctx) {
        if (!Config.BLOCK_DEBUGGER) return null;
        boolean debuggableBuild = (ctx.getApplicationInfo().flags & ApplicationInfo.FLAG_DEBUGGABLE) != 0;
        // Build debug (mis. dari AndroidIDE) tidak diblok; debugger yang benar-benar menempel tetap diblok di rilis.
        if (!debuggableBuild && (Debug.isDebuggerConnected() || Debug.waitingForDebugger())) return "debugger";
        // TracerPid != 0 -> ada proses yang ptrace app ini (gdb, strace, frida-trace).
        try (BufferedReader br = new BufferedReader(new FileReader("/proc/self/status"))) {
            String line;
            while ((line = br.readLine()) != null) {
                if (line.startsWith("TracerPid:")) {
                    String v = line.substring(line.indexOf(':') + 1).trim();
                    if (!v.equals("0")) return "tracer";
                }
            }
        } catch (IOException ignored) { }
        return null;
    }

    /* ------------------------------- hooking ------------------------------ */

    private static String hookCheck() {
        if (!Config.BLOCK_HOOKS) return null;
        try { Class.forName("de.robv.android.xposed.XposedBridge"); return "xposed"; } catch (Throwable ignored) { }
        try (BufferedReader br = new BufferedReader(new FileReader("/proc/self/maps"))) {
            List<String> markers = Arrays.asList(HOOK_MARKERS);
            String line;
            while ((line = br.readLine()) != null) {
                String low = line.toLowerCase(Locale.ROOT);
                for (String m : markers) {
                    if (low.contains(m)) return "hook";
                }
            }
        } catch (IOException ignored) { }
        return null;
    }

    private static boolean fridaPortOpen() {
        for (int port : new int[]{27042, 27043}) {
            try (Socket s = new Socket()) {
                s.connect(new InetSocketAddress("127.0.0.1", port), 150);
                return true;
            } catch (Exception ignored) { }
        }
        return false;
    }

    /* --------------------------------- root -------------------------------- */

    private static String rootCheck() {
        if (!Config.BLOCK_ROOT) return null;
        for (String p : SU_PATHS) {
            if (new File(p).exists()) return "root";
        }
        return null;
    }

    /* ------------------------------- emulator ------------------------------ */

    private static String emulatorCheck() {
        if (!Config.BLOCK_EMULATOR) return null;
        String fp = safeLower(Build.FINGERPRINT);
        String hw = safeLower(Build.HARDWARE);
        String model = safeLower(Build.MODEL);
        String prod = safeLower(Build.PRODUCT);
        String man = safeLower(Build.MANUFACTURER);
        boolean hit = fp.startsWith("generic") || fp.contains("emulator") ||
            hw.contains("goldfish") || hw.contains("ranchu") || hw.contains("vbox") ||
            model.contains("emulator") || model.contains("android sdk built for") ||
            prod.contains("sdk_gphone") || prod.contains("vbox") || prod.contains("emulator") ||
            man.contains("genymotion");
        return hit ? "emulator" : null;
    }

    private static String safeLower(String s) {
        return s == null ? "" : s.toLowerCase(Locale.ROOT);
    }
}
