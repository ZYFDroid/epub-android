package com.zyfdroid.epub.utils;

import android.content.Context;

import com.zy.myapplication.utils.FileUtils;

import java.io.File;

/**
 * Selects a format handler, reuses/creates the readable source and extracts it
 * for the existing EPUB.js reader. Cache locations and book identifiers remain
 * unchanged for upgrade compatibility.
 */
public final class BookPreparationService {
    public interface Callback {
        void onProgress(String message);

        void onSuccess(File bookRoot);

        void onError(Throwable error);
    }

    private final Context context;

    public BookPreparationService(Context context) {
        this.context = context.getApplicationContext();
    }

    public boolean isReadableCacheCurrent(DBUtils.BookEntry book) {
        File source = new File(book.getPath());
        BookFormatHandler handler = BookFormatRegistry.forFile(source);
        return handler != null && handler.isReadableSourceCurrent(
                source, new File(EpubUtils.cacheBookPath), book.getUUID());
    }

    public void prepare(final DBUtils.BookEntry book, final File destination, final Callback callback) {
        BackgroundExecutor.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    File source = new File(book.getPath());
                    BookFormatHandler handler = BookFormatRegistry.forFile(source);
                    if (handler == null) {
                        throw new IllegalArgumentException("Unsupported book format: " + source);
                    }
                    File extractedFlag = new File(destination, EpubUtils.FLAG_EXTRACTED);
                    if (extractedFlag.exists() && !isReadableCacheCurrent(book)) {
                        FileUtils.deleteDir(destination.getAbsolutePath());
                    }
                    String message = handler.getPreparationMessage(context);
                    if (message != null && !isReadableCacheCurrent(book)) {
                        postProgress(callback, message);
                    }
                    File readableSource = handler.prepareReadableSource(
                            source, new File(EpubUtils.cacheBookPath), book.getUUID());
                    boolean extracted = EpubUtils.extractBook(context,
                            readableSource.getAbsolutePath(), destination.getAbsolutePath(),
                            new EpubUtils.ExtractProgressListener() {
                                @Override
                                public void onProgress(int current, int maximum, String message) {
                                    postProgress(callback, message);
                                }
                            });
                    if (!extracted) {
                        throw new BookPreparationException("Cannot extract book", null);
                    }
                    BackgroundExecutor.postToMain(new Runnable() {
                        @Override
                        public void run() {
                            callback.onSuccess(destination);
                        }
                    });
                } catch (final Throwable error) {
                    BackgroundExecutor.postToMain(new Runnable() {
                        @Override
                        public void run() {
                            callback.onError(error);
                        }
                    });
                }
            }
        });
    }

    private static void postProgress(final Callback callback, final String message) {
        BackgroundExecutor.postToMain(new Runnable() {
            @Override
            public void run() {
                callback.onProgress(message);
            }
        });
    }
}
