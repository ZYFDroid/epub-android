package com.zyfdroid.epub;

import android.annotation.SuppressLint;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.res.AssetManager;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Point;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.view.*;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.graphics.ColorUtils;
import androidx.core.view.MenuItemCompat;
import androidx.appcompat.app.AppCompatActivity;
import android.os.Bundle;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import android.util.Log;
import android.webkit.ConsoleMessage;
import android.webkit.MimeTypeMap;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.color.DynamicColors;
import com.google.android.material.color.MaterialColors;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.materialswitch.MaterialSwitch;
import com.google.android.material.navigation.NavigationBarView;
import com.google.android.material.navigationrail.NavigationRailView;
import com.google.android.material.slider.Slider;
import com.google.android.material.snackbar.Snackbar;
import com.google.android.material.tabs.TabLayout;
import com.google.gson.Gson;
import com.zyfdroid.epub.utils.AppUtils;
import com.zyfdroid.epub.utils.BookStorage;
import com.zyfdroid.epub.utils.DBUtils;
import com.zyfdroid.epub.utils.EpubUtils;
import com.zyfdroid.epub.utils.ScreenUtils;
import com.zyfdroid.epub.utils.SpUtils;
import com.zyfdroid.epub.utils.TextUtils;
import com.zyfdroid.epub.utils.ViewUtils;
import com.zyfdroid.epub.views.EinkRecyclerView;
import com.zyfdroid.epub.views.SwipeGestureFrameLayout;

import java.io.*;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;

public class ReadingActivity extends AppCompatActivity {

    private static final String TAG = "ReadingActivity";

    private static final int TAB_CHAPTERS = 0;
    private static final int TAB_SAVES = 1;
    private static final int TAB_FONT = 2;
    private static final int TAB_MORE = 3;
    private static final int TAB_COUNT = 4;

    /** Desired chapters/saves panel height as a fraction of the screen height. */
    private static final float READER_PANEL_HEIGHT_RATIO = 0.66f;

    private static final int READER_MARGIN_MIN_DP = 0;
    private static final int READER_MARGIN_MAX_DP = 64;
    private static final int READER_MARGIN_STEP_DP = 1;
    private static final int READER_SIDE_PANEL_WIDTH_DP = 320;
    private static final int[] READER_TAB_MENU_IDS = {
            R.id.readerTabChapters,
            R.id.readerTabSaves,
            R.id.readerTabFont,
            R.id.readerTabMore
    };

    private static final int BASE_TEXT_SIZE = 15;
    private static final int FONT_PERCENT_MIN = 50;
    private static final int FONT_PERCENT_MAX = 200;
    private static final int FONT_PERCENT_STEP = 10;

    Handler hWnd = new Handler();

    DBUtils.BookEntry readingBook;
    Gson JsonConvert = new Gson();
    String bookRootPath = "";
    WebView bookView;
    String internalUrlStatic = "http://epub.zyfdroid.com/static";
    String internalUrlBook = "http://epub.zyfdroid.com/book";
    String dummyScriptUrl = "http://epub.zyfdroid.com/api/reportmode.js";
    String dummyCSSUrl = "http://epub.zyfdroid.com/static/custfont.css";
    String dummyCSSContent = "@font-face{\n" +
            "    font-family:'epub-custom';\n" +
            "    src:url('/static/defaultFont.ttf') format('truetype');\n" +
            "}\n" +
            "\n" +
            "*{\n" +
            "    font-family: 'epub-custom' !important;\n" +
            "}";
    String homeUrl = "http://epub.zyfdroid.com/static/index.html";

    String fontUrl = "http://epub.zyfdroid.com/static/defaultFont.ttf";

    private boolean einkMode;

    private SwipeGestureFrameLayout readerSwipe;
    private View readerScrim;
    private LinearLayout readerBottomBar;
    private View readerPanel;
    private View panelChapters;
    private View panelSaves;
    private View panelFont;
    private View readerMoreScroll;
    private MaterialToolbar readerToolbar;
    private NavigationRailView readerRail;
    private MenuItem tempBookmarkItem;
    private View moreCompleteRow;
    private View moreUnpinRow;
    private Slider fontSizeSlider;
    private TextView txtFontSizeValue;
    private MaterialSwitch swLandscapeTwoColumn;
    private boolean readerLandscape;
    private int selectedReaderTabIndex = -1;

    TabLayout drawerTab;

    private EinkRecyclerView chapterList;
    private EinkRecyclerView bookmarkList;

    BookSpine[] spines = new BookSpine[0];
    TocEntry[] toc = new TocEntry[0];

    BookmarkAdapter bookmarkAdapter;

    byte[] cachedFont = new byte[0];

    private EinkRecyclerView displayingEinkPage = null;

    /** Tab to select once the menu has finished opening (used by the gamepad Y button). */
    private int pendingReaderTab = -1;

    private final SwipeGestureFrameLayout.OnMenuListener readerMenuListener =
            new SwipeGestureFrameLayout.OnMenuListener() {
                @Override
                public void onMenuOpened() {
                    if (bookmarkAdapter != null) {
                        bookmarkAdapter.update();
                    }
                    refreshFontSizePanel();
                    refreshMoreActions();
                    if (readerLandscape) {
                        clearReaderRailSelection();
                        selectedReaderTabIndex = -1;
                    }
                    if (pendingReaderTab >= 0) {
                        selectReaderTab(pendingReaderTab);
                        pendingReaderTab = -1;
                    }
                }

                @Override
                public void onMenuClosed() {
                    hideReaderPanel();
                    buildReaderTabs();
                }
            };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        einkMode = SpUtils.getInstance(this).getEinkMode();
        if (einkMode) {
            setTheme(R.style.Theme_EPUBium_Eink);
        }
        super.onCreate(savedInstanceState);
        readerLandscape = AppUtils.isPhoneLandscape(this);
        if (!einkMode) {
            DynamicColors.applyToActivityIfAvailable(this);
        }
        setContentView(R.layout.activity_reading);
        if (einkMode) {
            getWindow().setWindowAnimations(0);
        }
        // The reader always hides the system bars; the settings switch only affects the rest
        // of the app.
        ScreenUtils.adaptScreens(this, true);
        applySystemBars();
        View readingContainer = findViewById(R.id.readingContainer);
        // Margins come from the typography panel and the bottom one is a minimum distance
        // from the screen edge, so recalculate it whenever the container is laid out again.
        applyReadingMargins();
        readingContainer.addOnLayoutChangeListener(
                (v, l, t, r, b, oldL, oldT, oldR, oldB) -> applyReadingMargins());
        tocHashMap.clear();
        findViewById(R.id.tblStatusBar).setVisibility(SpUtils.getInstance(this).getShowStatusBar() ? View.VISIBLE : View.GONE);

        readingBook = JsonConvert.fromJson(getIntent().getStringExtra("book"), DBUtils.BookEntry.class);
        bookRootPath = new File(EpubUtils.cacheBookPath, readingBook.getUUID()).getAbsolutePath();

        readerSwipe = findViewById(R.id.readerSwipe);
        readerScrim = findViewById(R.id.readerScrim);
        readerToolbar = findViewById(R.id.readerTopBar);
        readerBottomBar = findViewById(R.id.readerBottomBar);
        readerPanel = findViewById(R.id.readerPanel);
        panelChapters = findViewById(R.id.panelChapters);
        panelSaves = findViewById(R.id.panelSaves);
        panelFont = findViewById(R.id.panelFont);
        readerMoreScroll = findViewById(R.id.scrollMore);
        chapterList = findViewById(R.id.listChapters);
        bookmarkList = findViewById(R.id.listBookmarks);
        drawerTab = findViewById(R.id.tabMain);
        readerRail = findViewById(R.id.readerRail);
        bookView = findViewById(R.id.webEpub);

