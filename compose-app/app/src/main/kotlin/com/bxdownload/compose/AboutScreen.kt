package com.bxdownload.compose

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Shader
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

private const val DEV_QQ = "2711164285"
private const val DEV_DOUYIN_ID = "BanXia.FuLing"
private const val DEV_DOUYIN_SEC_UID = "MS4wLjABAAAAhgrqdSAazf19YnyRBaHR8E7ftZsD--oYEWrphrRc5NA"
private const val DEV_DOUYIN_URL = "https://www.douyin.com/user/$DEV_DOUYIN_SEC_UID"
internal const val DEV_QQ_CHANNEL_ID = "pd83637046"
private const val DEV_QQ_CHANNEL_URL = "https://pd.qq.com/g/$DEV_QQ_CHANNEL_ID"
private const val DOUYIN_PKG = "com.ss.android.ugc.aweme"

/** 关于页：实时 QQ 头像、抖音主页跳转、打赏弹窗、版本与免责说明。 */
@Composable
internal fun AboutScreen(
    scrollState: LazyListState,
    refreshKey: Int,
    onOpenSettings: () -> Unit = {},
) {
    val context = LocalContext.current
    var avatar by remember { mutableStateOf<ImageBitmap?>(null) }
    var showDonate by remember { mutableStateOf(false) }

    // 每次进入关于页（或回到前台）重新拉取头像，绕开缓存，改头像后即可看到最新
    LaunchedEffect(refreshKey) {
        val bmp = withContext(Dispatchers.IO) { fetchQqAvatar() }
        if (bmp != null) avatar = bmp.asImageBitmap()
    }

    val versionName = remember {
        try {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: ""
        } catch (_: Throwable) {
            ""
        }
    }

    EdgeBlurLazyColumn(
        state = scrollState,
        contentPadding = PaddingValues(start = 14.dp, top = 10.dp, end = 14.dp, bottom = 104.dp),
    ) {
        // 应用图标 + 名称 + 版本
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Image(
                painter = painterResource(R.drawable.app_icon_about),
                contentDescription = "应用图标",
                modifier = Modifier.size(96.dp).clip(RoundedCornerShape(24.dp)),
                contentScale = ContentScale.Crop,
            )
            Tx(text = "BX下载", color = BxColors.text, size = 24, bold = true, modifier = Modifier.padding(top = 14.dp))
            Tx(text = "v$versionName", color = BxColors.hint, size = 13, modifier = Modifier.padding(top = 4.dp))
        }

        SectionLabel(text = "开发者", modifier = Modifier.padding(top = 22.dp).padding(start = 6.dp).padding(bottom = 8.dp))
        // 参考图 3：开发者与频道合并为一张分组卡，头像 + 名称/身份在左，主页入口在右，行间细分隔线。
        BxCard(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .pressClickable { openDouyinHome(context) }
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .size(52.dp)
                            .clip(CircleShape)
                            .background(BxColors.primary),
                        contentAlignment = Alignment.Center,
                    ) {
                        val av = avatar
                        if (av != null) {
                            Image(
                                bitmap = av,
                                contentDescription = "开发者头像",
                                modifier = Modifier.size(52.dp).clip(CircleShape),
                                contentScale = ContentScale.Crop,
                            )
                        } else {
                            Tx(text = "半", color = Color.White, size = 20, bold = true)
                        }
                    }
                    Column(modifier = Modifier.weight(1f).padding(start = 12.dp)) {
                        Tx(text = "半夏", color = BxColors.text, size = 16, bold = true)
                        Tx(text = "开发者 · BX下载", color = BxColors.text2, size = 11, modifier = Modifier.padding(top = 3.dp))
                    }
                    Tx(text = "抖音主页", color = BxColors.text2, size = 13)
                    Image(
                        painter = painterResource(R.drawable.ic_chevron_right),
                        contentDescription = null,
                        modifier = Modifier.padding(start = 4.dp).size(14.dp),
                        colorFilter = ColorFilter.tint(BxColors.text2),
                    )
                }
                Box(
                    modifier = Modifier
                        .padding(start = 80.dp)
                        .fillMaxWidth()
                        .height(1.dp)
                        .background(BxColors.stroke),
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .pressClickable { openQqChannel(context) }
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Image(
                        painter = painterResource(R.drawable.ic_channel_pinellia),
                        contentDescription = "Pinellia 频道图标",
                        modifier = Modifier.size(52.dp).clip(RoundedCornerShape(14.dp)),
                        contentScale = ContentScale.Crop,
                    )
                    Column(modifier = Modifier.weight(1f).padding(start = 12.dp)) {
                        Tx(text = "Pinellia", color = BxColors.text, size = 16, bold = true)
                        Tx(text = "QQ频道 · $DEV_QQ_CHANNEL_ID", color = BxColors.text2, size = 11, modifier = Modifier.padding(top = 3.dp))
                    }
                    Tx(text = "进入频道", color = BxColors.text2, size = 13)
                    Image(
                        painter = painterResource(R.drawable.ic_chevron_right),
                        contentDescription = null,
                        modifier = Modifier.padding(start = 4.dp).size(14.dp),
                        colorFilter = ColorFilter.tint(BxColors.text2),
                    )
                }
            }
        }

        // 通用区：支持环境 / 离线与隐私在前，设置入口在后（上下位置互换）
        SectionLabel(text = "通用", modifier = Modifier.padding(top = 20.dp).padding(start = 6.dp).padding(bottom = 8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            BxCard(modifier = Modifier.weight(1f)) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Image(
                        painter = painterResource(R.drawable.ic_about_device),
                        contentDescription = "支持环境",
                        modifier = Modifier.size(28.dp),
                    )
                    Tx(text = "支持环境", color = BxColors.text, size = 15, bold = true, modifier = Modifier.padding(top = 8.dp))
                    Tx(
                        text = "Android 8.0+\nJetpack Compose 界面",
                        color = BxColors.text2,
                        size = 12,
                        lineSpacingSp = 2,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }
            BxCard(modifier = Modifier.weight(1f)) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Image(
                        painter = painterResource(R.drawable.ic_about_privacy),
                        contentDescription = "离线与隐私",
                        modifier = Modifier.size(28.dp),
                    )
                    Tx(text = "离线与隐私", color = BxColors.text, size = 15, bold = true, modifier = Modifier.padding(top = 8.dp))
                    Tx(
                        text = "账号只保存在本机，\n不上传任何服务器。",
                        color = BxColors.text2,
                        size = 12,
                        lineSpacingSp = 2,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }
        }

        // 设置入口：点进二级设置页（界面风格 / 主题色 / 深浅模式 / 液态玻璃 / 渐进模糊）
        SettingsEntryCard(onClick = onOpenSettings, modifier = Modifier.padding(top = 10.dp))

        SectionLabel(text = "支持", modifier = Modifier.padding(top = 20.dp).padding(start = 6.dp).padding(bottom = 8.dp))
        BxCard(
            modifier = Modifier
                .fillMaxWidth()
                .pressClickable { showDonate = true },
        ) {
            Row(
                modifier = Modifier.padding(14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Image(
                    painter = painterResource(R.drawable.ic_donate_cup),
                    contentDescription = "打赏作者",
                    modifier = Modifier.size(30.dp),
                )
                Column(modifier = Modifier.weight(1f).padding(start = 12.dp)) {
                    Tx(text = "打赏作者", color = BxColors.text, size = 16, bold = true)
                }
                Image(
                    painter = painterResource(R.drawable.ic_chevron_right),
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                    colorFilter = ColorFilter.tint(BxColors.text2),
                )
            }
        }

    }

    if (showDonate) {
        BxDialog(
            title = "打赏作者",
            positiveText = "关闭",
            onDismiss = { showDonate = false },
        ) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    modifier = Modifier
                        .size(232.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(Color.White)
                        .padding(10.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Image(
                        painter = painterResource(R.drawable.ic_donate_qr),
                        contentDescription = "收款二维码",
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Fit,
                    )
                }
                Tx(
                    text = "如果感觉软件做的还不错，可以请作者喝杯奶茶，这是作者继续创作的动力，感谢您的喜欢",
                    color = BxColors.text2,
                    size = 13,
                    textAlign = TextAlign.Center,
                    lineSpacingSp = 4,
                    modifier = Modifier.padding(top = 14.dp),
                )
            }
        }
    }
}

