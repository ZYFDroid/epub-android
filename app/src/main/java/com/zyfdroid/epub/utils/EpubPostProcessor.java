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
import java.util.regex.Matcher;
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
    private static final Pattern META_TAG = Pattern.compile("<meta\\b[^>]*>", Pattern.CASE_INSENSITIVE);
    private static final Pattern VIEWPORT_META_TAG = Pattern.compile(
            "<meta\\b[^>]*\\bname\\s*=\\s*([\"'])viewport\\1[^>]*>", Pattern.CASE_INSENSITIVE);
    private static final Pattern PAGE_SIZE_META_TAG = Pattern.compile(
            "<meta\\b[^>]*\\bname\\s*=\\s*([\"'])mobicore-page-size\\1[^>]*>", Pattern.CASE_INSENSITIVE);
    private static final Pattern SOURCE_PAGE_DIRECTION_META_TAG = Pattern.compile(
            "<meta\\b[^>]*\\bname\\s*=\\s*([\"'])page-progression-direction\\1[^>]*>",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern IMG_TAG = Pattern.compile("<img\\b[^>]*>", Pattern.CASE_INSENSITIVE);
    private static final Pattern PIXEL_DIMENSION = Pattern.compile("^(\\d+)(?:px)?$", Pattern.CASE_INSENSITIVE);
    private static final Pattern RESOLUTION = Pattern.compile("(\\d+)\\s*[xX]\\s*(\\d+)");
    private static final Pattern SPINE_START_TAG = Pattern.compile("<spine\\b[^>]*>", Pattern.CASE_INSENSITIVE);

    private static final String STYLE_BLOCK =
            "<!--mobicore-fixed--><style type=\"text/css\">\n" +
            "figure.illust,figure.illust1{margin:0;padding:0;text-align:center;page-break-inside:avoid;break-inside:avoid;}\n" +
            "figure.illust img,figure.illust1 img{max-width:100%;max-height:100vh;width:auto;height:auto;display:block;margin:0 auto;}\n" +
            "img{max-width:100%;}\n" +
            "a,p,div,span,li,h1,h2,h3,h4,h5,h6{word-wrap:break-word;overflow-wrap:break-word;word-break:break-all;}\n" +
            "</style>";

    /**
     * Must not contain child combinators. EPUB.js re-serializes each page with
     * XMLSerializer, which escapes {@code >} inside the style text node; the
     * WebView then parses the page as HTML, where style content is raw text and
     * {@code &gt;} is never decoded, so any rule using {@code >} is dropped.
     *
     * <p>The transparent background lets the letterboxing around a scaled page
     * fall through to the reader, which is white by day and black at night.
     * Kindle comic stylesheets otherwise paint {@code html} solid white.
     */
    private static final String FIXED_PAGE_STYLE_BLOCK =
            "<!--mobicore-fixed--><style type=\"text/css\">\n" +
            "html,body{margin:0!important;padding:0!important;overflow:hidden!important;background:transparent!important;}\n" +
            "body center,body section,div.fs,div.fs div,.div_view{position:relative!important;top:auto!important;right:auto!important;bottom:auto!important;left:auto!important;transform:none!important;width:100%!important;height:100%!important;margin:0!important;padding:0!important;box-sizing:border-box!important;background:transparent!important;}\n" +
            "body,body center,body section,div.fs,div.fs div,.div_view{display:flex!important;align-items:center!important;justify-content:center!important;}\n" +
            "body img,img.singlePage,img.twoPage,img.imgl,img.imgr{position:static!important;display:block!important;max-width:100%!important;max-height:100%!important;width:auto!important;height:auto!important;object-fit:contain!important;object-position:center center!important;margin:auto!important;}\n" +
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
            FixedLayoutInfo fixedLayout = findFixedLayoutInfo(zf);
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
                    if (fixedLayout.fixed) {
                        PageSize pageSize = findPageSize(text, fixedLayout.width, fixedLayout.height);
                        text = injectViewport(text, pageSize.width, pageSize.height);
                        if (!text.contains("img.singlePage,img.twoPage")) {
                            text = injectStyle(text, FIXED_PAGE_STYLE_BLOCK);
                        }
                    } else if (!text.contains("figure.illust img")) {
                        text = injectStyle(text, STYLE_BLOCK);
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
                    if (fixedLayout.fixed) {
                        text = injectRenditionMetadata(text);
                        text = injectPageProgressionDirection(text, fixedLayout.pageProgressionDirection);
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

    private static FixedLayoutInfo findFixedLayoutInfo(ZipFile zf) throws IOException {
        for (ZipEntry entry : listEntries(zf)) {
            if (!entry.isDirectory() && entry.getName().endsWith("content.opf")) {
                String opf = new String(readEntry(zf, entry), StandardCharsets.UTF_8);
                String fixed = metaContent(opf, "fixed-layout");
                String bookType = metaContent(opf, "book-type");
                boolean fixedLayout = "true".equalsIgnoreCase(fixed) || "yes".equalsIgnoreCase(fixed);
                boolean comic = "comic".equalsIgnoreCase(bookType) || "manga".equalsIgnoreCase(bookType);
                if (!fixedLayout || !comic) {
                    return FixedLayoutInfo.NOT_FIXED;
                }
                int width = 0;
                int height = 0;
                String resolution = metaContent(opf, "original-resolution");
                if (resolution != null) {
                    Matcher matcher = RESOLUTION.matcher(resolution);
                    if (matcher.find()) {
                        try {
                            width = Integer.parseInt(matcher.group(1));
                            height = Integer.parseInt(matcher.group(2));
                        } catch (NumberFormatException ignored) {
                            width = 0;
                            height = 0;
                        }
                    }
                }
                return new FixedLayoutInfo(true, width, height,
                        detectPageProgressionDirection(opf));
            }
        }
        return FixedLayoutInfo.NOT_FIXED;
    }

    private static String metaContent(String opf, String name) {
        Matcher matcher = META_TAG.matcher(opf);
        while (matcher.find()) {
            String tag = matcher.group();
            if (name.equalsIgnoreCase(attributeValue(tag, "name"))) {
                return attributeValue(tag, "content");
            }
        }
        return null;
    }

    private static String attributeValue(String tag, String attribute) {
        Pattern pattern = Pattern.compile("\\b" + Pattern.quote(attribute)
                + "\\s*=\\s*([\"'])(.*?)\\1", Pattern.CASE_INSENSITIVE);
        Matcher matcher = pattern.matcher(tag);
        return matcher.find() ? matcher.group(2).trim() : null;
    }

    private static PageSize findPageSize(String html, int fallbackWidth, int fallbackHeight) {
        Matcher matcher = IMG_TAG.matcher(html);
        PageSize firstImage = null;
        while (matcher.find()) {
            String tag = matcher.group();
            int width = pixelDimension(attributeValue(tag, "width"));
            int height = pixelDimension(attributeValue(tag, "height"));
            if (width <= 0 || height <= 0) {
                continue;
            }
            PageSize size = new PageSize(width, height);
            if (firstImage == null) {
                firstImage = size;
            }
            String classes = attributeValue(tag, "class");
            if (classes != null && (classes.contains("singlePage") || classes.contains("twoPage")
                    || classes.contains("imgl") || classes.contains("imgr"))) {
                return size;
            }
        }
        return firstImage != null ? firstImage : new PageSize(fallbackWidth, fallbackHeight);
    }

    private static int pixelDimension(String value) {
        if (value == null) {
            return 0;
        }
        Matcher matcher = PIXEL_DIMENSION.matcher(value.trim());
        if (!matcher.matches()) {
            return 0;
        }
        try {
            return Integer.parseInt(matcher.group(1));
        } catch (NumberFormatException ignored) {
            return 0;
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

    private static String injectStyle(String html, String styleBlock) {
        int headEnd = html.indexOf("</head>");
        if (headEnd >= 0) {
            return html.substring(0, headEnd) + styleBlock + html.substring(headEnd);
        }
        int bodyEnd = html.indexOf("</body>");
        if (bodyEnd >= 0) {
            return html.substring(0, bodyEnd) + styleBlock + html.substring(bodyEnd);
        }
        return html + styleBlock;
    }

    private static String injectViewport(String html, int width, int height) {
        if (width <= 0 || height <= 0) {
            return html;
        }
        String result = upsertMeta(html, VIEWPORT_META_TAG, "viewport",
                "width=device-width,initial-scale=1,minimum-scale=1,maximum-scale=1,user-scalable=no");
        return upsertMeta(result, PAGE_SIZE_META_TAG, "mobicore-page-size",
                "width=" + width + ",height=" + height);
    }

    private static String upsertMeta(String html, Pattern tagPattern, String name, String content) {
        Matcher existing = tagPattern.matcher(html);
        if (existing.find()) {
            String tag = existing.group();
            String replacement = replaceAttribute(tag, "content", content);
            return html.substring(0, existing.start()) + replacement + html.substring(existing.end());
        }

        String meta = "<meta name=\"" + name + "\" content=\"" + content + "\"/>";
        int headEnd = html.indexOf("</head>");
        return headEnd >= 0
                ? html.substring(0, headEnd) + meta + html.substring(headEnd)
                : meta + html;
    }

    private static String replaceAttribute(String tag, String attribute, String value) {
        Pattern pattern = Pattern.compile("\\b" + Pattern.quote(attribute)
                + "\\s*=\\s*([\"'])(.*?)\\1", Pattern.CASE_INSENSITIVE);
        Matcher matcher = pattern.matcher(tag);
        if (matcher.find()) {
            return tag.substring(0, matcher.start()) + attribute + "=\"" + value + "\""
                    + tag.substring(matcher.end());
        }
        int end = tag.lastIndexOf("/>");
        if (end < 0) {
            end = tag.lastIndexOf('>');
        }
        return end >= 0
                ? tag.substring(0, end) + " content=\"" + value + "\"" + tag.substring(end)
                : tag;
    }

    private static String injectRenditionMetadata(String opf) {
        StringBuilder metadata = new StringBuilder();
        if (!opf.contains("property=\"rendition:layout\"")
                && !opf.contains("property='rendition:layout'")) {
            metadata.append("<meta property=\"rendition:layout\">pre-paginated</meta>");
        }
        if (!opf.contains("property=\"rendition:spread\"")
                && !opf.contains("property='rendition:spread'")) {
            metadata.append("<meta property=\"rendition:spread\">none</meta>");
        }
        if (metadata.length() == 0) {
            return opf;
        }
        int metadataEnd = opf.indexOf("</metadata>");
        return metadataEnd >= 0
                ? opf.substring(0, metadataEnd) + metadata + opf.substring(metadataEnd)
                : opf;
    }

    private static String injectPageProgressionDirection(String opf, String direction) {
        if (direction == null || direction.isEmpty()) {
            return opf;
        }
        Matcher matcher = SPINE_START_TAG.matcher(opf);
        if (!matcher.find()) {
            return opf;
        }
        String spine = matcher.group();
        if (attributeValue(spine, "page-progression-direction") != null) {
            return opf;
        }
        int end = spine.lastIndexOf('>');
        if (end < 0) {
            return opf;
        }
        int attributeEnd = end;
        if (attributeEnd > 0 && spine.charAt(attributeEnd - 1) == '/') {
            attributeEnd--;
        }
        String replacement = spine.substring(0, attributeEnd)
                + " page-progression-direction=\"" + direction + "\"" + spine.substring(end);
        return opf.substring(0, matcher.start()) + replacement + opf.substring(matcher.end());
    }

    /**
     * Some Kindle comics omit EXTH 527 even though they are physically bound
     * like Japanese books. Prefer an explicit OPF/Kindle direction, then use
     * the fixed-layout writing mode. A fixed-layout comic with no direction is
     * treated as RTL, matching the conventional manga page order.
     */
    private static String detectPageProgressionDirection(String opf) {
        Matcher spineMatcher = SPINE_START_TAG.matcher(opf);
        if (spineMatcher.find()) {
            String explicit = normalizePageDirection(
                    attributeValue(spineMatcher.group(), "page-progression-direction"));
            if (explicit != null) {
                return explicit;
            }
        }

        String pageDirection = normalizePageDirection(
                matchedMetaContent(opf, SOURCE_PAGE_DIRECTION_META_TAG));
        if (pageDirection != null) {
            return pageDirection;
        }

        String writingMode = metaContent(opf, "primary-writing-mode");
        if (writingMode != null) {
            String normalized = writingMode.trim().toLowerCase();
            if (normalized.endsWith("-rl")) {
                return "rtl";
            }
            if (normalized.endsWith("-lr")) {
                // horizontal-lr describes text flow, not Japanese binding.
                if (!normalized.startsWith("horizontal")) {
                    return "ltr";
                }
            }
        }

        return "rtl";
    }

    private static String normalizePageDirection(String value) {
        if (value == null) {
            return null;
        }
        String normalized = value.trim().toLowerCase();
        if ("rtl".equals(normalized) || "right-to-left".equals(normalized)) {
            return "rtl";
        }
        if ("ltr".equals(normalized) || "left-to-right".equals(normalized)) {
            return "ltr";
        }
        return null;
    }

    private static String matchedMetaContent(String opf, Pattern pattern) {
        Matcher matcher = pattern.matcher(opf);
        return matcher.find() ? attributeValue(matcher.group(), "content") : null;
    }

    private static final class FixedLayoutInfo {
        static final FixedLayoutInfo NOT_FIXED = new FixedLayoutInfo(false, 0, 0, null);

        final boolean fixed;
        final int width;
        final int height;
        final String pageProgressionDirection;

        FixedLayoutInfo(boolean fixed, int width, int height, String pageProgressionDirection) {
            this.fixed = fixed;
            this.width = width;
            this.height = height;
            this.pageProgressionDirection = pageProgressionDirection;
        }
    }

    private static final class PageSize {
        final int width;
        final int height;

        PageSize(int width, int height) {
            this.width = width;
            this.height = height;
        }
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
