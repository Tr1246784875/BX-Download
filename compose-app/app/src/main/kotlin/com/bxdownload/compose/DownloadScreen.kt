package com.bxdownload.compose

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.bxdownload.DownloadPrefs
import com.bxdownload.HistoryStore
import com.bxdownload.engine.DownloadTask
import com.bxdownload.engine.LinkParser
import com.bxdownload.engine.Util
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** 下载页：只展示下载任务列表（实时进度 / 网速 / 操作），输入链接在「链接」页。 */
@Composable
fun DownloadScreen(
    scrollState: LazyListState,
) {
    val context = LocalContext.current
    var tip by remember { mutableStateOf<Pair<String, String>?>(null) }
    /** 任务详情弹窗对应的任务：详情里给「已完成」的任务一个「打开文件」按钮。 */
    var tipTask by remember { mutableStateOf<DownloadTask?>(null) }
    var confirmCancel by remember { mutableStateOf<DownloadTask?>(null) }
    val initialTasks = remember { TaskState.tasks.toSet() }

    fun onActionClick(t: DownloadTask) {
        when (t.state) {
            // 暂停/继续后立即催一次界面刷新，不用等下一轮轮询
            DownloadTask.DOWNLOADING, DownloadTask.PROBING -> {
                t.pause()
                TaskState.rev++
            }
            DownloadTask.PAUSED, DownloadTask.ERROR -> {
                t.start()
                TaskState.rev++
            }
            DownloadTask.DONE -> openTask(context, t) { title, msg -> tip = title to msg }
        }
    }

    fun onRemoveClick(t: DownloadTask) {
        if (t.state == DownloadTask.DONE || t.state == DownloadTask.CANCELED) {
            BxBridge.removeTask(context, t)
            BxBridge.refreshTasks(context)
        } else {
            confirmCancel = t
        }
    }

    EdgeBlurLazyColumn(
        state = scrollState,
        contentPadding = PaddingValues(start = 14.dp, top = 10.dp, end = 14.dp, bottom = 104.dp),
    ) {
        Spacer(Modifier.height(4.dp))
        // 任务总览（单独成组件：总速度每 250ms 变一次，只重组这张卡，不带着整个任务列表一起重组）
        DownloadSummaryCard()

        Spacer(Modifier.height(12.dp))

        if (TaskState.tasks.isEmpty()) {
            BxCard(modifier = Modifier.fillMaxWidth()) {
                Tx(
                    text = "还没有任务\n在「链接」页粘贴直链解析，或去「网盘」页选文件下载",
                    color = BxColors.hint,
                    size = 13,
                    textAlign = TextAlign.Center,
                    lineSpacingSp = 4,
                    modifier = Modifier.fillMaxWidth().padding(start = 16.dp, top = 40.dp, end = 16.dp, bottom = 40.dp),
                )
            }
        } else {
            // 最新下载的排在最上面（任务队列按加入先后追加，这里倒序展示）
            TaskState.tasks.asReversed().forEachIndexed { index, task ->
                key(task) {
                    val animate = task !in initialTasks
                    val card: @Composable () -> Unit = {
                        TaskCard(
                            task = task,
                            onClickDetail = {
                                tipTask = task
                                tip = taskTitle(task) to detailsText(task)
                            },
                            onAction = { onActionClick(task) },
                            onRemove = { onRemoveClick(task) },
                        )
                    }
                    if (animate) {
                        EnterItem(index = index) {
                            Column { card(); Spacer(Modifier.height(10.dp)) }
                        }
                    } else {
                        Column { card(); Spacer(Modifier.height(10.dp)) }
                    }
                }
            }
        }
    }

    tip?.let { (title, msg) ->
        val detailTask = tipTask
        val canOpen = detailTask != null && detailTask.state == DownloadTask.DONE
        BxDialog(
            title = title,
            message = msg,
            negativeText = if (canOpen) "关闭" else null,
            positiveText = if (canOpen) "打开文件" else "知道了",
            onDismiss = {
                tip = null
                tipTask = null
            },
            onPositive = if (canOpen) {
                {
                    // BxDialog 的 onPositive 在退场动画结束后才回调，此时 Dialog 窗口已关闭，再拉起打开
                    openTask(context, detailTask!!) { t2, m2 -> tip = t2 to m2 }
                }
            } else null,
        )
    }
    confirmCancel?.let { task ->
        BxDialog(
            title = "确认取消",
            message = "取消后会删除这个任务已经下载的未完成文件，确定吗？",
            negativeText = "再想想",
            positiveText = "取消任务",
            onDismiss = { confirmCancel = null },
            onPositive = {
                BxBridge.removeTask(context, task)
                BxBridge.refreshTasks(context)
            },
        )
    }
}

