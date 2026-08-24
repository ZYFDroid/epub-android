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

    @Test
    public void normalizesKindleFixedLayoutComicAsSinglePageSpineItems() throws Exception {
        File epub = tempFolder.newFile("comic.epub");
        ZipOutputStream zos = new ZipOutputStream(new FileOutputStream(epub));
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
        addText(zos, "OEBPS/content.opf",
                "<package><metadata>" +
                "<meta name=\"fixed-layout\" content=\"true\"/>" +
                "<meta name=\"book-type\" content=\"comic\"/>" +
                "<meta name=\"original-resolution\" content=\"1072x1448\"/>" +
                "</metadata><manifest/><spine/></package>");
        addText(zos, "OEBPS/part00000.html",
                "<html><head><meta name=\"viewport\" content=\"width=device-width, initial-scale=1\"/>" +
                "<title>page</title></head><body><center><div class=\"fs\"><div>" +
                "<img class=\"singlePage\" src=\"page.jpg\" width=\"938\" height=\"1448\"/>" +
                "</div></div></center></body></html>");
        addText(zos, "OEBPS/part00001.html",
                "<html><head><title>page 2</title></head><body><center><div class=\"fs\"><div>" +
                "<img class=\"singlePage\" src=\"page2.jpg\" width=\"684\" height=\"960\"/>" +
                "</div></div></center></body></html>");
        zos.close();

        assertTrue(EpubPostProcessor.fix(epub));

        ZipFile zip = new ZipFile(epub);
        try {
            String opf = new String(readAll(zip.getInputStream(zip.getEntry("OEBPS/content.opf"))),
                    StandardCharsets.UTF_8);
            assertTrue(opf.contains("property=\"rendition:layout\">pre-paginated"));
            assertTrue(opf.contains("property=\"rendition:spread\">none"));
            assertTrue(opf.contains("page-progression-direction=\"rtl\""));

            String html = new String(readAll(zip.getInputStream(zip.getEntry("OEBPS/part00000.html"))),
                    StandardCharsets.UTF_8);
            assertTrue(html.contains("name=\"viewport\" content=\"width=device-width,initial-scale=1,minimum-scale=1,maximum-scale=1,user-scalable=no\""));
            assertTrue(html.contains("name=\"mobicore-page-size\" content=\"width=938,height=1448\""));
            assertTrue(html.contains("img.singlePage,img.twoPage"));
            assertTrue(html.contains("object-fit:contain"));
            assertTrue(html.contains("width:auto!important;height:auto!important"));
            assertFalse(html.contains("word-break:break-all"));

            String secondHtml = new String(readAll(zip.getInputStream(zip.getEntry("OEBPS/part00001.html"))),
                    StandardCharsets.UTF_8);
            assertTrue(secondHtml.contains("name=\"viewport\" content=\"width=device-width,initial-scale=1,minimum-scale=1,maximum-scale=1,user-scalable=no\""));
            assertTrue(secondHtml.contains("name=\"mobicore-page-size\" content=\"width=684,height=960\""));
        } finally {
            zip.close();
        }
    }

    @Test
    public void preservesExplicitRightToLeftComicProgression() throws Exception {
        File epub = tempFolder.newFile("rtl-comic.epub");
        ZipOutputStream zos = new ZipOutputStream(new FileOutputStream(epub));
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
        addText(zos, "OEBPS/content.opf",
                "<package><metadata>" +
                "<meta name=\"fixed-layout\" content=\"true\"/>" +
                "<meta name=\"book-type\" content=\"comic\"/>" +
                "<meta name=\"page-progression-direction\" content=\"rtl\"/>" +
                "</metadata><manifest/><spine/></package>");
        addText(zos, "OEBPS/part00000.html",
                "<html><head><title>page</title></head><body>" +
                "<img class=\"singlePage\" src=\"page.jpg\" width=\"683\" height=\"973\"/>" +
                "</body></html>");
        zos.close();

        assertTrue(EpubPostProcessor.fix(epub));

        ZipFile zip = new ZipFile(epub);
        try {
            String opf = new String(readAll(zip.getInputStream(zip.getEntry("OEBPS/content.opf"))),
                    StandardCharsets.UTF_8);
            assertTrue(opf.contains("<spine page-progression-direction=\"rtl\""));
        } finally {
            zip.close();
        }
    }

    /**
     * EPUB.js re-serializes every page with XMLSerializer, which escapes {@code >}
     * inside the style text node. The WebView parses the result as HTML, where
     * style content is raw text, so {@code &gt;} stays literal and the whole rule
     * is discarded. A dropped container reset leaves the publisher's 1264x1680 box
     * in place, which pushes small pages to the right and crops them.
     */
    @Test
    public void injectedFixedLayoutCssAvoidsChildCombinators() throws Exception {
        File epub = tempFolder.newFile("combinator.epub");
        ZipOutputStream zos = new ZipOutputStream(new FileOutputStream(epub));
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
        addText(zos, "OEBPS/content.opf",
                "<package><metadata>" +
                "<meta name=\"fixed-layout\" content=\"true\"/>" +
                "<meta name=\"book-type\" content=\"comic\"/>" +
                "</metadata><manifest/><spine/></package>");
        addText(zos, "OEBPS/part00000.html",
                "<html><head><title>page</title></head><body><center><div class=\"fs\"><div>" +
                "<img class=\"singlePage\" src=\"page.jpg\" width=\"683\" height=\"973\"/>" +
                "</div></div></center></body></html>");
        zos.close();

        assertTrue(EpubPostProcessor.fix(epub));

        ZipFile zip = new ZipFile(epub);
        try {
            String html = new String(readAll(zip.getInputStream(zip.getEntry("OEBPS/part00000.html"))),
                    StandardCharsets.UTF_8);
            int styleStart = html.indexOf("<!--mobicore-fixed-->");
            assertTrue(styleStart >= 0);
            int cssStart = html.indexOf('>', html.indexOf("<style", styleStart)) + 1;
            int cssEnd = html.indexOf("</style>", cssStart);
            assertTrue(cssEnd > cssStart);
            String css = html.substring(cssStart, cssEnd);
            assertFalse(css.contains(">"));

            assertTrue(css.contains("div.fs div"));
            assertTrue(css.contains("body center"));
            assertTrue(css.contains("width:100%!important;height:100%!important"));
            assertTrue(css.contains("background:transparent!important"));
        } finally {
            zip.close();
        }
    }

    @Test
    public void doesNotTreatNonComicFixedLayoutMetadataAsComic() throws Exception {
        File epub = tempFolder.newFile("text-fixed.epub");
        ZipOutputStream zos = new ZipOutputStream(new FileOutputStream(epub));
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
        addText(zos, "OEBPS/content.opf",
                "<package><metadata>" +
                "<meta name=\"fixed-layout\" content=\"true\"/>" +
                "<meta name=\"book-type\" content=\"book\"/>" +
                "</metadata><manifest/><spine/></package>");
        addText(zos, "OEBPS/part00000.html",
                "<html><head><title>text</title></head><body><p><img src=\"photo.jpg\"/></p>" +
                "</body></html>");
        zos.close();

        assertTrue(EpubPostProcessor.fix(epub));

        ZipFile zip = new ZipFile(epub);
        try {
            String html = new String(readAll(zip.getInputStream(zip.getEntry("OEBPS/part00000.html"))),
                    StandardCharsets.UTF_8);
            assertTrue(html.contains("figure.illust img"));
            assertFalse(html.contains("img.singlePage,img.twoPage"));
            assertFalse(html.contains("name=\"viewport\" content=\"width="));
        } finally {
            zip.close();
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
