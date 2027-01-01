package com.bxdownload.compose

import androidx.activity.ComponentActivity
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.bxdownload.engine.DownloadTask
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** 6.14.5：弹窗频道信息、关于页开关、网盘二次点击合上、任务活跃判定。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class NewFeatures2Test {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @After
    fun restoreSettings() {
        val ctx = rule.activity.applicationContext
        UiSettings.setLiquidGlass(ctx, true)
        UiSettings.setEdgeBlur(ctx, true)
    }

    /** 冷启动弹窗标注了「更新渠道：QQ频道」并附频道名与频道号。 */
    @Test
    fun disclaimerShowsQqChannelInfo() {
        rule.setContent { StartupDisclaimerDialog(onDismiss = {}, onNeverShow = {}) }
        rule.waitForIdle()
        rule.onNodeWithText("更新渠道：QQ频道「Pinellia」").assertExists()
        rule.onNodeWithText("频道号：pd83637046 · 点击进入频道").assertExists()
    }

    /** 关于页两个开关：默认开启；关掉后写入 SharedPreferences 并更新状态。 */
    @Test
    fun uiSettingsTogglesPersist() {
        val ctx = rule.activity.applicationContext
        UiSettings.ensureLoaded(ctx)
        assert(UiSettings.liquidGlass) { "液态玻璃默认应为开启" }
        assert(UiSettings.edgeBlur) { "渐进模糊默认应为开启" }

        UiSettings.setLiquidGlass(ctx, false)
        UiSettings.setEdgeBlur(ctx, false)
        assert(!UiSettings.liquidGlass)
        assert(!UiSettings.edgeBlur)
        val p = ctx.getSharedPreferences("bx_ui", android.content.Context.MODE_PRIVATE)
        assert(!p.getBoolean("liquid_glass", true)) { "液态玻璃开关没写进 SharedPreferences" }
        assert(!p.getBoolean("edge_blur", true)) { "渐进模糊开关没写进 SharedPreferences" }

        UiSettings.setLiquidGlass(ctx, true)
        UiSettings.setEdgeBlur(ctx, true)
        assert(UiSettings.liquidGlass)
        assert(UiSettings.edgeBlur)
    }

    /** 开关组件点击能来回切换。 */
    @Test
    fun switchTogglesOnClick() {
        val state = mutableStateOf(false)
        rule.setContent {
            BxSwitch(
                checked = state.value,
                onCheckedChange = { state.value = it },
                modifier = Modifier.testTag("sw"),
            )
        }
        rule.waitForIdle()
        rule.onNodeWithTag("sw").performClick()
        rule.waitForIdle()
        assert(state.value) { "点一下开关应变为开" }
        rule.onNodeWithTag("sw").performClick()
        rule.waitForIdle()
        assert(!state.value) { "再点一下开关应变为关" }
    }

    /** 网盘卡片：第一次点展开、再点同一个合上、点别的切过去。 */
    @Test
    fun cloudCardClickToggles() {
        assert(toggledActive(null, "xunlei") == "xunlei") { "第一次点应展开" }
        assert(toggledActive("xunlei", "xunlei") == null) { "第二次点同一个应合上" }
        assert(toggledActive("xunlei", "quark") == "quark") { "点别的网盘应切过去" }
    }

    /** 只有进行中 / 正在导出的任务才算「活跃」，已完成 / 暂停 / 出错不算。 */
    @Test
    fun taskIsLiveOnlyForRunning() {
        fun t(state: String, exporting: Boolean = false) = DownloadTask("https://example.com/t", java.io.File("/tmp"), 1).apply {
            this.state = state
            this.exporting = exporting
        }
        assert(taskIsLive(t(DownloadTask.DOWNLOADING)))
        assert(taskIsLive(t(DownloadTask.PROBING)))
        assert(taskIsLive(t(DownloadTask.WAITING)))
        assert(taskIsLive(t(DownloadTask.PAUSING)))
        assert(taskIsLive(t(DownloadTask.CANCELING)))
        assert(taskIsLive(t(DownloadTask.DONE, exporting = true))) { "导出中也应算活跃" }
        assert(!taskIsLive(t(DownloadTask.DONE)))
        assert(!taskIsLive(t(DownloadTask.PAUSED)))
        assert(!taskIsLive(t(DownloadTask.ERROR)))
        assert(!taskIsLive(t(DownloadTask.CANCELED)))
    }
}
