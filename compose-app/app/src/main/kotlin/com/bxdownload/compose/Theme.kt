package com.bxdownload.compose

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.DialogWindowProvider
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.squircle.squircleSurface
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.blur.textureBlur
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import com.bxdownload.compose.glassbar.GlassButton
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text as M3Text
import androidx.compose.material3.TextButton
import androidx.compose.foundation.text.BasicText
import kotlinx.coroutines.delay
import kotlin.math.ceil
import kotlin.math.pow

/**
 * 全局配色（按风格与深浅色动态取值，读取 [UiSettings.nativeStyle] / [BxThemeRuntime.fraction] 状态，切换即时重组）：
 * - 默认液态玻璃 / Miuix 风格：暗色（纯黑背景 + 深灰卡片）与浅色（浅灰背景 + 纯白卡片）两套颜色按主题进度平滑插值；
 * - 原生安卓风格：Material 3（Material You 动态取色 / 自定义主题色的浅色 + 深色配色）的色调角色，同样随主题进度插值：
 *   背景 = surface，卡片 = surfaceContainer，输入框 / 填充 = surfaceContainerHighest，文字 = onSurface / onSurfaceVariant。
 */
object BxColors {
    private val native: Boolean get() = UiSettings.nativeStyle
    private val ns get() = BxNativePalette.scheme
    private val f: Float get() = BxThemeRuntime.fraction
    private fun g(light: Color, dark: Color): Color = lerp(light, dark, f)

    val bg: Color get() = if (native) ns.surface else g(Color(0xFFF4F5F8), Color(0xFF000000))
    val surface: Color get() = if (native) ns.surfaceContainer else g(Color(0xFFFFFFFF), Color(0xFF1C1C1E))
    val surface2: Color get() = if (native) ns.surfaceContainerHighest else g(Color(0xFFECEDF1), Color(0xFF2C2C2E))
    val stroke: Color get() = if (native) ns.outlineVariant else g(Color(0xFFE2E3E8), Color(0xFF393939)) // 仅用作分隔线
    val text: Color get() = if (native) ns.onSurface else g(Color(0xFF141518), Color(0xFFF2F2F2))
    val text2: Color get() = if (native) ns.onSurfaceVariant else g(Color(0xFF60636B), Color(0xFFAEAEB2))
    val hint: Color get() = if (native) ns.outline else g(Color(0xFF8E9199), Color(0xFF7C7C80))
    val primary: Color get() = if (native) ns.primary else g(Color(0xFF2478FF), Color(0xFF3482FF))
    val ok: Color get() = if (native) g(Color(0xFF146C3E), Color(0xFF6DD58C)) else g(Color(0xFF12A66A), Color(0xFF34D399))
    val warn: Color get() = if (native) g(Color(0xFF8A5300), Color(0xFFFDD663)) else g(Color(0xFFC77700), Color(0xFFFBBF24))
    val err: Color get() = if (native) ns.error else g(Color(0xFFD93A3F), Color(0xFFF2555A))

    val buttonBg: Color get() = if (native) ns.surfaceContainerHighest else g(Color(0xFFE9EAF0), Color(0xFF2C2C2E))
    val buttonStroke: Color get() = if (native) ns.outlineVariant else g(Color(0xFFD5D7DE), Color(0xFF393939))
    val track: Color get() = if (native) ns.surfaceContainerHighest else g(Color(0xFFE3E4EA), Color(0xFF333336))
    val inputFocusBg: Color get() = if (native) ns.surfaceContainerHighest else g(Color(0xFFE4E6EC), Color(0xFF3A3A3C))
    val chipActiveBg: Color get() = if (native) ns.secondaryContainer else g(Color(0xFFD7E6FF), Color(0xFF2B3B54))
    val ghostBg: Color get() = if (native) ns.surfaceContainerHigh else g(Color(0xFFEBECF0), Color(0xFF2C2C2E))
    val dialogTop: Color get() = if (native) ns.surfaceContainerHigh else g(Color(0xFFFFFFFF), Color(0xFF1C1C1E))
    val dialogBottom: Color get() = if (native) ns.surfaceContainerHigh else g(Color(0xFFFFFFFF), Color(0xFF1C1C1E))
    val dialogStroke: Color get() = if (native) ns.outlineVariant else g(Color(0xFFE2E3E8), Color(0xFF393939))
}

/** Android DecelerateInterpolator(factor) 的等价曲线：1 - (1 - t)^(2 * factor)。 */
fun decelEasing(factor: Float = 1f): Easing = Easing { t ->
    val x = t.coerceIn(0f, 1f)
    1f - (1f - x).pow(2f * factor)
}

