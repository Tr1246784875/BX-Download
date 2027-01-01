package com.bxdownload.compose

import android.app.Activity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import android.content.Intent
import android.graphics.Color as AColor
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.bxdownload.Notifier
import com.bxdownload.XunleiWeb
import com.bxdownload.cloud.CloudAccounts
import com.bxdownload.cloud.XunleiDrive
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import kotlin.math.pow
import kotlin.math.roundToInt
import io.github.suqi8.coui.kmp.blur.layerBackdrop
import io.github.suqi8.coui.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.blur.layerBackdrop as miuixLayerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop as rememberMiuixLayerBackdrop
import top.yukonga.miuix.kmp.material.isRuntimeShaderSupported

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        try {
            // 全面屏沉浸：列表延伸到状态栏下方，顶栏无背景悬浮，靠列表顶部渐进模糊承接
            enableEdgeToEdge(
                statusBarStyle = SystemBarStyle.dark(AColor.TRANSPARENT),
                navigationBarStyle = SystemBarStyle.dark(AColor.TRANSPARENT),
            )
        } catch (_: Throwable) {
        }
        BxBridge.init(this)
        UiSettings.ensureLoaded(this)
        Notifier.ensureChannel(this)
        XunleiWeb.bind(this)
        setContent {
            BxApp()
        }
    }
}

