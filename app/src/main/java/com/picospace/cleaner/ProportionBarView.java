package com.picospace.cleaner;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.View;

/** Thin horizontal proportion bar used in the overview legend (track + colored fill). */
final class ProportionBarView extends View {
    private static final int TRACK_COLOR = Color.rgb(30, 55, 76);
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private float fraction;
    private int fillColor = UiKit.BLUE;

    ProportionBarView(Context context) {
        super(context);
        setFocusable(false);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    void setShare(double share, int color) {
        double clamped = Double.isNaN(share) ? 0d : Math.max(0d, Math.min(1d, share));
        fraction = (float) clamped;
        fillColor = color;
        invalidate();
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float w = getWidth();
        float h = getHeight();
        if (w <= 0f || h <= 0f) return;
        float barH = Math.min(h, UiKit.dp(getContext(), 9));
        float top = (h - barH) / 2f;
        float radius = barH / 2f;
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(TRACK_COLOR);
        rect.set(0f, top, w, top + barH);
        canvas.drawRoundRect(rect, radius, radius, paint);
        if (fraction <= 0f) return;
        float fillW = Math.max(barH, w * fraction);
        if (fillW > w) fillW = w;
        paint.setColor(fillColor);
        rect.set(0f, top, fillW, top + barH);
        canvas.drawRoundRect(rect, radius, radius, paint);
    }
}
