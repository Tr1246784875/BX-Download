package com.bxdownload;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.os.Build;

import com.bxdownload.engine.DownloadTask;
import com.bxdownload.compose.R;

import java.util.concurrent.atomic.AtomicInteger;

/** 完成 / 失败提醒通知。下载中的常驻通知在 DownloadService 里。 */
public final class Notifier {
    public static final String CHANNEL_ID = "xldl_status";
    private static final AtomicInteger SEQ = new AtomicInteger(1002);

    private Notifier() {}

    public static void ensureChannel(Context ctx) {
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm == null) return;
            NotificationChannel ch = new NotificationChannel(
                    CHANNEL_ID, "下载进度与完成提醒", NotificationManager.IMPORTANCE_LOW);
            ch.setDescription("下载中的进度条，以及下载完成 / 失败提醒");
            nm.createNotificationChannel(ch);
        }
    }

    private static PendingIntent openApp(Context ctx) {
        Intent i = new Intent(ctx, com.bxdownload.compose.MainActivity.class);
        i.addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        return PendingIntent.getActivity(ctx, 1, i, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    @SuppressWarnings("deprecation")
    private static void post(Context ctx, int id, Notification.Builder b) {
        try {
            ensureChannel(ctx);
            NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null) nm.notify(id, b.build());
        } catch (Throwable ignore) {
        }
    }

    public static void notifyDone(Context ctx, DownloadTask t, boolean exported) {
        String name = t.filename == null || t.filename.isEmpty() ? "文件" : t.filename;
        String title = exported ? "下载完成：" + name : "下载完成（文件在软件目录）：" + name;
        String text = t.exportNote == null || t.exportNote.isEmpty() ? "点这里查看" : t.exportNote;
        Notification.Builder b = new Notification.Builder(ctx, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_stat_download)
                .setContentTitle(title)
                .setContentText(text)
                .setAutoCancel(true)
                .setContentIntent(openApp(ctx));
        if (Build.VERSION.SDK_INT >= 26) b.setTimeoutAfter(24L * 3600 * 1000);
        post(ctx, SEQ.getAndIncrement(), b);
    }

    public static void notifyUpdateReady(Context ctx, DownloadTask t) {
        Notification.Builder b = new Notification.Builder(ctx, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_stat_download)
                .setContentTitle("BX下载更新包已下载完成")
                .setContentText("点这里返回软件并安装更新")
                .setAutoCancel(true)
                .setContentIntent(openApp(ctx));
        if (Build.VERSION.SDK_INT >= 26) b.setTimeoutAfter(24L * 3600 * 1000);
        post(ctx, SEQ.getAndIncrement(), b);
    }

    public static void notifyUpdateFailed(Context ctx, DownloadTask t) {
        String err = t.error == null || t.error.isEmpty() ? "未知错误" : t.error;
        Notification.Builder b = new Notification.Builder(ctx, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_stat_download)
                .setContentTitle("BX下载更新下载失败")
                .setContentText(err)
                .setStyle(new Notification.BigTextStyle().bigText(err))
                .setAutoCancel(true)
                .setContentIntent(openApp(ctx));
        post(ctx, SEQ.getAndIncrement(), b);
    }

    public static void notifyFailed(Context ctx, DownloadTask t) {
        String name = t.filename == null || t.filename.isEmpty() ? "下载任务" : t.filename;
        String err = t.error == null || t.error.isEmpty() ? "未知错误" : t.error;
        Notification.Builder b = new Notification.Builder(ctx, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_stat_download)
                .setContentTitle("下载失败：" + name)
                .setContentText(err)
                .setStyle(new Notification.BigTextStyle().bigText(err))
                .setAutoCancel(true)
                .setContentIntent(openApp(ctx));
        post(ctx, SEQ.getAndIncrement(), b);
    }
}