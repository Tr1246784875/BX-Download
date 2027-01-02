package com.bxdownload.compose

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp

/**
 * 更新弹窗宿主：只受冷启动提示弹窗 [showDisclaimer] 避让，不受设置二级页影响。
 * BxDialog 是独立窗口，盖在整个 Activity 内容之上；在设置页点「检查更新 / 立即更新」后立刻就能看到更新弹窗，
 * 不需要先返回一级界面（之前用 `!showSettings` 门控导致手动检查结果只在返回一级页后才弹出来）。
 */
@Composable
internal fun BxUpdateDialogHost(
    controller: UpdateController,
    showDisclaimer: Boolean,
) {
    if (!showDisclaimer) BxUpdateDialog(controller)
}

/**
 * 发现新版本 / 下载进度 / 下载完成 / 下载失败 共用同一个 BxDialog，
 * 状态变化时原地刷新内容，不反复弹入弹出。
 * 自定义按钮不直接改状态，而是通过 dismissSignal 走 BxDialog 的退场动画后再关闭。
 */
@Composable
internal fun BxUpdateDialog(controller: UpdateController) {
    val state = controller.state
    if (state is UpdateUiState.Idle) return
    val info = state.infoOrNull ?: return
    var closeSignal by remember { mutableIntStateOf(0) }
    var cancelOnDismiss by remember { mutableStateOf(false) }

    val title = when (state) {
        is UpdateUiState.Available -> "发现新版本 v${info.versionName}"
        is UpdateUiState.Downloading -> "正在下载更新"
        is UpdateUiState.Ready -> "更新已下载"
        is UpdateUiState.Failed -> "更新下载失败"
        UpdateUiState.Idle -> return
    }
    val message = when (state) {
        is UpdateUiState.Available -> buildString {
            append("当前版本 v")
            append(controller.currentVersionName.ifBlank { "-" })
            if (info.apkSize > 0) {
                append(" · 更新包 ")
                append(formatUpdateSize(info.apkSize))
            }
        }
        is UpdateUiState.Downloading -> "v${info.versionName} · 多线程下载，可切到后台继续"
        is UpdateUiState.Ready -> "v${info.versionName} 已下载完成，安装会覆盖旧版本，账号与设置都会保留。"
        is UpdateUiState.Failed -> state.message
        UpdateUiState.Idle -> null
    }

    BxDialog(
        title = title,
        message = message,
        dismissSignal = closeSignal,
        onDismiss = {
            if (cancelOnDismiss && state is UpdateUiState.Downloading) controller.cancelDownload() else controller.dismiss()
            cancelOnDismiss = false
        },
    ) {
        Column(modifier = Modifier.fillMaxWidth().animateContentSize()) {
            when (state) {
                is UpdateUiState.Available -> {
                    if (info.notes.isNotBlank()) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(BxColors.buttonBg)
                                .heightIn(max = 150.dp)
                                .verticalScroll(rememberScrollState())
                                .padding(12.dp),
                        ) {
                            Tx(
                                text = info.notes,
                                color = BxColors.text2,
                                size = 13,
                                lineSpacingSp = 4,
                            )
                        }
                    }
                    UpdateActionRow(modifier = Modifier.padding(top = 14.dp)) {
                        BxGhostButton(
                            text = "稍后",
                            modifier = Modifier.defaultMinSize(minWidth = 84.dp),
                            onClick = { closeSignal++ },
                        )
                        Spacer(Modifier.width(10.dp))
                        BxPrimaryButton(
                            text = if (info.apkUrl.isNullOrBlank()) "前往下载" else "立即更新",
                            modifier = Modifier.defaultMinSize(minWidth = 104.dp),
                            onClick = {
                                if (info.apkUrl.isNullOrBlank()) {
                                    controller.openReleasePage()
                                    closeSignal++
                                } else {
                                    controller.startDownload()
                                }
                            },
                        )
                    }
                }

                is UpdateUiState.Downloading -> {
                    val progress = state.progress
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(RoundedCornerShape(50))
                                .background(BxColors.track),
                        ) {
                            if (progress != null) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth(progress.coerceIn(0f, 1f))
                                        .fillMaxHeight()
                                        .clip(RoundedCornerShape(50))
                                        .background(BxColors.primary),
                                )
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Tx(
                                text = if (progress == null) "正在下载…" else "${(progress * 100).toInt()}%",
                                color = BxColors.text2,
                                size = 13,
                                modifier = Modifier.weight(1f),
                            )
                            BxGhostButton(text = "取消", onClick = {
                                cancelOnDismiss = true
                                closeSignal++
                            })
                        }
                    }
                }

                is UpdateUiState.Ready -> {
                    Tx(
                        text = "如果系统提示禁止安装未知应用，请允许后返回再点「立即安装」。",
                        color = BxColors.hint,
                        size = 12,
                        lineSpacingSp = 3,
                    )
                    UpdateActionRow(modifier = Modifier.padding(top = 12.dp)) {
                        BxGhostButton(
                            text = "稍后",
                            modifier = Modifier.defaultMinSize(minWidth = 84.dp),
                            onClick = { closeSignal++ },
                        )
                        Spacer(Modifier.width(10.dp))
                        BxPrimaryButton(
                            text = "立即安装",
                            modifier = Modifier.defaultMinSize(minWidth = 104.dp),
                            onClick = { controller.install() },
                        )
                    }
                }

                is UpdateUiState.Failed -> {
                    Tx(
                        text = "也可以前往 GitHub Releases 手动下载安装。",
                        color = BxColors.hint,
                        size = 12,
                        lineSpacingSp = 3,
                    )
                    UpdateActionRow(modifier = Modifier.padding(top = 12.dp)) {
                        BxGhostButton(
                            text = "浏览器打开",
                            modifier = Modifier.defaultMinSize(minWidth = 96.dp),
                            onClick = {
                                controller.openReleasePage()
                                closeSignal++
                            },
                        )
                        Spacer(Modifier.width(10.dp))
                        BxPrimaryButton(
                            text = "重试",
                            modifier = Modifier.defaultMinSize(minWidth = 84.dp),
                            onClick = { controller.startDownload() },
                        )
                    }
                }

                UpdateUiState.Idle -> Unit
            }
        }
    }
}

@Composable
private fun UpdateActionRow(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.End,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        content()
    }
}

private fun formatUpdateSize(bytes: Long): String {
    if (bytes <= 0L) return ""
    val mb = bytes / (1024.0 * 1024.0)
    return if (mb >= 1.0) String.format(java.util.Locale.US, "%.1f MB", mb) else "${(bytes / 1024).coerceAtLeast(1)} KB"
}
