package com.bxdownload.compose

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.blur.BlendColorEntry
import top.yukonga.miuix.kmp.blur.BlurBlendMode
import top.yukonga.miuix.kmp.blur.BlurColors
import top.yukonga.miuix.kmp.blur.LayerBackdrop
import top.yukonga.miuix.kmp.blur.textureBlur
import top.yukonga.miuix.kmp.material.GlassEdgeStrokes
import top.yukonga.miuix.kmp.material.edgeStroke
import top.yukonga.miuix.kmp.squircle.squircleClip
import kotlin.math.roundToInt

/**
 * 底部悬浮胶囊 · 液态玻璃导航（Miuix 实现，极致性能约束版）
 *
 * 性能要点（强制约束）：
 * 1. 仅 Android 13（API 33）且支持 RuntimeShader 时启用 Miuix `textureBlur`，模糊半径固定 18dp（16~20dp 区间）；
 *    `backdrop` 只覆盖底栏高度对应的底部条带（NavCaptureHeight），绝不录制整屏。
 *    低版本（< 33）直接走半透明纯色胶囊分支：不创建 backdrop、不挂 layerBackdrop、不调用任何 blur API。
 * 2. 只保留「基础磨砂 + 边缘高光（Miuix edgeStroke）」：无 AGSL 折射/色散/lens/多层偏移；noiseCoefficient=0 关闭噪声着色器。
 * 3. 滑块位置：拖拽时用同步 float 状态跟手；切换标签 / 松手时由单个 Job + Animatable 弹簧（带轻微回弹）
 *    驱动位置并在结束时精确落在槽位，避免旧版每帧 launch snapTo 与松手动画竞争导致停在半路。
 *    位置只在 graphicsLayer（draw/layer 阶段）读取 → 每帧只改 RenderNode 的 translationX，不触发重组、
 *    不重绘列表；静止时协程退出，0 帧刷新。
 * 4. 固定尺寸（高 64dp / 左右边距 16dp / 底边距 12dp）；形状、BlurColors、标签数据、手势状态全部 remember 缓存，
 *    拖拽过程中的临时状态用 mutableFloatStateOf，不读写 Snapshot State 以外的全局状态。
 * 5. < 33：半透明纯色胶囊，完全不执行模糊逻辑。
 * 6. Squircle 裁剪走 Miuix `squircleClip`：纯胶囊形状命中其 CapsuleLayerBlock（shape + clip=true +
 *    CompositingStrategy.Auto），直接由 RenderNode 轮廓裁剪，无离屏 buffer、无离屏多次合成、无 shader pass。
 * 7. 禁止：嵌套 blur（指示器/文字上不叠第二层模糊）、实时截图（PixelCopy/不断 record 全屏）、多余动画修饰。
 */

// 布局常量：外部（MainActivity 的 backdrop 捕获条带）也复用同一组尺寸，保证采样区域与胶囊一致
internal val NavBarHeight = 64.dp
internal val NavHorizontalMargin = 16.dp
internal val NavBottomMargin = 12.dp

/**
 * layerBackdrop 捕获条带：底栏高度 + 上下各 20dp 的模糊采样 padding（18dp 模糊半径足够覆盖边缘），
 * 只在屏幕底部这一条带内采样，宽度为屏宽、高度约 104dp，不是全屏捕获。
 */
internal val NavCapturePad = 20.dp
internal val NavCaptureHeight = NavBarHeight + NavCapturePad * 2

/** 模糊半径（dp），按需求固定在 16~20dp 区间。 */
private const val NavBlurRadiusDp = 18f

private val NavSelectedColor = Color(0xFF3D8BFF)
private val NavUnselectedColor = Color(0xFFEDEDEF)
private val NavFallbackGlassColor = Color(0xE61C1C1E)
private val NavIndicatorColor = Color(0x24FFFFFF)

private val NavLabels = listOf("链接", "网盘", "下载", "关于")
private val NavIcons = listOf(
    R.drawable.ic_tab_link,
    R.drawable.ic_tab_cloud,
    R.drawable.ic_tab_download,
    R.drawable.ic_tab_about,
)
private val NavCount = NavLabels.size
private val NavMaxIndex = NavCount - 1

/**
 * Folme 风格弹簧：重阻尼、带轻微回弹；visibilityThreshold=0.5f 让弹簧提前收敛（减少动画帧数）。
 * 只在切换标签 / 拖拽松手吸附时启动，静止后协程退出，不再刷新帧。
 */
private val FolmeNavSpring = spring<Float>(
    dampingRatio = 0.82f,
    stiffness = 380f,
    visibilityThreshold = 0.5f,
)

