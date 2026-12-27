package com.bxdownload.compose

import android.content.Intent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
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

/** 链接页：问候时钟 + 粘贴自动解析卡片（普通直链与抖音链接均自动解析，结果选择后再下载）。 */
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

    // ---------------- 普通链接解析结果状态 ----------------
    var directLinks by remember { mutableStateOf<List<String>>(emptyList()) }
    var directProblems by remember { mutableStateOf<List<String>>(emptyList()) }
    var directSelected by remember { mutableStateOf<Set<Int>>(emptySet()) }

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

    fun hideKeyboardAndFocus() {
        try {
            keyboard?.hide()
            focusManager.clearFocus()
        } catch (_: Throwable) {
        }
    }

    /** 打开抖音作品预览页；图集传 index 表示从点击的那张开始看。 */
    fun previewDouyin(index: Int = 0) {
        val item = dyItem ?: return
        val intent = Intent(context, DouyinPreviewActivity::class.java)
        intent.putExtra(
            DouyinPreviewActivity.EXTRA_TYPE,
            if (item.gallery) DouyinPreviewActivity.TYPE_GALLERY else DouyinPreviewActivity.TYPE_VIDEO,
        )
        intent.putExtra(DouyinPreviewActivity.EXTRA_TITLE, item.title)
        if (item.gallery) {
            intent.putStringArrayListExtra(DouyinPreviewActivity.EXTRA_IMAGES, ArrayList(item.images))
            intent.putExtra(
                DouyinPreviewActivity.EXTRA_INDEX,
                index.coerceIn(0, (item.images.size - 1).coerceAtLeast(0)),
            )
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

    /** 下载抖音短视频（无水印 1080p）。 */
    fun downloadDouyinVideo() {
        val item = dyItem ?: return
        val video = item.videoUrl
        if (video.isBlank()) {
            tip = "提示" to "没有可下载的视频地址，请重新解析。"
            return
        }
        val base = DouyinParser.safeName(item.title, "douyin")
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
            hideKeyboardAndFocus()
            BxBridge.requestRuntimePermissions(context)
            onTaskStarted()
        }
    }

    /** 下载图集里指定的图片序号（单张 / 多选 / 全部都走这里；文件名保留原图序号）。 */
    fun downloadDouyinImages(indices: List<Int>) {
        val item = dyItem ?: return
        val picked = indices.distinct().sorted().filter { it in item.images.indices }
        if (picked.isEmpty()) {
            tip = "提示" to "图集里没有可下载的图片，请重新解析。"
            return
        }
        val base = DouyinParser.safeName(item.title, "douyin")
        val digits = maxOf(2, item.images.size.toString().length)
        val scopeText = when {
            picked.size == item.images.size -> "全部 ${picked.size} 张原图"
            picked.size == 1 -> "第 ${picked[0] + 1} 张原图"
            else -> "已选 ${picked.size} 张原图"
        }
        val saveText = if (picked.size == 1) {
            val num = String.format(Locale.US, "%0${digits}d", picked[0] + 1)
            "保存为 ${BxBridge.shorten(base, 36)}_$num.${DouyinParser.imageExt(item.images[picked[0]])}"
        } else {
            "保存为 ${BxBridge.shorten(base, 36)}_01 ~ ${BxBridge.shorten(base, 36)}_${
                String.format(Locale.US, "%0${digits}d", item.images.size)
            }.webp（按原图序号）"
        }
        settingsReq = DownloadSettingsRequest(
            "抖音图集：${BxBridge.shorten(item.title, 80)}\n$scopeText，$saveText",
            "direct",
        ) { conns ->
            val manager = BxBridge.manager(context)
            for (idx in picked) {
                val url = item.images[idx]
                val num = String.format(Locale.US, "%0${digits}d", idx + 1)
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
            hideKeyboardAndFocus()
            BxBridge.requestRuntimePermissions(context)
            onTaskStarted()
        }
    }

    /** 下载普通直链解析结果里的指定序号（单条 / 下载所选）。 */
    fun doDirectDownload(indices: List<Int>) {
        val urls = indices.distinct().sorted().mapNotNull { directLinks.getOrNull(it) }
        if (urls.isEmpty()) return
        val code = DraftState.code.trim()
        val info = buildString {
            if (urls.size == 1) {
                append("链接：").append(BxBridge.shorten(urls[0], 120))
            } else {
                append("共 ").append(urls.size).append(" 条链接\n第一条：").append(BxBridge.shorten(urls[0], 100))
            }
            if (code.isNotEmpty()) append("\n提取码：").append(code).append("（已自动附加到链接）")
        }
        settingsReq = DownloadSettingsRequest(info, "direct") { conns ->
            for (url in urls) BxBridge.manager(context).add(url, conns)
            hideKeyboardAndFocus()
            BxBridge.requestRuntimePermissions(context)
            onTaskStarted()
        }
    }

    /**
     * 输入框内容变化时自动解析（不再需要「解析」按钮）：
     * - 抖音链接：防抖后自动解析并展示下方卡片；
     * - 普通链接：防抖后自动识别直链并展示下方结果卡片，不自动开始下载；
     * - 清空输入或链接切换时，先收起旧结果并取消未完成的解析。
     */
    LaunchedEffect(DraftState.links, DraftState.code) {
        val text = DraftState.links
        if (directLinks.isNotEmpty() || directProblems.isNotEmpty() || directSelected.isNotEmpty()) {
            directLinks = emptyList()
            directProblems = emptyList()
            directSelected = emptySet()
        }

        val dyFound = DouyinParser.findDouyinUrl(text)
        if (DouyinParser.containsDouyinLink(text)) {
            if (dyFound.isEmpty()) {
                clearDouyin()
            } else if (dyFound != dyUrl || (dyItem == null && dyError.isEmpty() && !dyLoading)) {
                parseDouyin(dyFound, 450L)
            }
            return@LaunchedEffect
        }

        if (dyUrl.isNotEmpty() || dyItem != null || dyError.isNotEmpty() || dyLoading) clearDouyin()
        if (text.isBlank()) return@LaunchedEffect

        var code = DraftState.code.trim()
        if (code.isEmpty()) {
            val auto = BxBridge.extractCode(text)
            if (auto.isNotEmpty()) {
                code = auto
                DraftState.code = auto // 会触发本 LaunchedEffect 以新提取码重新解析
            }
        }

        delay(450L)

        val res = withContext(Dispatchers.IO) {
            runCatching { LinkParser.parseLinks(text) }.getOrNull()
        } ?: return@LaunchedEffect
        if (DraftState.links != text || res.links.isEmpty()) return@LaunchedEffect
        if (code.isNotEmpty()) {
            for (i in res.links.indices) {
                res.links[i] = LinkParser.attachCode(res.links[i], code)
            }
        }
        directLinks = res.links
        directProblems = res.problems
        directSelected = res.links.indices.toSet()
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
                        hint = "输入下载链接",
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(16.dp))
                            .animateContentSize(
                                animationSpec = tween(durationMillis = 260, easing = decelEasing(1.5f)),
                                alignment = Alignment.TopStart,
                            ),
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
                        onClick = {
                            // 粘贴新链接时直接替换掉输入框里的旧链接，不再追加
                            if (!BxBridge.pasteReplaceFromClipboard(context)) {
                                tip = "提示" to "剪贴板里没有可粘贴的内容，请先复制链接。"
                            } else {
                                hideKeyboardAndFocus()
                            }
                        },
                    )
                }
                Spacer(Modifier.height(12.dp))
                BxTextField(
                    value = DraftState.code,
                    onValueChange = { DraftState.code = it },
                    hint = "提取码（选填）",
                    singleLine = true,
                    height = 50.dp,
                    maxLength = 8,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }

        // 普通链接解析结果卡片（在输入框下方，带展开动画；勾选后再点下载）
        AnimatedVisibility(
            visible = directLinks.isNotEmpty(),
            enter = expandVertically(
                animationSpec = tween(durationMillis = 280, easing = decelEasing(1.5f)),
                expandFrom = Alignment.Top,
            ) + fadeIn(animationSpec = tween(durationMillis = 200, delayMillis = 40)),
            exit = shrinkVertically(
                animationSpec = tween(durationMillis = 180, easing = decelEasing(1f)),
                shrinkTowards = Alignment.Top,
            ) + fadeOut(animationSpec = tween(durationMillis = 120)),
        ) {
            DirectResultCard(
                links = directLinks,
                problems = directProblems,
                selected = directSelected,
                onToggle = { i ->
                    directSelected = if (i in directSelected) directSelected - i else directSelected + i
                },
                onSelectAll = { directSelected = directLinks.indices.toSet() },
                onClearSelection = { directSelected = emptySet() },
                onDownloadOne = { i -> doDirectDownload(listOf(i)) },
                onDownloadSelected = { doDirectDownload(directSelected.sorted()) },
            )
        }

        // 抖音解析结果卡片（展开动画；解析中 / 失败 / 视频点击封面预览 / 图集双列）
        val showDouyinCard = dyUrl.isNotBlank() || dyLoading || dyItem != null || dyError.isNotBlank()
        AnimatedVisibility(
            visible = showDouyinCard,
            enter = expandVertically(
                animationSpec = tween(durationMillis = 280, easing = decelEasing(1.5f)),
                expandFrom = Alignment.Top,
            ) + fadeIn(animationSpec = tween(durationMillis = 200, delayMillis = 40)),
            exit = shrinkVertically(
                animationSpec = tween(durationMillis = 180, easing = decelEasing(1f)),
                shrinkTowards = Alignment.Top,
            ) + fadeOut(animationSpec = tween(durationMillis = 120)),
        ) {
            DouyinResultCard(
                loading = dyLoading,
                item = dyItem,
                error = dyError,
                url = dyUrl,
                onRetry = {
                    val u = DouyinParser.findDouyinUrl(DraftState.links)
                    if (u.isNotEmpty()) parseDouyin(u, 0L)
                },
                onPreviewVideo = { previewDouyin(0) },
                onPreviewImage = { idx -> previewDouyin(idx) },
                onDownloadVideo = { downloadDouyinVideo() },
                onDownloadImages = { list -> downloadDouyinImages(list) },
            )
        }

        // 页面底部功能小方块
        LinkFeatureRow()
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

