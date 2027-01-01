package com.bxdownload.compose

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.bxdownload.DownloadPrefs
import com.bxdownload.HistoryStore
import com.bxdownload.TaskManager
import com.bxdownload.XunleiWeb
import com.bxdownload.cloud.CloudAccounts
import com.bxdownload.cloud.XunleiDrive
import com.bxdownload.engine.DownloadTask
import com.bxdownload.engine.LinkParser
import com.bxdownload.engine.Util
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 下载任务快照状态（主线程读取，定时刷新自 TaskManager）。 */
object TaskState {
    val tasks = androidx.compose.runtime.mutableStateListOf<DownloadTask>()
    var totalSpeed by androidx.compose.runtime.mutableDoubleStateOf(0.0)
    var activeCount by mutableIntStateOf(0)
    /** 未完成任务数（还没下完、也没取消）：底部「下载」标签的数字角标用，0 时不显示角标。 */
    var pendingCount by mutableIntStateOf(0)
    /** 任务内部字段（state/speed/segment pos）是原地修改的，轮询后自增它来驱动任务卡片重组刷新进度/网速。 */
    var rev by mutableIntStateOf(0)
    /** 上一次轮询时的任务状态签名：状态有变化才再让 rev 自增一次（静止时不空转）。只在主线程读写。 */
    internal var lastSig by mutableIntStateOf(0)
}

/** 未完成任务数：还没下完（DONE）也没取消（CANCELED）的都算，含等待/解析/暂停/出错。 */
fun pendingCountOf(tasks: List<DownloadTask>): Int =
    tasks.count { it.state != DownloadTask.DONE && it.state != DownloadTask.CANCELED }

/** 这个任务是否「还在动」：需要 250ms 高频轮询刷新进度/网速/状态（含正在导出到下载目录）。 */
fun taskIsLive(t: DownloadTask): Boolean =
    t.exporting || t.state == DownloadTask.DOWNLOADING || t.state == DownloadTask.PROBING ||
        t.state == DownloadTask.WAITING || t.state == DownloadTask.PAUSING || t.state == DownloadTask.CANCELING

/** 任务状态签名：状态/文件名/导出标记变化时变值，用来触发一次卡片刷新。 */
private fun taskSigOf(tasks: List<DownloadTask>): Int {
    var h = 17
    for (t in tasks) {
        h = 31 * h + t.state.hashCode()
        h = 31 * h + (t.filename?.hashCode() ?: 0)
        h = 31 * h + (if (t.exporting) 1 else 0) + (if (t.exported) 4 else 0)
    }
    return h
}

/** 跨页面共享的界面草稿状态（对应旧版 MainActivity 里的 etLinks / etCode 等字段）。 */
object DraftState {
    var links by mutableStateOf("")
    var code by mutableStateOf("")
    var clipboardChecked by mutableStateOf(false)
    /** 线程数模式变更计数：自增后让界面重新读取 DownloadPrefs。 */
    var prefsVersion by mutableIntStateOf(0)
}

/** Compose 侧对旧版 Java 业务类的薄桥接：阻塞调用统一放到 IO 线程，主线程只做 UI。 */
object BxBridge {

    fun init(ctx: Context) {
        val app = ctx.applicationContext
        CloudAccounts.init(app)
        // CookieManager 写入 + flush 走 IPC/磁盘，放后台线程，避免拖慢冷启动首帧
        Thread {
            try {
                CloudAccounts.syncToWebView(app)
            } catch (_: Throwable) {
            }
        }.start()
        // 迅雷网盘接口必须走隐藏 WebView 里的网页模块（带 x-captcha-token 等风控头）
        XunleiDrive.setBridge { apiPath -> XunleiWeb.get(apiPath) }
    }

    fun manager(ctx: Context): TaskManager = TaskManager.get(ctx.applicationContext)

