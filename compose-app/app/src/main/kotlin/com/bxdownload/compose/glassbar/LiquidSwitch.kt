// Liquid glass switch ported from Kyant0/AndroidLiquidGlass
// (catalog/components/LiquidToggle.kt, Apache 2.0) and adapted to BX下载's
// COUI 2.1.0 blur pipeline (drawBackdrop + glassbar lens/innerShadow).

package com.bxdownload.compose.glassbar

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.fastCoerceIn
import androidx.compose.ui.util.lerp
import com.bxdownload.compose.BxColors
import com.bxdownload.compose.decelEasing
import com.bxdownload.compose.isBlurEffectsSupported
import com.bxdownload.compose.pressClickable
import io.github.suqi8.coui.kmp.blur.blur
import io.github.suqi8.coui.kmp.blur.drawBackdrop
import io.github.suqi8.coui.kmp.blur.highlight.BloomStroke
import io.github.suqi8.coui.kmp.blur.highlight.Highlight
import io.github.suqi8.coui.kmp.blur.highlight.LightPosition
import io.github.suqi8.coui.kmp.blur.highlight.LightSource
import io.github.suqi8.coui.kmp.blur.layerBackdrop
import io.github.suqi8.coui.kmp.blur.rememberLayerBackdrop
import kotlinx.coroutines.flow.collectLatest

private val SwitchTrackWidth = 52.dp
private val SwitchTrackHeight = 24.dp
private val SwitchKnobWidth = 32.dp
private val SwitchKnobHeight = 20.dp
private val SwitchKnobPadding = 2.dp
private val SwitchDragWidth = 16.dp
private val SwitchTrackShape: Shape = RoundedCornerShape(12.dp)
private val SwitchKnobShape: Shape = RoundedCornerShape(10.dp)

/** 按下时玻璃圆点边缘的流光高光（官方 LiquidToggle 的 Highlight.Ambient，用 COUI BloomStroke 实现）。 */
private val switchSpecular = BloomStroke(
    color = Color.White.copy(alpha = 0.28f),
    innerBlurRadius = 1.5.dp,
    primaryLight = LightSource(
        position = LightPosition(0.5f, -0.6f, -0.1f),
        color = Color.White,
        intensity = 1f,
    ),
    secondaryLight = LightSource(
        position = LightPosition(0.5f, 0.8f, -0.5f),
        color = Color.White,
        intensity = 0.45f,
    ),
    dualPeak = true,
)

/**
 * 官方 LiquidToggle 同款液态玻璃开关：
 * - 静止：白色圆角滑块（blur 8dp + 轻落影），轨道在灰色与蓝色之间平滑过渡；
 * - 按下：滑块放大 1.5 倍、白色表面淡出，露出采样轨道层的流光玻璃（blur 渐退、lens 5→10dp + 色散、内阴影 + 边缘高光）；
 * - 可拖动：左右拖动时弹簧跟手，松手按最近一侧吸附回弹；轻点则切换开/关；
 * - Android 13 以下（无 RuntimeShader）回退为同尺寸的纯色胶囊 + 白色滑块。
 */
