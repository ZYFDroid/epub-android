package com.zyfdroid.epub;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.GridLayoutManager;

import com.zyfdroid.epub.adapters.BookGridAdapter;
import com.zyfdroid.epub.utils.DBUtils;
import com.zyfdroid.epub.utils.SpUtils;
import com.zyfdroid.epub.utils.TextUtils;
import com.zyfdroid.epub.views.EinkRecyclerView;

import java.util.ArrayList;
import java.util.List;

/**
 * Second page: the library grid.  It scrolls vertically; the activity handles the left-to-right
 * swipe that opens the drawer (all books / pinned / finished / folders).
 */
public class LibraryFragment extends Fragment {

    public static final int FILTER_ALL = 0;
    public static final int FILTER_PINNED = 1;
    public static final int FILTER_COMPLETED = 2;
    public static final int FILTER_FOLDER = 3;

    private EinkRecyclerView listBooks;
    private TextView txtScanHint;
    private BookGridAdapter adapter;

    private int filter = FILTER_ALL;
    private DBUtils.BookEntry currentFolder;
    private boolean einkMode;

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

        int columns = Math.max(2, getResources().getInteger(R.integer.bookshelfCol));
        listBooks.setLayoutManager(new GridLayoutManager(requireContext(), columns));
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
        listBooks.post(new Runnable() {
            @Override
            public void run() {
                updateItemHeight();
            }
        });
        refresh();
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
        int height = Math.max(1, available / 3 - margins);
        adapter.setItemHeight(height);
    }

    /** Reloads the current filter and lets the activity refresh the drawer and toolbar. */
    public void refresh() {
        if (getView() == null || getContext() == null || listBooks == null) {
            return;
        }
        List<DBUtils.BookEntry> books;
        int badgeRes = 0;
        switch (filter) {
            case FILTER_PINNED: {
                books = new ArrayList<>();
                for (DBUtils.BookEntry entry : SpUtils.getInstance(requireContext()).getDesktopBooks()) {
                    if (entry != null) {
                        books.add(entry);
                    }
                }
                badgeRes = R.string.home_pinned;
                break;
            }
            case FILTER_COMPLETED:
                books = DBUtils.queryBooks("type=2 order by lastopen desc");
                break;
            case FILTER_FOLDER:
                books = currentFolder == null
                        ? new ArrayList<DBUtils.BookEntry>()
                        : getRecommendBook("parent_uuid=? ", currentFolder.getUUID());
                break;
            case FILTER_ALL:
            default:
                books = getRecommendBook(null);
                break;
        }

        adapter.setForcedBadgeRes(badgeRes);
        adapter.setBooks(books);
        if (books.isEmpty()) {
            if (filter == FILTER_PINNED) {
                txtScanHint.setText(R.string.home_pinned_empty);
            } else if (filter == FILTER_COMPLETED) {
                txtScanHint.setText(R.string.home_recent_empty);
            } else {
                txtScanHint.setText(R.string.bookshelf_nobook);
            }
            txtScanHint.setVisibility(View.VISIBLE);
        } else {
            txtScanHint.setVisibility(View.GONE);
        }

        BookshelfActivity activity = getBookshelfActivity();
        if (activity != null) {
            activity.onLibraryFilterChanged();
        }
        ensureEinkMode();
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
        filter = newFilter;
        currentFolder = null;
        if (listBooks != null) {
            listBooks.scrollToPosition(0);
        }
        refresh();
    }

    public void showFolder(DBUtils.BookEntry folder) {
        if (folder == null) {
            showFilter(FILTER_ALL);
            return;
        }
        filter = FILTER_FOLDER;
        currentFolder = folder;
        if (listBooks != null) {
            listBooks.scrollToPosition(0);
        }
        refresh();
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

    /**
     * The original bookshelf ordering: unfinished books first, with completed books merged in
     * after the first few entries.
     */
    private List<DBUtils.BookEntry> getRecommendBook(String query, String... param) {
        String sql = TextUtils.isEmpty(query) ? "" : query + " and ";
        List<DBUtils.BookEntry> notFinishedRead =
                DBUtils.queryBooks(sql + "type=0 order by lastopen desc", param);
        List<DBUtils.BookEntry> finishedRead =
                DBUtils.queryBooks(sql + "type = 2 order by lastopen desc", param);
        List<DBUtils.BookEntry> outList = new ArrayList<>();

        for (int i = 0; i < 6; i++) {
            if (!notFinishedRead.isEmpty()) {
                outList.add(notFinishedRead.remove(0));
            }
        }
        for (int i = 0; i < 3; i++) {
            if (!notFinishedRead.isEmpty() && !finishedRead.isEmpty()) {
                if (finishedRead.get(0).getLastOpenTime()
                        >= notFinishedRead.get(0).getLastOpenTime()) {
                    outList.add(finishedRead.remove(0));
                } else {
                    outList.add(notFinishedRead.remove(0));
                }
            }
        }
        outList.addAll(notFinishedRead);
        outList.addAll(finishedRead);
        return outList;
    }
}
