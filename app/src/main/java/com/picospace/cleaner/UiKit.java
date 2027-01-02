package com.picospace.cleaner;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.TextView;

final class UiKit {
    static final int BG = Color.rgb(8, 17, 31);
    static final int SIDEBAR = Color.rgb(12, 24, 41);
    static final int CARD = Color.rgb(20, 34, 54);
    static final int CARD_ALT = Color.rgb(25, 42, 65);
    static final int STROKE = Color.rgb(38, 60, 88);
    static final int TEXT = Color.rgb(243, 247, 252);
    static final int SECONDARY = Color.rgb(158, 176, 202);
    static final int MUTED = Color.rgb(116, 137, 166);
    static final int ACCENT = Color.rgb(57, 215, 180);
    static final int BLUE = Color.rgb(92, 169, 250);
    static final int ORANGE = Color.rgb(255, 183, 92);
    static final int PURPLE = Color.rgb(181, 151, 255);
    static final int RED = Color.rgb(255, 111, 125);
    static final int GOLD = Color.rgb(240, 200, 105);
    static final int BATTERY = Color.rgb(126, 222, 148);
    static final int BATTERY_BG = Color.rgb(26, 60, 45);
    static final int GOLD_BG = Color.rgb(64, 53, 30);
    static final int GREEN_BG = Color.rgb(20, 53, 57);
    static final int BLUE_BG = Color.rgb(23, 48, 76);
    static final int ORANGE_BG = Color.rgb(65, 48, 34);
    static final int PURPLE_BG = Color.rgb(48, 40, 76);
    static final int RED_BG = Color.rgb(72, 37, 49);
    static final int IMAGE = Color.rgb(247, 155, 196);
    static final int IMAGE_BG = Color.rgb(64, 38, 52);
    static final int MUSIC = Color.rgb(110, 210, 235);
    static final int MUSIC_BG = Color.rgb(26, 54, 68);

    private UiKit() {}

    static int dp(Context context, float value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }

    static int alpha(int color, int a) {
        return Color.argb(a, Color.red(color), Color.green(color), Color.blue(color));
    }

