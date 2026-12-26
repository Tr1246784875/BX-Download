package com.bxdownload.compose

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import com.bxdownload.engine.DouyinParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

/** 抖音解析结果卡片：解析中 / 失败重试 / 解析成功（封面 + 标题作者 + 预览 + 下载）。 */
@Composable
fun DouyinResultCard(
    loading: Boolean,
    item: DouyinParser.Item?,
    error: String,
    url: String,
    onRetry: () -> Unit,
    onPreview: () -> Unit,
    onDownload: () -> Unit,
) {
    BxCard(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 12.dp),
    ) {
        when {
            item != null -> DouyinItemContent(item, onPreview = onPreview, onDownload = onDownload)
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
                            text = "自动识别短视频 / 图集，解析完成后可直接预览和下载",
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

@Composable
private fun DouyinItemContent(
    item: DouyinParser.Item,
    onPreview: () -> Unit,
    onDownload: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(14.dp),
    ) {
        Row(verticalAlignment = Alignment.Top) {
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
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(6.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(Color(0x99000000))
                        .padding(horizontal = 7.dp, vertical = 3.dp),
                ) {
                    val badge = if (item.gallery) {
                        "图集 ${item.images.size} 张"
                    } else {
                        val dur = fmtDouyinDuration(item.durationMs)
                        if (dur.isEmpty()) "视频" else "视频 $dur"
                    }
                    Tx(text = badge, color = Color.White, size = 10, bold = true, maxLines = 1)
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
                        Tx(
                            text = if (item.gallery) "抖音 · 图集" else "抖音 · 短视频",
                            color = BxColors.primary,
                            size = 10,
                            bold = true,
                            maxLines = 1,
                        )
                    }
                    if (item.gallery && item.images.isNotEmpty()) {
                        Tx(
                            text = "已自动解析",
                            color = BxColors.hint,
                            size = 10,
                            maxLines = 1,
                            modifier = Modifier.padding(start = 6.dp),
                        )
                    }
                }
                Tx(
                    text = item.title,
                    color = BxColors.text,
                    size = 15,
                    bold = true,
                    maxLines = 3,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 7.dp),
                )
                Tx(
                    text = "作者：" + item.author,
                    color = BxColors.text2,
                    size = 12,
                    maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 7.dp),
                )
                Tx(
                    text = if (item.gallery) {
                        "共 ${item.images.size} 张原图，可左右滑动预览后全部下载"
                    } else {
                        "无水印 1080p 视频，可先预览再下载"
                    },
                    color = BxColors.hint,
                    size = 11,
                    lineSpacingSp = 2,
                    modifier = Modifier.padding(top = 5.dp),
                )
            }
        }
        Spacer(Modifier.height(13.dp))
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            BxOutlineButton(
                text = "预览",
                modifier = Modifier.weight(1f),
                tint = BxColors.text,
                bold = true,
                fontSize = 14,
                height = 42.dp,
                paddingH = 0.dp,
                onClick = onPreview,
            )
            Spacer(Modifier.width(10.dp))
            BxPrimaryButton(
                text = if (item.gallery) "下载全部 ${item.images.size} 张" else "下载视频",
                modifier = Modifier.weight(1.6f),
                height = 42.dp,
                paddingH = 0.dp,
                fontSize = 14,
                onClick = onDownload,
            )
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