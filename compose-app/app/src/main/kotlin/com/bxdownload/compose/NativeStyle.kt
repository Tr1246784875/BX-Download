package com.bxdownload.compose

import android.app.Activity
import android.content.Context
import android.content.res.Configuration
import android.os.Build
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import kotlin.math.abs

/** Material 3 强调减速曲线（进入 / 展开）。 */
internal val M3EmphasizedDecelerate = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1.0f)

/** Material 3 强调加速曲线（退出 / 收起）。 */
internal val M3EmphasizedAccelerate = CubicBezierEasing(0.3f, 0.0f, 0.8f, 0.15f)

/** Material 3 标准曲线。 */
internal val M3StandardEasing = CubicBezierEasing(0.2f, 0.0f, 0.0f, 1.0f)

/** 主题深浅过渡时长（毫秒）：浅色 ↔ 深色切换时整站颜色平滑渐变。 */
internal const val THEME_BLEND_MS = 420

/** Material 3 基准深色蓝色调（Android 12 以下 / 未选自定义主题色时使用；Android 12+ 默认跟随壁纸动态取色）。 */
private val BaselineNativeDark = darkColorScheme(
    primary = Color(0xFFA8C7FA),
    onPrimary = Color(0xFF062E6F),
    primaryContainer = Color(0xFF0842A0),
    onPrimaryContainer = Color(0xFFD3E3FD),
    secondary = Color(0xFFBBC7DB),
    onSecondary = Color(0xFF253140),
    secondaryContainer = Color(0xFF3B4858),
    onSecondaryContainer = Color(0xFFD7E3F7),
    tertiary = Color(0xFFD9BEE2),
    onTertiary = Color(0xFF3C2945),
    tertiaryContainer = Color(0xFF533F5C),
    onTertiaryContainer = Color(0xFFF5D9FD),
    error = Color(0xFFF2B8B5),
    onError = Color(0xFF601410),
    errorContainer = Color(0xFF8C1D18),
    onErrorContainer = Color(0xFFF9DEDC),
    background = Color(0xFF131318),
    onBackground = Color(0xFFE4E1E9),
    surface = Color(0xFF131318),
    onSurface = Color(0xFFE4E1E9),
    surfaceVariant = Color(0xFF43474E),
    onSurfaceVariant = Color(0xFFC3C6CF),
    outline = Color(0xFF8D9199),
    outlineVariant = Color(0xFF43474E),
    scrim = Color(0xFF000000),
    inverseSurface = Color(0xFFE4E1E9),
    inverseOnSurface = Color(0xFF303036),
    inversePrimary = Color(0xFF2B5EAD),
    surfaceDim = Color(0xFF131318),
    surfaceBright = Color(0xFF39393F),
    surfaceContainerLowest = Color(0xFF0E0E13),
    surfaceContainerLow = Color(0xFF1B1B21),
    surfaceContainer = Color(0xFF1F1F25),
    surfaceContainerHigh = Color(0xFF2A2930),
    surfaceContainerHighest = Color(0xFF35343B),
)

/** Material 3 基准浅色蓝色调（Android 12 以下 / 未选自定义主题色时使用）。 */
private val BaselineNativeLight = lightColorScheme(
    primary = Color(0xFF0B57D0),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFD3E3FD),
    onPrimaryContainer = Color(0xFF041E49),
    secondary = Color(0xFF565E71),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFDAE2F9),
    onSecondaryContainer = Color(0xFF131C2B),
    tertiary = Color(0xFF6B5778),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFF2DAFF),
    onTertiaryContainer = Color(0xFF251431),
    error = Color(0xFFB3261E),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFF9DEDC),
    onErrorContainer = Color(0xFF410E0B),
    background = Color(0xFFF9F9FF),
    onBackground = Color(0xFF191C20),
    surface = Color(0xFFF9F9FF),
    onSurface = Color(0xFF191C20),
    surfaceVariant = Color(0xFFDFE2EB),
    onSurfaceVariant = Color(0xFF43474E),
    outline = Color(0xFF73777F),
    outlineVariant = Color(0xFFC3C6CF),
    scrim = Color(0xFF000000),
    inverseSurface = Color(0xFF2E3036),
    inverseOnSurface = Color(0xFFF0F0F7),
    inversePrimary = Color(0xFFA8C7FA),
    surfaceDim = Color(0xFFD9D9E0),
    surfaceBright = Color(0xFFF9F9FF),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF3F3FA),
    surfaceContainer = Color(0xFFEDEDF4),
    surfaceContainerHigh = Color(0xFFE7E8EE),
    surfaceContainerHighest = Color(0xFFE2E2E9),
)

