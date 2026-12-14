package com.zyfdroid.epub;

import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.PagerSnapHelper;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.floatingactionbutton.FloatingActionButton;
import com.google.android.material.textfield.TextInputEditText;
import com.zyfdroid.epub.adapters.BookGridAdapter;
import com.zyfdroid.epub.adapters.BookListAdapter;
import com.zyfdroid.epub.adapters.PinnedPagerAdapter;
import com.zyfdroid.epub.utils.DBUtils;
import com.zyfdroid.epub.utils.SpUtils;
import com.zyfdroid.epub.views.DotIndicatorView;
import com.zyfdroid.epub.views.EinkRecyclerView;

import java.util.ArrayList;
import java.util.List;

/**
 * First page: pinned books, the three most recent reads, the three most recently finished
 * books, a title search and a one-tap "continue reading" button.
 */
public class HomeFragment extends Fragment {

    private TextInputEditText searchEdit;
    private ScrollView homeScroll;
    private LinearLayout searchPane;
    private RecyclerView rvPinned;
    private RecyclerView rvRecentReading;
    private RecyclerView rvRecentCompleted;
    private TextView txtPinnedEmpty;
    private TextView txtRecentReadingEmpty;
    private TextView txtRecentCompletedEmpty;
    private DotIndicatorView dotPinned;
    private View btnMoreRecentReading;
    private View btnMoreRecentCompleted;
    private EinkRecyclerView rvSearchResults;
    private TextView txtSearchEmpty;
    private FloatingActionButton fabContinue;

    private PinnedPagerAdapter pinnedAdapter;
    private BookGridAdapter recentReadingAdapter;
    private BookGridAdapter recentCompletedAdapter;
    private BookListAdapter searchAdapter;

