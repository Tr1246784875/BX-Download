package com.bxdownload.compose

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** 6.14.6：液态玻璃 / 渐进模糊按机型能力适配（Android 13 以下置灰并标注不支持）。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DeviceCapabilityTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @After
    fun restore() {
        val ctx = rule.activity.applicationContext
        UiSettings.setLiquidGlass(ctx, true)
        UiSettings.setEdgeBlur(ctx, true)
    }

    /** 判断标准：Android 13（API 33）起才有 RuntimeShader。测试运行在 API 34。 */
    @Test
    fun blurSupportedMatchesAndroid13() {
        assert(isBlurEffectsSupported()) { "Android 14 测试环境应支持模糊特效" }
    }

    /** 不支持的机型：副标题标注不支持，两个开关置灰且点击无效、不改设置。 */
    @Test
    fun unsupportedDeviceGraysOutSwitches() {
        val ctx = rule.activity.applicationContext
        UiSettings.ensureLoaded(ctx)
        UiSettings.setLiquidGlass(ctx, true)
        UiSettings.setEdgeBlur(ctx, true)
        rule.setContent { InterfaceEffectCard(supported = false) }
        rule.waitForIdle()
        rule.onNodeWithText("当前机型不支持（需 Android 13 及以上），已自动使用纯色胶囊").assertExists()
        rule.onNodeWithText("当前机型不支持（需 Android 13 及以上），已自动使用顶部渐变淡出").assertExists()
        rule.onNodeWithText("液态玻璃").performClick()
        rule.onNodeWithText("渐进模糊").performClick()
        rule.waitForIdle()
        assert(UiSettings.liquidGlass) { "不支持的机型上液态玻璃开关不应被拨动" }
        assert(UiSettings.edgeBlur) { "不支持的机型上渐进模糊开关不应被拨动" }
    }

    /** 支持的机型：副标题为功能说明，点击两个开关分别生效。 */
    @Test
    fun supportedDeviceTogglesBothSwitches() {
        val ctx = rule.activity.applicationContext
        UiSettings.ensureLoaded(ctx)
        UiSettings.setLiquidGlass(ctx, true)
        UiSettings.setEdgeBlur(ctx, true)
        rule.setContent { InterfaceEffectCard(supported = true) }
        rule.waitForIdle()
        rule.onNodeWithText("底部导航的毛玻璃、透镜高光与回弹动效；关闭后变成纯色胶囊，更省电").assertExists()
        rule.onNodeWithText("液态玻璃").performClick()
        rule.waitForIdle()
        assert(!UiSettings.liquidGlass) { "支持机型上点击应关闭液态玻璃" }
        assert(UiSettings.edgeBlur)
        rule.onNodeWithText("渐进模糊").performClick()
        rule.waitForIdle()
        assert(!UiSettings.edgeBlur) { "支持机型上点击应关闭渐进模糊" }
    }
}
