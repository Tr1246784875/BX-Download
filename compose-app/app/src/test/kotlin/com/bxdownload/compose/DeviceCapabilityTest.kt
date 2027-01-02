package com.bxdownload.compose

import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 6.14.6：液态玻璃 / 渐进模糊按机型能力适配（Android 13 以下置灰并标注不支持）；
 * 6.17.0：效果开关移入关于页 → 设置二级页，「液态玻璃」与「渐进模糊」拆成两张独立卡片。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DeviceCapabilityTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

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

    private fun showSettings(supported: Boolean) {
        val ctx = rule.activity.applicationContext
        UiSettings.ensureLoaded(ctx)
        UiSettings.setNativeStyle(ctx, false)
        UiSettings.setThemeMode(ctx, THEME_MODE_DARK)
        UiSettings.setNativeAccent(ctx, 0)
        UiSettings.setLiquidGlassNav(ctx, true)
        UiSettings.setLiquidGlassButton(ctx, true)
        UiSettings.setEdgeBlur(ctx, true)
        rule.setContent { BxTheme { SettingsScreen(onBack = {}, supported = supported) } }
        rule.waitForIdle()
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

    private fun toggleLiquidGlassCard() {
        scrollToText("液态玻璃")
        rule.onNodeWithText("液态玻璃").performClick()
        rule.waitForIdle()
    }

    /** 判断标准：Android 13（API 33）起才有 RuntimeShader。测试运行在 API 34。 */
    @Test
    fun blurSupportedMatchesAndroid13() {
        assert(isBlurEffectsSupported()) { "Android 14 测试环境应支持模糊特效" }
    }

    /** 设置页里「液态玻璃」与「渐进模糊」是两张独立卡片；点「液态玻璃」展开 / 收起两个子选项。 */
    @Test
    fun tapLiquidGlassRowExpandsAndCollapsesChildOptions() {
        showSettings(supported = true)
        rule.onNodeWithTag("liquid_glass_card").assertExists()
        scrollToText("渐进模糊")
        rule.onNodeWithTag("edge_blur_card").assertExists()
        // 渐进模糊不在液态玻璃卡内，收起液态玻璃后依然独立存在
        scrollToTag("liquid_glass_toggle")
        rule.onNodeWithText("液态玻璃导航栏").assertDoesNotExist()
        rule.onNodeWithText("液态玻璃按钮").assertDoesNotExist()
        rule.onNodeWithTag("liquid_glass_toggle").performClick()
        rule.waitForIdle()
        scrollToText("液态玻璃导航栏")
        rule.onNodeWithText("液态玻璃导航栏").assertExists()
        scrollToText("液态玻璃按钮")
        rule.onNodeWithText("液态玻璃按钮").assertExists()
        // 父项只是展开/收起，不直接改任何开关
        assert(UiSettings.liquidGlassNav) { "点液态玻璃展开不应改导航栏开关" }
        assert(UiSettings.liquidGlassButton) { "点液态玻璃展开不应改按钮开关" }
        toggleLiquidGlassCard()
        rule.onNodeWithText("液态玻璃导航栏").assertDoesNotExist()
        rule.onNodeWithText("液态玻璃按钮").assertDoesNotExist()
    }

    /** 展开「液态玻璃」卡片后提供折射度 / 模糊 / 描边三个可调滑条。 */
    @Test
    fun expandedLiquidGlassCardShowsButtonTuningSliders() {
        showSettings(supported = true)
        toggleLiquidGlassCard()
        scrollToText("折射度")
        rule.onNodeWithTag("glass_refraction_slider").assertExists()
        scrollToText("模糊")
        rule.onNodeWithTag("glass_blur_slider").assertExists()
        scrollToText("描边")
        rule.onNodeWithTag("glass_stroke_slider").assertExists()
    }

    /** 不支持的机型：效果设置整块折叠隐藏（不渲染置灰的开关 / 卡片），也不会改动任何设置。 */
    @Test
    fun unsupportedDeviceCollapsesEffectSettings() {
        showSettings(supported = false)
        rule.onNodeWithTag("liquid_glass_card").assertDoesNotExist()
        rule.onNodeWithTag("edge_blur_card").assertDoesNotExist()
        rule.onNodeWithText("液态玻璃").assertDoesNotExist()
        rule.onNodeWithText("渐进模糊").assertDoesNotExist()
        rule.onNodeWithText("效果").assertDoesNotExist()
        assert(UiSettings.liquidGlassNav) { "不支持的机型上液态玻璃导航栏开关不应被拨动" }
        assert(UiSettings.liquidGlassButton) { "不支持的机型上液态玻璃按钮开关不应被拨动" }
        assert(UiSettings.edgeBlur) { "不支持的机型上渐进模糊开关不应被拨动" }
    }

    /** 关闭「液态玻璃按钮」后，依赖它的三条调节滑条直接折叠收起；重新开启后恢复。 */
    @Test
    fun turningOffLiquidGlassButtonCollapsesTuningSliders() {
        showSettings(supported = true)
        toggleLiquidGlassCard()
        scrollToText("折射度")
        rule.onNodeWithTag("glass_refraction_slider").assertExists()
        rule.onNodeWithTag("glass_blur_slider").assertExists()
        rule.onNodeWithTag("glass_stroke_slider").assertExists()

        scrollToText("液态玻璃按钮")
        rule.onNodeWithText("液态玻璃按钮").performClick()
        rule.waitForIdle()
        assert(!UiSettings.liquidGlassButton) { "点击应关闭液态玻璃按钮" }
        rule.onNodeWithTag("glass_refraction_slider").assertDoesNotExist()
        rule.onNodeWithTag("glass_blur_slider").assertDoesNotExist()
        rule.onNodeWithTag("glass_stroke_slider").assertDoesNotExist()
        rule.onNodeWithText("折射度").assertDoesNotExist()
        rule.onNodeWithText("模糊").assertDoesNotExist()
        rule.onNodeWithText("描边").assertDoesNotExist()

        scrollToText("液态玻璃按钮")
        rule.onNodeWithText("液态玻璃按钮").performClick()
        rule.waitForIdle()
        assert(UiSettings.liquidGlassButton) { "再次点击应重新开启液态玻璃按钮" }
        scrollToText("折射度")
        rule.onNodeWithTag("glass_refraction_slider").assertExists()
        rule.onNodeWithTag("glass_blur_slider").assertExists()
        rule.onNodeWithTag("glass_stroke_slider").assertExists()
    }

    /** 支持的机型：展开后两个子开关与渐进模糊分别独立生效。 */
    @Test
    fun supportedDeviceTogglesBothSwitches() {
        showSettings(supported = true)
        toggleLiquidGlassCard()
        scrollToText("液态玻璃导航栏")
        rule.onNodeWithText("底部悬浮胶囊的毛玻璃、透镜高光与回弹动效；关闭后变成纯色胶囊，更省电").assertDoesNotExist()
        scrollToText("液态玻璃按钮")
        rule.onNodeWithText("页面与弹窗里按钮的细描边高光与按压回弹；关闭后回退最初的纯色填充按钮").assertDoesNotExist()

        rule.onNodeWithText("液态玻璃导航栏").performClick()
        rule.waitForIdle()
        assert(!UiSettings.liquidGlassNav) { "支持机型上点击应关闭液态玻璃导航栏" }
        assert(UiSettings.liquidGlassButton) { "关闭导航栏不应影响液态玻璃按钮" }
        assert(UiSettings.edgeBlur)

        rule.onNodeWithText("液态玻璃按钮").performClick()
        rule.waitForIdle()
        assert(!UiSettings.liquidGlassButton) { "支持机型上点击应关闭液态玻璃按钮" }
        assert(!UiSettings.liquidGlassNav)

        scrollToText("渐进模糊")
        rule.onNodeWithText("渐进模糊").performClick()
        rule.waitForIdle()
        assert(!UiSettings.edgeBlur) { "支持机型上点击应关闭渐进模糊" }
    }

    /** 直接点开关本体（而非左侧文字）：外层整行可点 + 开关自身手势只能切换一次，不能互相抵消。 */
    @Test
    fun clickingSwitchItselfTogglesOnce() {
        showSettings(supported = true)
        toggleLiquidGlassCard()

        val navSwitch = rule.onNodeWithTag("switch_液态玻璃导航栏", useUnmergedTree = true)
        scrollToText("液态玻璃导航栏")
        navSwitch.assertExists()
        navSwitch.performClick()
        rule.waitForIdle()
        assert(!UiSettings.liquidGlassNav) { "点液态玻璃导航栏开关本体应只切换一次（关闭）" }
        assert(UiSettings.liquidGlassButton)
        assert(UiSettings.edgeBlur)

        scrollToText("液态玻璃按钮")
        rule.onNodeWithTag("switch_液态玻璃按钮", useUnmergedTree = true).performClick()
        rule.waitForIdle()
        assert(!UiSettings.liquidGlassButton) { "点液态玻璃按钮开关本体应只切换一次（关闭）" }
        assert(UiSettings.edgeBlur)

        scrollToText("渐进模糊")
        val blurSwitch = rule.onNodeWithTag("switch_渐进模糊", useUnmergedTree = true)
        blurSwitch.performClick()
        rule.waitForIdle()
        assert(!UiSettings.edgeBlur) { "点渐进模糊开关本体应只切换一次（关闭）" }
        blurSwitch.performClick()
        rule.waitForIdle()
        assert(UiSettings.edgeBlur) { "再次点击应重新开启渐进模糊" }
    }

    /** 左右拖动开关：松手按最近一侧吸附并切换状态（官方 LiquidToggle 的跟手拖动）。 */
    @Test
    fun draggingSwitchTogglesState() {
        showSettings(supported = true)
        toggleLiquidGlassCard()
        scrollToText("液态玻璃导航栏")
        val switch = rule.onNodeWithTag("switch_液态玻璃导航栏", useUnmergedTree = true)
        switch.performTouchInput { swipeLeft() }
        rule.waitForIdle()
        assert(!UiSettings.liquidGlassNav) { "向左拖动液态玻璃导航栏开关应关闭" }
        switch.performTouchInput { swipeRight() }
        rule.waitForIdle()
        assert(UiSettings.liquidGlassNav) { "向右拖动液态玻璃导航栏开关应重新开启" }
    }

    /** 开关仍是语义上的 Switch 角色（无障碍 / 测试可见），且原生安卓风格下前进设置页可切换。 */
    @Test
    fun switchesExposeSwitchRole() {
        showSettings(supported = true)
        val switches = rule.onAllNodes(
            SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Switch),
            useUnmergedTree = true,
        )
        assert(switches.fetchSemanticsNodes().isNotEmpty()) { "设置页应至少暴露一个 Switch 角色节点" }
    }
}
