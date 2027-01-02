package com.picospace.cleaner;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;

/**
 * Dual-handle range slider used for picking a time range inside the current period
 * (24-hour day bar with 2-hour ticks, 7-day week bar, or day-of-month bar).
 */
final class RangeSliderView extends View {
    interface Listener {
        void onRangeChanged(int startUnit, int endUnit, boolean finished);
    }

    interface Formatter {
        String format(int startUnit, int endUnit);
    }

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private final float density;

    private int maxUnit = 24;
    private int step = 2;
    private int minSpan = 2;
    private int startUnit = 0;
    private int endUnit = 24;
    private float[] tickPositions = new float[0];
    private float[] labelPositions = new float[0];
    private String[] labelTexts = new String[0];
    private int accent = UiKit.ACCENT;
    private Formatter formatter;
    private Listener listener;
    private boolean draggingStart = true;
    private boolean dragging;
    private boolean changedDuringDrag;

    RangeSliderView(Context context) {
        super(context);
        density = context.getResources().getDisplayMetrics().density;
        setClickable(true);
        setFocusable(true);
    }

    void configure(int maxUnit, int step, int minSpan, float[] tickPositions,
                   float[] labelPositions, String[] labelTexts, int accent) {
        this.maxUnit = Math.max(1, maxUnit);
        this.step = Math.max(1, step);
        this.minSpan = Math.max(1, minSpan);
        this.tickPositions = tickPositions == null ? new float[0] : tickPositions;
        this.labelPositions = labelPositions == null ? new float[0] : labelPositions;
        this.labelTexts = labelTexts == null ? new String[0] : labelTexts;
        this.accent = accent;
        if (endUnit > this.maxUnit || endUnit <= startUnit) {
            startUnit = 0;
            endUnit = this.maxUnit;
        }
        invalidate();
    }

    void setRange(int startUnit, int endUnit) {
        int s = Math.max(0, Math.min(maxUnit, startUnit));
        int e = Math.max(0, Math.min(maxUnit, endUnit));
        if (e <= s) {
            s = 0;
            e = maxUnit;
        }
        this.startUnit = s;
        this.endUnit = e;
        updateContentDescription();
        invalidate();
    }

    void setFormatter(Formatter formatter) {
        this.formatter = formatter;
        updateContentDescription();
    }

    void setListener(Listener listener) {
        this.listener = listener;
    }

    private float dp(float value) {
        return value * density;
    }

    private float trackLeft() {
        return dp(22);
    }

    private float trackRight() {
        return Math.max(trackLeft() + dp(40), getWidth() - dp(22));
    }

    private float unitToX(float unit) {
        float left = trackLeft();
        float right = trackRight();
        return left + (right - left) * (unit / (float) maxUnit);
    }

    private float xToUnit(float x) {
        float left = trackLeft();
        float right = trackRight();
        float ratio = (x - left) / Math.max(1f, right - left);
        float unit = ratio * maxUnit;
        float snapped = Math.round(unit / step) * step;
        return Math.max(0f, Math.min(maxUnit, snapped));
    }

    @Override protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int width = MeasureSpec.getSize(widthMeasureSpec);
        int height = (int) dp(94);
        int heightMode = MeasureSpec.getMode(heightMeasureSpec);
        if (heightMode == MeasureSpec.EXACTLY) height = MeasureSpec.getSize(heightMeasureSpec);
        setMeasuredDimension(width, height);
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int width = getWidth();
        int height = getHeight();
        if (width <= 0 || height <= 0) return;
        float left = trackLeft();
        float right = trackRight();
        float trackTop = dp(34);
        float trackHeight = dp(8);
        float trackBottom = trackTop + trackHeight;
        float radius = trackHeight / 2f;

        float xStart = unitToX(startUnit);
        float xEnd = unitToX(endUnit);

        // Track background
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(UiKit.STROKE);
        rect.set(left, trackTop, right, trackBottom);
        canvas.drawRoundRect(rect, radius, radius, paint);

        // Selected span
        paint.setColor(accent);
        rect.set(xStart, trackTop, xEnd, trackBottom);
        canvas.drawRoundRect(rect, radius, radius, paint);

