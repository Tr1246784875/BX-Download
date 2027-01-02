package com.bxdownload.compose

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.MutatePriority
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * BX下载 四页 Pager 的切换状态 —— 和「液态导航栏」同一套实现（原样沿用 MainPagerState / PagerNavigationSpring）：
 * - 点底栏 / 返回键 / 业务切页都走 [animateToPage]：用 [PagerNavigationSpringSpec] 弹簧（stiffness 322.2、
 *   阻尼比 ≈ 0.9 带轻微回弹、阈值 0.5px）逐帧 scrollBy 滚到目标页，手感和「液态导航栏」切页一致；
 * - 手指滑动直接交给 Compose 官方 HorizontalPager（跟手拖动、惯性衰减、弹簧吸附都是系统默认手感），
 *   滑动过半 currentPage 变化后由 [syncPage] 把高亮同步回底栏。
 */
@Stable
class BxPagerState(
    val pagerState: PagerState,
    private val coroutineScope: CoroutineScope,
) {
    var selectedPage by mutableIntStateOf(pagerState.currentPage)
        private set

    var isNavigating by mutableStateOf(false)
        private set

    private var navJob: Job? = null

    fun animateToPage(targetIndex: Int) {
        if (targetIndex == selectedPage) return
        navJob?.cancel()
        selectedPage = targetIndex
        isNavigating = true
        navJob = coroutineScope.launch {
            val myJob = coroutineContext.job
            try {
                // 原生安卓风格：Material 3 强调减速曲线滚动（无回弹）；默认风格：液态导航栏同款弹簧
                val spec: AnimationSpec<Float> = if (UiSettings.nativeStyle) {
                    tween(durationMillis = 320, easing = M3EmphasizedDecelerate)
                } else {
                    PagerNavigationSpringSpec
                }
                pagerState.springAnimateToPage(targetIndex, spec)
            } finally {
                if (navJob == myJob) {
                    isNavigating = false
                    if (pagerState.currentPage != targetIndex) selectedPage = pagerState.currentPage
                }
            }
        }
    }

    /** 手指滑动 Pager 后，把选中页同步回底栏高亮。 */
    fun syncPage() {
        if (!isNavigating && selectedPage != pagerState.currentPage) {
            selectedPage = pagerState.currentPage
        }
    }
}

private suspend fun PagerState.springAnimateToPage(target: Int, spec: AnimationSpec<Float>) {
    if (target !in 0 until pageCount) return
    var shouldSnapToTarget = false
    scroll(MutatePriority.UserInput) {
        val pageSize = layoutInfo.pageSize + layoutInfo.pageSpacing
        val distance = target - currentPage - currentPageOffsetFraction
        val scrollPixels = distance * pageSize
        if (abs(scrollPixels) <= 0.5f) return@scroll

        var consumedScroll = 0f
        var skipScroll = false
        Animatable(0f).animateTo(
            targetValue = scrollPixels,
            animationSpec = spec,
        ) {
            if (skipScroll) return@animateTo

            val delta = value - consumedScroll
            if (abs(delta) > 0.5f) {
                val consumed = scrollBy(delta)
                consumedScroll += consumed
                if (abs(delta - consumed) > 0.1f) {
                    shouldSnapToTarget = true
                    skipScroll = true
                }
            } else {
                consumedScroll = value
            }

            if (abs(velocity) < 0.1f && abs(scrollPixels - consumedScroll) < 1.0f) {
                skipScroll = true
            }
        }

        val remaining = scrollPixels - consumedScroll
        if (abs(remaining) > 0.5f) {
            scrollBy(remaining)
        }
    }

    if (shouldSnapToTarget || currentPage != target) {
        scrollToPage(target)
    }
}

/** 与「液态导航栏」PagerNavigationSpring.kt 完全相同的参数：stiffness 322.2，dampingRatio = 32.31 / (2*sqrt(322.2)) */
internal val PagerNavigationSpringSpec: SpringSpec<Float> = spring(
    stiffness = 322.2f,
    dampingRatio = 32.31f / (2f * kotlin.math.sqrt(322.2f)),
    visibilityThreshold = 0.5f,
)

