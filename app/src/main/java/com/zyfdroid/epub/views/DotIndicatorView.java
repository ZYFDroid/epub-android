package com.zyfdroid.epub.views;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.util.AttributeSet;
import android.view.View;

import androidx.annotation.Nullable;

import com.google.android.material.color.MaterialColors;

/**
 * Small page indicator used below the horizontal pinned-books pager.
 *
 * <p>The active dot is filled with the primary colour; inactive dots are outlined so the
 * indicator stays readable in the pure black/white e-ink theme.
 */
public class DotIndicatorView extends View {

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float dotRadius;
    private final float dotGap;
    private final float strokeWidth;
    private final int activeColor;
    private final int inactiveColor;

    private int count;
    private int current;

    public DotIndicatorView(Context context) {
        this(context, null);
    }

    public DotIndicatorView(Context context, @Nullable AttributeSet attrs) {
        this(context, attrs, 0);
    }

    public DotIndicatorView(Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        float density = getResources().getDisplayMetrics().density;
        dotRadius = 3f * density;
        dotGap = 8f * density;
        strokeWidth = 1.25f * density;
        activeColor = MaterialColors.getColor(this,
                com.google.android.material.R.attr.colorPrimary);
        inactiveColor = MaterialColors.getColor(this,
                com.google.android.material.R.attr.colorOnSurfaceVariant);
        setVisibility(GONE);
    }

    public void setDots(int count, int current) {
        int safeCount = Math.max(0, count);
        int safeCurrent = safeCount == 0 ? 0 : Math.max(0, Math.min(safeCount - 1, current));
        boolean changed = this.count != safeCount || this.current != safeCurrent;
        this.count = safeCount;
        this.current = safeCurrent;
        setVisibility(safeCount > 1 ? VISIBLE : GONE);
        if (changed) {
            invalidate();
        }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (count <= 1 || getWidth() <= 0) {
            return;
        }
        float step = dotRadius * 2f + dotGap;
        float total = count * dotRadius * 2f + (count - 1) * dotGap;
        float left = (getWidth() - total) / 2f + dotRadius;
        float centerY = getHeight() / 2f;
        paint.setStrokeWidth(strokeWidth);
        for (int i = 0; i < count; i++) {
            float cx = left + i * step;
            if (i == current) {
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(activeColor);
            } else {
                paint.setStyle(Paint.Style.STROKE);
                paint.setColor(inactiveColor);
            }
            canvas.drawCircle(cx, centerY, dotRadius, paint);
        }
    }
}