/** 统一文本组件（旧版 TextView 的字号 / 颜色 / 粗体参数）。 */
@Composable
fun Tx(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = BxColors.text,
    size: Int = 14,
    bold: Boolean = false,
    maxLines: Int = Int.MAX_VALUE,
    overflow: TextOverflow = TextOverflow.Clip,
    textAlign: TextAlign? = null,
    lineSpacingSp: Int = 0,
    letterSpacingEm: Float = 0f,
) {
    val style = TextStyle(
        color = color,
        fontSize = size.sp,
        fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal,
        textAlign = textAlign ?: TextAlign.Start,
        lineHeight = if (lineSpacingSp > 0) (size + lineSpacingSp).sp else TextUnit.Unspecified,
        letterSpacing = (letterSpacingEm * size).sp,
    )
    BasicText(
        text = text,
        modifier = modifier,
        style = style,
        maxLines = maxLines,
        overflow = overflow,
    )
}

/** 无涟漪点击（原生安卓风格下改为标准 Material 水波纹）。 */
@Composable
fun Modifier.clickFlat(enabled: Boolean = true, onClick: () -> Unit): Modifier {
    val interaction = remember { MutableInteractionSource() }
    val indication = if (UiSettings.nativeStyle) LocalIndication.current else null
    return this.clickable(
        interactionSource = interaction,
        indication = indication,
        enabled = enabled,
        onClick = onClick,
    )
}

/** 按压反馈：默认液态玻璃风格按下缩到 0.95（90ms），松手回到 1（180ms），无过冲；原生安卓风格为标准水波纹。 */
@Composable
fun Modifier.pressClickable(enabled: Boolean = true, onClick: () -> Unit): Modifier {
    val interaction = remember { MutableInteractionSource() }
    if (UiSettings.nativeStyle) {
        return this.clickable(
            interactionSource = interaction,
            indication = LocalIndication.current,
            enabled = enabled,
            onClick = onClick,
        )
    }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && enabled) 0.95f else 1f,
        animationSpec = tween(
            durationMillis = if (pressed && enabled) 90 else 180,
            easing = decelEasing(1f),
        ),
        label = "pressScale",
    )
    return this
        .graphicsLayer { scaleX = scale; scaleY = scale }
        .clickable(
            interactionSource = interaction,
            indication = null,
            enabled = enabled,
            onClick = onClick,
        )
}

/** 卡片：Miuix 风格，深灰填充 + 16dp 圆角，无描边。 */
@Composable
fun BxCard(
    modifier: Modifier = Modifier,
    corner: Dp = 16.dp,
    bg: Color = BxColors.surface,
    content: @Composable BoxScope.() -> Unit,
) {
    val shape = RoundedCornerShape(corner)
    Box(
        modifier = modifier
            .clip(shape)
            .background(bg),
        content = content,
    )
}

/** 原生安卓风格的纯色胶囊按钮（Material 3 色调角色 + 标准水波纹，无描边，尺寸沿用原按钮高度）。 */
@Composable
private fun NativePillButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier,
    enabled: Boolean,
    container: Color,
    contentColor: Color,
    fontSize: Int,
    bold: Boolean,
    paddingH: Dp,
) {
    val shape = CircleShape
    val interaction = remember { MutableInteractionSource() }
    Box(
        modifier = modifier
            .clip(shape)
            .background(container)
            .clickable(
                interactionSource = interaction,
                indication = LocalIndication.current,
                enabled = enabled,
                role = Role.Button,
                onClick = onClick,
            )
            .padding(horizontal = paddingH),
        contentAlignment = Alignment.Center,
    ) {
        Tx(text = text, color = contentColor, size = fontSize, bold = bold, maxLines = 1)
    }
}

/** 默认液态玻璃风格关闭玻璃时的「最初的纯色填充按钮」：实心胶囊 + 水波纹（无玻璃折射 / 按压形变）。 */
@Composable
private fun SolidFillButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier,
    enabled: Boolean,
    container: Color,
    contentColor: Color,
    shape: Shape,
    fontSize: Int,
    bold: Boolean,
    paddingH: Dp,
) {
    val interaction = remember { MutableInteractionSource() }
    Box(
        modifier = modifier
            .graphicsLayer { alpha = if (enabled) 1f else 0.4f }
            .clip(shape)
            .background(container)
            .clickable(
                interactionSource = interaction,
                indication = LocalIndication.current,
                enabled = enabled,
                role = Role.Button,
                onClick = onClick,
            )
            .padding(horizontal = paddingH),
        contentAlignment = Alignment.Center,
    ) {
        Tx(text = text, color = contentColor, size = fontSize, bold = bold, maxLines = 1)
    }
}

