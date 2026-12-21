package com.zyfdroid.epub;

import android.content.ClipData;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.InputMethodManager;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.PopupMenu;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.app.ActionBar;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.Toolbar;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.ColorUtils;
import androidx.core.graphics.drawable.DrawableCompat;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentManager;
import androidx.fragment.app.FragmentTransaction;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.bottomnavigation.BottomNavigationView;
import com.google.android.material.color.DynamicColors;
import com.google.android.material.color.MaterialColors;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.navigation.NavigationBarView;
import com.google.android.material.navigationrail.NavigationRailView;
import com.google.gson.Gson;
import com.zyfdroid.epub.server.ServerFragment;
import com.zyfdroid.epub.utils.AppUtils;
import com.zyfdroid.epub.utils.BookScanner;
import com.zyfdroid.epub.utils.BookStorage;
import com.zyfdroid.epub.utils.DBUtils;
import com.zyfdroid.epub.utils.SpUtils;
import com.zyfdroid.epub.utils.TextUtils;
import com.zyfdroid.epub.views.EinkRecyclerView;
import com.zyfdroid.epub.views.SwipeGestureFrameLayout;
import com.zyfdroid.epub.views.VerticalTextView;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;

/**
 * Single host of the four navigation pages: home, library, reading server and settings.
 * The navigation sits at the bottom in portrait and moves to a rail on the left for phone
 * landscape; sw600dp screens keep the bottom navigation for now.
 */
public class BookshelfActivity extends AppCompatActivity {

    /** Extra that makes the bookshelf ask the user to scan a freshly configured library. */
    public static final String EXTRA_PROMPT_SCAN = "promptScan";
    /** Selects a page when the activity is opened from a notification or another activity. */
    public static final String EXTRA_OPEN_TAB = "openTab";

    public static final int TAB_HOME = 0;
    public static final int TAB_LIBRARY = 1;
    public static final int TAB_SERVER = 2;
    public static final int TAB_SETTINGS = 3;

    private static final String STATE_TAB = "selectedTab";
    private static final String TAG_HOME = "home";
    private static final String TAG_LIBRARY = "library";
    private static final String TAG_SERVER = "server";
    private static final String TAG_SETTINGS = "settings";

    private static final int MENU_SCAN = 1002;
    private static final int MENU_SERVER_SETTINGS = 1003;
    private static final int MENU_SERVER_OPEN = 1004;
    private static final int REQUEST_NOTIFICATIONS = 1008;
    private static final String LOGCAT_TAG = "BookshelfActivity";

    private static final int VIEW_HEADER = 0;
    private static final int VIEW_DIVIDER = 1;
    private static final int VIEW_ITEM = 2;

    private final Gson jsonConvert = new Gson();
    private final Handler hWnd = new Handler(Looper.getMainLooper());
    private final ExecutorService drawerExecutor = Executors.newSingleThreadExecutor();
    private int drawerLoadGeneration = 0;

    private SwipeGestureFrameLayout swipeContent;
    private View drawerRoot;
    private View drawerScrim;
    private BottomNavigationView bottomNav;
    private NavigationRailView navigationRail;
    private NavigationBarView navigationBar;
    private Toolbar toolbar;
    private View verticalToolbar;
    private View verticalToolbarDivider;
    private ImageButton verticalNavButton;
    private ImageButton verticalActionButton;
    private ImageButton serverMoreButton;
    private VerticalTextView verticalTitle;
    private EinkRecyclerView navMain;
    private FolderDrawerAdapter folderAdapter;

    private int selectedTab = TAB_HOME;
    private Fragment currentFragment;
    private boolean suppressNavSelection = false;
    private boolean einkMode = false;
    private boolean firstResume = true;
    private boolean notificationPermissionRequested = false;
    private boolean isXTEinkAppInstalled = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        boolean eink = SpUtils.getInstance(this).getEinkMode();
        if (eink) {
            setTheme(R.style.Theme_EPUBium_Eink);
        }
        super.onCreate(savedInstanceState);

        if (!BookStorage.isConfigured(this)) {
            // The library folder was never picked or its permission is gone.
            startActivity(new Intent(this, SplashActivity.class));
            finish();
            return;
        }

        if (!eink) {
            // Material You dynamic colours on Android 12+.  E-ink mode keeps the
            // black/white theme installed above.
            DynamicColors.applyToActivityIfAvailable(this);
        }
        einkMode = eink;
        setContentView(R.layout.activity_bookshelf);
        if (einkMode) {
            getWindow().setWindowAnimations(0);
        }

        toolbar = findViewById(R.id.titMain);
        setSupportActionBar(toolbar);
        swipeContent = findViewById(R.id.swipeContent);
        drawerRoot = findViewById(R.id.drawerRoot);
        drawerScrim = findViewById(R.id.drawerScrim);
        if (einkMode) {
            drawerRoot.setElevation(0);
            findViewById(R.id.drawerBorder).setVisibility(View.VISIBLE);
        }
        swipeContent.attachDrawer(drawerRoot, drawerScrim);
        swipeContent.setNoAnimation(einkMode);
        swipeContent.setDragFollowsFinger(!einkMode);
        swipeContent.setSwipeEnabled(false);
        drawerScrim.setBackgroundColor(einkMode ? Color.TRANSPARENT : 0x66000000);

