package com.zyfdroid.epub.utils;

import java.io.File;

/** Central registry for supported book format handlers. */
public final class BookFormatRegistry {
    private static final BookFormatHandler[] HANDLERS = {
            new EpubFormatHandler(),
            new MobiFormatHandler()
    };

    private BookFormatRegistry() {
    }

    public static BookFormatHandler forFile(File source) {
        for (BookFormatHandler handler : HANDLERS) {
            if (handler.supports(source)) {
                return handler;
            }
        }
        return null;
    }

    public static BookMetadata readMetadata(File source) throws Exception {
        BookFormatHandler handler = forFile(source);
        if (handler == null) {
            throw new IllegalArgumentException("Unsupported book format: " + source);
        }
        return handler.readMetadata(source);
    }

    public static boolean supports(File source) {
        return forFile(source) != null;
    }
}