/** 页面底部功能展示：两个小方块，居中排列。 */
@Composable
private fun LinkFeatureRow() {
    Row(
        modifier = Modifier.fillMaxWidth().padding(top = 14.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        LinkFeatureTile(
            iconRes = R.drawable.ic_feature_douyin,
            title = "抖音短视频解析",
            subtitle = "视频 / 图集",
            tint = Color(0xFF4FD8FF),
        )
        Spacer(Modifier.width(12.dp))
        LinkFeatureTile(
            iconRes = R.drawable.ic_tab_link,
            title = "全能下载链接解析",
            subtitle = "直链 / 分享链接",
            tint = BxColors.primary,
        )
    }
}

@Composable
private fun LinkFeatureTile(
    iconRes: Int,
    title: String,
    subtitle: String,
    tint: Color,
) {
    BxCard(modifier = Modifier.size(120.dp), corner = 16.dp, bg = BxColors.surface) {
        Column(
            modifier = Modifier.fillMaxSize().padding(horizontal = 8.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(BxColors.surface2),
                contentAlignment = Alignment.Center,
            ) {
                Image(
                    painter = painterResource(iconRes),
                    contentDescription = title,
                    modifier = Modifier.size(20.dp),
                    colorFilter = ColorFilter.tint(tint),
                )
            }
            Spacer(Modifier.height(8.dp))
            Tx(
                text = title,
                color = BxColors.text,
                size = 12,
                bold = true,
                maxLines = 2,
                textAlign = TextAlign.Center,
                lineSpacingSp = 1,
            )
            Spacer(Modifier.height(3.dp))
            Tx(
                text = subtitle,
                color = BxColors.hint,
                size = 10,
                maxLines = 1,
                textAlign = TextAlign.Center,
            )
        }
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