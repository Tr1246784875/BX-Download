package com.bxdownload.compose



import androidx.compose.foundation.shape.RoundedCornerShape
import com.bxdownload.compose.glassbar.GlassButton
import android.annotation.SuppressLint
import android.graphics.Color as AColor
import android.os.Bundle
import android.view.ViewGroup
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.Composable
import androidx.compose.ui.viewinterop.AndroidView
import java.util.Locale

/**
 * 抖音作品预览页：
 *  - 视频：WebView 内嵌 HTML5 &lt;video&gt; 直接播放解析出的无水印地址（自带进度条 / 暂停 / 全屏按钮）；
 *  - 图集：HTML5 横向滑动查看全部图片，底部显示「当前 / 总数」。
 * 只做预览，不落盘；下载回到「链接」页的抖音卡片点下载。
 */
class DouyinPreviewActivity : ComponentActivity() {
    companion object {
        const val EXTRA_TYPE = "dy_preview_type"
        const val EXTRA_TITLE = "dy_preview_title"
        const val EXTRA_VIDEO = "dy_preview_video"
        const val EXTRA_COVER = "dy_preview_cover"
        const val EXTRA_IMAGES = "dy_preview_images"
        const val EXTRA_INDEX = "dy_preview_index"

        const val TYPE_VIDEO = "video"
        const val TYPE_GALLERY = "gallery"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        try {
            enableEdgeToEdge(
                statusBarStyle = SystemBarStyle.dark(AColor.TRANSPARENT),
                navigationBarStyle = SystemBarStyle.dark(AColor.TRANSPARENT),
            )
        } catch (_: Throwable) {
        }
        val type = intent.getStringExtra(EXTRA_TYPE) ?: TYPE_VIDEO
        val title = intent.getStringExtra(EXTRA_TITLE).orEmpty().ifBlank { "抖音预览" }
        val video = intent.getStringExtra(EXTRA_VIDEO).orEmpty()
        val cover = intent.getStringExtra(EXTRA_COVER).orEmpty()
        val images = intent.getStringArrayListExtra(EXTRA_IMAGES) ?: ArrayList()
        val startIndex = intent.getIntExtra(EXTRA_INDEX, 0)
        if (type == TYPE_VIDEO && video.isBlank()) {
            finish()
            return
        }
        if (type == TYPE_GALLERY && images.isEmpty()) {
            finish()
            return
        }
        setContent {
            BxTheme {
                DouyinPreviewScreen(
                    type = type,
                    title = title,
                    videoUrl = video,
                    coverUrl = cover,
                    images = images,
                    startIndex = startIndex,
                    onBack = { finish() },
                )
            }
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun DouyinPreviewScreen(
    type: String,
    title: String,
    videoUrl: String,
    coverUrl: String,
    images: List<String>,
    startIndex: Int,
    onBack: () -> Unit,
) {
    BackHandler { onBack() }
    val html = if (type == DouyinPreviewActivity.TYPE_GALLERY) {
        buildGalleryHtml(images, startIndex.coerceIn(0, (images.size - 1).coerceAtLeast(0)))
    } else {
        buildVideoHtml(videoUrl, coverUrl)
    }
    val titleText = if (type == DouyinPreviewActivity.TYPE_GALLERY) {
        "$title · 图集 ${images.size} 张"
    } else {
        title
    }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black),
    ) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                WebView(ctx).apply {
                    layoutParams = ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT,
                    )
                    setBackgroundColor(AColor.BLACK)
                    overScrollMode = WebView.OVER_SCROLL_NEVER
                    settings.apply {
                        javaScriptEnabled = true
                        domStorageEnabled = false
                        allowFileAccess = false
                        allowContentAccess = false
                        mediaPlaybackRequiresUserGesture = false
                        builtInZoomControls = false
                        displayZoomControls = false
                        loadWithOverviewMode = true
                        useWideViewPort = true
                        cacheMode = WebSettings.LOAD_DEFAULT
                    }
                    webViewClient = WebViewClient()
                    webChromeClient = WebChromeClient()
                    loadDataWithBaseURL(
                        "https://www.douyin.com/",
                        html,
                        "text/html",
                        "UTF-8",
                        null,
                    )
                }
            },
        )

        // 顶部返回栏（半透明渐变，避免挡住视频 / 图片主体）
        Box(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .height(104.dp)
                .background(
                    Brush.verticalGradient(listOf(Color(0xCC000000), Color.Transparent)),
                ),
        )
        Row(
            modifier = Modifier
                .align(Alignment.TopStart)
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(start = 6.dp, top = 4.dp, end = 14.dp)
                .height(48.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            GlassButton(
                onClick = { onBack() },
                tint = Color.White,
                shape = RoundedCornerShape(999.dp),
                contentPaddingH = 0.dp,
                modifier = Modifier.size(40.dp),
            ) {
                // 不再用字体字符「‹」：不同字体的字形边距 / 基线不同，会在圆形按钮里明显偏右偏下。
                // 直接在 20dp 画布内画几何居中的圆角折线，箭头在 40dp 胶囊中水平垂直都居中。
                Canvas(modifier = Modifier.size(20.dp)) {
                    val w = size.width
                    val h = size.height
                    val chevron = Path().apply {
                        moveTo(w * 0.64f, h * 0.16f)
                        lineTo(w * 0.34f, h * 0.50f)
                        lineTo(w * 0.64f, h * 0.84f)
                    }
                    drawPath(
                        path = chevron,
                        color = Color.White,
                        style = Stroke(
                            width = 2.2.dp.toPx(),
                            cap = StrokeCap.Round,
                            join = StrokeJoin.Round,
                        ),
                    )
                }
            }
            Tx(
                text = titleText,
                color = Color.White,
                size = 15,
                bold = true,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).padding(start = 2.dp),
            )
        }
    }
}

