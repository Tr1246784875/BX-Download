package com.bxdownload;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.view.MotionEvent;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.LinearInterpolator;

/**
 * 界面动画小工具（v4.0）：阻尼弹簧动画（下压回弹 / 滑入 / 弹窗弹出）与列表项进场动画。
 * 纯原生属性动画实现，不依赖 androidx。
 */
public final class Ui {
    public interface F {
        void set(float v);
    }

    private Ui() {}

    public static int dp(View v, float d) {
        return Math.round(d * v.getResources().getDisplayMetrics().density);
    }

    /**
     * 欠阻尼弹簧曲线：从 from 出发，带 1 次明显的过冲后回落到 to。
     * f ∈ [0,1]：value = to + (from-to) * e^(-6.2f) * cos(7.2f)
     */
    public static float damp(float from, float to, float f) {
        if (f <= 0f) return from;
        if (f >= 1f) return to;
        return to + (from - to) * (float) (Math.exp(-6.2 * f) * Math.cos(7.2 * f));
    }

    public static void spring(final float from, final float to, long dur, final F set, final Runnable end) {
        ValueAnimator a = ValueAnimator.ofFloat(0f, 1f);
        a.setDuration(dur);
        a.setInterpolator(new LinearInterpolator());
        a.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator an) {
                set.set(damp(from, to, (Float) an.getAnimatedValue()));
            }
        });
        a.addListener(new AnimatorListenerAdapter() {
            private boolean canceled = false;

            @Override
            public void onAnimationCancel(Animator animation) {
                canceled = true;
            }

            @Override
            public void onAnimationEnd(Animator animation) {
                if (!canceled) {
                    set.set(to);
                    if (end != null) end.run();
                }
            }
        });
        a.start();
    }

    public static void springScale(View v, float from, float to, long dur) {
        if (v == null) return;
        spring(from, to, dur, new F() {
            @Override
            public void set(float x) {
                v.setScaleX(x);
                v.setScaleY(x);
            }
        }, null);
    }

    public static void springTranslationX(View v, float to, long dur) {
        if (v == null) return;
        spring(v.getTranslationX(), to, dur, new F() {
            @Override
            public void set(float x) {
                v.setTranslationX(x);
            }
        }, null);
    }

    public static void springTranslationY(View v, float to, long dur) {
        if (v == null) return;
        spring(v.getTranslationY(), to, dur, new F() {
            @Override
            public void set(float x) {
                v.setTranslationY(x);
            }
        }, null);
    }

    /** 页面切换：淡入 + 从下方带阻尼滑入 */
    public static void pageIn(final View v) {
        if (v == null) return;
        v.animate().cancel();
        v.setAlpha(0f);
        v.setTranslationY(dp(v, 22));
        v.setScaleX(0.985f);
        v.setScaleY(0.985f);
        v.animate().alpha(1f).setDuration(200).setInterpolator(new DecelerateInterpolator()).start();
        springTranslationY(v, 0f, 430);
        springScale(v, 0.985f, 1f, 430);
    }

    /** 列表项进场：淡入 + 上移 + 轻微回弹，按 index 错开 40ms */
    public static void enterItem(final View v, int index) {
        if (v == null) return;
        v.animate().cancel();
        v.setAlpha(0f);
        v.setTranslationY(dp(v, 22));
        v.setScaleX(0.97f);
        v.setScaleY(0.97f);
        long delay = Math.min(Math.max(index, 0), 7) * 40L;
        v.postDelayed(new Runnable() {
            @Override
            public void run() {
                v.animate().alpha(1f).setDuration(220).setInterpolator(new DecelerateInterpolator()).start();
                springTranslationY(v, 0f, 420);
                springScale(v, 0.97f, 1f, 420);
            }
        }, delay);
    }

    /** 底栏 tab 点击：先缩一下再阻尼回弹到 1 */
    public static void bump(final View v) {
        if (v == null) return;
        v.animate().cancel();
        spring(0.82f, 1f, 480, new F() {
            @Override
            public void set(float x) {
                v.setScaleX(x);
                v.setScaleY(x);
            }
        }, null);
    }

    /** 按压阻尼反馈：按下缩到 0.93，松手阻尼回到 1（带轻微过冲） */
    public static void pressFeedback(final View v) {
        if (v == null) return;
        v.setOnTouchListener(new View.OnTouchListener() {
            @Override
            public boolean onTouch(final View view, MotionEvent e) {
                int a = e.getActionMasked();
                if (a == MotionEvent.ACTION_DOWN) {
                    view.animate().cancel();
                    view.animate().scaleX(0.93f).scaleY(0.93f).setDuration(90)
                            .setInterpolator(new DecelerateInterpolator()).start();
                } else if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) {
                    view.animate().cancel();
                    float cur = view.getScaleX();
                    if (cur >= 0.99f) cur = 0.93f;
                    spring(cur, 1f, 420, new F() {
                        @Override
                        public void set(float x) {
                            view.setScaleX(x);
                            view.setScaleY(x);
                        }
                    }, null);
                }
                return false;
            }
        });
    }

    /** 弹窗弹出：从底部滑上来（减速滑入 + 淡入，不带弹簧过冲） */
    public static void dialogIn(final View root) {
        if (root == null) return;
        float from = root.getResources().getDisplayMetrics().heightPixels * 0.22f;
        root.setAlpha(0f);
        root.setTranslationY(from);
        root.animate().alpha(1f).translationY(0f).setDuration(300)
                .setInterpolator(new DecelerateInterpolator(1.5f)).start();
    }
}
