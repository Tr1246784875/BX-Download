package com.bxdownload.compose

import android.content.Context
import android.os.Build
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * 当前机型是否支持模糊特效：
 * - 液态玻璃的 AGSL 着色器（COUI blur / lens）需要 Android 13（API 33）起的 RuntimeShader；
 * - 渐进模糊的空间渐变模糊（BlurRadiusSpec.verticalGradient）同样需要 RuntimeShader。
 * 低版本机型会自动降级（液态玻璃 → 纯色胶囊 / 普通按钮；渐进模糊 → 顶部透明度渐变淡出），关于页开关置灰并标注「当前机型不支持」。
 */
fun isBlurEffectsSupported(): Boolean = Build.VERSION.SDK_INT >= 33

/** 深浅色模式：跟随系统 / 浅色 / 深色（默认深色，保持旧版观感）。 */
const val THEME_MODE_SYSTEM = 0
const val THEME_MODE_LIGHT = 1
const val THEME_MODE_DARK = 2

/** 原生安卓风格可选的预设主题色（下标 0 = 默认跟随系统壁纸动态取色，其余见 [NativeAccentSeeds]）。 */
val NativeAccentSeeds: List<Long> = listOf(
    0L,                 // 默认（动态取色 / 基准蓝）
    0xFF4C8DF6L,        // 蓝
    0xFFF2A7B5L,        // 粉
    0xFFB7B1EEL,        // 淡紫
    0xFFE3C08CL,        // 沙金
    0xFF7CC7C4L,        // 青绿
)

/**
 * 界面效果开关（关于页「界面效果」）：
 * - liquidGlassNav：液态玻璃导航栏（底部悬浮胶囊的毛玻璃 + vibrancy + 透镜高光）；关闭后底栏用纯色胶囊，省电；
 * - liquidGlassButton：液态玻璃按钮（页面/弹窗按钮的玻璃折射、按压形变与高光）；关闭后按钮回退普通文字按钮；
 * - edgeBlur：列表顶部渐进模糊；关闭后列表不再挂模糊层，更流畅；
 * - nativeStyle：整站切换为原生安卓（Material You）风格（标准控件 + 系统动效，不挂模糊层）；关闭为默认液态玻璃风格。
 * 数值存在 SharedPreferences，下次冷启动继续生效。
 *
 * 旧版只有一个「液态玻璃」总开关（键名 liquid_glass）：升级后第一次读取时，如果新键还没写过，
 * 两个子开关都沿用旧键的值，保持用户之前的设置。
 */
object UiSettings {
    private const val PREF = "bx_ui"
    private const val KEY_LIQUID_GLASS_NAV = "liquid_glass_nav"
    private const val KEY_LIQUID_GLASS_BUTTON = "liquid_glass_button"
    private const val KEY_LIQUID_GLASS_LEGACY = "liquid_glass"
    private const val KEY_EDGE_BLUR = "edge_blur"
    private const val KEY_NATIVE_STYLE = "native_style"
    private const val KEY_THEME_MODE = "theme_mode"
    private const val KEY_NATIVE_ACCENT = "native_accent"
    private const val KEY_GLASS_BUTTON_REFRACTION = "glass_button_refraction"
    private const val KEY_GLASS_BUTTON_BLUR = "glass_button_blur"
    private const val KEY_GLASS_BUTTON_STROKE = "glass_button_stroke"

    /** 液态玻璃按钮可调参数默认值：折射 50%（12dp/24dp）、模糊 25%（2dp）、描边 85%（比旧版细弱一点）。 */
    const val DEFAULT_GLASS_BUTTON_REFRACTION = 0.50f
    const val DEFAULT_GLASS_BUTTON_BLUR = 0.25f
    const val DEFAULT_GLASS_BUTTON_STROKE = 0.85f

    var liquidGlassNav by mutableStateOf(true)
        private set
    var liquidGlassButton by mutableStateOf(true)
        private set
    var edgeBlur by mutableStateOf(true)
        private set
    var nativeStyle by mutableStateOf(false)
        private set

    /** 液态玻璃按钮折射度（0..1，默认 0.50 对应 12dp / 24dp 透镜）。 */
    var glassButtonRefraction by mutableStateOf(DEFAULT_GLASS_BUTTON_REFRACTION)
        private set

    /** 液态玻璃按钮模糊（0..1，默认 0.25 对应 2dp 模糊，最大 8dp）。 */
    var glassButtonBlur by mutableStateOf(DEFAULT_GLASS_BUTTON_BLUR)
        private set

    /** 液态玻璃按钮描边强度（0..1，1.0 为旧版 0.65dp / 0.30 alpha，默认 0.85 略减）。 */
    var glassButtonStroke by mutableStateOf(DEFAULT_GLASS_BUTTON_STROKE)
        private set

    /** 深浅色模式：THEME_MODE_SYSTEM / THEME_MODE_LIGHT / THEME_MODE_DARK */
    var themeMode by mutableStateOf(THEME_MODE_DARK)
        private set

    /** 原生安卓风格主题色下标（对应 [NativeAccentSeeds]，0 = 默认跟随壁纸） */
    var nativeAccent by mutableStateOf(0)
        private set
    private var loaded = false

