// Adapted from Kyant0/AndroidLiquidGlass — https://github.com/Kyant0/AndroidLiquidGlass (Apache 2.0).
// Mirrored from compose-miuix-ui example and KernelSU.

package com.bxdownload.compose.glassbar

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.spring
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.runtime.mutableStateOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import io.github.suqi8.coui.kmp.blur.RuntimeShader
import io.github.suqi8.coui.kmp.blur.asBrush
import io.github.suqi8.coui.kmp.blur.isRuntimeShaderSupported

internal class InteractiveHighlight(
    private val animationScope: CoroutineScope,
    private val position: (size: Size, offset: Offset) -> Offset = { _, offset -> offset },
    private val radius: (size: Size) -> Float = { it.minDimension * 1.2f },
    /** 高光强度倍率；禁用态按钮保留按压形变动效，但把白色高光收弱一些。 */
    private val spotlightAlpha: Float = 1f,
) {
    private val pressProgressAnimationSpec = spring(0.5f, 300f, 0.001f)
    private val positionAnimationSpec = spring(0.5f, 300f, Offset.VisibilityThreshold)
    private val pressProgressAnimation = Animatable(0f, 0.001f)
    private val positionAnimation = Animatable(Offset.Zero, Offset.VectorConverter, Offset.VisibilityThreshold)
    private val currentPosition = mutableStateOf(Offset.Zero)
    private var pressJob: Job? = null
    private var positionJob: Job? = null
    private var startPosition = Offset.Zero
    private val spotShader = if (isRuntimeShaderSupported()) RuntimeShader(SPOT_SHADER) else null

    val pressProgress: Float get() = pressProgressAnimation.value
    val offset: Offset get() = currentPosition.value - startPosition

    val modifier: Modifier = Modifier.drawWithContent {
        val progress = pressProgressAnimation.value
        if (progress > 0f && spotlightAlpha > 0f) {
            drawRect(Color.White.copy(alpha = 0.06f * progress * spotlightAlpha), blendMode = BlendMode.Plus)
            val rawPosition = position(size, currentPosition.value)
            val center = Offset(rawPosition.x.coerceIn(0f, size.width), rawPosition.y.coerceIn(0f, size.height))
            val spotRadius = radius(size).coerceAtLeast(1f)
            val spotColor = Color.White.copy(alpha = 0.12f * progress * spotlightAlpha)
            if (spotShader != null) {
                spotShader.setColorUniform("color", spotColor)
                spotShader.setFloatUniform("radius", spotRadius)
                spotShader.setFloatUniform("position", center.x, center.y)
                drawRect(spotShader.asBrush(), blendMode = BlendMode.Plus)
            } else {
                drawRect(
                    brush = Brush.radialGradient(
                        0f to spotColor,
                        0.5f to spotColor,
                        1f to Color.Transparent,
                        center = center,
                        radius = spotRadius,
                    ),
                    blendMode = BlendMode.Plus,
                )
            }
        }
        drawContent()
    }

    val gestureModifier: Modifier = Modifier.pointerInput(animationScope) {
        inspectDragGestures(
            onDragStart = { down ->
                startPosition = down.position
                currentPosition.value = down.position
                pressJob?.cancel()
                positionJob?.cancel()
                pressJob = animationScope.launch {
                    pressProgressAnimation.animateTo(1f, pressProgressAnimationSpec)
                }
            },
            onDragEnd = { release() },
            onDragCancel = { release() },
        ) { change, _ ->
            // 跟手时直接写状态，不再为每个 move 事件创建协程。
            currentPosition.value = change.position
        }
    }

    private fun release() {
        pressJob?.cancel()
        positionJob?.cancel()
        pressJob = animationScope.launch {
            pressProgressAnimation.animateTo(0f, pressProgressAnimationSpec)
        }
        positionJob = animationScope.launch {
            positionAnimation.snapTo(currentPosition.value)
            positionAnimation.animateTo(startPosition, positionAnimationSpec) {
                currentPosition.value = value
            }
        }
    }
}

private const val SPOT_SHADER = """
    layout(color) uniform half4 color;
    uniform float radius;
    uniform float2 position;

    half4 main(float2 coord) {
        float dist = distance(coord, position);
        float intensity = smoothstep(radius, radius * 0.5, dist);
        return color * intensity;
    }
"""
