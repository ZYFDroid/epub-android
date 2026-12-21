package com.zyfdroid.epub;

import android.content.Context;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.zyfdroid.epub.adapters.BookGridAdapter;
import com.zyfdroid.epub.utils.AppUtils;
import com.zyfdroid.epub.utils.DBUtils;
import com.zyfdroid.epub.utils.SpUtils;
import com.zyfdroid.epub.views.EinkRecyclerView;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;

/**
 * Second page: the library grid.  It scrolls vertically; the activity handles the left-to-right
 * swipe that opens the drawer (all books / pinned / finished / folders).
 *
 * <p>The database work runs on a single background thread and is loaded page by page when the
 * list approaches its end, so opening the page never blocks the UI thread.
 */
public class LibraryFragment extends Fragment {

    public static final int FILTER_ALL = 0;
    public static final int FILTER_PINNED = 1;
    public static final int FILTER_COMPLETED = 2;
    public static final int FILTER_FOLDER = 3;

    private static final String TAG = "LibraryFragment";
    // About ten rows in portrait; the list asks for the next page two rows before the end.
    private static final int PAGE_SIZE = 30;
    private static final int LOAD_MORE_THRESHOLD_ROWS = 2;

    private EinkRecyclerView listBooks;
    private TextView txtScanHint;
    private ProgressBar progressBooks;
    private BookGridAdapter adapter;

    private int filter = FILTER_ALL;
    private DBUtils.BookEntry currentFolder;
    private boolean einkMode;

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private ExecutorService executor;
    private int loadGeneration;
    private boolean reloading;
    private boolean loadingMore;
    private boolean hasMore;
    private boolean loadMorePosted;
    private int loadingFilter = FILTER_ALL;
    private String loadingFolderUuid;
    private LibraryDataSource activeSource;

    private final BookGridAdapter.Listener bookListener = new BookGridAdapter.Listener() {
        @Override
        public void onBookClick(DBUtils.BookEntry book) {
            BookshelfActivity activity = getBookshelfActivity();
            if (activity != null) {
                activity.onBookClick(book);
            }
        }

        @Override
        public void onBookLongClick(DBUtils.BookEntry book, View anchor) {
            BookshelfActivity activity = getBookshelfActivity();
            if (activity != null) {
                activity.onBookLongClick(book, anchor);
            }
        }
    };

