package com.bxdownload.compose

import android.graphics.Color as AColor
import android.graphics.Matrix
import android.graphics.SurfaceTexture
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.os.Bundle
import android.view.Surface
import android.view.TextureView
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.bxdownload.video.VideoProxyServer
import kotlinx.coroutines.delay
import java.util.Locale

/**
 * 在线视频播放页：系统 MediaPlayer 解码 + TextureView 渲染 + 自绘播放控制条。
 *
 * v6.11.1 起改用 TextureView（普通 View 纹理，不再用 SurfaceView 独立图层），避免部分机型上
 * SurfaceView 在 Compose 里被窗口背景盖住导致只有黑屏/一直加载的问题。
 * 真正的视频流由 VideoProxyServer 在本机 127.0.0.1 上代理（自动附带网盘 Cookie / Referer / UA，支持 Range 拖动）。
 */
class VideoPlayerActivity : ComponentActivity() {
    companion object {
        const val EXTRA_URL = "bx_video_url"
        const val EXTRA_TITLE = "bx_video_title"
        const val EXTRA_COOKIE = "bx_video_cookie"
        const val EXTRA_REFERER = "bx_video_referer"
        const val EXTRA_UA = "bx_video_ua"
    }

    private var localUrl: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        try {
            enableEdgeToEdge(
                statusBarStyle = SystemBarStyle.dark(AColor.TRANSPARENT),
                navigationBarStyle = SystemBarStyle.dark(AColor.TRANSPARENT),
            )
        } catch (_: Throwable) {
        }
        try {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } catch (_: Throwable) {
        }
        val url = intent.getStringExtra(EXTRA_URL) ?: ""
        val title = intent.getStringExtra(EXTRA_TITLE)?.takeIf { it.isNotBlank() } ?: "在线视频"
        if (url.isBlank()) {
            Toast.makeText(this, "缺少视频地址", Toast.LENGTH_SHORT).show()
            finish()
            return
        }
        val local = try {
            VideoProxyServer.register(
                url,
                intent.getStringExtra(EXTRA_COOKIE),
                intent.getStringExtra(EXTRA_REFERER),
                intent.getStringExtra(EXTRA_UA),
                title,
            )
        } catch (e: Throwable) {
            Toast.makeText(this, "无法打开视频：${e.message ?: "未知错误"}", Toast.LENGTH_LONG).show()
            finish()
            return
        }
        localUrl = local
        setContent {
            VideoPlayerScreen(localUrl = local, title = title, onBack = { finish() })
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        localUrl?.let { VideoProxyServer.unregister(it) }
        localUrl = null
    }
}

