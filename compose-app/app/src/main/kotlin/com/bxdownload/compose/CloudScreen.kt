package com.bxdownload.compose

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.expandVertically
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.bxdownload.XunleiWeb
import com.bxdownload.cloud.BaiduDrive
import com.bxdownload.cloud.CloudAccounts
import com.bxdownload.cloud.CloudDrive
import com.bxdownload.cloud.CloudFile
import com.bxdownload.cloud.XunleiDrive
import com.bxdownload.engine.Util
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 网盘页每个网盘的界面状态。 */
private class DriveUi(val drive: CloudDrive) {
    var loggedIn by mutableStateOf(false)
    var status by mutableStateOf("未登录")
    var quotaText by mutableStateOf("未登录 · 点卡片登录后可查看剩余空间和文件")
    var quotaWarn by mutableStateOf(false)
    var quotaTotal by mutableStateOf(0L)
    var quotaUsed by mutableStateOf(0L)
    var showQuotaBar by mutableStateOf(false)
    var quotaColor by mutableStateOf(BxColors.primary)

    var files by mutableStateOf<List<CloudFile>>(emptyList())
    var emptyText by mutableStateOf("正在读取文件…")
    var emptyVisible by mutableStateOf(true)
    var loadingFiles by mutableStateOf(false)
    var countText by mutableStateOf("")
    var filesKey by mutableIntStateOf(0)
    var dirId by mutableStateOf(drive.rootId())
    var dirStack by mutableStateOf<List<Pair<String, String>>>(emptyList())

    fun clearFiles() {
        files = emptyList()
        countText = ""
    }
}