/** 用 HSL 构造颜色（h: 0..360, s: 0..1, l: 0..1）。 */
private fun hsl(h: Float, s: Float, l: Float): Color {
    val hue = ((h % 360f) + 360f) % 360f
    val sat = s.coerceIn(0f, 1f)
    val lig = l.coerceIn(0f, 1f)
    val c = (1f - abs(2f * lig - 1f)) * sat
    val x = c * (1f - abs((hue / 60f) % 2f - 1f))
    val m = lig - c / 2f
    val (r, g, b) = when {
        hue < 60f -> Triple(c, x, 0f)
        hue < 120f -> Triple(x, c, 0f)
        hue < 180f -> Triple(0f, c, x)
        hue < 240f -> Triple(0f, x, c)
        hue < 300f -> Triple(x, 0f, c)
        else -> Triple(c, 0f, x)
    }
    return Color(r + m, g + m, b + m, 1f)
}

/** 从种子色提取色相与饱和度。 */
private fun seedHueSat(seed: Long): Pair<Float, Float> {
    val r = ((seed shr 16) and 0xFF).toFloat() / 255f
    val g = ((seed shr 8) and 0xFF).toFloat() / 255f
    val b = (seed and 0xFF).toFloat() / 255f
    val max = maxOf(r, g, b)
    val min = minOf(r, g, b)
    val d = max - min
    val h = when {
        d == 0f -> 220f
        max == r -> 60f * (((g - b) / d) % 6f)
        max == g -> 60f * (((b - r) / d) + 2f)
        else -> 60f * (((r - g) / d) + 4f)
    }
    val s = if (max == 0f) 0f else d / max
    return h to s
}

/**
 * 由种子色生成一套 Material 3 风格的单色系配色（浅色 / 深色各一套）：
 * 主色 / 主容器 / 次要容器跟随种子色相，表面色为带一点种子色相的近中性色，保证 Clean Material 3 观感。
 */
