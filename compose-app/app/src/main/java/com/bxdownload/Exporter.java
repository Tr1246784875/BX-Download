package com.bxdownload;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;

import com.bxdownload.engine.Util;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

/** 把下载好的文件放进系统「下载」文件夹下的 BX下载 子文件夹（文件管理、相册、微信都能直接看到）。 */
public final class Exporter {
    private Exporter() {}

    /** 系统「下载」目录下专门存放本软件下载文件的子文件夹名。 */
    public static final String SUBFOLDER = "BX下载";

    public static class Result {
        public final String uri;   // Android 10+：content:// 地址；否则为 null
        public final String path;  // Android 8/9：公共下载目录里的绝对路径
        public final String note;  // 给界面显示的一句话

        public Result(String uri, String path, String note) {
            this.uri = uri;
            this.path = path;
            this.note = note;
        }
    }

    public static Result export(Context ctx, File src, String displayName) throws IOException {
        if (src == null || !src.exists()) throw new IOException("下载的临时文件不存在");

        if (Build.VERSION.SDK_INT >= 29) {
            // Android 10+：通过 MediaStore 写入公共「下载」目录，不需要存储权限
            ContentResolver cr = ctx.getContentResolver();
            ContentValues v = new ContentValues();
            v.put(MediaStore.MediaColumns.DISPLAY_NAME, displayName);
            v.put(MediaStore.MediaColumns.MIME_TYPE, Util.guessMime(displayName));
            v.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/" + SUBFOLDER + "/");
            v.put(MediaStore.MediaColumns.IS_PENDING, 1);
            Uri uri;
            try {
                uri = cr.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v);
            } catch (Exception e) {
                throw new IOException("无法写入系统「下载」文件夹：" + e.getMessage());
            }
            if (uri == null) throw new IOException("无法在系统「下载」文件夹里创建文件");

            boolean ok = false;
            try (InputStream in = new FileInputStream(src)) {
                OutputStream raw = cr.openOutputStream(uri);
                if (raw == null) throw new IOException("无法写入系统「下载」文件夹");
                try (OutputStream out = raw) {
                    byte[] buf = new byte[256 * 1024];
                    int n;
                    while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                    out.flush();
                }
                ok = true;
            } catch (Exception e) {
                try {
                    cr.delete(uri, null, null);
                } catch (Exception ignore) {
                }
                throw new IOException(e.getMessage() == null ? e.toString() : e.getMessage());
            } finally {
                if (ok) {
                    ContentValues done = new ContentValues();
                    done.put(MediaStore.MediaColumns.IS_PENDING, 0);
                    try {
                        cr.update(uri, done, null, null);
                    } catch (Exception ignore) {
                    }
                }
            }

            String finalName = displayName;
            try (Cursor c = cr.query(uri, new String[]{MediaStore.MediaColumns.DISPLAY_NAME}, null, null, null)) {
                if (c != null && c.moveToFirst()) {
                    String s = c.getString(0);
                    if (s != null && !s.isEmpty()) finalName = s;
                }
            } catch (Exception ignore) {
            }
            // 保留应用目录里的这份副本：系统「下载」文件夹里的是 MediaStore 的 content:// 地址，
            // 别的 App 没有读权限打不开，所以点「打开」时改由自家的 FileServeProvider 把这份副本临时借出去。
            return new Result(uri.toString(), null, "已保存到 系统「下载」/" + SUBFOLDER + "：" + finalName);
        }

        // Android 8/9：直接复制到公共下载目录（需要 WRITE_EXTERNAL_STORAGE 权限）
        File pub = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), SUBFOLDER);
        if (!pub.exists()) pub.mkdirs();
        int dot = displayName.lastIndexOf('.');
        String base = dot > 0 ? displayName.substring(0, dot) : displayName;
        String ext = dot > 0 ? displayName.substring(dot) : "";
        File dst = new File(pub, displayName);
        int k = 1;
        while (dst.exists()) {
            dst = new File(pub, base + " (" + k + ")" + ext);
            k++;
        }
        try (InputStream in = new FileInputStream(src); OutputStream out = new FileOutputStream(dst)) {
            byte[] buf = new byte[256 * 1024];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        } catch (IOException e) {
            //noinspection ResultOfMethodCallIgnored
            dst.delete();
            throw new IOException(e.getMessage() == null ? e.toString() : e.getMessage());
        }
        // 这个版本系统保留应用目录里的副本，用于“打开”
        return new Result(null, dst.getAbsolutePath(), "已保存到 系统「下载」/" + SUBFOLDER + "：" + dst.getName());
    }
}