@Composable
private fun VideoPlayerScreen(localUrl: String, title: String, onBack: () -> Unit) {
    var mediaPlayer by remember { mutableStateOf<MediaPlayer?>(null) }
    var videoSurface by remember { mutableStateOf<Surface?>(null) }
    var textureRef by remember { mutableStateOf<TextureView?>(null) }
    var prepared by remember { mutableStateOf(false) }
    var playing by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(true) }
    var durationMs by remember { mutableLongStateOf(0L) }
    var positionMs by remember { mutableLongStateOf(0L) }
    var resumePosMs by remember { mutableLongStateOf(0L) }
    var videoW by remember { mutableIntStateOf(0) }
    var videoH by remember { mutableIntStateOf(0) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var controlsVisible by remember { mutableStateOf(true) }
    var controlsTick by remember { mutableIntStateOf(0) }

    fun releasePlayer(savePosition: Boolean) {
        val mp = mediaPlayer
        if (mp != null) {
            if (savePosition) {
                try {
                    resumePosMs = mp.currentPosition.toLong()
                } catch (_: Throwable) {
                }
            }
            try {
                if (mp.isPlaying) mp.pause()
            } catch (_: Throwable) {
            }
            try {
                mp.release()
            } catch (_: Throwable) {
            }
        }
        mediaPlayer = null
        try {
            videoSurface?.release()
        } catch (_: Throwable) {
        }
        videoSurface = null
        prepared = false
        playing = false
        loading = false
    }

    fun startPlayer(texture: TextureView) {
        val st = texture.surfaceTexture ?: return
        if (mediaPlayer != null || errorMsg != null) return
        try {
            if (videoW > 0 && videoH > 0) applyVideoAspect(texture, videoW, videoH)
            val surface = Surface(st)
            videoSurface = surface
            val mp = MediaPlayer()
            mp.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE)
                    .build(),
            )
            mp.setDataSource(localUrl)
            mp.setSurface(surface)
            mp.setOnVideoSizeChangedListener { _, width, height ->
                videoW = width
                videoH = height
                applyVideoAspect(texture, width, height)
            }
            mp.setOnPreparedListener { player ->
                durationMs = player.duration.toLong().coerceAtLeast(0L)
                prepared = true
                loading = false
                errorMsg = null
                if (resumePosMs > 0) {
                    try {
                        player.seekTo(resumePosMs.toInt())
                    } catch (_: Throwable) {
                    }
                }
                try {
                    player.start()
                } catch (_: Throwable) {
                }
                playing = true
                controlsVisible = true
                controlsTick++
            }
            mp.setOnCompletionListener {
                playing = false
                positionMs = durationMs
                controlsVisible = true
                controlsTick++
            }
            mp.setOnErrorListener { _, what, extra ->
                loading = false
                prepared = false
                playing = false
                val detail = VideoProxyServer.lastError(localUrl)
                errorMsg = playerErrorMessage(what, extra, detail)
                controlsVisible = true
                true
            }
            mp.setOnInfoListener { _, what, _ ->
                when (what) {
                    MediaPlayer.MEDIA_INFO_BUFFERING_START -> loading = true
                    MediaPlayer.MEDIA_INFO_BUFFERING_END,
                    MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START -> loading = false
                }
                false
            }
            mediaPlayer = mp
            loading = true
            mp.prepareAsync()
        } catch (e: Throwable) {
            releasePlayer(false)
            errorMsg = "无法播放这个视频：${e.message ?: "未知错误"}\n可以先下载后用本机播放器观看。"
        }
    }

    fun togglePlayback() {
        val mp = mediaPlayer ?: return
        if (!prepared) return
        try {
            if (mp.isPlaying) {
                mp.pause()
                playing = false
            } else {
                if (durationMs > 0 && positionMs >= durationMs - 200) {
                    mp.seekTo(0)
                    positionMs = 0
                }
                mp.start()
                playing = true
            }
            controlsVisible = true
            controlsTick++
        } catch (e: Throwable) {
            errorMsg = "播放控制失败：${e.message ?: "未知错误"}"
        }
    }

    fun seekTo(ms: Long) {
        val dur = durationMs
        val target = if (dur > 0) ms.coerceIn(0L, dur) else ms.coerceAtLeast(0L)
        positionMs = target
        try {
            mediaPlayer?.seekTo(target.toInt())
        } catch (_: Throwable) {
        }
    }

    // 播放时每 250ms 同步一次进度；暂停/加载时不轮询
    LaunchedEffect(prepared, playing) {
        while (prepared && playing) {
            try {
                mediaPlayer?.let { positionMs = it.currentPosition.toLong() }
            } catch (_: Throwable) {
            }
            delay(250)
        }
    }

    // 控制层自动隐藏：播放中 3.5 秒无操作隐藏
    LaunchedEffect(controlsVisible, playing, controlsTick, errorMsg) {
        if (controlsVisible && playing && errorMsg == null) {
            delay(3500)
            controlsVisible = false
        }
    }

    // 退到后台时暂停播放，回到前台由用户点播放继续
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val obs = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) {
                try {
                    if (mediaPlayer?.isPlaying == true) mediaPlayer?.pause()
                } catch (_: Throwable) {
                }
                if (playing) {
                    playing = false
                    controlsVisible = true
                    controlsTick++
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
    }

    DisposableEffect(Unit) {
        onDispose { releasePlayer(false) }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black),
    ) {
        // 视频画面：TextureView 铺满屏幕，按视频宽高比缩放居中（黑边填充）
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                val tv = TextureView(ctx)
                textureRef = tv
                tv.surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                    override fun onSurfaceTextureAvailable(surface: SurfaceTexture, width: Int, height: Int) {
                        // 等 TextureView 完成一次布局后再启动，确保宽高有效
                        tv.post { startPlayer(tv) }
                    }

                    override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, width: Int, height: Int) {
                        if (videoW > 0 && videoH > 0) applyVideoAspect(tv, videoW, videoH)
                    }

                    override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean {
                        textureRef = null
                        releasePlayer(true)
                        return false
                    }

                    override fun onSurfaceTextureUpdated(surface: SurfaceTexture) {}
                }
                tv
            },
        )

        // 点击画面任意位置：显示 / 隐藏控制层（出错时不可点）
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clickFlat(enabled = errorMsg == null) {
                    controlsVisible = !controlsVisible
                    controlsTick++
                },
        )

        if (controlsVisible && errorMsg == null) {
            // 顶部遮罩 + 返回 / 标题
            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .height(120.dp)
                    .background(
                        Brush.verticalGradient(listOf(Color(0xCC000000), Color.Transparent)),
                    ),
            )
            Row(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(start = 6.dp, top = 4.dp, end = 14.dp)
                    .height(48.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .pressClickable { onBack() },
                    contentAlignment = Alignment.Center,
                ) {
                    Tx(text = "‹", color = Color.White, size = 36, bold = true, maxLines = 1)
                }
                Tx(
                    text = title,
                    color = Color.White,
                    size = 15,
                    bold = true,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).padding(start = 2.dp),
                )
            }

            // 底部遮罩 + 进度条 / 时间
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(170.dp)
                    .background(
                        Brush.verticalGradient(listOf(Color.Transparent, Color(0xE6000000))),
                    ),
            )
            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(start = 18.dp, end = 18.dp, bottom = 14.dp),
            ) {
                if (loading && prepared) {
                    Tx(
                        text = "正在缓冲…",
                        color = Color(0xFFEDEDEF),
                        size = 12,
                        modifier = Modifier.padding(start = 2.dp, bottom = 4.dp),
                    )
                }
                VideoSeekBar(
                    positionMs = positionMs,
                    durationMs = durationMs,
                    enabled = prepared && errorMsg == null,
                    onSeek = { seekTo(it) },
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Tx(
                        text = "${fmtPlayerTime(positionMs)} / ${fmtPlayerTime(durationMs)}",
                        color = Color(0xFFEDEDEF),
                        size = 12,
                        maxLines = 1,
                    )
                    Spacer(Modifier.weight(1f))
                    val stateText = when {
                        errorMsg != null -> "播放失败"
                        !prepared -> "加载中…"
                        playing -> "播放中"
                        else -> "已暂停"
                    }
                    Tx(text = stateText, color = Color(0xFFAEAEB2), size = 12, maxLines = 1)
                }
            }

            // 居中播放 / 暂停按钮或首次加载指示
            if (prepared) {
                Box(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .size(72.dp)
                        .clip(CircleShape)
                        .background(Color(0x88000000))
                        .pressClickable { togglePlayback() },
                    contentAlignment = Alignment.Center,
                ) {
                    Tx(
                        text = if (playing) "Ⅱ" else "▶",
                        color = Color.White,
                        size = if (playing) 26 else 28,
                        bold = true,
                        maxLines = 1,
                    )
                }
            } else if (errorMsg == null) {
                Column(
                    modifier = Modifier.align(Alignment.Center),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    QuadDotLoader(
                        color = BxColors.primary,
                        modifier = Modifier.size(width = 44.dp, height = 32.dp),
                    )
                    Spacer(Modifier.height(10.dp))
                    Tx(text = "正在加载视频…", color = Color(0xFFEDEDEF), size = 13)
                }
            }
        } else if (errorMsg == null) {
            // 控制层隐藏时：首次加载 / 缓冲中在屏幕中央显示加载指示
            if (!prepared || loading) {
                Box(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .size(58.dp)
                        .clip(CircleShape)
                        .background(Color(0x66000000)),
                    contentAlignment = Alignment.Center,
                ) {
                    QuadDotLoader(
                        color = BxColors.primary,
                        modifier = Modifier.size(width = 36.dp, height = 26.dp),
                    )
                }
            }
        }

        // 无法播放：提示原因 + 重试 / 返回
        errorMsg?.let { msg ->
            BxCard(
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(horizontal = 28.dp)
                    .fillMaxWidth(),
                corner = 24.dp,
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 20.dp, top = 18.dp, end = 20.dp, bottom = 18.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Tx(text = "无法播放", color = BxColors.text, size = 17, bold = true)
                    Tx(
                        text = msg,
                        color = BxColors.text2,
                        size = 13,
                        textAlign = TextAlign.Center,
                        lineSpacingSp = 3,
                        modifier = Modifier.padding(top = 10.dp),
                    )
                    Spacer(Modifier.height(16.dp))
                    Row(modifier = Modifier.fillMaxWidth()) {
                        if (textureRef != null) {
                            BxOutlineButton(
                                text = "重试",
                                modifier = Modifier.weight(1f),
                                tint = BxColors.text,
                                bold = true,
                                fontSize = 14,
                                height = 42.dp,
                                paddingH = 0.dp,
                                onClick = {
                                    errorMsg = null
                                    resumePosMs = 0
                                    val tv = textureRef
                                    if (tv != null) startPlayer(tv)
                                },
                            )
                            Spacer(Modifier.width(10.dp))
                        }
                        BxPrimaryButton(
                            text = "返回",
                            modifier = Modifier.weight(1f),
                            height = 42.dp,
                            fontSize = 15,
                            onClick = onBack,
                        )
                    }
                }
            }
        }
    }
}

