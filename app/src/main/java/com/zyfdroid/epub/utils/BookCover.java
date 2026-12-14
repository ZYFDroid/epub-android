package com.zyfdroid.epub.utils;

import androidx.annotation.NonNull;

import com.bumptech.glide.load.Key;

import java.io.File;
import java.security.MessageDigest;

/**
 * Glide model that identifies the cover image of one book in the local library.
 *
 * <p>Covers are extracted by {@link BookScanner} and stored as plain jpeg files inside
 * {@link EpubUtils#cacheImagePath}. The model therefore only carries what is needed to locate the
 * file, to draw a fallback cover when the file is missing, and to version Glide's cache entries so
 * that a rescan never serves a stale cover.
 */
public final class BookCover implements Key {

    private final String uuid;
    private final String title;
    private final long coverLastModified;
    private final long coverLength;

    private BookCover(String uuid, String title, long coverLastModified, long coverLength) {
        this.uuid = uuid;
        this.title = title;
        this.coverLastModified = coverLastModified;
        this.coverLength = coverLength;
    }

    /**
     * Snapshots the cover of the given book. The entry itself is deliberately not retained: it is
     * mutated by the library code (e.g. when marking a book as read) and must not affect the cache
     * key of an already loaded cover.
     */
    @NonNull
    public static BookCover from(@NonNull DBUtils.BookEntry entry) {
        File coverFile = EpubUtils.getBookCoverFile(entry);
        boolean available = coverFile.isFile();
        String title = entry.getDisplayName();
        return new BookCover(
                entry.getUUID(),
                title == null ? "" : title,
                available ? coverFile.lastModified() : 0L,
                available ? coverFile.length() : 0L);
    }

    /** The jpeg file the cover should be read from. It may not exist yet. */
    @NonNull
    public File getCoverFile() {
        return EpubUtils.getBookCoverFile(uuid);
    }

    /** The book title, used to render a fallback cover when the jpeg file is not available. */
    @NonNull
    public String getTitle() {
        return title;
    }

    @Override
    public void updateDiskCacheKey(@NonNull MessageDigest messageDigest) {
        String signature = uuid + '|' + title + '|' + coverLastModified + '|' + coverLength;
        messageDigest.update(signature.getBytes(Key.CHARSET));
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof BookCover)) {
            return false;
        }
        BookCover other = (BookCover) o;
        return coverLastModified == other.coverLastModified
                && coverLength == other.coverLength
                && uuid.equals(other.uuid)
                && title.equals(other.title);
    }

    @Override
    public int hashCode() {
        int result = uuid.hashCode();
        result = 31 * result + title.hashCode();
        result = 31 * result + (int) (coverLastModified ^ (coverLastModified >>> 32));
        result = 31 * result + (int) (coverLength ^ (coverLength >>> 32));
        return result;
    }

    @NonNull
    @Override
    public String toString() {
        return "BookCover{uuid='" + uuid + "', lastModified=" + coverLastModified
                + ", length=" + coverLength + '}';
    }
}
