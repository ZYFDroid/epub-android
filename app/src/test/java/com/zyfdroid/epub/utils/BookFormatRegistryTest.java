package com.zyfdroid.epub.utils;

import org.junit.Test;

import java.io.File;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class BookFormatRegistryTest {
    @Test
    public void supportsAllExistingReaderFormats() {
        assertTrue(BookFormatRegistry.supports(new File("book.epub")));
        assertTrue(BookFormatRegistry.supports(new File("book.azw3")));
        assertTrue(BookFormatRegistry.supports(new File("book.mobi")));
        assertTrue(BookFormatRegistry.supports(new File("book.azw")));
    }

    @Test
    public void rejectsUnknownFormats() {
        assertFalse(BookFormatRegistry.supports(new File("book.pdf")));
        assertFalse(BookFormatRegistry.supports(new File("book.txt")));
    }
}
