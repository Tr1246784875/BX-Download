package com.bxdownload.compose

import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.test.swipeUp
import com.bxdownload.DownloadPaths
import com.bxdownload.engine.DownloadTask
import io.github.suqi8.coui.kmp.blur.layerBackdrop
import io.github.suqi8.coui.kmp.blur.rememberLayerBackdrop
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/** 6.14.4 新需求：下载页最新在上、底栏角标、左右滑动切页、冷启动提示弹窗。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class NewFeaturesTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @After
    fun tearDown() {
        TaskState.tasks.clear()
    }

    private fun makeTask(name: String, state: String): DownloadTask {
        val dir = DownloadPaths.dir(rule.activity)
        val f = File(dir, name)
        f.writeBytes(ByteArray(8))
        val t = DownloadTask("https://example.com/$name", dir, 8)
        t.filename = name
        t.state = state
        t.total = 8
        t.ranged = true
        t.segments = arrayOf(DownloadTask.Segment(0, 7, 8))
        t.path = f
        return t
    }

    /** 下载页：后加入（更新）的任务排在旧任务上面。 */
    @Test
    fun downloadListShowsNewestOnTop() {
        TaskState.tasks.clear()
        val old = makeTask("old_first.mp4", DownloadTask.DONE)
        val new = makeTask("new_latest.mp4", DownloadTask.DONE)
        TaskState.tasks.add(old)
        TaskState.tasks.add(new)
        rule.setContent { DownloadScreen(rememberLazyListState()) }
        rule.waitForIdle()
        val yNew = rule.onNodeWithText("new_latest.mp4").fetchSemanticsNode().positionInRoot.y
        val yOld = rule.onNodeWithText("old_first.mp4").fetchSemanticsNode().positionInRoot.y
        assert(yNew < yOld) { "最新下载的任务应排在上面：new=$yNew old=$yOld" }
    }

    /** 未完成任务数统计：DONE / CANCELED 不算，其余（等待/下载中/暂停/出错…）都算。 */
    @Test
    fun pendingCountCountsUnfinished() {
        val dir = DownloadPaths.dir(rule.activity)
        val t1 = DownloadTask("https://example.com/a", dir, 8).apply { state = DownloadTask.DOWNLOADING }
        val t2 = DownloadTask("https://example.com/b", dir, 8).apply { state = DownloadTask.DONE }
        val t3 = DownloadTask("https://example.com/c", dir, 8).apply { state = DownloadTask.PAUSED }
        val t4 = DownloadTask("https://example.com/d", dir, 8).apply { state = DownloadTask.CANCELED }
        val t5 = DownloadTask("https://example.com/e", dir, 8).apply { state = DownloadTask.ERROR }
        assert(pendingCountOf(listOf(t1, t2, t3, t4, t5)) == 3) {
            "未完成数应为 3，实际 ${pendingCountOf(listOf(t1, t2, t3, t4, t5))}"
        }
    }

    /** 底栏「下载」标签右上角数字角标：有未完成任务时显示数量，清空后消失。 */
    @Test
    fun navBarShowsBadgeOnDownloadTab() {
        val badgeState = mutableIntStateOf(3)
        rule.setContent {
            val navBackdrop = rememberLayerBackdrop {
                drawRect(BxColors.bg)
                drawContent()
            }
            Box(Modifier.fillMaxSize().background(BxColors.bg)) {
                Box(Modifier.fillMaxSize().layerBackdrop(navBackdrop)) {}
                LiquidGlassNavBar(
                    currentTab = 0,
                    onSelectTab = {},
                    backdrop = navBackdrop,
                    downloadBadge = { badgeState.intValue },
                    modifier = Modifier.align(Alignment.BottomCenter),
                )
            }
        }
        rule.waitForIdle()
        rule.onNodeWithText("3").assertExists()
        rule.runOnIdle { badgeState.intValue = 0 }
        rule.waitForIdle()
        rule.onNodeWithText("3").assertDoesNotExist()
    }

    /** 冷启动提示弹窗：文案 + 两个按钮都在；点「赞助作者」展开收款二维码。 */
    @Test
    fun disclaimerDialogShowsTextAndExpandsQr() {
        rule.setContent { StartupDisclaimerDialog(onDismiss = {}, onNeverShow = {}) }
        rule.waitForIdle()
        rule.onNodeWithText("本软件仅供学习交流使用，不可传播，有任何问题可点击关于，加入作者的QQ频道，发帖询问。")
            .assertIsDisplayed()
        rule.onNodeWithText("知道了").assertIsDisplayed()
        rule.onNodeWithText("不再提示").assertIsDisplayed()
        rule.onNodeWithContentDescription("收款二维码").assertDoesNotExist()
        rule.mainClock.advanceTimeBy(600)
        rule.waitForIdle()
        rule.onNodeWithText("请作者喝杯奶茶").assertExists()
        rule.onNodeWithText("展开").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("收起").assertExists()
        rule.onNodeWithContentDescription("收款二维码").assertExists()
        rule.onNodeWithText("如果感觉软件做的还不错，可以请作者喝杯奶茶，这是作者继续创作的动力，感谢您的喜欢")
            .assertExists()
    }

    /** 点「知道了」：只关闭弹窗，不触发「不再提示」。 */
    @Test
    fun disclaimerKnowItClosesOnly() {
        var closed = false
        var never = false
        rule.setContent {
            StartupDisclaimerDialog(onDismiss = { closed = true }, onNeverShow = { never = true })
        }
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(600)
        rule.waitForIdle()
        rule.onNodeWithText("知道了").performClick()
        rule.mainClock.advanceTimeBy(600)
        rule.waitForIdle()
        assert(closed) { "点「知道了」没有关闭弹窗" }
        assert(!never) { "点「知道了」不应触发不再提示" }
    }

    /** 点「不再提示」：关闭弹窗并触发持久化回调。 */
    @Test
    fun disclaimerNeverShowClosesAndPersists() {
        var closed = false
        var never = false
        rule.setContent {
            StartupDisclaimerDialog(onDismiss = { closed = true }, onNeverShow = { never = true })
        }
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(600)
        rule.waitForIdle()
        rule.onNodeWithText("不再提示").performClick()
        rule.mainClock.advanceTimeBy(600)
        rule.waitForIdle()
        assert(closed) { "点「不再提示」没有关闭弹窗" }
        assert(never) { "点「不再提示」没有触发持久化回调" }
    }

    /** 「不再提示」的开关存进 SharedPreferences。 */
    @Test
    fun disclaimerHiddenPrefPersists() {
        val ctx = rule.activity.applicationContext
        assert(!isDisclaimerHidden(ctx)) { "默认不应该隐藏" }
        setDisclaimerHidden(ctx)
        assert(isDisclaimerHidden(ctx)) { "设置后应记住「不再提示」" }
    }

    /** 复刻 BxApp 的四页结构（官方 HorizontalPager + BxPagerState，与「液态导航栏」同一套）：左右滑动切页、上下滑不切页。 */
    @Test
    fun swipeLeftGoesToNextPage() {
        rule.setContent { SwipeHarness() }
        rule.waitForIdle()
        rule.onNodeWithText("current=0").assertExists()
        rule.onNodeWithTag("pageRoot").performTouchInput { swipeLeft() }
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(400)
        rule.waitForIdle()
        rule.onNodeWithText("current=1").assertExists()
        rule.onNodeWithText("settled=1").assertExists()
    }

    @Test
    fun swipeRightGoesBackToPreviousPage() {
        rule.setContent { SwipeHarness() }
        rule.waitForIdle()
        rule.onNodeWithTag("pageRoot").performTouchInput { swipeLeft() }
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(400)
        rule.waitForIdle()
        rule.onNodeWithText("current=1").assertExists()
        rule.onNodeWithTag("pageRoot").performTouchInput { swipeRight() }
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(400)
        rule.waitForIdle()
        rule.onNodeWithText("current=0").assertExists()
        rule.onNodeWithText("settled=0").assertExists()
    }

    @Test
    fun swipeUpDoesNotChangePage() {
        rule.setContent { SwipeHarness() }
        rule.waitForIdle()
        rule.onNodeWithTag("pageRoot").performTouchInput { swipeUp() }
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(400)
        rule.waitForIdle()
        rule.onNodeWithText("current=0").assertExists()
        rule.onNodeWithText("settled=0").assertExists()
    }

    /** 斜向滑动的纵轴分量过大时，整次手势都不能被误判成主页面横滑。 */
    @Test
    fun diagonalSwipeDoesNotChangePage() {
        rule.setContent { SwipeHarness() }
        rule.waitForIdle()
        rule.onNodeWithTag("pageRoot").performTouchInput {
            down(centerRight)
            val dx = -width * 0.60f
            val dy = height * 0.40f
            repeat(12) {
                moveBy(Offset(dx / 12f, dy / 12f), delayMillis = 20L)
            }
            up()
        }
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(400)
        rule.waitForIdle()
        rule.onNodeWithText("current=0").assertExists()
        rule.onNodeWithText("settled=0").assertExists()
    }

    @Test
    fun mainPagerDirectionLockUsesHorizontalAngle() {
        val slop = 16f
        assert(MainPagerGesturePolicy.isHorizontalIntent(40f, 19f, slop))
        assert(!MainPagerGesturePolicy.isHorizontalIntent(40f, 21f, slop))
        assert(!MainPagerGesturePolicy.isHorizontalIntent(8f, 40f, slop))
        assert(!MainPagerGesturePolicy.hasDirectionDelta(8f, 8f, slop))
        assert(MainPagerGesturePolicy.hasDirectionDelta(8f, 18f, slop))
    }

    /** 慢速拖过一小段（不过半、速度也小）松手：应回弹回原页，不翻页。 */
    @Test
    fun slowPartialDragSettlesBackToSamePage() {
        rule.setContent { SwipeHarness() }
        rule.waitForIdle()
        rule.onNodeWithTag("pageRoot").performTouchInput {
            down(center)
            val step = width * 0.02f
            repeat(12) {
                moveBy(Offset(-step, 0f), delayMillis = 60L)
            }
            up()
        }
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(400)
        rule.waitForIdle()
        rule.onNodeWithText("current=0").assertExists()
        rule.onNodeWithText("settled=0").assertExists()
    }

    /** 底栏点击切页：走与「液态导航栏」相同的 PagerNavigationSpringSpec 弹簧滚动，真正落到目标页。 */
    /** 二级页参数与 Harmony 式层级转场一致；边缘拖动 30% 完成，不足则取消。 */
    @Test
    fun settingsTransitionSpecAndEdgeThreshold() {
        assert(SettingsTransitionSpec.DURATION_MS in 320..380)
        assert(SettingsTransitionSpec.PRIMARY_PARALLAX in 0.08f..0.12f)
        assert(SettingsTransitionSpec.PRIMARY_MIN_SCALE == 0.97f)
        assert(SettingsTransitionSpec.PRIMARY_MIN_ALPHA == 0.65f)
        assert(SettingsTransitionSpec.SECONDARY_INITIAL_SCALE == 0.96f)
        assert(SettingsTransitionSpec.SECONDARY_LIFT_DP in 16f..24f)
        assert(!SettingsTransitionSpec.shouldCompleteEdgeDrag(299f, 1000f))
        assert(SettingsTransitionSpec.shouldCompleteEdgeDrag(300f, 1000f))
        assert(SettingsTransitionSpec.settleDurationMs(0f, 0.5f) == 175)
        assert(SettingsTransitionSpec.settleDurationMs(0f, 0.01f) == 120)
        // 页面级玻璃采样策略不接收转场状态：二级页打开/关闭全过程中都必须保持录制。
        assert(SettingsTransitionSpec.shouldRecordPageBackdrop(false, true, true, 0))
        assert(!SettingsTransitionSpec.shouldRecordPageBackdrop(true, true, true, 0))
        assert(!SettingsTransitionSpec.shouldRecordPageBackdrop(false, false, true, 0))
        assert(!SettingsTransitionSpec.shouldRecordPageBackdrop(false, true, false, 0))
        assert(!SettingsTransitionSpec.shouldRecordPageBackdrop(false, true, true, 3))
    }

    /** 大图集只预取屏幕附近图片，玻璃录制范围更小；远处格子不下载、不创建录制层。 */
    @Test
    fun galleryViewportPolicyLimitsLoadingAndGlassRecording() {
        val height = 1000
        assert(GalleryViewportPolicy.shouldLoad(0f, 500f, height))
        assert(GalleryViewportPolicy.shouldRecord(0f, 500f, height))
        assert(GalleryViewportPolicy.shouldLoad(1400f, 1800f, height))
        assert(!GalleryViewportPolicy.shouldLoad(2600f, 3000f, height))
        assert(GalleryViewportPolicy.shouldLoad(-1700f, -1400f, height))
        assert(!GalleryViewportPolicy.shouldLoad(-2200f, -1800f, height))
        assert(GalleryViewportPolicy.shouldRecord(1200f, 1300f, height))
        assert(!GalleryViewportPolicy.shouldRecord(1400f, 1800f, height))
        assert(!GalleryViewportPolicy.shouldRecord(-700f, -400f, height))
        assert(!GalleryViewportPolicy.shouldLoad(0f, 500f, 0))
        assert(!GalleryViewportPolicy.shouldLoad(500f, 400f, height))
    }

    /** 弹窗出现时才开启背景录制；移除后立即停止，避免无弹窗时全屏捕获空转。 */
    @Test
    fun dialogBackdropRecordingFollowsVisibility() {
        val visible = mutableStateOf(false)
        rule.setContent {
            BxTheme {
                if (visible.value) {
                    BxDialog(title = "透明磨砂", message = "背景透出", onDismiss = { visible.value = false })
                }
            }
        }
        rule.runOnIdle { assert(!BxDialogRuntime.hasVisibleDialogs) }
        rule.runOnIdle { visible.value = true }
        rule.waitForIdle()
        rule.onNodeWithText("透明磨砂").assertExists()
        rule.runOnIdle { assert(BxDialogRuntime.hasVisibleDialogs) }
        rule.runOnIdle { visible.value = false }
        rule.waitForIdle()
        rule.runOnIdle { assert(!BxDialogRuntime.hasVisibleDialogs) }
    }

    /** 原生安卓弹窗也走统一透明磨砂窗口，按钮仍按原时序关闭并执行业务回调。 */
    @Test
    fun nativeDialogUsesSharedAnimatedDialogPipeline() {
        UiSettings.setNativeStyle(rule.activity.applicationContext, true)
        val visible = mutableStateOf(true)
        var confirmed = false
        try {
            rule.setContent {
                BxTheme {
                    if (visible.value) {
                        BxDialog(
                            title = "原生磨砂",
                            message = "透出模糊背景",
                            positiveText = "确定",
                            onPositive = { confirmed = true },
                            onDismiss = { visible.value = false },
                        )
                    }
                }
            }
            rule.mainClock.advanceTimeBy(600)
            rule.waitForIdle()
            rule.onNodeWithText("原生磨砂").assertExists()
            rule.onNodeWithText("确定").performClick()
            rule.mainClock.advanceTimeBy(600)
            rule.waitForIdle()
            assert(confirmed) { "原生弹窗确定按钮未执行业务回调" }
            rule.onNodeWithText("原生磨砂").assertDoesNotExist()
            rule.runOnIdle { assert(!BxDialogRuntime.hasVisibleDialogs) }
        } finally {
            UiSettings.setNativeStyle(rule.activity.applicationContext, false)
        }
    }
}

