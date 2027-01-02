package com.bxdownload.compose

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.bxdownload.DownloadPaths
import com.bxdownload.DownloadPrefs
import com.bxdownload.TaskManager
import com.bxdownload.engine.DownloadTask
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * GitHub Releases 自动更新：
 * - 每次冷启动在后台查询 `releases/latest`，比较 tag 里的语义版本号与本地 versionName；
 * - 只有远端版本更高才提示，线上版本较旧或相同、网络失败、解析失败都静默忽略；
 * - 更新包下载到应用自己的下载目录（和 FileServeProvider 共用），下载完成后调起系统安装器覆盖安装。
 */
internal const val UPDATE_GITHUB_OWNER = "Tr1246784875"
internal const val UPDATE_GITHUB_REPO = "BX-Download"
internal const val UPDATE_RELEASES_URL = "https://github.com/$UPDATE_GITHUB_OWNER/$UPDATE_GITHUB_REPO/releases"
internal const val UPDATE_LATEST_API = "https://api.github.com/repos/$UPDATE_GITHUB_OWNER/$UPDATE_GITHUB_REPO/releases/latest"
internal const val UPDATE_ATOM_URL = "https://github.com/$UPDATE_GITHUB_OWNER/$UPDATE_GITHUB_REPO/releases.atom"

internal data class VersionNumber(val parts: List<Int>) : Comparable<VersionNumber> {
    override fun compareTo(other: VersionNumber): Int {
        val count = maxOf(parts.size, other.parts.size)
        for (i in 0 until count) {
            val a = parts.getOrElse(i) { 0 }
            val b = other.parts.getOrElse(i) { 0 }
            if (a != b) return a.compareTo(b)
        }
        return 0
    }

    override fun toString(): String = parts.joinToString(".")
}

/** 从 "v6.14.8"、"6.20.11-compose"、"BX下载 v6.21.0-compose" 里取出数字版本号。 */
internal fun parseVersionNumber(raw: String?): VersionNumber? {
    if (raw.isNullOrBlank()) return null
    val match = Regex("""(?i)[vV]?(\d+(?:\.\d+){1,3})""").find(raw.trim()) ?: return null
    val parts = match.groupValues[1].split('.').mapNotNull { it.toIntOrNull() }
    if (parts.isEmpty()) return null
    return VersionNumber(parts)
}

internal data class UpdateInfo(
    val tagName: String,
    val versionName: String,
    val notes: String,
    val apkUrl: String?,
    val apkSize: Long,
    val releaseUrl: String,
)

/** 解析 GitHub `releases/latest` 的 JSON；只接受带版本号、非预发布的正式版。 */
internal fun parseLatestRelease(json: String): UpdateInfo? {
    return try {
        val obj = JSONObject(json)
        if (obj.optBoolean("draft", false) || obj.optBoolean("prerelease", false)) return null
        val tag = obj.optString("tag_name", "").trim()
        val name = obj.optString("name", "").trim()
        val versionSource = if (parseVersionNumber(tag) != null) tag else name
        val version = parseVersionNumber(versionSource) ?: return null
        val notes = obj.optString("body", "").trim().take(4000)
        val releaseUrl = obj.optString("html_url", "").trim().ifBlank { UPDATE_RELEASES_URL }

        var apkUrl: String? = null
        var apkSize = 0L
        var fallbackUrl: String? = null
        var fallbackSize = 0L
        val assets = obj.optJSONArray("assets")
        if (assets != null) {
            for (i in 0 until assets.length()) {
                val asset = assets.optJSONObject(i) ?: continue
                val assetName = asset.optString("name", "").trim()
                if (!assetName.endsWith(".apk", ignoreCase = true)) continue
                val url = asset.optString("browser_download_url", "").trim()
                if (url.isEmpty() || !url.startsWith("https://")) continue
                val size = asset.optLong("size", 0L)
                if (assetName.equals("app.apk", ignoreCase = true)) {
                    apkUrl = url
                    apkSize = size
                    break
                }
                if (fallbackUrl == null) {
                    fallbackUrl = url
                    fallbackSize = size
                }
            }
        }
        if (apkUrl == null) {
            apkUrl = fallbackUrl
            apkSize = fallbackSize
        }

        UpdateInfo(
            tagName = tag,
            versionName = version.toString(),
            notes = notes,
            apkUrl = apkUrl,
            apkSize = apkSize,
            releaseUrl = releaseUrl,
        )
    } catch (_: Throwable) {
        null
    }
}