private fun seedScheme(seed: Long, dark: Boolean): ColorScheme {
    val (h, rawSat) = seedHueSat(seed)
    val sat = rawSat.coerceIn(0.38f, 0.74f)
    fun t(l: Float, s: Float = sat, shift: Float = 0f) = hsl(h + shift, s, l)
    return if (dark) {
        darkColorScheme(
            primary = t(0.78f),
            onPrimary = t(0.18f, sat * 0.8f),
            primaryContainer = t(0.32f, sat * 0.9f),
            onPrimaryContainer = t(0.90f, sat * 0.7f),
            secondary = t(0.76f, sat * 0.35f),
            onSecondary = t(0.22f, sat * 0.35f),
            secondaryContainer = t(0.30f, sat * 0.35f),
            onSecondaryContainer = t(0.90f, sat * 0.5f),
            tertiary = t(0.76f, sat * 0.45f, 60f),
            onTertiary = t(0.20f, sat * 0.45f, 60f),
            tertiaryContainer = t(0.32f, sat * 0.42f, 60f),
            onTertiaryContainer = t(0.90f, sat * 0.5f, 60f),
            error = Color(0xFFF2B8B5),
            onError = Color(0xFF601410),
            errorContainer = Color(0xFF8C1D18),
            onErrorContainer = Color(0xFFF9DEDC),
            background = t(0.075f, 0.06f),
            onBackground = t(0.92f, 0.05f),
            surface = t(0.075f, 0.06f),
            onSurface = t(0.92f, 0.05f),
            surfaceVariant = t(0.27f, 0.07f),
            onSurfaceVariant = t(0.80f, 0.06f),
            outline = t(0.60f, 0.06f),
            outlineVariant = t(0.28f, 0.06f),
            scrim = Color.Black,
            inverseSurface = t(0.92f, 0.05f),
            inverseOnSurface = t(0.16f, 0.06f),
            inversePrimary = t(0.42f),
            surfaceDim = t(0.08f, 0.05f),
            surfaceBright = t(0.27f, 0.05f),
            surfaceContainerLowest = t(0.05f, 0.05f),
            surfaceContainerLow = t(0.10f, 0.05f),
            surfaceContainer = t(0.13f, 0.05f),
            surfaceContainerHigh = t(0.17f, 0.05f),
            surfaceContainerHighest = t(0.22f, 0.05f),
            surfaceTint = t(0.78f),
        )
    } else {
        lightColorScheme(
            primary = t(0.42f),
            onPrimary = t(0.985f, sat * 0.3f),
            primaryContainer = t(0.88f, sat * 0.9f),
            onPrimaryContainer = t(0.16f, sat * 0.9f),
            secondary = t(0.44f, sat * 0.35f),
            onSecondary = t(0.985f, sat * 0.3f),
            secondaryContainer = t(0.90f, sat * 0.4f),
            onSecondaryContainer = t(0.16f, sat * 0.5f),
            tertiary = t(0.44f, sat * 0.42f, 60f),
            onTertiary = t(0.985f, sat * 0.3f, 60f),
            tertiaryContainer = t(0.90f, sat * 0.4f, 60f),
            onTertiaryContainer = t(0.18f, sat * 0.5f, 60f),
            error = Color(0xFFB3261E),
            onError = Color(0xFFFFFFFF),
            errorContainer = Color(0xFFF9DEDC),
            onErrorContainer = Color(0xFF410E0B),
            background = t(0.975f, 0.08f),
            onBackground = t(0.10f, 0.08f),
            surface = t(0.975f, 0.08f),
            onSurface = t(0.10f, 0.08f),
            surfaceVariant = t(0.89f, 0.07f),
            onSurfaceVariant = t(0.32f, 0.07f),
            outline = t(0.48f, 0.06f),
            outlineVariant = t(0.82f, 0.06f),
            scrim = Color.Black,
            inverseSurface = t(0.18f, 0.06f),
            inverseOnSurface = t(0.94f, 0.04f),
            inversePrimary = t(0.78f),
            surfaceDim = t(0.88f, 0.05f),
            surfaceBright = t(0.99f, 0.04f),
            surfaceContainerLowest = Color.White,
            surfaceContainerLow = t(0.96f, 0.055f),
            surfaceContainer = t(0.945f, 0.06f),
            surfaceContainerHigh = t(0.91f, 0.065f),
            surfaceContainerHighest = t(0.87f, 0.065f),
            surfaceTint = t(0.42f),
        )
    }
}

/** 在两个配色之间逐字段插值（用于深浅色平滑过渡）。 */
internal fun lerpScheme(a: ColorScheme, b: ColorScheme, t: Float): ColorScheme {
    val f = t.coerceIn(0f, 1f)
    if (f <= 0f) return a
    if (f >= 1f) return b
    fun c(x: Color, y: Color) = lerp(x, y, f)
    return a.copy(
        primary = c(a.primary, b.primary),
        onPrimary = c(a.onPrimary, b.onPrimary),
        primaryContainer = c(a.primaryContainer, b.primaryContainer),
        onPrimaryContainer = c(a.onPrimaryContainer, b.onPrimaryContainer),
        inversePrimary = c(a.inversePrimary, b.inversePrimary),
        secondary = c(a.secondary, b.secondary),
        onSecondary = c(a.onSecondary, b.onSecondary),
        secondaryContainer = c(a.secondaryContainer, b.secondaryContainer),
        onSecondaryContainer = c(a.onSecondaryContainer, b.onSecondaryContainer),
        tertiary = c(a.tertiary, b.tertiary),
        onTertiary = c(a.onTertiary, b.onTertiary),
        tertiaryContainer = c(a.tertiaryContainer, b.tertiaryContainer),
        onTertiaryContainer = c(a.onTertiaryContainer, b.onTertiaryContainer),
        background = c(a.background, b.background),
        onBackground = c(a.onBackground, b.onBackground),
        surface = c(a.surface, b.surface),
        onSurface = c(a.onSurface, b.onSurface),
        surfaceVariant = c(a.surfaceVariant, b.surfaceVariant),
        onSurfaceVariant = c(a.onSurfaceVariant, b.onSurfaceVariant),
        surfaceTint = c(a.surfaceTint, b.surfaceTint),
        inverseSurface = c(a.inverseSurface, b.inverseSurface),
        inverseOnSurface = c(a.inverseOnSurface, b.inverseOnSurface),
        error = c(a.error, b.error),
        onError = c(a.onError, b.onError),
        errorContainer = c(a.errorContainer, b.errorContainer),
        onErrorContainer = c(a.onErrorContainer, b.onErrorContainer),
        outline = c(a.outline, b.outline),
        outlineVariant = c(a.outlineVariant, b.outlineVariant),
        scrim = c(a.scrim, b.scrim),
        surfaceBright = c(a.surfaceBright, b.surfaceBright),
        surfaceContainer = c(a.surfaceContainer, b.surfaceContainer),
        surfaceContainerHigh = c(a.surfaceContainerHigh, b.surfaceContainerHigh),
        surfaceContainerHighest = c(a.surfaceContainerHighest, b.surfaceContainerHighest),
        surfaceContainerLow = c(a.surfaceContainerLow, b.surfaceContainerLow),
        surfaceContainerLowest = c(a.surfaceContainerLowest, b.surfaceContainerLowest),
        surfaceDim = c(a.surfaceDim, b.surfaceDim),
    )
}

