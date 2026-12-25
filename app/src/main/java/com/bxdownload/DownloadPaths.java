package com.bxdownload;

import android.content.Context;
import android.os.Environment;

import java.io.File;

/** 下载过程的临时文件放在应用自己的目录里（不需要任何存储权限）。 */
public final class DownloadPaths {
    private DownloadPaths() {}

    public static File dir(Context ctx) {
        File d = ctx.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS);
        if (d == null) d = new File(ctx.getFilesDir(), "Download");
        if (!d.exists()) d.mkdirs();
        return d;
    }
}