    static Drawable rounded(int fill, float radiusDp, Context context) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(fill);
        d.setCornerRadius(dp(context, radiusDp));
        return d;
    }

    static Drawable outlined(int fill, int stroke, float radiusDp, float strokeDp, Context context) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(fill);
        d.setCornerRadius(dp(context, radiusDp));
        d.setStroke(Math.max(1, dp(context, strokeDp)), stroke);
        return d;
    }

    static Drawable gradient(int start, int end, float radiusDp, float angle, Context context) {
        GradientDrawable d = new GradientDrawable(GradientDrawable.Orientation.BL_TR,
                new int[]{start, end});
        d.setGradientType(GradientDrawable.LINEAR_GRADIENT);
        d.setCornerRadius(dp(context, radiusDp));
        d.setGradientRadius(Math.max(1, angle));
        return d;
    }

    static Drawable ripple(int normalFill, float radiusDp, Context context) {
        return new RippleDrawable(ColorStateList.valueOf(Color.argb(46, 255, 255, 255)),
                rounded(normalFill, radiusDp, context), null);
    }

    static Drawable rippleOutlined(int normalFill, int stroke, float radiusDp, Context context) {
        return new RippleDrawable(ColorStateList.valueOf(Color.argb(46, 255, 255, 255)),
                outlined(normalFill, stroke, radiusDp, 1, context), null);
    }

    static TextView text(Context context, String value, float sizeSp, int color, boolean bold) {
        TextView view = new TextView(context);
        view.setText(value);
        view.setTextSize(sizeSp);
        view.setTextColor(color);
        view.setTypeface(Typeface.create("sans-serif", bold ? Typeface.BOLD : Typeface.NORMAL));
        view.setIncludeFontPadding(false);
        view.setLineSpacing(0, 1.12f);
        return view;
    }

    static TextView medium(Context context, String value, float sizeSp, int color) {
        TextView view = text(context, value, sizeSp, color, false);
        view.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        return view;
    }

    static TextView button(Context context, String value, int fill, int textColor) {
        TextView view = medium(context, value, 16, textColor);
        view.setGravity(Gravity.CENTER);
        view.setMinHeight(dp(context, 50));
        view.setMinWidth(dp(context, 88));
        view.setPadding(dp(context, 20), dp(context, 12), dp(context, 20), dp(context, 12));
        view.setBackground(ripple(fill, 14, context));
        view.setClickable(true);
        view.setFocusable(true);
        return view;
    }

    static TextView outlineButton(Context context, String value, int textColor, int stroke) {
        TextView view = medium(context, value, 16, textColor);
        view.setGravity(Gravity.CENTER);
        view.setMinHeight(dp(context, 48));
        view.setPadding(dp(context, 20), dp(context, 11), dp(context, 20), dp(context, 11));
        view.setBackground(rippleOutlined(Color.TRANSPARENT, stroke, 14, context));
        view.setClickable(true);
        view.setFocusable(true);
        return view;
    }

    static TextView badge(Context context, String value, int textColor, int fill) {
        TextView view = medium(context, value, 13f, textColor);
        view.setGravity(Gravity.CENTER);
        view.setPadding(dp(context, 12), dp(context, 6), dp(context, 12), dp(context, 6));
        view.setBackground(rounded(fill, 20, context));
        return view;
    }

    /**
     * Large hand/eye friendly checkbox: the view itself is the touch target (place it in a 48dp+
     * slot) while the drawn box keeps a clear, oversized mark for controller-free interaction.
     */
    static final class CheckView extends View implements android.widget.Checkable {
        private final Paint boxFill = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint boxStroke = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint checkStroke = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path checkPath = new Path();
        private final RectF box = new RectF();
        private final float boxDp;
        private final int accent;
        private boolean checked;

        CheckView(Context context, int accent, float boxDp) {
            super(context);
            this.accent = accent;
            this.boxDp = boxDp;
            boxFill.setStyle(Paint.Style.FILL);
            boxStroke.setStyle(Paint.Style.STROKE);
            boxStroke.setStrokeWidth(Math.max(2f, dp(context, 2f)));
            checkStroke.setStyle(Paint.Style.STROKE);
            checkStroke.setStrokeCap(Paint.Cap.ROUND);
            checkStroke.setStrokeJoin(Paint.Join.ROUND);
            checkStroke.setStrokeWidth(Math.max(3f, dp(context, 3f)));
            setClickable(true);
            setFocusable(true);
        }

        @Override public void toggle() {
            setChecked(!checked);
        }

        @Override public void setChecked(boolean value) {
            if (checked == value) return;
            checked = value;
            invalidate();
        }

        @Override public boolean isChecked() {
            return checked;
        }

        @Override public void onInitializeAccessibilityNodeInfo(android.view.accessibility.AccessibilityNodeInfo info) {
            super.onInitializeAccessibilityNodeInfo(info);
            info.setCheckable(true);
            info.setChecked(checked);
            info.setClassName("android.widget.CheckBox");
        }

        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float w = getWidth();
            float h = getHeight();
            if (w <= 0f || h <= 0f) return;
            float size = Math.min(dp(getContext(), boxDp), Math.min(w, h) - dp(getContext(), 4));
            float cx = w / 2f;
            float cy = h / 2f;
            float left = cx - size / 2f;
            float top = cy - size / 2f;
            float right = cx + size / 2f;
            float bottom = cy + size / 2f;
            float radius = size * 0.28f;
            box.set(left, top, right, bottom);
            if (checked) {
                boxFill.setColor(alpha(accent, 72));
                boxStroke.setColor(accent);
                checkStroke.setColor(accent);
            } else {
                boxFill.setColor(alpha(SECONDARY, 28));
                boxStroke.setColor(alpha(SECONDARY, 195));
            }
            canvas.drawRoundRect(box, radius, radius, boxFill);
            canvas.drawRoundRect(box, radius, radius, boxStroke);
            if (checked) {
                checkPath.reset();
                checkPath.moveTo(left + size * 0.24f, top + size * 0.52f);
                checkPath.lineTo(left + size * 0.43f, top + size * 0.72f);
                checkPath.lineTo(left + size * 0.78f, top + size * 0.30f);
                canvas.drawPath(checkPath, checkStroke);
            }
        }
    }

    static CheckBox checkbox(Context context, String contentDescription) {
        CheckBox box = new CheckBox(context);
        box.setButtonTintList(new ColorStateList(
                new int[][]{new int[]{android.R.attr.state_checked}, new int[]{}},
                new int[]{ACCENT, MUTED}));
        box.setContentDescription(contentDescription);
        return box;
    }

    static LinearLayout.LayoutParams lp(int width, int height) {
        return new LinearLayout.LayoutParams(width, height);
    }

    static LinearLayout.LayoutParams lp(int width, int height, float weight) {
        return new LinearLayout.LayoutParams(width, height, weight);
    }

    static LinearLayout row(Context context) {
        LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        return row;
    }

    static View spacer(Context context, int heightDp) {
        View view = new View(context);
        view.setLayoutParams(new LinearLayout.LayoutParams(1, dp(context, heightDp)));
        return view;
    }
}