@Composable
internal fun SectionLabel(text: String, modifier: Modifier = Modifier) {
    Tx(text = text, color = BxColors.text2, size = 13, modifier = modifier)
}

/** 关于页「设置」入口卡片：点击切到二级设置页（界面风格 / 液态玻璃 / 渐进模糊）。 */
@Composable
internal fun SettingsEntryCard(onClick: () -> Unit, modifier: Modifier = Modifier) {
    BxCard(
        modifier = modifier
            .fillMaxWidth()
            .pressClickable { onClick() },
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Image(
                painter = painterResource(R.drawable.ic_settings),
                contentDescription = "设置",
                modifier = Modifier.size(26.dp),
                colorFilter = ColorFilter.tint(BxColors.primary),
            )
            Tx(
                text = "设置",
                color = BxColors.text,
                size = 16,
                bold = true,
                modifier = Modifier.weight(1f).padding(start = 12.dp),
            )
            Image(
                painter = painterResource(R.drawable.ic_chevron_right),
                contentDescription = null,
                modifier = Modifier.size(16.dp),
                colorFilter = ColorFilter.tint(BxColors.text2),
            )
        }
    }
}

private fun fetchQqAvatar(): Bitmap? {
    var conn: HttpURLConnection? = null
    try {
        var u = URL("https://q1.qlogo.cn/g?b=qq&nk=$DEV_QQ&s=640&t=${System.currentTimeMillis()}")
        for (hop in 0..4) {
            conn = (u.openConnection() as HttpURLConnection).apply {
                connectTimeout = 8000
                readTimeout = 8000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 13) Mobile")
                setRequestProperty("Cache-Control", "no-cache")
                setRequestProperty("Pragma", "no-cache")
            }
            val code = conn.responseCode
            if (code != 200) return null
            val bm = conn.inputStream.use { BitmapFactory.decodeStream(it) }
            if (bm != null && bm.width >= 20 && bm.height >= 20) return circleCrop(bm, 192)
            return null
        }
    } catch (_: Throwable) {
    } finally {
        try {
            conn?.disconnect()
        } catch (_: Throwable) {
        }
    }
    return null
}

