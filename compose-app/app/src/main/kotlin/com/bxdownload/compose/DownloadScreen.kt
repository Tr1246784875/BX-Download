package com.bxdownload.compose

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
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

/** 下载页：问候时钟、输入卡片、任务列表、下载设置弹窗、详情 / 取消确认弹窗。 */
@Composable
fun DownloadScreen(
    scrollState: LazyListState,
    onOpenHistory: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val keyboard = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current

    var tip by remember { mutableStateOf<Pair<String, String>?>(null) }
    var settingsReq by remember { mutableStateOf<DownloadSettingsRequest?>(null) }
    var confirmCancel by remember { mutableStateOf<DownloadTask?>(null) }
    val initialTasks = remember { TaskState.tasks.toSet() }

    fun startClick() {
        var code = DraftState.code.trim()
        val text = DraftState.links
        if (code.isEmpty()) {
            val auto = BxBridge.extractCode(text)
            if (auto.isNotEmpty()) {
                code = auto
                DraftState.code = code
            }
        }
        val res = LinkParser.parseLinks(text)
        if (res.links.isEmpty()) {
            val msg = if (res.problems.isNotEmpty()) BxBridge.joinLines(res.problems, 8)
            else "请先在上面的输入框里粘贴下载链接（每行一个）。"
            tip = "提示" to msg
            return
        }
        var usedCode = false
        if (code.isNotEmpty()) {
            for (i in res.links.indices) {
                val before = res.links[i]
                val after = LinkParser.attachCode(before, code)
                if (after != before) {
                    res.links[i] = after
                    usedCode = true
                }
            }
        }
        val first = res.links[0]
        val info = buildString {
            if (res.links.size == 1) {
                append("链接：").append(BxBridge.shorten(first, 120))
            } else {
                append("共 ").append(res.links.size).append(" 条链接\n第一条：").append(BxBridge.shorten(first, 100))
            }
            if (usedCode) append("\n提取码：").append(code).append("（已自动附加到链接）")
        }
        settingsReq = DownloadSettingsRequest(info, "direct") { conns ->
            for (url in res.links) BxBridge.manager(context).add(url, conns)
            DraftState.links = ""
            try {
                keyboard?.hide()
                focusManager.clearFocus()
            } catch (_: Throwable) {
            }
            BxBridge.requestRuntimePermissions(context)
            if (res.problems.isNotEmpty()) {
                tip = "有链接被跳过" to BxBridge.joinLines(res.problems, 8)
            }
        }
    }

    fun onActionClick(t: DownloadTask) {
        when (t.state) {
            DownloadTask.DOWNLOADING, DownloadTask.PROBING -> t.pause()
            DownloadTask.PAUSED, DownloadTask.ERROR -> t.start()
            DownloadTask.DONE -> openTask(context, t) { title, msg -> tip = title to msg }
        }
    }

    fun onRemoveClick(t: DownloadTask) {
        if (t.state == DownloadTask.DONE || t.state == DownloadTask.CANCELED) {
            BxBridge.removeTask(context, t)
        } else {
            confirmCancel = t
        }
    }

    EdgeBlurLazyColumn(
        state = scrollState,
        contentPadding = PaddingValues(start = 14.dp, top = 10.dp, end = 14.dp, bottom = 104.dp),
    ) {
        // 首页问候 + 大字时钟 + 日期（独立小组件：只在分钟变化时重组，不拖累整页）
        HomeClockBlock()

        // 输入卡片
        BxCard(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(14.dp)) {
                Tx(text = "① 粘贴下载链接（每行一个）", color = BxColors.text, size = 13, bold = true)
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.Top) {
                    BxTextField(
                        value = DraftState.links,
                        onValueChange = { DraftState.links = it },
                        hint = "粘贴直链，每行一个",
                        modifier = Modifier.weight(1f),
                        minHeight = 84.dp,
                    )
                    Spacer(Modifier.width(8.dp))
                    BxOutlineButton(
                        text = "📋",
                        modifier = Modifier.width(52.dp),
                        tint = BxColors.primary,
                        bold = false,
                        fontSize = 20,
                        height = 84.dp,
                        paddingH = 0.dp,
                        onClick = { BxBridge.pasteFromClipboard(context, manual = true) },
                    )
                }
                Spacer(Modifier.height(12.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    BxTextField(
                        value = DraftState.code,
                        onValueChange = { DraftState.code = it },
                        hint = "提取码",
                        singleLine = true,
                        height = 50.dp,
                        maxLength = 8,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(8.dp))
                    BxPrimaryButton(
                        text = "▶  开始解析",
                        modifier = Modifier.weight(1.5f),
                        height = 50.dp,
                        paddingH = 0.dp,
                        corner = 16.dp,
                        fontSize = 16,
                        onClick = { startClick() },
                    )
                }
            }
        }

        // 任务标题行
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 16.dp, bottom = 8.dp)
                .padding(start = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Tx(
                text = "② 下载任务",
                color = BxColors.text,
                size = 14,
                bold = true,
                modifier = Modifier.weight(1f),
            )
            val active = TaskState.activeCount
            val summary = if (active > 0) {
                "总速度 ${Util.fmtSpeed(TaskState.totalSpeed)} · $active 个下载中"
            } else {
                "总速度 ${Util.fmtSpeed(TaskState.totalSpeed)}"
            }
            Tx(text = summary, color = BxColors.primary, size = 12, bold = true, maxLines = 1)
        }

        if (TaskState.tasks.isEmpty()) {
            Tx(
                text = "还没有任务\n粘贴直链解析，或去「网盘」选文件下载",
                color = BxColors.hint,
                size = 13,
                textAlign = TextAlign.Center,
                lineSpacingSp = 4,
                modifier = Modifier.fillMaxWidth().padding(top = 34.dp, bottom = 34.dp),
            )
        } else {
            TaskState.tasks.forEachIndexed { index, task ->
                key(task) {
                    val animate = task !in initialTasks
                    val card: @Composable () -> Unit = {
                        TaskCard(
                            task = task,
                            onClickDetail = { tip = taskTitle(task) to detailsText(task) },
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

    // 历史入口由顶栏「历史」触发，这里保留参数以兼容调用（下载页本身不再放历史按钮）
    @Suppress("UNUSED_VARIABLE")
    val historyEntry = onOpenHistory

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
    confirmCancel?.let { task ->
        BxDialog(
            title = "确认取消",
            message = "取消后会删除这个任务已经下载的未完成文件，确定吗？",
            negativeText = "再想想",
            positiveText = "取消任务",
            onDismiss = { confirmCancel = null },
            onPositive = { BxBridge.removeTask(context, task) },
        )
    }
}

/** 首页问候 + 时钟：按分钟对齐刷新，只有这块文本重组，滚动/输入时不再每秒全页重组。 */
@Composable
private fun HomeClockBlock() {
    var minuteTick by remember { mutableLongStateOf(System.currentTimeMillis() / 60000L) }
    LaunchedEffect(Unit) {
        while (true) {
            val now = System.currentTimeMillis()
            val nextMinute = 60000L - (now % 60000L) + 30L
            delay(nextMinute)
            minuteTick = System.currentTimeMillis() / 60000L
        }
    }
    val timeMs = remember(minuteTick) { minuteTick * 60000L }
    val cal = remember(minuteTick) { Calendar.getInstance().apply { time = Date(timeMs) } }
    val hour = cal.get(Calendar.HOUR_OF_DAY)
    val clock = remember(minuteTick) { String.format(Locale.getDefault(), "%02d:%02d", hour, cal.get(Calendar.MINUTE)) }
    val dateText = remember(minuteTick) {
        SimpleDateFormat("M月d日 EEEE", Locale.CHINA).format(Date(timeMs))
    }
    Column(modifier = Modifier.padding(start = 6.dp, top = 4.dp).padding(bottom = 12.dp)) {
        Tx(text = greetingFor(hour), color = BxColors.text2, size = 14)
        Tx(
            text = clock,
            color = BxColors.text,
            size = 58,
            bold = true,
            letterSpacingEm = 0.02f,
            modifier = Modifier.padding(top = 2.dp),
        )
        Tx(text = dateText, color = BxColors.hint, size = 12, modifier = Modifier.padding(top = 4.dp))
    }
}

private fun greetingFor(h: Int): String = when {
    h < 5 -> "夜深了，注意休息"
    h < 8 -> "早上好，新的一天开始啦"
    h < 11 -> "上午好"
    h < 13 -> "中午好，记得按时吃饭"
    h < 17 -> "下午好"
    h < 19 -> "傍晚好"
    h < 23 -> "晚上好"
    else -> "夜深了，注意休息"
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

private fun openTask(context: Context, t: DownloadTask, onErrorTip: (String, String) -> Unit) {
    val intent = Intent(Intent.ACTION_VIEW).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    var uri: Uri? = null
    val path = t.path
    if (path != null && path.exists()) {
        uri = Uri.parse("content://" + context.packageName + ".files/" + Uri.encode(path.name))
    } else if (!t.savedUri.isNullOrEmpty()) {
        uri = Uri.parse(t.savedUri)
    }
    if (uri == null) {
        Toast.makeText(context, "文件已经被移走了～可以到系统的「文件管理 → 下载」里找找看。", Toast.LENGTH_LONG).show()
        return
    }
    intent.setDataAndType(uri, Util.guessMime(t.filename))
    intent.clipData = ClipData.newRawUri("", uri)
    try {
        context.startActivity(intent)
    } catch (_: ActivityNotFoundException) {
        onErrorTip(
            "没有能打开它的应用",
            "手机上没有装能播放/打开这种文件的软件。\n可以去系统的「文件管理 → 下载」里找到它・用别的软件打开。",
        )
    } catch (e: Throwable) {
        Toast.makeText(context, "打开失败：" + e.message, Toast.LENGTH_LONG).show()
    }
}

@Composable
private fun TaskCard(
    task: DownloadTask,
    onClickDetail: () -> Unit,
    onAction: () -> Unit,
    onRemove: () -> Unit,
) {
    // 订阅轮询版本号：task 的状态/速度/进度是 Java volatile 原地更新，读到 rev 才会随轮询重组刷新
    @Suppress("UNUSED_VARIABLE")
    val rev = TaskState.rev
    val st = task.state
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
        done -> if (task.exporting) "100% · 正在保存到系统「下载」…"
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
                        onCleared()
                        onDismiss()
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