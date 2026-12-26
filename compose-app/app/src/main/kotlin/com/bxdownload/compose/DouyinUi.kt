package com.bxdownload.compose

import android.graphics.BitmapFactory
import androidx.compose.animation.animateContentSize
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.bxdownload.engine.DouyinParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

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
    BxCard(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 12.dp)
            .clip(RoundedCornerShape(16.dp))
            .animateContentSize(
                animationSpec = tween(durationMillis = 260, easing = decelEasing(1.4f)),
                alignment = Alignment.TopCenter,
            ),
    ) {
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
    val collapseLimit = 20
    val hasMore = count > collapseLimit
    var expanded by remember(item) { mutableStateOf(false) }
    val visibleCount = if (hasMore && !expanded) collapseLimit else count
    var selected by remember(item) { mutableStateOf(setOf<Int>()) }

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
                text = if (hasMore && !expanded) "共 $count 张原图，当前显示前 $visibleCount 张"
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
            Tx(
                text = if (allSelected) "取消全选" else "全选",
                color = BxColors.primary,
                size = 12,
                bold = true,
                maxLines = 1,
                modifier = Modifier.pressClickable {
                    selected = if (allSelected) emptySet() else (0 until count).toSet()
                }.padding(horizontal = 4.dp, vertical = 3.dp),
            )
        }
        Tx(
            text = "点击图片可预览，左上角勾选多张，右下角「下载」保存单张",
            color = BxColors.hint,
            size = 11,
            lineSpacingSp = 2,
            modifier = Modifier.padding(top = 6.dp),
        )
        Spacer(Modifier.height(11.dp))

        // 双列：每行两张；20 张及以上先只显示前 20 张，点「显示剩余」再展开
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
                            val isSel = idx in selected
                            DouyinGridCell(
                                index = idx,
                                url = images[idx],
                                selected = isSel,
                                modifier = Modifier.weight(1f),
                                onToggle = {
                                    selected = if (isSel) selected - idx else selected + idx
                                },
                                onPreview = { onPreviewImage(idx) },
                                onDownload = { onDownloadImages(listOf(idx)) },
                            )
                        } else {
                            Spacer(Modifier.weight(1f))
                        }
                    }
                }
                rowStart += 2
            }
        }

        if (hasMore && !expanded) {
            Spacer(Modifier.height(10.dp))
            BxOutlineButton(
                text = "显示剩余 ${count - visibleCount} 张",
                modifier = Modifier.fillMaxWidth(),
                tint = BxColors.primary,
                bold = true,
                fontSize = 13,
                height = 40.dp,
                paddingH = 0.dp,
                onClick = { expanded = true },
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
                tint = if (chosen.isEmpty()) BxColors.hint else BxColors.text,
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

/** 图集双列中的单张图片格子：点击图片预览、左上角勾选、右下角单独下载。 */
@Composable
private fun DouyinGridCell(
    index: Int,
    url: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onToggle: () -> Unit,
    onPreview: () -> Unit,
    onDownload: () -> Unit,
) {
    Box(
        modifier = modifier
            .aspectRatio(0.78f)
            .clip(RoundedCornerShape(14.dp))
            .background(BxColors.surface2)
            .pressClickable { onPreview() },
    ) {
        RemoteBitmapImage(
            url = url,
            modifier = Modifier.fillMaxSize(),
            contentScale = ContentScale.Crop,
        )
        // 底部渐变，托住下载按钮
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(48.dp)
                .background(
                    Brush.verticalGradient(listOf(Color.Transparent, Color(0xAA000000))),
                ),
        )
        // 左上角选择框（热区 38dp 方便点击）
        Box(
            modifier = Modifier
                .align(Alignment.TopStart)
                .size(38.dp)
                .pressClickable { onToggle() },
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
        // 右下角单张下载
        Box(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(6.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(Color(0xE63482FF))
                .pressClickable { onDownload() }
                .padding(horizontal = 10.dp, vertical = 5.dp),
        ) {
            Tx(text = "下载", color = Color.White, size = 11, bold = true, maxLines = 1)
        }
    }
}

/** 极简远程图片：用 HttpURLConnection 拉字节 + BitmapFactory 解码（不引第三方图片库）。 */
@Composable
fun RemoteBitmapImage(
    url: String,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop,
) {
    val bitmap by produceState<ImageBitmap?>(initialValue = null, url) {
        value = withContext(Dispatchers.IO) {
            loadRemoteBitmap(url)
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

private fun loadRemoteBitmap(url: String): ImageBitmap? {
    if (url.isBlank()) return null
    var c: HttpURLConnection? = null
    return try {
        c = URL(url).openConnection() as HttpURLConnection
        c.instanceFollowRedirects = true
        c.connectTimeout = 12000
        c.readTimeout = 15000
        c.setRequestProperty("User-Agent", DouyinParser.UA)
        c.setRequestProperty("Referer", DouyinParser.REFERER)
        c.setRequestProperty("Accept", "image/webp,image/apng,image/*,*/*;q=0.8")
        val bytes = c.inputStream.use { it.readBytes() }
        if (bytes.isEmpty()) null
        else BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
    } catch (_: Throwable) {
        null
    } finally {
        try {
            c?.disconnect()
        } catch (_: Throwable) {
        }
    }
}

private fun fmtDouyinDuration(ms: Long): String {
    if (ms <= 0) return ""
    val total = ms / 1000L
    val m = total / 60
    val s = total % 60
    return if (m > 0) String.format(Locale.US, "%d:%02d", m, s) else String.format(Locale.US, "0:%02d", s)
}