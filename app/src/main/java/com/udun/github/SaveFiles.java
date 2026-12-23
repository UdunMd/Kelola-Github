package com.udun.github;

import android.content.ContentValues;
import android.content.Context;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;

/** Simpan file (bytes) ke folder Download: Android 10+ lewat MediaStore,
 *  di bawahnya ke folder app (getExternalFilesDir). Dipakai Backup Repo & Release. */
final class SaveFiles {

    private SaveFiles() {}

    static String save(Context c, String fileName, byte[] data, String mime) throws Exception {
        if (Build.VERSION.SDK_INT >= 29) {
            ContentValues cv = new ContentValues();
            cv.put(MediaStore.Downloads.DISPLAY_NAME, fileName);
            cv.put(MediaStore.Downloads.MIME_TYPE, mime == null ? "application/octet-stream" : mime);
            cv.put(MediaStore.Downloads.IS_PENDING, 1);
            android.net.Uri uri = c.getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv);
            if (uri == null) throw new Exception("Ga bisa bikin file di folder Download");
            try {
                try (OutputStream o = c.getContentResolver().openOutputStream(uri)) {
                    if (o == null) throw new Exception("Ga bisa nulis ke folder Download");
                    o.write(data);
                }
                cv.clear();
                cv.put(MediaStore.Downloads.IS_PENDING, 0);
                c.getContentResolver().update(uri, cv, null, null);
            } catch (Exception e) {
                try { c.getContentResolver().delete(uri, null, null); } catch (Exception ignored) { }
                throw e;
            }
            return "Download/" + fileName;
        }
        File dir = c.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS);
        if (dir == null) dir = c.getFilesDir();
        dir.mkdirs();
        File f = new File(dir, fileName);
        try (FileOutputStream o = new FileOutputStream(f)) {
            o.write(data);
        }
        return f.getAbsolutePath();
    }
}