private fun circleCrop(src: Bitmap, size: Int): Bitmap {
    val out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(out)
    val scale = size.toFloat() / minOf(src.width, src.height).toFloat()
    val dw = src.width * scale
    val dh = src.height * scale
    val matrix = Matrix().apply {
        postScale(scale, scale)
        postTranslate((size - dw) / 2f, (size - dh) / 2f)
    }
    val shader = BitmapShader(src, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
        setLocalMatrix(matrix)
    }
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.shader = shader
    }
    canvas.drawCircle(size / 2f, size / 2f, size / 2f, paint)
    return out
}

/** 打开 QQ 频道：优先交给手机 QQ 打开，其次浏览器打开 pd.qq.com 频道页。 */
internal fun openQqChannel(context: Context) {
    val uri = Uri.parse(DEV_QQ_CHANNEL_URL)
    val candidates = listOf(
        Intent(Intent.ACTION_VIEW, uri).apply { setPackage("com.tencent.mobileqq") },
        Intent(Intent.ACTION_VIEW, uri),
    )
    for (intent in candidates) {
        try {
            context.startActivity(intent)
            return
        } catch (_: Throwable) {
        }
    }
    Toast.makeText(context, "QQ频道号：$DEV_QQ_CHANNEL_ID", Toast.LENGTH_LONG).show()
}

/** 跳转开发者抖音主页：优先抖音 App 内打开，其次 snssdk 深链，最后浏览器网页版。 */
private fun openDouyinHome(context: Context) {
    if (isPkgInstalled(context, DOUYIN_PKG)) {
        try {
            val i = Intent(Intent.ACTION_VIEW, Uri.parse(DEV_DOUYIN_URL))
            i.setPackage(DOUYIN_PKG)
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (i.resolveActivity(context.packageManager) != null) {
                context.startActivity(i)
                return
            }
        } catch (_: Throwable) {
        }
        try {
            val i = Intent(Intent.ACTION_VIEW, Uri.parse("snssdk1128://user/profile/$DEV_DOUYIN_SEC_UID?refer=web"))
            i.setPackage(DOUYIN_PKG)
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (i.resolveActivity(context.packageManager) != null) {
                context.startActivity(i)
                return
            }
        } catch (_: Throwable) {
        }
    }
    try {
        val i = Intent(Intent.ACTION_VIEW, Uri.parse(DEV_DOUYIN_URL))
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(i)
    } catch (_: Throwable) {
        try {
            context.startActivity(
                Intent(Intent.ACTION_VIEW, Uri.parse(DEV_DOUYIN_URL)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        } catch (_: Throwable) {
            Toast.makeText(context, "抖音号：$DEV_DOUYIN_ID", Toast.LENGTH_LONG).show()
        }
    }
}

private fun isPkgInstalled(context: Context, pkg: String): Boolean {
    return try {
        context.packageManager.getPackageInfo(pkg, 0) != null
    } catch (_: Throwable) {
        false
    }
}