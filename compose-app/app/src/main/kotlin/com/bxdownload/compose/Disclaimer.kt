package com.bxdownload.compose


import com.bxdownload.compose.glassbar.GlassButton
import android.content.Context
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

/**
 * 冷启动提示弹窗：
 * - 每次冷启动软件都先弹出（强调仅供学习交流、不可传播、问题去「关于」里的作者 QQ 频道发帖）；
 * - 标注更新渠道为 QQ 频道并附上频道信息（点击可直接进频道）；
 * - 弹窗里附「赞助作者」入口，点击展开收款二维码；
 * - 底部两个按钮：「知道了」→ 关闭，下次冷启动仍然弹出；「不再提示」→ 记住选择，以后冷启动不再弹出。
 */

private const val DISCLAIMER_PREF = "bx_startup"
private const val KEY_DISCLAIMER_NEVER = "disclaimer_never_show"

/** 是否已经选过「不再提示」。 */
fun isDisclaimerHidden(ctx: Context): Boolean =
    ctx.getSharedPreferences(DISCLAIMER_PREF, Context.MODE_PRIVATE)
        .getBoolean(KEY_DISCLAIMER_NEVER, false)

/** 记住「不再提示」：以后冷启动都不再弹出。 */
fun setDisclaimerHidden(ctx: Context) {
    ctx.getSharedPreferences(DISCLAIMER_PREF, Context.MODE_PRIVATE)
        .edit()
        .putBoolean(KEY_DISCLAIMER_NEVER, true)
        .apply()
}

@Composable
fun StartupDisclaimerDialog(
    onDismiss: () -> Unit,
    onNeverShow: () -> Unit,
) {
    val context = LocalContext.current
    var donateOpen by remember { mutableStateOf(false) }

    BxDialog(
        title = "提示",
        message = "本软件仅供学习交流使用，不可传播，有任何问题可点击关于，加入作者的QQ频道，发帖询问。",
        messageSize = 16,
        messageLineSpacingSp = 4,
        negativeText = "不再提示",
        onNegative = onNeverShow,
        positiveText = "知道了",
        onDismiss = onDismiss,
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // 更新渠道：QQ 频道（附频道名 / 频道号，点击直接进频道）
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(BxColors.buttonBg)
                    .clickFlat { openQqChannel(context) }
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Image(
                    painter = painterResource(R.drawable.ic_channel_pinellia),
                    contentDescription = "QQ频道图标",
                    modifier = Modifier.size(34.dp).clip(RoundedCornerShape(10.dp)),
                    contentScale = ContentScale.Crop,
                )
                Column(modifier = Modifier.weight(1f).padding(start = 10.dp)) {
                    Tx(text = "更新渠道：QQ频道「Pinellia」", color = BxColors.text, size = 14, bold = true)
                }
                Image(
                    painter = painterResource(R.drawable.ic_chevron_right),
                    contentDescription = null,
                    modifier = Modifier.size(14.dp),
                    colorFilter = androidx.compose.ui.graphics.ColorFilter.tint(BxColors.text2),
                )
            }

            Spacer(Modifier.height(8.dp))

            // 赞助作者（点击展开作者收款二维码）
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(BxColors.buttonBg)
                    .clickFlat { donateOpen = !donateOpen }
                    .padding(horizontal = 12.dp, vertical = 10.dp)
                    .animateContentSize(),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Image(
                        painter = painterResource(R.drawable.ic_donate_cup),
                        contentDescription = "赞助作者",
                        modifier = Modifier.size(22.dp),
                    )
                    Column(modifier = Modifier.weight(1f).padding(start = 10.dp)) {
                        Tx(text = "赞助作者", color = BxColors.text, size = 14, bold = true)
                        Tx(text = "请作者喝杯奶茶", color = BxColors.hint, size = 11, modifier = Modifier.padding(top = 1.dp))
                    }
                    GlassButton(
                        onClick = { donateOpen = !donateOpen },
                        tint = BxColors.primary,
                        shape = RoundedCornerShape(999.dp),
                        contentPaddingH = 10.dp,
                        modifier = Modifier.height(28.dp),
                    ) {
                        Tx(
                            text = if (donateOpen) "收起" else "展开",
                            color = BxColors.primary,
                            size = 12,
                            bold = true,
                            maxLines = 1,
                        )
                    }
                }
                if (donateOpen) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(172.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(Color.White)
                                .padding(8.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Image(
                                painter = painterResource(R.drawable.ic_donate_qr),
                                contentDescription = "收款二维码",
                                modifier = Modifier.fillMaxSize(),
                                contentScale = ContentScale.Fit,
                            )
                        }
                        Tx(
                            text = "如果感觉软件做的还不错，可以请作者喝杯奶茶，这是作者继续创作的动力，感谢您的喜欢",
                            color = BxColors.text2,
                            size = 12,
                            textAlign = TextAlign.Center,
                            lineSpacingSp = 3,
                            modifier = Modifier.padding(top = 10.dp),
                        )
                    }
                }
            }
        }
    }
}
