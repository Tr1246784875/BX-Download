package com.bxdownload.compose

import android.content.Context
import android.os.Build
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * 界面效果开关（关于页「界面效果」里的两个开关）：
 * - liquidGlass：底部导航液态玻璃（毛玻璃 + vibrancy + 透镜高光）；关闭后底栏用纯色胶囊，省电；
 * - edgeBlur：列表顶部渐进模糊；关闭后列表不再挂模糊层，更流畅。
 * 数值存在 SharedPreferences，下次冷启动继续生效。
 */
/**
 * 当前机型是否支持模糊特效：
 * - 液态玻璃的 AGSL 着色器（COUI blur / lens）需要 Android 13（API 33）起的 RuntimeShader；
 * - 渐进模糊的空间渐变模糊（BlurRadiusSpec.verticalGradient）同样需要 RuntimeShader。
 * 低版本机型会自动降级（液态玻璃 → 纯色胶囊；渐进模糊 → 顶部透明度渐变淡出），关于页两个开关置灰并标注「当前机型不支持」。
 */
fun isBlurEffectsSupported(): Boolean = Build.VERSION.SDK_INT >= 33

object UiSettings {
    private const val PREF = "bx_ui"
    private const val KEY_LIQUID_GLASS = "liquid_glass"
    private const val KEY_EDGE_BLUR = "edge_blur"

    var liquidGlass by mutableStateOf(true)
        private set
    var edgeBlur by mutableStateOf(true)
        private set
    private var loaded = false

    fun ensureLoaded(ctx: Context) {
        if (loaded) return
        val p = ctx.applicationContext.getSharedPreferences(PREF, Context.MODE_PRIVATE)
        liquidGlass = p.getBoolean(KEY_LIQUID_GLASS, true)
        edgeBlur = p.getBoolean(KEY_EDGE_BLUR, true)
        loaded = true
    }

    fun setLiquidGlass(ctx: Context, on: Boolean) {
        ensureLoaded(ctx)
        liquidGlass = on
        ctx.applicationContext.getSharedPreferences(PREF, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_LIQUID_GLASS, on).apply()
    }

    fun setEdgeBlur(ctx: Context, on: Boolean) {
        ensureLoaded(ctx)
        edgeBlur = on
        ctx.applicationContext.getSharedPreferences(PREF, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_EDGE_BLUR, on).apply()
    }
}
