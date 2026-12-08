package com.udun.github

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.util.Base64
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Nilai rahasia (alamat server, kunci tanda tangan) disimpan TERENKRIPSI di APK.
 * Kuncinya diturunkan dari sertifikat penanda tangan APK: APK yang di-repack / ditandatangani
 * ulang orang lain otomatis ga bisa membuka nilainya, dan `strings`/decompiler cuma lihat blob acak.
 * Blob dibuat dengan tools/seal.py.
 */
object Seal {

    /** SHA-256 sertifikat penanda tangan app yang sedang jalan (sama dengan fingerprint keytool). */
    @Suppress("DEPRECATION")
    fun certDigest(ctx: Context, pkgPath: String? = null): ByteArray? = try {
        val pm = ctx.packageManager
        val bytes: ByteArray? = if (Build.VERSION.SDK_INT >= 28) {
            val info = if (pkgPath == null)
                pm.getPackageInfo(ctx.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
            else pm.getPackageArchiveInfo(pkgPath, PackageManager.GET_SIGNING_CERTIFICATES)
            info?.signingInfo?.apkContentsSigners?.firstOrNull()?.toByteArray()
        } else {
            val info = if (pkgPath == null)
                pm.getPackageInfo(ctx.packageName, PackageManager.GET_SIGNATURES)
            else pm.getPackageArchiveInfo(pkgPath, PackageManager.GET_SIGNATURES)
            info?.signatures?.firstOrNull()?.toByteArray()
        }
        if (bytes == null) null else MessageDigest.getInstance("SHA-256").digest(bytes)
    } catch (e: Exception) { null }

    /** Buka blob base64(iv12 | ciphertext+tag). Return null kalau APK bukan APK asli kita. */
    fun open(ctx: Context, blob: String): String? = try {
        val cert = certDigest(ctx) ?: return null
        val key = MessageDigest.getInstance("SHA-256").digest("udun|".toByteArray() + cert)
        val raw = Base64.decode(blob, Base64.NO_WRAP)
        if (raw.size < 29) return null
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, raw, 0, 12))
        String(c.doFinal(raw, 12, raw.size - 12), Charsets.UTF_8)
    } catch (e: Exception) { null }
}
