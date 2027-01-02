package com.bxdownload.compose


import com.bxdownload.compose.glassbar.GlassButton
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.bxdownload.engine.DouyinParser
import com.kyant.backdrop.backdrops.layerBackdrop as kyantLayerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop as rememberKyantLayerBackdrop
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import kotlin.math.roundToInt

/**
 * 抖音解析结果卡片：
 * - 短视频：解析中 / 失败重试 / 点击封面即可预览 + 下方「下载视频」；
 * - 图集：双列图片列表，每张可点击预览、单独下载、左上角多选，底部「下载所选 / 全部下载」。
 */
@Composable
fun DouyinResultCard(
    loading: Boolean,
    item: DouyinParser.Item?,
    error: String,
    url: String,
    onRetry: () -> Unit,
    onPreviewVideo: () -> Unit,
    onPreviewImage: (Int) -> Unit,
    onDownloadVideo: () -> Unit,
    onDownloadImages: (List<Int>) -> Unit,
) {
    // 图集卡片高度很大，展开 / 加载更多时不做整卡尺寸动画，避免重新测量整列图片造成卡顿；
    // 短视频 / 解析中 / 失败卡片保留高度平滑过渡。
    val isGallery = item?.gallery == true

    // 图集解析完成后的「卷帘门」展开动画：只按进度裁剪绘制区域，不改布局尺寸、不重新测量整列图片，
    // 380ms 缓出从上往下展开（和列表项进场同一套减速曲线），既有展开过程又不掉帧。
    // 每个新解析结果（Item 为新的对象实例）从 0 重新播放一次。
    val galleryReveal = remember(item) { Animatable(if (isGallery) 0f else 1f) }
    LaunchedEffect(item) {
        if (isGallery) {
            galleryReveal.animateTo(1f, tween(durationMillis = 380, easing = decelEasing(1.6f)))
        }
    }
    val cardModifier = Modifier
        .fillMaxWidth()
        .padding(top = 12.dp)
        .clip(RoundedCornerShape(16.dp))
        .then(
            if (isGallery) Modifier.drawWithContent {
                val progress = galleryReveal.value
                if (progress >= 1f) {
                    drawContent()
                } else {
                    clipRect(right = size.width, bottom = size.height * progress) {
                        this@drawWithContent.drawContent()
                    }
                }
            }
            else Modifier.animateContentSize(
                animationSpec = tween(durationMillis = 260, easing = decelEasing(1.4f)),
                alignment = Alignment.TopCenter,
            ),
        )
    BxCard(modifier = cardModifier) {
        when {
            item != null -> {
                if (item.gallery) {
                    DouyinGalleryContent(
                        item = item,
                        onPreviewImage = onPreviewImage,
                        onDownloadImages = onDownloadImages,
                    )
                } else {
                    DouyinVideoContent(
                        item = item,
                        onPreview = onPreviewVideo,
                        onDownload = onDownloadVideo,
                    )
                }
            }
            loading -> Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 14.dp, top = 14.dp, end = 14.dp, bottom = 14.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .width(84.dp)
                            .height(108.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(BxColors.surface2),
                        contentAlignment = Alignment.Center,
                    ) {
                        QuadDotLoader(
                            color = BxColors.primary,
                            modifier = Modifier.size(width = 30.dp, height = 22.dp),
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Tx(text = "正在解析抖音链接…", color = BxColors.text, size = 15, bold = true)
                        Tx(
                            text = "自动识别短视频 / 图集，解析完成后可在下方预览和下载",
                            color = BxColors.hint,
                            size = 12,
                            lineSpacingSp = 2,
                            modifier = Modifier.padding(top = 6.dp),
                        )
                    }
                }
            }
            error.isNotBlank() -> Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 14.dp, top = 14.dp, end = 14.dp, bottom = 14.dp),
            ) {
                Tx(text = "抖音解析失败", color = BxColors.text, size = 15, bold = true)
                Tx(
                    text = error,
                    color = BxColors.text2,
                    size = 12,
                    lineSpacingSp = 3,
                    modifier = Modifier.padding(top = 6.dp),
                )
                if (url.isNotBlank()) {
                    Tx(
                        text = "链接：" + BxBridge.shorten(url, 80),
                        color = BxColors.hint,
                        size = 11,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                }
                Spacer(Modifier.height(12.dp))
                Row(modifier = Modifier.fillMaxWidth()) {
                    BxOutlineButton(
                        text = "重新解析",
                        modifier = Modifier.weight(1f),
                        tint = BxColors.primary,
                        bold = true,
                        fontSize = 14,
                        height = 40.dp,
                        paddingH = 0.dp,
                        onClick = onRetry,
                    )
                }
            }
        }
    }
}

