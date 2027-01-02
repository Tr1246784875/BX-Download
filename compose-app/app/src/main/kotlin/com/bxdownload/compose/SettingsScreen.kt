package com.bxdownload.compose

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.bxdownload.compose.glassbar.FloatingBottomBar
import com.bxdownload.compose.glassbar.FloatingBottomBarItem
import com.bxdownload.compose.glassbar.GlassButton
import io.github.suqi8.coui.kmp.blur.Backdrop
import io.github.suqi8.coui.kmp.theme.COUITheme
import io.github.suqi8.coui.kmp.theme.LocalContentColor
import kotlin.math.roundToInt

/**
 * 设置二级页（关于页 → 设置），Clean Material 3 / 液态玻璃双风格：
 * - 「界面风格」：两张带预览图的单选卡片（液态玻璃 / 原生安卓 Clean Material 3），点选切换整站风格；
 * - 「主题色」（仅原生安卓风格显示）：默认跟随系统壁纸动态取色 + 5 个预设主题色圆点；
 * - 「深浅模式」：浅色 / 深色 / 跟随系统 分段选择，切换时整站颜色 420ms 平滑过渡；
 * - 「效果」：液态玻璃卡片（点按展开 → 液态玻璃导航栏 / 液态玻璃按钮 两个独立开关）与 渐进模糊卡片（单独一张卡）。
 */
@Composable
internal fun SettingsScreen(
    onBack: () -> Unit,
    supported: Boolean = isBlurEffectsSupported(),
    active: Boolean = true,
    transitionProgress: () -> Float = { 1f },
    modifier: Modifier = Modifier,
    scrollState: LazyListState = rememberLazyListState(),
    updateController: UpdateController? = null,
) {
    val native = UiSettings.nativeStyle
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(BxColors.bg)
            .pointerInput(active) {
                if (!active) {
                    awaitPointerEventScope {
                        while (true) {
                            awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
                        }
                    }
                }
            },
    ) {
        EdgeBlurLazyColumn(
            state = scrollState,
            contentPadding = PaddingValues(start = 14.dp, top = 10.dp, end = 14.dp, bottom = 40.dp),
            modifier = Modifier.graphicsLayer {
                val p = transitionProgress()
                val enter = ((p - 0.12f) / 0.38f).coerceIn(0f, 1f)
                alpha = 0.82f + 0.18f * enter
                translationY = 6.dp.toPx() * (1f - enter)
            },
        ) {
            SectionLabel(text = "界面风格", modifier = Modifier.padding(start = 6.dp, bottom = 8.dp))
            StyleSelectorRow()

            // 切到原生安卓风格时「主题色」整块从 0 高度展开（高度裁切 + 淡入上滑），不做生硬的条件挂载
            SmoothExpand(visible = native, modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    SectionLabel(text = "主题色", modifier = Modifier.padding(top = 20.dp).padding(start = 6.dp).padding(bottom = 8.dp))
                    AccentSelectorCard()
                }
            }

            SectionLabel(text = "深浅模式", modifier = Modifier.padding(top = 20.dp).padding(start = 6.dp).padding(bottom = 8.dp))
            ThemeModeCard()

            SectionLabel(text = "效果", modifier = Modifier.padding(top = 20.dp).padding(start = 6.dp).padding(bottom = 8.dp))
            LiquidGlassCard(supported = supported)
            Spacer(Modifier.height(10.dp))
            EdgeBlurCard(supported = supported)
            Spacer(Modifier.height(20.dp))
            SectionLabel(text = "更新", modifier = Modifier.padding(start = 6.dp, bottom = 8.dp))
            UpdateCard(updateController)
        }

        // 顶栏：返回 + 标题（原生风格紧凑顶栏，滚动后渐变到 surface 色调）
        Box(
            modifier = Modifier
                .align(Alignment.TopStart)
                .fillMaxWidth()
                .graphicsLayer {
                    val p = transitionProgress()
                    val enter = ((p - 0.04f) / 0.34f).coerceIn(0f, 1f)
                    alpha = 0.86f + 0.14f * enter
                    translationY = 4.dp.toPx() * (1f - enter)
                }
                .then(
                    if (native) {
                        Modifier.drawBehind {
                            val t = (scrollState.firstVisibleItemScrollOffset / 24.dp.toPx()).coerceIn(0f, 1f)
                            drawRect(lerp(BxColors.bg, BxColors.surface, t))
                        }
                    } else {
                        Modifier
                    },
                )
                .statusBarsPadding()
                .padding(
                    start = if (native) 4.dp else 8.dp,
                    top = if (native) 10.dp else 22.dp,
                    end = 14.dp,
                    bottom = if (native) 6.dp else 10.dp,
                ),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().height(if (native) 48.dp else 52.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (native) {
                    val interaction = remember { MutableInteractionSource() }
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .clickable(
                                interactionSource = interaction,
                                indication = LocalIndication.current,
                                role = Role.Button,
                                onClick = onBack,
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Image(
                            painter = painterResource(R.drawable.ic_arrow_back),
                            contentDescription = "返回",
                            modifier = Modifier.size(24.dp),
                            colorFilter = ColorFilter.tint(BxColors.text),
                        )
                    }
                } else {
                    GlassButton(
                        onClick = onBack,
                        tint = BxColors.text,
                        shape = CircleShape,
                        contentPaddingH = 0.dp,
                        modifier = Modifier.size(36.dp),
                    ) {
                        Image(
                            painter = painterResource(R.drawable.ic_arrow_back),
                            contentDescription = "返回",
                            modifier = Modifier.size(20.dp),
                            colorFilter = ColorFilter.tint(BxColors.text),
                        )
                    }
                }
                Tx(
                    text = "设置",
                    color = BxColors.text,
                    size = if (native) 22 else 24,
                    bold = !native,
                    maxLines = 1,
                    modifier = Modifier.padding(start = if (native) 4.dp else 10.dp),
                )
            }
        }
    }
}

