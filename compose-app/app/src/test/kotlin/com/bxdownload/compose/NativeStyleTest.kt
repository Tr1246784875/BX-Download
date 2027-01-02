package com.bxdownload.compose

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import com.bxdownload.compose.glassbar.GlassButton
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 关于页 → 设置二级页、原生安卓（Clean Material 3）风格预览卡切换、主题色与深浅模式、
 * 纯色按钮回退、流畅展开容器。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class NativeStyleTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    /** 关于页两张通用卡片的小字恢复原样；点「打赏作者」弹窗里也保留感谢小字。 */
    @Test
    fun aboutSupportPrivacySubtitlesAndDonateNoteRestored() {
        rule.setContent {
            BxTheme {
                AboutScreen(
                    scrollState = androidx.compose.foundation.lazy.rememberLazyListState(),
                    refreshKey = 0,
                    onOpenSettings = {},
                )
            }
        }
        rule.waitForIdle()
        rule.onNode(hasScrollAction()).performScrollToNode(hasText("Android 8.0+", substring = true))
        rule.waitForIdle()
        rule.onNodeWithText("Android 8.0+", substring = true).assertExists()
        rule.onNode(hasScrollAction()).performScrollToNode(hasText("不上传任何服务器", substring = true))
        rule.waitForIdle()
        rule.onNodeWithText("账号只保存在本机", substring = true).assertExists()

        rule.onNode(hasScrollAction()).performScrollToNode(hasText("打赏作者"))
        rule.waitForIdle()
        rule.onNodeWithText("打赏作者").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("如果感觉软件做的还不错，可以请作者喝杯奶茶，这是作者继续创作的动力，感谢您的喜欢")
            .assertExists()
    }

    /** 设置页底部「更新」卡片提供手动「检查更新」玻璃按钮。 */
    @Test
    fun settingsPageShowsManualCheckUpdateButton() {
        rule.setContent {
            val scope = rememberCoroutineScope()
            val controller = remember {
                UpdateController(rule.activity.applicationContext, scope, "6.20.17-compose")
            }
            BxTheme {
                SettingsScreen(onBack = {}, supported = true, updateController = controller)
            }
        }
        rule.waitForIdle()
        rule.onNode(hasScrollAction()).performScrollToNode(hasText("检查更新"))
        rule.waitForIdle()
        rule.onNodeWithText("检查更新").assertExists()
    }

    /** 设置二级页打开时，「检查更新」发现新版本的更新弹窗要直接显示在当前设置页之上（不再只出现在一级界面）。 */
    @Test
    fun updateDialogShowsDirectlyAboveSettingsPage() {
        val ctx = rule.activity.applicationContext
        freshSettings()
        val available = UpdateInfo(
            tagName = "v6.30.0",
            versionName = "6.30.0",
            notes = "修复问题\n优化体验",
            apkUrl = "https://example.com/app.apk",
            apkSize = 2L * 1024 * 1024,
            releaseUrl = "https://github.com/Tr1246784875/BX-Download/releases/tag/v6.30.0",
        )
        rule.setContent {
            val scope = rememberCoroutineScope()
            val controller = remember {
                UpdateController(ctx, scope, "6.20.18-compose").apply {
                    setStateForTest(UpdateUiState.Available(available))
                }
            }
            BxTheme {
                Box(modifier = Modifier.fillMaxSize()) {
                    SettingsScreen(onBack = {}, supported = true, updateController = controller)
                    // 与 MainActivity 一致：不再用 showSettings 隐藏更新弹窗
                    BxUpdateDialogHost(controller = controller, showDisclaimer = false)
                }
            }
        }
        rule.waitForIdle()
        rule.onNodeWithText("发现新版本 v6.30.0").assertExists()
        rule.onNodeWithText("立即更新").assertExists()
    }

    /** 冷启动提示弹窗仍优先：显示启动提示时不叠出更新弹窗。 */
    @Test
    fun updateDialogStillWaitsForDisclaimer() {
        val ctx = rule.activity.applicationContext
        freshSettings()
        val available = UpdateInfo(
            tagName = "v6.30.0",
            versionName = "6.30.0",
            notes = "",
            apkUrl = "https://example.com/app.apk",
            apkSize = 1024L,
            releaseUrl = "https://github.com/Tr1246784875/BX-Download/releases/tag/v6.30.0",
        )
        rule.setContent {
            val scope = rememberCoroutineScope()
            val controller = remember {
                UpdateController(ctx, scope, "6.20.18-compose").apply {
                    setStateForTest(UpdateUiState.Available(available))
                }
            }
            BxTheme { BxUpdateDialogHost(controller = controller, showDisclaimer = true) }
        }
        rule.waitForIdle()
        rule.onNodeWithText("发现新版本 v6.30.0").assertDoesNotExist()
    }

    @After
    fun restore() {
        val ctx = rule.activity.applicationContext
        UiSettings.setNativeStyle(ctx, false)
        UiSettings.setThemeMode(ctx, THEME_MODE_DARK)
        UiSettings.setNativeAccent(ctx, 0)
        UiSettings.setLiquidGlassNav(ctx, true)
        UiSettings.setLiquidGlassButton(ctx, true)
        UiSettings.setEdgeBlur(ctx, true)
    }

    private fun freshSettings() {
        val ctx = rule.activity.applicationContext
        UiSettings.ensureLoaded(ctx)
        UiSettings.setNativeStyle(ctx, false)
        UiSettings.setThemeMode(ctx, THEME_MODE_DARK)
        UiSettings.setNativeAccent(ctx, 0)
        UiSettings.setLiquidGlassNav(ctx, true)
        UiSettings.setLiquidGlassButton(ctx, true)
        UiSettings.setEdgeBlur(ctx, true)
    }

    private fun scrollToText(text: String) {
        rule.onNode(hasScrollAction()).performScrollToNode(hasText(text))
        rule.waitForIdle()
    }

    private fun scrollToTag(tag: String) {
        rule.onNode(hasScrollAction(), useUnmergedTree = true)
            .performScrollToNode(hasTestTag(tag))
        rule.waitForIdle()
    }

    /** 关于页的「设置」入口卡片：点击后回调打开设置二级页。 */
    @Test
    fun settingsEntryCardInvokesCallback() {
        var clicked = false
        rule.setContent {
            BxTheme { SettingsEntryCard(onClick = { clicked = true }) }
        }
        rule.waitForIdle()
        rule.onNodeWithText("设置").assertExists()
        // 本轮要求：关于页卡片去掉解释小字，只保留图标 + 标题 + 箭头
        rule.onNodeWithText("界面风格 · 液态玻璃 · 渐进模糊").assertDoesNotExist()
        rule.onNodeWithText("设置").performClick()
        rule.waitForIdle()
        assert(clicked) { "点关于页「设置」卡片应触发打开设置页回调" }
    }

    /** 设置页切换界面风格：点预览卡片（而非开关）即时切换整站风格，文案更新，液态玻璃/渐进模糊置灰且不可拨动。 */
    @Test
    fun nativeStyleCardTakesOverEffects() {
        freshSettings()
        rule.setContent { BxTheme { SettingsScreen(onBack = {}, supported = true) } }
        rule.waitForIdle()

        // 旧的开关形式已移除，改为两张带预览图的单选卡片
        rule.onNodeWithTag("switch_原生安卓风格", useUnmergedTree = true).assertDoesNotExist()
        rule.onNodeWithTag("style_glass").assertExists()
        rule.onNodeWithText("Miuix").assertExists()
        rule.onNodeWithText("Liquid Glass").assertDoesNotExist()
        rule.onNodeWithText("Clean Material 3").assertDoesNotExist()
        rule.onNodeWithTag("style_native").performClick()
        rule.waitForIdle()
        assert(UiSettings.nativeStyle) { "点「原生安卓」预览卡应切到原生风格" }

        scrollToText("液态玻璃")
        rule.onNodeWithText("原生安卓风格下由 Material 3 控件接管，不启用液态玻璃").assertDoesNotExist()
        rule.onNodeWithText("液态玻璃").performClick()
        rule.waitForIdle()
        scrollToText("液态玻璃导航栏")
        rule.onNodeWithText("原生安卓风格下不启用（底栏为 Material 3 悬浮胶囊）").assertDoesNotExist()
        rule.onNodeWithText("液态玻璃导航栏").performClick()
        scrollToText("液态玻璃按钮")
        rule.onNodeWithText("原生安卓风格下不启用（按钮为 Clean Material 3 样式）").assertDoesNotExist()
        rule.onNodeWithText("液态玻璃按钮").performClick()
        rule.waitForIdle()
        assert(UiSettings.liquidGlassNav) { "原生安卓风格下液态玻璃导航栏设置不应被拨动" }
        assert(UiSettings.liquidGlassButton) { "原生安卓风格下液态玻璃按钮设置不应被拨动" }

        scrollToText("渐进模糊")
        rule.onNodeWithText("原生安卓风格下不启用（顶栏为纯色 Material 3 顶栏）").assertDoesNotExist()
        rule.onNodeWithText("渐进模糊").performClick()
        rule.waitForIdle()
        assert(UiSettings.edgeBlur) { "原生安卓风格下渐进模糊设置不应被拨动" }

        // 再点回「液态玻璃」预览卡：回到默认液态玻璃风格
        scrollToTag("style_glass")
        rule.onNodeWithTag("style_glass").performClick()
        rule.waitForIdle()
        assert(!UiSettings.nativeStyle) { "点「液态玻璃」预览卡应回到默认液态玻璃风格" }
    }

    /** 深浅模式：浅色 / 深色 / 跟随系统 三个分段可点，切换后主题状态（含 420ms 颜色过渡）随之变化。 */
    @Test
    fun themeModeSegmentsSwitchAndAnimate() {
        freshSettings()
        rule.setContent { BxTheme { SettingsScreen(onBack = {}, supported = true) } }
        rule.waitForIdle()
        scrollToTag("theme_mode_card")
        rule.onNodeWithTag("mode_light").performClick()
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(600)
        rule.waitForIdle()
        assert(UiSettings.themeMode == THEME_MODE_LIGHT) { "点「浅色」应切到浅色模式" }
        assert(!BxThemeRuntime.isDark) { "浅色模式下主题应为明亮色板" }

        rule.onNodeWithTag("mode_dark").performClick()
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(600)
        rule.waitForIdle()
        assert(UiSettings.themeMode == THEME_MODE_DARK) { "点「深色」应切到深色模式" }
        assert(BxThemeRuntime.isDark) { "深色模式下主题应为暗色色板" }

        rule.onNodeWithTag("mode_system").performClick()
        rule.waitForIdle()
        assert(UiSettings.themeMode == THEME_MODE_SYSTEM) { "点「跟随系统」应切到跟随系统" }
        UiSettings.setThemeMode(rule.activity.applicationContext, THEME_MODE_DARK)
    }

    /** 深浅色渐变：目标模式立即明确，颜色在 420ms 内经过中间帧，最终必须停在对应色板。 */
    @Test
    fun themeModeColorBlendPassesThroughIntermediateFrames() {
        freshSettings()
        rule.setContent { BxTheme { SettingsScreen(onBack = {}, supported = true) } }
        rule.waitForIdle()
        scrollToTag("theme_mode_card")
        rule.mainClock.autoAdvance = false
        try {
            rule.onNodeWithTag("mode_light").performClick()
            rule.waitForIdle()
            val start = BxThemeRuntime.fraction
            rule.mainClock.advanceTimeBy(120)
            val middle = BxThemeRuntime.fraction
            assert(UiSettings.themeMode == THEME_MODE_LIGHT) { "点击后目标模式应立即是浅色" }
            assert(!BxThemeRuntime.isDark) { "目标图标模式应立即切到浅色" }
            assert(middle < start && middle > 0f) {
                "深→浅应有真实中间帧，start=$start middle=$middle"
            }
            rule.mainClock.advanceTimeBy(500)
            assert(BxThemeRuntime.fraction == 0f) { "浅色动画结束必须停在 0，实际 ${BxThemeRuntime.fraction}" }
            assert(!BxThemeRuntime.isDark)

            rule.onNodeWithTag("mode_dark").performClick()
            rule.waitForIdle()
            val darkStart = BxThemeRuntime.fraction
            rule.mainClock.advanceTimeBy(120)
            val darkMiddle = BxThemeRuntime.fraction
            assert(darkMiddle > darkStart && darkMiddle < 1f) {
                "浅→深应有真实中间帧，start=$darkStart middle=$darkMiddle"
            }
            rule.mainClock.advanceTimeBy(500)
            assert(BxThemeRuntime.fraction == 1f) { "深色动画结束必须停在 1，实际 ${BxThemeRuntime.fraction}" }
            assert(BxThemeRuntime.isDark)
        } finally {
            rule.mainClock.autoAdvance = true
        }
    }

    /** 跟随系统单独校验，避免浅色 / 深色 / 系统三者映射错位。 */
    @Test
    fun themeModeMappingMatchesSystem() {
        val ctx = rule.activity.applicationContext
        UiSettings.setThemeMode(ctx, THEME_MODE_LIGHT)
        assert(!effectiveDark(false) && !effectiveDark(true))
        UiSettings.setThemeMode(ctx, THEME_MODE_DARK)
        assert(effectiveDark(false) && effectiveDark(true))
        UiSettings.setThemeMode(ctx, THEME_MODE_SYSTEM)
        assert(!effectiveDark(false) && effectiveDark(true))
    }

    /** 主题色：仅原生安卓风格显示；点选预设色圈后当前配色主色变化，选中项持久化。 */
    @Test
    fun accentSelectorOnlyInNativeAndChangesPalette() {
        freshSettings()
        rule.setContent { BxTheme { SettingsScreen(onBack = {}, supported = true) } }
        rule.waitForIdle()
        // 默认液态玻璃风格下不显示原生主题色卡片
        rule.onNodeWithTag("accent_card").assertDoesNotExist()

        scrollToTag("style_native")
        rule.onNodeWithTag("style_native").performClick()
        rule.waitForIdle()
        scrollToTag("accent_card")
        rule.onNodeWithTag("accent_card").assertExists()
        rule.onNodeWithTag("accent_0").assertExists()
        val before = BxNativePalette.scheme.primary

        scrollToTag("accent_2")
        rule.onNodeWithTag("accent_2").performClick()
        rule.waitForIdle()
        assert(UiSettings.nativeAccent == 2) { "点第 2 个预设色圈应切到该主题色" }
        val after = BxNativePalette.scheme.primary
        assert(after != before) { "切换主题色后原生配色主色应变化（$before -> $after）" }
    }

    /** 原生安卓底栏：四个标签可点、切页回调正确、下载角标显示。 */
    @Test
    fun nativeNavBarSelectsTabAndShowsBadge() {
        var selected = -1
        rule.setContent {
            BxTheme {
                NativeNavBar(currentTab = 0, onSelectTab = { selected = it }, downloadBadge = { 5 })
            }
        }
        rule.waitForIdle()
        rule.onNodeWithText("链接").assertExists()
        rule.onNodeWithText("网盘").assertExists()
        rule.onNodeWithText("下载").assertExists()
        rule.onNodeWithText("关于").assertExists()
        rule.onNodeWithText("5", useUnmergedTree = true).assertExists()
        rule.onNodeWithText("下载").performClick()
        rule.waitForIdle()
        assert(selected == 2) { "点原生底栏「下载」应回调切到第 2 页，实际 $selected" }
    }

    /** 液态玻璃按钮关闭后回退纯色填充按钮、原生安卓风格下切 Material 3 色调按钮，两种状态都可点击。 */
    @Test
    fun glassButtonFallbackAndNativeModeRemainClickable() {
        val ctx = rule.activity.applicationContext
        freshSettings()
        UiSettings.setLiquidGlassButton(ctx, false)
        var clicks = 0
        rule.setContent {
            BxTheme {
                GlassButton(onClick = { clicks++ }) {
                    Tx(text = "测试按钮", color = BxColors.text, size = 14)
                }
            }
        }
        rule.waitForIdle()
        rule.onNodeWithText("测试按钮").performClick()
        rule.waitForIdle()
        assert(clicks == 1) { "关闭液态玻璃按钮后的纯色填充按钮应可点击" }

        UiSettings.setNativeStyle(ctx, true)
        rule.waitForIdle()
        rule.onNodeWithText("测试按钮").performClick()
        rule.waitForIdle()
        assert(clicks == 2) { "原生安卓风格下的 Material 按钮应可点击" }
    }

    /** 流畅展开容器：展开后子项出现，收起后子项不再参与组合。 */
    @Test
    fun smoothExpandShowsAndHidesContent() {
        val visible = mutableStateOf(false)
        rule.setContent {
            BxTheme {
                SmoothExpand(visible = visible.value) {
                    Tx(text = "展开后的子选项", color = BxColors.text, size = 14)
                }
            }
        }
        rule.waitForIdle()
        rule.onNodeWithText("展开后的子选项").assertDoesNotExist()
        visible.value = true
        rule.waitForIdle()
        rule.onNodeWithText("展开后的子选项").assertExists()
        visible.value = false
        rule.waitForIdle()
        rule.onNodeWithText("展开后的子选项").assertDoesNotExist()
    }
}
