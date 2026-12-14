package com.zyfdroid.epub.utils;

import android.content.Context;
import android.net.Uri;
import android.util.Log;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

/**
 * Copies an epub from its SAF document uri to a private cache file so that it can be opened with
 * {@link java.util.zip.ZipFile}.
 *
 * <p>Some epubs store their uncompressed entries (the {@code mimetype} entry, directory entries)
 * with a data descriptor flag. {@link java.util.zip.ZipInputStream} refuses such archives with
 * "only DEFLATED entries can have EXT descriptor", while {@link java.util.zip.ZipFile} reads the
 * central directory and has no such limitation, but it needs a real file path.
 */
public final class BookTempFile {

    private static final String TAG = "BookTempFile";
    private static final String TEMP_DIR = "epubtmp";

    private BookTempFile() {
    }

    /** Copies the document into the cache directory. The caller must {@link #delete(File)} it. */
    public static File copyToCache(Context ctx, Uri uri) throws IOException {
        File dir = new File(ctx.getCacheDir(), TEMP_DIR);
        if (!dir.exists() && !dir.mkdirs()) {
            throw new IOException("Cannot create " + dir);
        }
        File target = File.createTempFile("book", ".epub", dir);
        try (InputStream is = BookStorage.openInputStream(ctx, uri);
             OutputStream os = new FileOutputStream(target)) {
            byte[] buffer = new byte[64 * 1024];
            int len;
            while ((len = is.read(buffer)) > 0) {
                os.write(buffer, 0, len);
            }
            os.flush();
        } catch (IOException e) {
            delete(target);
            throw e;
        }
        return target;
    }

    public static void delete(File file) {
        if (file != null && file.exists() && !file.delete()) {
            Log.w(TAG, "Cannot delete " + file);
        }
    }

    /** Removes leftovers of a previous run that was killed while reading a book. */
    public static void clearCache(Context ctx) {
        File[] files = new File(ctx.getCacheDir(), TEMP_DIR).listFiles();
        if (files == null) {
            return;
        }
        for (File file : files) {
            delete(file);
        }
    }
}
