package com.bxdownload;

import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;

import com.bxdownload.engine.DownloadTask;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 全局任务表（单例，跟着 App 进程走）：
 *  - 保存所有下载任务；
 *  - 负责拉起 / 停止前台服务（保证退到后台还在下）；
 *  - 盯着任务状态：下载完 → 自动“保存到系统下载文件夹”；失败 → 发系统通知。
 */
public final class TaskManager {
    private static TaskManager instance;

    private final Context app;
    private final Handler main = new Handler(Looper.getMainLooper());
    public final ArrayList<DownloadTask> tasks = new ArrayList<>();
    private final ConcurrentHashMap<DownloadTask, String> lastSeenState = new ConcurrentHashMap<>();
    /** 应用更新包下载任务：同样走多线程 DownloadTask + 前台服务，但不进入普通列表 / 历史 / 公共下载目录。 */
    private volatile DownloadTask updateTask;
    private volatile String lastUpdateState;
    private volatile boolean pumping = false;
    private volatile boolean serviceStarted = false;

    private TaskManager(Context c) {
        app = c.getApplicationContext();
    }

    public static synchronized TaskManager get(Context c) {
        if (instance == null) instance = new TaskManager(c);
        return instance;
    }

    // ------------------------------------------------------------------
    // 增删任务
    // ------------------------------------------------------------------

    public DownloadTask add(String url, int connections) {
        return add(url, connections, null, null, null, "", null);
    }

    /** 带自定义请求头的任务（网盘直链：Cookie / Referer / UA，以及界面已知道的文件名）。 */
    public DownloadTask add(String url, int connections, String cookie, String referer, String userAgent, String source, String preferredName) {
        DownloadTask t = new DownloadTask(url, DownloadPaths.dir(app), connections);
        t.setRequestHeaders(cookie, referer, userAgent);
        t.setPreferredName(preferredName);
        t.source = source == null ? "" : source;
        synchronized (tasks) {
            tasks.add(t);
        }
        HistoryStore.record(app, url, preferredName, t.source);
        t.start();
        startServiceIfNeeded();
        startPump();
        return t;
    }

    /** 应用更新包：复用多线程 + 断点续传引擎，并由 DownloadService 保活，退到后台也会继续下。 */
    public DownloadTask addUpdate(String url, int connections, String preferredName) {
        DownloadTask old = updateTask;
        if (old != null && old.isActive()) {
            old.cancel();
        }
        DownloadTask t = new DownloadTask(url, DownloadPaths.dir(app), connections);
        t.setPreferredName(preferredName);
        if (preferredName != null && !preferredName.trim().isEmpty()) {
            t.filename = preferredName.trim();
        }
        t.source = "update";
        updateTask = t;
        lastUpdateState = null;
        t.start();
        startServiceIfNeeded();
        startPump();
        return t;
    }

    public DownloadTask getUpdateTask() {
        return updateTask;
    }

    /** 取消正在进行的更新下载并删除未完成的文件。 */
    public void cancelUpdateTask() {
        DownloadTask t = updateTask;
        if (t != null && !DownloadTask.DONE.equals(t.state) && !DownloadTask.CANCELED.equals(t.state)) {
            t.cancel();
        }
        maybeStopService();
    }

    /** 弹窗关闭后不再跟踪已结束的更新任务（安装包文件保留，下次下载前再清理）。 */
    public void forgetUpdateTask(DownloadTask t) {
        if (updateTask == t) {
            updateTask = null;
            lastUpdateState = null;
        }
        maybeStopService();
    }

    /** 把任务从列表里拿掉；如果还在下/暂停着，会先取消并删掉未完成的文件。 */
    public void remove(DownloadTask t) {
        if (!t.state.equals(DownloadTask.DONE) && !t.state.equals(DownloadTask.CANCELED)) {
            t.cancel();
        }
        synchronized (tasks) {
            tasks.remove(t);
        }
        lastSeenState.remove(t);
        maybeStopService();
    }

    public List<DownloadTask> snapshot() {
        synchronized (tasks) {
            return new ArrayList<>(tasks);
        }
    }

    public int activeCount() {
        int n = 0;
        synchronized (tasks) {
            for (DownloadTask t : tasks) if (t.isActive()) n++;
        }
        return n;
    }

