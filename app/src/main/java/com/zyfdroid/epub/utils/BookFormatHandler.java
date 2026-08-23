package com.zyfdroid.epub.utils;

import android.content.Context;

import java.io.File;

/** Handles metadata and reader-source preparation for one book format. */
public interface BookFormatHandler {
    boolean supports(File source);

    BookMetadata readMetadata(File source) throws Exception;

    default boolean isReadableSourceCurrent(File source, File cacheRoot, String bookId) {
        return true;
    }

    /** True when reading requires building an intermediate EPUB from the source. */
    default boolean requiresConversion() {
        return false;
    }

    /** Drops the cached readable source so the next preparation rebuilds it. */
    default void invalidateReadableSource(File source, File cacheRoot, String bookId) {
    }

    File prepareReadableSource(File source, File cacheRoot, String bookId) throws Exception;

    default String getPreparationMessage(Context context) {
        return null;
    }
}
