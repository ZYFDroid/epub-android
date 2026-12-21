package com.zyfdroid.epub.views;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.text.TextPaint;
import android.text.TextUtils;
import android.util.AttributeSet;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.widget.AppCompatTextView;

import java.util.ArrayList;
import java.util.List;

/**
 * Title view for the narrow landscape header.
 *
 * <p>Chinese text is laid out upright, one character per row. Latin titles are rotated 90
 * degrees instead so a long English folder name does not become an unreadably tall column.
 */
public class VerticalTextView extends AppCompatTextView {

    private static final String ELLIPSIS = "…";

    public VerticalTextView(@NonNull Context context) {
        super(context);
    }

    public VerticalTextView(@NonNull Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
    }

    public VerticalTextView(@NonNull Context context, @Nullable AttributeSet attrs,
                            int defStyleAttr) {
        super(context, attrs, defStyleAttr);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        CharSequence raw = getText();
        if (raw == null) {
            return;
        }
        String text = raw.toString().trim().replace('\n', ' ').replace('\r', ' ');
        if (text.isEmpty()) {
            return;
        }
        int contentLeft = getPaddingLeft();
        int contentTop = getPaddingTop();
        int contentWidth = getWidth() - contentLeft - getPaddingRight();
        int contentHeight = getHeight() - contentTop - getPaddingBottom();
        if (contentWidth <= 0 || contentHeight <= 0) {
            return;
        }

        Paint paint = getPaint();
        paint.setColor(getCurrentTextColor());
        Paint.Align oldAlign = paint.getTextAlign();
        paint.setTextAlign(Paint.Align.CENTER);
        if (hasCjk(text)) {
            drawStacked(canvas, text, paint, contentLeft, contentTop, contentWidth, contentHeight);
        } else {
            drawRotated(canvas, text, paint, contentLeft, contentTop, contentWidth, contentHeight);
        }
        paint.setTextAlign(oldAlign);
    }

    private static void drawStacked(Canvas canvas, String text, Paint paint,
                                    int left, int top, int width, int height) {
        Paint.FontMetrics metrics = paint.getFontMetrics();
        float lineHeight = paint.getFontSpacing();
        if (lineHeight <= 0f) {
            lineHeight = metrics.descent - metrics.ascent;
        }
        List<String> glyphs = splitCodePoints(text);
        int capacity = Math.max(1, (int) Math.floor(height / lineHeight));
        if (glyphs.size() > capacity) {
            glyphs = new ArrayList<>(glyphs.subList(0, Math.max(0, capacity - 1)));
            glyphs.add(ELLIPSIS);
        }
        float totalHeight = glyphs.size() * lineHeight;
        float centerX = left + width / 2f;
        float startY = top + (height - totalHeight) / 2f;
        for (int i = 0; i < glyphs.size(); i++) {
            float baseline = startY + i * lineHeight - metrics.ascent;
            canvas.drawText(glyphs.get(i), centerX, baseline, paint);
        }
    }

    private static void drawRotated(Canvas canvas, String text, Paint paint,
                                    int left, int top, int width, int height) {
        TextPaint textPaint = new TextPaint(paint);
        CharSequence shortened = TextUtils.ellipsize(
                text, textPaint, height, TextUtils.TruncateAt.END);
        Paint.FontMetrics metrics = paint.getFontMetrics();
        canvas.save();
        canvas.translate(left + width / 2f, top + height / 2f);
        canvas.rotate(90f);
        canvas.drawText(shortened.toString(), 0f,
                -(metrics.ascent + metrics.descent) / 2f, paint);
        canvas.restore();
    }

    private static boolean hasCjk(String text) {
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if ((c >= '\u2E80' && c <= '\u9FFF')
                    || (c >= '\uF900' && c <= '\uFAFF')
                    || (c >= '\uFF00' && c <= '\uFFEF')) {
                return true;
            }
        }
        return false;
    }

    private static List<String> splitCodePoints(String text) {
        List<String> glyphs = new ArrayList<>();
        for (int i = 0; i < text.length(); ) {
            int codePoint = text.codePointAt(i);
            int count = Character.charCount(codePoint);
            glyphs.add(text.substring(i, i + count));
            i += count;
        }
        return glyphs;
    }
}