/** 主页面横滑方向锁：越贴近竖直方向的滑动，越应交给页面里的列表，而不是误切主页面。 */
internal object MainPagerGesturePolicy {
    /** 允许偏离水平线约 26.6°；比系统默认仅靠横纵位移大小判断更严格。 */
    const val MAX_VERTICAL_TO_HORIZONTAL = 0.5f

    fun hasDirectionDelta(dx: Float, dy: Float, touchSlop: Float): Boolean =
        maxOf(abs(dx), abs(dy)) >= touchSlop

    fun isHorizontalIntent(dx: Float, dy: Float, touchSlop: Float): Boolean =
        abs(dx) >= touchSlop && abs(dy) <= abs(dx) * MAX_VERTICAL_TO_HORIZONTAL
}

@Stable
class MainPagerGestureState internal constructor() : NestedScrollConnection {
    var allowHorizontalScroll by mutableStateOf(false)
        internal set
    private var directionDecided = false
    private var gestureActive = false
    internal val hasDirectionDecision: Boolean get() = directionDecided

    internal fun beginGesture() {
        allowHorizontalScroll = false
        directionDecided = false
        gestureActive = true
    }

    internal fun decide(horizontal: Boolean) {
        allowHorizontalScroll = horizontal
        directionDecided = true
    }

    internal fun endGesture() {
        gestureActive = false
    }

    internal fun reset() {
        allowHorizontalScroll = false
        directionDecided = false
        gestureActive = false
    }

    override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
        // 官方 Pager 仍保持启用；这里只吃掉被判定为斜向/竖向手势的 x 分量。
        // y 分量原样保留，页面内 LazyColumn 的竖向滚动与嵌套滚动不受影响。
        return if (gestureActive && directionDecided && !allowHorizontalScroll) {
            Offset(available.x, 0f)
        } else {
            Offset.Zero
        }
    }
}

@Composable
internal fun rememberMainPagerGestureState(): MainPagerGestureState =
    remember { MainPagerGestureState() }

/**
 * 只判定手势方向，不自行平移或吸附 Pager，真正切页仍由官方 HorizontalPager 完成。
 * 每次按下重置本次方向，越过 touchSlop 后按角度决定；判定后整次手势不再反向解锁，
 * 避免先竖滑再横带时突然切页。通过 NestedScrollConnection 只拦截被拒绝手势的 x 位移，
 * 不动态切换 userScrollEnabled，因此正常横滑不会漏掉本次按下，松手惯性也不受影响。
 */
internal fun Modifier.mainPagerGestureGate(
    state: MainPagerGestureState,
    enabled: Boolean = true,
): Modifier = nestedScroll(state).pointerInput(state, enabled) {
    if (!enabled) {
        state.reset()
        return@pointerInput
    }
    val touchSlop = viewConfiguration.touchSlop
    awaitPointerEventScope {
        while (true) {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            state.beginGesture()
            var change = down
            while (change.pressed) {
                if (!state.hasDirectionDecision) {
                    val dx = change.position.x - down.position.x
                    val dy = change.position.y - down.position.y
                    if (MainPagerGesturePolicy.hasDirectionDelta(dx, dy, touchSlop)) {
                        state.decide(MainPagerGesturePolicy.isHorizontalIntent(dx, dy, touchSlop))
                    }
                }
                val event = awaitPointerEvent(PointerEventPass.Initial)
                change = event.changes.firstOrNull { it.id == down.id } ?: break
            }
            state.endGesture()
        }
    }
}

@Composable
fun rememberBxPagerState(
    pagerState: PagerState,
    coroutineScope: CoroutineScope = rememberCoroutineScope(),
): BxPagerState =
    remember(pagerState, coroutineScope) { BxPagerState(pagerState, coroutineScope) }
