package com.zyfdroid.epub.adapters;

import android.content.Context;
import android.content.res.Resources;
import android.graphics.Color;
import android.util.TypedValue;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.bumptech.glide.Glide;
import com.bumptech.glide.load.engine.DiskCacheStrategy;
import com.google.android.material.card.MaterialCardView;
import com.google.android.material.color.MaterialColors;
import com.zyfdroid.epub.R;
import com.zyfdroid.epub.utils.FontPreview;

import java.util.ArrayList;
import java.util.List;

/**
 * Cards of the font picker: the font name on top and a sample rendered with that font below.
 *
 * <p>The sample image is produced by {@link FontPreview}'s Glide loader. Its colour and the
 * selected card border are resolved from the current theme, so both follow light/dark mode and
 * the e-ink theme.
 */
public class FontSelectAdapter extends RecyclerView.Adapter<FontSelectAdapter.Holder> {

    private static final float PREVIEW_TEXT_SIZE_SP = 20f;
    private static final float SELECTED_STROKE_DP = 2f;
    private static final float NORMAL_STROKE_DP = 1f;

    public interface Listener {
        void onFontSelected(@NonNull FontItem item);
    }

    /** One entry of the font picker. An empty uri means the system default font. */
    public static final class FontItem {
        private final String name;
        private final String uri;
        private final long lastModified;

        public FontItem(@NonNull String name, @NonNull String uri, long lastModified) {
            this.name = name;
            this.uri = uri;
            this.lastModified = lastModified;
        }

        @NonNull
        public String getName() {
            return name;
        }

        @NonNull
        public String getUri() {
            return uri;
        }

        public long getLastModified() {
            return lastModified;
        }
    }

    private final Context context;
    private final List<FontItem> items;
    private final Listener listener;
    private final String selectedUri;
    private final String sampleText;
    private final int textColor;
    private final int selectedStrokeColor;
    private final int normalStrokeColor;
    private final float previewTextSizePx;
    private final int selectedStrokeWidthPx;
    private final int normalStrokeWidthPx;

    public FontSelectAdapter(@NonNull Context context, @NonNull List<FontItem> items,
                             @NonNull String selectedUri, @NonNull Listener listener) {
        this.context = context;
        this.items = new ArrayList<>(items);
        this.selectedUri = selectedUri;
        this.listener = listener;
        this.sampleText = context.getString(R.string.font_preview_sample);
        this.textColor = MaterialColors.getColor(context,
                com.google.android.material.R.attr.colorOnSurface, Color.BLACK);
        this.selectedStrokeColor = MaterialColors.getColor(context,
                com.google.android.material.R.attr.colorPrimary, Color.BLACK);
        this.normalStrokeColor = MaterialColors.getColor(context,
                com.google.android.material.R.attr.colorOutlineVariant, Color.GRAY);
        Resources resources = context.getResources();
        this.previewTextSizePx = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP,
                PREVIEW_TEXT_SIZE_SP, resources.getDisplayMetrics());
        this.selectedStrokeWidthPx = Math.max(1, Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, SELECTED_STROKE_DP, resources.getDisplayMetrics())));
        this.normalStrokeWidthPx = Math.max(1, Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, NORMAL_STROKE_DP, resources.getDisplayMetrics())));
    }

    @NonNull
    @Override
    public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(context)
                .inflate(R.layout.item_font_preview, parent, false);
        return new Holder(view);
    }

    @Override
    public void onBindViewHolder(@NonNull Holder holder, int position) {
        final FontItem item = items.get(position);
        boolean selected = item.getUri().equals(selectedUri);
        holder.name.setText(item.getName());
        holder.card.setStrokeColor(selected ? selectedStrokeColor : normalStrokeColor);
        holder.card.setStrokeWidth(selected ? selectedStrokeWidthPx : normalStrokeWidthPx);
        holder.card.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                listener.onFontSelected(item);
            }
        });

        // The renderer bakes the target size into the PNG, so only Glide's in-memory cache (which
        // is keyed by width/height) is used; the preview is cheap to render again.
        Glide.with(holder.preview)
                .load(FontPreview.create(item.getUri(), item.getLastModified(), sampleText,
                        textColor, previewTextSizePx))
                .diskCacheStrategy(DiskCacheStrategy.NONE)
                .dontAnimate()
                .into(holder.preview);
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    static final class Holder extends RecyclerView.ViewHolder {
        final MaterialCardView card;
        final TextView name;
        final ImageView preview;

        Holder(@NonNull View itemView) {
            super(itemView);
            card = (MaterialCardView) itemView;
            name = itemView.findViewById(R.id.txtFontName);
            preview = itemView.findViewById(R.id.imgFontPreview);
        }
    }
}