private fun escAttr(s: String): String {
    return s.replace("&", "&amp;")
        .replace("\"", "&quot;")
        .replace("'", "&#39;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
}

private fun buildVideoHtml(videoUrl: String, coverUrl: String): String {
    val v = escAttr(videoUrl)
    val p = escAttr(coverUrl)
    val poster = if (p.isNotEmpty()) " poster=\"$p\"" else ""
    return """<!DOCTYPE html><html><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1,maximum-scale=1,user-scalable=no">
<style>
html,body{margin:0;padding:0;height:100%;background:#000;overflow:hidden;}
#wrap{position:fixed;left:0;top:0;right:0;bottom:0;display:flex;align-items:center;justify-content:center;background:#000;}
video{width:100%;height:100%;object-fit:contain;background:#000;outline:none;}
</style></head><body>
<div id="wrap"><video src="$v"$poster controls playsinline webkit-playsinline x5-playsinline autoplay preload="auto"></video></div>
</body></html>"""
}

private fun buildGalleryHtml(images: List<String>, initialIndex: Int = 0): String {
    val n = images.size
    val init = initialIndex.coerceIn(0, (n - 1).coerceAtLeast(0))
    val slides = StringBuilder()
    for ((i, u) in images.withIndex()) {
        slides.append("<div class=\"slide\"><img alt=\"图片 ")
            .append(i + 1)
            .append("\" src=\"")
            .append(escAttr(u))
            .append("\"></div>")
    }
    return """<!DOCTYPE html><html><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1,maximum-scale=3,user-scalable=yes">
<style>
html,body{margin:0;padding:0;height:100%;background:#000;overflow:hidden;}
#pager{position:fixed;left:0;top:0;right:0;bottom:0;display:flex;overflow-x:auto;overflow-y:hidden;
  scroll-snap-type:x mandatory;-webkit-overflow-scrolling:touch;scrollbar-width:none;}
#pager::-webkit-scrollbar{display:none;width:0;height:0;}
.slide{flex:0 0 100vw;width:100vw;height:100vh;display:flex;align-items:center;justify-content:center;
  scroll-snap-align:center;scroll-snap-stop:always;}
.slide img{max-width:100vw;max-height:100vh;width:auto;height:auto;object-fit:contain;display:block;
  user-select:none;-webkit-user-drag:none;}
#counter{position:fixed;left:50%;bottom:26px;transform:translateX(-50%);color:#fff;font:14px/1.4 -apple-system,
  "Helvetica Neue",Arial,sans-serif;background:rgba(0,0,0,.55);padding:6px 14px;border-radius:999px;
  pointer-events:none;z-index:10;letter-spacing:.5px;}
</style></head><body>
<div id="pager">$slides</div>
<div id="counter">${init + 1} / $n</div>
<script>
(function(){
  var p=document.getElementById('pager');
  var c=document.getElementById('counter');
  var n=$n, cur=$init, t=null;
  function upd(){
    var i=Math.round(p.scrollLeft/Math.max(1,window.innerWidth));
    if(i<0)i=0; if(i>n-1)i=n-1;
    cur=i;
    c.textContent=(i+1)+' / '+n;
  }
  function jump(){
    var w=window.innerWidth;
    if(w>0) p.scrollLeft=cur*w;
    c.textContent=(cur+1)+' / '+n;
  }
  p.addEventListener('scroll',function(){
    if(t)clearTimeout(t);
    t=setTimeout(upd,50);
  },{passive:true});
  window.addEventListener('resize',jump);
  requestAnimationFrame(function(){ requestAnimationFrame(jump); });
})();
</script>
</body></html>"""
}