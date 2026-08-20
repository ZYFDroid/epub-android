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

    File prepareReadableSource(File source, File cacheRoot, String bookId) throws Exception;

    default String getPreparationMessage(Context context) {
        return null;
    }
}
