package com.zyfdroid.epub.adapters;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.bumptech.glide.Glide;
import com.bumptech.glide.load.engine.DiskCacheStrategy;
import com.zyfdroid.epub.R;
import com.zyfdroid.epub.utils.BookCover;
import com.zyfdroid.epub.utils.DBUtils;

import java.util.ArrayList;
import java.util.List;

/**
 * Cover grid used by the home sections and the library page.
 */
public class BookGridAdapter extends RecyclerView.Adapter<BookGridAdapter.Holder> {

    public interface Listener {
        void onBookClick(DBUtils.BookEntry book);

        void onBookLongClick(DBUtils.BookEntry book, View anchor);
    }

    private final Context context;
    private final Listener listener;
    private final List<DBUtils.BookEntry> books = new ArrayList<>();
    private int forcedBadgeRes;
    private int itemLayoutRes = R.layout.item_book_grid;
    private int itemHeight;

    /**
     * @param forcedBadgeRes string shown on every item (used by the pinned section), or 0 to
     *                       show "finished" only for completed books
     */
    public BookGridAdapter(Context context, int forcedBadgeRes, Listener listener) {
        this.context = context;
        this.forcedBadgeRes = forcedBadgeRes;
        this.listener = listener;
    }

    /** 0 means that only completed books show a badge. */
    public void setForcedBadgeRes(int forcedBadgeRes) {
        if (this.forcedBadgeRes != forcedBadgeRes) {
            this.forcedBadgeRes = forcedBadgeRes;
            notifyDataSetChanged();
        }
    }

    public void setItemLayoutRes(int itemLayoutRes) {
        if (this.itemLayoutRes != itemLayoutRes) {
            this.itemLayoutRes = itemLayoutRes;
            notifyDataSetChanged();
        }
    }

    /** Fixed item height in pixels; 0 keeps the layout's own height. */
    public void setItemHeight(int itemHeight) {
        if (this.itemHeight != itemHeight) {
            this.itemHeight = itemHeight;
            notifyDataSetChanged();
        }
    }

    public void setBooks(List<DBUtils.BookEntry> newBooks) {
        books.clear();
        if (newBooks != null) {
            for (DBUtils.BookEntry book : newBooks) {
                if (book != null) {
                    books.add(book);
                }
            }
        }
        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(context).inflate(itemLayoutRes, parent, false);
        return new Holder(view);
    }

    @Override
    public void onBindViewHolder(@NonNull Holder holder, int position) {
        if (itemHeight > 0) {
            ViewGroup.LayoutParams params = holder.itemView.getLayoutParams();
            if (params != null && params.height != itemHeight) {
                params.height = itemHeight;
                holder.itemView.setLayoutParams(params);
            }
        }
        bindBookCard(holder.itemView, books.get(position), forcedBadgeRes, listener);
    }

    /** Shared binding for a single {@link R.layout#item_book_grid} view. */
    public static void bindBookCard(View itemView, final DBUtils.BookEntry book,
                                    int forcedBadgeRes, final Listener listener) {
        ImageView cover = itemView.findViewById(R.id.imgCover);
        TextView title = itemView.findViewById(R.id.txtTitle);
        TextView badge = itemView.findViewById(R.id.badge);
        title.setText(book.getDisplayName());

        Glide.with(cover)
                .load(BookCover.from(book))
                // Covers already live as jpeg files in the app cache, so Glide must not copy
                // them into a second disk cache of its own.
                .diskCacheStrategy(DiskCacheStrategy.NONE)
                // Matching Picasso's noFade(): cross fades look bad on e-ink screens.
                .dontAnimate()
                .into(cover);

        int badgeRes = forcedBadgeRes;
        if (badgeRes == 0 && book.getType() == DBUtils.BookEntry.TYPE_BOOK_COMPLETE) {
            badgeRes = R.string.badge_completed;
        }
        if (badgeRes != 0) {
            badge.setText(badgeRes);
            badge.setVisibility(View.VISIBLE);
        } else {
            badge.setVisibility(View.GONE);
        }

        itemView.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                listener.onBookClick(book);
            }
        });
        itemView.setOnLongClickListener(new View.OnLongClickListener() {
            @Override
            public boolean onLongClick(View v) {
                listener.onBookLongClick(book, v);
                return true;
            }
        });
    }

    @Override
    public int getItemCount() {
        return books.size();
    }

    static class Holder extends RecyclerView.ViewHolder {
        Holder(@NonNull View itemView) {
            super(itemView);
        }
    }
}