/** 远端版本严格高于本地才返回更新信息；线上较旧（例如本地 6.20.11、线上 6.14.8）不会误提示。 */
internal fun findUpdateFromJson(json: String, currentVersionName: String): UpdateInfo? {
    val info = parseLatestRelease(json) ?: return null
    val remote = parseVersionNumber(info.tagName) ?: parseVersionNumber(info.versionName) ?: return null
    val current = parseVersionNumber(currentVersionName) ?: return null
    return if (remote > current) info else null
}

internal fun fetchLatestReleaseJson(timeoutMs: Int = 8000): String? {
    var conn: HttpURLConnection? = null
    return try {
        val url = URL(UPDATE_LATEST_API)
        conn = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = timeoutMs
            readTimeout = timeoutMs
            instanceFollowRedirects = true
            useCaches = false
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("User-Agent", "BXDownload-Android")
            setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
        }
        if (conn.responseCode != 200) {
            null
        } else {
            conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        }
    } catch (_: Throwable) {
        null
    } finally {
        try {
            conn?.disconnect()
        } catch (_: Throwable) {
        }
    }
}

/** 备用更新源：GitHub Releases Atom feed，不占 API 匿名配额（共享出口 IP 被限流时仍能检测更新）。 */
internal fun fetchReleasesAtom(timeoutMs: Int = 8000): String? {
    var conn: HttpURLConnection? = null
    return try {
        val url = URL(UPDATE_ATOM_URL)
        conn = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = timeoutMs
            readTimeout = timeoutMs
            instanceFollowRedirects = true
            useCaches = false
            setRequestProperty("Accept", "application/atom+xml, application/xml;q=0.9, */*;q=0.8")
            setRequestProperty("User-Agent", "BXDownload-Android")
        }
        if (conn.responseCode != 200) {
            null
        } else {
            conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        }
    } catch (_: Throwable) {
        null
    } finally {
        try {
            conn?.disconnect()
        } catch (_: Throwable) {
        }
    }
}

private fun decodeXmlEntities(text: String): String = text
    .replace("&lt;", "<")
    .replace("&gt;", ">")
    .replace("&quot;", "\"")
    .replace("&#39;", "'")
    .replace("&apos;", "'")
    .replace("&amp;", "&")

private fun htmlToPlainText(html: String): String {
    val withBreaks = html
        .replace(Regex("""(?i)<br\s*/?>"""), "\n")
        .replace(Regex("""(?i)</p\s*>"""), "\n")
        .replace(Regex("""(?i)</li\s*>"""), "\n")
    val stripped = withBreaks.replace(Regex("""<[^>]+>"""), "")
    return decodeXmlEntities(stripped)
        .replace("\r\n", "\n")
        .replace(Regex("""\n{3,}"""), "\n\n")
        .trim()
}

