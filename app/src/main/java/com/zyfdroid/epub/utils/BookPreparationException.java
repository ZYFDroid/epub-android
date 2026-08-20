package com.zyfdroid.epub.utils;

import androidx.annotation.StringRes;

/** Failure while converting or preparing a book for the EPUB.js reader. */
public class BookPreparationException extends Exception {
    private final int messageRes;

    public BookPreparationException(int errorCode) {
        super("Book preparation failed: " + errorCode);
        this.messageRes = Azw3Converter.errorStringRes(errorCode);
    }

    public BookPreparationException(String message, Throwable cause) {
        super(message, cause);
        this.messageRes = 0;
    }

    @StringRes
    public int getMessageRes() {
        return messageRes;
    }
}