/** 次要按钮：默认风格为透明玻璃胶囊（关闭液态玻璃按钮后回退最初的纯色填充按钮 #2C2C2E）；原生安卓风格为 Material 3 Outlined 胶囊按钮。 */
@Composable
fun BxOutlineButton(
    text: String,
    modifier: Modifier = Modifier,
    tint: Color = BxColors.primary,
    bold: Boolean = true,
    fontSize: Int = 12,
    height: Dp = 34.dp,
    paddingH: Dp = 18.dp,
    corner: Dp = 16.dp,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val native = UiSettings.nativeStyle
    if (native) {
        val s = BxNativePalette.scheme
        NativePillButton(
            text = text,
            onClick = onClick,
            modifier = modifier.height(height),
            enabled = enabled,
            // Clean Material 3：无描边的 Filled Tonal 按钮（surfaceContainerHighest + 水波纹）
            container = if (enabled) s.surfaceContainerHighest else s.onSurface.copy(alpha = 0.12f),
            contentColor = if (enabled) tint else s.onSurface.copy(alpha = 0.38f),
            fontSize = fontSize,
            bold = bold,
            paddingH = paddingH,
        )
        return
    }
    val glassOn = isBlurEffectsSupported() && UiSettings.liquidGlassButton
    if (glassOn) {
        GlassButton(
            onClick = onClick,
            enabled = enabled,
            tint = tint,
            shape = RoundedCornerShape(corner),
            contentPaddingH = paddingH,
            modifier = modifier.height(height),
        ) {
            Tx(
                text = text,
                color = tint,
                size = fontSize,
                bold = bold,
                maxLines = 1,
            )
        }
        return
    }
    SolidFillButton(
        text = text,
        onClick = onClick,
        modifier = modifier.height(height),
        enabled = enabled,
        container = BxColors.buttonBg,
        contentColor = tint,
        shape = RoundedCornerShape(corner),
        fontSize = fontSize,
        bold = bold,
        paddingH = paddingH,
    )
}

/** 主按钮：默认风格为主题色玻璃胶囊（关闭后回退最初的纯色填充主按钮 #3482FF + 白字）；原生安卓风格为 Material 3 Filled 胶囊按钮。 */
@Composable
fun BxPrimaryButton(
    text: String,
    modifier: Modifier = Modifier,
    height: Dp = 42.dp,
    paddingH: Dp = 18.dp,
    corner: Dp = 16.dp,
    fontSize: Int = 14,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val native = UiSettings.nativeStyle
    if (native) {
        val s = BxNativePalette.scheme
        NativePillButton(
            text = text,
            onClick = onClick,
            modifier = modifier.height(height),
            enabled = enabled,
            container = if (enabled) s.primary else s.onSurface.copy(alpha = 0.12f),
            contentColor = if (enabled) s.onPrimary else s.onSurface.copy(alpha = 0.38f),
            fontSize = fontSize,
            bold = true,
            paddingH = paddingH,
        )
        return
    }
    val glassOn = isBlurEffectsSupported() && UiSettings.liquidGlassButton
    if (glassOn) {
        GlassButton(
            onClick = onClick,
            enabled = enabled,
            tint = BxColors.primary,
            shape = RoundedCornerShape(corner),
            contentPaddingH = paddingH,
            modifier = modifier.height(height),
        ) {
            Tx(
                text = text,
                color = BxColors.primary,
                size = fontSize,
                bold = true,
                maxLines = 1,
            )
        }
        return
    }
    SolidFillButton(
        text = text,
        onClick = onClick,
        modifier = modifier.height(height),
        enabled = enabled,
        container = BxColors.primary,
        contentColor = Color.White,
        shape = RoundedCornerShape(corner),
        fontSize = fontSize,
        bold = true,
        paddingH = paddingH,
    )
}

/** 弹窗次要按钮：默认风格为透明玻璃胶囊（关闭后回退纯色填充按钮）；原生安卓风格为 Material 3 Text 按钮（无底色）。 */
@Composable
fun BxGhostButton(
    text: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val native = UiSettings.nativeStyle
    if (native) {
        val s = BxNativePalette.scheme
        NativePillButton(
            text = text,
            onClick = onClick,
            modifier = modifier.height(42.dp),
            enabled = true,
            container = Color.Transparent,
            contentColor = s.primary,
            fontSize = 14,
            bold = false,
            paddingH = 16.dp,
        )
        return
    }
    val glassOn = isBlurEffectsSupported() && UiSettings.liquidGlassButton
    if (glassOn) {
        GlassButton(
            onClick = onClick,
            tint = BxColors.text2,
            shape = RoundedCornerShape(16.dp),
            contentPaddingH = 16.dp,
            modifier = modifier.height(42.dp),
        ) {
            Tx(text = text, color = BxColors.text2, size = 14, maxLines = 1)
        }
        return
    }
    SolidFillButton(
        text = text,
        onClick = onClick,
        modifier = modifier.height(42.dp),
        enabled = true,
        container = BxColors.buttonBg,
        contentColor = BxColors.text2,
        shape = RoundedCornerShape(16.dp),
        fontSize = 14,
        bold = false,
        paddingH = 16.dp,
    )
}