/** 视频结果：封面可点击预览（带播放标识），底部只保留下载按钮。 */
@Composable
private fun DouyinVideoContent(
    item: DouyinParser.Item,
    onPreview: () -> Unit,
    onDownload: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(14.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .pressClickable { onPreview() },
            verticalAlignment = Alignment.Top,
        ) {
            Box(
                modifier = Modifier
                    .width(106.dp)
                    .height(141.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(BxColors.surface2),
            ) {
                if (item.coverUrl.isNotBlank()) {
                    RemoteBitmapImage(
                        url = item.coverUrl,
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop,
                    )
                }
                // 中央播放标识，提示点击可预览
                Box(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .size(38.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(Color(0x99000000)),
                    contentAlignment = Alignment.Center,
                ) {
                    Tx(text = "▶", color = Color.White, size = 15, bold = true, maxLines = 1)
                }
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(6.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(Color(0x99000000))
                        .padding(horizontal = 7.dp, vertical = 3.dp),
                ) {
                    val dur = fmtDouyinDuration(item.durationMs)
                    Tx(
                        text = if (dur.isEmpty()) "视频" else "视频 $dur",
                        color = Color.White,
                        size = 10,
                        bold = true,
                        maxLines = 1,
                    )
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(BxColors.primary.copy(alpha = 0.16f))
                            .padding(horizontal = 8.dp, vertical = 3.dp),
                    ) {
                        Tx(text = "抖音 · 短视频", color = BxColors.primary, size = 10, bold = true, maxLines = 1)
                    }
                }
                Tx(
                    text = item.title,
                    color = BxColors.text,
                    size = 15,
                    bold = true,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 7.dp),
                )
                Tx(
                    text = "作者：" + item.author,
                    color = BxColors.text2,
                    size = 12,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 7.dp),
                )
                Tx(
                    text = "点击封面即可预览视频，无水印 1080p",
                    color = BxColors.hint,
                    size = 11,
                    lineSpacingSp = 2,
                    modifier = Modifier.padding(top = 5.dp),
                )
            }
        }
        Spacer(Modifier.height(13.dp))
        BxPrimaryButton(
            text = "下载视频",
            modifier = Modifier.fillMaxWidth(),
            height = 42.dp,
            paddingH = 0.dp,
            fontSize = 14,
            onClick = onDownload,
        )
    }
}