// ───────────────────────── 界面风格：双预览卡片单选 ─────────────────────────

private enum class StyleOption { GLASS, NATIVE }

/** 界面风格单选：两张带缩略预览图的卡片（参考设置类 App 的 Personality 预览卡样式），选中卡片左上角显示对勾。 */
@Composable
internal fun StyleSelectorRow() {
    val context = LocalContext.current
    val native = UiSettings.nativeStyle
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        StyleOptionCard(
            option = StyleOption.GLASS,
            selected = !native,
            title = "Miuix",
            modifier = Modifier.weight(1f).testTag("style_glass"),
            onClick = { UiSettings.setNativeStyle(context, false) },
        )
        StyleOptionCard(
            option = StyleOption.NATIVE,
            selected = native,
            title = "原生安卓",
            modifier = Modifier.weight(1f).testTag("style_native"),
            onClick = { UiSettings.setNativeStyle(context, true) },
        )
    }
}

/** 设置页整卡按压反馈：缩放放在卡片外层，背景、图标、标题与箭头一起下沉。 */
@Composable
private fun Modifier.settingsPressFeedback(
    interaction: MutableInteractionSource,
    enabled: Boolean = true,
): Modifier {
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && enabled) 0.97f else 1f,
        animationSpec = tween(
            durationMillis = if (pressed && enabled) 90 else 170,
            easing = decelEasing(1f),
        ),
        label = "settingsCardPress",
    )
    return this.graphicsLayer {
        scaleX = scale
        scaleY = scale
    }
}

@Composable
private fun Modifier.settingsPressClick(
    interaction: MutableInteractionSource,
    enabled: Boolean = true,
    role: Role = Role.Button,
    onClick: () -> Unit,
): Modifier = clickable(
    interactionSource = interaction,
    indication = if (UiSettings.nativeStyle) LocalIndication.current else null,
    enabled = enabled,
    role = role,
    onClick = onClick,
)

@Composable
private fun Modifier.settingsPressable(
    enabled: Boolean = true,
    role: Role = Role.Button,
    onClick: () -> Unit,
): Modifier {
    val interaction = remember { MutableInteractionSource() }
    return this
        .settingsPressFeedback(interaction, enabled)
        .settingsPressClick(interaction, enabled, role, onClick)
}