@Composable
fun LiquidSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    if (!isBlurEffectsSupported()) {
        PlainSwitch(checked = checked, onCheckedChange = onCheckedChange, modifier = modifier, enabled = enabled)
        return
    }

    val animationScope = rememberCoroutineScope()
    var didDrag by remember { mutableStateOf(false) }
    var fraction by remember { mutableFloatStateOf(if (checked) 1f else 0f) }
    val currentChecked by rememberUpdatedState(checked)
    val currentOnCheckedChange by rememberUpdatedState(onCheckedChange)
    val isLtr = androidx.compose.ui.platform.LocalLayoutDirection.current == androidx.compose.ui.unit.LayoutDirection.Ltr
    val dragWidthPx = with(androidx.compose.ui.platform.LocalDensity.current) { SwitchDragWidth.toPx() }

    val drag = remember(animationScope) {
        DampedDragAnimation(
            animationScope = animationScope,
            initialValue = fraction,
            valueRange = 0f..1f,
            visibilityThreshold = 0.001f,
            initialScale = 1f,
            pressedScale = 1.35f,
            onDragStarted = {},
            onDragStopped = {
                if (didDrag) {
                    val target = if (targetValue >= 0.5f) 1f else 0f
                    fraction = target
                    currentOnCheckedChange(target == 1f)
                    didDrag = false
                } else {
                    val target = if (currentChecked) 0f else 1f
                    fraction = target
                    currentOnCheckedChange(target == 1f)
                }
            },
            onDrag = { _, dragAmount ->
                if (!didDrag) didDrag = dragAmount.x != 0f
                val delta = dragAmount.x / dragWidthPx
                fraction = if (isLtr) (fraction + delta).fastCoerceIn(0f, 1f) else (fraction - delta).fastCoerceIn(0f, 1f)
            },
        )
    }
    LaunchedEffect(drag) {
        snapshotFlow { fraction }.collectLatest { value -> drag.updateValue(value) }
    }
    LaunchedEffect(checked) {
        val target = if (checked) 1f else 0f
        if (target != fraction) {
            fraction = target
            drag.animateToValue(target)
        }
    }

    // 轨道层：卡片底色背板 + 轨道胶囊。滑块按下时采样这一层并纵向拉伸，
    // 轨道色块在玻璃里被透镜弯折，形成官方 LiquidToggle 的“液体”形变。
    val trackBackdrop = rememberLayerBackdrop()

    Box(
        modifier = modifier
            .graphicsLayer { alpha = if (enabled) 1f else 0.4f }
            .then(
                if (enabled) Modifier.pointerInput(Unit) {
                    // 消费按下事件，避免外层可点击行（关于页整行可点）与开关本身重复切换
                    awaitEachGesture { awaitFirstDown(requireUnconsumed = false).consume() }
                } else Modifier
            )
            .semantics { role = Role.Switch }
            .size(SwitchTrackWidth, SwitchTrackHeight),
        contentAlignment = Alignment.CenterStart,
    ) {
        Box(
            Modifier
                .layerBackdrop(trackBackdrop)
                .drawBehind {
                    drawRect(BxColors.surface)
                    drawRoundRect(
                        color = lerp(BxColors.track, BxColors.primary, drag.value),
                        cornerRadius = CornerRadius(12.dp.toPx(), 12.dp.toPx()),
                    )
                }
                .size(SwitchTrackWidth, SwitchTrackHeight),
        )

        Box(
            Modifier
                .graphicsLayer {
                    val padding = SwitchKnobPadding.toPx()
                    val dragPx = SwitchDragWidth.toPx()
                    translationX = if (isLtr) lerp(padding, padding + dragPx, drag.value) else lerp(-padding, -(padding + dragPx), drag.value)
                }
                .dropShadow(
                    shape = SwitchKnobShape,
                    shadow = Shadow(radius = 3.dp, color = Color.Black, alpha = 0.16f),
                )
                .drawBackdrop(
                    backdrop = trackBackdrop,
                    shape = { SwitchKnobShape },
                    effects = {
                        val progress = drag.pressProgress
                        val blurRadius = 6.dp.toPx() * (1f - progress)
                        blur(blurRadius, blurRadius)
                        lens(
                            refractionHeight = 4.dp.toPx() * progress,
                            refractionAmount = 8.dp.toPx() * progress,
                            chromaticAberration = 0.5f,
                        )
                    },
                    highlight = {
                        Highlight(width = 0.8.dp, alpha = drag.pressProgress, style = switchSpecular)
                    },
                    layerBlock = {
                        scaleX = drag.scaleX
                        scaleY = drag.scaleY
                        val velocity = drag.velocity / 50f
                        scaleX /= 1f - (velocity * 0.75f).fastCoerceIn(-0.2f, 0.2f)
                        scaleY *= 1f - (velocity * 0.25f).fastCoerceIn(-0.2f, 0.2f)
                    },
                    onDrawSurface = {
                        drawRect(Color.White.copy(alpha = 1f - drag.pressProgress))
                    },
                )
                .innerShadow(shape = SwitchKnobShape) {
                    val progress = drag.pressProgress
                    InnerShadow(radius = 3.dp * progress, color = Color.Black.copy(alpha = 0.15f), alpha = progress)
                }
                .size(SwitchKnobWidth, SwitchKnobHeight),
        )

        // 整条轨道都是手势区：点轨道任意位置可切换，左右拖动跟手（官方 LiquidToggle 的 hit 区域在滑块上，这里扩到整轨）
        if (enabled) {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .then(drag.modifier),
            )
        }
    }
}

/** Android 13 以下：同尺寸纯色回退开关（原 Miuix 风格）。 */
@Composable
private fun PlainSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val thumbOffset by animateDpAsState(
        targetValue = if (checked) 18.dp else 2.dp,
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
            .semantics { role = Role.Switch }
            .size(SwitchTrackWidth, SwitchTrackHeight)
            .clip(SwitchTrackShape)
            .background(trackColor)
            .pressClickable(enabled = enabled) { onCheckedChange(!checked) },
        contentAlignment = Alignment.CenterStart,
    ) {
        Box(
            modifier = Modifier
                .offset(x = thumbOffset)
                .size(SwitchKnobWidth, SwitchKnobHeight)
                .clip(SwitchKnobShape)
                .background(Color.White),
        )
    }
}