/** 从 Releases Atom feed 第一条（最新一条）解析版本、更新说明与固定的 app.apk 下载地址。 */
internal fun parseLatestReleaseFromAtom(xml: String): UpdateInfo? {
    return try {
        val flags = setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)
        val entry = Regex("""<entry\b[^>]*>(.*?)</entry>""", flags).find(xml)?.groupValues?.getOrNull(1)
            ?: return null
        val link = Regex("""<link\b[^>]*rel="alternate"[^>]*href="([^"]+)"""", RegexOption.IGNORE_CASE)
            .find(entry)?.groupValues?.getOrNull(1)?.trim()
        val titleRaw = Regex("""<title\b[^>]*>(.*?)</title>""", flags).find(entry)?.groupValues?.getOrNull(1).orEmpty()
        val contentRaw = Regex("""<content\b[^>]*>(.*?)</content>""", flags).find(entry)?.groupValues?.getOrNull(1).orEmpty()
        val title = decodeXmlEntities(titleRaw).trim()
        val tagFromLink = link?.substringAfter("/tag/", "")?.substringBefore("?")?.trim().orEmpty()
        val tag = tagFromLink.ifBlank {
            Regex("""[vV]?\d+(?:\.\d+){1,3}""").find(title)?.value?.let {
                if (it.startsWith("v", ignoreCase = true)) it else "v$it"
            }.orEmpty()
        }
        if (tag.isBlank()) return null
        val version = parseVersionNumber(tag) ?: parseVersionNumber(title) ?: return null
        val notes = htmlToPlainText(decodeXmlEntities(contentRaw)).take(4000)
        UpdateInfo(
            tagName = tag,
            versionName = version.toString(),
            notes = notes,
            apkUrl = "https://github.com/$UPDATE_GITHUB_OWNER/$UPDATE_GITHUB_REPO/releases/download/$tag/app.apk",
            apkSize = 0L,
            releaseUrl = link?.takeIf { it.startsWith("https://") } ?: "$UPDATE_RELEASES_URL/tag/$tag",
        )
    } catch (_: Throwable) {
        null
    }
}

internal sealed interface UpdateCheckOutcome {
    data class Available(val info: UpdateInfo) : UpdateCheckOutcome
    data object UpToDate : UpdateCheckOutcome
    data object Failed : UpdateCheckOutcome
}

/** 检查 GitHub 最新版本：区分「有新版本 / 已是最新 / 检查失败」，手动检查需要据此给反馈；自动检查只关心 Available。 */
internal fun checkLatestUpdate(currentVersionName: String, timeoutMs: Int = 8000): UpdateCheckOutcome {
    val current = parseVersionNumber(currentVersionName) ?: return UpdateCheckOutcome.Failed
    val apiJson = fetchLatestReleaseJson(timeoutMs)
    if (apiJson != null) {
        val info = parseLatestRelease(apiJson)
        if (info != null) {
            val remote = parseVersionNumber(info.tagName) ?: parseVersionNumber(info.versionName)
            if (remote != null) {
                return if (remote > current) UpdateCheckOutcome.Available(info) else UpdateCheckOutcome.UpToDate
            }
        }
    }
    // API 匿名限流（共享出口 IP 很常见，返回 403 JSON）或接口异常时，改走不限额的 releases.atom。
    val atom = fetchReleasesAtom(timeoutMs) ?: return UpdateCheckOutcome.Failed
    val info = parseLatestReleaseFromAtom(atom) ?: return UpdateCheckOutcome.Failed
    val remote = parseVersionNumber(info.tagName) ?: parseVersionNumber(info.versionName) ?: return UpdateCheckOutcome.Failed
    return if (remote > current) UpdateCheckOutcome.Available(info) else UpdateCheckOutcome.UpToDate
}

internal fun fetchLatestUpdate(currentVersionName: String, timeoutMs: Int = 8000): UpdateInfo? {
    return (checkLatestUpdate(currentVersionName, timeoutMs) as? UpdateCheckOutcome.Available)?.info
}

/** 更新包保存到应用下载目录时使用的文件名（FileServeProvider 也从这个目录读取安装包）。 */
internal fun updateApkFileName(versionName: String): String {
    val safeVersion = versionName.filter { it.isDigit() || it == '.' }.ifBlank { "latest" }
    return "BX下载-update-$safeVersion.apk"
}

/** 校验更新包是完整的 APK（ZIP 本地文件头）；下载引擎完成后安装前再确认一次。 */
internal fun isValidUpdateApk(file: File?): Boolean {
    if (file == null || !file.isFile || file.length() < 4L) return false
    return try {
        file.inputStream().use { input ->
            val sig = ByteArray(4)
            if (input.read(sig) != 4) return false
            sig[0] == 0x50.toByte() && sig[1] == 0x4B.toByte() &&
                sig[2] == 0x03.toByte() && sig[3] == 0x04.toByte()
        }
    } catch (_: Throwable) {
        false
    }
}