@Composable
private fun StyleOptionCard(
    option: StyleOption,
    selected: Boolean,
    title: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(20.dp)
    val borderColor by animateColorAsState(
        targetValue = if (selected) BxColors.text else Color.Transparent,
        animationSpec = tween(180),
        label = "styleCardBorder",
    )
    Column(
        modifier = modifier
            .clip(shape)
            .background(BxColors.surface)
            .border(1.5.dp, borderColor, shape)
            .settingsPressable(role = Role.RadioButton, onClick = onClick),
    ) {
        Box(modifier = Modifier.fillMaxWidth().height(112.dp)) {
            when (option) {
                StyleOption.GLASS -> GlassStylePreview()
                StyleOption.NATIVE -> NativeStylePreview()
            }
            if (selected) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(8.dp)
                        .size(22.dp)
                        .clip(CircleShape)
                        .background(Color.White),
                    contentAlignment = Alignment.Center,
                ) {
                    Tx(text = "✓", color = Color(0xFF141518), size = 13, bold = true, maxLines = 1)
                }
            }
        }
        Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp)) {
            Tx(text = title, color = BxColors.text, size = 15, bold = true, maxLines = 1)
        }
    }
}

/** 液态玻璃风格缩略预览：黑底 + 深灰卡片 + 透明描边按钮 + 液态玻璃底部胶囊。 */
@Composable
private fun GlassStylePreview() {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(Color(0xFF141519), Color(0xFF050506)))),
    ) {
        Column(modifier = Modifier.fillMaxSize().padding(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(26.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color(0xFF2B2D33)),
                )
                Column(modifier = Modifier.padding(start = 7.dp)) {
                    Box(Modifier.width(46.dp).height(5.dp).clip(RoundedCornerShape(3.dp)).background(Color(0xFFE4E4E9)))
                    Box(Modifier.padding(top = 4.dp).width(30.dp).height(4.dp).clip(RoundedCornerShape(2.dp)).background(Color(0xFF676B74)))
                }
            }
            Spacer(Modifier.height(8.dp))
            Row {
                // 透明描边胶囊（和历史 / 液态玻璃按钮同款：无底色填充）
                Box(
                    modifier = Modifier
                        .width(44.dp)
                        .height(16.dp)
                        .clip(CircleShape)
                        .border(0.7.dp, Color.White.copy(alpha = 0.30f), CircleShape),
                )
                Spacer(Modifier.width(6.dp))
                Box(
                    modifier = Modifier
                        .width(44.dp)
                        .height(16.dp)
                        .clip(CircleShape)
                        .border(0.7.dp, Color(0xFF5FA2FF).copy(alpha = 0.65f), CircleShape),
                )
            }
            Spacer(Modifier.weight(1f))
            Box(
                modifier = Modifier
                    .align(Alignment.CenterHorizontally)
                    .width(92.dp)
                    .height(20.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.08f))
                    .border(0.5.dp, Color.White.copy(alpha = 0.16f), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    repeat(4) { i ->
                        Box(
                            modifier = Modifier
                                .padding(horizontal = 4.dp)
                                .size(5.dp)
                                .clip(CircleShape)
                                .background(if (i == 1) Color(0xFF5FA2FF) else Color(0xFFE8E8EC)),
                        )
                    }
                }
            }
        }
    }
}

