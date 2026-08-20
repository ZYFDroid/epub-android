package com.zyfdroid.epub.utils;

import com.zy.myapplication.epub.BookModel;
import com.zy.myapplication.epub.ReadEpubHeadInfo;

import java.io.File;

/** Handler for native EPUB files. */
public final class EpubFormatHandler implements BookFormatHandler {
    @Override
    public boolean supports(File source) {
        return source != null && source.getName().toLowerCase().endsWith(".epub");
    }

    @Override
    public BookMetadata readMetadata(File source) {
        BookModel model = ReadEpubHeadInfo.getePubBook(source.getAbsolutePath());
        if (model == null) {
            return new BookMetadata(source.getName(), "", null);
        }
        return new BookMetadata(model.getName(), model.getAuthor(), model.getCover());
    }

    @Override
    public File prepareReadableSource(File source, File cacheRoot, String bookId) {
        return source;
    }
}
