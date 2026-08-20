package com.zyfdroid.epub.utils;

/** Metadata shared by all supported book formats. */
public final class BookMetadata {
    public final String title;
    public final String author;
    public final String coverPath;
    public final boolean temporaryCover;

    public BookMetadata(String title, String author, String coverPath) {
        this(title, author, coverPath, false);
    }

    public BookMetadata(String title, String author, String coverPath, boolean temporaryCover) {
        this.title = title == null ? "" : title;
        this.author = author == null ? "" : author;
        this.coverPath = coverPath;
        this.temporaryCover = temporaryCover;
    }
}
