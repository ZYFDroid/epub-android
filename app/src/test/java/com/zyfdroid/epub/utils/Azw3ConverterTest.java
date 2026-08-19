package com.zyfdroid.epub.utils;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.zip.CRC32;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

public class Azw3ConverterTest {

    @Rule
    public TemporaryFolder tempFolder = new TemporaryFolder();

    @Test
    public void isMobiLikeDetectsKindleExtensions() {
        assertTrue(Azw3Converter.isMobiLike("/sdcard/Books/book.azw3"));
        assertTrue(Azw3Converter.isMobiLike("/sdcard/Books/book.mobi"));
        assertTrue(Azw3Converter.isMobiLike("/sdcard/Books/book.azw"));
        assertTrue(Azw3Converter.isMobiLike("/sdcard/Books/book.AZW3"));
        assertFalse(Azw3Converter.isMobiLike("/sdcard/Books/book.epub"));
        assertFalse(Azw3Converter.isMobiLike("/sdcard/Books/book.pdf"));
        assertFalse(Azw3Converter.isMobiLike(null));
        assertFalse(Azw3Converter.isMobiLike(""));
    }

    @Test
    public void conversionMarkerTracksSourceChanges() throws Exception {
        File src = tempFolder.newFile("book.azw3");
        Files.write(src.toPath(), new byte[1024]);
        File epub = tempFolder.newFile("book.epub");
        createMinimalEpub(epub);
        File marker = tempFolder.newFile("book.marker");

        assertFalse(Azw3Converter.isConvertedUpToDate(src, epub, marker));

        Azw3Converter.writeConversionMarker(src, marker);
        assertTrue(Azw3Converter.isConvertedUpToDate(src, epub, marker));

        Files.write(src.toPath(), new byte[2048]);
        assertFalse(Azw3Converter.isConvertedUpToDate(src, epub, marker));
    }

    @Test
    public void markerFormatIsStable() throws Exception {
        File src = tempFolder.newFile("book.azw3");
        Files.write(src.toPath(), "hello".getBytes(StandardCharsets.UTF_8));
        File marker = tempFolder.newFile("book.marker");

        Azw3Converter.writeConversionMarker(src, marker);
        String expected = Azw3Converter.CONVERSION_VERSION + "\n"
                + src.getAbsolutePath() + "\n" + src.length() + "\n" + src.lastModified();
        assertEquals(expected, new String(Files.readAllBytes(marker.toPath()), StandardCharsets.UTF_8).trim());
    }

    private void createMinimalEpub(File file) throws Exception {
        ZipOutputStream zos = new ZipOutputStream(new FileOutputStream(file));
        byte[] mime = "application/epub+zip".getBytes(StandardCharsets.UTF_8);
        ZipEntry mimeEntry = new ZipEntry("mimetype");
        mimeEntry.setMethod(ZipEntry.STORED);
        mimeEntry.setSize(mime.length);
        CRC32 crc = new CRC32();
        crc.update(mime);
        mimeEntry.setCrc(crc.getValue());
        zos.putNextEntry(mimeEntry);
        zos.write(mime);
        zos.closeEntry();

        byte[] html = ("<html><head></head><body><!--mobicore-fixed-->ok</body></html>")
                .getBytes(StandardCharsets.UTF_8);
        zos.putNextEntry(new ZipEntry("OEBPS/part00001.html"));
        zos.write(html);
        zos.closeEntry();
        zos.close();
    }
}
