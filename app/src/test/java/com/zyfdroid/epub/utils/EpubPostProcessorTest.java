package com.zyfdroid.epub.utils;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.zip.CRC32;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

public class EpubPostProcessorTest {

    @Rule
    public TemporaryFolder tempFolder = new TemporaryFolder();

    @Test
    public void renamesSvgDatEntriesAndInjectsStyle() throws Exception {
        File epub = tempFolder.newFile("test.epub");
        createSyntheticEpub(epub);

        assertTrue(EpubPostProcessor.fix(epub));

        ZipFile zip = new ZipFile(epub);
        try {
            assertTrue(zip.getEntry("OEBPS/flow00010.svg") != null);
            assertFalse(zip.getEntry("OEBPS/flow00010.dat") != null);

            String html = new String(readAll(zip.getInputStream(zip.getEntry("OEBPS/part00001.html"))),
                    StandardCharsets.UTF_8);
            assertTrue(html.contains("src=\"flow00010.svg\""));
            assertTrue(html.contains("mobicore-fixed"));

            String opf = new String(readAll(zip.getInputStream(zip.getEntry("OEBPS/content.opf"))),
                    StandardCharsets.UTF_8);
            assertTrue(opf.contains("href=\"flow00010.svg\""));
            assertTrue(opf.contains("media-type=\"image/svg+xml\""));
            assertFalse(opf.contains("application/unknown"));
        } finally {
            zip.close();
        }
    }

    @Test
    public void leavesEpubWithoutDatFilesUnchanged() throws Exception {
        File epub = tempFolder.newFile("plain.epub");
        createSyntheticEpub(epub);
        File plain = tempFolder.newFile("plain2.epub");
        ZipFile zip = new ZipFile(epub);
        ZipOutputStream zos = new ZipOutputStream(new FileOutputStream(plain));
        boolean first = true;
        for (java.util.Enumeration<? extends ZipEntry> e = zip.entries(); e.hasMoreElements(); ) {
            ZipEntry entry = e.nextElement();
            if (entry.getName().endsWith(".dat")) {
                continue;
            }
            byte[] data = readAll(zip.getInputStream(entry));
            ZipEntry out = new ZipEntry(entry.getName());
            if (first && "mimetype".equals(entry.getName())) {
                out.setMethod(ZipEntry.STORED);
                out.setSize(data.length);
                CRC32 crc = new CRC32();
                crc.update(data);
                out.setCrc(crc.getValue());
            }
            zos.putNextEntry(out);
            zos.write(data);
            zos.closeEntry();
            first = false;
        }
        zos.close();
        zip.close();

        assertTrue(EpubPostProcessor.fix(plain));
        ZipFile fixed = new ZipFile(plain);
        try {
            assertTrue(fixed.getEntry("OEBPS/flow00010.dat") == null);
            String html = new String(readAll(fixed.getInputStream(fixed.getEntry("OEBPS/part00001.html"))),
                    StandardCharsets.UTF_8);
            assertTrue(html.contains("mobicore-fixed"));
        } finally {
            fixed.close();
        }
    }

    private void createSyntheticEpub(File file) throws Exception {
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

        addText(zos, "META-INF/container.xml",
                "<?xml version=\"1.0\"?><container><rootfiles><rootfile full-path=\"OEBPS/content.opf\"/></rootfiles></container>");
        addText(zos, "OEBPS/content.opf",
                "<?xml version=\"1.0\"?><package><manifest>" +
                "<item id=\"flow00010\" href=\"flow00010.dat\" media-type=\"application/unknown\"/>" +
                "<item id=\"part00001\" href=\"part00001.html\" media-type=\"application/xhtml+xml\"/>" +
                "</manifest><spine><itemref idref=\"part00001\"/></spine></package>");
        addText(zos, "OEBPS/part00001.html",
                "<html><head><title>t</title></head><body><figure class=\"illust\"><img src=\"flow00010.dat\"/></figure></body></html>");
        addText(zos, "OEBPS/flow00010.dat",
                "<svg xmlns=\"http://www.w3.org/2000/svg\" viewBox=\"0 0 905 1284\"><image width=\"905\" height=\"1284\" xlink:href=\"resource00007.jpg\"/></svg>");
        zos.close();
    }

    private void addText(ZipOutputStream zos, String name, String content) throws Exception {
        byte[] data = content.getBytes(StandardCharsets.UTF_8);
        zos.putNextEntry(new ZipEntry(name));
        zos.write(data);
        zos.closeEntry();
    }

    private byte[] readAll(InputStream is) throws Exception {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        int len;
        while ((len = is.read(buf)) > 0) {
            bos.write(buf, 0, len);
        }
        is.close();
        return bos.toByteArray();
    }
}