/** 液态玻璃（默认）风格下 MaterialTheme 用的配色：只给 System 水波纹 / 控件兜底，不影响页面自绘颜色。 */
private val GlassMaterialDark = darkColorScheme(
    primary = Color(0xFF3482FF),
    onPrimary = Color.White,
    background = Color(0xFF000000),
    onBackground = Color(0xFFF2F2F2),
    surface = Color(0xFF1C1C1E),
    onSurface = Color(0xFFF2F2F2),
    surfaceVariant = Color(0xFF2C2C2E),
    onSurfaceVariant = Color(0xFFAEAEB2),
    outline = Color(0xFF7C7C80),
    outlineVariant = Color(0xFF393939),
    error = Color(0xFFF2555A),
    surfaceContainer = Color(0xFF2C2C2E),
    surfaceContainerHigh = Color(0xFF2C2C2E),
    surfaceContainerHighest = Color(0xFF3A3A3C),
)

private val GlassMaterialLight = lightColorScheme(
    primary = Color(0xFF2478FF),
    onPrimary = Color.White,
    background = Color(0xFFF4F5F8),
    onBackground = Color(0xFF141518),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF141518),
    surfaceVariant = Color(0xFFECEDF1),
    onSurfaceVariant = Color(0xFF60636B),
    outline = Color(0xFF8E9199),
    outlineVariant = Color(0xFFE2E3E8),
    error = Color(0xFFD93A3F),
    surfaceContainer = Color(0xFFEDEEF2),
    surfaceContainerHigh = Color(0xFFEDEEF2),
    surfaceContainerHighest = Color(0xFFE4E6EC),
)

/** 当前深浅过渡进度（0 = 浅色，1 = 深色），由 [BxTheme] 驱动；全局配色读取它做平滑插值。 */
object BxThemeRuntime {
    var fraction by mutableStateOf(1f)
        internal set

    /** 当前目标是否为深色（用于状态栏图标 / 动态取色等需要立即切换的场景）。 */
    var isDark by mutableStateOf(true)
        internal set

    /** 启动时在 setContent 之前调用：按持久化的模式与系统深浅直接对齐初值，避免首帧闪色。 */
    fun init(ctx: Context) {
        val night = (ctx.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        val dark = effectiveDark(night)
        isDark = dark
        fraction = if (dark) 1f else 0f
        BxNativePalette.prepare(ctx)
        BxNativePalette.setFraction(fraction)
    }
}

/** 根据设置与系统深浅计算当前应为深色还是浅色。 */
fun effectiveDark(systemDark: Boolean): Boolean = when (UiSettings.themeMode) {
    THEME_MODE_LIGHT -> false
    THEME_MODE_DARK -> true
    else -> systemDark
}

/**
 * 原生安卓（Material You）配色：
 * - 主题色「默认」：Android 12+ 用系统动态取色（dynamicDark/LightColorScheme，随壁纸变化），低版本用基准蓝色调；
 * - 主题色选择预设色后：由种子色生成浅色 / 深色两套 Material 3 配色；
 * - 深浅色切换：在浅色与深色配色之间逐帧插值（[lerpScheme]），由 [BxTheme] 驱动过渡动画。
 */
object BxNativePalette {
    private var lightBase: ColorScheme = BaselineNativeLight
    private var darkBase: ColorScheme = BaselineNativeDark
    private var preparedKey: String? = null
    private var appliedKey: String? = null
    private var appliedFraction: Float = Float.NaN
    private var fraction: Float = 1f