@Composable
private fun BxApp() {
    val context = LocalContext.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()

    var currentTab by remember { mutableIntStateOf(0) }
    var showHistory by remember { mutableStateOf(false) }
    var aboutRefreshKey by remember { mutableIntStateOf(0) }
    var cloudRefreshKey by remember { mutableIntStateOf(0) }
    var pageWidthPx by remember { mutableIntStateOf(0) }
    val pagerOffset = remember { Animatable(0f) }
    var pagerJob by remember { mutableStateOf<Job?>(null) }
    // 弹窗仍用 Miuix textureBlur：仅 Android 13+ 且支持 RuntimeShader 时启用，低版本 dialogBackdrop = null。
    val blurSupported = remember { Build.VERSION.SDK_INT >= 33 && isRuntimeShaderSupported() }
    // 底栏改用 COUI blur（与「液态导航栏」同款，内部按 API 自动降级）：记录四个页面内容供底栏玻璃实时采样。
    val navBackdrop = rememberLayerBackdrop {
        drawRect(BxColors.bg)
        drawContent()
    }
    // 弹窗用：捕获整个界面（含顶栏、底栏、状态栏区域），全屏模糊。
    val dialogBackdrop = if (blurSupported) rememberMiuixLayerBackdrop() else null
    // 冷启动提示弹窗：每次冷启动先弹出；选过「不再提示」后不再显示（「知道了」则下次冷启动仍弹出）
    var showDisclaimer by remember { mutableStateOf(!isDisclaimerHidden(context)) }

    val linkScroll = rememberLazyListState()
    val cloudScroll = rememberLazyListState()
    val downloadScroll = rememberLazyListState()
    val aboutScroll = rememberLazyListState()

    // 生命周期：回到前台时检查剪贴板 / 刷新关于页
    var resumeTick by remember { mutableIntStateOf(0) }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val obs = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) resumeTick++
        }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
    }
    LaunchedEffect(resumeTick) {
        if (currentTab == 0) BxBridge.checkClipboardOnce(context)
        if (currentTab == 3) aboutRefreshKey++
    }

    // 任务状态轮询：有进行中的任务（下载中/解析中/等待/暂停中/导出中）时 250ms 刷新进度/网速；
    // 全部完成/暂停/出错/取消后降到 800ms，避免列表静止时还每 250ms 空转一轮
    LaunchedEffect(Unit) {
        while (true) {
            BxBridge.refreshTasks(context)
            delay(if (TaskState.tasks.any { taskIsLive(it) }) 250L else 800L)
        }
    }

    // 冷启动：首屏稳定后自动重新登录并刷新迅雷网盘（隐藏网页静默续期 token + 预热风控）
    LaunchedEffect(Unit) {
        delay(1500)
        try {
            val xl = CloudAccounts.byId("xunlei")
            if (xl is XunleiDrive && CloudAccounts.isLoggedIn(context, xl)) {
                val ok = withContext(Dispatchers.IO) { XunleiWeb.autoReloginAndRefresh() }
                if (ok) cloudRefreshKey++
            }
        } catch (_: Throwable) {
        }
    }

    // 冷启动优化 2：网盘页 / 关于页首帧先不组合，首屏稳定后再挂载（切过去也会立即组合）
    var deferredPagesReady by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(420)
        deferredPagesReady = true
    }

    fun selectTab(idx: Int) {
        val prev = currentTab
        currentTab = idx
        if (prev != idx) {
            if (idx == 3) aboutRefreshKey++
            if (pageWidthPx > 0) {
                pagerJob?.cancel()
                pagerJob = scope.launch {
                    pagerOffset.animateTo(
                        targetValue = idx * pageWidthPx.toFloat(),
                        animationSpec = tween(280, easing = decelEasing(1.8f)),
                    )
                }
            } else {
                scope.launch { pagerOffset.snapTo(0f) }
            }
        } else if (pageWidthPx > 0) {
            // 拖拽后松手回到当前页（把被拖偏的页面吸附回原位）
            pagerJob?.cancel()
            pagerJob = scope.launch {
                pagerOffset.animateTo(
                    targetValue = idx * pageWidthPx.toFloat(),
                    animationSpec = tween(220, easing = decelEasing(1.4f)),
                )
            }
        }
    }

    LaunchedEffect(pageWidthPx) {
        if (pageWidthPx > 0) {
            pagerJob?.cancel()
            pagerOffset.snapTo(currentTab * pageWidthPx.toFloat())
        }
    }

    // 登录页改为独立 Activity（与原生 Java 版 LoginActivity 同款 WebView 加载流程）
    val loginLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        val driveId = result.data?.getStringExtra(WebLoginActivity.EXTRA_DRIVE)
        if (result.resultCode == Activity.RESULT_OK && driveId != null) {
            val d = CloudAccounts.byId(driveId)
            if (d is XunleiDrive) {
                try {
                    XunleiWeb.reload()
                } catch (_: Throwable) {
                }
            }
        }
        cloudRefreshKey++
    }
    BackHandler(enabled = currentTab != 0) {
        selectTab(0)
    }

    // 顶栏标题滚动联动：滑动 84dp 完成，阻尼曲线 e = 1 - (1 - t)^2.2
    // LazyColumn 单 item 列表：firstVisibleItemScrollOffset 即当前滚动像素偏移
    val headerThreshold = with(density) { 84.dp.toPx() }
    fun headerE(): Float {
        val offset = when (currentTab) {
            0 -> linkScroll.firstVisibleItemScrollOffset
            1 -> cloudScroll.firstVisibleItemScrollOffset
            2 -> downloadScroll.firstVisibleItemScrollOffset
            else -> aboutScroll.firstVisibleItemScrollOffset
        }
        val t = (offset / headerThreshold).coerceIn(0f, 1f)
        return 1f - (1f - t).pow(2.2f)
    }
    val titles = listOf("链接", "网盘", "下载", "关于")

    CompositionLocalProvider(LocalDialogBackdrop provides dialogBackdrop) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(BxColors.bg)
            .then(if (dialogBackdrop != null) Modifier.miuixLayerBackdrop(dialogBackdrop) else Modifier),
    ) {
            // 四页并排预加载，横向平移切换（280ms 减速），页面不销毁，不闪黑。
            // 页面内容录进 Backdrop 的 LayerBackdrop，底栏外层玻璃、隐藏层和选中胶囊都从这里实时采样。
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clipToBounds()
                    .onSizeChanged { pageWidthPx = it.width }
                    .layerBackdrop(navBackdrop)
                    .pagerSwipe(
                        pageWidthPx = pageWidthPx,
                        pageCount = 4,
                        currentTab = { currentTab },
                        pagerOffset = pagerOffset,
                        scope = scope,
                        cancelPagerAnimation = { pagerJob?.cancel() },
                        onSettle = { selectTab(it) },
                    ),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer { translationX = -pagerOffset.value }
                        .background(BxColors.bg),
                ) {
                    LinkScreen(
                        scrollState = linkScroll,
                        onTaskStarted = { selectTab(2) },
                    )
                }
                if (deferredPagesReady || currentTab == 1) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer { translationX = pageWidthPx - pagerOffset.value }
                            .background(BxColors.bg),
                    ) {
                        CloudScreen(
                            scrollState = cloudScroll,
                            refreshKey = cloudRefreshKey,
                            onOpenLogin = { d ->
                                loginLauncher.launch(
                                    Intent(context, WebLoginActivity::class.java)
                                        .putExtra(WebLoginActivity.EXTRA_DRIVE, d.id()),
                                )
                            },
                            onTaskStarted = { selectTab(2) },
                        )
                    }
                }
                if (deferredPagesReady || currentTab == 2) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer { translationX = pageWidthPx * 2f - pagerOffset.value }
                            .background(BxColors.bg),
                    ) {
                        DownloadScreen(
                            scrollState = downloadScroll,
                        )
                    }
                }
                if (deferredPagesReady || currentTab == 3) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer { translationX = pageWidthPx * 3f - pagerOffset.value }
                            .background(BxColors.bg),
                    ) {
                        AboutScreen(
                            scrollState = aboutScroll,
                            refreshKey = aboutRefreshKey,
                        )
                    }
                }
            }

            // 顶部标题栏：无背景、标题与「历史」直接浮在列表及顶部渐进模糊之上（延伸到状态栏），随滚动缩放上移
            // 进度在 graphicsLayer 的绘制阶段读取，滚动时只重绘不重组，不拖累列表
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(start = 20.dp, top = 24.dp, end = 6.dp, bottom = 4.dp)
                    .graphicsLayer {
                        translationY = with(density) { (-22f * headerE()).dp.toPx() }
                    },
            ) {
                // 固定顶栏高度：前两页右侧有「历史」按钮（带 8dp 上下点击热区），关于页没有，
                // 不固定高度会导致关于页顶栏变矮、整页上移。统一 52dp 高度保证三页标题位置完全一致。
                Row(
                    modifier = Modifier.fillMaxWidth().height(52.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Tx(
                        text = titles[currentTab],
                        modifier = Modifier
                            .weight(1f)
                            .graphicsLayer {
                                val e = headerE()
                                transformOrigin = TransformOrigin(0f, 0.32f)
                                scaleX = 1f - 0.22f * e
                                scaleY = 1f - 0.22f * e
                                alpha = 1f
                            },
                        color = BxColors.text,
                        size = 34,
                        bold = true,
                        maxLines = 1,
                    )
                    if (currentTab != 3) {
                        Box(
                            modifier = Modifier
                                .pressClickable { showHistory = true }
                                .padding(start = 14.dp, top = 10.dp, end = 8.dp, bottom = 10.dp),
                        ) {
                            Tx(text = "历史", color = BxColors.text2, size = 16)
                        }
                    }
                }
            }


        // COUI 液态玻璃底部悬浮胶囊（和「液态导航栏」同款：模糊 + vibrancy + 透镜 + 重力高光；低版本自动降级纯色）
        LiquidGlassNavBar(
            currentTab = currentTab,
            onSelectTab = { selectTab(it) },
            backdrop = navBackdrop,
            downloadBadge = { TaskState.pendingCount },
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = NavBottomMargin),
        )

        // 下载历史弹窗（顶栏「历史」）
        if (showHistory) {
            HistoryDialog(
                onDismiss = { showHistory = false },
                onPick = { url ->
                    showHistory = false
                    val cur = DraftState.links.trim()
                    DraftState.links = if (cur.isEmpty()) url else url + "\n" + cur
                    DraftState.code = BxBridge.extractCode(url)
                    selectTab(0)
                    scope.launch { linkScroll.animateScrollToItem(0) }
                },
                onCleared = {
                    scope.launch { BxBridge.clearHistory(context) }
                },
            )
        }

        // 冷启动提示弹窗（在界面最上层弹出）
        if (showDisclaimer) {
            StartupDisclaimerDialog(
                onDismiss = { showDisclaimer = false },
                onNeverShow = {
                    setDisclaimerHidden(context)
                    showDisclaimer = false
                },
            )
        }
    }
    }
}

