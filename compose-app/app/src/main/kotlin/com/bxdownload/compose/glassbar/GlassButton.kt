// Glass button powered by the official Kyant0/AndroidLiquidGlass backdrop library
// (io.github.kyant0:backdrop 2.0.2 — https://github.com/Kyant0/AndroidLiquidGlass, Apache 2.0).
// 直接调用官方的 drawBackdrop + blur + lens + vibrancy + Highlight + InteractiveHighlight 按压形变。

package com.bxdownload.compose.glassbar

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.fastCoerceAtMost
import androidx.compose.ui.util.lerp
import com.bxdownload.compose.BxColors
import com.bxdownload.compose.BxNativePalette
import com.bxdownload.compose.UiSettings
import com.bxdownload.compose.decelEasing
import com.bxdownload.compose.isBlurEffectsSupported
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy
import com.kyant.backdrop.highlight.Highlight
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.tanh

/** 把颜色往同亮度灰色拉近，降低饱和度（例：#3482FF → 柔和的灰蓝）。 */
private fun desaturate(color: Color, amount: Float): Color {
    val lum = 0.299f * color.red + 0.587f * color.green + 0.114f * color.blue
    val gray = Color(lum, lum, lum, 1f)
    return lerp(color, gray, amount.coerceIn(0f, 1f))
}

/**
 * 玻璃底图：按按钮所在的真实底色（卡片 #1C1C1E / 页面黑 #000）合成一层不透明深色玻璃——
 * 基色 + 低饱和同色淡染 + 左上白色柔光，交给官方 lens 折射后在边缘形成玻璃明暗；
 * 颜色全部不透明，保证任何机型上都不会被合成放大成亮色实心块，观感就是透出卡片底色的深色玻璃。
 */
@Stable
private class AmbientGlassBackdrop(
    private val base: Color,
    private val glass: Color,
) : Backdrop {
    override val isCoordinatesDependent: Boolean = false
    private val top = lerp(lerp(base, Color.White, 0.05f), glass, 0.10f)
    private val mid = lerp(base, glass, 0.035f)
    private val bottom = lerp(lerp(base, Color.White, 0.01f), glass, 0.10f)
    private var cachedWidth = -1f
    private var cachedHeight = -1f
    private var cachedBrush: Brush? = null

    override fun DrawScope.drawBackdrop(
        density: Density,
        coordinates: LayoutCoordinates?,
        layerBlock: (GraphicsLayerScope.() -> Unit)?,
    ) {
        val w = size.width.coerceAtLeast(1f)
        val h = size.height.coerceAtLeast(1f)
        val brush = cachedBrush?.takeIf { cachedWidth == w && cachedHeight == h }
            ?: Brush.linearGradient(
                0f to top,
                0.45f to mid,
                1f to bottom,
                start = Offset(0f, 0f),
                end = Offset(w, h),
            ).also {
                cachedWidth = w
                cachedHeight = h
                cachedBrush = it
            }
        drawRect(brush = brush)
    }
}

/**
 * 液态玻璃按钮（官方 Kyant0/AndroidLiquidGlass 的 drawBackdrop 管线）。
 *
 * @param tint 这块玻璃的淡色（按钮对应的强调色/文字色，会先降饱和再淡染进玻璃底色）
 * @param baseColor 按钮底下真实的背景色：卡片用 BxColors.surface，黑底页眉用 BxColors.bg
 * @param fallbackBg Android 13 以下或关闭液态玻璃时的底色，默认透明
 */