@androidx.compose.runtime.Composable
private fun SwipeHarness() {
    val pagerState = rememberPagerState(initialPage = 0, pageCount = { 4 })
    val mainPagerGesture = rememberMainPagerGestureState()
    val bxPager = rememberBxPagerState(pagerState)
    val selectedPage = bxPager.selectedPage

    LaunchedEffect(pagerState) {
        snapshotFlow { pagerState.currentPage }.collect { bxPager.syncPage() }
    }

    Box(Modifier.fillMaxSize().testTag("pageRoot")) {
        HorizontalPager(
            state = pagerState,
            modifier = Modifier.fillMaxSize().mainPagerGestureGate(mainPagerGesture),
            overscrollEffect = null,
            userScrollEnabled = true,
            verticalAlignment = Alignment.Top,
            beyondViewportPageCount = 3,
            key = { it },
        ) { page ->
            Box(Modifier.fillMaxSize()) {
                Tx(text = "page-$page")
            }
        }
        Tx(text = "current=$selectedPage")
        Tx(text = "settled=${pagerState.currentPage}")
        // 模拟点底栏切到 index 2：走和 App 一样的 BxPagerState.animateToPage 弹簧
        Tx(
            text = "go2",
            modifier = Modifier
                .align(Alignment.TopStart)
                .testTag("go2")
                .clickable { bxPager.animateToPage(2) },
        )
    }
}
