package com.zyfdroid.epub.utils;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.net.Uri;
import android.text.TextPaint;
import android.text.TextUtils;
import android.util.TypedValue;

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
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

/**
 * Glide {@link ModelLoader} that renders a {@link FontPreview} into a PNG of the sample text.
 *
 * <p>The font file is read through SAF and copied into the app cache before
 * {@link Typeface#createFromFile} can load it; all reading and rasterising happens on Glide's
 * fetcher thread, never on the main thread. The colour of the text comes from the model, which
 * the picker resolves from the current theme, so the preview follows light/dark mode.
 */
public final class FontPreviewLoader implements ModelLoader<FontPreview, InputStream> {

    private static final String FONT_CACHE_DIR = "fontpreview";
    private static final int FALLBACK_WIDTH = 480;
    private static final int FALLBACK_HEIGHT = 160;
    /** Guards against an unexpectedly huge target size allocating a huge bitmap. */
    private static final int MAX_DIMENSION = 1024;
    private static final int HORIZONTAL_PADDING_DP = 8;
    /** How far the sample text may shrink to fit the card before it gets ellipsized. */
    private static final float MIN_TEXT_SCALE = 0.6f;

    private final Context context;

    public FontPreviewLoader(Context context) {
        this.context = context;
    }

    @Nullable
    @Override
    public LoadData<InputStream> buildLoadData(
            @NonNull FontPreview model, int width, int height, @NonNull Options options) {
        return new LoadData<>(model, new FontPreviewFetcher(context, model, width, height));
    }

    @Override
    public boolean handles(@NonNull FontPreview model) {
        return true;
    }

    public static final class Factory implements ModelLoaderFactory<FontPreview, InputStream> {

        private final Context context;

        public Factory(Context context) {
            this.context = context.getApplicationContext();
        }

        @NonNull
        @Override
        public ModelLoader<FontPreview, InputStream> build(
                @NonNull MultiModelLoaderFactory multiFactory) {
            return new FontPreviewLoader(context);
        }

        @Override
        public void teardown() {
            // Nothing to release.
        }
    }

    private static final class FontPreviewFetcher implements DataFetcher<InputStream> {

        private final Context context;
        private final FontPreview model;
        private final int width;
        private final int height;
        private InputStream stream;

        FontPreviewFetcher(Context context, FontPreview model, int width, int height) {
            this.context = context;
            this.model = model;
            this.width = width;
            this.height = height;
        }

        @Override
        public void loadData(
                @NonNull Priority priority, @NonNull DataCallback<? super InputStream> callback) {
            try {
                stream = new ByteArrayInputStream(render());
                callback.onDataReady(stream);
            } catch (IOException | RuntimeException e) {
                callback.onLoadFailed(e);
            }
        }

        private byte[] render() throws IOException {
            int targetWidth = width > 0 ? Math.min(width, MAX_DIMENSION) : FALLBACK_WIDTH;
            int targetHeight = height > 0 ? Math.min(height, MAX_DIMENSION) : FALLBACK_HEIGHT;
            Typeface typeface = loadTypeface();

            Bitmap bitmap = Bitmap.createBitmap(targetWidth, targetHeight, Bitmap.Config.ARGB_8888);
            try {
                Canvas canvas = new Canvas(bitmap);
                Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
                paint.setTypeface(typeface);
                paint.setColor(model.getTextColor());
                paint.setTextSize(model.getTextSizePx());
                paint.setTextAlign(Paint.Align.CENTER);

                String text = model.getSampleText();
                float padding = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP,
                        HORIZONTAL_PADDING_DP, context.getResources().getDisplayMetrics());
                float available = Math.max(1f, targetWidth - 2f * padding);
                float originalSize = model.getTextSizePx();
                float measured = paint.measureText(text);
                if (measured > available) {
                    float shrunk = Math.max(originalSize * MIN_TEXT_SCALE,
                            originalSize * available / measured);
                    paint.setTextSize(shrunk);
                    if (paint.measureText(text) > available) {
                        TextPaint textPaint = new TextPaint(paint);
                        CharSequence clipped = TextUtils.ellipsize(
                                text, textPaint, available, TextUtils.TruncateAt.END);
                        text = clipped.toString();
                    }
                }
                Paint.FontMetrics metrics = paint.getFontMetrics();
                float baseline = targetHeight / 2f
                        - (metrics.ascent + metrics.descent) / 2f;
                canvas.drawText(text, targetWidth / 2f, baseline, paint);

                ByteArrayOutputStream out = new ByteArrayOutputStream();
                if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)) {
                    throw new IOException("Cannot encode the font preview");
                }
                return out.toByteArray();
            } finally {
                bitmap.recycle();
            }
        }

        private Typeface loadTypeface() throws IOException {
            String fontUri = model.getFontUri();
            if (fontUri.isEmpty()) {
                return Typeface.DEFAULT;
            }
            File fontFile = cachedFontFile(fontUri, model.getFontLastModified());
            try {
                return Typeface.createFromFile(fontFile);
            } catch (RuntimeException e) {
                throw new IOException("Cannot load font " + fontUri, e);
            }
        }

        /**
         * Copies the SAF font document into the cache once and returns the local file.
         * {@link Typeface#createFromFile} needs a real path, which a content uri does not have.
         */
        private File cachedFontFile(String fontUri, long lastModified) throws IOException {
            File dir = new File(context.getCacheDir(), FONT_CACHE_DIR);
            if (!dir.isDirectory() && !dir.mkdirs()) {
                throw new IOException("Cannot create " + dir);
            }
            File cached = new File(dir, sha1(fontUri) + ".ttf");
            if (cached.isFile() && cached.length() > 0
                    && cached.lastModified() >= lastModified) {
                return cached;
            }

            File temp = new File(dir, cached.getName() + '.' + System.nanoTime() + ".tmp");
            try {
                try (InputStream in = BookStorage.openInputStream(context, Uri.parse(fontUri));
                     OutputStream out = new FileOutputStream(temp)) {
                    byte[] buffer = new byte[8192];
                    int read;
                    while ((read = in.read(buffer)) != -1) {
                        out.write(buffer, 0, read);
                    }
                }
                if (cached.exists() && !cached.delete()) {
                    throw new IOException("Cannot replace " + cached);
                }
                if (!temp.renameTo(cached)) {
                    throw new IOException("Cannot cache font at " + cached);
                }
            } finally {
                if (temp.exists()) {
                    temp.delete();
                }
            }
            return cached;
        }

        private static String sha1(String value) {
            try {
                MessageDigest digest = MessageDigest.getInstance("SHA-1");
                byte[] bytes = digest.digest(value.getBytes(StandardCharsets.UTF_8));
                StringBuilder builder = new StringBuilder(bytes.length * 2);
                for (byte b : bytes) {
                    builder.append(Character.forDigit((b >> 4) & 0xF, 16));
                    builder.append(Character.forDigit(b & 0xF, 16));
                }
                return builder.toString();
            } catch (NoSuchAlgorithmException e) {
                // SHA-1 exists on every Android device; fall back to a stable filename anyway.
                return Integer.toHexString(value.hashCode());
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
            // A single render cannot be interrupted meaningfully.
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
