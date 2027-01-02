package com.bxdownload.compose

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.bxdownload.compose.glassbar.FloatingBottomBar
import com.bxdownload.compose.glassbar.FloatingBottomBarItem
import io.github.suqi8.coui.kmp.blur.Backdrop
import io.github.suqi8.coui.kmp.theme.COUITheme
import io.github.suqi8.coui.kmp.theme.ColorSchemeMode
import io.github.suqi8.coui.kmp.theme.Colors
import io.github.suqi8.coui.kmp.theme.LocalContentColor
import io.github.suqi8.coui.kmp.theme.ThemeColorSpec
import io.github.suqi8.coui.kmp.theme.ThemeController
import io.github.suqi8.coui.kmp.theme.ThemePaletteStyle

/**
 * BX下载 底部悬浮胶囊 · COUI 液态玻璃导航
 *
 * 和「液态导航栏」是同一块底栏（提取自 HSSkyBoy/AppMarket 的 FloatingBottomBar，
 * 代码放在 `com.bxdownload.compose.glassbar` 包里）：
 * - 64dp 胶囊 + 56dp 指示器，按压缩放 78/56，跟手拖拽 + 回弹，按压透镜 + 重力高光；
 * - 玻璃底色：深色下 6% 白（不再白填充），blur 4dp + vibrancy 1.5× + lens 24dp 全保留；
 * - 配色沿用 BX下载：未选中 #EDEDEF，选中 #3D8BFF（COUITheme.primary），四个标签和图标不变；
 * - Android 13 以下（无 RuntimeShader）自动回退成纯色胶囊。
 */

internal val NavBarHeight = 64.dp
internal val NavBottomMargin = 12.dp

internal val NavLabels = listOf("链接", "网盘", "下载", "关于")
internal val NavIcons = listOf(
    R.drawable.ic_tab_link,
    R.drawable.ic_tab_cloud,
    R.drawable.ic_tab_download,
    R.drawable.ic_tab_about,
)
internal val NavCount = NavLabels.size
internal val NavMaxIndex = NavCount - 1

/** 选中高亮（深色 #3D8BFF / 浅色 #2478FF） */
private val NavSelectedDark = Color(0xFF3D8BFF)
private val NavSelectedLight = Color(0xFF2478FF)

/** 未选中图标 / 文字（深色浅字 / 浅色深字） */
private val NavUnselectedDark = Color(0xFFEDEDEF)
private val NavUnselectedLight = Color(0xFF1C1C1E)

/** 关闭模糊 / 关掉液态玻璃导航栏时的纯色回退胶囊底色 */
private val NavFallbackDark = Color(0xFF1C1C1E)
private val NavFallbackLight = Color(0xFFF2F3F7)

/** 「下载」标签右上角未完成任务数角标的底色（红） */
private val NavBadgeColor = Color(0xFFFF453A)

/** 显示数字角标的标签下标：下载 */
internal const val NavBadgeIndex = 2

@Composable
fun LiquidGlassNavBar(
    currentTab: Int,
    onSelectTab: (Int) -> Unit,
    backdrop: Backdrop,
    modifier: Modifier = Modifier,
    // 未完成任务数（>0 时在「下载」标签图标右上角显示数字角标）；在底栏自己的重组作用域里读取
    downloadBadge: () -> Int = { 0 },
) {
    val safeSelected = currentTab.coerceIn(0, NavMaxIndex)
    val badgeCount = downloadBadge()
    val haptics = LocalHapticFeedback.current
    // 机型适配：Android 13 以下没有 RuntimeShader，液态玻璃自动退化为纯色胶囊（isBlurEnabled=false）
    val blurSupported = remember { isBlurEffectsSupported() }
    // 关于页「液态玻璃 → 液态玻璃导航栏」子开关：关掉后底栏退化成纯色胶囊（不走 blur / vibrancy / lens）
    val glassOn = blurSupported && UiSettings.liquidGlassNav
    val colors = rememberBxCouiColors()
    val select: (Int) -> Unit = { index ->
        val clamped = index.coerceIn(0, NavMaxIndex)
        if (clamped != safeSelected) {
            haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
        }
        onSelectTab(clamped)
    }

    COUITheme(colors = colors) {
        FloatingBottomBar(
            selectedIndex = safeSelected,
            onSelected = select,
            backdrop = backdrop,
            tabsCount = NavCount,
            modifier = modifier,
            isBlurEnabled = glassOn,
        ) {
            NavLabels.forEachIndexed { index, label ->
                FloatingBottomBarItem(
                    modifier = Modifier.defaultMinSize(minWidth = if (NavCount > 4) 56.dp else 76.dp),
                    selected = safeSelected == index,
                    onClick = { select(index) },
                ) {
                    // 外层玻璃行里是未选中色，隐藏的选中层里是选中色，各自读 LocalContentColor
                    val tint = LocalContentColor.current
                    Box(modifier = Modifier.size(22.dp), contentAlignment = Alignment.Center) {
                        Image(
                            painter = painterResource(NavIcons[index]),
                            contentDescription = label,
                            modifier = Modifier.fillMaxSize(),
                            colorFilter = ColorFilter.tint(tint),
                        )
                        // 「下载」标签右上角数字角标：有未完成任务（待下载/下载中/暂停/出错）时显示
                        if (index == NavBadgeIndex && badgeCount > 0) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .offset(x = 8.dp, y = (-6).dp)
                                    .defaultMinSize(minWidth = 15.dp, minHeight = 15.dp)
                                    .background(NavBadgeColor, CircleShape)
                                    .padding(horizontal = 3.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Tx(
                                    text = if (badgeCount > 99) "99+" else badgeCount.toString(),
                                    color = Color.White,
                                    size = 9,
                                    bold = true,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                    Tx(
                        text = label,
                        color = tint,
                        size = 11,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

/** 以 COUI 配色为底，只改底栏用到的几个色，不把 COUI 主题扩散到页面；随深浅色过渡平滑插值。 */
@Composable
internal fun rememberBxCouiColors(): Colors {
    val darkController = remember {
        ThemeController(
            colorSchemeMode = ColorSchemeMode.Dark,
            paletteStyle = ThemePaletteStyle.TonalSpot,
            colorSpec = ThemeColorSpec.Spec2021,
        )
    }
    val lightController = remember {
        ThemeController(
            colorSchemeMode = ColorSchemeMode.Light,
            paletteStyle = ThemePaletteStyle.TonalSpot,
            colorSpec = ThemeColorSpec.Spec2021,
        )
    }
    val f = BxThemeRuntime.fraction
    val isDark = f >= 0.5f
    val base = if (isDark) darkController.currentColors() else lightController.currentColors()
    return base.copy(
        isDark = isDark,
        primary = lerp(NavSelectedLight, NavSelectedDark, f),
        onPrimary = Color.White,
        labelPrimary = lerp(NavUnselectedLight, NavUnselectedDark, f),
        cardBackground = lerp(NavFallbackLight, NavFallbackDark, f),
    )
}
