package com.zyfdroid.epub.utils;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.zyfdroid.epub.R;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

/**
 * JNI bridge to libmobi: converts DRM-free AZW3/MOBI/AZW files to EPUB
 * and reads their metadata (title/author/cover) without touching the
 * existing EPUB reading pipeline.
 */
public class Azw3Converter {

    /** Return codes, aligned with libmobi's MOBI_RET enum. */
    public static final int SUCCESS = 0;
    public static final int ERROR = 1;
    public static final int PARAM_ERR = 2;
    public static final int DATA_CORRUPT = 3;
    public static final int FILE_NOT_FOUND = 4;
    public static final int FILE_ENCRYPTED = 5;
    public static final int FILE_UNSUPPORTED = 6;
    public static final int MALLOC_FAILED = 7;
    public static final int INIT_FAILED = 8;
    public static final int WRITE_FAILED = 14;

    /** Bump this when the conversion pipeline or post-processing changes. */
    public static final int CONVERSION_VERSION = 12;

    private static final String POST_PROCESS_TOKEN = "mobicore-fixed";

    private Azw3Converter() {
    }

    private static boolean libLoaded = false;

    private static synchronized void ensureLoaded() {
        if (!libLoaded) {
            System.loadLibrary("mobicore");
            libLoaded = true;
        }
    }

    /**
     * Convert a DRM-free MOBI/AZW/AZW3 file to EPUB.
     *
     * @param srcPath source book path
     * @param dstEpubPath destination .epub path
     * @return 0 on success, otherwise one of the constants above
     */
    public static int convertToEpub(String srcPath, String dstEpubPath) {
        ensureLoaded();
        return nativeConvertToEpub(srcPath, dstEpubPath);
    }

    private static native int nativeConvertToEpub(String srcPath, String dstEpubPath);

    /**
     * Read title/author and optionally extract the cover.
     *
     * @param srcPath source book path
     * @param coverOutPath absolute path to write the cover image, or null/empty to skip
     * @return JSON string: {"title","author","cover","error","encrypted"}
     */
    public static String getBookInfo(String srcPath, String coverOutPath) {
        ensureLoaded();
        return nativeGetBookInfo(srcPath, coverOutPath);
    }

    private static native String nativeGetBookInfo(String srcPath, String coverOutPath);

    public static boolean isMobiLike(String path) {
        if (path == null || path.isEmpty()) {
            return false;
        }
        String lower = path.toLowerCase();
        return lower.endsWith(".azw3") || lower.endsWith(".mobi") || lower.endsWith(".azw");
    }

    public static BookInfo readBookInfo(String srcPath, String coverOutPath) {
        BookInfo info = new BookInfo();
        try {
            String json = getBookInfo(srcPath, coverOutPath);
            if (json != null && !json.isEmpty()) {
                JsonObject obj = JsonParser.parseString(json).getAsJsonObject();
                if (obj.has("title")) {
                    info.title = obj.get("title").getAsString();
                }
                if (obj.has("author")) {
                    info.author = obj.get("author").getAsString();
                }
                if (obj.has("cover")) {
                    info.cover = obj.get("cover").getAsString();
                }
                if (obj.has("error")) {
                    info.error = obj.get("error").getAsInt();
                }
                if (obj.has("encrypted")) {
                    info.encrypted = obj.get("encrypted").getAsInt();
                }
            }
        } catch (Exception ex) {
            info.error = ERROR;
        }
        return info;
    }

    public static int errorStringRes(int code) {
        switch (code) {
            case FILE_ENCRYPTED:
                return R.string.azw3_error_encrypted;
            case FILE_UNSUPPORTED:
                return R.string.azw3_error_unsupported;
            case DATA_CORRUPT:
                return R.string.azw3_error_corrupt;
            case WRITE_FAILED:
                return R.string.azw3_error_write;
            default:
                return R.string.azw3_error_generic;
        }
    }

    /**
     * Check whether the cached converted EPUB is still valid for the source file.
     * A marker file stores "path\nsize\nlastModified" so replaced sources are re-converted.
     */
    public static boolean isConvertedUpToDate(File src, File epub, File marker) {
        if (src == null || epub == null || marker == null) {
            return false;
        }
        if (!src.exists() || !epub.exists() || epub.length() == 0 || !marker.exists()) {
            return false;
        }
        String expected = markerContent(src);
        try {
            FileInputStream fis = new FileInputStream(marker);
            byte[] buf = new byte[(int) Math.min(marker.length(), 8192)];
            int len = fis.read(buf);
            fis.close();
            String actual = len > 0 ? new String(buf, 0, len, StandardCharsets.UTF_8).trim() : "";
            return expected.equals(actual) && containsPostProcessToken(epub);
        } catch (IOException e) {
            return false;
        }
    }

    public static void writeConversionMarker(File src, File marker) throws IOException {
        FileOutputStream fos = new FileOutputStream(marker);
        try {
            fos.write(markerContent(src).getBytes(StandardCharsets.UTF_8));
        } finally {
            fos.close();
        }
    }

    private static String markerContent(File src) {
        return CONVERSION_VERSION + "\n" + src.getAbsolutePath() + "\n" + src.length() + "\n" + src.lastModified();
    }

    /**
     * Old cached conversions (from before the post-processor was added) do not
     * contain the injected style token. Treat them as stale so they are
     * re-converted automatically.
     */
    private static boolean containsPostProcessToken(File epub) {
        if (epub == null || !epub.exists() || epub.length() == 0) {
            return false;
        }
        try (java.util.zip.ZipFile zf = new java.util.zip.ZipFile(epub)) {
            java.util.Enumeration<? extends java.util.zip.ZipEntry> e = zf.entries();
            while (e.hasMoreElements()) {
                java.util.zip.ZipEntry entry = e.nextElement();
                if (!entry.isDirectory() && entry.getName().matches("OEBPS/part\\d+\\.html")) {
                    java.io.InputStream is = zf.getInputStream(entry);
                    byte[] buf = new byte[(int) Math.min(entry.getSize() > 0 ? entry.getSize() : 65536, 65536)];
                    int len = is.read(buf);
                    is.close();
                    if (len > 0 && new String(buf, 0, len, StandardCharsets.UTF_8).contains(POST_PROCESS_TOKEN)) {
                        return true;
                    }
                }
            }
            return false;
        } catch (IOException e) {
            return false;
        }
    }

    public static class BookInfo {
        public String title = "";
        public String author = "";
        public String cover = "";
        public int error = 0;
        public int encrypted = 0;
    }
}