/**
 * 开关：默认风格为液态玻璃开关（Kyant0 LiquidToggle 移植，见 glassbar/LiquidSwitch.kt）；
 * 原生安卓风格为 Material 3 官方 [Switch]（标准滑块 / 轨道动画 + 水波纹），颜色取 Material You 色调角色。
 */
@Composable
fun BxSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    if (UiSettings.nativeStyle) {
        val s = BxNativePalette.scheme
        val disabledFg = s.onSurface.copy(alpha = 0.38f)
        val disabledBg = s.onSurface.copy(alpha = 0.12f)
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = modifier,
            enabled = enabled,
            colors = SwitchDefaults.colors(
                checkedThumbColor = s.onPrimary,
                checkedTrackColor = s.primary,
                checkedBorderColor = s.primary,
                checkedIconColor = s.onPrimaryContainer,
                uncheckedThumbColor = s.outline,
                uncheckedTrackColor = s.surfaceContainerHighest,
                uncheckedBorderColor = s.outline,
                uncheckedIconColor = s.surfaceVariant,
                disabledCheckedThumbColor = disabledFg,
                disabledCheckedTrackColor = disabledBg,
                disabledCheckedBorderColor = Color.Transparent,
                disabledCheckedIconColor = s.surface,
                disabledUncheckedThumbColor = disabledFg,
                disabledUncheckedTrackColor = Color.Transparent,
                disabledUncheckedBorderColor = disabledBg,
                disabledUncheckedIconColor = s.surface,
            ),
        )
        return
    }
    com.bxdownload.compose.glassbar.LiquidSwitch(
        checked = checked,
        onCheckedChange = onCheckedChange,
        modifier = modifier,
        enabled = enabled,
    )
}

/** 输入框：默认风格 Miuix（灰色填充 + 16dp 圆角，聚焦底色提亮）；原生安卓风格为 Material 3 Filled 输入框（顶部 4dp 圆角 + 底部指示线）。 */
@Composable
fun BxTextField(
    value: String,
    onValueChange: (String) -> Unit,
    hint: String,
    modifier: Modifier = Modifier,
    singleLine: Boolean = false,
    height: Dp? = null,
    minHeight: Dp? = null,
    maxLength: Int? = null,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    var base = modifier
    if (height != null) base = base.then(Modifier.height(height))
    if (minHeight != null) base = base.then(Modifier.defaultMinSize(minHeight = minHeight))
    if (UiSettings.nativeStyle) {
        val s = BxNativePalette.scheme
        // Clean Material 3：圆角胶囊搜索框（surfaceContainerHighest 填充 + 无描边 + 无底线，聚焦时底色略提亮）
        val shape = CircleShape
        val bg by animateColorAsState(
            targetValue = if (focused) s.surfaceContainerHigh else s.surfaceContainerHighest,
            animationSpec = tween(180),
            label = "tfPillBg",
        )
        Box(
            modifier = base
                .clip(shape)
                .background(bg)
                .padding(horizontal = 18.dp, vertical = if (singleLine) 0.dp else 12.dp),
            contentAlignment = if (singleLine) Alignment.CenterStart else Alignment.TopStart,
        ) {
            BasicTextField(
                value = value,
                onValueChange = { next ->
                    if (maxLength == null || next.length <= maxLength) onValueChange(next)
                },
                singleLine = singleLine,
                interactionSource = interaction,
                cursorBrush = SolidColor(s.primary),
                textStyle = TextStyle(color = s.onSurface, fontSize = 14.sp),
                modifier = Modifier.fillMaxWidth(),
                decorationBox = { inner ->
                    if (value.isEmpty()) {
                        Tx(
                            text = hint,
                            color = s.onSurfaceVariant,
                            size = 14,
                            maxLines = if (singleLine) 1 else 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    inner()
                },
            )
        }
        return
    }
    val shape = RoundedCornerShape(16.dp)
    val bg = if (focused) BxColors.inputFocusBg else BxColors.surface2
    Box(
        modifier = base
            .clip(shape)
            .background(bg)
            .padding(horizontal = if (singleLine) 14.dp else 12.dp, vertical = if (singleLine) 0.dp else 10.dp),
        contentAlignment = if (singleLine) Alignment.CenterStart else Alignment.TopStart,
    ) {
        BasicTextField(
            value = value,
            onValueChange = { next ->
                if (maxLength == null || next.length <= maxLength) onValueChange(next)
            },
            singleLine = singleLine,
            interactionSource = interaction,
            cursorBrush = SolidColor(BxColors.primary),
            textStyle = TextStyle(color = BxColors.text, fontSize = 13.sp),
            modifier = Modifier.fillMaxWidth(),
            decorationBox = { inner ->
                if (value.isEmpty()) {
                    Tx(text = hint, color = BxColors.hint, size = 13, maxLines = if (singleLine) 1 else 2,
                        overflow = TextOverflow.Ellipsis)
                }
                inner()
            },
        )
    }
}

/** 主按钮 v4.4：深色底 + 蓝→青→紫渐变描边循环流动（6 秒一圈），按下底色提亮。 */
@Composable
fun FlowBorderButton(
    text: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val transition = rememberInfiniteTransition(label = "flowBorder")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(6000, easing = LinearEasing), RepeatMode.Restart),
        label = "phase",
    )
    Box(
        modifier = modifier
            .height(50.dp)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val stroke = 1.6.dp.toPx()
            val inset = stroke / 2f
            val radius = 12.dp.toPx() - inset
            val topLeft = Offset(inset, inset)
            val rectSize = Size(w - stroke, h - stroke)
            val corner = CornerRadius(radius, radius)
            val span = w * 1.6f
            val x0 = -span + phase * (w + span * 2f)
            // 首尾同色，循环平移时不会出现断色
            val loopBrush = Brush.linearGradient(
                0f to Color(0xFF4D8DFF),
                0.33f to Color(0xFF40C9FF),
                0.66f to Color(0xFF8B5CF6),
                1f to Color(0xFF4D8DFF),
                start = Offset(x0, 0f),
                end = Offset(x0 + span, 0f),
                tileMode = TileMode.Clamp,
            )
            drawRoundRect(
                brush = loopBrush,
                topLeft = topLeft,
                size = rectSize,
                cornerRadius = corner,
                style = Stroke(width = stroke),
            )
        }
        Tx(text = text, color = Color.White, size = 16, bold = true, maxLines = 1)
    }
}