/**
 * 四页并排布局的左右滑动切页：
 * - 跟手拖动：拖动时实时改 pagerOffset 让页面跟手平移；
 * - 松手吸附：滑过当前页一半（或快速滑动超过速度阈值）就去相邻页，否则弹回原页；
 * - 竖直方向的列表滚动不受影响：横向位移没超过触摸阈值就放弃本次手势。
 */
internal fun Modifier.pagerSwipe(
    pageWidthPx: Int,
    pageCount: Int,
    currentTab: () -> Int,
    pagerOffset: Animatable<Float, AnimationVector1D>,
    scope: CoroutineScope,
    cancelPagerAnimation: () -> Unit,
    onSettle: (Int) -> Unit,
): Modifier = this.then(
    Modifier.pointerInput(pageWidthPx, pageCount) {
        if (pageWidthPx <= 0 || pageCount <= 0) return@pointerInput
        val w = pageWidthPx.toFloat()
        val maxOffset = (pageCount - 1) * w
        val tracker = VelocityTracker()
        detectHorizontalDragGestures(
            onDragStart = {
                cancelPagerAnimation()
                tracker.resetTracking()
            },
            onHorizontalDrag = { change, dragAmount ->
                tracker.addPosition(change.uptimeMillis, change.position)
                change.consume()
                val target = (pagerOffset.value - dragAmount).coerceIn(0f, maxOffset)
                scope.launch { pagerOffset.snapTo(target) }
            },
            onDragEnd = {
                val vx = tracker.calculateVelocity().x
                val base = currentTab()
                val pos = pagerOffset.value
                // 滑过当前页的一半 → 靠当前偏移取整到最近页
                var target = (pos / w).roundToInt().coerceIn(0, pageCount - 1)
                // 快速滑动：即使没滑到一半也翻到相邻页（左滑下一张、右滑上一张）
                if (vx <= -650f) target = (base + 1).coerceIn(0, pageCount - 1)
                else if (vx >= 650f) target = (base - 1).coerceIn(0, pageCount - 1)
                onSettle(target)
            },
            onDragCancel = {
                onSettle(currentTab())
            },
        )
    },
)
