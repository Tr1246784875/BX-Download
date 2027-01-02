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
        UiSettings.setLiquidGlassNav(ctx, true)
        UiSettings.setLiquidGlassButton(ctx, true)
        UiSettings.setEdgeBlur(ctx, true)
        UiSettings.setNativeStyle(ctx, false)
        UiSettings.setThemeMode(ctx, THEME_MODE_DARK)
        UiSettings.setNativeAccent(ctx, 0)
        UiSettings.setGlassButtonRefraction(ctx, UiSettings.DEFAULT_GLASS_BUTTON_REFRACTION)
        UiSettings.setGlassButtonBlur(ctx, UiSettings.DEFAULT_GLASS_BUTTON_BLUR)
        UiSettings.setGlassButtonStroke(ctx, UiSettings.DEFAULT_GLASS_BUTTON_STROKE)
    }

    /** 冷启动弹窗标注了「更新渠道：QQ频道」并附频道名与频道号。 */
    @Test
    fun disclaimerShowsQqChannelInfo() {
        rule.setContent { StartupDisclaimerDialog(onDismiss = {}, onNeverShow = {}) }
        rule.waitForIdle()
        rule.onNodeWithText("更新渠道：QQ频道「Pinellia」").assertExists()
        rule.onNodeWithText("频道号：pd83637046 · 点击进入频道").assertDoesNotExist()
    }

    /** 关于页界面效果开关：默认开启；关掉后写入 SharedPreferences 并更新状态（液态玻璃导航栏 / 液态玻璃按钮独立保存）。 */
    @Test
    fun uiSettingsTogglesPersist() {
        val ctx = rule.activity.applicationContext
        UiSettings.ensureLoaded(ctx)
        assert(UiSettings.liquidGlassNav) { "液态玻璃导航栏默认应为开启" }
        assert(UiSettings.liquidGlassButton) { "液态玻璃按钮默认应为开启" }
        assert(UiSettings.edgeBlur) { "渐进模糊默认应为开启" }
        assert(!UiSettings.nativeStyle) { "原生安卓风格默认应为关闭（保持液态玻璃风格）" }

        UiSettings.setNativeStyle(ctx, true)
        assert(UiSettings.nativeStyle) { "开启原生安卓风格后状态应即时切换" }
        assert(ctx.getSharedPreferences("bx_ui", android.content.Context.MODE_PRIVATE).getBoolean("native_style", false)) {
            "原生安卓风格开关没写进 SharedPreferences"
        }
        UiSettings.setNativeStyle(ctx, false)
        assert(!UiSettings.nativeStyle) { "关闭原生安卓风格后应回到默认风格" }

        assert(UiSettings.themeMode == THEME_MODE_DARK) { "深浅模式默认应为深色（保持旧版观感）" }
        UiSettings.setThemeMode(ctx, THEME_MODE_LIGHT)
        assert(UiSettings.themeMode == THEME_MODE_LIGHT) { "切换浅色模式后状态应即时生效" }
        assert(ctx.getSharedPreferences("bx_ui", android.content.Context.MODE_PRIVATE).getInt("theme_mode", -1) == THEME_MODE_LIGHT) {
            "深浅模式没写进 SharedPreferences"
        }
        UiSettings.setThemeMode(ctx, THEME_MODE_SYSTEM)
        assert(UiSettings.themeMode == THEME_MODE_SYSTEM)
        UiSettings.setThemeMode(ctx, THEME_MODE_DARK)

        assert(UiSettings.nativeAccent == 0) { "原生主题色默认应为 0（跟随系统壁纸动态取色）" }
        UiSettings.setNativeAccent(ctx, 3)
        assert(UiSettings.nativeAccent == 3) { "切换原生主题色后状态应即时生效" }
        assert(ctx.getSharedPreferences("bx_ui", android.content.Context.MODE_PRIVATE).getInt("native_accent", -1) == 3) {
            "原生主题色没写进 SharedPreferences"
        }
        UiSettings.setNativeAccent(ctx, 0)

        UiSettings.setLiquidGlassNav(ctx, false)
        UiSettings.setLiquidGlassButton(ctx, false)
        UiSettings.setEdgeBlur(ctx, false)
        assert(!UiSettings.liquidGlassNav)
        assert(!UiSettings.liquidGlassButton)
        assert(!UiSettings.edgeBlur)
        val p = ctx.getSharedPreferences("bx_ui", android.content.Context.MODE_PRIVATE)
        assert(!p.getBoolean("liquid_glass_nav", true)) { "液态玻璃导航栏开关没写进 SharedPreferences" }
        assert(!p.getBoolean("liquid_glass_button", true)) { "液态玻璃按钮开关没写进 SharedPreferences" }
        assert(!p.getBoolean("edge_blur", true)) { "渐进模糊开关没写进 SharedPreferences" }

        UiSettings.setLiquidGlassNav(ctx, true)
        UiSettings.setLiquidGlassButton(ctx, true)
        UiSettings.setEdgeBlur(ctx, true)
        assert(UiSettings.liquidGlassNav)
        assert(UiSettings.liquidGlassButton)
        assert(UiSettings.edgeBlur)
    }

    /** 设置里液态按钮折射度 / 模糊 / 描边滑条参数可持久化，默认值保持旧版观感并略减描边。 */
    @Test
    fun glassButtonTuningSlidersPersist() {
        val ctx = rule.activity.applicationContext
        UiSettings.resetLoadedForTest()
        UiSettings.ensureLoaded(ctx)
        assert(UiSettings.glassButtonRefraction == UiSettings.DEFAULT_GLASS_BUTTON_REFRACTION)
        assert(UiSettings.glassButtonBlur == UiSettings.DEFAULT_GLASS_BUTTON_BLUR)
        assert(UiSettings.glassButtonStroke == UiSettings.DEFAULT_GLASS_BUTTON_STROKE)
        assert(UiSettings.DEFAULT_GLASS_BUTTON_STROKE < 1f) { "默认描边应比旧版再弱一点" }

        UiSettings.setGlassButtonRefraction(ctx, 0.8f)
        UiSettings.setGlassButtonBlur(ctx, 0.6f)
        UiSettings.setGlassButtonStroke(ctx, 0.4f)
        assert(UiSettings.glassButtonRefraction == 0.8f)
        assert(UiSettings.glassButtonBlur == 0.6f)
        assert(UiSettings.glassButtonStroke == 0.4f)
        val p = ctx.getSharedPreferences("bx_ui", android.content.Context.MODE_PRIVATE)
        assert(p.getFloat("glass_button_refraction", -1f) == 0.8f) { "折射度没写进 SharedPreferences" }
        assert(p.getFloat("glass_button_blur", -1f) == 0.6f) { "模糊没写进 SharedPreferences" }
        assert(p.getFloat("glass_button_stroke", -1f) == 0.4f) { "描边没写进 SharedPreferences" }

        UiSettings.resetLoadedForTest()
        UiSettings.ensureLoaded(ctx)
        assert(UiSettings.glassButtonRefraction == 0.8f)
        assert(UiSettings.glassButtonBlur == 0.6f)
        assert(UiSettings.glassButtonStroke == 0.4f)
    }

    /** 旧版单一「液态玻璃」开关迁移：旧键为关时两个新子开关沿用关闭；没写过时默认开启。 */
    @Test
    fun legacyLiquidGlassSettingMigratesToTwoChildSwitches() {
        val ctx = rule.activity.applicationContext
        val p = ctx.getSharedPreferences("bx_ui", android.content.Context.MODE_PRIVATE)
        p.edit().clear().putBoolean("liquid_glass", false).commit()
        UiSettings.resetLoadedForTest()
        UiSettings.ensureLoaded(ctx)
        assert(!UiSettings.liquidGlassNav) { "旧版关闭液态玻璃时，液态玻璃导航栏应沿用关闭" }
        assert(!UiSettings.liquidGlassButton) { "旧版关闭液态玻璃时，液态玻璃按钮应沿用关闭" }

        // 新键各自写入后以新键为准：只开导航栏，按钮仍关
        UiSettings.setLiquidGlassNav(ctx, true)
        UiSettings.resetLoadedForTest()
        UiSettings.ensureLoaded(ctx)
        assert(UiSettings.liquidGlassNav) { "新键已写入时应以新键为准" }
        assert(!UiSettings.liquidGlassButton) { "按钮新键未写入时应沿用旧键（关闭）" }

        p.edit().clear().commit()
        UiSettings.resetLoadedForTest()
        UiSettings.ensureLoaded(ctx)
        assert(UiSettings.liquidGlassNav) { "没写过设置时默认开启" }
        assert(UiSettings.liquidGlassButton)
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
