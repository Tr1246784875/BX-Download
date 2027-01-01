package com.bxdownload.compose

import androidx.activity.ComponentActivity
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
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
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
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
        rule.onNodeWithText("展开").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("收起").assertExists()
        rule.onNodeWithContentDescription("收款二维码").assertExists()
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

    /** 复刻 BxApp 的四页并排结构 + 真实 pagerSwipe 手势：左右滑动切页、上下滑不切页。 */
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
    }
}

@androidx.compose.runtime.Composable
private fun SwipeHarness() {
    var currentTab by remember { mutableIntStateOf(0) }
    var pageWidthPx by remember { mutableIntStateOf(0) }
    val pagerOffset = remember { Animatable(0f) }
    var pagerJob by remember { mutableStateOf<Job?>(null) }
    val scope = rememberCoroutineScope()

    fun selectTab(idx: Int) {
        currentTab = idx
        pagerJob?.cancel()
        if (pageWidthPx > 0) {
            pagerJob = scope.launch {
                pagerOffset.animateTo(idx * pageWidthPx.toFloat(), tween(120))
            }
        }
    }

    LaunchedEffect(pageWidthPx) {
        if (pageWidthPx > 0) {
            pagerJob?.cancel()
            pagerOffset.snapTo(currentTab * pageWidthPx.toFloat())
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .onSizeChanged { pageWidthPx = it.width }
            .pagerSwipe(
                pageWidthPx = pageWidthPx,
                pageCount = 4,
                currentTab = { currentTab },
                pagerOffset = pagerOffset,
                scope = scope,
                cancelPagerAnimation = { pagerJob?.cancel() },
                onSettle = { selectTab(it) },
            )
            .testTag("pageRoot"),
    ) {
        repeat(4) { i ->
            Box(
                Modifier.fillMaxSize().graphicsLayer {
                    translationX = i * pageWidthPx - pagerOffset.value
                },
            ) {
                Tx(text = "page-$i")
            }
        }
        Tx(text = "current=$currentTab")
    }
}