/** 图集结果：双列图片列表 + 每张单独下载 / 左上角多选 / 下载所选 / 全部下载。 */
@Composable
private fun DouyinGalleryContent(
    item: DouyinParser.Item,
    onPreviewImage: (Int) -> Unit,
    onDownloadImages: (List<Int>) -> Unit,
) {
    val images = item.images
    val count = images.size
    val pageSize = 20
    var visibleCount by remember(item) { mutableIntStateOf(minOf(count, pageSize)) }
    val selectedState = remember(item) { mutableStateOf(setOf<Int>()) }
    val selected = selectedState.value
    val toggleSelection: (Int) -> Unit = remember {
        { idx ->
            val cur = selectedState.value
            selectedState.value = if (idx in cur) cur - idx else cur + idx
        }
    }
    val previewImage by rememberUpdatedState(onPreviewImage)
    val previewAt: (Int) -> Unit = remember { { idx -> previewImage(idx) } }
    val downloadImages by rememberUpdatedState(onDownloadImages)
    val downloadAt: (Int) -> Unit = remember { { idx -> downloadImages(listOf(idx)) } }
    val remaining = count - visibleCount

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(BxColors.primary.copy(alpha = 0.16f))
                    .padding(horizontal = 8.dp, vertical = 3.dp),
            ) {
                Tx(text = "抖音 · 图集", color = BxColors.primary, size = 10, bold = true, maxLines = 1)
            }
            Spacer(Modifier.width(8.dp))
            Tx(
                text = if (remaining > 0) "共 $count 张原图，已显示 $visibleCount 张"
                else "共 $count 张原图",
                color = BxColors.hint,
                size = 11,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Tx(
            text = item.title,
            color = BxColors.text,
            size = 15,
            bold = true,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 7.dp),
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Tx(
                text = "作者：" + item.author,
                color = BxColors.text2,
                size = 12,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            val allSelected = count > 0 && selected.size == count
            GlassButton(
                onClick = { selectedState.value = if (allSelected) emptySet() else (0 until count).toSet() },
                tint = BxColors.primary,
                shape = RoundedCornerShape(999.dp),
                contentPaddingH = 10.dp,
                modifier = Modifier.padding(start = 8.dp).height(28.dp),
            ) {
                Tx(
                    text = if (allSelected) "取消全选" else "全选",
                    color = BxColors.primary,
                    size = 12,
                    bold = true,
                    maxLines = 1,
                )
            }
        }
        Tx(
            text = "点击图片可预览，左上角勾选多张，右下角「下载」保存单张",
            color = BxColors.hint,
            size = 11,
            lineSpacingSp = 2,
            modifier = Modifier.padding(top = 6.dp),
        )
        Spacer(Modifier.height(11.dp))

        // 双列：每行两张；每次最多显示 20 张，点按钮再追加 20 张，直到全部显示
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            var rowStart = 0
            while (rowStart < visibleCount) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    for (col in 0..1) {
                        val idx = rowStart + col
                        if (idx < visibleCount) {
                            key(idx) {
                                DouyinGridCell(
                                    index = idx,
                                    url = images[idx],
                                    selected = idx in selected,
                                    modifier = Modifier.weight(1f),
                                    onToggle = toggleSelection,
                                    onPreview = previewAt,
                                    onDownload = downloadAt,
                                )
                            }
                        } else {
                            Spacer(Modifier.weight(1f))
                        }
                    }
                }
                rowStart += 2
            }
        }

        if (remaining > 0) {
            Spacer(Modifier.height(10.dp))
            val nextCount = minOf(pageSize, remaining)
            BxOutlineButton(
                text = if (remaining > pageSize) "再显示 $nextCount 张（剩余 $remaining 张）"
                else "显示剩余 $nextCount 张",
                modifier = Modifier.fillMaxWidth(),
                tint = BxColors.primary,
                bold = true,
                fontSize = 13,
                height = 40.dp,
                paddingH = 0.dp,
                onClick = {
                    visibleCount = minOf(count, visibleCount + pageSize)
                },
            )
        }

        Spacer(Modifier.height(12.dp))
        val chosen = selected.sorted()
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BxOutlineButton(
                text = if (chosen.isEmpty()) "下载所选" else "下载所选 (${chosen.size})",
                modifier = Modifier.weight(1f),
                tint = if (chosen.isEmpty()) BxColors.text2 else BxColors.text,
                bold = true,
                fontSize = 13,
                height = 42.dp,
                paddingH = 0.dp,
                enabled = chosen.isNotEmpty(),
                onClick = { if (chosen.isNotEmpty()) onDownloadImages(chosen) },
            )
            Spacer(Modifier.width(10.dp))
            BxPrimaryButton(
                text = "全部下载 $count 张",
                modifier = Modifier.weight(1.35f),
                height = 42.dp,
                paddingH = 0.dp,
                fontSize = 13,
                onClick = { onDownloadImages((0 until count).toList()) },
            )
        }
    }
}

/** 大图集可视区域调度：图片预取范围大于玻璃录制范围，进入屏幕前已准备好，离开后及时释放。 */
internal object GalleryViewportPolicy {
    const val LOAD_AHEAD_SCREENS = 1.5f
    const val RECORD_AHEAD_SCREENS = 0.35f

    fun shouldLoad(top: Float, bottom: Float, viewportHeightPx: Int): Boolean =
        intersectsViewport(top, bottom, viewportHeightPx, LOAD_AHEAD_SCREENS)

    fun shouldRecord(top: Float, bottom: Float, viewportHeightPx: Int): Boolean =
        intersectsViewport(top, bottom, viewportHeightPx, RECORD_AHEAD_SCREENS)

    private fun intersectsViewport(top: Float, bottom: Float, viewportHeightPx: Int, marginScreens: Float): Boolean {
        if (viewportHeightPx <= 0 || bottom < top) return false
        val margin = viewportHeightPx * marginScreens
        return bottom >= -margin && top <= viewportHeightPx + margin
    }
}

