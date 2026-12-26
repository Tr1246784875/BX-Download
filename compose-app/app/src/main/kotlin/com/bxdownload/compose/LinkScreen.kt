package com.bxdownload.compose

import android.content.Intent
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
import com.bxdownload.engine.DouyinParser
import com.bxdownload.engine.LinkParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** 链接页：问候时钟 + 粘贴链接卡片（直链下载 + 抖音自动解析预览下载）。 */
@Composable
fun LinkScreen(
    scrollState: LazyListState,
    onTaskStarted: () -> Unit,
) {
    val context = LocalContext.current
    val keyboard = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current

    val scope = rememberCoroutineScope()
    var tip by remember { mutableStateOf<Pair<String, String>?>(null) }
    var settingsReq by remember { mutableStateOf<DownloadSettingsRequest?>(null) }

    // ---------------- 抖音自动解析状态 ----------------
    var dyUrl by remember { mutableStateOf("") }
    var dyLoading by remember { mutableStateOf(false) }
    var dyItem by remember { mutableStateOf<DouyinParser.Item?>(null) }
    var dyError by remember { mutableStateOf("") }
    var dyJob by remember { mutableStateOf<Job?>(null) }

    fun clearDouyin() {
        dyJob?.cancel()
        dyJob = null
        dyUrl = ""
        dyLoading = false
        dyItem = null
        dyError = ""
    }

    /** 启动一次抖音解析（先等防抖时间，再在 IO 线程抓分享页）；结果回来时若链接已变则丢弃。 */
    fun parseDouyin(url: String, waitMs: Long) {
        dyJob?.cancel()
        dyUrl = url
        dyLoading = true
        dyItem = null
        dyError = ""
        dyJob = scope.launch {
            if (waitMs > 0) delay(waitMs)
            val result = withContext(Dispatchers.IO) {
                runCatching { DouyinParser.parse(url) }
            }
            if (dyUrl != url) return@launch
            result.onSuccess {
                dyItem = it
                dyError = ""
            }.onFailure {
                dyItem = null
                val ex = it as? Exception
                dyError = ex?.message?.takeIf { m -> m.isNotBlank() }
                    ?: BxBridge.friendly(ex ?: Exception(it.message ?: "解析失败"))
            }
            dyLoading = false
        }
    }

    // 输入框里的链接变化时自动识别抖音链接：命中就防抖解析，链接去掉就清空卡片
    LaunchedEffect(DraftState.links) {
        val url = DouyinParser.findDouyinUrl(DraftState.links)
        if (url.isEmpty()) {
            if (dyUrl.isNotEmpty() || dyItem != null || dyError.isNotEmpty() || dyLoading) clearDouyin()
        } else if (url != dyUrl || (dyItem == null && dyError.isEmpty() && !dyLoading)) {
            parseDouyin(url, 450L)
        }
    }

    fun hideKeyboardAndFocus() {
        try {
            keyboard?.hide()
            focusManager.clearFocus()
        } catch (_: Throwable) {
        }
    }

    fun previewDouyin() {
        val item = dyItem ?: return
        val intent = Intent(context, DouyinPreviewActivity::class.java)
        intent.putExtra(
            DouyinPreviewActivity.EXTRA_TYPE,
            if (item.gallery) DouyinPreviewActivity.TYPE_GALLERY else DouyinPreviewActivity.TYPE_VIDEO,
        )
        intent.putExtra(DouyinPreviewActivity.EXTRA_TITLE, item.title)
        if (item.gallery) {
            intent.putStringArrayListExtra(DouyinPreviewActivity.EXTRA_IMAGES, ArrayList(item.images))
        } else {
            intent.putExtra(DouyinPreviewActivity.EXTRA_VIDEO, item.videoUrl)
            intent.putExtra(DouyinPreviewActivity.EXTRA_COVER, item.coverUrl)
        }
        try {
            context.startActivity(intent)
        } catch (e: Exception) {
            tip = "提示" to BxBridge.friendly(e)
        }
    }

    fun downloadDouyin() {
        val item = dyItem ?: return
        val base = DouyinParser.safeName(item.title, "douyin")
        if (!item.gallery) {
            val video = item.videoUrl
            if (video.isBlank()) {
                tip = "提示" to "没有可下载的视频地址，请重新解析。"
                return
            }
            settingsReq = DownloadSettingsRequest(
                "抖音视频：${BxBridge.shorten(item.title, 80)}\n无水印 1080p，保存为 ${BxBridge.shorten(base, 40)}.mp4",
                "direct",
            ) { conns ->
                BxBridge.manager(context).add(
                    video,
                    conns,
                    "",
                    DouyinParser.REFERER,
                    DouyinParser.UA,
                    "douyin",
                    "$base.mp4",
                )
                DraftState.links = ""
                clearDouyin()
                hideKeyboardAndFocus()
                BxBridge.requestRuntimePermissions(context)
                onTaskStarted()
            }
        } else {
            val urls = item.images.toList()
            if (urls.isEmpty()) {
                tip = "提示" to "图集里没有可下载的图片，请重新解析。"
                return
            }
            val digits = maxOf(2, urls.size.toString().length)
            settingsReq = DownloadSettingsRequest(
                "抖音图集：${BxBridge.shorten(item.title, 80)}\n共 ${urls.size} 张原图，保存为 ${BxBridge.shorten(base, 36)}_01 ~ ${BxBridge.shorten(base, 36)}_${String.format(Locale.US, "%0${digits}d", urls.size)}.webp",
                "direct",
            ) { conns ->
                val manager = BxBridge.manager(context)
                for ((index, url) in urls.withIndex()) {
                    val num = String.format(Locale.US, "%0${digits}d", index + 1)
                    val name = "${base}_$num.${DouyinParser.imageExt(url)}"
                    manager.add(
                        url,
                        conns,
                        "",
                        DouyinParser.REFERER,
                        DouyinParser.UA,
                        "douyin",
                        name,
                    )
                }
                DraftState.links = ""
                clearDouyin()
                hideKeyboardAndFocus()
                BxBridge.requestRuntimePermissions(context)
                onTaskStarted()
            }
        }
    }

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
        // 输入的是抖音分享链接 / 短链：直接下载已解析好的作品（未解析好时先提示，不当作普通直链）
        if (DouyinParser.containsDouyinLink(DraftState.links)) {
            val item = dyItem
            if (item != null && !dyLoading) {
                downloadDouyin()
            } else if (dyLoading) {
                tip = "提示" to "抖音链接正在解析中，稍等片刻再点下载；解析完成后卡片上也会出现「预览」和下载按钮。"
            } else {
                val url = DouyinParser.findDouyinUrl(DraftState.links)
                if (url.isNotEmpty()) {
                    parseDouyin(url, 0L)
                    tip = "提示" to "刚才的抖音链接没解析成功，已重新解析一次。若仍失败，请确认作品未删除且不是私密作品。"
                }
            }
            return
        }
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
            hideKeyboardAndFocus()
            BxBridge.requestRuntimePermissions(context)
            // 任务已加入，自动跳到「下载」页查看进度
            onTaskStarted()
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
                        hint = "粘贴视频直链、下载链接，或抖音分享链接 / 文案，每行一个",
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
            }
        }

        // 抖音自动解析结果卡片（解析中 / 失败 / 封面+标题+预览+下载）
        if (dyUrl.isNotBlank() || dyLoading || dyItem != null || dyError.isNotBlank()) {
            DouyinResultCard(
                loading = dyLoading,
                item = dyItem,
                error = dyError,
                url = dyUrl,
                onRetry = {
                    val u = DouyinParser.findDouyinUrl(DraftState.links)
                    if (u.isNotEmpty()) parseDouyin(u, 0L)
                },
                onPreview = { previewDouyin() },
                onDownload = { downloadDouyin() },
            )
        }

        // 简单说明卡片
        BxCard(
            modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
            bg = BxColors.surface,
        ) {
            Column(modifier = Modifier.padding(14.dp)) {
                Tx(text = "支持 http / https 直链、thunder:// 专用链与抖音分享链接", color = BxColors.text2, size = 13, bold = true)
                Tx(
                    text = "· 粘贴抖音分享链接或整段文案会自动解析：短视频可预览并下载无水印 1080p 视频，图集可滑动预览并一键下载全部原图\n· 抖音链接在输入框里，点「解析下载」或卡片上的按钮即可；下载任务与实时进度在底部「下载」页查看\n· 网盘文件先到「网盘」页登录后浏览，点文件即可加入下载\n· 解析下载后会自动跳到「下载」页查看进度",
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