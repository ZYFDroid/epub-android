package com.zyfdroid.epub.utils;

import android.os.Build;
import android.util.Log;

import java.util.Arrays;

/**
 * Replaces Android's ZIP path validation with a rule tailored to EPUB archives.
 *
 * <p>Since Android 14 the platform rejects every entry containing a {@code ..} path component,
 * even when the entry resolves to a location inside the archive (for example a harmless
 * {@code OEBPS/../} directory or {@code OEBPS/../image.png}).  Some existing EPUBs contain such
 * entries, so we allow them as long as the normalized entry stays inside the archive root.
 * Paths that are absolute or that would escape the archive root are still rejected.
 */
public final class ZipPathGuard {

    private static final String TAG = "ZipPathGuard";
    private static volatile boolean installed;

    private ZipPathGuard() {
    }

    /**
     * Installs the validator for the whole process.  Call this before opening any zip file;
     * the call is cheap and idempotent.
     */
    public static void install() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE || installed) {
            return;
        }
        synchronized (ZipPathGuard.class) {
            if (installed) {
                return;
            }
            try {
                ZipPathGuardApi34.install();
                installed = true;
            } catch (LinkageError e) {
                Log.w(TAG, "ZIP path validator is unavailable", e);
            }
        }
    }

    /**
     * Normalizes a zip entry path to a relative path inside the archive root.
     *
     * @return the normalized path using {@code /} separators, or {@code null} when the entry is
     *         absolute or escapes the archive root.  An empty result means the entry resolves to
     *         the archive root itself (for example {@code OEBPS/../}).
     */
    public static String normalizeEntryName(String name) {
        if (name == null || name.indexOf('\0') >= 0) {
            return null;
        }
        if (name.startsWith("/") || name.startsWith("\\")) {
            return null;
        }
        // Both separators are treated as path separators so a Windows-style "../" cannot bypass
        // the check on platforms where such a name is later interpreted as a path.
        String[] stack = new String[16];
        int depth = 0;
        int start = 0;
        int length = name.length();
        for (int i = 0; i <= length; i++) {
            char c = i < length ? name.charAt(i) : '/';
            if (c != '/' && c != '\\') {
                continue;
            }
            int segmentLength = i - start;
            if (segmentLength > 0) {
                String segment = name.substring(start, i);
                if (segment.equals("..")) {
                    if (depth == 0) {
                        return null;
                    }
                    depth--;
                } else if (!segment.equals(".")) {
                    if (depth == stack.length) {
                        stack = Arrays.copyOf(stack, stack.length * 2);
                    }
                    stack[depth++] = segment;
                }
            }
            start = i + 1;
        }
        if (depth == 0) {
            return "";
        }
        StringBuilder builder = new StringBuilder(length);
        for (int i = 0; i < depth; i++) {
            if (i > 0) {
                builder.append('/');
            }
            builder.append(stack[i]);
        }
        return builder.toString();
    }
}