@Composable
fun LiquidGlassNavBar(
    currentTab: Int,
    onSelectTab: (Int) -> Unit,
    backdrop: LayerBackdrop?,
    blurSupported: Boolean,
    modifier: Modifier = Modifier,
) {
    // 回调用 rememberUpdatedState 包一层：父级重组换 lambda 不会让底栏无故重组；
    // pointerInput 的协程不会随 currentTab 重组，必须用最新值，避免拖拽结束用旧 tab 判断导致切错页 / 滑块残留
    val selectTab by rememberUpdatedState(onSelectTab)
    val latestTab by rememberUpdatedState(currentTab)

    val density = LocalDensity.current
    val scope = rememberCoroutineScope()

    // 缓存所有固定对象，避免每次重组新建
    val shape = remember { RoundedCornerShape(NavBarHeight / 2) }
    val indicatorShape = remember { RoundedCornerShape(26.dp) }
    val blurColors = remember {
        BlurColors(
            blendColors = listOf(BlendColorEntry(Color(0x14FFFFFF), BlurBlendMode.SrcOver)),
            brightness = 0f,
            contrast = 1f,
            saturation = 1f,
        )
    }
    val edgeStroke = remember { GlassEdgeStrokes.MiddleLight }

    var barWidthPx by remember { mutableFloatStateOf(0f) }
    // 滑块视觉位置：只被 graphicsLayer 读取（动画 / 拖拽每帧都不触发重组）。
    // 拖拽用同步写 dragLeft；动画用单 job + Animatable 驱动 indicatorPos，避免旧版每帧 launch snapTo 的排队竞争。
    var indicatorPos by remember { mutableFloatStateOf(0f) }
    var dragLeft by remember { mutableFloatStateOf(0f) }
    var dragging by remember { mutableStateOf(false) }
    var initialized by remember { mutableStateOf(false) }
    var animJob by remember { mutableStateOf<Job?>(null) }
    val indicatorAnim = remember { Animatable(0f) }
    var dragStartLeft by remember { mutableFloatStateOf(0f) }
    var dragTotal by remember { mutableFloatStateOf(0f) }
    var dragMoved by remember { mutableStateOf(false) }
    // 拖拽时图标高亮跟随滑块最近槽位，保证滑块位置与图标变色一致
    var dragHoverTab by remember { mutableIntStateOf(currentTab) }

    val padPx = with(density) { 4.dp.toPx() }
    fun tabWidthPx() = barWidthPx / NavCount.toFloat()
    fun indicatorLeftFor(index: Int) = index * tabWidthPx() + padPx
    fun indicatorWidth() = (tabWidthPx() - padPx * 2f).coerceAtLeast(0f)
    fun restingLeftFor(tab: Int) = indicatorLeftFor(tab.coerceIn(0, NavMaxIndex))

    /** 从当前 indicatorPos 弹簧吸附到目标槽位；结束时精确落在槽位，静止后无协程运行。 */
    fun animateIndicatorTo(target: Float) {
        animJob?.cancel()
        val start = indicatorPos
        animJob = scope.launch {
            indicatorAnim.snapTo(start)
            indicatorAnim.animateTo(
                targetValue = target,
                animationSpec = FolmeNavSpring,
                block = { indicatorPos = value },
            )
            indicatorPos = target
        }
    }

    // 切换标签（点击 / 松手切页）/ 首次布局：首次直接落到槽位，之后用弹簧滑到槽位
    LaunchedEffect(currentTab, barWidthPx) {
        if (barWidthPx <= 0f) return@LaunchedEffect
        val target = restingLeftFor(currentTab)
        if (!initialized) {
            initialized = true
            dragHoverTab = currentTab
            animJob?.cancel()
            indicatorPos = target
            return@LaunchedEffect
        }
        if (!dragging) {
            dragHoverTab = currentTab
            animateIndicatorTo(target)
        }
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = NavHorizontalMargin)
            .height(NavBarHeight)
            .onSizeChanged { sz ->
                if (sz.width != barWidthPx.toInt()) barWidthPx = sz.width.toFloat()
            }
            .pointerInput(barWidthPx) {
                // 横向拖拽：跟手移动选中指示器（页面保持不动，图标跟随最近槽位）；松手后弹簧吸附并切换页面
                detectHorizontalDragGestures(
                    onDragStart = {
                        if (barWidthPx > 0f) {
                            // 中断正在进行的弹簧，滑块从当前视觉位置接手
                            animJob?.cancel()
                            animJob = null
                            dragging = true
                            dragMoved = false
                            dragStartLeft = indicatorPos
                            dragLeft = dragStartLeft
                            dragTotal = 0f
                            dragHoverTab = latestTab
                        }
                    },
                    onHorizontalDrag = { change, dragAmount ->
                        change.consume()
                        if (barWidthPx <= 0f) return@detectHorizontalDragGestures
                        dragMoved = true
                        dragTotal += dragAmount
                        val minLeft = indicatorLeftFor(0)
                        val maxLeft = indicatorLeftFor(NavMaxIndex)
                        val newLeft = (dragStartLeft + dragTotal).coerceIn(minLeft, maxLeft)
                        // 同步写入，只更新 layer 阶段读取的状态，不触发重组、不会被排队协程覆盖
                        dragLeft = newLeft
                        val progress = ((newLeft - minLeft) / tabWidthPx()).coerceIn(0f, NavMaxIndex.toFloat())
                        // 图标变色跟随滑块最近槽位：仅跨槽时更新一次状态，避免连续重组
                        val hover = progress.roundToInt().coerceIn(0, NavMaxIndex)
                        if (hover != dragHoverTab) dragHoverTab = hover
                    },
                    onDragEnd = {
                        if (barWidthPx <= 0f) {
                            dragging = false
                            return@detectHorizontalDragGestures
                        }
                        // 用同步的 dragLeft 计算落点，避免读到滞后的动画值导致图标 / 页面与滑块错位
                        val progress = ((dragLeft - indicatorLeftFor(0)) / tabWidthPx())
                            .coerceIn(0f, NavMaxIndex.toFloat())
                        val target = progress.roundToInt().coerceIn(0, NavMaxIndex)
                        // 先把动画起点对齐到当前拖拽位置，再切回非拖拽显示，避免松手瞬间跳回旧位置
                        indicatorPos = dragLeft
                        dragging = false
                        dragHoverTab = target
                        // 只有滑块到达对应槽位并松手后才切换页面；拖拽过程中页面保持不动
                        if (dragMoved && target != latestTab) {
                            selectTab(target) // LaunchedEffect(currentTab) 启动弹簧吸附；页面同步滑动
                        } else {
                            // 包括未发生位移就松手的情况：一律弹簧回落到当前页面槽位，保证静止绝不停在半路
                            animateIndicatorTo(restingLeftFor(if (dragMoved) target else latestTab))
                        }
                    },
                    onDragCancel = {
                        if (dragging) {
                            indicatorPos = dragLeft
                            dragging = false
                            dragHoverTab = latestTab
                            animateIndicatorTo(restingLeftFor(latestTab))
                        }
                    },
                )
            },
    ) {
        // ---------- 玻璃底 / 纯色降级底 ----------
        if (blurSupported && backdrop != null) {
            // API 33+：Miuix textureBlur（18dp 基础磨砂）+ RenderNode 级 squircle 胶囊裁剪 + Miuix 边缘高光
            // 单层 blur，无折射/色散/嵌套，backdrop 仅采样底部条带。
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .squircleClip(cornerRadius = NavBarHeight / 2)
                    .textureBlur(
                        backdrop = backdrop,
                        shape = shape,
                        blurRadius = NavBlurRadiusDp,
                        noiseCoefficient = 0f,
                        colors = blurColors,
                        enabled = true,
                    )
                    .edgeStroke(shape = shape, stroke = edgeStroke, alpha = 1f),
            )
        } else {
            // API < 33：半透明纯色胶囊；不执行任何模糊 / shader 逻辑
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clip(shape)
                    .background(NavFallbackGlassColor),
            )
        }

        // ---------- 选中指示器（纯色高光胶囊，不叠加 blur） ----------
        if (barWidthPx > 0f) {
            Box(
                modifier = Modifier
                    .padding(top = 6.dp)
                    .height(52.dp)
                    // 只在 graphicsLayer 读取位置：拖拽时取跟手位置，其余时候取弹簧动画值（结束时精确落在槽位）
                    .graphicsLayer {
                        translationX = if (dragging) dragLeft else indicatorPos
                        translationY = 0f
                    }
                    .then(Modifier.size(width = with(density) { indicatorWidth().toDp() }, height = 52.dp))
                    .clip(indicatorShape)
                    .background(NavIndicatorColor),
            )
        }

        // ---------- 四个标签 ----------
        // 非拖拽时高亮固定在 currentTab；拖拽中跟随滑块最近槽位，保证滑块与图标变色始终对应
        val highlightedTab = if (dragging) dragHoverTab else currentTab
        Row(modifier = Modifier.fillMaxSize()) {
            NavLabels.forEachIndexed { index, label ->
                val selected = highlightedTab == index
                val tint = if (selected) NavSelectedColor else NavUnselectedColor
                val interaction = remember { MutableInteractionSource() }
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clickable(
                            interactionSource = interaction,
                            indication = null,
                            onClick = { selectTab(index) },
                        )
                        .graphicsLayer {
                            // 选中态轻微放大 1.06×（静态变换，不做额外动画修饰）
                            val s = if (selected) 1.06f else 1f
                            scaleX = s
                            scaleY = s
                        },
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Image(
                        painter = painterResource(NavIcons[index]),
                        contentDescription = label,
                        modifier = Modifier.size(22.dp),
                        colorFilter = ColorFilter.tint(tint),
                    )
                    Spacer(Modifier.height(3.dp))
                    Tx(text = label, color = tint, size = 12, bold = true, maxLines = 1)
                }
            }
        }
    }
}