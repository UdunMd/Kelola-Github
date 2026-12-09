package com.udun.github

import android.content.Context
import android.content.pm.ApplicationInfo
import android.os.Build
import android.os.Debug
import java.io.File
import java.net.InetSocketAddress
import java.net.Socket

/**
 * Pemeriksaan lingkungan saat runtime. Tujuannya mempersulit scraping otomatis:
 * debugger, hooking (Frida / Xposed), emulator, dan perangkat root biasanya dipakai
 * untuk menyadap trafik atau mengotomatisasi aplikasi.
 *
 * Ini PENGHALANG, bukan tembok: penyerang yang cukup ahli bisa mengakalinya. Pertahanan
 * utamanya tetap di server (tanda tangan HMAC, kunci device, rate limit).
 */
object Guard {

    /** Alasan pertama yang terdeteksi, atau null kalau lingkungan bersih. Hasil di-cache setelah pemeriksaan penuh. */
    @Volatile var tripped: String? = null
        private set

    @Volatile private var fullDone = false

    /** Pemeriksaan murah (aman di main thread): dipanggil tiap onResume. */
    fun quick(ctx: Context): String? {
        tripped?.let { return it }
        val r = debuggerCheck(ctx) ?: hookCheck() ?: rootCheck() ?: emulatorCheck()
        if (r != null) tripped = r
        return r
    }

    /** Pemeriksaan penuh termasuk port Frida (socket) -> HARUS di background thread. */
    fun full(ctx: Context): String? {
        quick(ctx)?.let { return it }
        if (fullDone) return null
        val r = if (Config.BLOCK_HOOKS && fridaPortOpen()) "hook" else null
        if (r != null) tripped = r else fullDone = true
        return r
    }

    /* ------------------------------ debugger ------------------------------ */

    private fun debuggerCheck(ctx: Context): String? {
        if (!Config.BLOCK_DEBUGGER) return null
        val debuggableBuild = (ctx.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
        // Build debug (mis. dari AndroidIDE) tidak diblok; debugger yang benar-benar menempel tetap diblok di rilis.
        if (!debuggableBuild && (Debug.isDebuggerConnected() || Debug.waitingForDebugger())) return "debugger"
        // TracerPid != 0 -> ada proses yang ptrace app ini (gdb, strace, frida-trace).
        try {
            File("/proc/self/status").useLines { lines ->
                lines.firstOrNull { it.startsWith("TracerPid:") }?.let {
                    if (it.substringAfter(':').trim() != "0") return "tracer"
                }
            }
        } catch (_: Exception) { }
        return null
    }

    /* ------------------------------- hooking ------------------------------ */

    private val HOOK_MARKERS = listOf(
        "frida-agent", "frida-gadget", "gum-js-loop", "linjector", "lsposed", "edxposed",
    )

    private fun hookCheck(): String? {
        if (!Config.BLOCK_HOOKS) return null
        try { Class.forName("de.robv.android.xposed.XposedBridge"); return "xposed" } catch (_: Throwable) { }
        try {
            File("/proc/self/maps").useLines { lines ->
                for (l in lines) {
                    val low = l.lowercase()
                    if (HOOK_MARKERS.any { m -> low.contains(m) }) return "hook"
                }
            }
        } catch (_: Exception) { }
        return null
    }

    private fun fridaPortOpen(): Boolean {
        for (port in intArrayOf(27042, 27043)) {
            try {
                Socket().use { s ->
                    s.connect(InetSocketAddress("127.0.0.1", port), 150)
                    return true
                }
            } catch (_: Exception) { }
        }
        return false
    }

    /* --------------------------------- root -------------------------------- */

    private val SU_PATHS = listOf(
        "/system/bin/su", "/system/xbin/su", "/sbin/su", "/system/su", "/su/bin/su",
        "/data/local/xbin/su", "/data/local/bin/su", "/system/sd/xbin/su",
        "/system/app/Superuser.apk",
    )

    private fun rootCheck(): String? {
        if (!Config.BLOCK_ROOT) return null
        if (SU_PATHS.any { File(it).exists() }) return "root"
        return null
    }

    /* ------------------------------- emulator ------------------------------ */

    private fun emulatorCheck(): String? {
        if (!Config.BLOCK_EMULATOR) return null
        val fp = Build.FINGERPRINT.orEmpty().lowercase()
        val hw = Build.HARDWARE.orEmpty().lowercase()
        val model = Build.MODEL.orEmpty().lowercase()
        val prod = Build.PRODUCT.orEmpty().lowercase()
        val man = Build.MANUFACTURER.orEmpty().lowercase()
        val hit = fp.startsWith("generic") || fp.contains("emulator") ||
            hw.contains("goldfish") || hw.contains("ranchu") || hw.contains("vbox") ||
            model.contains("emulator") || model.contains("android sdk built for") ||
            prod.contains("sdk_gphone") || prod.contains("vbox") || prod.contains("emulator") ||
            man.contains("genymotion")
        return if (hit) "emulator" else null
    }
}