    private boolean einkMode;
    private DBUtils.BookEntry latestRead;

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
        return inflater.inflate(R.layout.fragment_home, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        einkMode = SpUtils.getInstance(requireContext()).getEinkMode();

        searchEdit = view.findViewById(R.id.txtSearch);
        homeScroll = view.findViewById(R.id.homeScroll);
        searchPane = view.findViewById(R.id.searchPane);
        rvPinned = view.findViewById(R.id.rvPinned);
        rvRecentReading = view.findViewById(R.id.rvRecentReading);
        rvRecentCompleted = view.findViewById(R.id.rvRecentCompleted);
        txtPinnedEmpty = view.findViewById(R.id.txtPinnedEmpty);
        txtRecentReadingEmpty = view.findViewById(R.id.txtRecentReadingEmpty);
        txtRecentCompletedEmpty = view.findViewById(R.id.txtRecentCompletedEmpty);
        dotPinned = view.findViewById(R.id.dotPinned);
        btnMoreRecentReading = view.findViewById(R.id.btnMoreRecentReading);
        btnMoreRecentCompleted = view.findViewById(R.id.btnMoreRecentCompleted);
        rvSearchResults = view.findViewById(R.id.rvSearchResults);
        txtSearchEmpty = view.findViewById(R.id.txtSearchEmpty);
        fabContinue = view.findViewById(R.id.fabContinue);

        recentReadingAdapter = new BookGridAdapter(requireContext(), 0, bookListener);
        recentCompletedAdapter = new BookGridAdapter(requireContext(), 0, bookListener);
        searchAdapter = new BookListAdapter(requireContext(), bookListener);

        setupPinnedPager();
        setupGrid(rvRecentReading, recentReadingAdapter);
        setupGrid(rvRecentCompleted, recentCompletedAdapter);

        rvSearchResults.setLayoutManager(new LinearLayoutManager(requireContext()));
        rvSearchResults.setAdapter(searchAdapter);
        rvSearchResults.setItemAnimator(null);
        if (einkMode) {
            rvSearchResults.setOverScrollMode(View.OVER_SCROLL_NEVER);
            fabContinue.setCompatElevation(0f);
        }

        searchEdit.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                performSearch(s == null ? "" : s.toString());
            }
        });

        fabContinue.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (latestRead != null) {
                    BookshelfActivity activity = getBookshelfActivity();
                    if (activity != null) {
                        activity.onBookClick(latestRead);
                    }
                }
            }
        });

        btnMoreRecentReading.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                BookshelfActivity activity = getBookshelfActivity();
                if (activity != null) {
                    activity.openLibraryFilter(LibraryFragment.FILTER_ALL);
                }
            }
        });
        btnMoreRecentCompleted.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                BookshelfActivity activity = getBookshelfActivity();
                if (activity != null) {
                    activity.openLibraryFilter(LibraryFragment.FILTER_COMPLETED);
                }
            }
        });

        refresh();
    }

    private void setupGrid(RecyclerView recycler, RecyclerView.Adapter<?> adapter) {
        int columns = Math.max(2, getResources().getInteger(R.integer.bookshelfCol));
        recycler.setLayoutManager(new GridLayoutManager(requireContext(), columns));
        recycler.setAdapter(adapter);
        recycler.setItemAnimator(null);
        recycler.setNestedScrollingEnabled(false);
        recycler.setOverScrollMode(View.OVER_SCROLL_NEVER);
    }

    private void setupPinnedPager() {
        rvPinned.setLayoutManager(new LinearLayoutManager(
                requireContext(), LinearLayoutManager.HORIZONTAL, false));
        pinnedAdapter = new PinnedPagerAdapter(requireContext(), bookListener);
        rvPinned.setAdapter(pinnedAdapter);
        rvPinned.setItemAnimator(null);
        rvPinned.setNestedScrollingEnabled(false);
        rvPinned.setOverScrollMode(View.OVER_SCROLL_NEVER);
        new PagerSnapHelper().attachToRecyclerView(rvPinned);
        rvPinned.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override
            public void onScrollStateChanged(@NonNull RecyclerView recyclerView, int newState) {
                if (newState == RecyclerView.SCROLL_STATE_IDLE) {
                    updatePinnedDots();
                }
            }
        });
        rvPinned.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
            @Override
            public void onLayoutChange(View v, int left, int top, int right, int bottom,
                                       int oldLeft, int oldTop, int oldRight, int oldBottom) {
                updatePinnedPageWidth();
            }
        });
        rvPinned.post(new Runnable() {
            @Override
            public void run() {
                updatePinnedPageWidth();
                updatePinnedDots();
            }
        });
    }

    private void updatePinnedPageWidth() {
        if (pinnedAdapter == null || rvPinned.getWidth() <= 0) {
            return;
        }
        final int width = rvPinned.getWidth();
        rvPinned.post(new Runnable() {
            @Override
            public void run() {
                pinnedAdapter.setPageWidth(width);
            }
        });
    }

    private void updatePinnedDots() {
        if (pinnedAdapter == null || dotPinned == null) {
            return;
        }
        int page = 0;
        if (rvPinned.getLayoutManager() instanceof LinearLayoutManager) {
            LinearLayoutManager layoutManager = (LinearLayoutManager) rvPinned.getLayoutManager();
            int position = layoutManager.findFirstCompletelyVisibleItemPosition();
            if (position == RecyclerView.NO_POSITION) {
                position = layoutManager.findFirstVisibleItemPosition();
            }
            if (position != RecyclerView.NO_POSITION) {
                page = position;
            }
        }
        dotPinned.setDots(pinnedAdapter.getPageCount(), page);
    }

    /** Reloads all sections from the database and the pinned-slot preference. */
    public void refresh() {
        if (getView() == null || getContext() == null) {
            return;
        }

        List<DBUtils.BookEntry> pinned = new ArrayList<>();
        for (DBUtils.BookEntry entry : SpUtils.getInstance(requireContext()).getDesktopBooks()) {
            if (entry != null) {
                pinned.add(entry);
            }
        }
        List<DBUtils.BookEntry> recentReading =
                DBUtils.queryBooks("type=0 order by lastopen desc limit 3");
        List<DBUtils.BookEntry> recentCompleted =
                DBUtils.queryBooks("type=2 order by lastopen desc limit 3");

        pinnedAdapter.setBooks(pinned);
        rvPinned.setVisibility(pinned.isEmpty() ? View.GONE : View.VISIBLE);
        recentReadingAdapter.setBooks(recentReading);
        recentCompletedAdapter.setBooks(recentCompleted);
        txtPinnedEmpty.setVisibility(pinned.isEmpty() ? View.VISIBLE : View.GONE);
        txtRecentReadingEmpty.setVisibility(recentReading.isEmpty() ? View.VISIBLE : View.GONE);
        txtRecentCompletedEmpty.setVisibility(recentCompleted.isEmpty() ? View.VISIBLE : View.GONE);

        List<DBUtils.BookEntry> latestBooks =
                DBUtils.queryBooks("(type=0 or type=2) order by lastopen desc limit 1");
        latestRead = latestBooks.isEmpty() ? null : latestBooks.get(0);
        if (latestRead == null) {
            fabContinue.setVisibility(View.GONE);
        } else {
            fabContinue.setVisibility(View.VISIBLE);
            fabContinue.setEnabled(true);
        }

        rvPinned.scrollToPosition(0);
        dotPinned.setDots(pinnedAdapter.getPageCount(), 0);
        rvPinned.post(new Runnable() {
            @Override
            public void run() {
                updatePinnedPageWidth();
                updatePinnedDots();
            }
        });

        Editable text = searchEdit.getText();
        if (text != null && text.toString().trim().length() > 0) {
            performSearch(text.toString());
        }
    }

    private void performSearch(String query) {
        if (searchPane == null || homeScroll == null) {
            return;
        }
        String trimmed = query.trim();
        if (trimmed.length() == 0) {
            homeScroll.setVisibility(View.VISIBLE);
            searchPane.setVisibility(View.GONE);
            searchAdapter.setBooks(new ArrayList<DBUtils.BookEntry>());
            txtSearchEmpty.setVisibility(View.GONE);
            return;
        }

        homeScroll.setVisibility(View.GONE);
        searchPane.setVisibility(View.VISIBLE);
        List<DBUtils.BookEntry> results = DBUtils.queryBooks(
                "(type=0 or type=2) and display_name like ? order by lastopen desc",
                "%" + trimmed + "%");
        searchAdapter.setBooks(results);
        boolean empty = results.isEmpty();
        txtSearchEmpty.setVisibility(empty ? View.VISIBLE : View.GONE);
        rvSearchResults.setVisibility(empty ? View.GONE : View.VISIBLE);
        if (!empty) {
            ensureSearchEinkMode();
        }
    }

    private void ensureSearchEinkMode() {
        if (!einkMode) {
            return;
        }
        rvSearchResults.post(new Runnable() {
            @Override
            public void run() {
                if (!isAdded() || rvSearchResults.getVisibility() != View.VISIBLE) {
                    return;
                }
                if (rvSearchResults.getHeight() <= 0) {
                    rvSearchResults.postDelayed(this, 100);
                    return;
                }
                rvSearchResults.startEinkMode(LinearLayout.VERTICAL,
                        Math.max(1, (int) (rvSearchResults.getHeight() * 0.9f)));
            }
        });
    }

    /** The e-ink list that volume keys should page while the home search is showing. */
    @Nullable
    public EinkRecyclerView getEinkList() {
        if (searchPane != null && searchPane.getVisibility() == View.VISIBLE
                && rvSearchResults.getVisibility() == View.VISIBLE) {
            return rvSearchResults;
        }
        return null;
    }
}
