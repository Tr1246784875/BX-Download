package com.bxdownload.compose

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

/**
 * 流畅展开 / 收起容器（关于页 → 设置 → 液态玻璃展开两个子开关用）：
 * - 进度由 Animatable 驱动，只在 layout（高度）与 graphicsLayer（透明度 / 位移）里读取，
 *   动画期间不重组、不重建子项，不会像逐帧 expandVertically 那样触发内容重组；
 * - 高度跟随进度裁切（clipToBounds），完全收起后子内容不参与组合（也不留语义节点）；
 * - 默认液态玻璃风格：阻尼 1.0 的弹簧（无回弹，跟手顺滑）；原生安卓风格：Material 3 强调减速 / 加速曲线。
 */
@Composable
fun SmoothExpand(
    visible: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val native = UiSettings.nativeStyle
    var composed by remember { mutableStateOf(visible) }
    val progress = remember { Animatable(if (visible) 1f else 0f) }
    LaunchedEffect(visible) {
        if (visible) {
            composed = true
            progress.animateTo(
                targetValue = 1f,
                animationSpec = if (native) {
                    tween(durationMillis = 300, easing = M3EmphasizedDecelerate)
                } else {
                    spring(dampingRatio = 1f, stiffness = 520f, visibilityThreshold = 0.001f)
                },
            )
        } else {
            progress.animateTo(
                targetValue = 0f,
                animationSpec = if (native) {
                    tween(durationMillis = 200, easing = M3EmphasizedAccelerate)
                } else {
                    tween(durationMillis = 200, easing = decelEasing(1.5f))
                },
            )
            composed = false
        }
    }
    if (!composed) return
    Layout(
        modifier = modifier.clipToBounds(),
        content = {
            Box(
                modifier = Modifier.graphicsLayer {
                    val p = progress.value.coerceIn(0f, 1f)
                    alpha = p
                    // 轻微上滑淡入（只在绘制阶段读进度，逐帧不重组）
                    translationY = (1f - p) * 6.dp.toPx()
                },
            ) { content() }
        },
    ) { measurables, constraints ->
        val p = progress.value.coerceIn(0f, 1f)
        val placeable = measurables.first().measure(
            constraints.copy(minHeight = 0, maxHeight = Constraints.Infinity),
        )
        val height = (placeable.height * p).roundToInt().coerceIn(0, placeable.height)
        layout(placeable.width, height) {
            placeable.placeRelative(0, 0)
        }
    }
}