        configureReaderMenuLayout();
        readerSwipe.attachVerticalBars(readerToolbar, readerBottomBar, readerScrim,
                readerLandscape);
        readerSwipe.setSwipeEnabled(true);
        readerSwipe.setNoAnimation(einkMode);
        readerSwipe.setDragFollowsFinger(!einkMode);
        if (einkMode) {
            readerToolbar.setElevation(0);
            readerBottomBar.setElevation(0);
            readerToolbar.setBackgroundTintList(null);
            readerToolbar.setBackgroundResource(R.drawable.bg_reader_topbar_eink);
            if (readerRail != null) {
                readerRail.setElevation(0);
                readerRail.setItemRippleColor(ColorStateList.valueOf(Color.TRANSPARENT));
            }
        }
        applyReaderMenuBackgrounds();
        readerSwipe.setOnMenuListener(readerMenuListener);

        readerToolbar.setNavigationContentDescription(R.string.reader_back);
        readerToolbar.setNavigationOnClickListener(v -> finish());
        readerToolbar.inflateMenu(R.menu.menu_reader_top);
        tempBookmarkItem = readerToolbar.getMenu().findItem(R.id.mnuTempBookmark);
        tintTempBookmarkItem(tempBookmarkItem);
        readerToolbar.setOnMenuItemClickListener(item -> {
            if (item.getItemId() == R.id.mnuTempBookmark) {
                toggleTempBookmark(item);
                return true;
            }
            return false;
        });
        readerToolbar.setTitle(readingBook.getDisplayName());
        readerToolbar.setSubtitle(R.string.load_loading);

        // The reading root already uses the theme surface colour; the reader page and EPUB
        // content stay transparent so that colour shows through in both light and dark themes.
        bookView.setBackgroundColor(Color.TRANSPARENT);

        chapterList.setLayoutManager(new LinearLayoutManager(this, LinearLayoutManager.VERTICAL, false));
        bookmarkList.setLayoutManager(new GridLayoutManager(this, 2));
        bookmarkAdapter = new BookmarkAdapter();
        bookmarkList.setAdapter(bookmarkAdapter);

        setupFontSizePanel();
        setupReadingMarginPanel();
        setupLandscapeTwoColumnOption();
        buildMoreActions();
        refreshMoreActions();