/** TextureView 默认会把画面拉伸铺满；这里按视频宽高比居中缩放，留出黑边不变形。 */
private fun applyVideoAspect(tv: TextureView, videoW: Int, videoH: Int) {
    val vw = tv.width.toFloat()
    val vh = tv.height.toFloat()
    if (videoW <= 0 || videoH <= 0 || vw <= 0f || vh <= 0f) return
    val viewAspect = vw / vh
    val videoAspect = videoW.toFloat() / videoH.toFloat()
    val sx: Float
    val sy: Float
    if (viewAspect > videoAspect) {
        sx = videoAspect / viewAspect
        sy = 1f
    } else {
        sx = 1f
        sy = viewAspect / videoAspect
    }
    try {
        val m = Matrix()
        m.setScale(sx, sy, vw / 2f, vh / 2f)
        tv.setTransform(m)
    } catch (_: Throwable) {
    }
}

/** 自绘进度条：点击或横向拖动跳转，拖动时只做轻量绘制，无额外动画。 */
@Composable
private fun VideoSeekBar(
    positionMs: Long,
    durationMs: Long,
    enabled: Boolean,
    onSeek: (Long) -> Unit,
) {
    val frac = if (durationMs > 0) (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f) else 0f
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(28.dp)
            .pointerInput(enabled, durationMs) {
                if (!enabled || durationMs <= 0) return@pointerInput
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val width = size.width.toFloat().coerceAtLeast(1f)
                    fun seekAtX(x: Float) {
                        val f = (x / width).coerceIn(0f, 1f)
                        onSeek((f * durationMs).toLong())
                    }
                    seekAtX(down.position.x)
                    drag(down.id) { change ->
                        seekAtX(change.position.x)
                        change.consume()
                    }
                }
            },
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val cy = size.height / 2f
            val trackH = 4.dp.toPx()
            val r = trackH / 2f
            drawRoundRect(
                color = Color(0x55FFFFFF),
                topLeft = Offset(0f, cy - r),
                size = Size(size.width, trackH),
                cornerRadius = CornerRadius(r, r),
            )
            if (frac > 0f) {
                drawRoundRect(
                    color = BxColors.primary,
                    topLeft = Offset(0f, cy - r),
                    size = Size(size.width * frac, trackH),
                    cornerRadius = CornerRadius(r, r),
                )
            }
            drawCircle(
                color = Color.White,
                radius = 6.dp.toPx(),
                center = Offset(size.width * frac, cy),
            )
        }
    }
}