@Composable
fun GlassButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    tint: Color = BxColors.text2,
    baseColor: Color = BxColors.surface,
    fallbackBg: Color = Color.Transparent,
    shape: Shape = RoundedCornerShape(16.dp),
    contentPaddingH: Dp = 16.dp,
    contentPaddingV: Dp = 0.dp,
    contentAlignment: Alignment = Alignment.Center,
    /** 真实内容采样层：传入底层内容录制的 Kyant LayerBackdrop 即可真正折射 / 模糊底下的图片与列表；为空时回退到颜色渐变环境底图。 */
    backdrop: Backdrop? = null,
    content: @Composable BoxScope.() -> Unit,
) {
    val native = UiSettings.nativeStyle
    if (native) {
        // 原生安卓风格：Material 3 色调胶囊（secondaryContainer / errorContainer / surfaceContainerHighest）+ 标准水波纹，
        // 内容文字仍由调用方传入（BxColors 已切到 Material You 色板）。
        val s = BxNativePalette.scheme
        val bg = when {
            tint == BxColors.primary -> s.secondaryContainer
            tint == BxColors.err -> s.errorContainer
            tint == Color.White -> Color(0x66000000)
            else -> s.surfaceContainerHighest
        }
        val interaction = remember { MutableInteractionSource() }
        Box(
            modifier = modifier
                .graphicsLayer { alpha = if (enabled) 1f else 0.4f }
                .clip(shape)
                .background(bg)
                .clickable(
                    interactionSource = interaction,
                    indication = LocalIndication.current,
                    enabled = enabled,
                    role = Role.Button,
                    onClick = onClick,
                )
                .padding(horizontal = contentPaddingH, vertical = contentPaddingV),
            contentAlignment = contentAlignment,
            content = content,
        )
        return
    }
    // 关于页「液态玻璃按钮」子开关：关掉后回退最初的纯色填充按钮（#2C2C2E 实心胶囊 + 水波纹），与底栏开关互相独立
    val glassOn = isBlurEffectsSupported() && UiSettings.liquidGlassButton
    if (!glassOn) {
        val interaction = remember { MutableInteractionSource() }
        Box(
            modifier = modifier
                .graphicsLayer { alpha = if (enabled) 1f else 0.4f }
                .clip(shape)
                .background(BxColors.buttonBg)
                .clickable(
                    interactionSource = interaction,
                    indication = LocalIndication.current,
                    enabled = enabled,
                    role = Role.Button,
                    onClick = onClick,
                )
                .padding(horizontal = contentPaddingH, vertical = contentPaddingV),
            contentAlignment = contentAlignment,
            content = content,
        )
        return
    }

    // 官方 Kyant0/AndroidLiquidGlass：真正的 backdrop 折射、模糊、vibrancy 与高光。
    // 底图沿用已确认的细描边 / 低填充参数，不再退化为「透明无填充」的文字按钮。
    val animationScope = rememberCoroutineScope()
    // 禁用态按钮也保留按压形变动效（高光收弱，且绘制被裁剪在按钮形状内），与可用按钮保持同一套玻璃回弹手感。
    val interactiveHighlight = remember(animationScope, enabled) {
        InteractiveHighlight(animationScope, spotlightAlpha = if (enabled) 1f else 0.45f)
    }
    val glassColor = remember(tint) { desaturate(tint, 0.55f) }
    val ambientBackdrop = remember(glassColor, baseColor) {
        AmbientGlassBackdrop(base = baseColor, glass = glassColor)
    }
    val realBackdrop = backdrop
    val refractionStrength = UiSettings.glassButtonRefraction.coerceIn(0f, 1f)
    val blurStrength = UiSettings.glassButtonBlur.coerceIn(0f, 1f)
    val strokeStrength = UiSettings.glassButtonStroke.coerceIn(0f, 1f)
    Box(
        modifier = modifier
            // 最外层先按圆角裁剪：drawBackdrop 的折射高光、按压高光和形变都收在按钮表面内，不会溢出成方形浮层。
            .clip(shape)
            // 不再给禁用态单独套一层 alpha 0.4 的 graphicsLayer：
            // 禁用按钮和普通玻璃按钮处在同一绘制层，玻璃亮度一致，不会因为额外图层显得发暗或被压住。
            .drawBackdrop(
                backdrop = realBackdrop ?: ambientBackdrop,
                shape = { shape },
                effects = {
                    vibrancy()
                    if (blurStrength > 0.001f) blur(8.dp.toPx() * blurStrength)
                    if (refractionStrength > 0.001f) {
                        lens(24.dp.toPx() * refractionStrength, 48.dp.toPx() * refractionStrength)
                    }
                },
                highlight = { Highlight.Default.copy(alpha = 0.55f) },
                shadow = null,
                layerBlock = {
                    val progress = interactiveHighlight?.pressProgress ?: 0f
                    val offset = interactiveHighlight?.offset ?: Offset.Zero
                    if (progress <= 0.0001f && offset == Offset.Zero) {
                        translationX = 0f
                        translationY = 0f
                        scaleX = 1f
                        scaleY = 1f
                    } else {
                        val width = size.width
                        val height = size.height
                        val scale = lerp(1f, 1f + 4.dp.toPx() / height.coerceAtLeast(1f), progress)
                        val maxOffset = size.minDimension.coerceAtLeast(1f)
                        translationX = maxOffset * tanh(0.05f * offset.x / maxOffset)
                        translationY = maxOffset * tanh(0.05f * offset.y / maxOffset)
                        val maxDragScale = 4.dp.toPx() / height.coerceAtLeast(1f)
                        val offsetAngle = atan2(offset.y, offset.x)
                        scaleX = scale + maxDragScale * abs(cos(offsetAngle) * offset.x / size.maxDimension) *
                            (width / height).fastCoerceAtMost(1f)
                        scaleY = scale + maxDragScale * abs(sin(offsetAngle) * offset.y / size.maxDimension) *
                            (height / width).fastCoerceAtMost(1f)
                    }
                },
                onDrawSurface = {
                    if (realBackdrop != null) {
                        // 真实采样时只留一层很薄的玻璃色与白色提亮，保证底下内容清晰可见又能看出玻璃质感
                        drawRect(glassColor.copy(alpha = 0.08f))
                        drawRect(Color.White.copy(alpha = 0.03f))
                    } else {
                        drawRect(Color.White.copy(alpha = 0.02f))
                    }
                },
            )
            .then(
                if (strokeStrength > 0.001f) {
                    Modifier.border(
                        width = 0.65.dp * strokeStrength,
                        color = BxColors.text2.copy(
                            alpha = (if (BxColors.bg.luminance() < 0.5f) 0.30f else 0.25f) * strokeStrength,
                        ),
                        shape = shape,
                    )
                } else {
                    Modifier
                },
            )
            .clickable(
                interactionSource = null,
                indication = null,
                enabled = enabled,
                role = Role.Button,
                onClick = onClick,
            )
            // 按压高光 / 拖拽形变：禁用态也保留形变动效；高光由最外层 clip(shape) 收在按钮圆角内。
            .then(interactiveHighlight.modifier.then(interactiveHighlight.gestureModifier))
            .padding(horizontal = contentPaddingH, vertical = contentPaddingV),
        contentAlignment = contentAlignment,
        content = content,
    )
}
