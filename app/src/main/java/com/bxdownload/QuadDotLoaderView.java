package com.bxdownload;

import android.animation.ValueAnimator;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.util.AttributeSet;
import android.view.View;
import android.view.animation.LinearInterpolator;

/**
 * 加载指示器（v4.4）：取自 GitHub uiverse-io/galaxy 的 loaders/AbanoubMagdy1_evil-bullfrog-30
 * （四个小圆点在方形四角，整体匀速旋转），按暗色 UI 改写成原生 View。
 * 用来替换网盘卡片里“正在读取文件列表”的横向进度条。
 */
public class QuadDotLoaderView extends View {
    private final Paint dot = new Paint(Paint.ANTI_ALIAS_FLAG);
    private int color = 0xFF4D8DFF;
    private float angle = 0f;
    private ValueAnimator anim;

    public QuadDotLoaderView(Context c) {
        super(c);
    }

    public QuadDotLoaderView(Context c, AttributeSet a) {
        super(c, a);
    }

    public QuadDotLoaderView(Context c, AttributeSet a, int def) {
        super(c, a, def);
    }

    /** 兼容 ProgressBar 的着色接口。 */
    public void setIndeterminateTintList(ColorStateList list) {
        if (list != null) color = list.getDefaultColor();
        invalidate();
    }

    /** 兼容 ProgressBar 的着色接口。 */
    public void setProgressTintList(ColorStateList list) {
        if (list != null) color = list.getDefaultColor();
        invalidate();
    }

    /** 兼容 ProgressBar 接口（此加载器是无限旋转的，不需要进度值）。 */
    public void setProgress(int p) {
    }

    public void setDotColor(int c) {
        color = c;
        invalidate();
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (anim == null || !anim.isRunning()) {
            anim = ValueAnimator.ofFloat(0f, 360f);
            anim.setDuration(2000);
            anim.setRepeatCount(ValueAnimator.INFINITE);
            anim.setInterpolator(new LinearInterpolator());
            anim.addUpdateListener(a -> {
                angle = (float) a.getAnimatedValue();
                invalidate();
            });
            anim.start();
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        if (anim != null) {
            anim.cancel();
            anim = null;
        }
        super.onDetachedFromWindow();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float w = getWidth();
        float h = getHeight();
        if (w <= 0 || h <= 0) return;
        float size = Math.min(w, h);
        float r = size * 0.17f;
        float pad = r + 1f;
        dot.setColor(color);
        int save = canvas.save();
        canvas.rotate(angle, w / 2f, h / 2f);
        canvas.drawCircle(pad, pad, r, dot);
        canvas.drawCircle(w - pad, pad, r, dot);
        canvas.drawCircle(pad, h - pad, r, dot);
        canvas.drawCircle(w - pad, h - pad, r, dot);
        canvas.restoreToCount(save);
    }
}