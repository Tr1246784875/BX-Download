package com.bxdownload.compose

import android.os.Build
import androidx.activity.ComponentActivity
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.bxdownload.DownloadPaths
import com.bxdownload.engine.DownloadTask
import io.github.suqi8.coui.kmp.blur.layerBackdrop
import io.github.suqi8.coui.kmp.blur.rememberLayerBackdrop
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import top.yukonga.miuix.kmp.blur.layerBackdrop as miuixLayerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop as rememberMiuixLayerBackdrop
import top.yukonga.miuix.kmp.material.isRuntimeShaderSupported
import java.io.File

/** 复刻 BxApp 的真实界面结构（COUI layerBackdrop + 4 页平移 + 顶栏 + COUI 底栏），验证点击链路。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class FullUiClickTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private lateinit var task: DownloadTask

    @Before
    fun setUp() {
        val dir = DownloadPaths.dir(rule.activity)
        val f = File(dir, "full_ui_test.mp4")
        f.writeBytes(ByteArray(16))
        task = DownloadTask("https://example.com/full_ui_test.mp4", dir, 16)
        task.filename = "full_ui_test.mp4"
        task.state = DownloadTask.DONE
        task.total = 16
        task.ranged = true
        task.segments = arrayOf(DownloadTask.Segment(0, 15, 16))
        task.path = f
        TaskState.tasks.clear()
        TaskState.tasks.add(task)
    }

    @After
    fun tearDown() {
        TaskState.tasks.clear()
    }

    @Test
    fun fullUiClickOpen() {
        rule.setContent {
            val blurSupported = Build.VERSION.SDK_INT >= 33 && isRuntimeShaderSupported()
            val navBackdrop = rememberLayerBackdrop {
                drawRect(BxColors.bg)
                drawContent()
            }
            val dialogBackdrop = if (blurSupported) rememberMiuixLayerBackdrop() else null
            CompositionLocalProvider(LocalDialogBackdrop provides dialogBackdrop) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(BxColors.bg)
                        .then(if (dialogBackdrop != null) Modifier.miuixLayerBackdrop(dialogBackdrop) else Modifier),
                ) {
                    var pageWidthPx by remember { mutableIntStateOf(0) }
                    val pagerOffset = remember { Animatable(0f) }
                    LaunchedEffect(pageWidthPx) {
                        if (pageWidthPx > 0) pagerOffset.snapTo(2f * pageWidthPx)
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .clipToBounds()
                            .onSizeChanged { pageWidthPx = it.width }
                            .layerBackdrop(navBackdrop),
                    ) {
                        Box(
                            Modifier.fillMaxSize()
                                .graphicsLayer { translationX = -pagerOffset.value }
                                .background(BxColors.bg),
                        ) { Box(Modifier.fillMaxSize()) }
                        Box(
                            Modifier.fillMaxSize()
                                .graphicsLayer { translationX = pageWidthPx - pagerOffset.value }
                                .background(BxColors.bg),
                        ) { Box(Modifier.fillMaxSize()) }
                        Box(
                            Modifier.fillMaxSize()
                                .graphicsLayer { translationX = pageWidthPx * 2f - pagerOffset.value }
                                .background(BxColors.bg),
                        ) { DownloadScreen(rememberLazyListState()) }
                        Box(
                            Modifier.fillMaxSize()
                                .graphicsLayer { translationX = pageWidthPx * 3f - pagerOffset.value }
                                .background(BxColors.bg),
                        ) { Box(Modifier.fillMaxSize()) }
                    }
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .fillMaxWidth()
                            .statusBarsPadding()
                            .padding(start = 20.dp, top = 24.dp, end = 6.dp, bottom = 4.dp),
                    ) {
                        Row(Modifier.fillMaxWidth().height(52.dp)) {
                            Tx(text = "下载", color = BxColors.text, size = 34, bold = true)
                        }
                    }
                    LiquidGlassNavBar(
                        currentTab = 2,
                        onSelectTab = {},
                        backdrop = navBackdrop,
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = NavBottomMargin),
                    )
                }
            }
        }
        rule.waitForIdle()
        println("=== runtimeShaderSupported=${isRuntimeShaderSupported()}")
        rule.onNodeWithText("打开").assertIsDisplayed().performClick()
        rule.waitForIdle()
        val started = shadowOf(rule.activity).nextStartedActivity
        println("=== started intent (full ui): $started")
        assert(started != null) { "完整界面结构里点「打开」没有启动任何 Activity" }
    }

    @Test
    fun fullUiClickCard() {
        rule.setContent {
            Box(Modifier.fillMaxSize().background(BxColors.bg)) {
                DownloadScreen(rememberLazyListState())
            }
        }
        rule.waitForIdle()
        rule.onNodeWithText("full_ui_test.mp4").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("打开文件").assertIsDisplayed()
    }
}