        verticalToolbar = findViewById(R.id.verticalToolbar);
        verticalToolbarDivider = findViewById(R.id.verticalToolbarDivider);
        verticalNavButton = findViewById(R.id.btnVerticalNav);
        verticalActionButton = findViewById(R.id.btnVerticalAction);
        verticalTitle = findViewById(R.id.txtVerticalTitle);
        verticalNavButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                swipeContent.toggleDrawer();
            }
        });
        verticalActionButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                scanDefaultPath();
            }
        });
        serverMoreButton = findViewById(R.id.btnServerMore);
        serverMoreButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showServerActionsMenu(serverMoreButton);
            }
        });

        navMain = findViewById(R.id.navMain);
        navMain.setLayoutManager(new LinearLayoutManager(this));
        folderAdapter = new FolderDrawerAdapter(new ArrayList<>());
        navMain.setAdapter(folderAdapter);

        bottomNav = findViewById(R.id.bottomNav);
        navigationRail = findViewById(R.id.navigationRail);
        // 手机横屏把底部导航移到左侧；sw600dp 大屏暂不适配，仍使用底部导航。
        if (AppUtils.isPhoneLandscape(this)) {
            bottomNav.setVisibility(View.GONE);
            navigationRail.setVisibility(View.VISIBLE);
            navigationBar = navigationRail;
            applyPhoneLandscapeDrawerWidth();
        } else {
            navigationRail.setVisibility(View.GONE);
            navigationBar = bottomNav;
        }
        if (einkMode) {
            navigationBar.setElevation(0);
            navigationBar.setItemRippleColor(ColorStateList.valueOf(Color.TRANSPARENT));
        }
        navigationBar.setOnItemSelectedListener(new NavigationBarView.OnItemSelectedListener() {
            @Override
            public boolean onNavigationItemSelected(@NonNull MenuItem item) {
                if (suppressNavSelection) {
                    return true;
                }
                selectTab(tabForMenuId(item.getItemId()));
                return true;
            }
        });

        isXTEinkAppInstalled = AppUtils.isXTEinkAppInstalled(this);
        loadDrawerMenu();
        applySystemBars();

        boolean promptScan = getIntent().getBooleanExtra(EXTRA_PROMPT_SCAN, false);
        if (promptScan) {
            getIntent().removeExtra(EXTRA_PROMPT_SCAN);
        }

        int startTab;
        if (getIntent().hasExtra(EXTRA_OPEN_TAB)) {
            startTab = getIntent().getIntExtra(EXTRA_OPEN_TAB, TAB_HOME);
            getIntent().removeExtra(EXTRA_OPEN_TAB);
        } else if (savedInstanceState != null) {
            startTab = savedInstanceState.getInt(STATE_TAB, TAB_HOME);
        } else {
            startTab = TAB_HOME;
        }
        selectedTab = -1;
        selectTab(normalizeTab(startTab));

        if (einkMode) {
            navMain.postDelayed(new Runnable() {
                @Override
                public void run() {
                    navMain.startEinkMode(LinearLayout.VERTICAL,
                            Math.max(1, (int) (navMain.getHeight() * 0.9f)));
                }
            }, 300);
        }

        if (promptScan) {
            hWnd.postDelayed(new Runnable() {
                @Override
                public void run() {
                    promptScanNewLibrary();
                }
            }, 600);
        }
    }

    private void applySystemBars() {
        int surface = MaterialColors.getColor(toolbar,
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

    /** 手机横屏把抽屉固定为屏幕宽度的 33%；竖屏与 sw600dp 大屏仍使用布局中的 280dp。 */
    private void applyPhoneLandscapeDrawerWidth() {
        final int percent = getResources().getInteger(R.integer.drawerWidthPercent);
        swipeContent.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
            @Override
            public void onLayoutChange(View v, int left, int top, int right, int bottom,
                                       int oldLeft, int oldTop, int oldRight, int oldBottom) {
                int hostWidth = swipeContent.getWidth();
                if (hostWidth <= 0) {
                    return;
                }
                int width = Math.round(hostWidth * percent / 100f);
                ViewGroup.LayoutParams params = drawerRoot.getLayoutParams();
                if (params.width != width) {
                    params.width = width;
                    drawerRoot.setLayoutParams(params);
                }
            }
        });
    }

    private int normalizeTab(int tab) {
        if (tab < TAB_HOME || tab > TAB_SETTINGS) {
            return TAB_HOME;
        }
        return tab;
    }

    private int menuIdForTab(int tab) {
        switch (tab) {
            case TAB_LIBRARY:
                return R.id.navLibrary;
            case TAB_SERVER:
                return R.id.navServer;
            case TAB_SETTINGS:
                return R.id.navSettings;
            case TAB_HOME:
            default:
                return R.id.navHome;
        }
    }

    private int tabForMenuId(int id) {
        if (id == R.id.navLibrary) {
            return TAB_LIBRARY;
        }
        if (id == R.id.navServer) {
            return TAB_SERVER;
        }
        if (id == R.id.navSettings) {
            return TAB_SETTINGS;
        }
        return TAB_HOME;
    }

    private String tagForTab(int tab) {
        switch (tab) {
            case TAB_LIBRARY:
                return TAG_LIBRARY;
            case TAB_SERVER:
                return TAG_SERVER;
            case TAB_SETTINGS:
                return TAG_SETTINGS;
            case TAB_HOME:
            default:
                return TAG_HOME;
        }
    }

    private Fragment createTabFragment(int tab) {
        switch (tab) {
            case TAB_LIBRARY:
                return new LibraryFragment();
            case TAB_SERVER:
                return new ServerFragment();
            case TAB_SETTINGS:
                return new SettingsFragment();
            case TAB_HOME:
            default:
                return new HomeFragment();
        }
    }

    private void selectTab(int tab) {
        tab = normalizeTab(tab);
        if (!suppressNavSelection) {
            int menuId = menuIdForTab(tab);
            if (navigationBar.getSelectedItemId() != menuId) {
                suppressNavSelection = true;
                navigationBar.setSelectedItemId(menuId);
                suppressNavSelection = false;
            }
        }
        if (selectedTab == tab && currentFragment != null) {
            updateToolbarForTab();
            return;
        }

        FragmentManager fm = getSupportFragmentManager();
        Fragment target = fm.findFragmentByTag(tagForTab(tab));
        if (target == null) {
            target = createTabFragment(tab);
        }
        FragmentTransaction tx = fm.beginTransaction();
        if (currentFragment != null && currentFragment != target) {
            tx.hide(currentFragment);
        }
        if (target.isAdded()) {
            tx.show(target);
        } else {
            tx.add(R.id.fragmentContainer, target, tagForTab(tab));
        }
        // Commit synchronously so the caller can immediately apply a library filter.
        tx.commitNow();

        currentFragment = target;
        selectedTab = tab;
        hideKeyboard();
        updateToolbarForTab();
        updateDrawerStateForTab();
        invalidateOptionsMenu();

        if (target instanceof HomeFragment) {
            ((HomeFragment) target).refresh();
        } else if (target instanceof LibraryFragment) {
            ((LibraryFragment) target).refresh();
        }
        if (tab == TAB_SERVER) {
            requestNotificationPermissionIfNeeded();
        }
    }

    private void requestNotificationPermissionIfNeeded() {
        if (notificationPermissionRequested || Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            return;
        }
        if (ContextCompat.checkSelfPermission(this,
                android.Manifest.permission.POST_NOTIFICATIONS)
                == PackageManager.PERMISSION_GRANTED) {
            return;
        }
        notificationPermissionRequested = true;
        requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS},
                REQUEST_NOTIFICATIONS);
    }

    private void updateToolbarForTab() {
        updateVerticalHeaderForTab();
        ActionBar actionBar = getSupportActionBar();
        if (actionBar == null) {
            return;
        }
        actionBar.setSubtitle(null);
        switch (selectedTab) {
            case TAB_LIBRARY:
                actionBar.setTitle(R.string.nav_library);
                actionBar.setSubtitle(getLibraryTitle());
                break;
            case TAB_SERVER:
                actionBar.setTitle(R.string.server_page_title);
                break;
            case TAB_SETTINGS:
                actionBar.setTitle(R.string.settings);
                break;
            case TAB_HOME:
            default:
                actionBar.setTitle(R.string.app_name);
                break;
        }
    }

    /**
     * 手机横屏的书库页用竖向标题栏替代顶部工具栏；服务器页不显示标题栏，
     * 只在内容右上角浮出更多菜单。首页、设置和 sw600dp 大屏保持顶部工具栏。
     */
    private void updateVerticalHeaderForTab() {
        if (verticalToolbar == null || serverMoreButton == null) {
            return;
        }
        boolean phoneLandscape = AppUtils.isPhoneLandscape(this);
        boolean showVertical = phoneLandscape && selectedTab == TAB_LIBRARY;
        boolean showServerMenu = phoneLandscape && selectedTab == TAB_SERVER;
        toolbar.setVisibility(showVertical || showServerMenu ? View.GONE : View.VISIBLE);
        verticalToolbar.setVisibility(showVertical ? View.VISIBLE : View.GONE);
        verticalToolbarDivider.setVisibility(showVertical ? View.VISIBLE : View.GONE);
        serverMoreButton.setVisibility(showServerMenu ? View.VISIBLE : View.GONE);
        if (!showVertical) {
            return;
        }
        // 横屏书库只显示当前筛选/文件夹，不再显示「书库」。
        verticalTitle.setText(getLibraryTitle());
        verticalNavButton.setVisibility(View.VISIBLE);
        verticalActionButton.setImageResource(R.drawable.ic_library_rescan);
        verticalActionButton.setContentDescription(
                getString(R.string.bookshelf_scan_for_books));
    }

    private void showServerActionsMenu(View anchor) {
        PopupMenu popup = new PopupMenu(this, anchor);
        popup.getMenu().add(Menu.NONE, MENU_SERVER_SETTINGS, Menu.NONE,
                R.string.server_settings);
        popup.getMenu().add(Menu.NONE, MENU_SERVER_OPEN, Menu.NONE,
                R.string.server_open_web);
        popup.setOnMenuItemClickListener(new PopupMenu.OnMenuItemClickListener() {
            @Override
            public boolean onMenuItemClick(MenuItem item) {
                return onOptionsItemSelected(item);
            }
        });
        popup.show();
    }

    private String getLibraryTitle() {
        LibraryFragment library = getLibraryFragment();
        if (library != null) {
            return library.getFilterTitle();
        }
        return getString(R.string.all_books);
    }

    private void updateDrawerStateForTab() {
        boolean library = selectedTab == TAB_LIBRARY;
        if (library) {
            toolbar.setNavigationIcon(R.drawable.ic_menu_drawer);
            toolbar.setNavigationContentDescription(R.string.open_drawer);
            toolbar.setNavigationOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    swipeContent.toggleDrawer();
                }
            });
            swipeContent.setSwipeEnabled(true);
        } else {
            toolbar.setNavigationIcon(null);
            toolbar.setNavigationOnClickListener(null);
            swipeContent.setSwipeEnabled(false);
            swipeContent.closeDrawer(true);
        }
    }

    private void hideKeyboard() {
        View focus = getCurrentFocus();
        if (focus == null) {
            return;
        }
        InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null) {
            imm.hideSoftInputFromWindow(focus.getWindowToken(), 0);
        }
        focus.clearFocus();
    }

    public void onLibraryFilterChanged() {
        loadDrawerMenu();
        if (selectedTab == TAB_LIBRARY) {
            updateToolbarForTab();
        }
    }

    public LibraryFragment getLibraryFragment() {
        Fragment f = getSupportFragmentManager().findFragmentByTag(TAG_LIBRARY);
        if (f instanceof LibraryFragment) {
            return (LibraryFragment) f;
        }
        return null;
    }

    public HomeFragment getHomeFragment() {
        Fragment f = getSupportFragmentManager().findFragmentByTag(TAG_HOME);
        if (f instanceof HomeFragment) {
            return (HomeFragment) f;
        }
        return null;
    }

    public ServerFragment getServerFragment() {
        Fragment f = getSupportFragmentManager().findFragmentByTag(TAG_SERVER);
        if (f instanceof ServerFragment) {
            return (ServerFragment) f;
        }
        return null;
    }

    public void openLibraryFilter(int filter) {
        selectTab(TAB_LIBRARY);
        LibraryFragment library = getLibraryFragment();
        if (library != null) {
            library.showFilter(filter);
        }
    }

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        return true;
    }

    @Override
    public boolean onPrepareOptionsMenu(Menu menu) {
        menu.clear();
        switch (selectedTab) {
            case TAB_HOME:
                break;
            case TAB_LIBRARY: {
                MenuItem scan = menu.add(Menu.NONE, MENU_SCAN, Menu.NONE, R.string.bookshelf_scan_for_books);
                Drawable icon = ContextCompat.getDrawable(this, R.drawable.ic_library_rescan);
                if (icon != null) {
                    icon = DrawableCompat.wrap(icon).mutate();
                    DrawableCompat.setTint(icon, MaterialColors.getColor(toolbar,
                            com.google.android.material.R.attr.colorOnSurface));
                    scan.setIcon(icon);
                }
                scan.setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS);
                break;
            }
            case TAB_SERVER: {
                menu.add(Menu.NONE, MENU_SERVER_SETTINGS, Menu.NONE, R.string.server_settings);
                menu.add(Menu.NONE, MENU_SERVER_OPEN, Menu.NONE, R.string.server_open_web);
                break;
            }
            case TAB_SETTINGS:
                break;
            default:
                break;
        }
        return true;
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        switch (item.getItemId()) {
            case MENU_SCAN:
                scanDefaultPath();
                return true;
            case MENU_SERVER_SETTINGS: {
                ServerFragment server = getServerFragment();
                if (server != null) {
                    server.showSettingsDialog();
                }
                return true;
            }
            case MENU_SERVER_OPEN: {
                ServerFragment server = getServerFragment();
                if (server != null) {
                    server.openInBrowser();
                }
                return true;
            }
            default:
                return super.onOptionsItemSelected(item);
        }
    }

    @Override
    public void onBackPressed() {
        if (swipeContent.isDrawerOpen()) {
            swipeContent.closeDrawer(true);
            return;
        }
        if (selectedTab != TAB_HOME) {
            selectTab(TAB_HOME);
            return;
        }
        super.onBackPressed();
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        if (event.getAction() == KeyEvent.ACTION_UP
                && processKeyDown(event.getKeyCode(), event)) {
            return true;
        }
        return super.dispatchKeyEvent(event);
    }

    public boolean processKeyDown(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_BUTTON_SELECT) {
            if (selectedTab == TAB_LIBRARY) {
                swipeContent.toggleDrawer();
                return true;
            }
            return false;
        }
        if (keyCode == KeyEvent.KEYCODE_BUTTON_Y) {
            openOptionsMenu();
            return true;
        }
        return false;
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (einkMode) {
            EinkRecyclerView page = getDisplayingEinkList();
            if (page != null) {
                if (keyCode == KeyEvent.KEYCODE_VOLUME_UP) {
                    page.pageUp();
                    return true;
                }
                if (keyCode == KeyEvent.KEYCODE_VOLUME_DOWN) {
                    page.pageDown();
                    return true;
                }
            }
        }
        return super.onKeyDown(keyCode, event);
    }

    private EinkRecyclerView getDisplayingEinkList() {
        if (swipeContent.isDrawerOpen()) {
            return navMain;
        }
        if (selectedTab == TAB_LIBRARY) {
            LibraryFragment library = getLibraryFragment();
            if (library != null) {
                return library.getEinkList();
            }
        } else if (selectedTab == TAB_HOME) {
            HomeFragment home = getHomeFragment();
            if (home != null) {
                return home.getEinkList();
            }
        }
        return null;
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (firstResume) {
            firstResume = false;
            return;
        }
        refreshAllTabs();
    }

    public void refreshAllTabs() {
        HomeFragment home = getHomeFragment();
        if (home != null) {
            home.refresh();
        }
        LibraryFragment library = getLibraryFragment();
        if (library != null) {
            library.refresh();
        }
        loadDrawerMenu();
        if (selectedTab == TAB_LIBRARY) {
            updateToolbarForTab();
        }
    }

    /** Used by the e-ink switch: apply the new theme and stay on the settings page. */
    public void recreateKeepingTab() {
        getIntent().putExtra(EXTRA_OPEN_TAB, selectedTab);
        recreate();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if (intent.hasExtra(EXTRA_OPEN_TAB)) {
            int tab = intent.getIntExtra(EXTRA_OPEN_TAB, TAB_HOME);
            intent.removeExtra(EXTRA_OPEN_TAB);
            selectTab(normalizeTab(tab));
        }
        if (intent.getBooleanExtra(EXTRA_PROMPT_SCAN, false)) {
            intent.removeExtra(EXTRA_PROMPT_SCAN);
            promptScanNewLibrary();
        }
    }

    @Override
    protected void onDestroy() {
        hWnd.removeCallbacksAndMessages(null);
        drawerLoadGeneration++;
        drawerExecutor.shutdownNow();
        super.onDestroy();
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putInt(STATE_TAB, selectedTab);
    }

    // ------------------------------------------------------------------ library drawer

    private void loadDrawerMenu() {
        if (folderAdapter == null) {
            return;
        }
        LibraryFragment library = getLibraryFragment();
        final int filter = library == null ? LibraryFragment.FILTER_ALL : library.getFilter();
        final DBUtils.BookEntry currentFolder = library == null ? null : library.getCurrentFolder();
        final int generation = ++drawerLoadGeneration;

        // Build the fixed entries immediately; the folder list is filled in after the query.
        folderAdapter.data = buildDrawerMenuData(filter, currentFolder, null);
        folderAdapter.update();
        try {
            drawerExecutor.execute(new Runnable() {
                @Override
                public void run() {
                    List<DBUtils.BookEntry> folders = null;
                    try {
                        folders = DBUtils.queryFoldersNotEmpty();
                    } catch (Throwable t) {
                        Log.e(LOGCAT_TAG, "Failed to load drawer folders", t);
                    }
                    final List<DBUtils.BookEntry> result = folders;
                    if (result == null) {
                        return;
                    }
                    hWnd.post(new Runnable() {
                        @Override
                        public void run() {
                            if (generation != drawerLoadGeneration || isFinishing()
                                    || isDestroyed() || folderAdapter == null) {
                                return;
                            }
                            folderAdapter.data = buildDrawerMenuData(
                                    filter, currentFolder, result);
                            folderAdapter.update();
                        }
                    });
                }
            });
        } catch (RejectedExecutionException e) {
            Log.w(LOGCAT_TAG, "Drawer executor is shut down", e);
        }
    }

    private List<FolderViewData> buildDrawerMenuData(int filter,
                                                     final DBUtils.BookEntry currentFolder,
                                                     List<DBUtils.BookEntry> folders) {
        List<FolderViewData> data = new ArrayList<>();
        data.add(new FolderViewData(VIEW_DIVIDER, getString(R.string.drawer_browse), 0));

        data.add(new FolderViewData(VIEW_ITEM, getString(R.string.all_books),
                R.drawable.ic_menu_folder, filter == LibraryFragment.FILTER_ALL, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openDrawerFilter(LibraryFragment.FILTER_ALL, null);
            }
        }));
        data.add(new FolderViewData(VIEW_ITEM, getString(R.string.home_pinned),
                R.drawable.ic_menu_bookmark, filter == LibraryFragment.FILTER_PINNED, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openDrawerFilter(LibraryFragment.FILTER_PINNED, null);
            }
        }));
        data.add(new FolderViewData(VIEW_ITEM, getString(R.string.complete_books),
                R.drawable.ic_menu_done, filter == LibraryFragment.FILTER_COMPLETED, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openDrawerFilter(LibraryFragment.FILTER_COMPLETED, null);
            }
        }));
        data.add(new FolderViewData(VIEW_DIVIDER, getString(R.string.folders), 0));

        if (folders != null) {
            for (final DBUtils.BookEntry folder : folders) {
                boolean selected = filter == LibraryFragment.FILTER_FOLDER
                        && currentFolder != null
                        && currentFolder.getUUID().equals(folder.getUUID());
                data.add(new FolderViewData(VIEW_ITEM, folder.getDisplayName(),
                        R.drawable.ic_menu_folder, selected, new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        openDrawerFilter(LibraryFragment.FILTER_FOLDER, folder);
                    }
                }));
            }
        }
        return data;
    }

    private void openDrawerFilter(int filter, DBUtils.BookEntry folder) {
        swipeContent.closeDrawer(true);
        LibraryFragment library = getLibraryFragment();
        if (library == null) {
            return;
        }
        if (filter == LibraryFragment.FILTER_FOLDER && folder != null) {
            library.showFolder(folder);
        } else {
            library.showFilter(filter);
        }
    }

    private void promptScanNewLibrary() {
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.bookshelf_scan_for_books)
                .setMessage(R.string.bookshelf_new_library_prompt)
                .setPositiveButton(R.string.bookshelf_scan_now, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        startScan(false);
                    }
                })
                .setNegativeButton(R.string.bookshelf_scan_later, null)
                .show();
    }

    private void startScan(boolean fullscan) {
        BookScanner.scanBooks(this, new BookScanner.OnBookFinished() {
            @Override
            public void onFinish() {
                refreshAllTabs();
            }
        }, fullscan);
    }

    public void scanDefaultPath() {
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.bookshelf_scan_for_books)
                .setMessage(R.string.bookshelf_begin_scan)
                .setPositiveButton(android.R.string.yes, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        startScan(false);
                    }
                })
                .setNegativeButton(android.R.string.no, null)
                .setNeutralButton(R.string.bookshelf_rescan_all, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialogInterface, int i) {
                        new MaterialAlertDialogBuilder(BookshelfActivity.this)
                                .setTitle(R.string.bookshelf_rescan_all)
                                .setMessage(R.string.bookshelf_rescan_message)
                                .setPositiveButton(android.R.string.yes, new DialogInterface.OnClickListener() {
                                    @Override
                                    public void onClick(DialogInterface dialogInterface, int i) {
                                        startScan(true);
                                    }
                                })
                                .setNegativeButton(android.R.string.no, null)
                                .show();
                    }
                })
                .show();
    }

    // ------------------------------------------------------------------ book actions

    public void onBookClick(final DBUtils.BookEntry be) {
        DBUtils.execSql("update library set lastopen=? where uuid=?",
                System.currentTimeMillis(), be.getUUID());
        hWnd.postDelayed(new Runnable() {
            @Override
            public void run() {
                refreshAllTabs();
            }
        }, 2000);
        if (SpUtils.getInstance(this).shouldOpenWithExternalReader()) {
            try {
                Intent intent = new Intent(Intent.ACTION_VIEW);
                // The database keeps the virtual path; the SAF document uri is derived here.
                Uri contentUri = BookStorage.toDocumentUri(this, be.getPath());
                if (contentUri == null) {
                    throw new IllegalStateException("Cannot resolve " + be.getPath());
                }
                intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                        | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
                intent.setDataAndType(contentUri, "application/epub+zip");
                startActivity(intent);
            } catch (Exception ex) {
                ex.printStackTrace();
                Toast.makeText(this, R.string.open_no_external, Toast.LENGTH_SHORT).show();
            }
            return;
        }
        Intent i = new Intent(this, ReadingActivity.class);
        i.putExtra("book", jsonConvert.toJson(be));
        startActivity(i);
    }

    public void onBookLongClick(final DBUtils.BookEntry readingBook, View targetView) {
        PopupMenu popupMenu = new PopupMenu(this, targetView);
        popupMenu.inflate(R.menu.menu_book_context);

        MenuItem completeItem = popupMenu.getMenu().findItem(R.id.mnuComplete);
        if (completeItem != null && readingBook.getType() == DBUtils.BookEntry.TYPE_BOOK_COMPLETE) {
            completeItem.setTitle(R.string.mark_as_not_completed);
        }

        boolean pinned = SpUtils.getInstance(this).isInDesktop(readingBook.getUUID());
        MenuItem addPin = popupMenu.getMenu().findItem(R.id.mnuAddToDesktop);
        if (addPin != null) {
            addPin.setVisible(true);
        }
        MenuItem removePin = popupMenu.getMenu().findItem(R.id.mnuRemoveFromDesktop);
        if (removePin != null) {
            removePin.setVisible(pinned);
        }
        MenuItem xteink = popupMenu.getMenu().findItem(R.id.mnuShareToXTEink);
        if (xteink != null) {
            xteink.setVisible(isXTEinkAppInstalled);
        }
        MenuItem addToDesktop = popupMenu.getMenu().findItem(R.id.mnuAddToDesktop);
        if (addToDesktop != null) {
            addToDesktop.setTitle(R.string.add_to_desktop);
        }
        MenuItem removeFromDesktop = popupMenu.getMenu().findItem(R.id.mnuRemoveFromDesktop);
        if (removeFromDesktop != null) {
            removeFromDesktop.setTitle(R.string.remove_from_desktop);
        }
        MenuItem complete = popupMenu.getMenu().findItem(R.id.mnuComplete);
        if (complete != null && readingBook.getType() != DBUtils.BookEntry.TYPE_BOOK_COMPLETE) {
            complete.setTitle(R.string.mark_as_complete);
        }

        popupMenu.setOnMenuItemClickListener(new PopupMenu.OnMenuItemClickListener() {
            @Override
            public boolean onMenuItemClick(MenuItem item) {
                int itemId = item.getItemId();
                if (itemId == R.id.mnuOpenRead) {
                    onBookClick(readingBook);
                } else if (itemId == R.id.mnuComplete) {
                    if (readingBook.getType() == DBUtils.BookEntry.TYPE_BOOK) {
                        new MaterialAlertDialogBuilder(BookshelfActivity.this)
                                .setTitle(R.string.mark_as_complete)
                                .setMessage(R.string.dlg_complete_msg)
                                .setPositiveButton(android.R.string.yes, new DialogInterface.OnClickListener() {
                                    @Override
                                    public void onClick(DialogInterface dialog, int which) {
                                        DBUtils.execSql("update library set type=? where uuid=?",
                                                DBUtils.BookEntry.TYPE_BOOK_COMPLETE,
                                                readingBook.getUUID());
                                        refreshAllTabs();
                                    }
                                })
                                .setNegativeButton(android.R.string.no, null)
                                .show();
                    } else if (readingBook.getType() == DBUtils.BookEntry.TYPE_BOOK_COMPLETE) {
                        readingBook.setType(DBUtils.BookEntry.TYPE_BOOK);
                        DBUtils.execSql("update library set type=? where uuid=?",
                                DBUtils.BookEntry.TYPE_BOOK, readingBook.getUUID());
                        Toast.makeText(BookshelfActivity.this,
                                getString(R.string.success), Toast.LENGTH_SHORT).show();
                        refreshAllTabs();
                    }
                } else if (itemId == R.id.mnuAddToDesktop) {
                    showPinPriorityDialog(readingBook);
                } else if (itemId == R.id.mnuRemoveFromDesktop) {
                    SpUtils.getInstance(BookshelfActivity.this).removeFromDesktop(readingBook.getUUID());
                    Toast.makeText(BookshelfActivity.this,
                            R.string.tm_removed_from_desktop, Toast.LENGTH_SHORT).show();
                    refreshAllTabs();
                } else if (itemId == R.id.mnuShareTo) {
                    shareBook(readingBook);
                } else if (itemId == R.id.mnuShareToXTEink) {
                    shareBookToApp(readingBook, AppUtils.XTEINL_PACKAGE_NAME);
                }
                return true;
            }
        });
        popupMenu.show();
    }

    private void showPinPriorityDialog(final DBUtils.BookEntry book) {
        final List<DBUtils.BookEntry> desktopBooks =
                SpUtils.getInstance(this).getDesktopBooks();
        String[] listEntries = new String[SpUtils.DESKTOP_SLOT_COUNT];
        for (int i = 0; i < listEntries.length; i++) {
            DBUtils.BookEntry entry = desktopBooks.get(i);
            if (entry == null) {
                listEntries[i] = getString(R.string.pin_priority_empty, i + 1);
            } else {
                listEntries[i] = getString(R.string.pin_priority_item, i + 1,
                        TextUtils.stripText(entry.getDisplayName(), 32));
            }
        }
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.pin_priority_title)
                .setItems(listEntries, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        SpUtils.getInstance(BookshelfActivity.this).removeFromDesktop(book.getUUID());
                        SpUtils.getInstance(BookshelfActivity.this).setDesktopSlot(which, book.getUUID());
                        Toast.makeText(BookshelfActivity.this,
                                R.string.tm_added_to_desktop, Toast.LENGTH_SHORT).show();
                        refreshAllTabs();
                    }
                })
                .show();
    }

    private void shareBook(DBUtils.BookEntry be) {
        try {
            Intent intent = new Intent(Intent.ACTION_SEND);
            Uri contentUri = BookStorage.toDocumentUri(this, be.getPath());
            if (contentUri == null) {
                throw new IllegalStateException("Cannot resolve " + be.getPath());
            }
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            intent.putExtra(Intent.EXTRA_STREAM, contentUri);
            intent.setDataAndType(contentUri, "application/epub+zip");
            intent.setClipData(ClipData.newRawUri("", contentUri));
            startActivity(Intent.createChooser(intent, getString(R.string.abc_share_book_to)));
        } catch (Exception ex) {
            ex.printStackTrace();
            Toast.makeText(this, R.string.open_no_external, Toast.LENGTH_SHORT).show();
        }
    }

    private void shareBookToApp(DBUtils.BookEntry be, String appPackage) {
        try {
            Intent intent = new Intent(Intent.ACTION_SEND);
            Uri contentUri = BookStorage.toDocumentUri(this, be.getPath());
            if (contentUri == null) {
                throw new IllegalStateException("Cannot resolve " + be.getPath());
            }
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            intent.putExtra(Intent.EXTRA_STREAM, contentUri);
            intent.setDataAndType(contentUri, "application/epub+zip");
            intent.setClipData(ClipData.newRawUri("", contentUri));
            intent.setPackage(appPackage);
            startActivity(intent);
        } catch (Exception ex) {
            ex.printStackTrace();
            Toast.makeText(this, R.string.open_no_external, Toast.LENGTH_SHORT).show();
        }
    }

    // ------------------------------------------------------------------ drawer adapter

    private class FolderDrawerAdapter extends RecyclerView.Adapter<FolderDrawerAdapter.Holder> {

        List<FolderViewData> data;

        FolderDrawerAdapter(List<FolderViewData> data) {
            this.data = data;
        }

        void update() {
            notifyDataSetChanged();
        }

        @Override
        public int getItemCount() {
            return data.size();
        }

        @Override
        public int getItemViewType(int position) {
            return data.get(position).type;
        }

        @NonNull
        @Override
        public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            int layout;
            if (viewType == VIEW_HEADER) {
                layout = R.layout.activity_bookshelf_navhead;
            } else if (viewType == VIEW_DIVIDER) {
                layout = R.layout.adapter_folder_divider;
            } else {
                layout = R.layout.adapter_folder_item;
            }
            return new Holder(LayoutInflater.from(BookshelfActivity.this)
                    .inflate(layout, parent, false), viewType);
        }

        @Override
        public void onBindViewHolder(@NonNull Holder holder, int position) {
            FolderViewData item = data.get(position);
            if (holder.type == VIEW_DIVIDER) {
                holder.text.setText(item.text);
                return;
            }
            if (holder.type != VIEW_ITEM) {
                return;
            }
            holder.text.setText(item.text);
            holder.icon.setImageResource(item.icon);
            holder.text.setTypeface(Typeface.DEFAULT, item.selected ? Typeface.BOLD : Typeface.NORMAL);
            holder.selectedIndicator.setVisibility(item.selected ? View.VISIBLE : View.INVISIBLE);
            holder.itemView.setOnClickListener(item.clicker);
        }

        class Holder extends RecyclerView.ViewHolder {
            final int type;
            final TextView text;
            final ImageView icon;
            final View selectedIndicator;

            Holder(@NonNull View itemView, int type) {
                super(itemView);
                this.type = type;
                if (type == VIEW_DIVIDER) {
                    text = itemView.findViewById(R.id.txtText);
                    icon = null;
                    selectedIndicator = null;
                } else if (type == VIEW_ITEM) {
                    text = itemView.findViewById(R.id.txtText);
                    icon = itemView.findViewById(R.id.imgIcon);
                    selectedIndicator = itemView.findViewById(R.id.selIndicator);
                } else {
                    text = null;
                    icon = null;
                    selectedIndicator = null;
                }
            }
        }
    }

    private static class FolderViewData {
        final int type;
        final String text;
        final int icon;
        final boolean selected;
        final View.OnClickListener clicker;

        FolderViewData(int type, String text, int icon) {
            this(type, text, icon, false, null);
        }

        FolderViewData(int type, String text, int icon, boolean selected,
                       View.OnClickListener clicker) {
            this.type = type;
            this.text = text;
            this.icon = icon;
            this.selected = selected;
            this.clicker = clicker;
        }
    }
}
