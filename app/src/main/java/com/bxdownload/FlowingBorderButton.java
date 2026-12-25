package com.bxdownload;

import android.animation.ValueAnimator;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.util.AttributeSet;
import android.view.animation.LinearInterpolator;
import android.widget.Button;

/**
 * 主按钮（v4.4）：取自 GitHub uiverse-io/galaxy 的 Buttons/AnthonyPreite_kind-fish-73
 * （"gradient, button"：深色按钮 + 循环流动的渐变描边），按暗色平面 UI 改写成原生 View。
 * 边框中一条蓝→青→紫的渐变光带循环流动（6 秒一圈），按下时内底色提亮。
 */
public class FlowingBorderButton extends Button {
    private static final int C1 = 0xFF4D8DFF;
    private static final int C2 = 0xFF40C9FF;
    private static final int C3 = 0xFF8B5CF6;
    private static final long PERIOD_MS = 6000L;

    private final Paint borderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private float radius;
    private float stroke;
    private float phase = 0f;
    private ValueAnimator anim;

    public FlowingBorderButton(Context c) {
        super(c);
        init();
    }

    public FlowingBorderButton(Context c, AttributeSet a) {
        super(c, a);
        init();
    }

    public FlowingBorderButton(Context c, AttributeSet a, int defStyle) {
        super(c, a, defStyle);
        init();
    }

    private void init() {
        setWillNotDraw(false);
        float d = getResources().getDisplayMetrics().density;
        radius = 12f * d;
        stroke = 1.6f * d;
        borderPaint.setStyle(Paint.Style.STROKE);
        borderPaint.setStrokeWidth(stroke);
        fillPaint.setStyle(Paint.Style.FILL);
        fillPaint.setColor(0xFF182340);
        setTextColor(0xFFFFFFFF);
    }

    @Override
    public void setBackgroundColor(int color) {
        super.setBackgroundColor(color);
        fillPaint.setColor(color);
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        startFlow();
    }

    @Override
    protected void onDetachedFromWindow() {
        stopFlow();
        super.onDetachedFromWindow();
    }

    private void startFlow() {
        if (anim != null && anim.isRunning()) return;
        anim = ValueAnimator.ofFloat(0f, 1f);
        anim.setDuration(PERIOD_MS);
        anim.setRepeatCount(ValueAnimator.INFINITE);
        anim.setInterpolator(new LinearInterpolator());
        anim.addUpdateListener(a -> {
            phase = (float) a.getAnimatedValue();
            invalidate();
        });
        anim.start();
    }

    private void stopFlow() {
        if (anim != null) {
            anim.cancel();
            anim = null;
        }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float w = getWidth();
        float h = getHeight();
        if (w <= 0 || h <= 0) {
            super.onDraw(canvas);
            return;
        }
        float inset = stroke / 2f;
        rect.set(inset, inset, w - inset, h - inset);
        // 流动渐变描边：把 [C1,C2,C3,C1] 的线性渐变沿 X 轴循环平移
        float span = w * 1.6f;
        float x0 = -span + phase * (w + span * 2f);
        borderPaint.setShader(new LinearGradient(x0, 0, x0 + span, 0,
                new int[]{C1, C2, C3, C1}, new float[]{0f, 0.33f, 0.66f, 1f}, Shader.TileMode.CLAMP));
        // 底色（按下时提亮）
        fillPaint.setColor(isPressed() ? 0xFF22335C : 0xFF182340);
        float r2 = radius - stroke / 2f;
        canvas.drawRoundRect(rect, r2, r2, fillPaint);
        canvas.drawRoundRect(rect, r2, r2, borderPaint);
        super.onDraw(canvas);
    }

    /** 兼容外部可能调用的着色接口（不使用 tint 时忽略）。 */
    public void setBorderTint(ColorStateList list) {
        invalidate();
    }
}