/** 图集双列中的单张图片格子：点击图片预览、左上角勾选、右下角单独下载。 */
@Composable
private fun DouyinGridCell(
    index: Int,
    url: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onToggle: (Int) -> Unit,
    onPreview: (Int) -> Unit,
    onDownload: (Int) -> Unit,
) {
    val density = LocalDensity.current
    val view = LocalView.current
    val targetPx = remember(density.density) {
        (180f * density.density).roundToInt().coerceIn(300, 480)
    }
    // 首屏少量格子先允许加载，其余格子等第一次布局得到真实位置后再决定。
    var loadNearViewport by remember { mutableStateOf(index < 4) }
    var recordNearViewport by remember { mutableStateOf(index < 4) }
    val glassActive = !UiSettings.nativeStyle && isBlurEffectsSupported() && UiSettings.liquidGlassButton
    // 只有接近屏幕的格子才持有 GraphicsLayer；远处格子不再逐张维持全尺寸背景录制。
    val cellBackdrop = if (glassActive && recordNearViewport) rememberKyantLayerBackdrop() else null
    Box(
        modifier = modifier
            .aspectRatio(0.78f)
            .onGloballyPositioned { coordinates ->
                val viewportHeight = view.height
                if (viewportHeight > 0) {
                    val top = coordinates.positionInWindow().y
                    val bottom = top + coordinates.size.height
                    val shouldLoad = GalleryViewportPolicy.shouldLoad(top, bottom, viewportHeight)
                    val shouldRecord = GalleryViewportPolicy.shouldRecord(top, bottom, viewportHeight)
                    // 只在跨越预取边界时写状态；普通滚动不会触发逐帧重组。
                    if (loadNearViewport != shouldLoad) loadNearViewport = shouldLoad
                    if (recordNearViewport != shouldRecord) recordNearViewport = shouldRecord
                }
            }
            .clip(RoundedCornerShape(14.dp))
            .background(BxColors.surface2)
            .pressClickable { onPreview(index) },
    ) {
        Box(
            modifier = Modifier
                .matchParentSize()
                .then(if (cellBackdrop != null) Modifier.kyantLayerBackdrop(cellBackdrop) else Modifier),
        ) {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .background(BxColors.surface2),
            )
            RemoteBitmapImage(
                url = url,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
                targetWidthPx = targetPx,
                loadEnabled = loadNearViewport,
            )
            // 底部渐变，托住下载按钮（录进采样层，让按钮采样到被压暗的底图）
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(48.dp)
                    .background(
                        Brush.verticalGradient(listOf(Color.Transparent, Color(0xAA000000))),
                    ),
            )
        }
        // 左上角选择框（热区 38dp 方便点击）
        Box(
            modifier = Modifier
                .align(Alignment.TopStart)
                .size(38.dp)
                .pressClickable { onToggle(index) },
            contentAlignment = Alignment.Center,
        ) {
            val circle = RoundedCornerShape(999.dp)
            Box(
                modifier = Modifier
                    .size(22.dp)
                    .clip(circle)
                    .background(if (selected) BxColors.primary else Color(0x66000000))
                    .then(
                        if (selected) Modifier
                        else Modifier.border(1.5.dp, Color.White.copy(alpha = 0.88f), circle),
                    ),
                contentAlignment = Alignment.Center,
            ) {
                if (selected) {
                    Tx(text = "✓", color = Color.White, size = 13, bold = true, maxLines = 1)
                }
            }
        }
        // 右上角序号
        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(6.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(Color(0x99000000))
                .padding(horizontal = 7.dp, vertical = 3.dp),
        ) {
            Tx(text = "${index + 1}", color = Color.White, size = 10, bold = true, maxLines = 1)
        }
        // 右下角单张下载：可见区域使用真实折射玻璃；远处格子不执行看不见的环境模糊。
        if (glassActive && cellBackdrop == null) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(6.dp)
                    .height(28.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(Color(0x66000000))
                    .pressClickable { onDownload(index) }
                    .padding(horizontal = 10.dp),
                contentAlignment = Alignment.Center,
            ) {
                Tx(text = "下载", color = Color.White, size = 11, bold = true, maxLines = 1)
            }
        } else {
            GlassButton(
                onClick = { onDownload(index) },
                tint = BxColors.primary,
                shape = RoundedCornerShape(999.dp),
                contentPaddingH = 10.dp,
                backdrop = cellBackdrop,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(6.dp)
                    .height(28.dp),
            ) {
                Tx(text = "下载", color = Color.White, size = 11, bold = true, maxLines = 1)
            }
        }
    }
}

/**
 * 极简远程图片加载：HttpURLConnection 拉字节 + BitmapFactory 按目标宽度降采样解码。
 * - 内存 LruCache 复用已解码缩略图，避免重组 / 再次显示时重复下载与解码；
 * - 限制同时解码 / 下载的并发数，避免图集一次加载多张时抢占 CPU 与网络造成掉帧；
 * - 按显示宽度计算 inSampleSize，不再把 1080p 原图整张解码进内存。
 */
private const val DEFAULT_IMAGE_TARGET_PX = 480

