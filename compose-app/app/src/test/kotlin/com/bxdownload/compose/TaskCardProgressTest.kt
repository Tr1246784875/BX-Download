package com.bxdownload.compose

import androidx.activity.ComponentActivity
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import com.bxdownload.DownloadPaths
import com.bxdownload.engine.DownloadTask
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 6.14.8 回归测试：下载页任务卡片要跟着轮询刷新状态与进度。
 * 之前 TaskCard 里 `val rev by remember { derivedStateOf { ... } }` 只声明不读取，
 * Kotlin 不会调用委托的 getValue，TaskState.rev 根本没被订阅 → 卡片永远停在首次显示的「解析中…」。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TaskCardProgressTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @After
    fun tearDown() {
        TaskState.tasks.clear()
        TaskState.rev = 0
    }

    @Test
    fun taskCardRefreshesStateAndProgressOnPolling() {
        val dir = DownloadPaths.dir(rule.activity)
        val t = DownloadTask("https://example.com/douyin_demo.mp4", dir, 16)
        t.state = DownloadTask.PROBING
        TaskState.tasks.clear()
        TaskState.tasks.add(t)

        rule.setContent { DownloadScreen(rememberLazyListState()) }
        rule.waitForIdle()
        assert(rule.onAllNodesWithText("解析中…").fetchSemanticsNodes().isNotEmpty()) {
            "初始探测阶段应显示「解析中…」"
        }

        // 模拟一次轮询：探测完成进入下载中，进度 50%，rev 自增（BxBridge.refreshTasks 的做法）
        t.filename = "douyin_demo.mp4"
        t.state = DownloadTask.DOWNLOADING
        t.total = 1000
        t.ranged = true
        t.segments = arrayOf(DownloadTask.Segment(0, 999, 500))
        TaskState.rev++

        rule.waitForIdle()
        rule.onNodeWithText("下载中").assertExists()
        rule.onNodeWithText("douyin_demo.mp4").assertExists()
        rule.onNodeWithText("50%", substring = true).assertExists()

        // 再模拟完成：rev 再自增，卡片应切到「已完成」
        t.segments[0].pos = 1000
        t.state = DownloadTask.DONE
        TaskState.rev++
        rule.waitForIdle()
        rule.onNodeWithText("✓ 已完成").assertExists()
    }

    /** 暂停的任务点「继续」后（状态变回解析中并 rev++）也要能刷新，不能停在「已暂停」。 */
    @Test
    fun pausedTaskRefreshesWhenResumed() {
        val dir = DownloadPaths.dir(rule.activity)
        val t = DownloadTask("https://example.com/paused_demo.mp4", dir, 16)
        t.filename = "paused_demo.mp4"
        t.state = DownloadTask.PAUSED
        t.total = 1000
        t.ranged = true
        t.segments = arrayOf(DownloadTask.Segment(0, 999, 400))
        TaskState.tasks.clear()
        TaskState.tasks.add(t)

        rule.setContent { DownloadScreen(rememberLazyListState()) }
        rule.waitForIdle()
        rule.onNodeWithText("已暂停").assertExists()

        // 模拟点「继续」：DownloadTask.start() 把状态置为 PROBING，同时 onActionClick 里 TaskState.rev++
        t.state = DownloadTask.PROBING
        TaskState.rev++
        rule.waitForIdle()
        assert(rule.onAllNodesWithText("解析中…").fetchSemanticsNodes().isNotEmpty()) {
            "点继续后卡片应立刻切到「解析中…」"
        }
    }
}