/** 下载总览卡片：只订阅「下载中数量」和「总速度」，和任务列表的重组互不牵连。 */
@Composable
private fun DownloadSummaryCard() {
    val active = TaskState.activeCount
    val speed = TaskState.totalSpeed
    BxCard(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 14.dp, top = 12.dp, end = 14.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Tx(text = "下载任务", color = BxColors.text, size = 15, bold = true)
                Tx(
                    text = if (active > 0) "$active 个下载中" else "当前没有下载中的任务",
                    color = if (active > 0) BxColors.primary else BxColors.hint,
                    size = 12,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
            Column(horizontalAlignment = Alignment.End) {
                Tx(text = "总速度", color = BxColors.hint, size = 11)
                Tx(
                    text = Util.fmtSpeed(speed),
                    color = if (active > 0) BxColors.primary else BxColors.text2,
                    size = 18,
                    bold = true,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
        }
    }
}

private fun taskTitle(t: DownloadTask): String =
    if (t.filename.isNullOrEmpty()) "任务详情" else t.filename

private fun detailsText(t: DownloadTask): String = buildString {
    append("状态：").append(t.state).append('\n')
    if (t.error.isNotEmpty()) append("错误原因：").append(t.error).append('\n')
    if (t.exportNote.isNotEmpty()) append("保存结果：").append(t.exportNote).append('\n')
    if (t.total > 0) append("大小：").append(Util.humanSize(t.total)).append('\n')
    val src = BxBridge.sourceName(t.source)
    if (src.isNotEmpty()) append("来源：").append(src).append('\n')
    if (t.ranged) {
        append("下载方式：多线程，").append(t.connections).append(" 个连接，分成 ")
            .append(t.segments.size).append(" 段\n")
    } else if (t.state != DownloadTask.WAITING && t.state != DownloadTask.PROBING) {
        append("下载方式：单连接（该服务器不支持分段）\n")
    } else {
        append("下载方式：最多 ").append(t.connections).append(" 个连接\n")
    }
    if (!t.savedPath.isNullOrEmpty()) append("保存位置：").append(t.savedPath).append('\n')
    append("链接：").append(t.url)
}

/** 给 intent 挂上临时读权限（flag + ClipData），并对每个能处理它的 App 显式授权一次。 */
private fun withReadGrant(context: Context, intent: Intent, uri: Uri): Intent {
    intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    // 给 intent 加上 ClipData，确保读权限授权能覆盖到 data URI（部分系统/接收方只认 ClipData 上的授权）
    intent.clipData = ClipData.newRawUri("", uri)
    // 有的 ROM 对隐式 intent 自带的临时授权传递不完整，接收方读不到 content:// 会一声不吭退回来
    try {
        for (ri in context.packageManager.queryIntentActivities(intent, 0)) {
            try {
                context.grantUriPermission(ri.activityInfo.packageName, uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            } catch (_: Throwable) {
            }
        }
    } catch (_: Throwable) {
    }
    return intent
}

private fun showOpenError(context: Context, lastError: Throwable?, onErrorTip: (String, String) -> Unit) {
    if (lastError is ActivityNotFoundException) {
        onErrorTip(
            "没有能打开它的应用",
            "手机上没有装能播放/打开这种文件的软件。\n可以去系统的「文件管理 → 下载 → BX下载」里找到它，用别的软件打开。",
        )
    } else {
        val reason = lastError?.message ?: lastError?.javaClass?.simpleName ?: "未知错误"
        Toast.makeText(context, "打开失败：$reason", Toast.LENGTH_LONG).show()
    }
}

private fun openTask(context: Context, t: DownloadTask, onErrorTip: (String, String) -> Unit) {
    val path = t.path
    val name = when {
        !t.filename.isNullOrEmpty() -> t.filename
        path != null -> path.name
        else -> ""
    }
    // 候选地址：1) 自家 FileServeProvider 的 content://（把应用目录里的副本临时借给目标 App 读）
    //          2) 系统「下载」文件夹里的 MediaStore 地址（兜底）
    val candidates = ArrayList<Uri>()
    if (path != null && path.exists()) {
        candidates.add(Uri.parse("content://" + context.packageName + ".files/" + Uri.encode(path.name)))
    }
    if (!t.savedUri.isNullOrEmpty()) {
        val saved = Uri.parse(t.savedUri)
        if (candidates.none { it == saved }) candidates.add(saved)
    }
    if (candidates.isEmpty()) {
        Toast.makeText(context, "文件已经被移走了～可以到系统的「文件管理 → 下载」里找找看。", Toast.LENGTH_LONG).show()
        return
    }

    // APK：直接调起系统安装器开始安装
    if (name.endsWith(".apk", ignoreCase = true)) {
        // Android 8+ 安装应用需要「安装未知应用」权限；没开就先带用户去开
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !context.packageManager.canRequestPackageInstalls()) {
            try {
                context.startActivity(
                    Intent(
                        Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:" + context.packageName),
                    ),
                )
                Toast.makeText(context, "请先允许「安装未知应用」，返回后再点「打开」即可安装", Toast.LENGTH_LONG).show()
                return
            } catch (_: Throwable) {
                // 设置页打不开就直接试着安装
            }
        }
        var lastError: Throwable? = null
        for (uri in candidates) {
            val intent = withReadGrant(
                context,
                Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive"),
                uri,
            )
            try {
                context.startActivity(intent)
                return
            } catch (e: Throwable) {
                lastError = e
            }
        }
        showOpenError(context, lastError, onErrorTip)
        return
    }

    // 其他文件（视频、图片、文档…）：弹出系统「选择应用打开」界面
    var lastError: Throwable? = null
    for (uri in candidates) {
        val target = withReadGrant(
            context,
            Intent(Intent.ACTION_VIEW).setDataAndType(uri, Util.guessMime(name)),
            uri,
        )
        val chooser = Intent.createChooser(target, "选择应用打开")
        chooser.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        chooser.clipData = target.clipData
        try {
            context.startActivity(chooser)
            return
        } catch (e: Throwable) {
            lastError = e
        }
    }
    showOpenError(context, lastError, onErrorTip)
}

@Composable
private fun TaskCard(
    task: DownloadTask,
    onClickDetail: () -> Unit,
    onAction: () -> Unit,
    onRemove: () -> Unit,
) {
    // 订阅轮询版本号：task 的状态/速度/进度是 Java volatile 原地更新，读到 tick 才会随轮询重组刷新。
    // 只有「进行中 / 正在导出」的任务才跟着每次轮询重组；已完成/暂停/出错的卡片 tick 恒为 0，
    // 状态一变（BxBridge 状态签名不同 → rev 自增，或点暂停/继续时手动 rev++）会重组一次显示新状态，之后不再空转。
    // 注意：derivedStateOf 必须真正取出 .value 使用——之前写成 `val rev by remember { derivedStateOf { ... } }`
    // 却从没访问过 rev，Kotlin 不会调用委托的 getValue，TaskState.rev 根本没被订阅，
    // 结果卡片永远停在首次显示的「解析中…」，下载在后台跑完也不刷新进度和状态。
    val tickState = remember(task) {
        derivedStateOf {
            val r = TaskState.rev
            if (taskIsLive(task) || task.exporting) r else 0
        }
    }
    val tick = tickState.value
    // tick 作为 key：每次轮询（或状态变化）重新取一次任务状态，下面各字段也在重组时直接读到最新值
    val st = remember(task, tick) { task.state }
    val done = st == DownloadTask.DONE
    val name = when {
        !task.filename.isNullOrEmpty() -> task.filename
        st == DownloadTask.ERROR -> "（未能解析链接）"
        else -> "解析中…"
    }
    val sourceShort = BxBridge.taskSourceShort(task.source)
    val doneBytes = task.bytesDone()
    val total = task.total
    val indeterminate = !done && total <= 0 && (st == DownloadTask.PROBING || st == DownloadTask.DOWNLOADING)
    val progress = when {
        done -> 1f
        total > 0 -> (doneBytes.toFloat() / total.toFloat()).coerceIn(0f, 1f)
        else -> 0f
    }
    val progressText = when {
        done -> if (task.exporting) "100% · 正在保存到「下载/BX下载」…"
        else "100% · " + Util.humanSize(if (total > 0) total else doneBytes)
        total > 0 -> "${(doneBytes * 100 / total).toInt()}% · ${Util.humanSize(doneBytes)} / ${Util.humanSize(total)}"
        doneBytes > 0 -> "已下载 " + Util.humanSize(doneBytes)
        else -> "--"
    }
    val speedText = if (st == DownloadTask.DOWNLOADING) Util.fmtSpeed(task.speed) else ""
    val etaText = if (st == DownloadTask.DOWNLOADING && task.speed > 0 && total > doneBytes) {
        "剩 " + Util.humanTime((total - doneBytes) / task.speed)
    } else ""

    val stateText: String
    val stateColor: Color
    when {
        done -> {
            stateText = if (task.exporting) "正在保存…" else "✓ 已完成"
            stateColor = BxColors.ok
        }
        st == DownloadTask.ERROR -> {
            stateText = "✗ 出错"
            stateColor = BxColors.err
        }
        st == DownloadTask.DOWNLOADING -> {
            stateText = "下载中"
            stateColor = BxColors.primary
        }
        st == DownloadTask.PAUSED -> {
            stateText = "已暂停"
            stateColor = BxColors.warn
        }
        st == DownloadTask.PROBING -> {
            stateText = "解析中…"
            stateColor = BxColors.hint
        }
        st == DownloadTask.PAUSING -> {
            stateText = "暂停中…"
            stateColor = BxColors.hint
        }
        st == DownloadTask.CANCELING -> {
            stateText = "正在取消…"
            stateColor = BxColors.hint
        }
        else -> {
            stateText = st
            stateColor = BxColors.hint
        }
    }

    val actionLabel: String? = when {
        st == DownloadTask.DOWNLOADING || st == DownloadTask.PROBING -> "暂停"
        st == DownloadTask.PAUSED || st == DownloadTask.ERROR -> "继续"
        done -> "打开"
        else -> null
    }
    val removeEnabled = st != DownloadTask.CANCELING
    val removeLabel = if (done || st == DownloadTask.PAUSED || st == DownloadTask.ERROR) "移除" else "取消"

    BxCard(
        modifier = Modifier
            .fillMaxWidth()
            .clickFlat { onClickDetail() },
    ) {
        Column(modifier = Modifier.padding(start = 14.dp, top = 12.dp, end = 14.dp, bottom = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (sourceShort.isNotEmpty()) {
                    Box(
                        modifier = Modifier
                            .padding(end = 6.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .background(Color(0xFF1B2333))
                            .padding(horizontal = 7.dp, vertical = 1.dp),
                    ) {
                        Tx(text = sourceShort, color = BxColors.text2, size = 10)
                    }
                }
                Tx(
                    text = name,
                    color = BxColors.text,
                    size = 15,
                    bold = true,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(8.dp))
                Tx(text = stateText, color = stateColor, size = 13, bold = true, maxLines = 1)
            }
            // 进度条 7dp
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 10.dp)
                    .height(7.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(BxColors.track),
            ) {
                if (indeterminate) {
                    IndeterminateBar(color = BxColors.primary, modifier = Modifier.fillMaxSize())
                } else if (progress > 0f) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(progress)
                            .height(7.dp)
                            .background(BxColors.primary),
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Tx(
                    text = progressText,
                    color = BxColors.text2,
                    size = 12,
                    maxLines = 1,
                    modifier = Modifier.weight(1f),
                )
                if (speedText.isNotEmpty()) {
                    Tx(text = speedText, color = BxColors.primary, size = 13, bold = true, maxLines = 1)
                }
                if (etaText.isNotEmpty()) {
                    Tx(
                        text = etaText,
                        color = BxColors.hint,
                        size = 12,
                        maxLines = 1,
                        modifier = Modifier.padding(start = 8.dp),
                    )
                }
            }
            if (actionLabel != null || removeEnabled) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (actionLabel != null) {
                        BxOutlineButton(
                            text = actionLabel,
                            tint = BxColors.primary,
                            bold = true,
                            height = 34.dp,
                            paddingH = 18.dp,
                            onClick = onAction,
                        )
                    }
                    if (removeEnabled) {
                        if (actionLabel != null) Spacer(Modifier.width(8.dp))
                        BxOutlineButton(
                            text = removeLabel,
                            tint = BxColors.text2,
                            bold = false,
                            height = 34.dp,
                            paddingH = 18.dp,
                            onClick = onRemove,
                        )
                    }
                }
            }
        }
    }
}