private object RemoteBitmapCache {
    private val maxKb = (Runtime.getRuntime().maxMemory() / 1024L / 6L)
        .coerceIn(16L * 1024L, 48L * 1024L)
        .toInt()
    private val cache = object : LruCache<String, ImageBitmap>(maxKb) {
        override fun sizeOf(key: String, value: ImageBitmap): Int {
            val bytes = value.width.toLong() * value.height.toLong() * 4L
            return (bytes / 1024L).toInt().coerceAtLeast(1)
        }
    }

    fun get(key: String): ImageBitmap? = cache.get(key)
    fun put(key: String, value: ImageBitmap) {
        cache.put(key, value)
    }
}

// 同时最多处理一行两张图，避免网络、双次解码和 GPU 上传在同一帧争抢 CPU / 内存带宽。
private val imageLoadDispatcher = Dispatchers.IO.limitedParallelism(2)

@Composable
fun RemoteBitmapImage(
    url: String,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop,
    targetWidthPx: Int = DEFAULT_IMAGE_TARGET_PX,
    loadEnabled: Boolean = true,
) {
    val context = LocalContext.current.applicationContext
    val cacheKey = "$url@$targetWidthPx"
    val cached = remember(cacheKey, loadEnabled) {
        if (loadEnabled) RemoteBitmapCache.get(cacheKey) else null
    }
    val bitmap by produceState<ImageBitmap?>(initialValue = cached, cacheKey, loadEnabled) {
        if (!loadEnabled) {
            // 离开预取区域后释放 composable 对 Bitmap 的强引用；LruCache 仍保留近期缩略图供快速复用。
            value = null
            return@produceState
        }
        value = RemoteBitmapCache.get(cacheKey)
        if (value == null) {
            value = withContext(imageLoadDispatcher) {
                loadRemoteBitmap(context, url, targetWidthPx)
            }
        }
    }
    val bmp = bitmap
    if (bmp != null) {
        Image(
            bitmap = bmp,
            contentDescription = null,
            modifier = modifier,
            contentScale = contentScale,
        )
    } else {
        Box(modifier = modifier.background(BxColors.surface2))
    }
}

/** 下载到临时文件后两次 decodeFile，避免完整压缩字节与解码 Bitmap 同时占用堆内存。 */
private suspend fun loadRemoteBitmap(context: Context, url: String, targetWidthPx: Int): ImageBitmap? {
    if (url.isBlank()) return null
    val target = targetWidthPx.coerceIn(160, 720)
    val cacheKey = "$url@$target"
    RemoteBitmapCache.get(cacheKey)?.let { return it }
    var connection: HttpURLConnection? = null
    var tempFile: File? = null
    return try {
        connection = (URL(url).openConnection() as HttpURLConnection).apply {
            instanceFollowRedirects = true
            connectTimeout = 10000
            readTimeout = 15000
            setRequestProperty("User-Agent", DouyinParser.UA)
            setRequestProperty("Referer", DouyinParser.REFERER)
            setRequestProperty("Accept", "image/webp,image/apng,image/*,*/*;q=0.8")
        }
        val file = File.createTempFile("douyin_thumb_", ".img", context.cacheDir)
        tempFile = file
        connection.inputStream.use { input ->
            file.outputStream().buffered().use { output -> input.copyTo(output, bufferSize = 64 * 1024) }
        }
        // 快速滑出预取区后，不再继续做昂贵的图片解码。
        currentCoroutineContext().ensureActive()
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        val sample = calcInSampleSize(bounds.outWidth, bounds.outHeight, target)
        currentCoroutineContext().ensureActive()
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val bmp = BitmapFactory.decodeFile(file.absolutePath, opts) ?: return null
        val image = bmp.asImageBitmap()
        RemoteBitmapCache.put(cacheKey, image)
        image
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Throwable) {
        null
    } finally {
        try {
            connection?.disconnect()
        } catch (_: Throwable) {
        }
        try {
            tempFile?.delete()
        } catch (_: Throwable) {
        }
    }
}

/** 按目标展示宽度计算 2 的幂降采样倍数，竖向长图同时限制高度，避免单张图占用过大内存。 */
private fun calcInSampleSize(width: Int, height: Int, targetWidthPx: Int): Int {
    if (width <= 0 || height <= 0) return 1
    val targetHeightPx = (targetWidthPx * 1.35f).roundToInt()
    var sample = 1
    while (width / (sample * 2) >= targetWidthPx || height / (sample * 2) >= targetHeightPx) {
        sample *= 2
    }
    return sample
}

private fun fmtDouyinDuration(ms: Long): String {
    if (ms <= 0) return ""
    val total = ms / 1000L
    val m = total / 60
    val s = total % 60
    return if (m > 0) String.format(Locale.US, "%d:%02d", m, s) else String.format(Locale.US, "0:%02d", s)
}