    public DownloadTask firstActive() {
        synchronized (tasks) {
            for (DownloadTask t : tasks) if (t.isActive()) return t;
        }
        return null;
    }

    public double totalSpeed() {
        double s = 0;
        synchronized (tasks) {
            for (DownloadTask t : tasks) {
                if (DownloadTask.DOWNLOADING.equals(t.state)) s += t.speed;
            }
        }
        return s;
    }

    public boolean hasWork() {
        DownloadTask update = updateTask;
        if (update != null && update.isActive()) return true;
        synchronized (tasks) {
            for (DownloadTask t : tasks) {
                if (t.isActive() || t.exporting) return true;
            }
        }
        return false;
    }

    // ------------------------------------------------------------------
    // 前台服务
    // ------------------------------------------------------------------

    private void startServiceIfNeeded() {
        if (serviceStarted) return;
        serviceStarted = true;
        try {
            Intent i = new Intent(app, DownloadService.class);
            if (Build.VERSION.SDK_INT >= 26) app.startForegroundService(i);
            else app.startService(i);
        } catch (Throwable e) {
            serviceStarted = false;
        }
    }

    public void maybeStopService() {
        if (serviceStarted && !hasWork()) {
            serviceStarted = false;
            try {
                app.stopService(new Intent(app, DownloadService.class));
            } catch (Throwable ignore) {
            }
        }
    }

    // ------------------------------------------------------------------
    // 后台监工线程：导出 + 通知
    // ------------------------------------------------------------------

    private void startPump() {
        if (pumping) return;
        pumping = true;
        Thread th = new Thread(() -> {
            while (true) {
                try {
                    Thread.sleep(400);
                } catch (InterruptedException e) {
                    return;
                }
                try {
                    tick();
                } catch (Throwable ignore) {
                }
            }
        }, "xldl-pump");
        th.setDaemon(true);
        th.start();
    }

    private void tick() {
        List<DownloadTask> snap = snapshot();
        for (DownloadTask t : snap) {
            String prev = lastSeenState.put(t, t.state);
            // 下载历史：记录解析出的文件名 / 完成 / 失败
            if (prev == null || !prev.equals(t.state)) {
                HistoryStore.updateState(app, t.url, t.filename, t.state);
            }
            // 下载完成 → 自动保存到系统「下载」文件夹
            if (DownloadTask.DONE.equals(t.state) && !t.exportTried) {
                t.exportTried = true;
                t.exporting = true;
                final DownloadTask task = t;
                Thread ex = new Thread(() -> exportTask(task), "xldl-export");
                ex.setDaemon(true);
                ex.start();
            }
            // 出错 → 发通知（每次进入“出错”状态只提醒一次）
            if (DownloadTask.ERROR.equals(t.state) && !DownloadTask.ERROR.equals(prev)) {
                Notifier.notifyFailed(app, t);
            }
        }
        // 更新任务独立跟踪：不写入下载历史，也不导出到系统「下载」文件夹；完成/失败发通知。
        DownloadTask update = updateTask;
        if (update != null) {
            String prevUpdate = lastUpdateState;
            if (prevUpdate == null || !prevUpdate.equals(update.state)) {
                lastUpdateState = update.state;
                if (DownloadTask.DONE.equals(update.state)) {
                    Notifier.notifyUpdateReady(app, update);
                } else if (DownloadTask.ERROR.equals(update.state)) {
                    Notifier.notifyUpdateFailed(app, update);
                }
            }
        }
        maybeStopService();
        synchronized (tasks) {
            lastSeenState.keySet().retainAll(tasks);
        }
    }

    private void exportTask(DownloadTask t) {
        boolean ok = false;
        try {
            Exporter.Result r = Exporter.export(app, t.path, t.filename);
            t.savedUri = r.uri;
            t.savedPath = r.path;
            t.exportNote = r.note;
            t.exported = true;
            ok = true;
        } catch (Throwable e) {
            String msg = e.getMessage() == null ? e.toString() : e.getMessage();
            t.exportNote = "没能自动放进系统「下载」/BX下载 文件夹（" + msg + "）。点「打开」可以直接打开文件。";
        } finally {
            t.exporting = false;
            Notifier.notifyDone(app, t, ok);
        }
    }
}