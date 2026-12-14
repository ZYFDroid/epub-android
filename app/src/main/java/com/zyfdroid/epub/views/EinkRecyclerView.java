package com.zyfdroid.epub.views;

import android.content.Context;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.ViewConfiguration;
import android.view.ViewParent;
import android.widget.LinearLayout;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.recyclerview.widget.RecyclerView;

import com.zyfdroid.epub.utils.ViewUtils;

/**
 * RecyclerView with an optional e-ink page-turning gesture.
 *
 * <p>Normal mode is a plain list. In e-ink mode a vertical drag is recognised only after the
 * drag is clearly vertical; horizontal gestures are deliberately left alone so a right swipe can
 * open the navigation drawer. The decision is made once per gesture, after the touch slop, in the
 * same way as the gesture frame in the Himremake project. Taps still reach the child views.
 */
public class EinkRecyclerView extends RecyclerView {

    public EinkRecyclerView(@NonNull Context context) {
        super(context);
        init();
    }

    public EinkRecyclerView(@NonNull Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    public EinkRecyclerView(@NonNull Context context, @Nullable AttributeSet attrs, int defStyle) {
        super(context, attrs, defStyle);
        init();
    }

    private void init() {
        touchSlop = ViewConfiguration.get(getContext()).getScaledTouchSlop();
        pageThreshold = ViewUtils.dip2px(getContext(), 40);
        setOverScrollMode(OVER_SCROLL_NEVER);
    }

    private boolean einkMode = false;
    private int orientation = LinearLayout.VERTICAL;
    private int pageStep = 0;
    private int touchSlop;
    private int pageThreshold;

    private float downX;
    private float downY;
    private boolean gestureDecided;
    private boolean pagingGesture;
    private boolean intercepting;

    /**
     * Enables page-turning with vertical (or horizontal) swipes.
     *
     * @param orientation {@link LinearLayout#VERTICAL} or {@link LinearLayout#HORIZONTAL}
     * @param scrollstep  how much to scroll for one page; a non-positive value uses the view size
     */
    public void startEinkMode(int orientation, int scrollstep) {
        einkMode = true;
        this.orientation = orientation;
        this.pageStep = scrollstep > 0 ? scrollstep : Math.max(1, getHeight());
        // Page turns are immediate; list animations would only add e-ink ghosting.
        setItemAnimator(null);
        setOverScrollMode(OVER_SCROLL_NEVER);
        setNestedScrollingEnabled(false);
    }

    public void pageUp() {
        scrollPage(1);
    }

    public void pageDown() {
        scrollPage(-1);
    }

    private void scrollPage(int direction) {
        int step = pageStep > 0 ? pageStep : getHeight();
        if (step <= 0) {
            return;
        }
        stopScroll();
        if (orientation == LinearLayout.HORIZONTAL) {
            scrollBy(direction > 0 ? -step : step, 0);
        } else {
            scrollBy(0, direction > 0 ? -step : step);
        }
    }

    private void resetTouch() {
        gestureDecided = false;
        pagingGesture = false;
        intercepting = false;
    }

    private void decideGesture(float x, float y) {
        if (gestureDecided) {
            return;
        }
        float dx = x - downX;
        float dy = y - downY;
        if (Math.max(Math.abs(dx), Math.abs(dy)) <= touchSlop) {
            return;
        }
        gestureDecided = true;
        if (orientation == LinearLayout.HORIZONTAL) {
            pagingGesture = Math.abs(dx) > Math.abs(dy);
        } else {
            pagingGesture = Math.abs(dy) > Math.abs(dx);
        }
        intercepting = pagingGesture;
        if (pagingGesture) {
            ViewParent parent = getParent();
            if (parent != null) {
                parent.requestDisallowInterceptTouchEvent(true);
            }
        }
    }

    private void finishGesture(MotionEvent ev) {
        float dx = ev.getX() - downX;
        float dy = ev.getY() - downY;
        if (orientation == LinearLayout.HORIZONTAL) {
            if (Math.abs(dx) > Math.abs(dy) && Math.abs(dx) > pageThreshold) {
                // Finger moves left: next page. Finger moves right: previous page.
                scrollPage(dx < 0 ? -1 : 1);
            }
        } else {
            if (Math.abs(dy) > Math.abs(dx) && Math.abs(dy) > pageThreshold) {
                // Finger moves up: next page. Finger moves down: previous page.
                scrollPage(dy < 0 ? -1 : 1);
            }
        }
    }

    @Override
    public boolean onInterceptTouchEvent(MotionEvent ev) {
        if (!einkMode) {
            return super.onInterceptTouchEvent(ev);
        }
        switch (ev.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = ev.getX();
                downY = ev.getY();
                resetTouch();
                // Never intercept down: the child still needs the chance to handle a tap.
                return false;
            case MotionEvent.ACTION_MOVE:
                decideGesture(ev.getX(), ev.getY());
                return intercepting;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                resetTouch();
                return false;
            default:
                return false;
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent ev) {
        if (!einkMode) {
            return super.onTouchEvent(ev);
        }
        switch (ev.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = ev.getX();
                downY = ev.getY();
                resetTouch();
                return true;
            case MotionEvent.ACTION_MOVE:
                decideGesture(ev.getX(), ev.getY());
                return true;
            case MotionEvent.ACTION_UP:
                finishGesture(ev);
                resetTouch();
                return true;
            case MotionEvent.ACTION_CANCEL:
                resetTouch();
                return true;
            default:
                return true;
        }
    }
}