/** 四角圆点旋转加载器（2 秒一圈，匀速）。 */
@Composable
fun QuadDotLoader(color: Color, modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "quadDot")
    val angle by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(2000, easing = LinearEasing), RepeatMode.Restart),
        label = "angle",
    )
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        if (w <= 0f || h <= 0f) return@Canvas
        val side = minOf(w, h)
        val r = side * 0.17f
        val pad = r + 1f
        rotate(degrees = angle, pivot = Offset(w / 2f, h / 2f)) {
            drawCircle(color, r, Offset(pad, pad))
            drawCircle(color, r, Offset(w - pad, pad))
            drawCircle(color, r, Offset(pad, h - pad))
            drawCircle(color, r, Offset(w - pad, h - pad))
        }
    }
}

/** 不定进度条：一段 40% 宽的高亮块从左到右循环扫过。 */
@Composable
fun IndeterminateBar(color: Color, modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "indeterminate")
    val p by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1100, easing = LinearEasing), RepeatMode.Restart),
        label = "sweep",
    )
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val seg = w * 0.42f
        val x = -seg + p * (w + seg)
        drawRoundRect(
            color = color,
            topLeft = Offset(x, 0f),
            size = Size(seg, h),
            cornerRadius = CornerRadius(h / 2f, h / 2f),
        )
    }
}

/** 列表项进场：默认风格淡入 + 上移 18dp → 0，按 index 错开 40ms（最多 7 档），220ms 减速，无回弹；原生安卓风格列表直接出现（更流畅，省掉逐项动画开销）。 */
@Composable
fun EnterItem(
    index: Int,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    if (UiSettings.nativeStyle) {
        Box(modifier = modifier) { content() }
        return
    }
    val progress = remember { Animatable(0f) }
    val density = LocalDensity.current
    LaunchedEffect(Unit) {
        delay((index.coerceIn(0, 7)) * 40L)
        progress.animateTo(1f, tween(220, easing = decelEasing(1f)))
    }
    Box(
        modifier = modifier.graphicsLayer {
            alpha = progress.value
            translationY = with(density) { (18f * (1f - progress.value)).dp.toPx() }
        },
    ) {
        content()
    }
}

/** Folme 弹簧插值（与 Miuix 的 folmeSpring 公式一致）：damping 阻尼比，response 响应时间（秒）。 */
private fun <T> folmeSpring(damping: Float, response: Float, visibilityThreshold: T? = null): SpringSpec<T> {
    val angularFrequency = (2.0 * Math.PI / response).toFloat()
    val stiffness = angularFrequency * angularFrequency
    return spring(dampingRatio = damping, stiffness = stiffness, visibilityThreshold = visibilityThreshold)
}

