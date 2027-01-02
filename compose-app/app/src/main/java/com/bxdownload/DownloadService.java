package com.bxdownload;

import android.app.Notification;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;

import com.bxdownload.engine.DownloadTask;
import com.bxdownload.compose.R;
import com.bxdownload.engine.Util;

import java.util.Locale;

/** 前台服务：只要还有任务在下载/保存，就挂一个带进度的常驻通知，保证退到后台不被杀掉。 */
public class DownloadService extends Service {
    public static final int NOTIF_ID = 1001;

    private Handler handler;
    private final Runnable ticker = new Runnable() {
        @Override
        public void run() {
            try {
                TaskManager tm = TaskManager.get(DownloadService.this);
                if (tm.hasWork()) {
                    NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
                    if (nm != null) nm.notify(NOTIF_ID, buildNotification());
                }
            } catch (Throwable ignore) {
            }
            if (handler != null) handler.postDelayed(this, 1000);
        }
    };

    @Override
    public void onCreate() {
        super.onCreate();
        handler = new Handler(Looper.getMainLooper());
        Notifier.ensureChannel(this);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        Notification n = buildNotification();
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
            } else {
                startForeground(NOTIF_ID, n);
            }
        } catch (Throwable e) {
            try {
                startForeground(NOTIF_ID, n);
            } catch (Throwable ignore) {
            }
        }
        handler.removeCallbacks(ticker);
        handler.post(ticker);
        return START_NOT_STICKY;
    }

    private Notification buildNotification() {
        TaskManager tm = TaskManager.get(this);
        DownloadTask update = tm.getUpdateTask();
        boolean showingUpdate = update != null && update.isActive();
        DownloadTask cur = showingUpdate ? update : tm.firstActive();
        String title, text;
        boolean indeterminate = false;
        int permille = -1;

        if (cur != null) {
            if (showingUpdate) {
                title = "正在下载更新包";
                if (cur.total > 0) {
                    long done = cur.bytesDone();
                    permille = (int) Math.min(1000, done * 1000 / cur.total);
                    String eta = "";
                    if (cur.speed > 0 && cur.total > done) eta = " · 剩余 " + Util.humanTime((cur.total - done) / cur.speed);
                    text = String.format(Locale.US, "%d%% · %s/s%s", (int) (done * 100 / cur.total), Util.humanSize((long) cur.speed), eta);
                } else if (DownloadTask.DOWNLOADING.equals(cur.state)) {
                    indeterminate = true;
                    text = "已下载 " + Util.humanSize(cur.bytesDone()) + " · " + Util.humanSize((long) cur.speed) + "/s";
                } else {
                    indeterminate = true;
                    text = "正在连接更新服务器…";
                }
                int activeNormal = tm.activeCount();
                if (activeNormal > 0) {
                    text = "另有 " + activeNormal + " 个下载任务 · " + text;
                }
            } else {
                title = cur.filename == null || cur.filename.isEmpty() ? "正在解析链接…" : cur.filename;
                double speed = cur.speed;
                if (cur.total > 0) {
                    long done = cur.bytesDone();
                    permille = (int) Math.min(1000, done * 1000 / cur.total);
                    String eta = "";
                    if (speed > 0 && cur.total > done) eta = " · 剩余 " + Util.humanTime((cur.total - done) / speed);
                    text = String.format(Locale.US, "%d%% · %s/s%s", (int) (done * 100 / cur.total), Util.humanSize((long) speed), eta);
                } else if (DownloadTask.DOWNLOADING.equals(cur.state)) {
                    indeterminate = true;
                    text = "已下载 " + Util.humanSize(cur.bytesDone()) + " · " + Util.humanSize((long) speed) + "/s";
                } else {
                    text = "正在解析链接…";
                }
                int active = tm.activeCount();
                if (active > 1) {
                    text = "共 " + active + " 个任务 · 总速度 " + Util.fmtSpeed(tm.totalSpeed()) + " · " + text;
                }
            }
        } else {
            title = "正在保存到系统「下载」/BX下载 文件夹…";
            text = "马上就好";
            indeterminate = true;
        }

        Intent open = new Intent(this, com.bxdownload.compose.MainActivity.class);
        open.addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent pi = PendingIntent.getActivity(this, 0, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder b = new Notification.Builder(this, Notifier.CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_stat_download)
                .setContentTitle(title)
                .setContentText(text)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setContentIntent(pi)
                .setCategory(Notification.CATEGORY_PROGRESS);
        if (indeterminate) b.setProgress(0, 0, true);
        else if (permille >= 0) b.setProgress(1000, permille, false);
        return b.build();
    }

    @Override
    public void onDestroy() {
        if (handler != null) handler.removeCallbacks(ticker);
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}