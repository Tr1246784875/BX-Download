package com.bxdownload.compose

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp

/**
 * 原生安卓（Clean Material 3）底部导航栏：悬浮胶囊样式。
 * - 外层：surfaceContainerHigh 纯色胶囊 + 轻微 elevation，无描边、无模糊；
 * - 选中项：secondaryContainer 胶囊指示器 + 动画颜色过渡（Material 3 标准曲线）；
 * - 点击：Material 水波纹 + 轻触觉反馈；「下载」未完成数量角标保留。
 * 四个标签与图标沿用 BX下载 的底栏定义。
 */
@Composable
fun NativeNavBar(
    currentTab: Int,
    onSelectTab: (Int) -> Unit,
    modifier: Modifier = Modifier,
    downloadBadge: () -> Int = { 0 },
) {
    val safeSelected = currentTab.coerceIn(0, NavMaxIndex)
    val badgeCount = downloadBadge()
    val haptics = LocalHapticFeedback.current
    val scheme = BxNativePalette.scheme
    val select: (Int) -> Unit = { index ->
        val clamped = index.coerceIn(0, NavMaxIndex)
        if (clamped != safeSelected) {
            haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
        }
        onSelectTab(clamped)
    }
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 18.dp)
            .navigationBarsPadding()
            .padding(bottom = 10.dp),
        shape = CircleShape,
        color = scheme.surfaceContainerHigh,
        contentColor = scheme.onSurfaceVariant,
        tonalElevation = 0.dp,
        shadowElevation = 2.dp,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().height(64.dp).padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            NavLabels.forEachIndexed { index, label ->
                val selected = safeSelected == index
                val interaction = remember { MutableInteractionSource() }
                val indicator by animateColorAsState(
                    targetValue = if (selected) scheme.secondaryContainer else scheme.secondaryContainer.copy(alpha = 0f),
                    animationSpec = tween(durationMillis = 220, easing = M3StandardEasing),
                    label = "navIndicator",
                )
                val iconColor by animateColorAsState(
                    targetValue = if (selected) scheme.onSecondaryContainer else scheme.onSurfaceVariant,
                    animationSpec = tween(durationMillis = 220, easing = M3StandardEasing),
                    label = "navIcon",
                )
                val labelColor by animateColorAsState(
                    targetValue = if (selected) scheme.onSurface else scheme.onSurfaceVariant,
                    animationSpec = tween(durationMillis = 220, easing = M3StandardEasing),
                    label = "navLabel",
                )
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .padding(horizontal = 2.dp, vertical = 4.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .clickable(
                            interactionSource = interaction,
                            indication = LocalIndication.current,
                            role = Role.Tab,
                            onClick = { select(index) },
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(
                            modifier = Modifier
                                .size(width = 52.dp, height = 30.dp)
                                .clip(CircleShape)
                                .background(indicator),
                            contentAlignment = Alignment.Center,
                        ) {
                            Image(
                                painter = painterResource(NavIcons[index]),
                                contentDescription = label,
                                modifier = Modifier.size(22.dp),
                                colorFilter = ColorFilter.tint(iconColor),
                            )
                        }
                        Spacer(Modifier.height(2.dp))
                        Tx(text = label, color = labelColor, size = 11, maxLines = 1)
                    }
                    if (index == NavBadgeIndex && badgeCount > 0) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .offset(x = (-10).dp, y = 5.dp)
                                .defaultMinSize(minWidth = 16.dp, minHeight = 16.dp)
                                .background(scheme.error, CircleShape)
                                .padding(horizontal = 3.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Tx(
                                text = if (badgeCount > 99) "99+" else badgeCount.toString(),
                                color = scheme.onError,
                                size = 9,
                                bold = true,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
        }
    }
}