private fun fmtPlayerTime(ms: Long): String {
    val total = (ms.coerceAtLeast(0L)) / 1000L
    val h = total / 3600L
    val m = (total % 3600L) / 60L
    val s = total % 60L
    return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, s)
    else String.format(Locale.US, "%02d:%02d", m, s)
}

private fun playerErrorMessage(what: Int, extra: Int, proxyError: String?): String {
    if (!proxyError.isNullOrBlank()) return proxyError
    return when (extra) {
        MediaPlayer.MEDIA_ERROR_IO -> "网络读取失败：视频地址可能已过期、需要登录，或服务器不支持在线播放。\n可以先下载后用本机播放器观看。"
        MediaPlayer.MEDIA_ERROR_TIMED_OUT -> "连接超时，请检查网络后重试。"
        MediaPlayer.MEDIA_ERROR_MALFORMED -> "视频文件损坏，或编码格式不受支持。\n可以先下载后用第三方播放器观看。"
        MediaPlayer.MEDIA_ERROR_UNSUPPORTED -> "系统播放器不支持这个视频的格式或编码（如部分 MKV / AVI / HEVC）。\n可以先下载后用第三方播放器观看。"
        else -> "视频播放失败（错误码 $what/$extra）。可能是链接已过期，或格式不受支持。\n可以先下载后用第三方播放器观看。"
    }
}