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
 * Vertical list of books used by the home search results.
 */
public class BookListAdapter extends RecyclerView.Adapter<BookListAdapter.Holder> {

    private final Context context;
    private final BookGridAdapter.Listener listener;
    private final List<DBUtils.BookEntry> books = new ArrayList<>();

    public BookListAdapter(Context context, BookGridAdapter.Listener listener) {
        this.context = context;
        this.listener = listener;
    }

    public void setBooks(List<DBUtils.BookEntry> newBooks) {
        books.clear();
        if (newBooks != null) {
            books.addAll(newBooks);
        }
        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(context).inflate(R.layout.item_book_list, parent, false);
        return new Holder(view);
    }

    @Override
    public void onBindViewHolder(@NonNull Holder holder, int position) {
        final DBUtils.BookEntry book = books.get(position);
        holder.title.setText(book.getDisplayName());
        holder.status.setText(book.getType() == DBUtils.BookEntry.TYPE_BOOK_COMPLETE
                ? R.string.status_completed : R.string.status_reading);

        Glide.with(holder.cover)
                .load(BookCover.from(book))
                .diskCacheStrategy(DiskCacheStrategy.NONE)
                .dontAnimate()
                .into(holder.cover);

        holder.itemView.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                listener.onBookClick(book);
            }
        });
        holder.itemView.setOnLongClickListener(new View.OnLongClickListener() {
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
        final ImageView cover;
        final TextView title;
        final TextView status;

        Holder(@NonNull View itemView) {
            super(itemView);
            cover = itemView.findViewById(R.id.imgCover);
            title = itemView.findViewById(R.id.txtTitle);
            status = itemView.findViewById(R.id.txtStatus);
        }
    }
}
