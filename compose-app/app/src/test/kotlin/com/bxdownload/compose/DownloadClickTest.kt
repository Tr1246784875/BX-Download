package com.bxdownload.compose

import android.content.Intent
import androidx.activity.ComponentActivity
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.bxdownload.DownloadPaths
import com.bxdownload.engine.DownloadTask
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DownloadClickTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private lateinit var task: DownloadTask

    @Before
    fun setUp() {
        val dir = DownloadPaths.dir(rule.activity)
        val f = File(dir, "open_click_test.mp4")
        f.writeBytes(ByteArray(16))
        task = DownloadTask("https://example.com/open_click_test.mp4", dir, 16)
        task.filename = "open_click_test.mp4"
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
    fun clickOpenButtonShowsChooserForVideo() {
        rule.setContent { DownloadScreen(rememberLazyListState()) }
        rule.waitForIdle()
        rule.onNodeWithText("打开").assertIsDisplayed().performClick()
        rule.waitForIdle()
        val started = shadowOf(rule.activity).nextStartedActivity
        println("=== started intent: $started")
        assert(started != null) { "点「打开」没有启动任何 Activity" }
        assert(started!!.action == Intent.ACTION_CHOOSER) { "视频应弹出「选择应用打开」选择器，实际是 $started" }
        @Suppress("DEPRECATION")
        val target = started.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
        assert(target != null) { "选择器里没有带要打开的 intent" }
        assert(target!!.action == Intent.ACTION_VIEW)
        assert(target.type == "video/mp4") { "type=${target.type}" }
        assert(target.dataString!!.startsWith("content://com.bxdownload.compose.files/")) { "data=${target.dataString}" }
        assert((target.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION) != 0) { "目标 intent 缺读权限 flag" }
        assert((started.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION) != 0) { "选择器 intent 缺读权限 flag" }
        assert(target.clipData != null && started.clipData != null) { "缺 ClipData 授权" }
    }

    private fun makeDoneTask(name: String): DownloadTask {
        val dir = DownloadPaths.dir(rule.activity)
        val f = File(dir, name)
        f.writeBytes(ByteArray(16))
        val t = DownloadTask("https://example.com/$name", dir, 16)
        t.filename = name
        t.state = DownloadTask.DONE
        t.total = 16
        t.ranged = true
        t.segments = arrayOf(DownloadTask.Segment(0, 15, 16))
        t.path = f
        return t
    }

    /** APK（已允许安装未知应用）：点「打开」直接拉起系统安装器。 */
    @Test
    fun clickOpenApkStartsInstaller() {
        shadowOf(rule.activity.packageManager).setCanRequestPackageInstalls(true)
        TaskState.tasks.clear()
        TaskState.tasks.add(makeDoneTask("app_test.apk"))
        rule.setContent { DownloadScreen(rememberLazyListState()) }
        rule.waitForIdle()
        rule.onNodeWithText("打开").assertIsDisplayed().performClick()
        rule.waitForIdle()
        val started = shadowOf(rule.activity).nextStartedActivity
        println("=== apk started intent: $started")
        assert(started != null) { "点 APK 的「打开」没有启动安装器" }
        assert(started!!.action == Intent.ACTION_VIEW) { "APK 不应走选择器，实际是 $started" }
        assert(started.type == "application/vnd.android.package-archive") { "type=${started.type}" }
        assert(started.dataString!!.startsWith("content://com.bxdownload.compose.files/")) { "data=${started.dataString}" }
        assert((started.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION) != 0)
        assert(started.clipData != null)
    }

    /** APK 但没给「安装未知应用」权限：先跳到授权页。 */
    @Test
    fun clickOpenApkWithoutPermissionOpensSettings() {
        shadowOf(rule.activity.packageManager).setCanRequestPackageInstalls(false)
        TaskState.tasks.clear()
        TaskState.tasks.add(makeDoneTask("app_test2.apk"))
        rule.setContent { DownloadScreen(rememberLazyListState()) }
        rule.waitForIdle()
        rule.onNodeWithText("打开").assertIsDisplayed().performClick()
        rule.waitForIdle()
        val started = shadowOf(rule.activity).nextStartedActivity
        println("=== apk no-permission intent: $started")
        assert(started != null) { "没权限时应该跳到授权页" }
        assert(started!!.action == android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES) { "action=${started.action}" }
        assert(started.dataString == "package:com.bxdownload.compose") { "data=${started.dataString}" }
    }

    @Test
    fun clickCardShowsDetailsDialog() {
        rule.setContent { DownloadScreen(rememberLazyListState()) }
        rule.waitForIdle()
        rule.onNodeWithText("open_click_test.mp4").performClick()
        rule.waitForIdle()
        // 已完成任务的详情弹窗：有「打开文件」和「关闭」两个按钮
        rule.onNodeWithText("打开文件").assertIsDisplayed()
        rule.onNodeWithText("关闭").assertIsDisplayed()
    }

    /** 任务在页面组合之后才加入（走 EnterItem 进场动画分支），再点「打开」。 */
    @Test
    fun clickOpenButtonAfterTaskAddedLater() {
        TaskState.tasks.clear()
        rule.setContent { DownloadScreen(rememberLazyListState()) }
        rule.waitForIdle()
        rule.runOnIdle { TaskState.tasks.add(task) }
        rule.waitForIdle()
        rule.onNodeWithText("打开").assertIsDisplayed().performClick()
        rule.waitForIdle()
        val started = shadowOf(rule.activity).nextStartedActivity
        println("=== started intent (added later): $started")
        assert(started != null) { "任务后加入（EnterItem 动画分支）后点「打开」没有启动任何 Activity" }
    }

    /** 卡片 → 任务详情弹窗 → 点「打开文件」也能拉起打开。 */
    @Test
    fun detailsDialogOpenFileButtonLaunchesIntent() {
        rule.setContent { DownloadScreen(rememberLazyListState()) }
        rule.waitForIdle()
        rule.onNodeWithText("open_click_test.mp4").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("打开文件").assertIsDisplayed().performClick()
        // 弹窗退场动画有 220ms 延迟，等它走完
        rule.mainClock.advanceTimeBy(600)
        rule.waitForIdle()
        val started = shadowOf(rule.activity).nextStartedActivity
        println("=== started intent (details dialog): $started")
        assert(started != null) { "任务详情弹窗里点「打开文件」没有启动任何 Activity" }
    }

    /** 接收方通过 content:// 地址真能读到文件内容。 */
    @Test
    fun providerServesFileContent() {
        val ctx = rule.activity.applicationContext
        val uri = android.net.Uri.parse("content://com.bxdownload.compose.files/" + android.net.Uri.encode("open_click_test.mp4"))
        val bytes = ctx.contentResolver.openInputStream(uri)!!.use { it.readBytes() }
        assert(bytes.size == 16) { "provider 读出来的内容长度是 ${bytes.size}" }
    }

    /** 中文文件名 + 空格 + 括号，provider 也能正常读出内容。 */
    @Test
    fun providerServesChineseFileName() {
        val ctx = rule.activity.applicationContext
        val dir = DownloadPaths.dir(ctx)
        val f = File(dir, "测试 视频 (1).mp4")
        f.writeBytes(ByteArray(32))
        val uri = android.net.Uri.parse("content://com.bxdownload.compose.files/" + android.net.Uri.encode(f.name))
        val bytes = ctx.contentResolver.openInputStream(uri)!!.use { it.readBytes() }
        assert(bytes.size == 32) { "中文文件名：provider 读出来的内容长度是 ${bytes.size}" }
        val t = ctx.contentResolver.getType(uri)
        assert(t == "video/mp4") { "中文文件名：getType 返回 $t" }
        f.delete()
    }

    /** 复刻 MainActivity 的页面结构：4 个全屏页面并排、graphicsLayer translationX 平移，下载页在 index 2。 */
    @Test
    fun clickOpenButtonInsideTranslatedPages() {
        rule.setContent {
            var pageWidthPx by remember { mutableIntStateOf(0) }
            val pagerOffset = remember { Animatable(0f) }
            LaunchedEffect(pageWidthPx) {
                if (pageWidthPx > 0) pagerOffset.snapTo(2f * pageWidthPx)
            }
            Box(
                Modifier
                    .fillMaxSize()
                    .clipToBounds()
                    .onSizeChanged { pageWidthPx = it.width },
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
        }
        rule.waitForIdle()
        rule.onNodeWithText("打开").assertIsDisplayed().performClick()
        rule.waitForIdle()
        val started = shadowOf(rule.activity).nextStartedActivity
        println("=== started intent (translated pages): $started")
        assert(started != null) { "在平移页面里点「打开」没有启动任何 Activity" }
    }
}