    @Nullable
    private BookshelfActivity getBookshelfActivity() {
        if (getActivity() instanceof BookshelfActivity) {
            return (BookshelfActivity) getActivity();
        }
        return null;
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_library, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        einkMode = SpUtils.getInstance(requireContext()).getEinkMode();
        listBooks = view.findViewById(R.id.listBooks);
        txtScanHint = view.findViewById(R.id.txtScanHint);
        progressBooks = view.findViewById(R.id.progressBooks);

        final int columns = Math.max(2, getResources().getInteger(R.integer.bookshelfCol));
        final GridLayoutManager layoutManager = new GridLayoutManager(requireContext(), columns);
        layoutManager.setSpanSizeLookup(new GridLayoutManager.SpanSizeLookup() {
            @Override
            public int getSpanSize(int position) {
                return adapter != null && adapter.isLoadingFooter(position)
                        ? layoutManager.getSpanCount() : 1;
            }
        });
        listBooks.setLayoutManager(layoutManager);
        adapter = new BookGridAdapter(requireContext(), 0, bookListener);
        adapter.setItemLayoutRes(R.layout.item_book_library);
        listBooks.setAdapter(adapter);
        if (einkMode) {
            listBooks.setItemAnimator(null);
            listBooks.setOverScrollMode(View.OVER_SCROLL_NEVER);
        }
        listBooks.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
            @Override
            public void onLayoutChange(View v, int left, int top, int right, int bottom,
                                       int oldLeft, int oldTop, int oldRight, int oldBottom) {
                updateItemHeight();
            }
        });
        listBooks.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override
            public void onScrolled(@NonNull RecyclerView recyclerView, int dx, int dy) {
                postMaybeLoadMore();
            }
        });
        listBooks.post(new Runnable() {
            @Override
            public void run() {
                updateItemHeight();
            }
        });

        executor = Executors.newSingleThreadExecutor();
        reloadInternal(true);
    }

    @Override
    public void onDestroyView() {
        loadGeneration++;
        reloading = false;
        loadingMore = false;
        loadMorePosted = false;
        activeSource = null;
        if (executor != null) {
            executor.shutdownNow();
            executor = null;
        }
        mainHandler.removeCallbacksAndMessages(null);
        super.onDestroyView();
    }

    private boolean isViewReady() {
        return getView() != null && listBooks != null && adapter != null && executor != null;
    }

    private void updateItemHeight() {
        if (adapter == null || listBooks == null || getContext() == null) {
            return;
        }
        int available = listBooks.getHeight() - listBooks.getPaddingTop()
                - listBooks.getPaddingBottom();
        if (available <= 0) {
            return;
        }
        int margins = Math.round(12f * getResources().getDisplayMetrics().density);
        int height = Math.max(1, available / getGridRows() - margins);
        adapter.setItemHeight(height);
    }

    /** 手机横屏每屏 2 行；竖屏与 sw600dp 大屏保持 3 行。 */
    private int getGridRows() {
        if (AppUtils.isPhoneLandscape(requireContext())) {
            return Math.max(1, getResources().getInteger(R.integer.bookshelfRow));
        }
        return 3;
    }

    /** Reloads the current filter on the background thread. */
    public void refresh() {
        if (!isViewReady()) {
            return;
        }
        if (reloading && filter == loadingFilter && sameFolder(currentFolder, loadingFolderUuid)) {
            // The view was just created or a filter change already started the same load.
            return;
        }
        reloadInternal(false);
    }

    /**
     * Starts a new load on the background thread.
     *
     * @param reset true for a filter change: clear the list and scroll back to the top.
     *              false keeps the current items visible while the same pages are reloaded.
     */
    private void reloadInternal(final boolean reset) {
        if (!isViewReady()) {
            return;
        }
        final int generation = ++loadGeneration;
        final int filterSnapshot = filter;
        final DBUtils.BookEntry folderSnapshot = currentFolder;
        loadingFilter = filterSnapshot;
        loadingFolderUuid = folderSnapshot == null ? null : folderSnapshot.getUUID();
        reloading = true;
        loadingMore = false;
        hasMore = false;
        activeSource = null;
        adapter.setLoadingFooter(false);
        if (reset) {
            adapter.setBooks(new ArrayList<DBUtils.BookEntry>());
            listBooks.scrollToPosition(0);
        }
        final int previousLoaded = reset ? 0 : adapter.getBookCount();
        progressBooks.setVisibility(View.VISIBLE);
        txtScanHint.setVisibility(View.GONE);
        final Context appContext = requireContext().getApplicationContext();
        try {
            executor.execute(new Runnable() {
                @Override
                public void run() {
                    try {
                        final LibraryDataSource source = new LibraryDataSource(
                                appContext, filterSnapshot, folderSnapshot);
                        // A normal refresh reloads the pages that were already on screen, so the
                        // scroll position is not lost when the user comes back to this tab.
                        final int pages = Math.max(1,
                                (previousLoaded + PAGE_SIZE - 1) / PAGE_SIZE);
                        List<DBUtils.BookEntry> loaded = new ArrayList<>();
                        boolean more = false;
                        for (int i = 0; i < pages; i++) {
                            List<DBUtils.BookEntry> page =
                                    source.loadPage(loaded.size(), PAGE_SIZE);
                            if (page.isEmpty()) {
                                more = false;
                                break;
                            }
                            loaded.addAll(page);
                            more = source.getTotal() > loaded.size();
                            if (!more) {
                                break;
                            }
                        }
                        final List<DBUtils.BookEntry> result = loaded;
                        final boolean moreResult = more;
                        mainHandler.post(new Runnable() {
                            @Override
                            public void run() {
                                if (generation != loadGeneration || !isViewReady()) {
                                    return;
                                }
                                activeSource = source;
                                reloading = false;
                                progressBooks.setVisibility(View.GONE);
                                adapter.setBooks(result);
                                hasMore = moreResult;
                                updateEmptyHint(result.isEmpty());
                                ensureEinkMode();
                                postMaybeLoadMore();
                            }
                        });
                    } catch (final Throwable t) {
                        Log.e(TAG, "Failed to load library", t);
                        mainHandler.post(new Runnable() {
                            @Override
                            public void run() {
                                if (generation != loadGeneration || !isViewReady()) {
                                    return;
                                }
                                reloading = false;
                                progressBooks.setVisibility(View.GONE);
                                updateEmptyHint(adapter.getBookCount() == 0);
                            }
                        });
                    }
                }
            });
        } catch (RejectedExecutionException e) {
            Log.w(TAG, "Library executor is shut down", e);
            reloading = false;
            progressBooks.setVisibility(View.GONE);
        }
    }

    private void loadNextPage() {
        if (!isViewReady() || reloading || loadingMore || !hasMore || activeSource == null) {
            return;
        }
        final int generation = loadGeneration;
        final LibraryDataSource source = activeSource;
        final int offset = adapter.getBookCount();
        loadingMore = true;
        adapter.setLoadingFooter(true);
        try {
            executor.execute(new Runnable() {
                @Override
                public void run() {
                    try {
                        final List<DBUtils.BookEntry> page = source.loadPage(offset, PAGE_SIZE);
                        final boolean more = source.getTotal() > offset + page.size();
                        mainHandler.post(new Runnable() {
                            @Override
                            public void run() {
                                if (generation != loadGeneration || !isViewReady()) {
                                    return;
                                }
                                loadingMore = false;
                                adapter.setLoadingFooter(false);
                                if (!page.isEmpty()) {
                                    adapter.addBooks(page);
                                }
                                hasMore = more && !page.isEmpty();
                                updateEmptyHint(adapter.getBookCount() == 0);
                                ensureEinkMode();
                                if (!page.isEmpty()) {
                                    postMaybeLoadMore();
                                }
                            }
                        });
                    } catch (final Throwable t) {
                        Log.e(TAG, "Failed to load next library page", t);
                        mainHandler.post(new Runnable() {
                            @Override
                            public void run() {
                                if (generation != loadGeneration || !isViewReady()) {
                                    return;
                                }
                                loadingMore = false;
                                adapter.setLoadingFooter(false);
                            }
                        });
                    }
                }
            });
        } catch (RejectedExecutionException e) {
            Log.w(TAG, "Library executor is shut down", e);
            loadingMore = false;
            adapter.setLoadingFooter(false);
        }
    }

    private void maybeLoadMore() {
        if (!isViewReady() || reloading || loadingMore || !hasMore || activeSource == null) {
            return;
        }
        if (!(listBooks.getLayoutManager() instanceof GridLayoutManager)) {
            return;
        }
        GridLayoutManager layoutManager = (GridLayoutManager) listBooks.getLayoutManager();
        int lastVisible = layoutManager.findLastVisibleItemPosition();
        if (lastVisible == RecyclerView.NO_POSITION) {
            return;
        }
        int threshold = layoutManager.getSpanCount() * LOAD_MORE_THRESHOLD_ROWS;
        if (lastVisible >= adapter.getItemCount() - 1 - threshold) {
            loadNextPage();
        }
    }

    /**
     * Scroll callbacks can run inside a measure/layout pass, where RecyclerView forbids changing
     * the adapter contents (for example adding the loading footer).  Defer the check one frame.
     */
    private void postMaybeLoadMore() {
        if (loadMorePosted) {
            return;
        }
        loadMorePosted = true;
        listBooks.post(new Runnable() {
            @Override
            public void run() {
                loadMorePosted = false;
                maybeLoadMore();
            }
        });
    }

    private void updateEmptyHint(boolean empty) {
        if (txtScanHint == null) {
            return;
        }
        if (!empty) {
            txtScanHint.setVisibility(View.GONE);
            return;
        }
        if (filter == FILTER_PINNED) {
            txtScanHint.setText(R.string.home_pinned_empty);
        } else if (filter == FILTER_COMPLETED) {
            txtScanHint.setText(R.string.home_recent_empty);
        } else {
            txtScanHint.setText(R.string.bookshelf_nobook);
        }
        txtScanHint.setVisibility(View.VISIBLE);
    }

    private void ensureEinkMode() {
        if (!einkMode || listBooks == null) {
            return;
        }
        listBooks.post(new Runnable() {
            @Override
            public void run() {
                if (!isAdded() || getView() == null) {
                    return;
                }
                if (listBooks.getHeight() <= 0) {
                    listBooks.postDelayed(this, 100);
                    return;
                }
                int available = listBooks.getHeight() - listBooks.getPaddingTop()
                        - listBooks.getPaddingBottom();
                listBooks.startEinkMode(LinearLayout.VERTICAL,
                        Math.max(1, available));
            }
        });
    }

    @Nullable
    public EinkRecyclerView getEinkList() {
        return listBooks;
    }

    public void showFilter(int newFilter) {
        if (newFilter == FILTER_FOLDER) {
            newFilter = FILTER_ALL;
        }
        if (newFilter != FILTER_ALL && newFilter != FILTER_PINNED
                && newFilter != FILTER_COMPLETED) {
            newFilter = FILTER_ALL;
        }
        boolean changed = filter != newFilter || currentFolder != null;
        filter = newFilter;
        currentFolder = null;
        if (listBooks != null) {
            listBooks.scrollToPosition(0);
        }
        if (changed) {
            BookshelfActivity activity = getBookshelfActivity();
            if (activity != null) {
                activity.onLibraryFilterChanged();
            }
        }
        reloadInternal(true);
    }

    public void showFolder(DBUtils.BookEntry folder) {
        if (folder == null) {
            showFilter(FILTER_ALL);
            return;
        }
        boolean changed = filter != FILTER_FOLDER || currentFolder == null
                || !currentFolder.getUUID().equals(folder.getUUID());
        filter = FILTER_FOLDER;
        currentFolder = folder;
        if (listBooks != null) {
            listBooks.scrollToPosition(0);
        }
        if (changed) {
            BookshelfActivity activity = getBookshelfActivity();
            if (activity != null) {
                activity.onLibraryFilterChanged();
            }
        }
        reloadInternal(true);
    }

    public void showAllBooks() {
        showFilter(FILTER_ALL);
    }

    public void showCompletedBooks() {
        showFilter(FILTER_COMPLETED);
    }

    public int getFilter() {
        return filter;
    }

    @Nullable
    public DBUtils.BookEntry getCurrentFolder() {
        return currentFolder;
    }

    public String getFilterTitle() {
        switch (filter) {
            case FILTER_PINNED:
                return getString(R.string.home_pinned);
            case FILTER_COMPLETED:
                return getString(R.string.complete_books);
            case FILTER_FOLDER:
                return currentFolder == null ? getString(R.string.all_books)
                        : currentFolder.getDisplayName();
            case FILTER_ALL:
            default:
                return getString(R.string.all_books);
        }
    }

    private boolean sameFolder(DBUtils.BookEntry folder, String uuid) {
        if (folder == null) {
            return uuid == null;
        }
        return folder.getUUID() != null && folder.getUUID().equals(uuid);
    }

    /**
     * Reads the current library filter one page at a time on the background thread.
     *
     * <p>The "all books" ordering is the original one: the first six unread books, then three
     * entries merged from the unread and finished lists by last-open time, then the remaining
     * unread books and finally the remaining finished books.  The counts and the few merge
     * candidates are read once; later pages only query their small range.
     */
    private static final class LibraryDataSource {

        private final Context context;
        private final int filter;
        private final DBUtils.BookEntry folder;

        private boolean prepared;
        private int total;
        private int unreadCount;
        private int finishedCount;
        private int firstUnreadCount;
        private int unreadNext;
        private int finishedNext;
        private final List<DBUtils.BookEntry> merged = new ArrayList<>();
        private final List<DBUtils.BookEntry> pinned = new ArrayList<>();

        LibraryDataSource(Context context, int filter, DBUtils.BookEntry folder) {
            this.context = context;
            this.filter = filter;
            this.folder = folder;
        }

        int getTotal() {
            prepare();
            return total;
        }

        List<DBUtils.BookEntry> loadPage(int offset, int limit) {
            prepare();
            if (limit <= 0 || offset < 0 || offset >= total) {
                return new ArrayList<>();
            }
            int pageStart = offset;
            int pageEnd = Math.min(total, offset + limit);
            if (filter == FILTER_PINNED) {
                return new ArrayList<>(pinned.subList(pageStart, pageEnd));
            }
            if (filter == FILTER_COMPLETED) {
                return queryTypePage(2, pageStart, pageEnd - pageStart);
            }
            List<DBUtils.BookEntry> out = new ArrayList<>(pageEnd - pageStart);
            int cursor = 0;
            cursor = appendQuery(out, cursor, 0, firstUnreadCount,
                    pageStart, pageEnd, 0);
            cursor = appendMerged(out, cursor, pageStart, pageEnd);
            cursor = appendQuery(out, cursor, unreadNext, unreadCount - unreadNext,
                    pageStart, pageEnd, 0);
            appendQuery(out, cursor, finishedNext, finishedCount - finishedNext,
                    pageStart, pageEnd, 2);
            return out;
        }

        private void prepare() {
            if (prepared) {
                return;
            }
            prepared = true;
            if (filter == FILTER_PINNED) {
                for (DBUtils.BookEntry entry
                        : SpUtils.getInstance(context).getDesktopBooks()) {
                    if (entry != null) {
                        pinned.add(entry);
                    }
                }
                total = pinned.size();
                return;
            }
            if (filter == FILTER_FOLDER && folder == null) {
                return;
            }
            if (filter == FILTER_COMPLETED) {
                total = countType(2);
                return;
            }
            unreadCount = countType(0);
            finishedCount = countType(2);
            firstUnreadCount = Math.min(6, unreadCount);
            unreadNext = firstUnreadCount;
            finishedNext = 0;
            List<DBUtils.BookEntry> unreadHeads = queryTypePage(0, unreadNext, 3);
            List<DBUtils.BookEntry> finishedHeads = queryTypePage(2, 0, 3);
            for (int i = 0; i < 3; i++) {
                if (unreadNext < unreadCount && finishedNext < finishedCount) {
                    DBUtils.BookEntry unread =
                            unreadHeads.get(unreadNext - firstUnreadCount);
                    DBUtils.BookEntry finished = finishedHeads.get(finishedNext);
                    if (finished.getLastOpenTime() >= unread.getLastOpenTime()) {
                        merged.add(finished);
                        finishedNext++;
                    } else {
                        merged.add(unread);
                        unreadNext++;
                    }
                } else {
                    break;
                }
            }
            total = firstUnreadCount + merged.size()
                    + (unreadCount - unreadNext) + (finishedCount - finishedNext);
        }

        private int appendQuery(List<DBUtils.BookEntry> out, int sectionStart,
                                int sourceStart, int length, int pageStart, int pageEnd,
                                int type) {
            if (length > 0) {
                int from = Math.max(pageStart, sectionStart);
                int to = Math.min(pageEnd, sectionStart + length);
                if (to > from) {
                    int queryOffset = sourceStart + (from - sectionStart);
                    out.addAll(queryTypePage(type, queryOffset, to - from));
                }
            }
            return sectionStart + length;
        }

        private int appendMerged(List<DBUtils.BookEntry> out, int sectionStart,
                                 int pageStart, int pageEnd) {
            int length = merged.size();
            if (length > 0) {
                int from = Math.max(pageStart, sectionStart);
                int to = Math.min(pageEnd, sectionStart + length);
                if (to > from) {
                    out.addAll(new ArrayList<>(merged.subList(
                            from - sectionStart, to - sectionStart)));
                }
            }
            return sectionStart + length;
        }

        private int countType(int type) {
            if (filter == FILTER_FOLDER) {
                return DBUtils.getCount("parent_uuid=? and type=?",
                        folder.getUUID(), String.valueOf(type));
            }
            return DBUtils.getCount("type=?", String.valueOf(type));
        }

        private List<DBUtils.BookEntry> queryTypePage(int type, int offset, int limit) {
            if (limit <= 0) {
                return new ArrayList<>();
            }
            StringBuilder sql = new StringBuilder();
            List<String> args = new ArrayList<>();
            if (filter == FILTER_FOLDER) {
                if (folder == null) {
                    return new ArrayList<>();
                }
                sql.append("parent_uuid=? and ");
                args.add(folder.getUUID());
            }
            sql.append("type=? order by lastopen desc limit ? offset ?");
            args.add(String.valueOf(type));
            args.add(String.valueOf(limit));
            args.add(String.valueOf(offset));
            return DBUtils.queryBooks(sql.toString(),
                    args.toArray(new String[args.size()]));
        }
    }
}