/** 原生安卓 Clean Material 3 缩略预览：浅色底 + 白卡片 + 主题色胶囊按钮 + 底部胶囊导航。 */
@Composable
private fun NativeStylePreview() {
    val blue = Color(0xFF4C7DF0)
    val pale = Color(0xFFDCE4FA)
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(Color(0xFFF4F7FF), Color(0xFFE7ECF9)))),
    ) {
        Column(modifier = Modifier.fillMaxSize().padding(10.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color.White)
                    .padding(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(20.dp).clip(CircleShape).background(blue))
                Column(modifier = Modifier.padding(start = 6.dp)) {
                    Box(Modifier.width(40.dp).height(4.dp).clip(RoundedCornerShape(2.dp)).background(Color(0xFF1D2433)))
                    Box(Modifier.padding(top = 3.dp).width(26.dp).height(3.dp).clip(RoundedCornerShape(2.dp)).background(Color(0xFF8A93A8)))
                }
            }
            Spacer(Modifier.height(7.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                // 无描边填充胶囊按钮
                Box(Modifier.width(42.dp).height(15.dp).clip(CircleShape).background(blue))
                Spacer(Modifier.width(6.dp))
                Box(Modifier.width(38.dp).height(15.dp).clip(CircleShape).background(pale))
            }
            Spacer(Modifier.weight(1f))
            Row(
                modifier = Modifier
                    .align(Alignment.CenterHorizontally)
                    .clip(CircleShape)
                    .background(Color.White)
                    .padding(horizontal = 6.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .width(24.dp)
                        .height(11.dp)
                        .clip(CircleShape)
                        .background(pale),
                )
                Box(Modifier.padding(horizontal = 5.dp).size(5.dp).clip(CircleShape).background(Color(0xFF97A0B4)))
                Box(Modifier.size(5.dp).clip(CircleShape).background(Color(0xFF97A0B4)))
            }
        }
    }
}

// ───────────────────────── 深浅模式：浅色 / 深色 / 跟随系统 ─────────────────────────

/**
 * 只提供与设置页完全一致的主题背景，供玻璃效果计算，不铺灰蓝渐变，也不新增页面自采样层。
 * 浅色跟随浅色页面、深色跟随深色页面，避免空 Backdrop 在浅色主题下默认发黑、文字失去对比度。
 */
@Stable
private class ThemeModeBarBackdrop(
    private val pageColor: Color,
) : Backdrop {
    override val isCoordinatesDependent: Boolean = false

    override fun DrawScope.drawBackdrop(
        density: Density,
        coordinates: LayoutCoordinates?,
        layerBlock: (GraphicsLayerScope.() -> Unit)?,
        downscaleFactor: Int,
    ) {
        drawRect(pageColor)
    }
}

