package com.zyfdroid.epub.views;

import android.content.Context;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewParent;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/**
 * Container that reveals a panel with a swipe gesture.
 *
 * <p>The main screen uses it horizontally: a left-to-right swipe opens the navigation drawer and a
 * right-to-left swipe closes it.  The reader uses it vertically: an upward swipe opens the top bar
 * and the menu, and a downward swipe closes them.  In phone landscape the reader menu is a left
 * side sheet, so it still opens with the vertical swipe but slides in from the left.  The gesture
 * only starts after it is clearly along the configured axis, so list scrolling and taps still
 * reach the views below.
 *
 * <p>This is the horizontal counterpart of the swipe frame used by the Himremake project: the
 * direction is decided once, after the touch slop, and the panel offset is updated directly from
 * the finger position until the gesture is released.
 */
public class SwipeGestureFrameLayout extends FrameLayout {

    /**
     * Called when a menu swipe settles.  The main screen leaves this unset; the reader uses it to
     * reset the expanded tab panel after the menu has fully closed.
     */
    public interface OnMenuListener {
        void onMenuOpened();

        void onMenuClosed();
    }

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

    private boolean vertical;
    /** Drawer slides along X even though the reader gesture is vertical. */
    private boolean drawerFromSide;
    private View drawerView;
    private View topView;
    private View scrimView;
    private View noInterceptView;
    private OnMenuListener menuListener;
    private boolean swipeEnabled;
    private boolean drawerOpen;
    private boolean noAnimation;
    private boolean dragFollowsFinger = true;
    private int touchSlop;
    private int minFlingVelocity;
    private int maxFlingVelocity;

    private float downX;
    private float downY;
    private boolean gestureDecided;
    private boolean dragging;
    private float dragProgress;
    private boolean startedOpen;
    private boolean startedInNoInterceptView;
    private VelocityTracker velocityTracker;

    private void init() {
        ViewConfiguration configuration = ViewConfiguration.get(getContext());
        touchSlop = configuration.getScaledTouchSlop();
        minFlingVelocity = configuration.getScaledMinimumFlingVelocity();
        maxFlingVelocity = configuration.getScaledMaximumFlingVelocity();
    }

    /**
     * Attaches the horizontal drawer and the dim/click-blocking view that live in the same layout.
     */
    public void attachDrawer(@Nullable View drawerView, @Nullable View scrimView) {
        this.vertical = false;
        this.drawerFromSide = true;
        this.topView = null;
        attach(drawerView, scrimView);
    }

    /**
     * Attaches the top and bottom bars revealed by an upward swipe.  The bottom view (or the side
     * sheet in landscape) is the one whose size is used as the drag distance.
     */
    public void attachVerticalBars(@Nullable View topView, @Nullable View bottomView,
                                   @Nullable View scrimView) {
        attachVerticalBars(topView, bottomView, scrimView, false);
    }

    /**
     * @param bottomFromSide true when the bottom menu should slide in from the left while the
     *                       gesture remains vertical (reader landscape).
     */
    public void attachVerticalBars(@Nullable View topView, @Nullable View bottomView,
                                   @Nullable View scrimView, boolean bottomFromSide) {
        this.vertical = true;
        this.drawerFromSide = bottomFromSide;
        this.topView = topView;
        attach(bottomView, scrimView);
    }

    private boolean drawerTranslatesHorizontally() {
        return !vertical || drawerFromSide;
    }

    private int getDrawerSize() {
        return drawerTranslatesHorizontally() ? drawerView.getWidth() : drawerView.getHeight();
    }

