package com.picospace.cleaner;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.view.View;

/** Compact vertical bar chart used for usage-time and battery overview cards. */
final class UsageBarChartView extends View {
    private final Paint barPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint linePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint valuePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint labelPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF bar = new RectF();
    private String[] labels = new String[0];
    private String[] valueLabels = new String[0];
    private double[] values = new double[0];
    private int accent = UiKit.GOLD;
    private int highlightIndex = -1;
    private int highlightColor = UiKit.ACCENT;

    UsageBarChartView(Context context) {
        super(context);
        barPaint.setStyle(Paint.Style.FILL);
        linePaint.setStyle(Paint.Style.STROKE);
        linePaint.setStrokeWidth(Math.max(1f, UiKit.dp(context, 1)));
        linePaint.setColor(UiKit.alpha(UiKit.STROKE, 190));
        valuePaint.setStyle(Paint.Style.FILL);
        valuePaint.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        valuePaint.setTextAlign(Paint.Align.CENTER);
        labelPaint.setStyle(Paint.Style.FILL);
        labelPaint.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
        labelPaint.setTextAlign(Paint.Align.CENTER);
        labelPaint.setColor(UiKit.SECONDARY);
    }

    void setData(String[] labels, double[] values, String[] valueLabels, int accentColor) {
        setData(labels, values, valueLabels, accentColor, -1, accentColor);
    }

    /** Draws the bar at highlightIndex with a distinct color (used for the system usage bar). */
    void setData(String[] labels, double[] values, String[] valueLabels, int accentColor,
                 int highlightIndex, int highlightColor) {
        this.labels = labels == null ? new String[0] : labels.clone();
        this.values = values == null ? new double[0] : values.clone();
        this.valueLabels = valueLabels == null ? new String[0] : valueLabels.clone();
        this.accent = accentColor;
        this.highlightIndex = highlightIndex;
        this.highlightColor = highlightColor;
        invalidate();
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float w = getWidth();
        float h = getHeight();
        if (w <= 0f || h <= 0f) return;
        int count = Math.min(labels.length, Math.min(values.length, valueLabels.length));
        if (count <= 0) return;

        double max = 0d;
        for (int i = 0; i < count; i++) {
            if (values[i] > max) max = values[i];
        }
        if (max <= 0d) return;

        float left = UiKit.dp(getContext(), 8);
        float right = w - UiKit.dp(getContext(), 8);
        float top = UiKit.dp(getContext(), 28);
        float bottom = h - UiKit.dp(getContext(), 32);
        if (right - left <= 0f || bottom - top <= 0f) return;

        canvas.drawLine(left, bottom, right, bottom, linePaint);
        float slot = (right - left) / count;
        float barWidth = Math.min(UiKit.dp(getContext(), 40), slot * 0.58f);
        float radius = Math.min(UiKit.dp(getContext(), 6), barWidth / 2f);

        float valueSize = UiKit.dp(getContext(), 10.5f);
        float labelSize = UiKit.dp(getContext(), 10.5f);
        float minText = UiKit.dp(getContext(), 8);
        for (int i = 0; i < count; i++) {
            int color = i == highlightIndex ? highlightColor : accent;
            barPaint.setShader(new LinearGradient(0f, top, 0f, bottom,
                    UiKit.alpha(color, 255), UiKit.alpha(color, 120), Shader.TileMode.CLAMP));
            float cx = left + slot * (i + 0.5f);
            double value = Math.max(0d, values[i]);
            float barHeight = value <= 0d ? 0f : Math.max(UiKit.dp(getContext(), 3),
                    (float) (bottom - top) * (float) (value / max));
            float barTop = bottom - barHeight;
            if (barHeight > 0f) {
                bar.set(cx - barWidth / 2f, barTop, cx + barWidth / 2f, bottom);
                canvas.drawRoundRect(bar, radius, radius, barPaint);
                // Square off the bottom corners so bars sit flush on the baseline.
                float squareTop = Math.max(barTop, bottom - radius);
                canvas.drawRect(cx - barWidth / 2f, squareTop, cx + barWidth / 2f, bottom, barPaint);
            }

            String valueText = valueLabels[i] == null ? "" : valueLabels[i];
            valuePaint.setColor(color);
            valuePaint.setTextSize(valueSize);
            float valueWidth = valuePaint.measureText(valueText);
            float maxWidth = slot - UiKit.dp(getContext(), 2);
            if (valueWidth > maxWidth && valueWidth > 0f) {
                valuePaint.setTextSize(Math.max(minText, valueSize * maxWidth / valueWidth));
            }
            canvas.drawText(valueText, cx, Math.max(UiKit.dp(getContext(), 11), barTop - UiKit.dp(getContext(), 6)), valuePaint);

            labelPaint.setTextSize(labelSize);
            String label = fitLabel(labelPaint, labels[i] == null ? "" : labels[i], maxWidth);
            canvas.drawText(label, cx, bottom + UiKit.dp(getContext(), 18), labelPaint);
        }
    }

    private static String fitLabel(Paint paint, String text, float maxWidth) {
        if (text.isEmpty() || paint.measureText(text) <= maxWidth) return text;
        String ellipsis = "…";
        float ellipsisWidth = paint.measureText(ellipsis);
        int end = text.length();
        while (end > 0 && paint.measureText(text, 0, end) + ellipsisWidth > maxWidth) end--;
        return end <= 0 ? ellipsis : text.substring(0, end) + ellipsis;
    }
}