/** Miuix Card 同款：squircle 超圆角表面 + 纯色填充，无发光、无多层阴影。 */
@Composable
private fun BxMiuixCard(
    cornerRadius: Dp,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Box(
        modifier = modifier.squircleSurface(
            // 透出 DialogScrim 已经模糊过的页面，不重复执行第二层全屏模糊。
            color = BxColors.dialogTop.copy(alpha = 0.72f),
            cornerRadius = cornerRadius,
        ),
    ) {
        content()
    }
}

/** 供弹窗背景渐进磨砂采样的页面捕获层（Android 13+ 才有，低版本为 null）。 */
val LocalDialogBackdrop = staticCompositionLocalOf<Backdrop?> { null }

/** 所有 BxDialog 的可见计数：没有弹窗时根布局不挂全屏录制层，避免空转。 */
internal object BxDialogRuntime {
    private var visibleCount by mutableStateOf(0)
    val hasVisibleDialogs: Boolean get() = visibleCount > 0

    fun onOpened() {
        visibleCount++
    }

    fun onClosed() {
        visibleCount = (visibleCount - 1).coerceAtLeast(0)
    }
}

private const val DIALOG_EXIT_MS = 210L
private const val DIALOG_ENTER_GUARD_MS = 430L
private const val DIALOG_MAX_BLUR_DP = 18f
/** 弹窗背景模糊半径的分档步长（dp）：进度动画只跨档时重建全屏模糊修饰符，避免每帧新建 */
private const val DIALOG_BLUR_STEP_DP = 3f

/**
 * 统一自定义 Dialog：Miuix Card（squircle 超圆角）+ Folme 弹簧入场（从屏幕中心 scale + 淡入），
 * 背景用 Miuix textureBlur 全屏均匀模糊，模糊强度跟随弹窗展开进度逐渐加强；Android 13+ 启用，
 * 低版本回退半透明遮罩。入场动画未结束时忽略点击；退场反向播放，动画结束才移除。
 * 无发光 / 多层阴影 / 色散折射。
 */
