package com.bxdownload.compose


import com.bxdownload.compose.glassbar.GlassButton
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/**
 * 普通链接解析结果卡片：自动解析后把识别出的链接列在输入框下方，
 * 每条可勾选 / 单独点「下载」，底部可一键「下载所选」。
 */
@Composable
fun DirectResultCard(
    links: List<String>,
    problems: List<String>,
    selected: Set<Int>,
    onToggle: (Int) -> Unit,
    onSelectAll: () -> Unit,
    onClearSelection: () -> Unit,
    onDownloadOne: (Int) -> Unit,
    onDownloadSelected: () -> Unit,
) {
    val count = links.size
    val allSelected = count > 0 && selected.size == count
    BxCard(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 12.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Tx(text = "解析结果", color = BxColors.text, size = 15, bold = true)
                Spacer(Modifier.width(8.dp))
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(BxColors.primary.copy(alpha = 0.16f))
                        .padding(horizontal = 8.dp, vertical = 3.dp),
                ) {
                    Tx(text = "$count 条链接", color = BxColors.primary, size = 10, bold = true, maxLines = 1)
                }
                Spacer(Modifier.weight(1f))
                GlassButton(
                    onClick = { if (allSelected) onClearSelection() else onSelectAll() },
                    tint = BxColors.primary,
                    shape = RoundedCornerShape(999.dp),
                    contentPaddingH = 10.dp,
                    modifier = Modifier.height(28.dp),
                ) {
                    Tx(
                        text = if (allSelected) "取消全选" else "全选",
                        color = BxColors.primary,
                        size = 12,
                        bold = true,
                        maxLines = 1,
                    )
                }
            }
            if (problems.isNotEmpty()) {
                Tx(
                    text = "已忽略 ${problems.size} 行无法识别的内容",
                    color = BxColors.hint,
                    size = 11,
                    modifier = Modifier.padding(top = 5.dp),
                )
            }
            Tx(
                text = "勾选需要下载的链接，再点下方「下载所选」或单条右侧「下载」",
                color = BxColors.hint,
                size = 11,
                lineSpacingSp = 2,
                modifier = Modifier.padding(top = 5.dp),
            )
            Spacer(Modifier.height(11.dp))

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                links.forEachIndexed { index, url ->
                    val isSel = index in selected
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(BxColors.surface2)
                            .pressClickable { onToggle(index) }
                            .padding(start = 8.dp, top = 9.dp, end = 9.dp, bottom = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        // 勾选框
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .pressClickable { onToggle(index) },
                            contentAlignment = Alignment.Center,
                        ) {
                            val circle = RoundedCornerShape(999.dp)
                            Box(
                                modifier = Modifier
                                    .size(21.dp)
                                    .clip(circle)
                                    .background(if (isSel) BxColors.primary else Color.Transparent)
                                    .then(
                                        if (isSel) Modifier
                                        else Modifier.border(1.5.dp, BxColors.hint, circle),
                                    ),
                                contentAlignment = Alignment.Center,
                            ) {
                                if (isSel) {
                                    Tx(text = "✓", color = Color.White, size = 12, bold = true, maxLines = 1)
                                }
                            }
                        }
                        Spacer(Modifier.width(4.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Tx(
                                text = "链接 ${index + 1}",
                                color = BxColors.text,
                                size = 13,
                                bold = true,
                                maxLines = 1,
                            )
                            Tx(
                                text = BxBridge.shorten(url, 72),
                                color = BxColors.hint,
                                size = 11,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(top = 3.dp),
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        BxOutlineButton(
                            text = "下载",
                            tint = BxColors.primary,
                            bold = true,
                            fontSize = 12,
                            height = 34.dp,
                            paddingH = 13.dp,
                            corner = 12.dp,
                            onClick = { onDownloadOne(index) },
                        )
                    }
                }
            }

            Spacer(Modifier.height(12.dp))
            BxPrimaryButton(
                text = if (selected.isEmpty()) "下载所选" else "下载所选 (${selected.size})",
                modifier = Modifier.fillMaxWidth(),
                height = 44.dp,
                paddingH = 0.dp,
                corner = 16.dp,
                fontSize = 15,
                enabled = selected.isNotEmpty(),
                onClick = onDownloadSelected,
            )
        }
    }
}