    private void attach(@Nullable View drawerView, @Nullable View scrimView) {
        this.drawerView = drawerView;
        this.scrimView = scrimView;
        if (drawerView != null) {
            if (vertical) {
                // The bar must not flash at its final position before its height is known.
                drawerView.setVisibility(INVISIBLE);
            } else {
                drawerView.setVisibility(VISIBLE);
            }
            drawerView.addOnLayoutChangeListener(new OnLayoutChangeListener() {
                @Override
                public void onLayoutChange(View v, int left, int top, int right, int bottom,
                                           int oldLeft, int oldTop, int oldRight, int oldBottom) {
                    if (drawerTranslatesHorizontally()) {
                        int width = v.getWidth();
                        if (width <= 0) {
                            return;
                        }
                        if (drawerOpen) {
                            v.setTranslationX(0f);
                        } else if (!dragging) {
                            v.setTranslationX(-width);
                        }
                    } else {
                        if (v.getHeight() <= 0) {
                            return;
                        }
                        if (!dragging) {
                            v.setTranslationY(drawerOpen ? 0f : v.getHeight());
                        }
                    }
                    if (v.getVisibility() == INVISIBLE) {
                        v.setVisibility(VISIBLE);
                    }
                }
            });
            drawerView.post(new Runnable() {
                @Override
                public void run() {
                    if (drawerView != null && !drawerOpen && !dragging) {
                        if (drawerTranslatesHorizontally()) {
                            drawerView.setTranslationX(-drawerView.getWidth());
                            if (vertical && drawerView.getWidth() > 0) {
                                drawerView.setVisibility(VISIBLE);
                            }
                        } else {
                            drawerView.setTranslationY(drawerView.getHeight());
                            if (drawerView.getHeight() > 0) {
                                drawerView.setVisibility(VISIBLE);
                            }
                        }
                    }
                }
            });
        }
        if (topView != null) {
            topView.setVisibility(INVISIBLE);
            topView.addOnLayoutChangeListener(new OnLayoutChangeListener() {
                @Override
                public void onLayoutChange(View v, int left, int top, int right, int bottom,
                                           int oldLeft, int oldTop, int oldRight, int oldBottom) {
                    if (v.getHeight() <= 0) {
                        return;
                    }
                    if (!dragging) {
                        v.setTranslationY(drawerOpen ? 0f : -v.getHeight());
                    }
                    if (v.getVisibility() == INVISIBLE) {
                        v.setVisibility(VISIBLE);
                    }
                }
            });
            topView.post(new Runnable() {
                @Override
                public void run() {
                    if (topView != null && topView.getHeight() > 0) {
                        if (!drawerOpen && !dragging) {
                            topView.setTranslationY(-topView.getHeight());
                        }
                        topView.setVisibility(VISIBLE);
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
     * recognised normally, but the drawer state is changed once the gesture ends.
     */
    public void setDragFollowsFinger(boolean followsFinger) {
        dragFollowsFinger = followsFinger;
    }

    /**
     * A touch starting inside this view stays with the view so lists can still scroll.  The one
     * exception is an open menu swiped downward when the view is already at its start: that closes
     * the menu instead of doing nothing.
     */
    public void setNoInterceptView(@Nullable View view) {
        noInterceptView = view;
    }

    public void setOnMenuListener(@Nullable OnMenuListener listener) {
        menuListener = listener;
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
        if (drawerView == null) {
            return;
        }
        final int size = getDrawerSize();
        if (size <= 0) {
            drawerView.post(new Runnable() {
                @Override
                public void run() {
                    openDrawer(animate);
                }
            });
            return;
        }
        boolean wasOpen = drawerOpen;
        drawerOpen = true;
        drawerView.setVisibility(VISIBLE);
        if (topView != null) {
            topView.setVisibility(VISIBLE);
        }
        drawerView.animate().cancel();
        if (topView != null) {
            topView.animate().cancel();
        }
        if (scrimView != null) {
            scrimView.animate().cancel();
            scrimView.setVisibility(VISIBLE);
        }
        if (!animate || noAnimation) {
            if (drawerTranslatesHorizontally()) {
                drawerView.setTranslationX(0f);
            } else {
                drawerView.setTranslationY(0f);
            }
            if (topView != null) {
                topView.setTranslationY(0f);
            }
            if (scrimView != null) {
                scrimView.setAlpha(1f);
            }
            if (!wasOpen) {
                notifyOpened();
            }
            return;
        }
        // A swipe that starts from the open state can release without closing the drawer; the
        // drawer may still be partially translated, so settle it even when it was already open.
        if (wasOpen && isFullyOpen()) {
            return;
        }
        final boolean notify = !wasOpen;
        if (vertical) {
            if (drawerTranslatesHorizontally()) {
                drawerView.animate()
                        .translationX(0f)
                        .setDuration(SETTLE_DURATION)
                        .setInterpolator(new DecelerateInterpolator())
                        .withEndAction(new Runnable() {
                            @Override
                            public void run() {
                                if (drawerOpen && notify) {
                                    notifyOpened();
                                }
                            }
                        })
                        .start();
            } else {
                drawerView.animate()
                        .translationY(0f)
                        .setDuration(SETTLE_DURATION)
                        .setInterpolator(new DecelerateInterpolator())
                        .withEndAction(new Runnable() {
                            @Override
                            public void run() {
                                if (drawerOpen && notify) {
                                    notifyOpened();
                                }
                            }
                        })
                        .start();
            }
            if (topView != null) {
                topView.animate()
                        .translationY(0f)
                        .setDuration(SETTLE_DURATION)
                        .setInterpolator(new DecelerateInterpolator())
                        .start();
            }
        } else {
            // On release after a drag the drawer is already partially visible, so the animation
            // continues from its current translation instead of jumping to the start.
            drawerView.animate()
                    .translationX(0f)
                    .setDuration(SETTLE_DURATION)
                    .setInterpolator(new DecelerateInterpolator())
                    .withEndAction(new Runnable() {
                        @Override
                        public void run() {
                            if (drawerOpen && notify) {
                                notifyOpened();
                            }
                        }
                    })
                    .start();
        }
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
        final int size = getDrawerSize();
        if (size <= 0) {
            boolean wasOpen = drawerOpen;
            drawerOpen = false;
            hideScrim();
            if (wasOpen) {
                notifyClosed();
            }
            return;
        }
        boolean wasOpen = drawerOpen;
        drawerOpen = false;
        if (!animate || noAnimation) {
            drawerView.animate().cancel();
            if (topView != null) {
                topView.animate().cancel();
            }
            if (drawerTranslatesHorizontally()) {
                drawerView.setTranslationX(-size);
            } else {
                drawerView.setTranslationY(size);
            }
            if (topView != null) {
                topView.setTranslationY(-topView.getHeight());
            }
            hideScrim();
            if (wasOpen) {
                notifyClosed();
            }
            return;
        }
        drawerView.animate().cancel();
        if (topView != null) {
            topView.animate().cancel();
        }
        if (scrimView != null) {
            scrimView.animate().cancel();
        }
        if (vertical) {
            if (drawerTranslatesHorizontally()) {
                drawerView.animate()
                        .translationX(-size)
                        .setDuration(SETTLE_DURATION)
                        .setInterpolator(new DecelerateInterpolator())
                        .withEndAction(new Runnable() {
                            @Override
                            public void run() {
                                hideScrim();
                                if (!drawerOpen && wasOpen) {
                                    notifyClosed();
                                }
                            }
                        })
                        .start();
            } else {
                drawerView.animate()
                        .translationY(size)
                        .setDuration(SETTLE_DURATION)
                        .setInterpolator(new DecelerateInterpolator())
                        .withEndAction(new Runnable() {
                            @Override
                            public void run() {
                                hideScrim();
                                if (!drawerOpen && wasOpen) {
                                    notifyClosed();
                                }
                            }
                        })
                        .start();
            }
            if (topView != null) {
                topView.animate()
                        .translationY(-topView.getHeight())
                        .setDuration(SETTLE_DURATION)
                        .setInterpolator(new DecelerateInterpolator())
                        .start();
            }
        } else {
            drawerView.animate()
                    .translationX(-size)
                    .setDuration(SETTLE_DURATION)
                    .setInterpolator(new DecelerateInterpolator())
                    .withEndAction(new Runnable() {
                        @Override
                        public void run() {
                            hideScrim();
                            if (!drawerOpen && wasOpen) {
                                notifyClosed();
                            }
                        }
                    })
                    .start();
        }
        if (scrimView != null) {
            scrimView.animate()
                    .alpha(0f)
                    .setDuration(SETTLE_DURATION)
                    .start();
        }
    }

    private boolean isFullyOpen() {
        if (vertical) {
            boolean drawerOpenAtRest = drawerTranslatesHorizontally()
                    ? drawerView.getTranslationX() == 0f
                    : drawerView.getTranslationY() == 0f;
            return drawerOpenAtRest
                    && (topView == null || topView.getTranslationY() == 0f)
                    && (scrimView == null || scrimView.getAlpha() == 1f);
        }
        return drawerView.getTranslationX() == 0f
                && (scrimView == null || scrimView.getAlpha() == 1f);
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

    private void notifyOpened() {
        if (menuListener != null) {
            menuListener.onMenuOpened();
        }
    }

    private void notifyClosed() {
        if (menuListener != null) {
            menuListener.onMenuClosed();
        }
    }

    private void resetGesture() {
        gestureDecided = false;
        dragging = false;
        dragProgress = 0f;
    }

    private boolean isInsideNoInterceptView(MotionEvent ev) {
        if (noInterceptView == null || noInterceptView.getVisibility() != VISIBLE) {
            return false;
        }
        if (noInterceptView.getWidth() <= 0 || noInterceptView.getHeight() <= 0) {
            return false;
        }
        int[] location = new int[2];
        noInterceptView.getLocationOnScreen(location);
        float x = ev.getRawX();
        float y = ev.getRawY();
        return x >= location[0] && x <= location[0] + noInterceptView.getWidth()
                && y >= location[1] && y <= location[1] + noInterceptView.getHeight();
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
        if (vertical) {
            if (Math.abs(dy) <= Math.abs(dx)) {
                return;
            }
            if (startedInNoInterceptView) {
                boolean closeAtStart = startedOpen && dy > touchSlop
                        && (noInterceptView == null
                        || !noInterceptView.canScrollVertically(-1));
                if (!closeAtStart) {
                    return;
                }
            }
            // Opening is an upward swipe from the closed state, closing is a downward swipe from
            // the open state.  Anything else belongs to the views below.
            if (startedOpen ? dy <= touchSlop : dy >= -touchSlop) {
                return;
            }
        } else {
            if (Math.abs(dx) <= Math.abs(dy)) {
                return;
            }
            // Closing is only allowed from the open state and opening only from the closed state,
            // so a swipe in the other direction is left to the children (for example list
            // scrolling).
            if (startedOpen ? dx >= -touchSlop : dx <= touchSlop) {
                return;
            }
        }
        dragging = true;
        ViewParent parent = getParent();
        if (parent != null) {
            parent.requestDisallowInterceptTouchEvent(true);
        }
        if (dragFollowsFinger && scrimView != null) {
            scrimView.setVisibility(VISIBLE);
            if (!startedOpen) {
                scrimView.setAlpha(noAnimation ? 1f : 0f);
            }
        }
    }

    private void updateDrag(float coordinate) {
        if (!dragging || drawerView == null) {
            return;
        }
        int size = getDrawerSize();
        if (size <= 0) {
            return;
        }
        float progress = (startedOpen ? 1f : 0f)
                + (vertical ? (downY - coordinate) : (coordinate - downX)) / size;
        if (progress < 0f) {
            progress = 0f;
        } else if (progress > 1f) {
            progress = 1f;
        }
        dragProgress = progress;
        if (!dragFollowsFinger) {
            return;
        }
        if (drawerTranslatesHorizontally()) {
            drawerView.setTranslationX((progress - 1f) * size);
        } else {
            drawerView.setTranslationY((1f - progress) * size);
        }
        if (topView != null) {
            topView.setTranslationY(-(1f - progress) * topView.getHeight());
        }
        if (scrimView != null) {
            scrimView.setAlpha(noAnimation ? 1f : progress);
        }
    }

    private void finishDrag() {
        if (!dragging) {
            return;
        }
        boolean open;
        if (!dragFollowsFinger) {
            // E-ink mode does not redraw during the drag: a recognized swipe completes directly.
            open = !startedOpen;
        } else {
            float velocity = getFlingVelocity();
            if (Math.abs(velocity) > minFlingVelocity) {
                open = vertical ? velocity < 0f : velocity > 0f;
            } else {
                open = dragProgress >= 0.5f;
            }
        }
        dragging = false;
        if (open) {
            openDrawer(true);
        } else {
            closeDrawer(true);
        }
        gestureDecided = false;
        dragProgress = 0f;
    }

    private float getFlingVelocity() {
        if (velocityTracker == null) {
            return 0f;
        }
        velocityTracker.computeCurrentVelocity(1000, maxFlingVelocity);
        return vertical ? velocityTracker.getYVelocity() : velocityTracker.getXVelocity();
    }

    private void recycleVelocityTracker() {
        if (velocityTracker != null) {
            velocityTracker.recycle();
            velocityTracker = null;
        }
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent ev) {
        if (swipeEnabled && drawerView != null) {
            int action = ev.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                recycleVelocityTracker();
                velocityTracker = VelocityTracker.obtain();
            }
            if (velocityTracker != null) {
                velocityTracker.addMovement(ev);
            }
            boolean handled = super.dispatchTouchEvent(ev);
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                recycleVelocityTracker();
            }
            return handled;
        }
        return super.dispatchTouchEvent(ev);
    }

    @Override
    public boolean onInterceptTouchEvent(MotionEvent ev) {
        if (!swipeEnabled || drawerView == null) {
            return super.onInterceptTouchEvent(ev);
        }
        switch (ev.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                startedOpen = drawerOpen;
                downX = ev.getX();
                downY = ev.getY();
                resetGesture();
                dragProgress = startedOpen ? 1f : 0f;
                startedInNoInterceptView = startedOpen && isInsideNoInterceptView(ev);
                return super.onInterceptTouchEvent(ev);
            case MotionEvent.ACTION_MOVE:
                beginDragIfNeeded(ev.getX(), ev.getY());
                if (dragging) {
                    updateDrag(vertical ? ev.getY() : ev.getX());
                    return true;
                }
                return false;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                resetGesture();
                startedInNoInterceptView = false;
                return super.onInterceptTouchEvent(ev);
            default:
                return super.onInterceptTouchEvent(ev);
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent ev) {
        if (!swipeEnabled || drawerView == null) {
            return super.onTouchEvent(ev);
        }
        switch (ev.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                startedOpen = drawerOpen;
                downX = ev.getX();
                downY = ev.getY();
                resetGesture();
                dragProgress = startedOpen ? 1f : 0f;
                startedInNoInterceptView = startedOpen && isInsideNoInterceptView(ev);
                return true;
            case MotionEvent.ACTION_MOVE:
                beginDragIfNeeded(ev.getX(), ev.getY());
                if (dragging) {
                    updateDrag(vertical ? ev.getY() : ev.getX());
                }
                return true;
            case MotionEvent.ACTION_UP:
                updateDrag(vertical ? ev.getY() : ev.getX());
                finishDrag();
                resetGesture();
                startedInNoInterceptView = false;
                return true;
            case MotionEvent.ACTION_CANCEL:
                if (dragging) {
                    dragging = false;
                    // Cancel returns to the state the gesture started from.
                    if (startedOpen) {
                        openDrawer(true);
                    } else {
                        closeDrawer(true);
                    }
                }
                resetGesture();
                startedInNoInterceptView = false;
                return true;
            default:
                return true;
        }
    }
}
