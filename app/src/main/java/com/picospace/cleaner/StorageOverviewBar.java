package com.picospace.cleaner;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.View;

/** A thick, rounded stacked bar. All segment widths use the same storage basis. */
final class StorageOverviewBar extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path clip = new Path();
    private final RectF track = new RectF();
    private long[] bytes = new long[0];
    private int[] colors = new int[0];
    private long total;
    private long used;

    StorageOverviewBar(Context context) {
        super(context);
        paint.setStyle(Paint.Style.FILL);
        setFocusable(false);
        setLayerType(View.LAYER_TYPE_SOFTWARE, null);
    }

    /** values are disjoint plotted parts; their sum is the used-space length. */
    void setData(long totalBytes, long usedBytes, long[] values, int[] segmentColors) {
        total = Math.max(0, totalBytes);
        used = Math.max(0, Math.min(total, usedBytes));
        bytes = values == null ? new long[0] : values.clone();
        colors = segmentColors == null ? new int[0] : segmentColors.clone();
        invalidate();
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float w = getWidth();
        float h = getHeight();
        if (w <= 0 || h <= 0) return;
        float radius = h / 2f;
        track.set(0, 0, w, h);
        paint.setColor(Color.rgb(30, 55, 76));
        canvas.drawRoundRect(track, radius, radius, paint);
        if (total <= 0 || used <= 0) return;

        clip.reset();
        clip.addRoundRect(track, radius, radius, Path.Direction.CW);
        canvas.save();
        canvas.clipPath(clip);
        float x = 0f;
        float gap = Math.max(2f, UiKit.dp(getContext(), 2.5f));
        for (int i = 0; i < bytes.length && i < colors.length; i++) {
            long value = Math.max(0, bytes[i]);
            if (value == 0) continue;
            float length = w * (float) ((double) value / total);
            float right = Math.min(w, x + length);
            paint.setColor(colors[i]);
            float end = bytes.length == i + 1 ? right : Math.max(x, right - gap);
            canvas.drawRect(x, 0, end, h, paint);
            x += length;
        }
        canvas.restore();
    }
}