/** 下载设置请求：顶部说明 + 所属网盘 id（direct / quark / baidu / uc / xunlei）+ 确认回调（实际连接数）。 */
class DownloadSettingsRequest(
    val info: String,
    val driveId: String,
    val onChosen: (Int) -> Unit,
)

@Composable
fun DownloadSettingsDialog(req: DownloadSettingsRequest, onDismiss: () -> Unit) {
    val context = LocalContext.current
    var selected by remember { mutableIntStateOf(BxBridge.mode(context)) }
    val maxH = (LocalConfiguration.current.screenHeightDp * 0.5f).dp
    BxDialog(
        title = "下载设置",
        onDismiss = onDismiss,
        negativeText = "取消",
        positiveText = "开始下载",
        onPositive = {
            BxBridge.setMode(context, selected)
            val conns = BxBridge.connectionsFor(context, req.driveId)
            req.onChosen(conns)
        },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = maxH)
                .verticalScroll(rememberScrollState()),
        ) {
            if (req.info.isNotEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 12.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(BxColors.surface2)
                        .padding(12.dp),
                ) {
                    Tx(text = req.info, color = BxColors.text, size = 12, lineSpacingSp = 3)
                }
            }
            Tx(text = "下载线程数", color = BxColors.text2, size = 12)
            Spacer(Modifier.height(10.dp))
            val rowCount = (DownloadPrefs.MODE_LABELS.size + 2) / 3
            for (row in 0 until rowCount) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = if (row == 0) 0.dp else 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    for (col in 0..2) {
                        val i = row * 3 + col
                        ConnBox(
                            label = DownloadPrefs.MODE_LABELS[i],
                            selected = selected == i,
                            modifier = Modifier.weight(1f),
                            onClick = { selected = i },
                        )
                    }
                }
            }
            Spacer(Modifier.height(14.dp))
            Tx(
                text = connPreviewText(context, selected, req.driveId),
                color = BxColors.primary,
                size = 12,
                bold = true,
                modifier = Modifier.padding(start = 2.dp),
            )
        }
    }
}