    /** 定时从 TaskManager 拉取最新任务快照，刷新 Compose 状态。 */
    fun refreshTasks(ctx: Context) {
        val tm = manager(ctx)
        val snap = tm.snapshot()
        if (TaskState.tasks.size != snap.size || TaskState.tasks.indices.any { TaskState.tasks[it] !== snap[it] }) {
            TaskState.tasks.clear()
            TaskState.tasks.addAll(snap)
        }
        TaskState.totalSpeed = tm.totalSpeed()
        TaskState.activeCount = tm.activeCount()
        TaskState.pendingCount = pendingCountOf(snap)
        // 有进行中的任务（或状态刚发生变化）才催一次卡片刷新；
        // 全部完成/暂停/出错后卡片静止，不再每轮空转重组（任务字段是原地修改的，不主动通知 Compose）
        val sig = taskSigOf(snap)
        if (snap.isNotEmpty() && (snap.any { taskIsLive(it) } || sig != TaskState.lastSig)) {
            TaskState.rev++
        }
        TaskState.lastSig = if (snap.isEmpty()) 0 else sig
    }

    /** 解析粘贴文本里的链接（含 thunder:// 解码、多条链接、提取码附加）。IO 线程执行。 */
    suspend fun parseLinks(text: String, code: String): LinkParser.Result = withContext(Dispatchers.IO) {
        val res = LinkParser.parseLinks(text)
        if (code.isNotBlank()) {
            val attached = res.links.map { LinkParser.attachCode(it, code.trim()) }
            res.links.clear()
            res.links.addAll(attached)
        }
        res
    }

    /** 直链任务入队。 */
    fun startDirect(ctx: Context, links: List<String>, conns: Int) {
        val tm = manager(ctx)
        for (u in links) tm.add(u, conns)
    }

    /** 暂停 / 继续（已完成 / 已取消不响应）。 */
    fun pauseOrResume(task: DownloadTask) {
        when (task.state) {
            DownloadTask.PAUSED, DownloadTask.PROBING, DownloadTask.WAITING, DownloadTask.PAUSING -> task.start()
            DownloadTask.DOWNLOADING -> task.pause()
            else -> Unit
        }
    }

    fun removeTask(ctx: Context, task: DownloadTask) {
        manager(ctx).remove(task)
    }

    fun addCloudTask(
        ctx: Context,
        url: String,
        conns: Int,
        cookie: String?,
        referer: String?,
        userAgent: String?,
        driveId: String,
        name: String?,
    ): DownloadTask = manager(ctx).add(url, conns, cookie, referer, userAgent, driveId, name)

    suspend fun history(ctx: Context): List<HistoryStore.Item> =
        withContext(Dispatchers.IO) { HistoryStore.all(ctx.applicationContext) }

    suspend fun clearHistory(ctx: Context) =
        withContext(Dispatchers.IO) { HistoryStore.clear(ctx.applicationContext) }

    fun mode(ctx: Context): Int = DownloadPrefs.getMode(ctx.applicationContext)
    fun setMode(ctx: Context, m: Int) {
        DownloadPrefs.setMode(ctx.applicationContext, m)
        DraftState.prefsVersion++
    }

    fun describe(ctx: Context): String = DownloadPrefs.describe(ctx.applicationContext)
    fun connectionsFor(ctx: Context, driveId: String): Int =
        DownloadPrefs.connectionsFor(ctx.applicationContext, driveId)

    fun previewConns(ctx: Context, m: Int, driveId: String): Int =
        DownloadPrefs.previewConnections(ctx.applicationContext, m, driveId)

    fun sourceName(driveId: String): String = DownloadPrefs.sourceName(driveId)

    fun extractCode(text: String): String = LinkParser.extractCode(text)

    fun friendly(e: Exception): String {
        val m = e.message
        if (!m.isNullOrBlank()) return m
        return Util.errText(e)
    }

    fun joinLines(list: List<String>, max: Int): String {
        val sb = StringBuilder()
        for (i in list.indices) {
            if (i >= max) break
            if (i > 0) sb.append('\n')
            sb.append(list[i])
        }
        if (list.size > max) sb.append("\n…")
        return sb.toString()
    }

    fun shorten(s: String?, max: Int): String {
        if (s == null) return ""
        if (s.length <= max) return s
        return s.substring(0, max) + "…"
    }