    var scheme: ColorScheme by mutableStateOf(BaselineNativeDark)
        private set

    fun refresh(ctx: Context) {
        loadBase(ctx)
        appliedKey = null
        apply(fraction)
    }

    /** Compose 里调用：主题色下标变化时重新生成浅色 / 深色两套基准配色。 */
    fun prepare(ctx: Context) {
        val key = UiSettings.nativeAccent.toString()
        if (key != preparedKey) loadBase(ctx)
        apply(fraction)
    }

    fun setFraction(f: Float) {
        fraction = f.coerceIn(0f, 1f)
        apply(fraction)
    }

    private fun apply(f: Float) {
        val key = preparedKey
        if (key == appliedKey && f == appliedFraction) return
        appliedKey = key
        appliedFraction = f
        scheme = lerpScheme(lightBase, darkBase, f)
    }

    private fun loadBase(ctx: Context) {
        val idx = UiSettings.nativeAccent.coerceIn(0, NativeAccentSeeds.size - 1)
        preparedKey = idx.toString()
        if (idx == 0) {
            if (Build.VERSION.SDK_INT >= 31) {
                try {
                    lightBase = dynamicLightColorScheme(ctx.applicationContext)
                    darkBase = dynamicDarkColorScheme(ctx.applicationContext)
                    return
                } catch (_: Throwable) {
                }
            }
            lightBase = BaselineNativeLight
            darkBase = BaselineNativeDark
        } else {
            val seed = NativeAccentSeeds[idx]
            lightBase = seedScheme(seed, dark = false)
            darkBase = seedScheme(seed, dark = true)
        }
    }
}

/**
 * 全局主题入口：原生安卓风格时为 MaterialTheme（动态取色 / 自定义主题色 + 深浅色平滑过渡）；
 * 默认液态玻璃风格时只提供基础配色给水波纹 / 标准控件兜底。
 * 深浅色切换时 [BxThemeRuntime.fraction] 在 420ms 内在 0 与 1 之间插值，全站颜色随之渐变。
 */
@Composable
fun BxTheme(content: @Composable () -> Unit) {
    val ctx = LocalContext.current
    val systemDark = isSystemInDarkTheme()
    // 显式订阅模式状态：预览卡选中项、全站颜色和状态栏图标都从这一个值推导。
    val mode = UiSettings.themeMode
    val dark = when (mode) {
        THEME_MODE_LIGHT -> false
        THEME_MODE_DARK -> true
        else -> systemDark
    }
    BxNativePalette.prepare(ctx)

    // 单一动画源驱动全站：不再让选中分段与各页面分别维护颜色状态。
    // Animatable 会从当前帧接续新目标，快速来回点击也不会跳到错误模式。
    val blend = remember { Animatable(if (dark) 1f else 0f) }
    LaunchedEffect(dark) {
        blend.animateTo(
            targetValue = if (dark) 1f else 0f,
            animationSpec = tween(durationMillis = THEME_BLEND_MS, easing = M3StandardEasing),
        )
    }
    val fraction = blend.value
    SideEffect {
        BxThemeRuntime.isDark = dark
        BxThemeRuntime.fraction = fraction
        BxNativePalette.setFraction(fraction)
    }
    val scheme = if (UiSettings.nativeStyle) {
        BxNativePalette.scheme
    } else {
        lerpScheme(GlassMaterialLight, GlassMaterialDark, fraction)
    }
    MaterialTheme(colorScheme = scheme, content = content)
}

/** 状态栏 / 导航栏图标明暗跟随深浅色模式（浅色模式深色图标，深色模式浅色图标）。 */
@Composable
fun SystemBarAppearance(dark: Boolean) {
    val view = LocalView.current
    val context = LocalContext.current
    SideEffect {
        val window = (context as? Activity)?.window ?: return@SideEffect
        val controller = WindowCompat.getInsetsController(window, view)
        controller.isAppearanceLightStatusBars = !dark
        controller.isAppearanceLightNavigationBars = !dark
    }
}
