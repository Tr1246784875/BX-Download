package com.bxdownload;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.view.View;

/**
 * 悬浮胶囊底栏的「磨砂玻璃」背景（v4.2）：
 * 把底下的页面内容按当前位置截一张缩小图 → 模糊 → 在胶囊区域里画出来，再叠一层半透明底色和细描边，
 * 这样底栏能透出下面的内容（类似系统毛玻璃底栏），纯 Java 实现，不依赖系统版本。
 */
public class BlurBackdropView extends View {
    private static final float SCALE = 7f;
    private static final int BLUR_RADIUS = 5;
    private static final int BLUR_PASSES = 2;
    private static final int TINT = 0x8C1A2030;      // 55% 不透明深蓝灰，能透出下面的内容
    private static final int STROKE = 0x40FFFFFF;    // 25% 白描边
    private static final int FALLBACK = 0xE61A2030;

    private View source;
    private Bitmap snap;
    private Bitmap blurred;
    private boolean scheduled = false;
    private long lastSnap = 0;

    private final Paint bmpPaint = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.DITHER_FLAG);
    private final Paint tintPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bgPaint = new Paint();
    private final Path clip = new Path();
    private final RectF rf = new RectF();
    private final Rect src = new Rect();
    private final Rect dst = new Rect();

    private final Runnable doRefresh = new Runnable() {
        @Override
        public void run() {
            scheduled = false;
            lastSnap = SystemClock.uptimeMillis();
            try {
                capture();
            } catch (Throwable ignore) {
            }
            invalidate();
        }
    };

    public BlurBackdropView(Context c, AttributeSet a) {
        super(c, a);
        float d = getResources().getDisplayMetrics().density;
        tintPaint.setColor(TINT);
        bgPaint.setColor(FALLBACK);
        strokePaint.setColor(STROKE);
        strokePaint.setStyle(Paint.Style.STROKE);
        strokePaint.setStrokeWidth(1f * d);
        setWillNotDraw(false);
    }

    public void setSource(View v) {
        source = v;
    }

    /** 内容变化 / 滚动时调用：节流 70ms 重新截屏模糊一次。 */
    public void refresh() {
        if (source == null) return;
        long now = SystemClock.uptimeMillis();
        long wait = 70 - (now - lastSnap);
        if (wait > 0) {
            if (!scheduled) {
                scheduled = true;
                postDelayed(doRefresh, wait);
            }
            return;
        }
        doRefresh.run();
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        refresh();
    }

    private void capture() {
        View s = source;
        if (s == null || s.getWidth() <= 0 || s.getHeight() <= 0 || getWidth() <= 0) return;
        int sw = s.getWidth();
        int sh = s.getHeight();
        int bw = Math.max(8, Math.round(sw / SCALE));
        int bh = Math.max(8, Math.round(sh / SCALE));
        if (snap == null || snap.getWidth() != bw || snap.getHeight() != bh) {
            snap = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888);
        }
        Canvas c = new Canvas(snap);
        c.drawColor(0xFF0F1115);
        c.save();
        c.scale(bw / (float) sw, bh / (float) sh);
        s.draw(c);
        c.restore();
        blurred = boxBlur(snap, BLUR_RADIUS, BLUR_PASSES);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) return;
        float rad = h / 2f;
        rf.set(0, 0, w, h);
        clip.reset();
        clip.addRoundRect(rf, rad, rad, Path.Direction.CW);

        int save = canvas.save();
        canvas.clipPath(clip);
        canvas.drawPaint(bgPaint);
        if (blurred != null && source != null && source.getWidth() > 0 && source.getHeight() > 0) {
            int[] sl = new int[2];
            int[] ml = new int[2];
            source.getLocationInWindow(sl);
            getLocationInWindow(ml);
            float sx = blurred.getWidth() / (float) source.getWidth();
            float sy = blurred.getHeight() / (float) source.getHeight();
            float dx = ml[0] - sl[0];
            float dy = ml[1] - sl[1];
            int l = Math.max(0, Math.min(blurred.getWidth() - 1, (int) (dx * sx)));
            int t = Math.max(0, Math.min(blurred.getHeight() - 1, (int) (dy * sy)));
            int r = Math.min(blurred.getWidth(), Math.max(l + 1, (int) ((dx + w) * sx) + 1));
            int b = Math.min(blurred.getHeight(), Math.max(t + 1, (int) ((dy + h) * sy) + 1));
            src.set(l, t, r, b);
            dst.set(0, 0, w, h);
            try {
                canvas.drawBitmap(blurred, src, dst, bmpPaint);
            } catch (Throwable ignore) {
            }
        }
        canvas.drawRoundRect(rf, rad, rad, tintPaint);
        canvas.restore();
        canvas.drawRoundRect(rf, rad, rad, strokePaint);
    }

    // ---------------- 盒式模糊（两次横向 + 两次纵向，等价近似高斯） ----------------

    private static Bitmap boxBlur(Bitmap in, int r, int passes) {
        int w = in.getWidth();
        int h = in.getHeight();
        int[] pix = new int[w * h];
        in.getPixels(pix, 0, w, 0, 0, w, h);
        int[] tmp = new int[w * h];
        for (int p = 0; p < passes; p++) {
            blurH(pix, tmp, w, h, r);
            blurV(tmp, pix, w, h, r);
        }
        Bitmap out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        out.setPixels(pix, 0, w, 0, 0, w, h);
        return out;
    }

    private static int cl(int v, int lo, int hi) {
        return v < lo ? lo : (v > hi ? hi : v);
    }

    private static void blurH(int[] src, int[] dst, int w, int h, int r) {
        int div = r * 2 + 1;
        for (int y = 0; y < h; y++) {
            int row = y * w;
            int ro = 0, go = 0, bo = 0;
            for (int i = -r; i <= r; i++) {
                int c = src[row + cl(i, 0, w - 1)];
                ro += (c >> 16) & 255;
                go += (c >> 8) & 255;
                bo += c & 255;
            }
            for (int x = 0; x < w; x++) {
                dst[row + x] = 0xFF000000 | ((ro / div) << 16) | ((go / div) << 8) | (bo / div);
                int out = src[row + cl(x - r, 0, w - 1)];
                int in = src[row + cl(x + r + 1, 0, w - 1)];
                ro += ((in >> 16) & 255) - ((out >> 16) & 255);
                go += ((in >> 8) & 255) - ((out >> 8) & 255);
                bo += (in & 255) - (out & 255);
            }
        }
    }

    private static void blurV(int[] src, int[] dst, int w, int h, int r) {
        int div = r * 2 + 1;
        for (int x = 0; x < w; x++) {
            int ro = 0, go = 0, bo = 0;
            for (int i = -r; i <= r; i++) {
                int c = src[cl(i, 0, h - 1) * w + x];
                ro += (c >> 16) & 255;
                go += (c >> 8) & 255;
                bo += c & 255;
            }
            for (int y = 0; y < h; y++) {
                dst[y * w + x] = 0xFF000000 | ((ro / div) << 16) | ((go / div) << 8) | (bo / div);
                int out = src[cl(y - r, 0, h - 1) * w + x];
                int in = src[cl(y + r + 1, 0, h - 1) * w + x];
                ro += ((in >> 16) & 255) - ((out >> 16) & 255);
                go += ((in >> 8) & 255) - ((out >> 8) & 255);
                bo += (in & 255) - (out & 255);
            }
        }
    }
}