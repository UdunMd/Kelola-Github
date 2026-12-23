package com.udun.github;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.content.pm.SigningInfo;
import android.os.Build;
import android.util.Base64;

import java.security.MessageDigest;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * Nilai rahasia (alamat server, kunci tanda tangan) disimpan TERENKRIPSI di APK.
 * Kuncinya diturunkan dari sertifikat penanda tangan APK: APK yang di-repack / ditandatangani
 * ulang orang lain otomatis ga bisa membuka nilainya, dan `strings`/decompiler cuma lihat blob acak.
 * Blob dibuat dengan tools/seal.py.
 */
public final class Seal {

    private Seal() {}

    /** SHA-256 sertifikat penanda tangan app yang sedang jalan (sama dengan fingerprint keytool). */
    @SuppressWarnings("deprecation")
    public static byte[] certDigest(Context ctx) {
        return certDigest(ctx, null);
    }

    /** Versi dengan path APK lain (dipakai Updater buat cek tanda tangan APK update). */
    @SuppressWarnings("deprecation")
    public static byte[] certDigest(Context ctx, String pkgPath) {
        try {
            PackageManager pm = ctx.getPackageManager();
            byte[] bytes = null;
            if (Build.VERSION.SDK_INT >= 28) {
                PackageInfo info = pkgPath == null
                        ? pm.getPackageInfo(ctx.getPackageName(), PackageManager.GET_SIGNING_CERTIFICATES)
                        : pm.getPackageArchiveInfo(pkgPath, PackageManager.GET_SIGNING_CERTIFICATES);
                SigningInfo si = info == null ? null : info.signingInfo;
                if (si != null) {
                    Signature[] signers = si.getApkContentsSigners();
                    if (signers != null && signers.length > 0) bytes = signers[0].toByteArray();
                }
            } else {
                PackageInfo info = pkgPath == null
                        ? pm.getPackageInfo(ctx.getPackageName(), PackageManager.GET_SIGNATURES)
                        : pm.getPackageArchiveInfo(pkgPath, PackageManager.GET_SIGNATURES);
                if (info != null && info.signatures != null && info.signatures.length > 0) {
                    bytes = info.signatures[0].toByteArray();
                }
            }
            if (bytes == null) return null;
            return MessageDigest.getInstance("SHA-256").digest(bytes);
        } catch (Exception e) {
            return null;
        }
    }

    /** Buka blob base64(iv12 | ciphertext+tag). Return null kalau APK bukan APK asli kita. */
    public static String open(Context ctx, String blob) {
        try {
            byte[] cert = certDigest(ctx);
            if (cert == null) return null;
            byte[] prefix = "udun|".getBytes(java.nio.charset.StandardCharsets.UTF_8);
            byte[] k = new byte[prefix.length + cert.length];
            System.arraycopy(prefix, 0, k, 0, prefix.length);
            System.arraycopy(cert, 0, k, prefix.length, cert.length);
            byte[] key = MessageDigest.getInstance("SHA-256").digest(k);
            byte[] raw = Base64.decode(blob, Base64.NO_WRAP);
            if (raw.length < 29) return null;
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.DECRYPT_MODE, new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, raw, 0, 12));
            byte[] pt = c.doFinal(raw, 12, raw.length - 12);
            return new String(pt, java.nio.charset.StandardCharsets.UTF_8);
        } catch (Exception e) {
            return null;
        }
    }
}
