package com.bxdownload.compose


import com.bxdownload.compose.glassbar.GlassButton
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
import androidx.activity.compose.PredictiveBackHandler
import androidx.activity.compose.setContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.pow
import io.github.suqi8.coui.kmp.blur.layerBackdrop
import io.github.suqi8.coui.kmp.blur.rememberLayerBackdrop
import com.kyant.backdrop.backdrops.layerBackdrop as kyantLayerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop as rememberKyantLayerBackdrop
import top.yukonga.miuix.kmp.blur.layerBackdrop as miuixLayerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop as rememberMiuixLayerBackdrop
import top.yukonga.miuix.kmp.material.isRuntimeShaderSupported

/** 设置二级页的统一转场参数：点击、系统返回、预测返回和边缘拖动共用，避免各入口手感不一致。 */
internal object SettingsTransitionSpec {
    const val DURATION_MS = 350
    const val PRIMARY_PARALLAX = 0.10f
    const val PRIMARY_MIN_SCALE = 0.97f
    const val PRIMARY_MIN_ALPHA = 0.65f
    const val SECONDARY_INITIAL_SCALE = 0.96f
    const val SECONDARY_LIFT_DP = 20f
    const val EDGE_COMPLETION_FRACTION = 0.30f

    fun shouldCompleteEdgeDrag(distancePx: Float, widthPx: Float): Boolean =
        widthPx > 0f && distancePx >= widthPx * EDGE_COMPLETION_FRACTION

    fun settleDurationMs(target: Float, current: Float): Int =
        (DURATION_MS * abs(target - current)).toInt().coerceIn(120, DURATION_MS)

    /** 页面级玻璃采样只看风格/能力/开关和页面，不随二级页转场阶段启停，避免转场中玻璃失效。 */
    fun shouldRecordPageBackdrop(
        nativeStyle: Boolean,
        blurSupported: Boolean,
        liquidGlassButton: Boolean,
        tab: Int,
    ): Boolean = !nativeStyle && blurSupported && liquidGlassButton && tab == 0
}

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
        // 初始化主题深浅 / 原生安卓（Material You）动态取色：按持久化设置在首帧前对齐，避免闪色
        BxThemeRuntime.init(this)
        XunleiWeb.bind(this)
        // 通知渠道创建是 binder 调用，挪到后台线程，别占冷启动主线程
        Thread {
            try {
                Notifier.ensureChannel(applicationContext)
            } catch (_: Throwable) {
            }
        }.start()
        setContent {
            BxTheme {
                BxApp()
            }
        }
    }
}

