package com.zyfdroid.epub.views;

import android.content.Context;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewParent;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/**
 * Content container that captures a left-to-right swipe and pulls the navigation drawer with the
 * finger.  The gesture only starts after it is clearly horizontal, so vertical list scrolling and
 * taps still reach the RecyclerView below.
 *
 * <p>This is the horizontal counterpart of the swipe frame used by the Himremake project: the
 * direction is decided once, after the touch slop, and the drawer offset is updated directly from
 * the finger position until the gesture is released.
 */
public class SwipeGestureFrameLayout extends FrameLayout {

    public SwipeGestureFrameLayout(@NonNull Context context) {
        super(context);
        init();
    }

    public SwipeGestureFrameLayout(@NonNull Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    public SwipeGestureFrameLayout(@NonNull Context context, @Nullable AttributeSet attrs,
                                   int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init();
    }

    private static final int SETTLE_DURATION = 180;

    private View drawerView;
    private View scrimView;
    private boolean swipeEnabled;
    private boolean drawerOpen;
    private boolean noAnimation;
    private boolean dragFollowsFinger = true;
    private int touchSlop;

    private float downX;
    private float downY;
    private boolean gestureDecided;
    private boolean dragging;
    private float dragProgress;

    private void init() {
        touchSlop = ViewConfiguration.get(getContext()).getScaledTouchSlop();
    }

    /** Attaches the drawer and the dim/click-blocking view that live in the same drawer layout. */
    public void attachDrawer(@Nullable View drawerView, @Nullable View scrimView) {
        this.drawerView = drawerView;
        this.scrimView = scrimView;
        if (drawerView != null) {
            drawerView.setVisibility(VISIBLE);
            drawerView.addOnLayoutChangeListener(new OnLayoutChangeListener() {
                @Override
                public void onLayoutChange(View v, int left, int top, int right, int bottom,
                                           int oldLeft, int oldTop, int oldRight, int oldBottom) {
                    int width = v.getWidth();
                    if (width <= 0) {
                        return;
                    }
                    if (drawerOpen) {
                        v.setTranslationX(0f);
                    } else if (!dragging) {
                        v.setTranslationX(-width);
                    }
                }
            });
            drawerView.post(new Runnable() {
                @Override
                public void run() {
                    if (drawerView != null && !drawerOpen && !dragging) {
                        drawerView.setTranslationX(-drawerView.getWidth());
                    }
                }
            });
        }
        if (scrimView != null) {
            scrimView.setVisibility(GONE);
            scrimView.setAlpha(1f);
            scrimView.setOnClickListener(new OnClickListener() {
                @Override
                public void onClick(View v) {
                    closeDrawer(true);
                }
            });
        }
        drawerOpen = false;
    }

    public void setSwipeEnabled(boolean enabled) {
        swipeEnabled = enabled;
    }

    public void setNoAnimation(boolean noAnimation) {
        this.noAnimation = noAnimation;
    }

    /**
     * In e-ink mode the drawer must not be redrawn while the finger is moving.  The swipe is
     * recognised normally, but the drawer is shown once the gesture ends.
     */
    public void setDragFollowsFinger(boolean followsFinger) {
        dragFollowsFinger = followsFinger;
    }

    public boolean isDrawerOpen() {
        return drawerOpen;
    }

    public void toggleDrawer() {
        if (drawerOpen) {
            closeDrawer(true);
        } else {
            openDrawer(true);
        }
    }

    public void openDrawer(boolean animate) {
        if (drawerView == null || drawerOpen) {
            return;
        }
        final int width = drawerView.getWidth();
        if (width <= 0) {
            drawerView.post(new Runnable() {
                @Override
                public void run() {
                    openDrawer(animate);
                }
            });
            return;
        }
        drawerOpen = true;
        drawerView.setVisibility(VISIBLE);
        drawerView.animate().cancel();
        if (scrimView != null) {
            scrimView.animate().cancel();
            scrimView.setVisibility(VISIBLE);
        }
        if (!animate || noAnimation) {
            drawerView.setTranslationX(0f);
            if (scrimView != null) {
                scrimView.setAlpha(1f);
            }
            return;
        }
        // On release after a drag the drawer is already partially visible, so the animation
        // continues from its current translation instead of jumping to the start.
        drawerView.animate()
                .translationX(0f)
                .setDuration(SETTLE_DURATION)
                .setInterpolator(new DecelerateInterpolator())
                .start();
        if (scrimView != null) {
            scrimView.animate()
                    .alpha(1f)
                    .setDuration(SETTLE_DURATION)
                    .start();
        }
    }

    public void closeDrawer(boolean animate) {
        if (drawerView == null) {
            return;
        }
        final int width = drawerView.getWidth();
        if (width <= 0) {
            drawerOpen = false;
            hideScrim();
            return;
        }
        drawerOpen = false;
        if (!animate || noAnimation) {
            drawerView.animate().cancel();
            drawerView.setTranslationX(-width);
            hideScrim();
            return;
        }
        drawerView.animate().cancel();
        if (scrimView != null) {
            scrimView.animate().cancel();
        }
        drawerView.animate()
                .translationX(-width)
                .setDuration(SETTLE_DURATION)
                .setInterpolator(new DecelerateInterpolator())
                .withEndAction(new Runnable() {
                    @Override
                    public void run() {
                        hideScrim();
                    }
                })
                .start();
        if (scrimView != null) {
            scrimView.animate()
                    .alpha(0f)
                    .setDuration(SETTLE_DURATION)
                    .start();
        }
    }

    private void hideScrim() {
        if (drawerOpen) {
            return;
        }
        if (scrimView != null) {
            scrimView.setVisibility(GONE);
            scrimView.setAlpha(1f);
        }
    }

    private void resetGesture() {
        gestureDecided = false;
        dragging = false;
        dragProgress = 0f;
    }

    private void beginDragIfNeeded(float x, float y) {
        if (gestureDecided) {
            return;
        }
        float dx = x - downX;
        float dy = y - downY;
        if (Math.max(Math.abs(dx), Math.abs(dy)) <= touchSlop) {
            return;
        }
        gestureDecided = true;
        if (dx > touchSlop && dx > Math.abs(dy)) {
            dragging = true;
            ViewParent parent = getParent();
            if (parent != null) {
                parent.requestDisallowInterceptTouchEvent(true);
            }
            if (dragFollowsFinger && scrimView != null) {
                scrimView.setVisibility(VISIBLE);
                scrimView.setAlpha(noAnimation ? 1f : 0f);
            }
        }
    }

    private void updateDrag(float x) {
        if (!dragging || drawerView == null || !dragFollowsFinger) {
            return;
        }
        int width = drawerView.getWidth();
        if (width <= 0) {
            return;
        }
        float progress = (x - downX) / width;
        if (progress < 0f) {
            progress = 0f;
        } else if (progress > 1f) {
            progress = 1f;
        }
        dragProgress = progress;
        drawerView.setTranslationX(progress * width - width);
        if (scrimView != null) {
            scrimView.setAlpha(noAnimation ? 1f : progress);
        }
    }

    private void finishDrag() {
        if (!dragging) {
            return;
        }
        boolean open = !dragFollowsFinger || dragProgress >= 0.5f;
        dragging = false;
        if (open) {
            openDrawer(true);
        } else {
            closeDrawer(true);
        }
        gestureDecided = false;
        dragProgress = 0f;
    }

    @Override
    public boolean onInterceptTouchEvent(MotionEvent ev) {
        if (!swipeEnabled || drawerOpen || drawerView == null) {
            return super.onInterceptTouchEvent(ev);
        }
        switch (ev.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = ev.getX();
                downY = ev.getY();
                gestureDecided = false;
                dragging = false;
                dragProgress = 0f;
                return super.onInterceptTouchEvent(ev);
            case MotionEvent.ACTION_MOVE:
                beginDragIfNeeded(ev.getX(), ev.getY());
                if (dragging) {
                    updateDrag(ev.getX());
                    return true;
                }
                return false;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                resetGesture();
                return super.onInterceptTouchEvent(ev);
            default:
                return super.onInterceptTouchEvent(ev);
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent ev) {
        if (!swipeEnabled || drawerOpen || drawerView == null) {
            return super.onTouchEvent(ev);
        }
        switch (ev.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = ev.getX();
                downY = ev.getY();
                gestureDecided = false;
                dragging = false;
                dragProgress = 0f;
                return true;
            case MotionEvent.ACTION_MOVE:
                beginDragIfNeeded(ev.getX(), ev.getY());
                if (dragging) {
                    updateDrag(ev.getX());
                }
                return true;
            case MotionEvent.ACTION_UP:
                updateDrag(ev.getX());
                finishDrag();
                resetGesture();
                return true;
            case MotionEvent.ACTION_CANCEL:
                if (dragging) {
                    closeDrawer(true);
                }
                resetGesture();
                return true;
            default:
                return true;
        }
    }
}
