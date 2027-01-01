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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.foundation.text.BasicText
import kotlinx.coroutines.delay
import kotlin.math.pow

/** 旧版原生界面沿用的暗色配色（app/src/main/res/values/colors.xml）。 */
object BxColors {
    // Miuix / HyperOS 深色配色：纯黑背景 + 深灰填充卡片，全程无描边
    val bg = Color(0xFF000000)
    val surface = Color(0xFF1C1C1E)
    val surface2 = Color(0xFF2C2C2E)
    val stroke = Color(0xFF393939) // 仅用作分隔线
    val text = Color(0xFFF2F2F2)
    val text2 = Color(0xFFAEAEB2)
    val hint = Color(0xFF7C7C80)
    val primary = Color(0xFF3482FF)
    val ok = Color(0xFF34D399)
    val warn = Color(0xFFFBBF24)
    val err = Color(0xFFF2555A)

    val buttonBg = Color(0xFF2C2C2E)
    val buttonStroke = Color(0xFF393939)
    val track = Color(0xFF333336)
    val inputFocusBg = Color(0xFF3A3A3C)
    val chipActiveBg = Color(0xFF2B3B54)
    val ghostBg = Color(0xFF2C2C2E)
    val dialogTop = Color(0xFF1C1C1E)
    val dialogBottom = Color(0xFF1C1C1E)
    val dialogStroke = Color(0xFF393939)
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

/** 无涟漪点击。 */
@Composable
fun Modifier.clickFlat(enabled: Boolean = true, onClick: () -> Unit): Modifier {
    val interaction = remember { MutableInteractionSource() }
    return this.clickable(
        interactionSource = interaction,
        indication = null,
        enabled = enabled,
        onClick = onClick,
    )
}

/** 按压反馈：按下缩到 0.95（90ms），松手回到 1（180ms），无过冲。 */
@Composable
fun Modifier.pressClickable(enabled: Boolean = true, onClick: () -> Unit): Modifier {
    val interaction = remember { MutableInteractionSource() }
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

/** 次要按钮：Miuix 风格，灰色填充 + 16dp 圆角，无描边。 */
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
    val shape = RoundedCornerShape(corner)
    Box(
        modifier = modifier
            .height(height)
            .pressClickable(enabled = enabled, onClick = onClick)
            .clip(shape)
            .background(BxColors.buttonBg)
            .padding(horizontal = paddingH),
        contentAlignment = Alignment.Center,
    ) {
        Tx(
            text = text,
            color = if (enabled) tint else tint.copy(alpha = 0.4f),
            size = fontSize,
            bold = bold,
            maxLines = 1,
        )
    }
}

/** 主按钮（bg_btn_primary）。 */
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
    val shape = RoundedCornerShape(corner)
    Box(
        modifier = modifier
            .height(height)
            .pressClickable(enabled = enabled, onClick = onClick)
            .clip(shape)
            .background(if (enabled) BxColors.primary else BxColors.primary.copy(alpha = 0.32f))
            .padding(horizontal = paddingH),
        contentAlignment = Alignment.Center,
    ) {
        Tx(
            text = text,
            color = Color.White.copy(alpha = if (enabled) 1f else 0.55f),
            size = fontSize,
            bold = true,
            maxLines = 1,
        )
    }
}

/** 弹窗次要按钮（bg_btn_ghost）。 */
@Composable
fun BxGhostButton(
    text: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(16.dp)
    Box(
        modifier = modifier
            .height(42.dp)
            .pressClickable(onClick = onClick)
            .clip(shape)
            .background(BxColors.ghostBg)
            .padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center,
    ) {
        Tx(text = text, color = BxColors.text2, size = 14, maxLines = 1)
    }
}

/** Miuix 风格开关：深灰轨道 + 白色圆点，切换时轨道变色、圆点 180ms 位移；enabled=false 时置灰不可点。 */
@Composable
fun BxSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val thumbOffset by animateDpAsState(
        targetValue = if (checked) 20.dp else 0.dp,
        animationSpec = tween(180, easing = decelEasing(1.6f)),
        label = "switchThumb",
    )
    val trackColor by animateColorAsState(
        targetValue = if (checked) BxColors.primary else BxColors.track,
        animationSpec = tween(180),
        label = "switchTrack",
    )
    Box(
        modifier = modifier
            .graphicsLayer { alpha = if (enabled) 1f else 0.4f }
            .size(width = 50.dp, height = 30.dp)
            .clip(RoundedCornerShape(15.dp))
            .background(trackColor)
            .pressClickable(enabled = enabled) { onCheckedChange(!checked) },
        contentAlignment = Alignment.CenterStart,
    ) {
        Box(
            modifier = Modifier
                .padding(start = 2.dp)
                .offset(x = thumbOffset)
                .size(26.dp)
                .clip(CircleShape)
                .background(Color.White),
        )
    }
}

/** 输入框：Miuix 风格，灰色填充 + 16dp 圆角，无描边，聚焦时底色提亮。 */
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
    val shape = RoundedCornerShape(16.dp)
    val bg = if (focused) BxColors.inputFocusBg else BxColors.surface2
    var base = modifier
    if (height != null) base = base.then(Modifier.height(height))
    if (minHeight != null) base = base.then(Modifier.defaultMinSize(minHeight = minHeight))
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
            drawRoundRect(
                color = if (pressed) Color(0xFF22335C) else Color(0xFF182340),
                topLeft = topLeft,
                size = rectSize,
                cornerRadius = corner,
            )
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

/** 列表项进场：淡入 + 上移 18dp → 0，按 index 错开 40ms（最多 7 档），220ms 减速，无回弹。 */
@Composable
fun EnterItem(
    index: Int,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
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
        modifier = modifier.squircleSurface(color = BxColors.dialogTop, cornerRadius = cornerRadius),
    ) {
        content()
    }
}

/** 供弹窗背景渐进磨砂采样的页面捕获层（Android 13+ 才有，低版本为 null）。 */
val LocalDialogBackdrop = staticCompositionLocalOf<Backdrop?> { null }

private const val DIALOG_EXIT_MS = 210L
private const val DIALOG_ENTER_GUARD_MS = 430L
private const val DIALOG_MAX_BLUR_DP = 18f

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

            // Miuix 卡片：squircle 超圆角，深色纯色填充，无发光 / 无多层阴影 / 无描边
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

/** 弹窗背景层：Android 13+ 渐进磨砂（强度随动画进度），低版本半透遮罩。 */
@Composable
private fun DialogScrim(backdrop: Backdrop?, progress: State<Float>) {
    val p = progress.value.coerceIn(0f, 1f)
    Box(modifier = Modifier.fillMaxSize()) {
        if (backdrop != null) {
            // 正常（均匀）模糊：全屏同一强度，随弹窗展开逐渐加强；保留原模糊半径与遮罩强度
            val blurModifier = remember(backdrop, p) {
                if (p <= 0.001f) {
                    Modifier
                } else {
                    Modifier.textureBlur(
                        backdrop = backdrop,
                        shape = RectangleShape,
                        blurRadius = DIALOG_MAX_BLUR_DP * p,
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
                    .graphicsLayer { alpha = 0.36f * p }
                    .background(Color.Black),
            )
        } else {
            // Android 13 以下：回退半透明遮罩
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer { alpha = 0.58f * p }
                    .background(Color.Black),
            )
        }
    }
}

val cardInside = PaddingValues(14.dp)

private val unusedDialogHeightHelper = 0