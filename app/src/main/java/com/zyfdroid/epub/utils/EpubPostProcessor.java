package com.zyfdroid.epub.utils;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.zip.CRC32;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

/**
 * Post-processes libmobi-generated EPUBs to fix common rendering problems:
 * <ul>
 *   <li>SVG wrapper images that libmobi saved with a {@code .dat} extension are
 *       renamed to {@code .svg} (browsers/WebView otherwise render them as broken
 *       images, leaving large blank areas on both sides).</li>
 *   <li>Full-page illustration figures are constrained to the reader page so a
 *       single image is not split across two pages.</li>
 * </ul>
 */
public final class EpubPostProcessor {

    private static final Pattern FLOW_DAT = Pattern.compile("OEBPS/flow\\d+\\.dat");

    private static final String STYLE_BLOCK =
            "<!--mobicore-fixed--><style type=\"text/css\">\n" +
            "figure.illust,figure.illust1{margin:0;padding:0;text-align:center;page-break-inside:avoid;break-inside:avoid;}\n" +
            "figure.illust img,figure.illust1 img{max-width:100%;max-height:100vh;width:auto;height:auto;display:block;margin:0 auto;}\n" +
            "img{max-width:100%;}\n" +
            "a,p,div,span,li,h1,h2,h3,h4,h5,h6{word-wrap:break-word;overflow-wrap:break-word;word-break:break-all;}\n" +
            "</style>";

    private EpubPostProcessor() {
    }

    /**
     * Rewrites the converted EPUB in place.
     *
     * @param epub converted EPUB file
     * @return true on success; the original file is left untouched on failure
     */
    public static boolean fix(File epub) {
        if (epub == null || !epub.exists()) {
            return false;
        }
        File tmp = new File(epub.getAbsolutePath() + ".fix.tmp");
        try {
            rewrite(epub, tmp);
            if (!epub.delete()) {
                tmp.delete();
                return false;
            }
            if (!tmp.renameTo(epub)) {
                return false;
            }
            return true;
        } catch (IOException e) {
            tmp.delete();
            return false;
        }
    }

    private static void rewrite(File src, File dst) throws IOException {
        ZipFile zf = new ZipFile(src);
        ZipOutputStream zos = new ZipOutputStream(new FileOutputStream(dst));
        boolean first = true;
        try {
            Set<String> svgFlows = findSvgDatFlows(zf);
            List<ZipEntry> entries = listEntries(zf);
            for (ZipEntry entry : entries) {
                String name = entry.getName();
                if (entry.isDirectory()) {
                    writeEntry(zos, name, new byte[0], first);
                    first = false;
                    continue;
                }
                byte[] data = readEntry(zf, entry);
                String newName = name;

                if (FLOW_DAT.matcher(name).matches()) {
                    String flow = flowName(name);
                    if (svgFlows.contains(flow)) {
                        newName = name.substring(0, name.length() - 4) + ".svg";
                    }
                } else if (name.startsWith("OEBPS/part") && name.endsWith(".html")) {
                    String text = new String(data, StandardCharsets.UTF_8);
                    String original = text;
                    for (String flow : svgFlows) {
                        text = text.replace(flow + ".dat", flow + ".svg");
                    }
                    if (!text.contains("figure.illust img")) {
                        text = injectStyle(text);
                    }
                    if (!text.equals(original)) {
                        data = text.getBytes(StandardCharsets.UTF_8);
                    }
                } else if (name.endsWith("content.opf")) {
                    String text = new String(data, StandardCharsets.UTF_8);
                    String original = text;
                    for (String flow : svgFlows) {
                        text = text.replace("href=\"" + flow + ".dat\"", "href=\"" + flow + ".svg\"");
                        text = text.replace("href=\"" + flow + ".svg\" media-type=\"application/unknown\"",
                                "href=\"" + flow + ".svg\" media-type=\"image/svg+xml\"");
                    }
                    if (!text.equals(original)) {
                        data = text.getBytes(StandardCharsets.UTF_8);
                    }
                }
                writeEntry(zos, newName, data, first);
                first = false;
            }
            zos.finish();
        } finally {
            zf.close();
            zos.close();
        }
    }

    private static Set<String> findSvgDatFlows(ZipFile zf) throws IOException {
        Set<String> flows = new HashSet<>();
        for (ZipEntry entry : listEntries(zf)) {
            if (entry.isDirectory()) {
                continue;
            }
            String name = entry.getName();
            if (FLOW_DAT.matcher(name).matches()) {
                byte[] data = readEntry(zf, entry);
                if (looksLikeSvg(data)) {
                    flows.add(flowName(name));
                }
            }
        }
        return flows;
    }

    private static boolean looksLikeSvg(byte[] data) {
        int i = 0;
        if (data.length >= 3 && (data[0] & 0xFF) == 0xEF && (data[1] & 0xFF) == 0xBB && (data[2] & 0xFF) == 0xBF) {
            i = 3;
        }
        while (i < data.length && Character.isWhitespace(data[i] & 0xFF)) {
            i++;
        }
        String head = new String(data, i, Math.min(data.length - i, 512), StandardCharsets.UTF_8);
        return head.contains("<svg");
    }

    private static String flowName(String entryName) {
        int slash = entryName.lastIndexOf('/');
        String base = slash >= 0 ? entryName.substring(slash + 1) : entryName;
        int dot = base.lastIndexOf('.');
        return dot >= 0 ? base.substring(0, dot) : base;
    }

    private static String injectStyle(String html) {
        int headEnd = html.indexOf("</head>");
        if (headEnd >= 0) {
            return html.substring(0, headEnd) + STYLE_BLOCK + html.substring(headEnd);
        }
        int bodyEnd = html.indexOf("</body>");
        if (bodyEnd >= 0) {
            return html.substring(0, bodyEnd) + STYLE_BLOCK + html.substring(bodyEnd);
        }
        return html + STYLE_BLOCK;
    }

    private static List<ZipEntry> listEntries(ZipFile zf) {
        List<ZipEntry> entries = new ArrayList<>();
        Enumeration<? extends ZipEntry> e = zf.entries();
        while (e.hasMoreElements()) {
            entries.add(e.nextElement());
        }
        return entries;
    }

    private static byte[] readEntry(ZipFile zf, ZipEntry entry) throws IOException {
        InputStream is = zf.getInputStream(entry);
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] buf = new byte[16384];
        int len;
        while ((len = is.read(buf)) > 0) {
            bos.write(buf, 0, len);
        }
        is.close();
        return bos.toByteArray();
    }

    private static void writeEntry(ZipOutputStream zos, String name, byte[] data,
                                   boolean first) throws IOException {
        ZipEntry entry = new ZipEntry(name);
        if (first && "mimetype".equals(name)) {
            entry.setMethod(ZipEntry.STORED);
            entry.setSize(data.length);
            CRC32 crc = new CRC32();
            crc.update(data);
            entry.setCrc(crc.getValue());
        }
        zos.putNextEntry(entry);
        zos.write(data);
        zos.closeEntry();
    }
}