@Composable
fun BxDialog(
    title: String = "",
    onDismiss: () -> Unit,
    message: String? = null,
    messageSize: Int = 13,
    messageLineSpacingSp: Int = 3,
    positiveText: String? = null,
    onPositive: (() -> Unit)? = null,
    negativeText: String? = null,
    /** 点「取消/否定」按钮（退场动画走完后才回调，和 onPositive 一致的时机） */
    onNegative: (() -> Unit)? = null,
    dismissSignal: Int = 0,
    content: (@Composable () -> Unit)? = null,
) {
    // 原生安卓与 Miuix 共用透明磨砂窗口；计数用于按需开启根布局录制。
    DisposableEffect(Unit) {
        BxDialogRuntime.onOpened()
        onDispose { BxDialogRuntime.onClosed() }
    }
    val native = UiSettings.nativeStyle
    Dialog(
        onDismissRequest = { },
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnBackPress = false,
            dismissOnClickOutside = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        // 关闭系统 Dialog 窗口自带的暗化和窗口动画，统一由自定义遮罩 / 模糊接管
        val view = LocalView.current
        SideEffect {
            (view.parent as? DialogWindowProvider)?.window?.let { w ->
                w.setDimAmount(0f)
                w.setWindowAnimations(0)
            }
        }

        val backdrop = LocalDialogBackdrop.current
        val scope = rememberCoroutineScope()
        // 动画状态 remember 缓存，避免重组重建
        // 更柔和：阻尼 0.90 / 响应 0.40s，避免瞬间弹到脸上
        val enterSpring = remember {
            folmeSpring<Float>(damping = 0.90f, response = 0.40f, visibilityThreshold = 0.001f)
        }
        val exitFloatSpec = remember { tween<Float>(durationMillis = DIALOG_EXIT_MS.toInt(), easing = decelEasing(1.6f)) }

        var shown by remember { mutableStateOf(false) }
        var interactive by remember { mutableStateOf(false) }
        var dismissing by remember { mutableStateOf(false) }

        fun dismiss(force: Boolean = false, after: (() -> Unit)? = null) {
            if ((!interactive && !force) || dismissing) return
            dismissing = true
            interactive = false
            shown = false
            scope.launch {
                delay(DIALOG_EXIT_MS + 10L)
                onDismiss()
                after?.invoke()
            }
        }

        LaunchedEffect(Unit) {
            shown = true
            // 入场动画未完成时忽略新的点击事件，防止重复点击/重复打开
            delay(DIALOG_ENTER_GUARD_MS)
            if (!dismissing) interactive = true
        }
        // 返回键：同样走反向退场动画，动画结束才移除
        BackHandler(enabled = interactive) { dismiss() }
        // 业务主动请求关闭（例如清空下载历史）：同样走完整退场动画，动画结束才调用 onDismiss
        LaunchedEffect(dismissSignal) {
            if (dismissSignal > 0) dismiss(force = true)
        }

        // 从屏幕中心弹出：只做 scale + 透明度（无 Y 位移），Folme 弹簧入场，退场反向回到初值
        val scale by animateFloatAsState(
            targetValue = if (shown) 1f else 0.86f,
            animationSpec = if (shown) enterSpring else exitFloatSpec,
            label = "dialogScale",
        )
        val panelAlpha by animateFloatAsState(
            targetValue = if (shown) 1f else 0f,
            animationSpec = if (shown) tween(210, easing = decelEasing(1.2f)) else exitFloatSpec,
            label = "dialogPanelAlpha",
        )
        // 模糊强度与弹窗动画同步：入场弹簧、退场 tween；动画结束停在固定值，不再更新
        val blurProgress = animateFloatAsState(
            targetValue = if (shown) 1f else 0f,
            animationSpec = if (shown) enterSpring else exitFloatSpec,
            label = "dialogBlur",
        )

        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(interactive) {
                    if (!interactive) {
                        awaitPointerEventScope {
                            while (true) {
                                awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
                            }
                        }
                    }
                }
                .clickFlat(enabled = interactive) { dismiss() },
            contentAlignment = Alignment.Center,
        ) {
            // 背景：渐进磨砂 + 暗化遮罩；单独子组件读取进度，只重组这一小层
            DialogScrim(backdrop = backdrop, progress = blurProgress)

            if (native) {
                // Material 3 内容排版 + 半透明表面；底下是同一个高斯模糊层。
                Box(
                    modifier = Modifier
                        .padding(horizontal = 24.dp)
                        .widthIn(max = 560.dp)
                        .fillMaxWidth()
                        .graphicsLayer {
                            scaleX = scale
                            scaleY = scale
                            alpha = panelAlpha
                        }
                        .clip(RoundedCornerShape(28.dp))
                        .background(BxNativePalette.scheme.surfaceContainerHigh.copy(alpha = 0.74f))
                        .clickFlat { },
                ) {
                    NativeDialogContent(
                        title = title,
                        message = message,
                        messageLineSpacingSp = messageLineSpacingSp,
                        positiveText = positiveText,
                        onPositive = { dismiss { onPositive?.invoke() } },
                        negativeText = negativeText,
                        onNegative = { dismiss { onNegative?.invoke() } },
                        content = content,
                    )
                }
            } else {
            // Miuix 卡片：squircle 超圆角半透明表面，无发光 / 无多层阴影 / 无描边
            BxMiuixCard(
                modifier = Modifier
                    .padding(horizontal = 34.dp)
                    .widthIn(max = 360.dp)
                    .fillMaxWidth()
                    .graphicsLayer {
                        scaleX = scale
                        scaleY = scale
                        alpha = panelAlpha
                    }
                    .clickFlat { },
                cornerRadius = 28.dp,
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 18.dp, top = 16.dp, end = 18.dp, bottom = 12.dp),
                ) {
                    if (title.isNotEmpty()) {
                        Tx(text = title, color = BxColors.text, size = 16, bold = true)
                    }
                    if (!message.isNullOrEmpty()) {
                        Tx(
                            text = message,
                            color = BxColors.text2,
                            size = messageSize,
                            lineSpacingSp = messageLineSpacingSp,
                            modifier = Modifier.padding(top = 8.dp),
                        )
                    }
                    if (content != null) {
                        Box(modifier = Modifier.padding(top = 10.dp)) { content() }
                    }
                    if (!negativeText.isNullOrEmpty() || !positiveText.isNullOrEmpty()) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                            horizontalArrangement = androidx.compose.foundation.layout.Arrangement.End,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (!negativeText.isNullOrEmpty()) {
                                BxGhostButton(
                                    text = negativeText!!,
                                    modifier = Modifier.defaultMinSize(minWidth = 84.dp),
                                    onClick = { dismiss { onNegative?.invoke() } },
                                )
                            }
                            if (!negativeText.isNullOrEmpty() && !positiveText.isNullOrEmpty()) {
                                Spacer(Modifier.width(10.dp))
                            }
                            if (!positiveText.isNullOrEmpty()) {
                                BxPrimaryButton(
                                    text = positiveText!!,
                                    modifier = Modifier.defaultMinSize(minWidth = 96.dp),
                                    onClick = { dismiss { onPositive?.invoke() } },
                                )
                            }
                        }
                    }
                }
            }
            }
        }
    }
}