@Composable
private fun ConnBox(
    label: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val scale = remember { Animatable(1f) }
    val shape = RoundedCornerShape(9.dp)
    Box(
        modifier = modifier
            .height(40.dp)
            .graphicsLayer {
                scaleX = scale.value
                scaleY = scale.value
            }
            .clickFlat {
                onClick()
                scope.launch {
                    scale.animateTo(1.04f, tween(100, easing = decelEasing(1f)))
                    scale.animateTo(1f, tween(170, easing = decelEasing(1f)))
                }
            }
            .clip(shape)
            .background(if (selected) Color(0xFF2B3B54) else Color(0xFF2C2C2E)),
        contentAlignment = Alignment.Center,
    ) {
        Tx(text = label, color = if (selected) BxColors.primary else BxColors.text, size = 13, bold = true)
    }
}

private fun connPreviewText(context: Context, mode: Int, driveId: String): String {
    val conns = BxBridge.previewConns(context, mode, driveId)
    val how = if (mode > 0) {
        "手动指定"
    } else {
        val nm = BxBridge.sourceName(driveId)
        if (nm.isEmpty()) "直链 · 自动" else "$nm · 自动"
    }
    return "本次将使用 $conns 个连接（$how）"
}

/** 下载历史弹窗：标题带条数、每条是卡片（名字 + 状态/来源/时间），底部「清空下载历史」。 */
@Composable
fun HistoryDialog(
    onDismiss: () -> Unit,
    onPick: (String) -> Unit,
    onCleared: () -> Unit,
) {
    val context = LocalContext.current
    var items by remember { mutableStateOf<List<HistoryStore.Item>?>(null) }
    var clearSignal by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { items = BxBridge.history(context) }
    val list = items ?: return

    if (list.isEmpty()) {
        BxDialog(
            title = "下载历史",
            message = "还没有下载记录。\n点「开始解析」或网盘文件「下载」后，记录会出现在这里，点一条可把链接重新填回输入框。",
            positiveText = "知道了",
            onDismiss = onDismiss,
        )
        return
    }

    val maxH = (LocalConfiguration.current.screenHeightDp * 0.52f).dp
    val df = remember { SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()) }
    BxDialog(
        title = "下载历史（${list.size}）",
        onDismiss = onDismiss,
        positiveText = "关闭",
        dismissSignal = clearSignal,
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = maxH)
                    .verticalScroll(rememberScrollState()),
            ) {
                list.forEach { it ->
                    BxCard(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 8.dp)
                            .clickFlat { onPick(it.url) },
                    ) {
                        Column(modifier = Modifier.padding(start = 12.dp, top = 10.dp, end = 12.dp, bottom = 10.dp)) {
                            val nm = if (it.name.isNullOrEmpty()) BxBridge.shorten(it.url, 46) else it.name
                            Tx(
                                text = nm,
                                color = BxColors.text,
                                size = 13,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            val meta = buildString {
                                val st = BxBridge.stateText(it.state)
                                if (st.isNotEmpty()) append(st).append(" · ")
                                if (it.source.isNotEmpty() && it.source != "direct") {
                                    val sn = BxBridge.sourceName(it.source)
                                    append(if (sn.isEmpty()) it.source else sn).append(" · ")
                                }
                                if (it.time > 0) append(df.format(Date(it.time)))
                            }
                            Tx(
                                text = meta,
                                color = BxColors.hint,
                                size = 11,
                                maxLines = 1,
                                modifier = Modifier.padding(top = 3.dp),
                            )
                        }
                    }
                }
            }
            val clearShape = RoundedCornerShape(9.dp)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 2.dp)
                    .pressClickable {
                        if (clearSignal == 0) {
                            onCleared()
                            // 触发 BxDialog 完整退场动画（缩放 + 淡出 + 模糊反向），动画结束后再真正关闭弹窗
                            clearSignal++
                        }
                    }
                    .clip(clearShape)
                    .background(BxColors.buttonBg)
                    .padding(top = 10.dp, bottom = 6.dp),
                contentAlignment = Alignment.Center,
            ) {
                Tx(text = "清空下载历史", color = BxColors.err, size = 13)
            }
        }
    }
}