/** 网盘页：四张账号卡片 + 卡片内嵌文件面板（展开动画、目录浏览、容量、登录/退出）。 */
@Composable
fun CloudScreen(
    scrollState: LazyListState,
    refreshKey: Int,
    onOpenLogin: (CloudDrive) -> Unit,
    onTaskStarted: () -> Unit = {},
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val eightDpPx = with(density) { 8.dp.roundToPx() }

    val drives = remember { CloudAccounts.drives().toList() }
    val states = remember { drives.map { DriveUi(it) } }
    var activeId by remember { mutableStateOf<String?>(null) }
    var filesSeq by remember { mutableIntStateOf(0) }
    var tip by remember { mutableStateOf<Pair<String, String>?>(null) }
    var settingsReq by remember { mutableStateOf<DownloadSettingsRequest?>(null) }
    var confirmLogout by remember { mutableStateOf<CloudDrive?>(null) }
    var watchLoading by remember { mutableStateOf<String?>(null) }
    var scrollJob by remember { mutableStateOf<Job?>(null) }
    val cardTops = remember { HashMap<String, Int>() }

    fun updateCard(ui: DriveUi) {
        val cookie = CloudAccounts.getCookie(context, ui.drive.id())
        val logged = CloudAccounts.hasMarker(ui.drive, cookie)
        ui.loggedIn = logged
        if (!logged) {
            ui.status = "未登录"
            ui.quotaText = "未登录 · 点卡片登录后可查看剩余空间和文件"
            ui.quotaWarn = false
            ui.showQuotaBar = false
            ui.files = emptyList()
            ui.loadingFiles = false
            ui.countText = ""
        } else {
            ui.status = ""
        }
    }

    fun refreshQuota(ui: DriveUi) {
        val d = ui.drive
        val cookie = CloudAccounts.getCookie(context, d.id())
        if (!CloudAccounts.hasMarker(d, cookie)) {
            updateCard(ui)
            return
        }
        ui.quotaText = "正在获取剩余空间…"
        ui.quotaWarn = false
        scope.launch {
            try {
                val q = withContext(Dispatchers.IO) { d.quota(cookie) }
                if (cookie != CloudAccounts.getCookie(context, d.id())) return@launch
                if (q.total > 0) {
                    val permille = (q.used * 1000 / q.total).coerceIn(0, 1000)
                    val pct = (q.used * 100 / q.total).coerceIn(0, 100)
                    ui.quotaTotal = q.total
                    ui.quotaUsed = q.used
                    ui.showQuotaBar = permille > 0
                    ui.quotaColor = when {
                        pct >= 90 -> BxColors.err
                        pct >= 75 -> BxColors.warn
                        else -> BxColors.primary
                    }
                    ui.quotaText = "已用 ${Util.humanSize(q.used)} / 共 ${Util.humanSize(q.total)} · 剩余 ${Util.humanSize(q.free())}"
                    ui.quotaWarn = false
                } else {
                    ui.showQuotaBar = false
                    ui.quotaText = "剩余空间：接口没有返回容量数据"
                    ui.quotaWarn = true
                }
            } catch (e: Exception) {
                if (cookie != CloudAccounts.getCookie(context, d.id())) return@launch
                ui.showQuotaBar = false
                ui.quotaText = "容量获取失败：" + BxBridge.friendly(e)
                ui.quotaWarn = true
            }
        }
    }

    fun loadFiles(ui: DriveUi) {
        val d = ui.drive
        val cookie = CloudAccounts.getCookie(context, d.id())
        if (!CloudAccounts.hasMarker(d, cookie)) {
            ui.clearFiles()
            ui.emptyText = "「${d.title()}」还没登录或登录已失效\n点上面的网盘卡片重新登录"
            ui.emptyVisible = true
            ui.loadingFiles = false
            return
        }
        val seq = ++filesSeq
        val dirId = ui.dirId
        ui.clearFiles()
        ui.emptyText = "正在读取 ${d.title()} 的文件列表…"
        ui.emptyVisible = true
        ui.loadingFiles = true
        scope.launch {
            try {
                val list = withContext(Dispatchers.IO) { d.list(cookie, dirId) }
                if (seq != filesSeq) return@launch
                ui.loadingFiles = false
                if (list.isEmpty()) {
                    ui.clearFiles()
                    ui.emptyText = "这个文件夹是空的"
                    ui.emptyVisible = true
                } else {
                    ui.emptyVisible = false
                    ui.countText = "共 ${list.size} 项"
                    ui.files = list
                    ui.filesKey++
                }
            } catch (e: Exception) {
                if (seq != filesSeq) return@launch
                ui.loadingFiles = false
                ui.clearFiles()
                ui.emptyText = "${d.title()} 文件列表获取失败：\n${BxBridge.friendly(e)}\n\n可以点账号卡片上的「↻ 刷新」重试，或点「重新登录」更新登录状态。"
                ui.emptyVisible = true
            }
        }
    }

    fun selectDrive(ui: DriveUi) {
        val d = ui.drive
        if (!CloudAccounts.isLoggedIn(context, d)) {
            onOpenLogin(d)
            return
        }
        val oldId = activeId
        val hadOld = oldId != null && oldId != d.id()
        activeId = d.id()
        ui.dirStack = emptyList()
        ui.dirId = d.rootId()
        loadFiles(ui)
        scope.launch {
            delay(if (hadOld) 135L else 20L)
            if (activeId != d.id()) return@launch
            val top = cardTops[d.id()] ?: return@launch
            val target = (top - eightDpPx).coerceAtLeast(0)
            if (kotlin.math.abs(target - scrollState.firstVisibleItemScrollOffset) < 2) return@launch
            scrollJob?.cancel()
            scrollJob = launch {
                scrollState.animateScrollToItem(index = 0, scrollOffset = target)
            }
        }
    }

    fun enterFolder(ui: DriveUi, f: CloudFile) {
        val newId = ui.drive.childId(ui.dirId, f)
        ui.dirStack = ui.dirStack + listOf(newId to f.name)
        ui.dirId = newId
        loadFiles(ui)
    }

    fun goUpDir(ui: DriveUi) {
        if (ui.dirStack.isEmpty()) return
        val next = ui.dirStack.dropLast(1)
        ui.dirStack = next
        ui.dirId = if (next.isEmpty()) ui.drive.rootId() else next.last().first
        loadFiles(ui)
    }

    fun startCloudDownload(ui: DriveUi, f: CloudFile, conns: Int) {
        val d = ui.drive
        val cookie = CloudAccounts.getCookie(context, d.id())
        BxBridge.requestRuntimePermissions(context)
        scope.launch {
            try {
                val link = withContext(Dispatchers.IO) { d.download(cookie, f) }
                CloudAccounts.refreshCookie(context, d.id(), link.cookie)
                BxBridge.addCloudTask(
                    context,
                    link.url,
                    conns,
                    link.cookie,
                    link.referer,
                    link.userAgent,
                    d.id(),
                    f.name,
                )
                // 任务已加入，自动跳到下载页查看进度
                onTaskStarted()
            } catch (e: Exception) {
                tip = "${d.title()} · 下载失败" to "「${f.name}」添加下载失败：\n${BxBridge.friendly(e)}\n\n${hintFor(d)}"
            }
        }
    }

    /** 在线观看网盘视频：获取带鉴权请求头的直链后交给应用内播放页。 */
    fun watchCloudFile(ui: DriveUi, f: CloudFile) {
        if (watchLoading != null) return
        val d = ui.drive
        val cookie = CloudAccounts.getCookie(context, d.id())
        watchLoading = f.name.ifBlank { "视频" }
        scope.launch {
            try {
                val link = withContext(Dispatchers.IO) { d.download(cookie, f) }
                CloudAccounts.refreshCookie(context, d.id(), link.cookie)
                watchLoading = null
                BxBridge.openPlayer(
                    context,
                    link.url,
                    f.name.ifBlank { "在线视频" },
                    link.cookie,
                    link.referer,
                    link.userAgent,
                )
            } catch (e: Exception) {
                watchLoading = null
                tip = "${d.title()} · 无法播放" to
                    "「${f.name}」获取播放地址失败：\n${BxBridge.friendly(e)}\n\n${hintFor(d)}"
            }
        }
    }

    fun confirmDownload(ui: DriveUi, f: CloudFile) {
        val d = ui.drive
        val info = "文件：" + (f.name.ifEmpty { "未命名" }) +
            "\n大小：" + (if (f.dir) "文件夹" else Util.humanSize(f.size)) +
            "\n来源：" + d.title() +
            "\n\n下载完成后自动保存到系统「下载」文件夹。"
        settingsReq = DownloadSettingsRequest(info, d.id()) { conns ->
            startCloudDownload(ui, f, conns)
        }
    }

    fun doLogout(ui: DriveUi) {
        val d = ui.drive
        CloudAccounts.clear(context, d)
        if (d is XunleiDrive) {
            try {
                XunleiWeb.clearLoginState()
            } catch (_: Throwable) {
            }
        }
        if (activeId == d.id()) {
            activeId = null
            ui.dirStack = emptyList()
            filesSeq++
        }
        ui.files = emptyList()
        ui.countText = ""
        updateCard(ui)
    }

    // 进入页面 / 登录返回 / 冷启动自动重新登录完成：刷新账号状态、容量；已展开的网盘自动重载文件列表
    LaunchedEffect(refreshKey) {
        states.forEach { ui ->
            updateCard(ui)
            if (ui.loggedIn) {
                refreshQuota(ui)
                if (activeId == ui.drive.id()) loadFiles(ui)
            }
        }
    }

    EdgeBlurLazyColumn(
        state = scrollState,
        contentPadding = PaddingValues(start = 14.dp, top = 10.dp, end = 14.dp, bottom = 104.dp),
    ) {
        Spacer(Modifier.height(2.dp))
        states.forEach { ui ->
            val d = ui.drive
            val accent = Color(d.accent())
            key(d.id()) {
                AccountShell(
                    active = activeId == d.id(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 10.dp)
                        .onGloballyPositioned { coords ->
                            cardTops[d.id()] = coords.positionInParent().y.toInt()
                        }
                        .clickFlat {
                            if (!ui.loggedIn) {
                                onOpenLogin(d)
                            } else if (activeId == d.id()) {
                                ui.dirStack = emptyList()
                                ui.dirId = d.rootId()
                                loadFiles(ui)
                            } else {
                                selectDrive(ui)
                            }
                        },
                ) {
                    Column(modifier = Modifier.padding(start = 14.dp, top = 12.dp, end = 12.dp, bottom = 12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .size(10.dp)
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(accent),
                            )
                            Tx(
                                text = d.title(),
                                color = BxColors.text,
                                size = 15,
                                bold = true,
                                maxLines = 1,
                                modifier = Modifier.padding(start = 8.dp),
                            )
                            Tx(
                                text = ui.status,
                                color = BxColors.hint,
                                size = 12,
                                maxLines = 1,
                                modifier = Modifier.weight(1f).padding(start = 8.dp),
                            )
                            BxOutlineButton(
                                text = if (ui.loggedIn) "重新登录" else "点击登录",
                                tint = accent,
                                bold = true,
                                fontSize = 12,
                                height = 32.dp,
                                paddingH = 14.dp,
                                onClick = { onOpenLogin(d) },
                            )
                            if (ui.loggedIn) {
                                Spacer(Modifier.width(6.dp))
                                BxOutlineButton(
                                    text = "退出",
                                    tint = BxColors.text2,
                                    bold = false,
                                    fontSize = 12,
                                    height = 32.dp,
                                    paddingH = 12.dp,
                                    onClick = { confirmLogout = d },
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                            verticalAlignment = Alignment.Top,
                        ) {
                            Tx(
                                text = ui.quotaText,
                                color = if (ui.quotaWarn) BxColors.warn else BxColors.text2,
                                size = 12,
                                lineSpacingSp = 2,
                                modifier = Modifier.weight(1f),
                            )
                            if (ui.loggedIn) {
                                Box(
                                    modifier = Modifier
                                        .pressClickable {
                                            refreshQuota(ui)
                                            if (activeId == d.id()) loadFiles(ui)
                                        }
                                        .padding(start = 10.dp, top = 4.dp, end = 2.dp, bottom = 4.dp),
                                ) {
                                    Tx(text = "↻ 刷新", color = accent, size = 12, maxLines = 1)
                                }
                            }
                        }

                        if (ui.loggedIn && ui.showQuotaBar && ui.quotaTotal > 0) {
                            val frac = (ui.quotaUsed.toFloat() / ui.quotaTotal.toFloat()).coerceIn(0f, 1f)
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 8.dp)
                                    .height(5.dp)
                                    .clip(RoundedCornerShape(3.dp))
                                    .background(BxColors.track),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth(frac)
                                        .height(5.dp)
                                        .background(ui.quotaColor),
                                )
                            }
                        }

                        // 内嵌文件面板：展开 260ms / 收起 150ms，强减速收尾，无回弹
                        AnimatedVisibility(
                            visible = ui.loggedIn && activeId == d.id(),
                            enter = expandVertically(
                                animationSpec = tween(260, easing = decelEasing(2.4f)),
                                expandFrom = Alignment.Top,
                            ) + fadeIn(tween(180)),
                            exit = shrinkVertically(
                                animationSpec = tween(150, easing = decelEasing(1.8f)),
                                shrinkTowards = Alignment.Top,
                            ) + fadeOut(tween(130)),
                        ) {
                            // 面板内容尺寸变化（加载中占位 → 文件列表 / 切目录）用 animateContentSize
                            // 从当前高度平滑过渡到新高度，画框与文件同步向下卷开：不会从 0 展开，也不会闪屏
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .animateContentSize(
                                        animationSpec = tween(320, easing = decelEasing(2.6f)),
                                    ),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(top = 10.dp)
                                        .height(1.dp)
                                        .background(BxColors.stroke),
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    val upEnabled = ui.dirStack.isNotEmpty()
                                    BxOutlineButton(
                                        text = "↑ 上一级",
                                        modifier = Modifier.graphicsLayer { alpha = if (upEnabled) 1f else 0.4f },
                                        tint = BxColors.text,
                                        bold = false,
                                        fontSize = 12,
                                        height = 30.dp,
                                        paddingH = 10.dp,
                                        enabled = upEnabled,
                                        onClick = { goUpDir(ui) },
                                    )
                                    val path = if (ui.dirStack.isEmpty()) "根目录" else ui.dirStack.joinToString(" / ") { it.second }
                                    Tx(
                                        text = path,
                                        color = BxColors.text2,
                                        size = 12,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f).padding(start = 8.dp),
                                    )
                                    Tx(
                                        text = ui.countText,
                                        color = BxColors.hint,
                                        size = 11,
                                        maxLines = 1,
                                        modifier = Modifier.padding(start = 6.dp),
                                    )
                                }

                                if (ui.files.isNotEmpty()) {
                                    Column(modifier = Modifier.fillMaxWidth()) {
                                        Spacer(Modifier.height(4.dp))
                                        val df = remember { SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()) }
                                        ui.files.forEachIndexed { index, f ->
                                            key(ui.filesKey, index) {
                                                FileRow(
                                                    file = f,
                                                    dateFormat = df,
                                                    onClick = {
                                                        if (f.dir) enterFolder(ui, f) else confirmDownload(ui, f)
                                                    },
                                                    onWatch = if (!f.dir && Util.isVideoName(f.name)) {
                                                        { watchCloudFile(ui, f) }
                                                    } else {
                                                        null
                                                    },
                                                )
                                            }
                                        }
                                    }
                                }
                                if (ui.files.isEmpty() && ui.emptyVisible) {
                                    Tx(
                                        text = ui.emptyText,
                                        color = BxColors.hint,
                                        size = 12,
                                        textAlign = TextAlign.Center,
                                        lineSpacingSp = 4,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(top = 20.dp, bottom = 20.dp),
                                    )
                                }
                                if (ui.loadingFiles) {
                                    QuadDotLoader(
                                        color = accent,
                                        modifier = Modifier
                                            .padding(top = 6.dp)
                                            .size(width = 22.dp, height = 17.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(10.dp))
        Tx(
            text = "其他云盘（阿里云盘、天翼云盘、123 云盘等）：把它们的直链 / thunder:// 链接粘贴到「链接」页即可，支持在线观看和多线程加速。\n网盘文件列表与直链来自各网盘网页版接口，若官方调整接口或限制下载，App 会直接提示原因；不会破解会员限速。",
            color = BxColors.hint,
            size = 11,
            lineSpacingSp = 3,
        )
    }

    watchLoading?.let { name ->
        BxDialog(title = "正在打开视频", onDismiss = {}) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                QuadDotLoader(
                    color = BxColors.primary,
                    modifier = Modifier.size(width = 28.dp, height = 21.dp),
                )
                Spacer(Modifier.width(10.dp))
                Tx(
                    text = "正在为「${BxBridge.shorten(name, 26)}」获取播放地址…",
                    color = BxColors.text2,
                    size = 13,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
    tip?.let { (title, msg) ->
        BxDialog(
            title = title,
            message = msg,
            positiveText = "知道了",
            onDismiss = { tip = null },
        )
    }
    settingsReq?.let { req ->
        DownloadSettingsDialog(req = req, onDismiss = { settingsReq = null })
    }
    confirmLogout?.let { d ->
        val ui = states.find { it.drive.id() == d.id() }
        BxDialog(
            title = "退出" + d.title(),
            message = "退出后会删除本机保存的「" + d.title() + "」账号信息（登录凭据），并收起这张卡片里的文件列表。下次使用需要重新网页登录。",
            negativeText = "不退出",
            positiveText = "退出登录",
            onDismiss = { confirmLogout = null },
            onPositive = { if (ui != null) doLogout(ui) },
        )
    }
}

@Composable
private fun AccountShell(
    active: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val shape = RoundedCornerShape(16.dp)
    Box(
        modifier = modifier
            .clip(shape)
            .background(if (active) BxColors.chipActiveBg else BxColors.surface),
    ) {
        content()
    }
}

@Composable
private fun FileRow(
    file: CloudFile,
    dateFormat: SimpleDateFormat,
    onClick: () -> Unit,
    onWatch: (() -> Unit)? = null,
) {
    val isVideo = !file.dir && Util.isVideoName(file.name)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickFlat { onClick() }
            .padding(start = 4.dp, top = 10.dp, end = 2.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Tx(text = if (file.dir) "📁" else if (isVideo) "🎬" else "📄", size = 18)
        Column(modifier = Modifier.weight(1f).padding(start = 10.dp)) {
            Tx(
                text = file.name,
                color = BxColors.text,
                size = 14,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val meta = buildString {
                append(if (file.dir) "文件夹" else Util.humanSize(file.size))
                if (file.modified > 0) append(" · ").append(dateFormat.format(Date(file.modified)))
            }
            Tx(
                text = meta,
                color = BxColors.hint,
                size = 11,
                maxLines = 1,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
        Spacer(Modifier.width(8.dp))
        if (file.dir) {
            BxOutlineButton(
                text = "›",
                tint = BxColors.hint,
                bold = false,
                fontSize = 15,
                height = 28.dp,
                paddingH = 12.dp,
                onClick = onClick,
            )
        } else {
            if (onWatch != null) {
                BxOutlineButton(
                    text = "观看",
                    tint = BxColors.primary,
                    bold = true,
                    fontSize = 12,
                    height = 29.dp,
                    paddingH = 11.dp,
                    onClick = onWatch,
                )
                Spacer(Modifier.width(6.dp))
            }
            BxOutlineButton(
                text = "下载",
                tint = BxColors.primary,
                bold = true,
                fontSize = 12,
                height = 29.dp,
                paddingH = 12.dp,
                onClick = onClick,
            )
        }
    }
}

private fun hintFor(d: CloudDrive): String {
    if (d is BaiduDrive) {
        return "百度网盘对网页端下载有额外的签名校验，App 不会破解它。如果这个文件在百度网盘官方 App 里能正常下载，建议改用官方 App 下载。"
    }
    if (d is XunleiDrive) {
        return "迅雷网盘的网页登录令牌（access_token）有效期约 2 小时，过期后会提示“登录已过期”：点账号卡片上的「重新登录」在网页里重新登录一次即可。另外迅雷直链也可能提示需要会员或触发风控，App 不会破解这些限制。"
    }
    return "可以稍后在账号卡片上点「↻ 刷新」重试；如果提示登录失效，点「重新登录」更新账号后再试。"
}