        buildReaderTabs();
        if (readerLandscape) {
            readerRail.setOnItemSelectedListener(new NavigationBarView.OnItemSelectedListener() {
                @Override
                public boolean onNavigationItemSelected(MenuItem item) {
                    int tabIndex = readerTabIndexForMenuId(item.getItemId());
                    if (tabIndex >= 0) {
                        clearReaderRailSelection();
                        selectedReaderTabIndex = tabIndex;
                        showReaderPanel(tabIndex);
                    }
                    return true;
                }
            });
        } else {
            drawerTab.addOnTabSelectedListener(new TabLayout.OnTabSelectedListener() {
                @Override
                public void onTabSelected(TabLayout.Tab tab) {
                    showReaderPanel((Integer) tab.getTag());
                }

                @Override
                public void onTabUnselected(TabLayout.Tab tab) {
                }

                @Override
                public void onTabReselected(TabLayout.Tab tab) {
                    showReaderPanel((Integer) tab.getTag());
                }
            });
        }
        File extractFlat = new File(bookRootPath, EpubUtils.FLAG_EXTRACTED);
        if (extractFlat.exists()) {
            initBook();
        } else {
            extractBook(readingBook, bookRootPath);
        }
        hWnd.postDelayed(loadingLazyShower, 200);
        if (SpUtils.getInstance(this).shouldShowFullscreenHint()) {
            Toast.makeText(this, R.string.fullscreen_hint, Toast.LENGTH_LONG).show();
        }
    }

    private void applySystemBars() {
        int surface = MaterialColors.getColor(findViewById(R.id.readingRootView),
                com.google.android.material.R.attr.colorSurface);
        getWindow().setStatusBarColor(surface);
        getWindow().setNavigationBarColor(surface);
        boolean light = ColorUtils.calculateLuminance(surface) > 0.5d;
        View decor = getWindow().getDecorView();
        int flags = decor.getSystemUiVisibility();
        if (light) {
            flags |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                flags |= View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
            }
        } else {
            flags &= ~View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                flags &= ~View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
            }
        }
        decor.setSystemUiVisibility(flags);
    }

    /**
     * Phone landscape moves the reader tabs into a left navigation rail and puts the selected
     * panel to its right.  The top bar keeps its position and only the side sheet is translated
     * by the swipe container.
     */
    private void configureReaderMenuLayout() {
        if (!readerLandscape) {
            return;
        }
        drawerTab.setVisibility(View.GONE);
        readerRail.setVisibility(View.VISIBLE);
        readerBottomBar.setOrientation(LinearLayout.HORIZONTAL);
        readerBottomBar.removeView(readerRail);
        readerBottomBar.addView(readerRail, 0);

        ViewGroup.LayoutParams railParams = readerRail.getLayoutParams();
        railParams.width = ViewGroup.LayoutParams.WRAP_CONTENT;
        railParams.height = ViewGroup.LayoutParams.MATCH_PARENT;
        readerRail.setLayoutParams(railParams);

        ViewGroup.LayoutParams panelParams = readerPanel.getLayoutParams();
        panelParams.width = ViewUtils.dip2px(this, READER_SIDE_PANEL_WIDTH_DP);
        readerPanel.setLayoutParams(panelParams);

        ViewGroup.LayoutParams barParams = readerBottomBar.getLayoutParams();
        if (barParams instanceof FrameLayout.LayoutParams) {
            FrameLayout.LayoutParams frameParams = (FrameLayout.LayoutParams) barParams;
            frameParams.width = ViewGroup.LayoutParams.WRAP_CONTENT;
            frameParams.height = ViewGroup.LayoutParams.MATCH_PARENT;
            frameParams.gravity = Gravity.START | Gravity.TOP;
            int toolbarHeight = readerToolbar.getLayoutParams().height;
            frameParams.topMargin = toolbarHeight > 0
                    ? toolbarHeight : ViewUtils.dip2px(this, 56);
            frameParams.bottomMargin = 0;
            readerBottomBar.setLayoutParams(frameParams);
        } else {
            barParams.width = ViewGroup.LayoutParams.WRAP_CONTENT;
            barParams.height = ViewGroup.LayoutParams.MATCH_PARENT;
            readerBottomBar.setLayoutParams(barParams);
        }
    }

    private void applyReaderMenuBackgrounds() {
        if (einkMode) {
            readerBottomBar.setBackgroundTintList(null);
            if (readerLandscape) {
                readerBottomBar.setBackgroundResource(R.drawable.bg_reader_side_sheet_eink);
                readerPanel.setBackground(null);
            } else {
                readerBottomBar.setBackgroundResource(R.drawable.bg_reader_sheet_eink);
                readerPanel.setBackgroundResource(R.drawable.bg_reader_panel_eink);
            }
        } else if (readerLandscape) {
            readerBottomBar.setBackgroundResource(R.drawable.bg_reader_side_sheet);
            readerBottomBar.setBackgroundTintList(ColorStateList.valueOf(
                    MaterialColors.getColor(readerBottomBar,
                            com.google.android.material.R.attr.colorSurface)));
            readerPanel.setBackground(null);
        }
    }

    private void applyReadingMargins() {
        View container = findViewById(R.id.readingContainer);
        SpUtils prefs = SpUtils.getInstance(this);
        int horizontal = ViewUtils.dip2px(this,
                clampReadingMargin(prefs.getReadingMarginHorizontal()));
        int top = ViewUtils.dip2px(this, clampReadingMargin(getReadingTopMargin()));
        int bottom = 0;
        if (container.getHeight() > 0) {
            int[] location = new int[2];
            container.getLocationOnScreen(location);
            int gapToBottom = getScreenBottom() - (location[1] + container.getHeight());
            int bottomMargin = isLandscapeOrientation()
                    ? prefs.getReadingMarginBottomLandscape()
                    : prefs.getReadingMarginBottom();
            int desired = ViewUtils.dip2px(this,
                    clampReadingMargin(bottomMargin));
            bottom = Math.max(0, desired - gapToBottom);
        }
        if (container.getPaddingLeft() != horizontal
                || container.getPaddingTop() != top
                || container.getPaddingRight() != horizontal
                || container.getPaddingBottom() != bottom) {
            container.setPadding(horizontal, top, horizontal, bottom);
        }
    }

    private static int clampReadingMargin(int margin) {
        return Math.max(READER_MARGIN_MIN_DP,
                Math.min(READER_MARGIN_MAX_DP, margin));
    }

    private int getReadingTopMargin() {
        SpUtils prefs = SpUtils.getInstance(this);
        if (prefs.hasReadingMarginTop()) {
            return prefs.getReadingMarginTop();
        }
        // The reader is always fullscreen now, so the old fullscreen/e-ink default applies.
        return 0;
    }

    private int getScreenBottom() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            return getWindowManager().getCurrentWindowMetrics().getBounds().bottom;
        }
        Point size = new Point();
        getWindowManager().getDefaultDisplay().getRealSize(size);
        return size.y;
    }

    // ------------------------------------------------------------------ reader menu

    private void updateReaderPanelHeight(int tabIndex) {
        int available;
        if (readerLandscape) {
            available = readerSwipe.getHeight() - readerToolbar.getHeight();
        } else {
            available = readerSwipe.getHeight() - readerToolbar.getHeight()
                    - drawerTab.getHeight();
        }
        if (available <= 0) {
            return;
        }
        int panelHeight;
        if (tabIndex == TAB_CHAPTERS || tabIndex == TAB_SAVES) {
            if (readerLandscape) {
                // 横屏时底部 tab 已移到左侧导航栏，列表直接铺满侧栏高度。
                panelHeight = available;
            } else {
                int desired = Math.round(getResources().getDisplayMetrics().heightPixels
                        * READER_PANEL_HEIGHT_RATIO);
                panelHeight = Math.min(desired, available);
            }
        } else {
            View content = tabIndex == TAB_FONT ? panelFont : readerMoreScroll;
            int width = readerLandscape
                    ? ViewUtils.dip2px(this, READER_SIDE_PANEL_WIDTH_DP)
                    : readerSwipe.getWidth();
            if (content == null || width <= 0) {
                return;
            }
            int panelPadding = readerPanel.getPaddingTop() + readerPanel.getPaddingBottom();
            int maxContentHeight = Math.max(0, available - panelPadding);
            content.measure(
                    View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(maxContentHeight, View.MeasureSpec.AT_MOST));
            panelHeight = content.getMeasuredHeight() + panelPadding;
        }
        if (panelHeight <= 0) {
            return;
        }
        ViewGroup.LayoutParams params = readerPanel.getLayoutParams();
        if (params.height == panelHeight) {
            return;
        }
        params.height = panelHeight;
        readerPanel.setLayoutParams(params);
    }

    private void buildReaderTabs() {
        if (drawerTab == null) {
            return;
        }
        // Rebuild instead of selecting null: Material TabLayout leaves the old tab view
        // highlighted when it is deselected this way.  Rebuilding starts with no tab selected so
        // a reopened menu shows only the tab bar until the user picks one.
        drawerTab.removeAllTabs();
        drawerTab.addTab(drawerTab.newTab().setText(R.string.tab_chapters)
                .setIcon(R.drawable.ic_menu_chapters).setTag(TAB_CHAPTERS), false);
        drawerTab.addTab(drawerTab.newTab().setText(R.string.tab_saves)
                .setIcon(R.drawable.ic_menu_bookmark).setTag(TAB_SAVES), false);
        drawerTab.addTab(drawerTab.newTab().setText(R.string.tab_font)
                .setIcon(R.drawable.ic_menu_textsize).setTag(TAB_FONT), false);
        drawerTab.addTab(drawerTab.newTab().setText(R.string.tab_more)
                .setIcon(R.drawable.ic_menu_setting).setTag(TAB_MORE), false);
        if (readerLandscape && readerRail != null) {
            prepareReaderRailMenu();
            clearReaderRailSelection();
            selectedReaderTabIndex = -1;
        }
    }

    private void prepareReaderRailMenu() {
        Menu menu = readerRail.getMenu();
        for (int i = 0; i < menu.size(); i++) {
            MenuItem item = menu.getItem(i);
            menu.setGroupCheckable(item.getGroupId(), true, false);
        }
    }

    private void clearReaderRailSelection() {
        if (readerRail == null) {
            return;
        }
        Menu menu = readerRail.getMenu();
        for (int i = 0; i < menu.size(); i++) {
            menu.getItem(i).setChecked(false);
        }
    }

    private int readerTabIndexForMenuId(int itemId) {
        for (int i = 0; i < READER_TAB_MENU_IDS.length; i++) {
            if (READER_TAB_MENU_IDS[i] == itemId) {
                return i;
            }
        }
        return -1;
    }

    private int getSelectedReaderTabIndex() {
        if (readerLandscape) {
            return selectedReaderTabIndex;
        }
        return drawerTab == null ? -1 : drawerTab.getSelectedTabPosition();
    }

    private void selectReaderTab(int tabIndex) {
        if (tabIndex < 0 || tabIndex >= TAB_COUNT) {
            return;
        }
        if (readerLandscape) {
            prepareReaderRailMenu();
            clearReaderRailSelection();
            MenuItem item = readerRail.getMenu().findItem(READER_TAB_MENU_IDS[tabIndex]);
            if (item != null) {
                item.setChecked(true);
            }
            selectedReaderTabIndex = tabIndex;
            showReaderPanel(tabIndex);
        } else if (drawerTab != null) {
            TabLayout.Tab tab = drawerTab.getTabAt(tabIndex);
            if (tab != null) {
                tab.select();
            }
        }
    }

    private void showReaderPanel(int tabIndex) {
        readerPanel.setVisibility(View.VISIBLE);
        panelChapters.setVisibility(tabIndex == TAB_CHAPTERS ? View.VISIBLE : View.GONE);
        panelSaves.setVisibility(tabIndex == TAB_SAVES ? View.VISIBLE : View.GONE);
        panelFont.setVisibility(tabIndex == TAB_FONT ? View.VISIBLE : View.GONE);
        readerMoreScroll.setVisibility(tabIndex == TAB_MORE ? View.VISIBLE : View.GONE);
        if (tabIndex == TAB_MORE) {
            refreshMoreActions();
        }
        updateReaderPanelHeight(tabIndex);

        if (tabIndex == TAB_CHAPTERS) {
            displayingEinkPage = chapterList;
            readerSwipe.setNoInterceptView(chapterList);
            if (einkMode) {
                startEinkPage(chapterList);
            }
        } else if (tabIndex == TAB_SAVES) {
            displayingEinkPage = bookmarkList;
            readerSwipe.setNoInterceptView(bookmarkList);
            if (einkMode) {
                startEinkPage(bookmarkList);
            }
        } else {
            displayingEinkPage = null;
            if (tabIndex == TAB_FONT) {
                readerSwipe.setNoInterceptView(panelFont);
            } else if (tabIndex == TAB_MORE) {
                readerSwipe.setNoInterceptView(readerMoreScroll);
            } else {
                readerSwipe.setNoInterceptView(null);
            }
        }
    }

    private void hideReaderPanel() {
        readerPanel.setVisibility(View.GONE);
        panelChapters.setVisibility(View.GONE);
        panelSaves.setVisibility(View.GONE);
        panelFont.setVisibility(View.GONE);
        readerMoreScroll.setVisibility(View.GONE);
        displayingEinkPage = null;
        if (readerSwipe != null) {
            readerSwipe.setNoInterceptView(null);
        }
    }

    private void startEinkPage(final EinkRecyclerView page) {
        int height = page.getHeight();
        if (height <= 0) {
            height = readerPanel.getHeight();
        }
        if (height <= 0) {
            height = Math.round(getResources().getDisplayMetrics().heightPixels
                    * READER_PANEL_HEIGHT_RATIO);
        }
        if (height > 0) {
            page.startEinkMode(LinearLayout.VERTICAL, (int) (height * 0.9f));
        }
    }

    private void closeReaderMenu() {
        if (readerSwipe != null) {
            readerSwipe.closeDrawer(true);
        }
    }

    private void toggleReaderMenu() {
        if (readerSwipe == null) {
            return;
        }
        if (readerSwipe.isDrawerOpen()) {
            readerSwipe.closeDrawer(true);
        } else {
            readerSwipe.openDrawer(true);
        }
    }

    private boolean isReaderMenuOpen() {
        return readerSwipe != null && readerSwipe.isDrawerOpen();
    }

    private void showMoreOptionsMenu() {
        if (readerSwipe == null) {
            return;
        }
        if (isReaderMenuOpen()) {
            selectReaderTab(TAB_MORE);
        } else {
            pendingReaderTab = TAB_MORE;
            readerSwipe.openDrawer(true);
        }
    }

    // ------------------------------------------------------------------ typography panel

    private void setupFontSizePanel() {
        fontSizeSlider = findViewById(R.id.sldFontSize);
        txtFontSizeValue = findViewById(R.id.txtFontSizeValue);
        refreshFontSizePanel();
        fontSizeSlider.addOnChangeListener(new Slider.OnChangeListener() {
            @Override
            public void onValueChange(@NonNull Slider slider, float value, boolean fromUser) {
                int percent = Math.round(value);
                txtFontSizeValue.setText(getString(R.string.font_size_percent, percent));
            }
        });
        fontSizeSlider.addOnSliderTouchListener(new Slider.OnSliderTouchListener() {
            @Override
            public void onStartTrackingTouch(@NonNull Slider slider) {
            }

            @Override
            public void onStopTrackingTouch(@NonNull Slider slider) {
                applyFontSizePercent(Math.round(slider.getValue()));
            }
        });
    }

    private void refreshFontSizePanel() {
        if (fontSizeSlider == null) {
            return;
        }
        int percent = percentForTextSize(SpUtils.getInstance(this).getTextSize());
        fontSizeSlider.setValue(percent);
        txtFontSizeValue.setText(getString(R.string.font_size_percent, percent));
    }

    private void applyFontSizePercent(int percent) {
        int textSize = textSizeForPercent(percent);
        if (textSize != SpUtils.getInstance(this).getTextSize()) {
            setFontSize(textSize);
        }
    }

    private static int textSizeForPercent(int percent) {
        return Math.round(BASE_TEXT_SIZE * percent / 100f);
    }

    private static int percentForTextSize(int textSize) {
        int bestPercent = 100;
        int bestDifference = Integer.MAX_VALUE;
        for (int percent = FONT_PERCENT_MIN; percent <= FONT_PERCENT_MAX; percent += FONT_PERCENT_STEP) {
            int difference = Math.abs(textSizeForPercent(percent) - textSize);
            if (difference < bestDifference) {
                bestDifference = difference;
                bestPercent = percent;
            }
        }
        return bestPercent;
    }

    private interface ReadingMarginReader {
        int get();
    }

    private interface ReadingMarginWriter {
        void set(int value);
    }

    private void setupReadingMarginPanel() {
        SpUtils prefs = SpUtils.getInstance(this);
        bindMarginStepper(R.id.stepperTopMargin, R.string.reader_margin_top,
                this::getReadingTopMargin, prefs::setReadingMarginTop);
        boolean landscapeBottom = isLandscapeOrientation();
        ReadingMarginReader bottomReader = landscapeBottom
                ? prefs::getReadingMarginBottomLandscape
                : prefs::getReadingMarginBottom;
        ReadingMarginWriter bottomWriter = landscapeBottom
                ? prefs::setReadingMarginBottomLandscape
                : prefs::setReadingMarginBottom;
        bindMarginStepper(R.id.stepperBottomMargin, R.string.reader_margin_bottom,
                bottomReader, bottomWriter);
        bindMarginStepper(R.id.stepperHorizontalMargin, R.string.reader_margin_horizontal,
                prefs::getReadingMarginHorizontal, prefs::setReadingMarginHorizontal);
    }

    private boolean isLandscapeOrientation() {
        return getResources().getConfiguration().orientation
                == Configuration.ORIENTATION_LANDSCAPE;
    }

    private void bindMarginStepper(int stepperId, int labelRes,
                                   ReadingMarginReader reader, ReadingMarginWriter writer) {
        View stepper = findViewById(stepperId);
        TextView labelView = stepper.findViewById(R.id.txtMarginLabel);
        TextView valueView = stepper.findViewById(R.id.txtMarginValue);
        View minus = stepper.findViewById(R.id.btnMarginMinus);
        View plus = stepper.findViewById(R.id.btnMarginPlus);
        labelView.setText(labelRes);
        String label = getString(labelRes);
        valueView.setText(String.valueOf(clampReadingMargin(reader.get())));
        minus.setContentDescription(getString(R.string.margin_decrease, label));
        plus.setContentDescription(getString(R.string.margin_increase, label));
        minus.setOnClickListener(v -> changeReadingMargin(reader, writer, valueView,
                -READER_MARGIN_STEP_DP));
        plus.setOnClickListener(v -> changeReadingMargin(reader, writer, valueView,
                READER_MARGIN_STEP_DP));
    }

    private void changeReadingMargin(ReadingMarginReader reader, ReadingMarginWriter writer,
                                     TextView valueView, int delta) {
        int current = clampReadingMargin(reader.get());
        int next = clampReadingMargin(current + delta);
        if (next == current) {
            return;
        }
        writer.set(next);
        valueView.setText(String.valueOf(next));
        applyReadingMargins();
    }

    private void setupLandscapeTwoColumnOption() {
        swLandscapeTwoColumn = findViewById(R.id.swLandscapeTwoColumn);
        swLandscapeTwoColumn.setChecked(
                SpUtils.getInstance(this).getReaderLandscapeTwoColumn());
        swLandscapeTwoColumn.setOnCheckedChangeListener((buttonView, isChecked) -> {
            SpUtils.getInstance(this).setReaderLandscapeTwoColumn(isChecked);
            evaluteJavascriptFunction("setLandscapeTwoColumn", isChecked);
        });
        findViewById(R.id.rowLandscapeTwoColumn).setOnClickListener(
                v -> swLandscapeTwoColumn.toggle());
    }

    // ------------------------------------------------------------------ more panel

    private void buildMoreActions() {
        LinearLayout container = findViewById(R.id.moreActions);
        container.removeAllViews();
        addMoreAction(container, R.drawable.ic_menu_save, R.string.quick_save,
                v -> quickSave());
        addMoreAction(container, R.drawable.ic_menu_load, R.string.quick_load,
                v -> quickLoad());
        addMoreAction(container, R.drawable.ic_menu_reload, R.string.reload,
                v -> reloadBook());
        moreCompleteRow = addMoreAction(container, R.drawable.ic_menu_done,
                R.string.mark_as_complete, v -> markComplete());
        addMoreAction(container, R.drawable.ic_menu_add_to_desktop_dark,
                R.string.add_to_desktop, v -> addToDesktop());
        moreUnpinRow = addMoreAction(container, R.drawable.ic_menu_add_to_desktop_dark,
                R.string.remove_from_desktop, v -> removeFromDesktop());
    }

    private View addMoreAction(LinearLayout container, int iconRes, int labelRes,
                               View.OnClickListener listener) {
        View row = getLayoutInflater().inflate(R.layout.reader_action_row, container, false);
        ((ImageView) row.findViewById(R.id.imgActionIcon)).setImageResource(iconRes);
        ((TextView) row.findViewById(R.id.txtActionLabel)).setText(labelRes);
        row.setOnClickListener(listener);
        container.addView(row);
        return row;
    }

    private void refreshMoreActions() {
        if (readingBook == null) {
            return;
        }
        if (moreCompleteRow != null) {
            ((TextView) moreCompleteRow.findViewById(R.id.txtActionLabel))
                    .setText(readingBook.getType() == 2
                            ? R.string.mark_as_not_completed : R.string.mark_as_complete);
        }
        if (moreUnpinRow != null) {
            moreUnpinRow.setVisibility(SpUtils.getInstance(this).isInDesktop(readingBook.getUUID())
                    ? View.VISIBLE : View.GONE);
        }
        if (readerPanel != null && readerPanel.getVisibility() == View.VISIBLE
                && getSelectedReaderTabIndex() == TAB_MORE) {
            updateReaderPanelHeight(TAB_MORE);
        }
    }

    private void quickSave() {
        if (!currentProgressCfi.isEmpty()) {
            DBUtils.quickSave(readingBook.getUUID(), currentProgressCfi, currentChapter + "\n" + currentPage);
            snack(getString(R.string.saved));
            bookmarkAdapter.update();
        }
    }

    private void quickLoad() {
        DBUtils.BookMark quickLoadBookmark = DBUtils.quickLoad(this, readingBook.getUUID());
        if (quickLoadBookmark.getEpubcft().isEmpty()) {
            snack(getString(R.string.load_empty_save));
            return;
        }
        navTo(quickLoadBookmark.getEpubcft());
        snack(getString(R.string.loaded));
        closeReaderMenu();
    }

    private void reloadBook() {
        setFontSize(SpUtils.getInstance(this).getTextSize());
        closeReaderMenu();
    }

    private void markComplete() {
        if (readingBook.getType() == 0) {
            new MaterialAlertDialogBuilder(this)
                    .setTitle(R.string.mark_as_complete)
                    .setMessage(R.string.dlg_complete_msg)
                    .setPositiveButton(android.R.string.yes, new DialogInterface.OnClickListener() {
                        @Override
                        public void onClick(DialogInterface dialog, int which) {
                            DBUtils.execSql("update library set type=2 where uuid=?", readingBook.getUUID());
                            finish();
                        }
                    })
                    .setNegativeButton(android.R.string.no, null)
                    .show();
        } else if (readingBook.getType() == 2) {
            readingBook.setType(0);
            DBUtils.execSql("update library set type=0 where uuid=?", readingBook.getUUID());
            snack(getString(R.string.success));
            refreshMoreActions();
        }
    }

    private void addToDesktop() {
        final String[] listEntries = new String[SpUtils.DESKTOP_SLOT_COUNT];
        List<DBUtils.BookEntry> desktopBooks = SpUtils.getInstance(this).getDesktopBooks();
        for (int i = 0; i < listEntries.length; i++) {
            DBUtils.BookEntry bookEntry = desktopBooks.get(i);
            if (bookEntry == null) {
                listEntries[i] = getString(R.string.pin_priority_empty, i + 1);
            } else {
                listEntries[i] = getString(R.string.pin_priority_item, i + 1,
                        TextUtils.stripText(bookEntry.getDisplayName(), 32));
            }
        }
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.menu_add_to_desktop)
                .setItems(listEntries, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        SpUtils.getInstance(ReadingActivity.this).removeFromDesktop(readingBook.getUUID());
                        SpUtils.getInstance(ReadingActivity.this).setDesktopSlot(which, readingBook.getUUID());
                        Toast.makeText(ReadingActivity.this, getString(R.string.tm_added_to_desktop), Toast.LENGTH_SHORT).show();
                        refreshMoreActions();
                    }
                })
                .show();
    }

    private void removeFromDesktop() {
        SpUtils.getInstance(this).removeFromDesktop(readingBook.getUUID());
        Toast.makeText(this, getString(R.string.tm_removed_from_desktop), Toast.LENGTH_SHORT).show();
        refreshMoreActions();
    }

    private void toggleTempBookmark(MenuItem item) {
        if (tempBookmark == null) {
            tempBookmark = currentProgressCfi;
            item.setIcon(R.drawable.ic_menu_bookmark_lock);
        } else {
            evaluteJavascriptFunction("navTo", tempBookmark);
            tempBookmark = null;
            item.setIcon(R.drawable.ic_menu_bookmark_unlock);
        }
        tintTempBookmarkItem(item);
    }

    private void tintTempBookmarkItem(MenuItem item) {
        if (item == null || readerToolbar == null) {
            return;
        }
        int color = MaterialColors.getColor(readerToolbar,
                com.google.android.material.R.attr.colorOnSurface);
        MenuItemCompat.setIconTintList(item, ColorStateList.valueOf(color));
    }

    // ------------------------------------------------------------------ keys and gamepad

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {

        if (keyCode == KeyEvent.KEYCODE_VOLUME_UP || keyCode == KeyEvent.KEYCODE_VOLUME_DOWN) {

            if (event.getRepeatCount() > 0) {
                return true;
            }
            if (isReaderMenuOpen()) {
                if (einkMode) {
                    if (displayingEinkPage != null) {
                        if (keyCode == KeyEvent.KEYCODE_VOLUME_UP) {
                            displayingEinkPage.pageUp();
                            return true;
                        }

                        if (keyCode == KeyEvent.KEYCODE_VOLUME_DOWN) {
                            displayingEinkPage.pageDown();
                            return true;
                        }
                    }
                }
                return super.onKeyDown(keyCode, event);
            }

            if (keyCode == KeyEvent.KEYCODE_VOLUME_UP) {
                evaluteJavascriptFunction("prev");
                return true;
            }

            if (keyCode == KeyEvent.KEYCODE_VOLUME_DOWN) {
                evaluteJavascriptFunction("next");
                return true;
            }
        }
        return super.onKeyDown(keyCode, event);
    }


    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        if (ViewUtils.sourceIsGamepad(event.getSource())) {
            if (event.getAction() == KeyEvent.ACTION_UP) {
                return processKeyDown(event.getKeyCode(), event);
            }
        }


        return super.dispatchKeyEvent(event);
    }


    public boolean processKeyDown(int keyCode, KeyEvent event) {

        if (keyCode == KeyEvent.KEYCODE_BUTTON_SELECT || keyCode == KeyEvent.KEYCODE_BUTTON_START) {
            toggleReaderMenu();

            return true;
        }

        if ((keyCode == KeyEvent.KEYCODE_BUTTON_L1 || keyCode == KeyEvent.KEYCODE_BUTTON_R1)
                && isReaderMenuOpen()) {
            int selectedTabPosition = getSelectedReaderTabIndex();
            selectedTabPosition++;
            if (selectedTabPosition >= TAB_COUNT) {
                selectedTabPosition = 0;
            }
            selectReaderTab(selectedTabPosition);
            return true;
        }


        if (keyCode == KeyEvent.KEYCODE_BUTTON_Y) {
            showMoreOptionsMenu();

            return true;
        }

        if (!isReaderMenuOpen()) {
            Log.d(TAG, "processKeyDown: " + keyCode);
            if (keyCode == KeyEvent.KEYCODE_BUTTON_L1 || keyCode == KeyEvent.KEYCODE_DPAD_UP || keyCode == KeyEvent.KEYCODE_BUTTON_X) {
                evaluteJavascriptFunction("prev");
                return true;
            }
            if (keyCode == KeyEvent.KEYCODE_BUTTON_R1 || keyCode == KeyEvent.KEYCODE_DPAD_DOWN || keyCode == KeyEvent.KEYCODE_BUTTON_A) {
                evaluteJavascriptFunction("next");
                return true;
            }
        }


        if (keyCode == KeyEvent.KEYCODE_BACK || keyCode == KeyEvent.KEYCODE_BUTTON_B) {
            onBackPressed();
            return true;
        }

        return false;
    }

    private String tempBookmark = null;

    public void setFontSize(int fontSize) {
        Log.w(TAG, "setTextSize: " + fontSize);
        SpUtils.getInstance(this).setTextSize(fontSize);
        final String cfi = currentProgressCfi;
        evaluteJavascriptFunction("setTextSize", fontSize);
        hWnd.postDelayed(new Runnable() {
            @Override
            public void run() {
                navTo(cfi);
            }
        }, 500);
    }

    private int loadingFlag = -1;

    private Runnable loadingLazyShower = new Runnable() {
        @Override
        public void run() {
            if (loadingFlag > 0) {
                loadingFlag--;
            }
            findViewById(R.id.pbrLoading).setVisibility(loadingFlag == 0 ? View.VISIBLE : View.INVISIBLE);
            hWnd.postDelayed(this, 50);
        }
    };


    @Override
    protected void onDestroy() {
        bookView.clearCache(false);
        bookView.destroy();
        hWnd.removeCallbacks(loadingLazyShower);
        cachedFont = null;
        super.onDestroy();
    }

    public void extractBook(DBUtils.BookEntry be, String target) {
        EpubUtils.ExtractBook(this, be, target, new EpubUtils.BookLoadCallback() {
            @Override
            public void onResult(boolean b) {
                if (b) {
                    initBook();
                } else {
                    finish();
                }
            }
        });
    }

    String contentOpfPath = "";

    AssetManager assetManager;

    @SuppressLint("SetJavaScriptEnabled")
    public void initBook() {
        assetManager = getResources().getAssets();

        WebSettings ws = bookView.getSettings();
        ws.setAllowContentAccess(true);
        ws.setAllowFileAccess(true);
        // ws.setAppCacheEnabled(true);
        // ws.setAppCachePath(getCacheDir()+"/bvc");
        ws.setDatabaseEnabled(true);

        ws.setCacheMode(WebSettings.LOAD_DEFAULT);
        ws.setJavaScriptEnabled(true);
        ws.setUseWideViewPort(true);
        ws.setLoadWithOverviewMode(true);
        ws.setDefaultFontSize(SpUtils.getInstance(this).getTextSize());
        // EPUB content is themed by the bundled reader (index.html) from SpUtils.isDarkTheme().
        // Keep WebView algorithmic darkening off so it cannot double-darken or invert book images.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            bookView.setForceDarkAllowed(false);
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ws.setAlgorithmicDarkeningAllowed(false);
        }
        bookView.setWebContentsDebuggingEnabled(true);
        if (SpUtils.getInstance(this).getShouldClearCache()) {
            try {
                bookView.clearCache(true);
            } catch (Exception ex) {
                ex.printStackTrace();
            }
            SpUtils.getInstance(this).setShouldClearCache(false);
        }

        if (TextUtils.isEmpty(SpUtils.getInstance(this).getCustomFontUri())) {
            dummyCSSContent = "";
        }

        initHtmlCallback();
        bookView.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                if (request.getUrl().toString().startsWith(internalUrlStatic)) {
                    return false;
                } else {
                    Intent i = new Intent(Intent.ACTION_VIEW, request.getUrl());
                    startActivity(i);
                    return true;
                }
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView view, String url) {
                if (url.toString().startsWith(internalUrlStatic)) {
                    return false;
                } else {
                    Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
                    startActivity(i);
                    return true;
                }
            }

            @Nullable
            @Override
            public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
                String url = request.getUrl().toString();
                return this.shouldInterceptRequest(view, url);
            }

            @Nullable
            @Override
            public WebResourceResponse shouldInterceptRequest(WebView view, String url) {
                try {
                    Log.e("url", url);
                    try {
                        if (url.startsWith(dummyScriptUrl)) {
                            return new WebResourceResponse("text/javascript", "UTF-8", 200, "OK", null, new ByteArrayInputStream(new byte[0]));
                        }
                        if (url.startsWith(dummyCSSUrl)) {
                            return new WebResourceResponse("text/javascript", "UTF-8", 200, "OK", null, new ByteArrayInputStream(dummyCSSContent.getBytes(StandardCharsets.UTF_8)));
                        }

                        if (url.startsWith(internalUrlStatic)) {
                            String path = url.substring(internalUrlStatic.length());
                            return processStaticResource(path);
                        }
                        if (url.startsWith(internalUrlBook)) {
                            String path = url.substring(internalUrlBook.length());
                            return processBookResource(path);
                        }

                    } catch (Exception ex) {
                    }
                    if (url.endsWith(".ttf")) {
                        //Fix slow load while missing fonts.
                        HashMap<String, String> resp = new HashMap<String, String>();
                        resp.put("Access-Control-Allow-Origin", "*");
                        resp.put("Access-Control-Allow-Methods", "POST,GET,OPTIONS,DELETE");
                        resp.put("Access-Control-Max-Age", "3600");
                        resp.put("Cache-Control", "max-age=114514");
                        resp.put("Access-Control-Allow-Headers", "x-requested-with,Authorization");
                        resp.put("Access-Control-Allow-Credentials", "true");
                        InputStream fontInputStream = null;
                        String customFont = SpUtils.getInstance(ReadingActivity.this).getCustomFontUri();
                        if (TextUtils.isEmpty(customFont)) {
                            fontInputStream = assetManager.open("roboto.ttf");
                        } else {
                            try {
                                fontInputStream = getCustomFontStream(customFont);
                            } catch (Exception ex) {
                                // The font file may have been moved or removed from the library.
                                ex.printStackTrace();
                                fontInputStream = assetManager.open("roboto.ttf");
                            }
                        }

                        WebResourceResponse wr = new WebResourceResponse(MimeTypeMap.getSingleton().getMimeTypeFromExtension(MimeTypeMap.getFileExtensionFromUrl("roboto.ttf")), "UTF-8", 200, "OK", resp, fontInputStream);

                        return wr;
                    }


                } catch (Exception ex) {
                }

                HashMap<String, String> resp = new HashMap<String, String>();
                resp.put("Access-Control-Allow-Origin", "*");
                resp.put("Access-Control-Allow-Methods", "POST,GET,OPTIONS,DELETE");
                resp.put("Access-Control-Max-Age", "3600");
                resp.put("Cache-Control", "max-age=114514");
                resp.put("Access-Control-Allow-Headers", "x-requested-with,Authorization");
                resp.put("Access-Control-Allow-Credentials", "true");

                WebResourceResponse wr = new WebResourceResponse("text/html", "UTF-8", 200, "OK", resp, new ByteArrayInputStream("404 not found".getBytes()));

                return wr;
            }

            public WebResourceResponse processStaticResource(String path) throws IOException {
                MimeTypeMap mmp = MimeTypeMap.getSingleton();
                InputStream is = assetManager.open("epubjs/static" + path, AssetManager.ACCESS_STREAMING);
                String type = mmp.getMimeTypeFromExtension(MimeTypeMap.getFileExtensionFromUrl(path));
                return new WebResourceResponse(type, null, is);
            }

            public WebResourceResponse processBookResource(String path) throws FileNotFoundException {
                MimeTypeMap mmp = MimeTypeMap.getSingleton();
                try {
                    String anotherName = URLDecoder.decode(path, StandardCharsets.UTF_8.name());
                    if (new File(bookRootPath, anotherName).exists()) {
                        path = anotherName;
                    }
                } catch (UnsupportedEncodingException e) {
                    throw new RuntimeException(e);
                }
                InputStream is = new FileInputStream(new File(bookRootPath, path));

                String type = mmp.getMimeTypeFromExtension(MimeTypeMap.getFileExtensionFromUrl(path));
                return new WebResourceResponse(type, null, is);
            }
        });
        bookView.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onConsoleMessage(ConsoleMessage e) {
                String msg = e.message();
                if (msg.startsWith("<::")) {
                    int end = msg.indexOf(':', 3);
                    final String type = (msg.substring(3, end));
                    final String data = (msg.substring(end + 1));
                    if (htmlCallbacks.containsKey(type)) {
                        hWnd.post(new Runnable() {
                            @Override
                            public void run() {
                                if (htmlCallbacks.containsKey(type)) {
                                    htmlCallbacks.get(type).run(data);
                                }
                            }
                        });
                        return true;
                    }
                }
                return super.onConsoleMessage(e);
            }

            @Override
            public void onConsoleMessage(String message, int lineNumber, String sourceID) {
                super.onConsoleMessage(message, lineNumber, sourceID);
            }


        });
        bookView.setOnKeyListener(new View.OnKeyListener() {
            @Override
            public boolean onKey(View v, int keyCode, KeyEvent event) {
                if (ViewUtils.sourceIsGamepad(event.getSource())) {
                    return true;
                }
                return false;
            }
        });

        bookView.setOnGenericMotionListener(new View.OnGenericMotionListener() {
            @Override
            public boolean onGenericMotion(View v, MotionEvent event) {
                if (ViewUtils.sourceIsGamepad(event.getSource())) {

                    return true;
                }
                return false;
            }
        });
        bookView.setFocusable(false);
        bookView.loadUrl(homeUrl);
    }

    private InputStream getCustomFontStream(String customFont) throws IOException {
        if (cachedFont != null && cachedFont.length > 0) {
            return new ByteArrayInputStream(cachedFont);
        }
        ByteArrayOutputStream byteArrayOutputStream;
        try (InputStream is = BookStorage.openInputStream(this, Uri.parse(customFont))) {
            byteArrayOutputStream = new ByteArrayOutputStream();
            int read = 0;
            byte[] buffer = new byte[4096];
            while ((read = is.read(buffer)) > 0) {
                byteArrayOutputStream.write(buffer, 0, read);
            }
        }
        cachedFont = byteArrayOutputStream.toByteArray();
        return new ByteArrayInputStream(cachedFont);
    }

    String currentChapter = "";
    String currentPage = "";

    HashMap<String, TocEntry> tocHashMap = new HashMap<>();
    HashMap<String, Action<String>> htmlCallbacks = new HashMap<>();

    private String currentProgressCfi = "";

    ArrayList<TocEntry> tocList = new ArrayList<>();


    public void initHtmlCallback() {
        htmlCallbacks.put("GET_SAVING", new Action<String>() {
            @Override
            public void run(String arg) {
                currentProgressCfi = arg;
            }
        });

        htmlCallbacks.put("EPUB_BOOK_INIT_START", new Action<String>() {
            @Override
            public void run(String arg) {
                evaluteJavascriptFunction("loadBookAtUrl", contentOpfPath,
                        DBUtils.autoLoad(ReadingActivity.this, readingBook.getUUID()).getEpubcft(),
                        SpUtils.getInstance(ReadingActivity.this).getTextSize(),
                        SpUtils.isDarkTheme(ReadingActivity.this),
                        SpUtils.getInstance(ReadingActivity.this).getReaderLandscapeTwoColumn());
            }
        });
        htmlCallbacks.put("EPUB_BOOK_INIT_SUCCESS", new Action<String>() {
            @Override
            public void run(String arg) {
                evaluteJavascriptFunction("reportBookInfo");

            }
        });

        htmlCallbacks.put("EPUBTOC", new Action<String>() {
            @Override
            public void run(String arg) {
                toc = JsonConvert.fromJson(arg, TocEntry[].class);
                enumrateToc(toc);
                chapterList.setLayoutManager(new LinearLayoutManager(ReadingActivity.this, LinearLayoutManager.VERTICAL, false));
                chapterList.setAdapter(new TocAdapter());
            }

            int stack = 0;

            void enumrateToc(TocEntry[] root) {
                if (root == null) {
                    return;
                }
                for (TocEntry toc : root) {
                    tocList.add((TocEntry) toc.clone());
                    String tabs = "";
                    for (int i = 0; i < stack; i++) {
                        tabs += "    ";
                    }
                    String str = "";
                    try {
                        tocList.get(tocList.size() - 1).label = tabs + tocList.get(tocList.size() - 1).label.trim();
                        tocHashMap.put(toc.href, toc);
                    } catch (NullPointerException npe) {
                        Log.e("Unknown toc", "", npe);
                    }
                    stack++;
                    enumrateToc(toc.subitems);
                    stack--;
                }
            }
        });

        htmlCallbacks.put("EPUBSPINE", new Action<String>() {
            @Override
            public void run(String arg) {
                spines = JsonConvert.fromJson(arg, BookSpine[].class);
            }
        });

        htmlCallbacks.put("REPORT_LOCATION", new Action<String>() {
            @Override
            public void run(String arg) {
                currentPage = arg;
                displayPageInfo();
            }
        });


        htmlCallbacks.put("REPORT_CHAPTER", new Action<String>() {
            @Override
            public void run(String arg) {
                currentChapter = arg;
                displayPageInfo();
            }
        });
        htmlCallbacks.put("SHOW_PROGRESS", new Action<String>() {
            @Override
            public void run(String arg) {
                loadingFlag = arg.equals("1") ? 10 : -1;
            }
        });

        htmlCallbacks.put("AUTO_SAVE_REQUIRE", new Action<String>() {
            @Override
            public void run(String arg) {
                DBUtils.autoSave(readingBook.getUUID(), arg, currentChapter + "\n" + currentPage);
            }
        });

        htmlCallbacks.put("CENTER_CLICKED", new Action<String>() {
            long lastTime = -1;

            @Override
            public void run(String arg) {
                if (System.currentTimeMillis() - lastTime < 800) {
                    toggleReaderMenu();
                }
                lastTime = System.currentTimeMillis();
            }
        });

        htmlCallbacks.put("SWIPE", new Action<String>() {
            @Override
            public void run(String arg) {
                // Nothing to do here. The page switch is handled in index.html
            }
        });
    }

    void displayPageInfo() {
        if (readerToolbar != null) {
            readerToolbar.setSubtitle("[" + currentPage + "] " + currentChapter);
        }
        TextView chapterInfo = findViewById(R.id.txtChapterInfo2);
        if (chapterInfo != null) {
            chapterInfo.setText(currentPage + " " + currentChapter);
        }
    }

    public void evaluteJavascriptFunction(String functionName, Object... arguments) {
        StringBuilder scriptBuilder = new StringBuilder();
        scriptBuilder.append(functionName).append("(");
        for (int i = 0; i < arguments.length; i++) {
            Object obj = arguments[i];
            if (obj == null) {
                scriptBuilder.append("null");
            } else if (obj instanceof String) {
                scriptBuilder.append(TextUtils.escapeText((String) obj));
            } else if (obj instanceof Boolean) {
                scriptBuilder.append(obj.toString().toLowerCase());
            } else {
                scriptBuilder.append(obj.toString());
            }
            if (i != arguments.length - 1) {
                scriptBuilder.append(",");
            }
        }
        scriptBuilder.append(");");
        bookView.evaluateJavascript(scriptBuilder.toString(), null);
    }


    class TocAdapter extends RecyclerView.Adapter<TocAdapter.TocHolder> {


        @NonNull
        @Override
        public TocHolder onCreateViewHolder(@NonNull ViewGroup viewGroup, int i) {
            return new TocHolder(getLayoutInflater().inflate(R.layout.adapter_toc, viewGroup, false));
        }

        @Override
        public void onBindViewHolder(@NonNull TocHolder tocHolder, int i) {
            tocHolder.tv.setText(tocList.get(i).label);
            tocHolder.btn.setTag(tocList.get(i));
            tocHolder.btn.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View view) {
                    TocEntry toc = (TocEntry) view.getTag();
                    evaluteJavascriptFunction("navTo", toc.href);
                    closeReaderMenu();
                }
            });
        }

        @Override
        public int getItemCount() {
            return tocList.size();
        }

        class TocHolder extends RecyclerView.ViewHolder {
            TextView tv;
            View root;
            ImageButton btn;

            public TocHolder(@NonNull View itemView) {
                super(itemView);
                root = itemView;
                tv = itemView.findViewById(R.id.txtListItem);
                btn = itemView.findViewById(R.id.btnGo);
            }
        }
    }

    class BookmarkAdapter extends RecyclerView.Adapter<BookmarkAdapter.BookmarkViewHolder> {
        List<DBUtils.BookMark> bookmarls;

        public BookmarkAdapter() {
            bookmarls = DBUtils.queryBookmarks(ReadingActivity.this, readingBook.getUUID());
        }

        public void update() {
            bookmarls = DBUtils.queryBookmarks(ReadingActivity.this, readingBook.getUUID());
            notifyDataSetChanged();
        }

        @NonNull
        @Override
        public BookmarkViewHolder onCreateViewHolder(@NonNull ViewGroup viewGroup, int i) {
            return new BookmarkViewHolder(getLayoutInflater().inflate(R.layout.adapter_bookmark, viewGroup, false));
        }

        @SuppressLint("SimpleDateFormat")
        SimpleDateFormat sdf = new SimpleDateFormat("yyyy-MM-dd HH:mm");

        @SuppressLint("SetTextI18n")
        @Override
        public void onBindViewHolder(@NonNull BookmarkViewHolder bh, int i) {
            DBUtils.BookMark bm = bookmarls.get(i);
            if (bm.getSaveTime() < 0) {
                bh.txtTime.setVisibility(View.INVISIBLE);
            } else {
                bh.txtTime.setVisibility(View.VISIBLE);
                if (bm.getSlot() == 0) {
                    bh.txtTime.setText(getString(R.string.save_auto) + sdf.format(new Date(bm.getSaveTime())));
                } else if (bm.getSlot() == 1) {
                    bh.txtTime.setText(getString(R.string.save_quick) + sdf.format(new Date(bm.getSaveTime())));
                } else
                    bh.txtTime.setText(String.format(getString(R.string.save_normal), bm.getSlot() - 1, sdf.format(new Date(bm.getSaveTime()))));
            }
            bh.txtTitle.setText(bm.getName());
            bh.btnSave.setTag(bm);
            bh.btnLoad.setTag(bm);
            bh.btnSave.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View view) {
                    DBUtils.BookMark bm = (DBUtils.BookMark) view.getTag();
                    if (!currentProgressCfi.isEmpty()) {
                        DBUtils.setBookmark(readingBook.getUUID(), bm.getSlot(), currentChapter + "\n" + currentPage, currentProgressCfi);
                        snack(getString(R.string.saved));
                        update();
                    }
                }
            });

            bh.btnLoad.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View view) {
                    DBUtils.BookMark bm = (DBUtils.BookMark) view.getTag();
                    if (!bm.getEpubcft().isEmpty()) {
                        evaluteJavascriptFunction("navTo", bm.getEpubcft());
                        closeReaderMenu();
                        snack(getString(R.string.loaded));
                    }
                }
            });
        }

        @Override
        public int getItemCount() {
            return bookmarls.size();
        }


        class BookmarkViewHolder extends RecyclerView.ViewHolder {
            Button btnLoad;
            Button btnSave;
            TextView txtTime;
            TextView txtTitle;

            public BookmarkViewHolder(View itemView) {
                super(itemView);
                btnLoad = itemView.findViewById(R.id.btnBookmarkLoad);
                btnSave = itemView.findViewById(R.id.btnBookmarkSave);
                txtTime = itemView.findViewById(R.id.txtBookmarkTime);
                txtTitle = itemView.findViewById(R.id.txtBookmarkTitle);
            }
        }

    }

    public void snack(String str) {
        Snackbar.make(findViewById(R.id.readingRootView), str, 1500).show();
    }

    public void navTo(String cfi) {
        if (!cfi.isEmpty()) {
            evaluteJavascriptFunction("navTo", cfi);
        }
    }

    @Override
    public void onBackPressed() {
        if (isReaderMenuOpen()) {
            closeReaderMenu();
            return;
        }
        if (!currentProgressCfi.isEmpty()) {
            DBUtils.autoSave(readingBook.getUUID(), currentProgressCfi, currentChapter + "\n" + currentPage);
        }
        super.onBackPressed();
    }

    @Override
    protected void onResume() {
        super.onResume();
        bookView.onResume();
        if (null != bookmarkAdapter) {
            bookmarkAdapter.update();
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (!currentProgressCfi.isEmpty()) {
            DBUtils.autoSave(readingBook.getUUID(), currentProgressCfi, currentChapter + "\n" + currentPage);

        }
        bookView.onPause();
    }


    public static class TocEntry implements Cloneable {
        public String id;
        public String href;
        public String label;
        public TocEntry[] subitems;

        @Override
        protected Object clone() {
            TocEntry obj = new TocEntry();
            obj.href = href;
            obj.id = id;
            obj.label = label;
            obj.subitems = null;
            return obj;
        }
    }

    public static class BookSpine {
        public String idref;
        public int index;
        public String href;
    }

    public interface Action<T> {
        public void run(T arg);
    }
}