        // Ticks and labels
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(dp(1.5f));
        paint.setColor(UiKit.alpha(UiKit.MUTED, 170));
        float tickTop = trackBottom + dp(4);
        float tickBottom = tickTop + dp(8);
        for (float pos : tickPositions) {
            float x = left + (right - left) * (pos / (float) maxUnit);
            canvas.drawLine(x, tickTop, x, tickBottom, paint);
        }
        paint.setStyle(Paint.Style.FILL);
        paint.setTextSize(dp(11));
        paint.setTextAlign(Paint.Align.CENTER);
        float labelBaseline = tickBottom + dp(14);
        for (int i = 0; i < labelPositions.length && i < labelTexts.length; i++) {
            if (labelTexts[i] == null || labelTexts[i].isEmpty()) continue;
            float x = left + (right - left) * (labelPositions[i] / (float) maxUnit);
            float textWidth = paint.measureText(labelTexts[i]);
            float clamped = Math.max(textWidth / 2f, Math.min(width - textWidth / 2f, x));
            paint.setColor(UiKit.SECONDARY);
            canvas.drawText(labelTexts[i], clamped, labelBaseline, paint);
        }

        // Selected range caption above the track
        if (formatter != null) {
            String caption = formatter.format(startUnit, endUnit);
            paint.setTextSize(dp(13));
            paint.setTextAlign(Paint.Align.CENTER);
            paint.setColor(accent);
            float textWidth = paint.measureText(caption);
            float center = (xStart + xEnd) / 2f;
            float clamped = Math.max(textWidth / 2f + dp(4), Math.min(width - textWidth / 2f - dp(4), center));
            canvas.drawText(caption, clamped, dp(22), paint);
        }

        // Handles
        float handleRadius = dp(13);
        float handleY = trackTop + trackHeight / 2f;
        for (int i = 0; i < 2; i++) {
            float x = i == 0 ? xStart : xEnd;
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(UiKit.BG);
            canvas.drawCircle(x, handleY, handleRadius + dp(3), paint);
            paint.setColor(accent);
            canvas.drawCircle(x, handleY, handleRadius, paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(dp(2));
            paint.setColor(UiKit.BG);
            canvas.drawCircle(x, handleY, handleRadius - dp(4), paint);
        }
    }

    @Override public boolean onTouchEvent(MotionEvent event) {
        if (!isEnabled()) return false;
        float x = event.getX();
        float y = event.getY();
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                float startX = unitToX(startUnit);
                float endX = unitToX(endUnit);
                float distStart = Math.abs(x - startX);
                float distEnd = Math.abs(x - endX);
                draggingStart = distStart <= distEnd;
                dragging = true;
                changedDuringDrag = false;
                getParent().requestDisallowInterceptTouchEvent(true);
                float snapped = xToUnit(x);
                if (Math.min(distStart, distEnd) > dp(26)) {
                    // Tapping elsewhere moves the nearest handle to the touch position.
                    applyDrag(snapped);
                    invalidate();
                }
                return true;
            case MotionEvent.ACTION_MOVE:
                if (!dragging) return false;
                applyDrag(xToUnit(x));
                invalidate();
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                if (dragging) {
                    dragging = false;
                    getParent().requestDisallowInterceptTouchEvent(false);
                    if (event.getActionMasked() == MotionEvent.ACTION_UP) performClick();
                    if (changedDuringDrag && listener != null) {
                        listener.onRangeChanged(startUnit, endUnit, true);
                    }
                }
                return true;
            default:
                return super.onTouchEvent(event);
        }
    }

    private void applyDrag(float snappedUnit) {
        if (draggingStart) {
            int newStart = (int) Math.max(0, Math.min(endUnit - minSpan, snappedUnit));
            if (newStart != startUnit) {
                startUnit = newStart;
                changedDuringDrag = true;
                updateContentDescription();
            }
        } else {
            int newEnd = (int) Math.max(startUnit + minSpan, Math.min(maxUnit, snappedUnit));
            if (newEnd != endUnit) {
                endUnit = newEnd;
                changedDuringDrag = true;
                updateContentDescription();
            }
        }
    }

    @Override public boolean performClick() {
        return super.performClick();
    }

    private void updateContentDescription() {
        String range = formatter != null ? formatter.format(startUnit, endUnit) : (startUnit + "–" + endUnit);
        setContentDescription("时间范围选择条，当前 " + range + "，可拖动两端调整");
    }
}
