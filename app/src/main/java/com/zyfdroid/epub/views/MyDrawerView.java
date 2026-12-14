package com.zyfdroid.epub.views;

import android.content.Context;
import android.graphics.Color;
import android.util.AttributeSet;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.drawerlayout.widget.DrawerLayout;

import com.zyfdroid.epub.utils.SpUtils;

/**
 * DrawerLayout that never animates on e-ink screens.
 *
 * <p>The main screen drives its drawer with {@link SwipeGestureFrameLayout}; the reader still uses
 * the regular DrawerLayout API.
 */
public class MyDrawerView extends DrawerLayout {

    private boolean noAnim = false;

    public MyDrawerView(@NonNull Context context) {
        super(context);
        init();
    }

    public MyDrawerView(@NonNull Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    public MyDrawerView(@NonNull Context context, @Nullable AttributeSet attrs, int defStyle) {
        super(context, attrs, defStyle);
        init();
    }

    private void init() {
        noAnim = SpUtils.getInstance(getContext()).getEinkMode();
        if (noAnim) {
            setScrimColor(Color.TRANSPARENT);
            setDrawerElevation(0);
            setDrawerLockMode(LOCK_MODE_LOCKED_CLOSED);
        }
    }

    @Override
    public void openDrawer(@NonNull View drawerView, boolean animate) {
        super.openDrawer(drawerView, animate && !noAnim);
    }

    @Override
    public void closeDrawer(@NonNull View drawerView, boolean animate) {
        super.closeDrawer(drawerView, animate && !noAnim);
    }
}