    /** 读取剪贴板首条文本（取不到返回空串）。 */
    fun readClipboard(ctx: Context): String {
        return try {
            val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            if (!cm.hasPrimaryClip()) return ""
            val clip: ClipData = cm.primaryClip ?: return ""
            if (clip.itemCount == 0) return ""
            clip.getItemAt(0).coerceToText(ctx)?.toString()?.trim() ?: ""
        } catch (_: Throwable) {
            ""
        }
    }

    fun looksLikeLink(s: String): Boolean {
        val low = s.lowercase()
        return low.contains("http://") || low.contains("https://") || low.contains("thunder://")
    }

    /** 首次打开时：剪贴板里正好有链接就自动填进输入框并识别提取码。 */
    fun checkClipboardOnce(ctx: Context) {
        if (DraftState.clipboardChecked) return
        val s = readClipboard(ctx)
        if (s.isEmpty() || s.length > 8000) return
        if (!looksLikeLink(s)) return
        DraftState.clipboardChecked = true
        if (DraftState.links.isEmpty()) {
            DraftState.links = s
            val code = extractCode(s)
            if (code.isNotEmpty() && DraftState.code.isEmpty()) DraftState.code = code
        }
    }

    /** 粘贴板按钮：链接进输入框，提取码自动进提取码框。 */
    fun pasteFromClipboard(ctx: Context, manual: Boolean = true) {
        var s = readClipboard(ctx)
        if (s.isEmpty()) return
        if (s.length > 8000) s = s.substring(0, 8000)
        DraftState.clipboardChecked = true
        val code = extractCode(s)
        val isLink = looksLikeLink(s)
        if (isLink) {
            val cur = DraftState.links.trim()
            if (cur.isEmpty()) {
                DraftState.links = s
            } else if (!cur.contains(s)) {
                DraftState.links = cur + "\n" + s
            }
            if (code.isNotEmpty()) DraftState.code = code
        } else if (code.isNotEmpty()) {
            DraftState.code = code
        } else if (manual) {
            val cur = DraftState.links.trim()
            DraftState.links = if (cur.isEmpty()) s else cur + "\n" + s
        }
    }

    /**
     * 链接页粘贴按钮：用剪贴板最新内容替换输入框内容（不追加旧链接）。
     * 返回 false 表示剪贴板为空。
     */
    fun pasteReplaceFromClipboard(ctx: Context): Boolean {
        var s = readClipboard(ctx)
        if (s.isEmpty()) return false
        if (s.length > 8000) s = s.substring(0, 8000)
        DraftState.clipboardChecked = true
        val code = extractCode(s)
        if (looksLikeLink(s)) {
            DraftState.links = s
            DraftState.code = code
        } else if (code.isNotEmpty()) {
            DraftState.code = code
        } else {
            DraftState.links = s
            DraftState.code = ""
        }
        return true
    }

    fun taskSourceShort(source: String?): String = when (source) {
        "quark" -> "夸克"
        "uc" -> "UC"
        "baidu" -> "百度"
        "xunlei" -> "迅雷"
        else -> ""
    }

    /** 与旧版一致：Android 13+ 首次开始下载时申请通知权限，Android 8/9 申请写存储权限。 */
    fun requestRuntimePermissions(ctx: Context) {
        val activity = ctx as? android.app.Activity ?: return
        try {
            if (android.os.Build.VERSION.SDK_INT >= 33 &&
                activity.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED
            ) {
                activity.requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 12)
            }
            if (android.os.Build.VERSION.SDK_INT < 29 &&
                activity.checkSelfPermission(android.Manifest.permission.WRITE_EXTERNAL_STORAGE) != android.content.pm.PackageManager.PERMISSION_GRANTED
            ) {
                activity.requestPermissions(arrayOf(android.Manifest.permission.WRITE_EXTERNAL_STORAGE), 11)
            }
        } catch (_: Throwable) {
        }
    }

    fun stateText(st: String?): String = when (st) {
        null -> ""
        "DONE" -> "已完成"
        "ERROR" -> "失败"
        "CANCELED" -> "已取消"
        "ADDED", "" -> "已添加"
        else -> "下载中"
    }
}