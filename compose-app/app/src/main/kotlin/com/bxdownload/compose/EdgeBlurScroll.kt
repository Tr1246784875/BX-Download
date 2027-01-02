package com.bxdownload.compose

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.blur.BlurRadiusSpec
import androidx.compose.ui.graphics.blur.BlurStop
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.dp

/**
 * 列表顶部渐进模糊容器（Compose 1.13 渐进模糊，全屏顶栏悬浮方案）：
 * - 只模糊列表顶部 128dp（覆盖状态栏 + 下移加大后的悬浮顶栏），其余区域保持清晰；底部不再模糊；
 * - 只对列表内容本身做 blur（不使用 backdrop、不叠多层模糊、不截图）；
 * - Android 13+ 使用 BlurRadiusSpec.verticalGradient + BlurStop（RuntimeShader），
 *   stop 的 fraction 由层高度按固定 dp 折算，屏幕再高边缘模糊区也不会变宽；
 * - 列表停在顶部（offset=0）时顶部区域没有内容可模糊，直接不挂 blur 层，省掉静止时的整屏着色器开销；
 * - 低于 Android 13 回退为顶部 128dp 纯色 alpha 渐变淡出（不执行任何模糊逻辑）。
 */
@Composable
fun EdgeBlurLazyColumn(
    state: LazyListState,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    // 空间渐变模糊需要 Android 13（API 33）+ RuntimeShader；低版本完全不挂 blur 修饰符
    val blurSupported = remember { isBlurEffectsSupported() }
    // 关于页「渐进模糊」开关：关掉后列表不挂任何渐变/模糊层；原生安卓风格不启用渐进模糊（顶栏为不透明纯色，不挂模糊层）
    val edgeBlurOn = UiSettings.edgeBlur && !UiSettings.nativeStyle
    // 只在列表离开顶部后才启用顶部模糊：静止在顶部时省去整屏着色器 pass
    val scrolled by remember { derivedStateOf { state.firstVisibleItemScrollOffset > 0 } }
    val blurModifier = remember(blurSupported) {
        Modifier.blur {
            val h = size.height.value.coerceAtLeast(1f)
            val topF = (128f / h).coerceIn(0.02f, 0.55f)
            blurRadiusSpec = BlurRadiusSpec.verticalGradient(
                stops = listOf(
                    BlurStop(0f, 14.dp),
                    BlurStop(topF * 0.62f, 9.dp),
                    BlurStop(topF, 0.dp),
                    BlurStop(1f, 0.dp),
                ),
            )
            edgeTreatment = BlurredEdgeTreatment.Unbounded
        }
    }
    val listModifier = if (blurSupported && scrolled && edgeBlurOn) {
        Modifier.fillMaxSize().then(blurModifier)
    } else {
        Modifier.fillMaxSize()
    }
    // 全屏列表：顶部为状态栏 + 悬浮顶栏（52dp 标题行 + 24dp/4dp 边距 + 4dp 呼吸 = 84dp）留出空间
    val density = LocalDensity.current
    val layoutDir = LocalLayoutDirection.current
    val statusTop = with(density) { WindowInsets.statusBars.getTop(this).toDp() }
    val navBottom = with(density) { WindowInsets.navigationBars.getBottom(this).toDp() }
    // 原生安卓风格顶栏更紧凑（约 62dp），默认液态玻璃顶栏 84dp，列表顶部留白跟随顶栏高度
    val topSpace = if (UiSettings.nativeStyle) 62.dp else 84.dp
    val effectivePadding = PaddingValues(
        start = contentPadding.calculateStartPadding(layoutDir),
        top = contentPadding.calculateTopPadding() + statusTop + topSpace,
        end = contentPadding.calculateEndPadding(layoutDir),
        bottom = contentPadding.calculateBottomPadding() + navBottom,
    )
    Box(modifier = modifier.fillMaxSize()) {
        LazyColumn(
            state = state,
            contentPadding = effectivePadding,
            modifier = listModifier,
        ) {
            item {
                Column(modifier = Modifier.fillMaxWidth(), content = content)
            }
        }
        if (!blurSupported && edgeBlurOn) {
            // 低版本回退：仅顶部 128dp 透明度渐变淡出，纯绘制、无模糊
            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .height(128.dp)
                    .background(
                        Brush.verticalGradient(
                            listOf(BxColors.bg, Color.Transparent),
                        ),
                    ),
            )
        }
    }
}