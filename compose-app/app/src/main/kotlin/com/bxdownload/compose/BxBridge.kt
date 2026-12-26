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
    /** 任务内部字段（state/speed/segment pos）是原地修改的，轮询后自增它来驱动任务卡片重组刷新进度/网速。 */
    var rev by mutableIntStateOf(0)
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

    /** 打开应用内在线视频播放页；cookie / referer / userAgent 为空时使用默认请求头。 */
    fun openPlayer(
        ctx: Context,
        url: String,
        title: String?,
        cookie: String? = null,
        referer: String? = null,
        userAgent: String? = null,
    ) {
        val i = Intent(ctx, VideoPlayerActivity::class.java)
        i.putExtra(VideoPlayerActivity.EXTRA_URL, url)
        i.putExtra(VideoPlayerActivity.EXTRA_TITLE, title?.takeIf { it.isNotBlank() } ?: nameFromUrl(url))
        if (!cookie.isNullOrBlank()) i.putExtra(VideoPlayerActivity.EXTRA_COOKIE, cookie)
        if (!referer.isNullOrBlank()) i.putExtra(VideoPlayerActivity.EXTRA_REFERER, referer)
        if (!userAgent.isNullOrBlank()) i.putExtra(VideoPlayerActivity.EXTRA_UA, userAgent)
        if (ctx !is android.app.Activity) i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        ctx.startActivity(i)
    }

    /** 从直链路径里取一个可读的文件名当播放页标题。 */
    fun nameFromUrl(url: String): String {
        return try {
            val last = Uri.parse(url).lastPathSegment ?: ""
            val name = Uri.decode(last).trim()
            if (name.isEmpty()) "在线视频" else shorten(name, 60)
        } catch (_: Throwable) {
            "在线视频"
        }
    }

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
        // 有任务时每轮催一次刷新（进度 / 实时网速 / 状态变化都是原地改字段，不主动通知 Compose）
        if (snap.isNotEmpty()) TaskState.rev++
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