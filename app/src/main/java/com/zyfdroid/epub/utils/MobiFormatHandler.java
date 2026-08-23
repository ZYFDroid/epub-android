package com.zyfdroid.epub.utils;

import android.content.Context;

import com.zyfdroid.epub.R;

import java.io.File;

/** Handler for AZW3, MOBI and AZW files. */
public final class MobiFormatHandler implements BookFormatHandler {
    @Override
    public boolean supports(File source) {
        return source != null && Azw3Converter.isMobiLike(source.getAbsolutePath());
    }

    @Override
    public BookMetadata readMetadata(File source) {
        File cover = new File(EpubUtils.cacheImagePath,
                "tmp_cover_" + Math.abs(source.getName().hashCode()) + ".img");
        if (cover.exists()) {
            cover.delete();
        }
        try {
            Azw3Converter.BookInfo info = Azw3Converter.readBookInfo(source.getAbsolutePath(), cover.getAbsolutePath());
            String title = TextUtils.isEmpty(info.title) ? source.getName() : info.title;
            String coverPath = TextUtils.isEmpty(info.cover) ? cover.getAbsolutePath() : info.cover;
            boolean temporaryCover = TextUtils.isEmpty(info.cover)
                    || cover.getAbsolutePath().equals(info.cover);
            return new BookMetadata(title, info.author, coverPath, temporaryCover);
        } catch (RuntimeException error) {
            if (cover.exists()) {
                cover.delete();
            }
            throw error;
        }
    }

    @Override
    public boolean isReadableSourceCurrent(File source, File cacheRoot, String bookId) {
        File converted = new File(cacheRoot, bookId + ".epub");
        File marker = new File(cacheRoot, bookId + ".convmarker");
        return Azw3Converter.isConvertedUpToDate(source, converted, marker);
    }

    @Override
    public boolean requiresConversion() {
        return true;
    }

    @Override
    public void invalidateReadableSource(File source, File cacheRoot, String bookId) {
        File marker = new File(cacheRoot, bookId + ".convmarker");
        if (marker.exists()) {
            marker.delete();
        }
    }

    @Override
    public File prepareReadableSource(File source, File cacheRoot, String bookId) throws Exception {
        File converted = new File(cacheRoot, bookId + ".epub");
        File marker = new File(cacheRoot, bookId + ".convmarker");
        if (isReadableSourceCurrent(source, cacheRoot, bookId)) {
            return converted;
        }
        if (converted.exists() && !converted.delete()) {
            throw new BookPreparationException("Cannot replace converted book", null);
        }
        if (marker.exists() && !marker.delete()) {
            throw new BookPreparationException("Cannot replace conversion marker", null);
        }
        int result = Azw3Converter.convertToEpub(source.getAbsolutePath(), converted.getAbsolutePath());
        if (result != Azw3Converter.SUCCESS) {
            throw new BookPreparationException(result);
        }
        if (!EpubPostProcessor.fix(converted)) {
            throw new BookPreparationException("Cannot post-process converted book", null);
        }
        Azw3Converter.writeConversionMarker(source, marker);
        return converted;
    }

    @Override
    public String getPreparationMessage(Context context) {
        return context.getString(R.string.azw3_converting);
    }
}
