package com.bxdownload.compose

import android.widget.Toast
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.unit.dp
import com.bxdownload.engine.LinkParser
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** 链接页：问候时钟 + 粘贴链接卡片（解析下载 / 在线观看视频）。 */
@Composable
fun LinkScreen(
    scrollState: LazyListState,
    onTaskStarted: () -> Unit,
) {
    val context = LocalContext.current
    val keyboard = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current

    var tip by remember { mutableStateOf<Pair<String, String>?>(null) }
    var settingsReq by remember { mutableStateOf<DownloadSettingsRequest?>(null) }

    /** 统一解析输入框链接并自动附加提取码；没有可用链接时弹提示并返回空列表。 */
    fun resolveInput(): List<String>? {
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
            else "请先在上面的输入框里粘贴视频直链或下载链接（每行一个）。"
            tip = "提示" to msg
            return null
        }
        if (code.isNotEmpty()) {
            for (i in res.links.indices) {
                res.links[i] = LinkParser.attachCode(res.links[i], code)
            }
        }
        return res.links
    }

    fun startClick() {
        val links = resolveInput() ?: return
        val code = DraftState.code.trim()
        val first = links[0]
        val info = buildString {
            if (links.size == 1) {
                append("链接：").append(BxBridge.shorten(first, 120))
            } else {
                append("共 ").append(links.size).append(" 条链接\n第一条：").append(BxBridge.shorten(first, 100))
            }
            if (code.isNotEmpty()) append("\n提取码：").append(code).append("（已自动附加到链接）")
        }
        settingsReq = DownloadSettingsRequest(info, "direct") { conns ->
            for (url in links) BxBridge.manager(context).add(url, conns)
            DraftState.links = ""
            try {
                keyboard?.hide()
                focusManager.clearFocus()
            } catch (_: Throwable) {
            }
            BxBridge.requestRuntimePermissions(context)
            // 任务已加入，自动跳到「下载」页查看进度
            onTaskStarted()
        }
    }

    fun watchClick() {
        val links = resolveInput() ?: return
        val first = links[0]
        if (LinkParser.isSharePage(first)) {
            tip = "这个链接不能直接播放" to
                "你粘贴的是网盘分享页面，不是视频直链，不能直接在线播放。\n\n" +
                "请先到「网盘」页登录对应网盘并打开文件列表，点视频右侧的「观看」即可在线播放；也可以把文件保存到自己的网盘后再观看。"
            return
        }
        if (links.size > 1) {
            Toast.makeText(context, "已选择第一条链接在线观看", Toast.LENGTH_SHORT).show()
        }
        try {
            BxBridge.openPlayer(context, first, BxBridge.nameFromUrl(first))
        } catch (e: Throwable) {
            tip = "无法打开播放器" to "打开在线播放页失败：${BxBridge.friendly(Exception(e.message ?: "未知错误"))}"
        }
    }

    EdgeBlurLazyColumn(
        state = scrollState,
        contentPadding = PaddingValues(start = 14.dp, top = 10.dp, end = 14.dp, bottom = 104.dp),
    ) {
        // 首页问候 + 大字时钟 + 日期（独立小组件：只在分钟变化时重组，不拖累整页）
        LinkClockBlock()

        // 输入卡片
        BxCard(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(14.dp)) {
                Tx(text = "① 粘贴链接（每行一个）", color = BxColors.text, size = 13, bold = true)
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.Top) {
                    BxTextField(
                        value = DraftState.links,
                        onValueChange = { DraftState.links = it },
                        hint = "粘贴视频直链或下载链接，每行一个",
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
                        text = "▶ 解析下载",
                        modifier = Modifier.weight(1.5f),
                        height = 50.dp,
                        paddingH = 0.dp,
                        corner = 16.dp,
                        fontSize = 16,
                        onClick = { startClick() },
                    )
                }
                Spacer(Modifier.height(10.dp))
                BxOutlineButton(
                    text = "▶ 在线观看视频",
                    modifier = Modifier.fillMaxWidth(),
                    tint = BxColors.primary,
                    bold = true,
                    fontSize = 15,
                    height = 46.dp,
                    paddingH = 0.dp,
                    corner = 16.dp,
                    onClick = { watchClick() },
                )
                Tx(
                    text = "视频直链可直接在线观看；网盘里的视频在「网盘」页文件右侧点「观看」。",
                    color = BxColors.hint,
                    size = 11,
                    lineSpacingSp = 2,
                    modifier = Modifier.padding(start = 2.dp, top = 8.dp, bottom = 2.dp),
                )
            }
        }

        // 简单说明卡片
        BxCard(
            modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
            bg = BxColors.surface,
        ) {
            Column(modifier = Modifier.padding(14.dp)) {
                Tx(text = "支持 http / https 直链与 thunder:// 专用链", color = BxColors.text2, size = 13, bold = true)
                Tx(
                    text = "· 下载任务与实时进度在底部「下载」页查看\n· 视频直链点「在线观看视频」即可边下边看，不占用下载任务\n· 网盘文件先到「网盘」页登录，展开列表后点视频右侧的「观看」",
                    color = BxColors.hint,
                    size = 12,
                    lineSpacingSp = 3,
                    modifier = Modifier.padding(top = 6.dp),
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
}

/** 首页问候 + 时钟：按分钟对齐刷新，只有这块文本重组，减少整页重组。 */
@Composable
private fun LinkClockBlock() {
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
    val clock = remember(minuteTick) {
        String.format(Locale.getDefault(), "%02d:%02d", hour, cal.get(Calendar.MINUTE))
    }
    val dateText = remember(minuteTick) {
        SimpleDateFormat("M月d日 EEEE", Locale.CHINA).format(Date(timeMs))
    }
    Column(modifier = Modifier.padding(start = 6.dp, top = 4.dp).padding(bottom = 12.dp)) {
        Tx(text = greetingForHour(hour), color = BxColors.text2, size = 14)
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

private fun greetingForHour(h: Int): String = when {
    h < 5 -> "夜深了，注意休息"
    h < 8 -> "早上好，新的一天开始啦"
    h < 11 -> "上午好"
    h < 13 -> "中午好，记得按时吃饭"
    h < 17 -> "下午好"
    h < 19 -> "傍晚好"
    h < 23 -> "晚上好"
    else -> "夜深了，注意休息"
}