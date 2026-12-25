package com.bxdownload;

import android.app.Dialog;
import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.view.Window;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * 统一的圆角矩形弹窗（v4.0）：所有提示 / 确认 / 下载设置弹窗都走这里。
 * 深色渐变圆角面板 + 透明窗口背景 + 弹出时带阻尼缩放入场动画。
 */
public final class RoundDialog {
    private RoundDialog() {}

    public static final class Builder {
        private final Context ctx;
        private String title;
        private String msg;
        private View custom;
        private String posText;
        private String negText;
        private Runnable posAction;
        private boolean canceledOnTouchOutside = true;

        public Builder(Context c) {
            ctx = c;
        }

        public Builder title(String s) {
            title = s;
            return this;
        }

        public Builder message(String s) {
            msg = s;
            return this;
        }

        public Builder view(View v) {
            custom = v;
            return this;
        }

        public Builder positive(String text, Runnable action) {
            posText = text;
            posAction = action;
            return this;
        }

        public Builder negative(String text) {
            negText = text;
            return this;
        }

        public Builder canceledOnTouchOutside(boolean b) {
            canceledOnTouchOutside = b;
            return this;
        }

        public Dialog show() {
            final Dialog dlg = new Dialog(ctx);
            dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);
            final View root = LayoutInflater.from(ctx).inflate(R.layout.dialog_round, null, false);
            dlg.setContentView(root);
            dlg.setCanceledOnTouchOutside(canceledOnTouchOutside);

            DisplayMetrics dm = ctx.getResources().getDisplayMetrics();
            Window w = dlg.getWindow();
            if (w != null) {
                w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
                w.setDimAmount(0.62f);
                w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
                int width = Math.min(dm.widthPixels - Math.round(44 * dm.density), Math.round(420 * dm.density));
                w.setLayout(width, WindowManager.LayoutParams.WRAP_CONTENT);
                w.setGravity(Gravity.CENTER);
            }

            final TextView tvTitle = root.findViewById(R.id.dlg_title);
            final TextView tvMsg = root.findViewById(R.id.dlg_msg);
            final FrameLayout content = root.findViewById(R.id.dlg_content);
            final LinearLayout buttons = root.findViewById(R.id.dlg_buttons);
            final Button btnNeg = root.findViewById(R.id.dlg_neg);
            final Button btnPos = root.findViewById(R.id.dlg_pos);

            if (title != null && !title.isEmpty()) {
                tvTitle.setText(title);
                tvTitle.setVisibility(View.VISIBLE);
            }
            if (msg != null && !msg.isEmpty()) {
                tvMsg.setText(msg);
                tvMsg.setVisibility(View.VISIBLE);
            }
            if (custom != null) {
                if (custom.getParent() instanceof ViewGroup) {
                    ((ViewGroup) custom.getParent()).removeView(custom);
                }
                content.setVisibility(View.VISIBLE);
                content.addView(custom, new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
                // 内容太长时限制高度（里面的 ScrollView 可滚动）
                final int maxH = Math.round(dm.heightPixels * 0.60f);
                content.getViewTreeObserver().addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener() {
                    @Override
                    public boolean onPreDraw() {
                        int h = content.getHeight();
                        content.getViewTreeObserver().removeOnPreDrawListener(this);
                        if (h > maxH) {
                            ViewGroup.LayoutParams lp = content.getLayoutParams();
                            lp.height = maxH;
                            content.setLayoutParams(lp);
                        }
                        return true;
                    }
                });
            }

            if (negText != null && !negText.isEmpty()) {
                btnNeg.setText(negText);
                btnNeg.setVisibility(View.VISIBLE);
                btnNeg.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        dlg.dismiss();
                    }
                });
                Ui.pressFeedback(btnNeg);
            }
            if (posText != null && !posText.isEmpty()) {
                btnPos.setText(posText);
                btnPos.setVisibility(View.VISIBLE);
                btnPos.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        dlg.dismiss();
                        if (posAction != null) {
                            try {
                                posAction.run();
                            } catch (Throwable ignore) {
                            }
                        }
                    }
                });
                Ui.pressFeedback(btnPos);
            }
            if (btnNeg.getVisibility() != View.VISIBLE && btnPos.getVisibility() != View.VISIBLE) {
                buttons.setVisibility(View.GONE);
            }

            dlg.setOnShowListener(d -> Ui.dialogIn(root));
            dlg.show();
            return dlg;
        }
    }
}