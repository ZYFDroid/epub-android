package com.zyfdroid.epub.utils;

import android.graphics.Bitmap;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.bumptech.glide.Priority;
import com.bumptech.glide.load.DataSource;
import com.bumptech.glide.load.Options;
import com.bumptech.glide.load.data.DataFetcher;
import com.bumptech.glide.load.model.ModelLoader;
import com.bumptech.glide.load.model.ModelLoaderFactory;
import com.bumptech.glide.load.model.MultiModelLoaderFactory;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;

/**
 * Glide {@link ModelLoader} that turns a {@link BookCover} into the raw bytes Glide decodes.
 *
 * <p>Reading the cached jpeg and drawing a fallback cover both happen on Glide's fetcher thread,
 * never on the main thread. When the cached file is missing or empty (for instance after the
 * cover cache was cleared) a title cover is rendered in memory instead of failing the load.
 */
public final class BookCoverLoader implements ModelLoader<BookCover, InputStream> {

    private static final int FALLBACK_COVER_QUALITY = 90;

    @Nullable
    @Override
    public LoadData<InputStream> buildLoadData(
            @NonNull BookCover model, int width, int height, @NonNull Options options) {
        return new LoadData<>(model, new BookCoverFetcher(model));
    }

    @Override
    public boolean handles(@NonNull BookCover model) {
        return true;
    }

    public static final class Factory implements ModelLoaderFactory<BookCover, InputStream> {

        @NonNull
        @Override
        public ModelLoader<BookCover, InputStream> build(@NonNull MultiModelLoaderFactory multiFactory) {
            return new BookCoverLoader();
        }

        @Override
        public void teardown() {
            // Nothing to release.
        }
    }

    private static final class BookCoverFetcher implements DataFetcher<InputStream> {

        private final BookCover model;
        private InputStream stream;

        BookCoverFetcher(BookCover model) {
            this.model = model;
        }

        @Override
        public void loadData(
                @NonNull Priority priority, @NonNull DataCallback<? super InputStream> callback) {
            try {
                File coverFile = model.getCoverFile();
                if (coverFile.isFile() && coverFile.length() > 0) {
                    stream = new FileInputStream(coverFile);
                } else {
                    stream = new ByteArrayInputStream(renderFallbackCover(model.getTitle()));
                }
                callback.onDataReady(stream);
            } catch (IOException | RuntimeException e) {
                callback.onLoadFailed(e);
            }
        }

        private static byte[] renderFallbackCover(String title) throws IOException {
            Bitmap bitmap = EpubUtils.makeCoverImage(title);
            try {
                ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                if (!bitmap.compress(Bitmap.CompressFormat.JPEG, FALLBACK_COVER_QUALITY, bytes)) {
                    throw new IOException("Cannot encode fallback cover of " + title);
                }
                return bytes.toByteArray();
            } finally {
                bitmap.recycle();
            }
        }

        @Override
        public void cleanup() {
            if (stream != null) {
                try {
                    stream.close();
                } catch (IOException ignored) {
                    // Nothing useful to do on cleanup.
                }
                stream = null;
            }
        }

        @Override
        public void cancel() {
            // The fetch is a single short read, nothing to cancel.
        }

        @NonNull
        @Override
        public Class<InputStream> getDataClass() {
            return InputStream.class;
        }

        @NonNull
        @Override
        public DataSource getDataSource() {
            return DataSource.LOCAL;
        }
    }
}
