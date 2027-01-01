package com.picospace.cleaner;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.view.View;

/** Poster-style thick donut chart: dark track, colored segments and used space in the center. */
final class StorageDonutView extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF arc = new RectF();
    private long[] bytes = new long[0];
    private int[] colors = new int[0];
    private long used;

    StorageDonutView(Context context) {
        super(context);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.BUTT);
        setFocusable(false);
        setLayerType(View.LAYER_TYPE_SOFTWARE, null);
    }

    void setData(long usedBytes, long[] values, int[] segmentColors) {
        used = Math.max(0L, usedBytes);
        bytes = values == null ? new long[0] : values.clone();
        colors = segmentColors == null ? new int[0] : segmentColors.clone();
        invalidate();
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float w = getWidth();
        float h = getHeight();
        if (w <= 0f || h <= 0f) return;
        float size = Math.min(w, h);
        float cx = w / 2f;
        float cy = h / 2f;
        float stroke = Math.max(UiKit.dp(getContext(), 14), size * 0.15f);
        float radius = (size - stroke) / 2f - UiKit.dp(getContext(), 4);
        if (radius <= 0f) return;
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(stroke);
        paint.setColor(Color.rgb(30, 55, 76));
        canvas.drawCircle(cx, cy, radius, paint);

        arc.set(cx - radius, cy - radius, cx + radius, cy + radius);
        if (used > 0L) {
            float start = -90f;
            float gap = 1.6f;
            int visible = 0;
            for (int i = 0; i < bytes.length && i < colors.length; i++) {
                if (bytes[i] > 0L) visible++;
            }
            for (int i = 0; i < bytes.length && i < colors.length; i++) {
                long value = Math.max(0L, bytes[i]);
                if (value == 0L) continue;
                float sweep = 360f * (float) ((double) value / (double) used);
                if (sweep <= 0.05f) continue;
                paint.setColor(colors[i]);
                float drawSweep = sweep;
                if (visible > 1 && sweep > gap * 2f) drawSweep = sweep - gap;
                canvas.drawArc(arc, start, drawSweep, false, paint);
                start += sweep;
            }
        }
        drawCenterText(canvas, cx, cy, radius);
    }

    private void drawCenterText(Canvas canvas, float cx, float cy, float radius) {
        String value = used > 0L ? StorageScanner.formatBytes(used) : "0 B";
        float maxWidth = radius * 1.55f;
        paint.setStyle(Paint.Style.FILL);
        paint.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        float valueSize = radius * 0.48f;
        paint.setTextSize(valueSize);
        float measured = paint.measureText(value);
        if (measured > maxWidth && measured > 0f) {
            valueSize = Math.max(UiKit.dp(getContext(), 11), valueSize * maxWidth / measured);
            paint.setTextSize(valueSize);
        }
        float valueY = cy - radius * 0.08f;
        paint.setTextAlign(Paint.Align.CENTER);
        paint.setColor(UiKit.TEXT);
        canvas.drawText(value, cx, valueY, paint);

        paint.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        paint.setTextSize(Math.max(UiKit.dp(getContext(), 10), radius * 0.24f));
        paint.setColor(UiKit.SECONDARY);
        canvas.drawText("已用", cx, valueY + Math.max(UiKit.dp(getContext(), 16), radius * 0.34f), paint);
    }
}