@Composable
internal fun ThemeModeCard() {
    val context = LocalContext.current
    val current = UiSettings.themeMode
    val native = UiSettings.nativeStyle
    val modes = remember { listOf(THEME_MODE_LIGHT, THEME_MODE_DARK, THEME_MODE_SYSTEM) }
    val options = remember {
        listOf(
            Triple("浅色", THEME_MODE_LIGHT, "mode_light"),
            Triple("深色", THEME_MODE_DARK, "mode_dark"),
            Triple("跟随系统", THEME_MODE_SYSTEM, "mode_system"),
        )
    }
    if (native) {
        // 原生安卓风格：保留 Material 3 分段样式
        BxCard(modifier = Modifier.fillMaxWidth().testTag("theme_mode_card")) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(6.dp).height(44.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                options.forEach { (label, mode, tag) ->
                    val selected = current == mode
                    val bg by animateColorAsState(
                        targetValue = if (selected) BxColors.primary else Color.Transparent,
                        animationSpec = tween(220, easing = M3StandardEasing),
                        label = "modeBg",
                    )
                    val fg by animateColorAsState(
                        targetValue = if (selected) Color.White else BxColors.text2,
                        animationSpec = tween(220, easing = M3StandardEasing),
                        label = "modeFg",
                    )
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .clip(CircleShape)
                            .background(bg)
                            .clickFlat { UiSettings.setThemeMode(context, mode) }
                            .testTag(tag),
                        contentAlignment = Alignment.Center,
                    ) {
                        Tx(text = label, color = fg, size = 14, bold = selected, maxLines = 1)
                    }
                }
            }
        }
        return
    }

    // 默认液态玻璃风格：和底栏用同一套 FloatingBottomBar 液态玻璃胶囊（COUI drawBackdrop + 重力高光 + 透镜），
    // 选中滑块用同一个 DampedDragAnimation 跟手滑动 / 拖动切换，松手按最近一项吸附。
    val blurSupported = isBlurEffectsSupported()
    val glassOn = blurSupported && UiSettings.liquidGlassButton
    val haptics = LocalHapticFeedback.current
    val selectedIndex = modes.indexOf(current).coerceIn(0, modes.lastIndex)
    val barPageColor = BxColors.bg
    val barBackdrop = remember(barPageColor) { ThemeModeBarBackdrop(barPageColor) }
    val couiColors = rememberBxCouiColors()
    val selectMode: (Int) -> Unit = { index ->
        val idx = index.coerceIn(0, modes.lastIndex)
        val mode = modes[idx]
        if (mode != current) {
            haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
        }
        UiSettings.setThemeMode(context, mode)
    }
    // 不套 BxCard：直接悬浮在页面底色上，去掉外面那圈黑色卡片框
    Box(modifier = Modifier.fillMaxWidth().testTag("theme_mode_card")) {
        COUITheme(colors = couiColors) {
            FloatingBottomBar(
                selectedIndex = selectedIndex,
                onSelected = selectMode,
                backdrop = barBackdrop,
                tabsCount = options.size,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 2.dp),
                isBlurEnabled = glassOn,
            ) {
                options.forEachIndexed { index, (label, _, tag) ->
                    val selected = selectedIndex == index
                    FloatingBottomBarItem(
                        selected = selected,
                        onClick = { selectMode(index) },
                        modifier = Modifier.testTag(tag),
                    ) {
                        val tint = LocalContentColor.current
                        Tx(
                            text = label,
                            color = tint,
                            size = 13,
                            bold = selected,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}

// ───────────────────────── 主题色：跟随壁纸 / 预设色 ─────────────────────────

@Composable
internal fun AccentSelectorCard() {
    val context = LocalContext.current
    val selected = UiSettings.nativeAccent
    // 卡片展开时各色圈依次放大淡入，避免主题色一整排同时生硬出现
    var appeared by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { appeared = true }
    BxCard(modifier = Modifier.fillMaxWidth().testTag("accent_card")) {
        Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                NativeAccentSeeds.forEachIndexed { index, seed ->
                    val isSelected = index == selected
                    val interaction = remember { MutableInteractionSource() }
                    val appearScale by animateFloatAsState(
                        targetValue = if (appeared) 1f else 0.55f,
                        animationSpec = tween(
                            durationMillis = 280,
                            delayMillis = index * 35,
                            easing = decelEasing(1.4f),
                        ),
                        label = "accentAppearScale$index",
                    )
                    val appearAlpha by animateFloatAsState(
                        targetValue = if (appeared) 1f else 0f,
                        animationSpec = tween(
                            durationMillis = 220,
                            delayMillis = index * 35,
                            easing = decelEasing(1.2f),
                        ),
                        label = "accentAppearAlpha$index",
                    )
                    val swatch: Brush = if (index == 0) {
                        Brush.sweepGradient(
                            listOf(
                                Color(0xFF8FB3FF),
                                Color(0xFFF3B3C4),
                                Color(0xFFC6B8F5),
                                Color(0xFFBEE3D5),
                                Color(0xFFF1D5A5),
                                Color(0xFF8FB3FF),
                            ),
                        )
                    } else {
                        Brush.linearGradient(listOf(Color(seed.toInt()), Color(seed.toInt())))
                    }
                    Box(
                        modifier = Modifier
                            .size(42.dp)
                            .graphicsLayer {
                                scaleX = appearScale
                                scaleY = appearScale
                                alpha = appearAlpha
                            }
                            .clip(CircleShape)
                            .background(swatch)
                            .clickable(
                                interactionSource = interaction,
                                indication = LocalIndication.current,
                                role = Role.RadioButton,
                                onClick = { UiSettings.setNativeAccent(context, index) },
                            )
                            .testTag("accent_$index"),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (isSelected) {
                            Box(
                                modifier = Modifier
                                    .size(26.dp)
                                    .clip(CircleShape)
                                    .background(Color.White),
                                contentAlignment = Alignment.Center,
                            ) {
                                Tx(text = "✓", color = Color(0xFF141518), size = 14, bold = true, maxLines = 1)
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * 液态玻璃卡片（单独一张卡）：点按「液态玻璃」整行展开 / 收起两个子开关。
 * 导航栏控制底部悬浮胶囊的玻璃效果，按钮控制页面 / 弹窗里 GlassButton 的玻璃效果，互不影响。
 */
@Composable
internal fun LiquidGlassCard(supported: Boolean = isBlurEffectsSupported()) {
    val context = LocalContext.current
    val native = UiSettings.nativeStyle
    val usable = supported && !native
    var expanded by rememberSaveable { mutableStateOf(false) }
    val arrowRotation by animateFloatAsState(
        targetValue = if (expanded) 270f else 90f,
        animationSpec = tween(
            durationMillis = 260,
            easing = if (native) M3EmphasizedDecelerate else decelEasing(1.5f),
        ),
        label = "glassArrow",
    )
    val interaction = remember { MutableInteractionSource() }
    BxCard(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("liquid_glass_card")
            .settingsPressFeedback(interaction),
    ) {
        Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 2.dp)) {
            // 只有标题行负责展开；整卡通过同一个 interaction 同步缩放。
            // 禁用子行不会把点击冒泡成“收起卡片”。
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("liquid_glass_toggle")
                    .settingsPressClick(interaction) { expanded = !expanded }
                    .padding(vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Tx(
                    text = "液态玻璃",
                    color = BxColors.text,
                    size = 15,
                    bold = true,
                    modifier = Modifier.weight(1f).padding(end = 12.dp),
                )
                Image(
                    painter = painterResource(R.drawable.ic_chevron_right),
                    contentDescription = if (expanded) "收起液态玻璃选项" else "展开液态玻璃选项",
                    modifier = Modifier
                        .size(16.dp)
                        .graphicsLayer { rotationZ = arrowRotation },
                    colorFilter = ColorFilter.tint(BxColors.text2),
                )
            }
            // 展开区：流畅高度动画（SmoothExpand，动画期间不重组子项）
            SmoothExpand(visible = expanded) {
                Column {
                    CardDivider()
                    SettingsSwitchRow(
                        title = "液态玻璃导航栏",
                        checked = usable && UiSettings.liquidGlassNav,
                        enabled = usable,
                        onCheckedChange = { UiSettings.setLiquidGlassNav(context, it) },
                    )
                    CardDivider()
                    SettingsSwitchRow(
                        title = "液态玻璃按钮",
                        checked = usable && UiSettings.liquidGlassButton,
                        enabled = usable,
                        onCheckedChange = { UiSettings.setLiquidGlassButton(context, it) },
                    )
                    CardDivider()
                    val tuneEnabled = usable && UiSettings.liquidGlassButton
                    GlassSliderRow(
                        title = "折射度",
                        value = UiSettings.glassButtonRefraction,
                        enabled = tuneEnabled,
                        testTag = "glass_refraction_slider",
                        onChange = { UiSettings.setGlassButtonRefraction(context, it) },
                    )
                    GlassSliderRow(
                        title = "模糊",
                        value = UiSettings.glassButtonBlur,
                        enabled = tuneEnabled,
                        testTag = "glass_blur_slider",
                        onChange = { UiSettings.setGlassButtonBlur(context, it) },
                    )
                    GlassSliderRow(
                        title = "描边",
                        value = UiSettings.glassButtonStroke,
                        enabled = tuneEnabled,
                        testTag = "glass_stroke_slider",
                        onChange = { UiSettings.setGlassButtonStroke(context, it) },
                    )
                }
            }
        }
    }
}

/** 液态玻璃按钮参数滑条：折射度 / 模糊 / 描边，0%～100% 实时作用到全局 GlassButton。 */
@Composable
private fun GlassSliderRow(
    title: String,
    value: Float,
    enabled: Boolean,
    testTag: String,
    onChange: (Float) -> Unit,
) {
    val safeValue = value.coerceIn(0f, 1f)
    Column(modifier = Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 2.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Tx(
                text = title,
                color = if (enabled) BxColors.text else BxColors.hint,
                size = 14,
                bold = true,
                modifier = Modifier.weight(1f),
            )
            Tx(
                text = "${(safeValue * 100f).roundToInt()}%",
                color = if (enabled) BxColors.text2 else BxColors.hint,
                size = 12,
            )
        }
        Slider(
            value = safeValue,
            onValueChange = { onChange(it.coerceIn(0f, 1f)) },
            enabled = enabled,
            valueRange = 0f..1f,
            modifier = Modifier
                .fillMaxWidth()
                .height(30.dp)
                .testTag(testTag),
            colors = SliderDefaults.colors(
                thumbColor = BxColors.primary,
                activeTrackColor = BxColors.primary,
                inactiveTrackColor = BxColors.track,
                activeTickColor = Color.Transparent,
                inactiveTickColor = Color.Transparent,
                disabledThumbColor = BxColors.hint,
                disabledActiveTrackColor = BxColors.hint.copy(alpha = 0.45f),
                disabledInactiveTrackColor = BxColors.track,
            ),
        )
    }
}

/** 渐进模糊卡片（和液态玻璃分开的独立设置卡）。 */
@Composable
internal fun EdgeBlurCard(supported: Boolean = isBlurEffectsSupported()) {
    val context = LocalContext.current
    val native = UiSettings.nativeStyle
    val usable = supported && !native
    BxCard(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("edge_blur_card")
            .settingsPressable(enabled = usable) {
                UiSettings.setEdgeBlur(context, !UiSettings.edgeBlur)
            },
    ) {
        Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 2.dp)) {
            SettingsSwitchRow(
                title = "渐进模糊",
                checked = usable && UiSettings.edgeBlur,
                enabled = usable,
                scaleOnPress = false,
                onCheckedChange = { UiSettings.setEdgeBlur(context, it) },
            )
        }
    }
}

@Composable
internal fun CardDivider() {
    Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(BxColors.stroke))
}

/** 设置页「更新」卡片：显示当前版本 + 手动检查更新（玻璃按钮）。 */
@Composable
internal fun UpdateCard(updateController: UpdateController?) {
    val context = LocalContext.current
    val versionName = remember {
        try {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: ""
        } catch (_: Throwable) {
            ""
        }
    }
    var checkMessage by remember { mutableStateOf<String?>(null) }
    BxCard(modifier = Modifier.fillMaxWidth().testTag("update_card")) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                Tx(text = "版本更新", color = BxColors.text, size = 15, bold = true)
                Tx(
                    text = "当前版本 v$versionName",
                    color = BxColors.text2,
                    size = 12,
                    modifier = Modifier.padding(top = 3.dp),
                )
                val message = checkMessage
                if (message != null) {
                    Tx(
                        text = message,
                        color = BxColors.hint,
                        size = 11,
                        modifier = Modifier.padding(top = 3.dp),
                    )
                }
            }
            if (updateController != null) {
                val checking = updateController.isChecking
                BxPrimaryButton(
                    text = if (checking) "检查中…" else "检查更新",
                    enabled = !checking,
                    height = 36.dp,
                    paddingH = 14.dp,
                    fontSize = 13,
                    modifier = Modifier.testTag("check_update_button"),
                    onClick = {
                        checkMessage = null
                        updateController.checkForUpdate { outcome ->
                            checkMessage = when (outcome) {
                                is UpdateCheckOutcome.Available -> null
                                UpdateCheckOutcome.UpToDate -> "当前已是最新版本"
                                UpdateCheckOutcome.Failed -> "检查失败，请检查网络后重试"
                            }
                        }
                    },
                )
            }
        }
    }
}

/** 一行带开关的设置项：整行可点，右侧是 BxSwitch（默认液态玻璃开关 / 原生安卓 Material 3 开关）。 */
@Composable
internal fun SettingsSwitchRow(
    title: String,
    checked: Boolean,
    enabled: Boolean,
    scaleOnPress: Boolean = true,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (enabled && scaleOnPress) Modifier.pressClickable { onCheckedChange(!checked) } else Modifier)
            .padding(vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Tx(
            text = title,
            color = if (enabled) BxColors.text else BxColors.hint,
            size = 15,
            bold = true,
            modifier = Modifier.weight(1f).padding(end = 12.dp),
        )
        BxSwitch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            enabled = enabled,
            modifier = Modifier.testTag("switch_$title"),
        )
    }
}