    fun ensureLoaded(ctx: Context) {
        if (loaded) return
        val p = ctx.applicationContext.getSharedPreferences(PREF, Context.MODE_PRIVATE)
        // 旧版单一「液态玻璃」开关迁移：新键没写过时沿用旧键值，默认开启
        val legacy = p.getBoolean(KEY_LIQUID_GLASS_LEGACY, true)
        liquidGlassNav = p.getBoolean(KEY_LIQUID_GLASS_NAV, legacy)
        liquidGlassButton = p.getBoolean(KEY_LIQUID_GLASS_BUTTON, legacy)
        edgeBlur = p.getBoolean(KEY_EDGE_BLUR, true)
        nativeStyle = p.getBoolean(KEY_NATIVE_STYLE, false)
        themeMode = p.getInt(KEY_THEME_MODE, THEME_MODE_DARK).coerceIn(0, 2)
        nativeAccent = p.getInt(KEY_NATIVE_ACCENT, 0).coerceIn(0, NativeAccentSeeds.size - 1)
        glassButtonRefraction = p.getFloat(KEY_GLASS_BUTTON_REFRACTION, DEFAULT_GLASS_BUTTON_REFRACTION).coerceIn(0f, 1f)
        glassButtonBlur = p.getFloat(KEY_GLASS_BUTTON_BLUR, DEFAULT_GLASS_BUTTON_BLUR).coerceIn(0f, 1f)
        glassButtonStroke = p.getFloat(KEY_GLASS_BUTTON_STROKE, DEFAULT_GLASS_BUTTON_STROKE).coerceIn(0f, 1f)
        loaded = true
    }

    fun setLiquidGlassNav(ctx: Context, on: Boolean) {
        ensureLoaded(ctx)
        liquidGlassNav = on
        ctx.applicationContext.getSharedPreferences(PREF, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_LIQUID_GLASS_NAV, on).apply()
    }

    fun setLiquidGlassButton(ctx: Context, on: Boolean) {
        ensureLoaded(ctx)
        liquidGlassButton = on
        ctx.applicationContext.getSharedPreferences(PREF, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_LIQUID_GLASS_BUTTON, on).apply()
    }

    fun setEdgeBlur(ctx: Context, on: Boolean) {
        ensureLoaded(ctx)
        edgeBlur = on
        ctx.applicationContext.getSharedPreferences(PREF, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_EDGE_BLUR, on).apply()
    }

    /** 原生安卓风格开关：切换后整站控件 / 配色 / 动效即时切换，并刷新 Material You 动态取色。 */
    fun setNativeStyle(ctx: Context, on: Boolean) {
        ensureLoaded(ctx)
        nativeStyle = on
        ctx.applicationContext.getSharedPreferences(PREF, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_NATIVE_STYLE, on).apply()
        BxNativePalette.refresh(ctx)
    }

    /** 深浅色模式：浅色 / 深色 / 跟随系统，切换后整站颜色平滑过渡。 */
    fun setThemeMode(ctx: Context, mode: Int) {
        ensureLoaded(ctx)
        themeMode = mode.coerceIn(0, 2)
        ctx.applicationContext.getSharedPreferences(PREF, Context.MODE_PRIVATE)
            .edit().putInt(KEY_THEME_MODE, themeMode).apply()
    }

    /** 原生安卓风格主题色：切换后重新生成 Material 3 浅色 / 深色配色并平滑过渡。 */
    fun setNativeAccent(ctx: Context, index: Int) {
        ensureLoaded(ctx)
        nativeAccent = index.coerceIn(0, NativeAccentSeeds.size - 1)
        ctx.applicationContext.getSharedPreferences(PREF, Context.MODE_PRIVATE)
            .edit().putInt(KEY_NATIVE_ACCENT, nativeAccent).apply()
        BxNativePalette.refresh(ctx)
    }

    fun setGlassButtonRefraction(ctx: Context, value: Float) {
        ensureLoaded(ctx)
        glassButtonRefraction = value.coerceIn(0f, 1f)
        ctx.applicationContext.getSharedPreferences(PREF, Context.MODE_PRIVATE)
            .edit().putFloat(KEY_GLASS_BUTTON_REFRACTION, glassButtonRefraction).apply()
    }

    fun setGlassButtonBlur(ctx: Context, value: Float) {
        ensureLoaded(ctx)
        glassButtonBlur = value.coerceIn(0f, 1f)
        ctx.applicationContext.getSharedPreferences(PREF, Context.MODE_PRIVATE)
            .edit().putFloat(KEY_GLASS_BUTTON_BLUR, glassButtonBlur).apply()
    }

    fun setGlassButtonStroke(ctx: Context, value: Float) {
        ensureLoaded(ctx)
        glassButtonStroke = value.coerceIn(0f, 1f)
        ctx.applicationContext.getSharedPreferences(PREF, Context.MODE_PRIVATE)
            .edit().putFloat(KEY_GLASS_BUTTON_STROKE, glassButtonStroke).apply()
    }

    /** 仅测试用：清掉已加载标记，让下一次 ensureLoaded 重新从 SharedPreferences 读取。 */
    internal fun resetLoadedForTest() {
        loaded = false
    }
}