@Composable
private fun BxApp() {
    val context = LocalContext.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val appVersionName = remember {
        try {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: ""
        } catch (_: Throwable) {
            ""
        }
    }
    val updateController = remember { UpdateController(context, scope, appVersionName) }
    // 当前界面风格：false = 默认液态玻璃（Miuix）风格，true = 原生安卓（Clean Material 3）风格
    val native = UiSettings.nativeStyle
    // 状态栏 / 导航栏图标明暗跟随深浅色模式
    SystemBarAppearance(dark = BxThemeRuntime.isDark)

    // 四页 Pager：和「液态导航栏」一样直接用 Compose 官方 HorizontalPager（跟手拖动 / 惯性甩动 / 弹簧吸附为系统默认手感）
    val pagerState = rememberPagerState(initialPage = 0, pageCount = { 4 })
    val mainPagerGesture = rememberMainPagerGestureState()
    val bxPager = rememberBxPagerState(pagerState)
    val currentTab = bxPager.selectedPage
    var showHistory by remember { mutableStateOf(false) }
    // 关于页 → 设置二级页：所有入口共用 Animatable 进度；动画锁防止转场期间重复跳转。
    var showSettings by remember { mutableStateOf(false) }
    val settingsProgress = remember { Animatable(0f) }
    var settingsAnimating by remember { mutableStateOf(false) }
    var settingsEdgeDragging by remember { mutableStateOf(false) }
    var settingsSystemBackDragging by remember { mutableStateOf(false) }
    var edgeDragProgress by remember { mutableFloatStateOf(1f) }
    var edgeDragDistance by remember { mutableFloatStateOf(0f) }
    var rootWidthPx by remember { mutableFloatStateOf(0f) }
    val currentSettingsProgress: () -> Float = {
        (if (settingsEdgeDragging) edgeDragProgress else settingsProgress.value).coerceIn(0f, 1f)
    }
    val keepSettings by remember {
        derivedStateOf { showSettings || settingsProgress.value > 0.001f }
    }
    val settingsInputBlocked by remember {
        derivedStateOf {
            showSettings || settingsAnimating || settingsEdgeDragging ||
                settingsSystemBackDragging || settingsProgress.value > 0.001f
        }
    }

    fun launchSettingsTransition(target: Float, startAt: Float? = null) {
        settingsAnimating = true
        showSettings = target == 1f
        scope.launch {
            try {
                if (startAt != null) settingsProgress.snapTo(startAt)
                // 松手后的第一帧仍使用手势进度，snapTo 后再切回动画值，避免跳帧。
                settingsEdgeDragging = false
                settingsProgress.animateTo(
                    targetValue = target,
                    animationSpec = tween(
                        durationMillis = if (startAt == null) {
                            SettingsTransitionSpec.DURATION_MS
                        } else {
                            SettingsTransitionSpec.settleDurationMs(target, startAt)
                        },
                        easing = FastOutSlowInEasing,
                    ),
                )
            } finally {
                settingsEdgeDragging = false
                settingsAnimating = false
            }
        }
    }

    fun openSettings() {
        if (showSettings || settingsAnimating || settingsEdgeDragging ||
            settingsSystemBackDragging || settingsProgress.value > 0.001f
        ) return
        launchSettingsTransition(1f)
    }

    fun requestSettingsBack() {
        if (!showSettings || settingsAnimating || settingsEdgeDragging || settingsSystemBackDragging) return
        launchSettingsTransition(0f)
    }

    var aboutRefreshKey by remember { mutableIntStateOf(0) }
    var cloudRefreshKey by remember { mutableIntStateOf(0) }
    // 弹窗仍用 Miuix textureBlur：仅 Android 13+ 且支持 RuntimeShader 时启用，低版本 dialogBackdrop = null。
    val blurSupported = remember { Build.VERSION.SDK_INT >= 33 && isRuntimeShaderSupported() }
    // 底栏改用 COUI blur（与「液态导航栏」同款，内部按 API 自动降级）：记录四个页面内容供底栏玻璃实时采样。
    val navBackdrop = rememberLayerBackdrop {
        drawRect(BxColors.bg)
        drawContent()
    }
    // 官方 Kyant0 Backdrop 的真实内容录制层：链接页（图集照片 + 顶部模糊后的列表）录进这一层，
    // 顶栏「历史」玻璃按钮直接采样它；「下载」按钮则在每个图集格子里各自采样所在图片。
    val pageBackdrop = rememberKyantLayerBackdrop()
    // 采样录制层必须与液态玻璃控件同生命周期：转场期间若中途卸载，底栏和「历史」按钮会失去背景采样而失效。
    val realPageBackdropOn = SettingsTransitionSpec.shouldRecordPageBackdrop(
        nativeStyle = native,
        blurSupported = isBlurEffectsSupported(),
        liquidGlassButton = UiSettings.liquidGlassButton,
        tab = currentTab,
    )
    // 弹窗在两种界面风格下统一使用高斯磨砂。录制层只在至少一个弹窗可见时挂到根布局，
    // 平时不做全屏捕获；低版本 Backdrop 为 null，仅保留半透明降级。
    val dialogBackdrop = if (blurSupported) rememberMiuixLayerBackdrop() else null
    val dialogRecording = dialogBackdrop != null && BxDialogRuntime.hasVisibleDialogs
    // 冷启动提示弹窗：每次冷启动先弹出；选过「不再提示」后不再显示（「知道了」则下次冷启动仍弹出）。
    // 冷启动优化：弹窗（独立窗口 + 全屏渐进模糊）延后到主界面第一帧画完再挂载，首帧只画主界面 + 底栏，出画面更快。
    var showDisclaimer by remember { mutableStateOf(false) }
    val disclaimerHidden = remember { isDisclaimerHidden(context) }
    LaunchedEffect(Unit) {
        if (!disclaimerHidden) {
            withFrameNanos { }
            showDisclaimer = true
        }
    }
    // 每次冷启动自动检查 GitHub Releases 更新：等启动提示弹窗关掉、界面空闲下来后在后台查，
    // 失败/线上版本较旧都静默忽略，不阻塞冷启动。发现新版本时由 BxUpdateDialog 弹出更新提示。
    var updateChecked by remember { mutableStateOf(false) }
    LaunchedEffect(showDisclaimer) {
        if (showDisclaimer || updateChecked) return@LaunchedEffect
        // 首次组合时 showDisclaimer 还是 false，若本次要弹启动提示，它会在下一帧变成 true 并取消这里；
        // 所以等延迟真正走完、确认没有启动提示挡住后再标记已检查，避免更新检测被首帧取消后不再执行。
        delay(1000)
        if (showDisclaimer || updateChecked) return@LaunchedEffect
        updateChecked = true
        updateController.checkForUpdate()
    }
    // 冷启动优化 2：后台三页不在首帧一起组合。等启动弹窗（若有）关闭后，从下一帧开始一页一页地挂载，
    // 每页之间留一点空闲，把「组合 + 布局 + 图片解码 + 网盘配额刷新（会初始化迅雷隐藏 WebView）」的开销摊到多帧里，
    // 不再在首屏刚出来时一口气卡一大帧。用户提前切到某页时会立即挂载（条件里带 currentTab == n），不会出现空白页。
    // 挂载顺序：下载页 → 关于页 → 网盘页（网盘页要刷新配额 / 建隐藏 WebView，最贵，放最后）。
    var stagedPages by remember { mutableIntStateOf(0) }
    LaunchedEffect(showDisclaimer) {
        if (showDisclaimer) return@LaunchedEffect
        withFrameNanos { }
        if (stagedPages < 1) {
            delay(350)
            stagedPages = 1
        }
        withFrameNanos { }
        if (stagedPages < 2) {
            delay(350)
            stagedPages = 2
        }
        withFrameNanos { }
        if (stagedPages < 3) {
            delay(350)
            stagedPages = 3
        }
    }

    val linkScroll = rememberLazyListState()
    val cloudScroll = rememberLazyListState()
    val downloadScroll = rememberLazyListState()
    val aboutScroll = rememberLazyListState()

    // 生命周期：回到前台时检查剪贴板 / 刷新关于页
    var resumeTick by remember { mutableIntStateOf(0) }
    // 从后台通知/桌面回到软件时，把仍在后台下载或已下完的更新任务接回弹窗（进度 / 立即安装）。
    LaunchedEffect(resumeTick) {
        if (resumeTick > 0) updateController.syncBackgroundTask()
    }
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

    // 冷启动：等启动弹窗关掉、三页都挂载完、界面空闲下来后，再自动重新登录并刷新迅雷网盘（隐藏网页静默续期 token + 预热风控）。
    // 原来固定在启动 1.5 秒后跑，正好撞上冷启动阶段；首次初始化隐藏 WebView（加载 Chromium 内核）会把主线程卡住几百毫秒。
    LaunchedEffect(showDisclaimer, stagedPages) {
        if (showDisclaimer || stagedPages < 3) return@LaunchedEffect
        delay(1200)
        try {
            val xl = CloudAccounts.byId("xunlei")
            if (xl is XunleiDrive && CloudAccounts.isLoggedIn(context, xl)) {
                val ok = withContext(Dispatchers.IO) { XunleiWeb.autoReloginAndRefresh() }
                if (ok) cloudRefreshKey++
            }
        } catch (_: Throwable) {
        }
    }

    // 切到关于页（点底栏或手指滑过去）时刷新关于页数据
    LaunchedEffect(currentTab) {
        if (currentTab == 3) aboutRefreshKey++
    }

    // 手指滑动 Pager 时同步底栏高亮（与「液态导航栏」一样的 LaunchedEffect(currentPage) → syncPage）
    LaunchedEffect(pagerState) {
        snapshotFlow { pagerState.currentPage }.collect { bxPager.syncPage() }
    }

    // 点底栏 / 返回键 / 业务切页：走和「液态导航栏」完全相同的弹簧滚页动画（PagerNavigationSpringSpec）
    fun selectTab(idx: Int) {
        bxPager.animateToPage(idx)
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
    // 系统返回键 / Android 13+ 预测返回：进度事件直接驱动同一个转场；完成则退出，取消则完整回到设置页。
    PredictiveBackHandler(
        // 退出动画中仍保持注册并吞掉返回事件，避免关闭自身导致动画被取消；期间不会再次跳转。
        enabled = keepSettings && !settingsEdgeDragging,
    ) { events ->
        if (settingsAnimating || !showSettings) {
            events.collect { }
            return@PredictiveBackHandler
        }
        settingsSystemBackDragging = true
        var gestureFinished = false
        try {
            events.collect { event ->
                settingsProgress.snapTo((1f - event.progress).coerceIn(0f, 1f))
            }
            // Flow 正常结束才代表用户确认返回；之后若 Compose 因状态变化取消协程，不应误判成手势取消。
            gestureFinished = true
            settingsAnimating = true
            showSettings = false
            settingsProgress.animateTo(
                targetValue = 0f,
                animationSpec = tween(
                    durationMillis = SettingsTransitionSpec.settleDurationMs(0f, settingsProgress.value),
                    easing = FastOutSlowInEasing,
                ),
            )
        } catch (_: CancellationException) {
            if (!gestureFinished) {
                settingsAnimating = true
                showSettings = true
                settingsProgress.animateTo(
                    targetValue = 1f,
                    animationSpec = tween(
                        durationMillis = SettingsTransitionSpec.settleDurationMs(1f, settingsProgress.value),
                        easing = FastOutSlowInEasing,
                    ),
                )
            }
        } finally {
            settingsSystemBackDragging = false
            settingsAnimating = false
        }
    }
    BackHandler(enabled = currentTab != 0 && !settingsInputBlocked) {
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
                .onGloballyPositioned { rootWidthPx = it.size.width.toFloat() }
                .then(if (dialogRecording && dialogBackdrop != null) Modifier.miuixLayerBackdrop(dialogBackdrop) else Modifier),
        ) {
            // 一级页：后退 10%、缩至 0.97、透明度降至 0.65，始终可见；不加纯黑遮罩。
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(settingsInputBlocked) {
                        if (settingsInputBlocked) {
                            awaitPointerEventScope {
                                while (true) {
                                    awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
                                }
                            }
                        }
                    }
                    .graphicsLayer {
                        val p = currentSettingsProgress()
                        translationX = -size.width * SettingsTransitionSpec.PRIMARY_PARALLAX * p
                        scaleX = 1f - (1f - SettingsTransitionSpec.PRIMARY_MIN_SCALE) * p
                        scaleY = scaleX
                        alpha = 1f - (1f - SettingsTransitionSpec.PRIMARY_MIN_ALPHA) * p
                        clip = true
                    },
            ) {
                    // 四页 Pager：直接使用 Compose 官方 HorizontalPager（与「液态导航栏」同款），
                    // 跟手拖动 / 惯性衰减 / 弹簧吸附都是系统默认手感，overscrollEffect = null 去掉首尾页边缘拉伸；
                    // beyondViewportPageCount = 3 让四页都保持组合、不销毁（滚动位置与页面状态都在）。
                    // 页面内容录进 Backdrop 的 LayerBackdrop，底栏外层玻璃、隐藏层和选中胶囊都从这里实时采样。
                    HorizontalPager(
                        state = pagerState,
                        modifier = Modifier
                            .fillMaxSize()
                            // 只放行明确的横向手势；斜向和竖向手势留给页面内列表。
                            .mainPagerGestureGate(mainPagerGesture, enabled = !settingsInputBlocked)
                            .clipToBounds()
                            // 原生风格、低版本或关闭底栏玻璃时，不再录制这层全屏 Backdrop。
                            .then(
                                if (!native && blurSupported && UiSettings.liquidGlassNav) {
                                    Modifier.layerBackdrop(navBackdrop)
                                } else Modifier,
                            )
                            // 链接页顶栏「历史」按钮单独采样；转场中保持挂载，不能中途卸载。
                            .then(if (!native && realPageBackdropOn) Modifier.kyantLayerBackdrop(pageBackdrop) else Modifier),
                        overscrollEffect = null,
                        userScrollEnabled = !settingsInputBlocked,
                        verticalAlignment = Alignment.Top,
                        beyondViewportPageCount = 3,
                        key = { it },
                    ) { page ->
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(BxColors.bg),
                        ) {
                            when (page) {
                                0 -> LinkScreen(
                                    scrollState = linkScroll,
                                    onTaskStarted = { selectTab(2) },
                                )
                                1 -> if (stagedPages >= 3 || currentTab == 1) {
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
                                2 -> if (stagedPages >= 1 || currentTab == 2) {
                                    DownloadScreen(
                                        scrollState = downloadScroll,
                                    )
                                }
                                else -> if (stagedPages >= 2 || currentTab == 3) {
                                    AboutScreen(
                                        scrollState = aboutScroll,
                                        refreshKey = aboutRefreshKey,
                                        onOpenSettings = { openSettings() },
                                    )
                                }
                            }
                        }
                    }

                    // 顶部标题栏：
                    // - 默认液态玻璃风格：无背景，标题与「历史」直接浮在列表及顶部渐进模糊之上（延伸到状态栏），随滚动缩放上移；
                    // - 原生安卓风格：紧凑的 Material 3 顶栏（纯色底，滚动后渐变到 surfaceContainer 色调，标题 24sp → 22sp 折叠）。
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .fillMaxWidth()
                            .then(
                                if (native) {
                                    Modifier.drawBehind {
                                        val e = headerE().coerceIn(0f, 1f)
                                        drawRect(lerp(BxColors.bg, BxColors.surface, e))
                                    }
                                } else {
                                    Modifier
                                },
                            ),
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .statusBarsPadding()
                                .padding(
                                    start = if (native) 16.dp else 20.dp,
                                    top = if (native) 8.dp else 24.dp,
                                    end = if (native) 8.dp else 6.dp,
                                    bottom = 4.dp,
                                )
                                .graphicsLayer {
                                    val ty = if (native) 10f else 22f
                                    translationY = with(density) { (-ty * headerE()).dp.toPx() }
                                },
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().height(if (native) 48.dp else 52.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Tx(
                                    text = titles[currentTab],
                                    modifier = Modifier
                                        .weight(1f)
                                        .graphicsLayer {
                                            val e = headerE()
                                            val shrink = if (native) 0.10f else 0.22f
                                            transformOrigin = TransformOrigin(0f, 0.32f)
                                            scaleX = 1f - shrink * e
                                            scaleY = 1f - shrink * e
                                            alpha = 1f
                                        },
                                    color = BxColors.text,
                                    size = if (native) 24 else 34,
                                    bold = !native,
                                    maxLines = 1,
                                )
                                if (currentTab != 3) {
                                    GlassButton(
                                        onClick = { showHistory = true },
                                        tint = BxColors.text2,
                                        baseColor = BxColors.bg,
                                        // 链接页：采样底下的图集照片 / 顶部渐进模糊后的列表，真实折射内容；其余页面是纯色底，用环境底图即可
                                        backdrop = if (realPageBackdropOn) pageBackdrop else null,
                                        shape = RoundedCornerShape(999.dp),
                                        contentPaddingH = 12.dp,
                                        modifier = Modifier.padding(start = 4.dp).height(34.dp),
                                    ) {
                                        Tx(text = "历史", color = BxColors.text2, size = 15, maxLines = 1)
                                    }
                                }
                            }
                        }
                    }

                    if (native) {
                    // 原生安卓风格：Material 3 NavigationBar（通栏 + 选中胶囊指示器，无水波纹模糊层，极致流畅）
                    NativeNavBar(
                        currentTab = currentTab,
                        onSelectTab = { selectTab(it) },
                        downloadBadge = { TaskState.pendingCount },
                        modifier = Modifier.align(Alignment.BottomCenter),
                    )
                } else {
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
                }
            }

            // 二级页：右侧 100% → 0、20dp 上移、0.96 → 1、透明度 0 → 1；返回完整反向播放。
            // 页内顶部栏和列表只做整组轻微错峰，不逐项弹跳。
            if (stagedPages >= 2 || keepSettings) {
                Box(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .fillMaxSize()
                        .graphicsLayer {
                            val p = currentSettingsProgress()
                            translationX = size.width * (1f - p)
                            translationY = SettingsTransitionSpec.SECONDARY_LIFT_DP.dp.toPx() * (1f - p)
                            scaleX = SettingsTransitionSpec.SECONDARY_INITIAL_SCALE +
                                (1f - SettingsTransitionSpec.SECONDARY_INITIAL_SCALE) * p
                            scaleY = scaleX
                            alpha = p
                            clip = true
                        },
                ) {
                    SettingsScreen(
                        onBack = { requestSettingsBack() },
                        active = showSettings && !settingsAnimating &&
                            !settingsEdgeDragging && !settingsSystemBackDragging,
                        transitionProgress = currentSettingsProgress,
                        updateController = updateController,
                    )
                }
            }

            // 左边缘返回（Android 13 以下也适用）：跟手右滑，松手按 30% 屏宽决定完成或取消。
            if (showSettings && !settingsAnimating && !settingsSystemBackDragging) {
                Box(
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .fillMaxHeight()
                        .width(24.dp)
                        .pointerInput(rootWidthPx) {
                            detectHorizontalDragGestures(
                                onDragStart = {
                                    settingsEdgeDragging = true
                                    edgeDragProgress = settingsProgress.value
                                    edgeDragDistance = 0f
                                },
                                onHorizontalDrag = { change, dragAmount ->
                                    change.consume()
                                    edgeDragDistance += dragAmount
                                    edgeDragProgress = if (rootWidthPx > 0f) {
                                        (1f - edgeDragDistance / rootWidthPx).coerceIn(0f, 1f)
                                    } else {
                                        1f
                                    }
                                },
                                onDragEnd = {
                                    val complete = SettingsTransitionSpec.shouldCompleteEdgeDrag(
                                        distancePx = edgeDragDistance,
                                        widthPx = rootWidthPx,
                                    )
                                    launchSettingsTransition(
                                        target = if (complete) 0f else 1f,
                                        startAt = edgeDragProgress,
                                    )
                                },
                                onDragCancel = {
                                    launchSettingsTransition(target = 1f, startAt = edgeDragProgress)
                                },
                            )
                        },
                )
            }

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

        // GitHub Releases 更新弹窗：只避让冷启动提示弹窗，设置二级页打开时也要能弹在设置页之上
        // （设置页「检查更新」发现新版本 / 下载进度 / 安装提示都在当前页面当场显示，不再等返回一级页）
        BxUpdateDialogHost(
            controller = updateController,
            showDisclaimer = showDisclaimer,
        )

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
