package com.zyfdroid.epub.adapters;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.zyfdroid.epub.R;
import com.zyfdroid.epub.utils.DBUtils;

import java.util.ArrayList;
import java.util.List;

/**
 * Horizontal pages of pinned books.  Each page holds three cards; the page indicator above the
 * list is therefore a page indicator rather than one dot per book.
 */
public class PinnedPagerAdapter extends RecyclerView.Adapter<PinnedPagerAdapter.Holder> {

    public static final int PAGE_SIZE = 3;

    private final Context context;
    private final BookGridAdapter.Listener listener;
    private final List<List<DBUtils.BookEntry>> pages = new ArrayList<>();
    private final int itemMargin;
    private int pageWidth;

    public PinnedPagerAdapter(Context context, BookGridAdapter.Listener listener) {
        this.context = context;
        this.listener = listener;
        itemMargin = Math.round(6f * context.getResources().getDisplayMetrics().density);
    }

    public void setBooks(List<DBUtils.BookEntry> books) {
        pages.clear();
        if (books != null) {
            for (int i = 0; i < books.size(); i += PAGE_SIZE) {
                List<DBUtils.BookEntry> page = new ArrayList<>();
                for (int j = 0; j < PAGE_SIZE && i + j < books.size(); j++) {
                    DBUtils.BookEntry book = books.get(i + j);
                    if (book != null) {
                        page.add(book);
                    }
                }
                if (!page.isEmpty()) {
                    pages.add(page);
                }
            }
        }
        notifyDataSetChanged();
    }

    public void setPageWidth(int pageWidth) {
        if (this.pageWidth != pageWidth) {
            this.pageWidth = pageWidth;
            notifyDataSetChanged();
        }
    }

    public int getPageCount() {
        return pages.size();
    }

    @NonNull
    @Override
    public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(context).inflate(R.layout.item_pinned_page, parent, false);
        return new Holder(view);
    }

    @Override
    public void onBindViewHolder(@NonNull Holder holder, int position) {
        LinearLayout page = (LinearLayout) holder.itemView;
        ViewGroup.LayoutParams params = page.getLayoutParams();
        if (pageWidth > 0 && params != null && params.width != pageWidth) {
            params.width = pageWidth;
            page.setLayoutParams(params);
        }
        page.removeAllViews();
        List<DBUtils.BookEntry> pageBooks = pages.get(position);
        for (int i = 0; i < PAGE_SIZE; i++) {
            View card = LayoutInflater.from(context)
                    .inflate(R.layout.item_book_grid, page, false);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            lp.setMargins(itemMargin, itemMargin, itemMargin, itemMargin);
            page.addView(card, lp);
            if (i < pageBooks.size()) {
                card.setVisibility(View.VISIBLE);
                BookGridAdapter.bindBookCard(card, pageBooks.get(i),
                        R.string.home_pinned, listener);
            } else {
                // An invisible card keeps the page height stable when the last page is short.
                card.setVisibility(View.INVISIBLE);
                card.setOnClickListener(null);
                card.setOnLongClickListener(null);
            }
        }
    }

    @Override
    public int getItemCount() {
        return pages.size();
    }

    static class Holder extends RecyclerView.ViewHolder {
        Holder(@NonNull View itemView) {
            super(itemView);
        }
    }
}