/**
 * 清理之前版本留下的更新包；如果当前版本还留着 .xldl 断点续传文件，则保留目标文件和断点，
 * 让重试下载可以接着上次的进度继续走多线程分段。
 */
internal fun cleanupOldUpdateFiles(dir: File, keepTarget: File) {
    val checkpoint = File(keepTarget.path + ".xldl")
    val resume = checkpoint.exists()
    val checkpointTmp = File(keepTarget.path + ".xldl.tmp")
    try {
        dir.listFiles()?.forEach { f ->
            if (!f.name.startsWith("BX下载-update-")) return@forEach
            if (resume && (f.absolutePath == keepTarget.absolutePath ||
                    f.absolutePath == checkpoint.absolutePath ||
                    f.absolutePath == checkpointTmp.absolutePath)
            ) return@forEach
            try {
                f.delete()
            } catch (_: Throwable) {
            }
        }
    } catch (_: Throwable) {
    }
}

internal fun updateProgressOf(task: DownloadTask): Float? {
    val total = task.total
    if (total <= 0L) return null
    return (task.bytesDone().toDouble() / total.toDouble()).toFloat().coerceIn(0f, 1f)
}

internal fun friendlyUpdateTaskError(error: String?): String {
    val msg = error.orEmpty().trim()
    return when {
        msg.isEmpty() -> "下载失败，请检查网络后重试"
        msg.contains("HTTP 404") -> "更新包下载地址不存在（404）"
        msg.contains("HTTP 403") -> "更新包下载被拒绝（HTTP 403），请稍后重试"
        msg.contains("HTTP 5") -> "GitHub 服务器暂时出错，请稍后重试"
        else -> msg
    }
}

internal sealed interface InstallResult {
    data object Opened : InstallResult
    data object NeedPermission : InstallResult
    data class Failed(val message: String) : InstallResult
}

/** 调起系统安装器覆盖安装更新包；Android 8+ 未允许「安装未知应用」时先跳到授权页。 */
internal fun installUpdateApk(context: Context, file: File): InstallResult {
    if (!file.isFile || file.length() <= 0L) {
        return InstallResult.Failed("更新包不存在，请重新下载")
    }
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
        !context.packageManager.canRequestPackageInstalls()
    ) {
        return try {
            context.startActivity(
                Intent(
                    Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:" + context.packageName),
                ),
            )
            Toast.makeText(context, "请先允许「安装未知应用」，返回后再点「立即安装」", Toast.LENGTH_LONG).show()
            InstallResult.NeedPermission
        } catch (_: Throwable) {
            tryInstallApk(context, file)
        }
    }
    return tryInstallApk(context, file)
}

private fun tryInstallApk(context: Context, file: File): InstallResult {
    val uri = Uri.parse("content://" + context.packageName + ".files/" + Uri.encode(file.name))
    val intent = withReadGrant(
        context,
        Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive"),
        uri,
    )
    return try {
        context.startActivity(intent)
        InstallResult.Opened
    } catch (e: Throwable) {
        InstallResult.Failed("找不到系统安装程序：" + (e.message ?: "未知错误"))
    }
}

internal sealed interface UpdateUiState {
    data object Idle : UpdateUiState
    data class Available(val info: UpdateInfo) : UpdateUiState
    data class Downloading(val info: UpdateInfo, val progress: Float?) : UpdateUiState
    data class Ready(val info: UpdateInfo, val file: File) : UpdateUiState
    data class Failed(val info: UpdateInfo, val message: String) : UpdateUiState
}

internal val UpdateUiState.infoOrNull: UpdateInfo?
    get() = when (this) {
        is UpdateUiState.Available -> info
        is UpdateUiState.Downloading -> info
        is UpdateUiState.Ready -> info
        is UpdateUiState.Failed -> info
        UpdateUiState.Idle -> null
    }