/**
 * 原生安卓对话框的 Material 3 内容；窗口、磨砂背景与进退场统一由 BxDialog 负责。
 */
@Composable
private fun NativeDialogContent(
    title: String,
    message: String?,
    messageLineSpacingSp: Int,
    positiveText: String?,
    onPositive: () -> Unit,
    negativeText: String?,
    onNegative: () -> Unit,
    content: (@Composable () -> Unit)?,
) {
    val s = BxNativePalette.scheme
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 24.dp, bottom = if (negativeText.isNullOrEmpty() && positiveText.isNullOrEmpty()) 24.dp else 12.dp),
    ) {
        if (title.isNotEmpty()) {
            M3Text(
                text = title,
                color = s.onSurface,
                style = MaterialTheme.typography.headlineSmall,
                modifier = Modifier.padding(horizontal = 24.dp),
            )
        }
        if (!message.isNullOrEmpty() || content != null) {
            Column(
                modifier = Modifier
                    .padding(horizontal = 24.dp)
                    .padding(top = if (title.isNotEmpty()) 16.dp else 0.dp),
            ) {
                if (!message.isNullOrEmpty()) {
                    M3Text(
                        text = message,
                        color = s.onSurfaceVariant,
                        style = MaterialTheme.typography.bodyMedium.copy(lineHeight = (14 + messageLineSpacingSp).sp),
                    )
                }
                if (content != null) {
                    Box(modifier = Modifier.padding(top = if (!message.isNullOrEmpty()) 12.dp else 0.dp)) {
                        content()
                    }
                }
            }
        }
        if (!negativeText.isNullOrEmpty() || !positiveText.isNullOrEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 24.dp, top = 12.dp, end = 16.dp, bottom = 12.dp),
                horizontalArrangement = androidx.compose.foundation.layout.Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (!negativeText.isNullOrEmpty()) {
                    TextButton(
                        onClick = onNegative,
                        colors = ButtonDefaults.textButtonColors(contentColor = s.primary),
                    ) {
                        M3Text(text = negativeText, style = MaterialTheme.typography.labelLarge)
                    }
                }
                if (!negativeText.isNullOrEmpty() && !positiveText.isNullOrEmpty()) {
                    Spacer(Modifier.width(8.dp))
                }
                if (!positiveText.isNullOrEmpty()) {
                    TextButton(
                        onClick = onPositive,
                        colors = ButtonDefaults.textButtonColors(contentColor = s.primary),
                    ) {
                        M3Text(text = positiveText, style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
        }
    }
}

/** 弹窗背景层：Android 13+ 渐进磨砂（强度随动画进度），低版本半透遮罩。 */
@Composable
private fun DialogScrim(backdrop: Backdrop?, progress: State<Float>) {
    Box(modifier = Modifier.fillMaxSize()) {
        if (backdrop != null) {
            // 正常（均匀）模糊：全屏同一强度，随弹窗展开逐渐加强；保留原模糊半径与遮罩强度。
            // 冷启动优化：模糊半径按 3dp 分档，只在跨档时重建 textureBlur 修饰符（原来动画期间每帧都新建一个全屏模糊节点）；
            // 暗化遮罩的透明度在 graphicsLayer 绘制阶段才读进度，逐帧只重绘不重组。
            val blurBucket by remember(backdrop, progress) {
                derivedStateOf {
                    val p = progress.value.coerceIn(0f, 1f)
                    if (p <= 0.001f) 0 else ceil(DIALOG_MAX_BLUR_DP * p / DIALOG_BLUR_STEP_DP).toInt()
                }
            }
            val blurModifier = remember(backdrop, blurBucket) {
                if (blurBucket <= 0) {
                    Modifier
                } else {
                    Modifier.textureBlur(
                        backdrop = backdrop,
                        shape = RectangleShape,
                        blurRadius = (blurBucket * DIALOG_BLUR_STEP_DP).coerceAtMost(DIALOG_MAX_BLUR_DP),
                        noiseCoefficient = 0f,
                        enabled = true,
                    )
                }
            }
            Box(modifier = Modifier.fillMaxSize().then(blurModifier))
            // 暗化遮罩（无额外发光/折射）
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer { alpha = 0.36f * progress.value.coerceIn(0f, 1f) }
                    .background(Color.Black),
            )
        } else {
            // Android 13 以下：回退半透明遮罩
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer { alpha = 0.58f * progress.value.coerceIn(0f, 1f) }
                    .background(Color.Black),
            )
        }
    }
}

val cardInside = PaddingValues(14.dp)

private val unusedDialogHeightHelper = 0