/** 自动更新的状态机：检查 → 提示 → 交给 TaskManager 多线程 + 前台服务后台下载（可取消）→ 已下载 → 调起安装。 */
internal class UpdateController(
    private val context: Context,
    private val scope: CoroutineScope,
    val currentVersionName: String,
) {
    var state by mutableStateOf<UpdateUiState>(UpdateUiState.Idle)
        private set
    var isChecking by mutableStateOf(false)
        private set

    /** 仅测试用：直接设置弹窗状态，不发起网络检查或真实下载。 */
    internal fun setStateForTest(newState: UpdateUiState) {
        state = newState
    }

    private var observeJob: Job? = null
    private var activeTask: DownloadTask? = null

    init {
        // Activity 重建时接上还在后台跑的更新任务，弹窗能继续显示进度/完成状态。
        reattachUpdateTask()
    }

    private fun reattachUpdateTask() {
        val task = TaskManager.get(context).getUpdateTask() ?: return
        val info = recoverUpdateInfo(task) ?: return
        activeTask = task
        when {
            task.isActive() -> {
                state = UpdateUiState.Downloading(info, updateProgressOf(task))
                observeTask(info, task)
            }
            DownloadTask.DONE.equals(task.state) && isValidUpdateApk(task.path) -> {
                state = UpdateUiState.Ready(info, task.path!!)
            }
        }
    }

    private fun recoverUpdateInfo(task: DownloadTask): UpdateInfo? {
        val name = task.filename.ifBlank { task.path?.name.orEmpty() }
        val ver = Regex("""update-(\d+(?:\.\d+)*)""").find(name)?.groupValues?.getOrNull(1) ?: return null
        return UpdateInfo(
            tagName = "v$ver",
            versionName = ver,
            notes = "",
            apkUrl = task.url,
            apkSize = if (task.total > 0) task.total else 0L,
            releaseUrl = "$UPDATE_RELEASES_URL/tag/v$ver",
        )
    }

    /**
     * 把弹窗隐藏/Activity 重建期间仍在后台的更新任务接回界面：
     * 下载中 → 继续显示进度（后台任务和通知保持不动）；已下载完成 → 直接显示「立即安装」。
     */
    fun syncBackgroundTask() {
        if (state !is UpdateUiState.Idle || isChecking) return
        val existing = TaskManager.get(context).getUpdateTask() ?: return
        if (existing.isActive() ||
            DownloadTask.DONE.equals(existing.state) && isValidUpdateApk(existing.path)
        ) {
            reattachUpdateTask()
        }
    }

    /** 检查更新；手动检查通过 onManualResult 返回「已是最新 / 检查失败」，有新版本时统一由弹窗提示。 */
    fun checkForUpdate(onManualResult: ((UpdateCheckOutcome) -> Unit)? = null) {
        if (isChecking || state !is UpdateUiState.Idle) return
        // 弹窗被关闭后后台任务还在跑：再次手动检查时直接把更新进度/安装弹窗接回来，避免重新显示“发现新版本”。
        syncBackgroundTask()
        if (state !is UpdateUiState.Idle) return
        isChecking = true
        scope.launch {
            try {
                val outcome = withContext(Dispatchers.IO) {
                    try {
                        checkLatestUpdate(currentVersionName)
                    } catch (_: Throwable) {
                        UpdateCheckOutcome.Failed
                    }
                }
                if (outcome is UpdateCheckOutcome.Available && state is UpdateUiState.Idle) {
                    state = UpdateUiState.Available(outcome.info)
                }
                onManualResult?.invoke(outcome)
            } finally {
                isChecking = false
            }
        }
    }

    fun startDownload() {
        val info = when (val s = state) {
            is UpdateUiState.Available -> s.info
            is UpdateUiState.Failed -> s.info
            is UpdateUiState.Ready -> s.info
            else -> return
        }
        if (state is UpdateUiState.Downloading) return
        if (info.apkUrl.isNullOrBlank()) {
            openReleasePage()
            state = UpdateUiState.Idle
            return
        }
        startDownloadFor(info)
    }

    /** 把更新包交给 TaskManager 的多线程引擎 + 前台服务下载，退到后台/锁屏也会继续。 */
    internal fun startDownloadFor(info: UpdateInfo) {
        val url = info.apkUrl?.trim().orEmpty()
        if (!url.startsWith("https://")) {
            openReleasePage()
            state = UpdateUiState.Idle
            return
        }
        observeJob?.cancel()
        observeJob = null
        activeTask = null
        val dir = DownloadPaths.dir(context)
        val target = File(dir, updateApkFileName(info.versionName))
        cleanupOldUpdateFiles(dir, target)
        val task = TaskManager.get(context).addUpdate(
            url,
            DownloadPrefs.connectionsFor(context, "direct"),
            target.name,
        )
        activeTask = task
        state = UpdateUiState.Downloading(info, updateProgressOf(task))
        observeTask(info, task)
    }

    private fun observeTask(info: UpdateInfo, task: DownloadTask) {
        observeJob?.cancel()
        observeJob = scope.launch {
            while (isActive) {
                val current = state
                if (current !is UpdateUiState.Downloading || current.info != info || activeTask !== task) break
                applyTaskState(info, task)
                if (task.state == DownloadTask.DONE || task.state == DownloadTask.ERROR ||
                    task.state == DownloadTask.CANCELED
                ) break
                delay(200)
            }
        }
    }

    private fun applyTaskState(info: UpdateInfo, task: DownloadTask) {
        when (task.state) {
            DownloadTask.DONE -> {
                val file = task.path
                if (file != null && isValidUpdateApk(file)) {
                    state = UpdateUiState.Ready(info, file)
                } else {
                    try {
                        file?.delete()
                    } catch (_: Throwable) {
                    }
                    state = UpdateUiState.Failed(info, "下载的文件不是有效的安装包")
                }
            }
            DownloadTask.ERROR -> state = UpdateUiState.Failed(info, friendlyUpdateTaskError(task.error))
            DownloadTask.CANCELED -> state = UpdateUiState.Idle
            else -> state = UpdateUiState.Downloading(info, updateProgressOf(task))
        }
    }

    fun cancelDownload() {
        observeJob?.cancel()
        observeJob = null
        val task = activeTask
        activeTask = null
        val tm = TaskManager.get(context)
        tm.cancelUpdateTask()
        if (task != null) tm.forgetUpdateTask(task)
        state = UpdateUiState.Idle
    }

    /**
     * 关闭弹窗：下载中只隐藏弹窗，不取消更新任务，让 TaskManager + DownloadService 的前台通知继续显示后台进度；
     * 只有显式点「取消」才走 [cancelDownload]。已下载完成 / 失败后关闭时再忘掉任务。
     */
    fun dismiss() {
        observeJob?.cancel()
        observeJob = null
        if (state is UpdateUiState.Downloading) {
            // 保留 activeTask 与 TaskManager.updateTask，后台通知和断点续传继续工作。
            state = UpdateUiState.Idle
        } else {
            val task = activeTask
            activeTask = null
            if (task != null) TaskManager.get(context).forgetUpdateTask(task)
            state = UpdateUiState.Idle
        }
    }

    fun install() {
        val ready = state as? UpdateUiState.Ready ?: return
        when (val result = installUpdateApk(context, ready.file)) {
            InstallResult.Opened, InstallResult.NeedPermission -> Unit
            is InstallResult.Failed -> Toast.makeText(context, result.message, Toast.LENGTH_LONG).show()
        }
    }

    fun openReleasePage() {
        val url = state.infoOrNull?.releaseUrl ?: UPDATE_RELEASES_URL
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (_: Throwable) {
            Toast.makeText(context, "打不开浏览器，可手动访问：$UPDATE_RELEASES_URL", Toast.LENGTH_LONG).show()
        }
    }
}
