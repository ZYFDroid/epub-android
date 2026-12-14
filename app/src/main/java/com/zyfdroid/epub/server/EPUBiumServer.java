package com.zyfdroid.epub.server;

import android.content.Context;
import android.content.res.AssetManager;
import android.net.Uri;
import android.os.Build;
import android.text.TextUtils;
import android.util.Log;
import android.webkit.MimeTypeMap;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.zyfdroid.epub.utils.BookStorage;
import com.zyfdroid.epub.utils.DBUtils;
import com.zyfdroid.epub.utils.EpubUtils;
import com.zyfdroid.epub.utils.SpUtils;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.zip.CRC32;

import fi.iki.elonen.NanoHTTPD;

/**
 * The embedded HTTP server that serves the web shelf, the web reader and the JSON API.
 *
 * <p>Every route except the login endpoint and the static web assets requires a valid login cookie;
 * see {@link WebAuth}. Book files are read from the SAF library and extracted into the cache on
 * first open, exactly like the in-app reader does.
 */
public class EPUBiumServer extends NanoHTTPD {

    private static final String TAG = "EPUBiumServer";

    private final Context ctx;
    private final ServerPrefs prefs;
    private final WebAuth auth;
    private final AssetManager assets;
    private final Gson gson = new Gson();

    private final Map<String, Object> extractLocks = new HashMap<>();

    private volatile FontData fontCache;
    private volatile String fontCacheSource;

    public EPUBiumServer(Context context) {
        super(new ServerPrefs(context).getPort());
        this.ctx = context.getApplicationContext();
        this.prefs = new ServerPrefs(this.ctx);
        this.prefs.ensureInitialized();
        this.auth = new WebAuth(this.prefs);
        this.assets = this.ctx.getAssets();
    }

    @Override
    public Response serve(IHTTPSession session) {
        String uri = session.getUri();
        if (uri == null || uri.isEmpty()) {
            uri = "/";
        }
        try {
            if (uri.startsWith("/api/")) {
                return serveApi(uri.substring("/api/".length()), session);
            }
            if (uri.startsWith("/read/")) {
                return serveReader(uri.substring("/read/".length()), session);
            }
            if (uri.startsWith("/static/")) {
                if (authenticate(session) == null) {
                    return redirect("/shelf/");
                }
                String staticPath = uri.substring("/static/".length());
                // Same force-font mechanism as the in-app reader: /static/custfont.css points
                // every book at the user's TTF (or the bundled Roboto fallback), served by
                // /api/font with a versioned, cacheable URL.
                if ("custfont.css".equals(staticPath)) {
                    return fontCss();
                }
                if ("defaultFont.ttf".equals(staticPath)) {
                    return fontFile(session, null);
                }
                return serveAsset("epubjs/static/" + staticPath, true);
            }
            if (uri.equals("/") || uri.equals("/shelf") || uri.equals("/shelf/")) {
                return serveAsset("web/index.html", false);
            }
            if (uri.startsWith("/shelf/")) {
                return serveAsset("web/" + uri.substring("/shelf/".length()), true);
            }
            if (uri.equals("/favicon.ico")) {
                return serveAsset("web/favicon.ico", true);
            }
            return notFound();
        } catch (Throwable t) {
            Log.e(TAG, "Request failed: " + uri, t);
            return text(Response.Status.INTERNAL_ERROR, "Internal error: " + t);
        }
    }

    // ------------------------------------------------------------------ API

    private Response serveApi(String path, IHTTPSession session) {
        try {
            if (path.equals("login")) {
                return login(session);
            }
            if (path.equals("logout")) {
                return logout(session);
            }
            // The reader iframe (assets/epubjs/static/index.html) loads this script to talk
            // to the parent page. The phone app intercepts the same path with an empty body
            // and keeps the nine-grid tap zones of the book content; this is the web-desktop
            // variant, so it switches those tap zones off.
            if (path.equals("reportmode.js")) {
                return reportModeScript();
            }
            ServerPrefs.TokenRecord token = authenticate(session);
            if (token == null) {
                return json(envelope(403, "用户未登录", null));
            }
            if (path.equals("me")) {
                return json(envelope(200, "OK", accountInfo()));
            }
            if (path.equals("font")) {
                return fontFile(session, null);
            }
            if (path.startsWith("font/")) {
                return fontFile(session, path.substring("font/".length()));
            }
            if (path.equals("device") || path.equals("devname")) {
                String name = deviceName();
                if (path.equals("devname")) {
                    return text(Response.Status.OK, name);
                }
                return json(envelope(200, "OK", name));
            }
            if (path.equals("config")) {
                Map<String, Object> data = new LinkedHashMap<>();
                data.put("port", prefs.getPort());
                data.put("mdnsEnabled", prefs.isMdnsEnabled());
                data.put("domain", prefs.getMdnsDomain());
                data.put("device", deviceName());
                return json(envelope(200, "OK", data));
            }
            if (path.equals("books")) {
                return books(session);
            }
            if (path.equals("folders")) {
                return folders();
            }
            if (path.startsWith("cover/")) {
                return cover(path.substring("cover/".length()));
            }
            if (path.startsWith("open/")) {
                return open(path.substring("open/".length()));
            }
            if (path.equals("complete")) {
                return setCompleted(session, readJson(session));
            }
            return json(envelope(404, "接口不存在", null));
        } catch (Throwable t) {
            Log.e(TAG, "API failed: " + path, t);
            return json(envelope(500, "服务器内部错误：" + t, null));
        }
    }

    private Response login(IHTTPSession session) {
        JsonObject body = readJson(session);
        String username = stringValue(body, "username");
        String password = stringValue(body, "password");
        if (username.isEmpty() && session.getParms().get("username") != null) {
            username = session.getParms().get("username");
        }
        if (password.isEmpty() && session.getParms().get("password") != null) {
            password = session.getParms().get("password");
        }
        if (username.isEmpty() || password.isEmpty()) {
            return json(envelope(400, "请输入用户名和密码", null));
        }
        if (auth.isThrottled()) {
            sleepQuietly(1200);
            return json(envelope(429, "登录失败次数过多，请稍后再试", null));
        }
        if (!auth.verifyCredentials(username, password)) {
            auth.recordFailure();
            sleepQuietly(800);
            return json(envelope(400, "用户名或密码错误", null));
        }
        auth.recordSuccess();
        String token = auth.issueToken(
                prefs.getUsername(),
                headerValue(session, "user-agent"),
                session.getRemoteIpAddress());
        Response response = json(envelope(200, "OK", accountInfo()));
        response.addHeader("Set-Cookie", WebAuth.createCookie(token));
        return response;
    }

    private Response logout(IHTTPSession session) {
        auth.revoke(WebAuth.readCookie(headerValue(session, "cookie")));
        Response response = json(envelope(200, "OK", null));
        response.addHeader("Set-Cookie", WebAuth.clearCookie());
        return response;
    }

    /** @return the books of the requested shelf; see the {@code filter} query parameter. */
    private Response books(IHTTPSession session) {
        Map<String, String> params = session.getParms();
        String filter = params.get("filter") == null ? "recent" : params.get("filter");
        String folder = params.get("folder");
        String query = params.get("q");

        StringBuilder sql = new StringBuilder();
        List<String> args = new ArrayList<>();
        if ("all".equals(filter)) {
            sql.append("(type=0 or type=2)");
        } else if ("completed".equals(filter)) {
            sql.append("type=2");
        } else if ("folder".equals(filter)) {
            if (folder == null || folder.isEmpty()) {
                return json(envelope(200, "OK", new ArrayList<>()));
            }
            sql.append("parent_uuid=? and (type=0 or type=2)");
            args.add(folder);
        } else {
            sql.append("type=0");
        }
        if (query != null && !query.trim().isEmpty()) {
            sql.append(" and display_name like ?");
            args.add("%" + query.trim() + "%");
        }
        sql.append(" order by lastopen desc");

        List<DBUtils.BookEntry> entries = DBUtils.queryBooks(sql.toString(), args.toArray(new String[0]));
        List<Map<String, Object>> result = new ArrayList<>();
        for (DBUtils.BookEntry entry : entries) {
            result.add(bookToJson(entry));
        }
        return json(envelope(200, "OK", result));
    }

    private Response folders() {
        List<Map<String, Object>> result = new ArrayList<>();
        for (DBUtils.BookEntry entry : DBUtils.queryFoldersNotEmpty()) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("uuid", entry.getUUID());
            item.put("name", entry.getDisplayName());
            result.add(item);
        }
        return json(envelope(200, "OK", result));
    }

    private Response cover(String uuid) {
        DBUtils.BookEntry entry = findBook(uuid);
        if (entry == null) {
            return notFound();
        }
        try {
            File cover = EpubUtils.ensureBookCover(entry);
            byte[] data = readFile(cover);
            Response response = newFixedLengthResponse(
                    Response.Status.OK, "image/jpeg", new ByteArrayInputStream(data), data.length);
            response.addHeader("Cache-Control", "max-age=86400");
            return response;
        } catch (Exception e) {
            Log.w(TAG, "Cannot serve cover of " + uuid, e);
            return notFound();
        }
    }

    private Response open(String uuid) {
        DBUtils.BookEntry entry = findBook(uuid);
        if (entry == null) {
            return notFound();
        }
        try {
            ensureExtracted(entry);
        } catch (Exception e) {
            Log.e(TAG, "Cannot extract " + uuid, e);
            return text(Response.Status.INTERNAL_ERROR, "无法打开这本书：" + e.getMessage());
        }
        DBUtils.execSql("update library set lastopen=? where uuid=?", System.currentTimeMillis(), uuid);
        return redirect("/read/" + uuid + "/read.html");
    }

    private Response setCompleted(IHTTPSession session, JsonObject body) {
        String uuid = stringValue(body, "uuid");
        if (uuid.isEmpty()) {
            uuid = session.getParms().get("uuid");
        }
        if (uuid == null || uuid.isEmpty()) {
            return json(envelope(400, "缺少书籍 id", null));
        }
        boolean completed;
        if (body.has("completed")) {
            completed = body.get("completed").getAsBoolean();
        } else {
            completed = "1".equals(session.getParms().get("completed"))
                    || "true".equalsIgnoreCase(session.getParms().get("completed"));
        }
        DBUtils.execSql("update library set type=? where uuid=? and (type=0 or type=2)",
                completed ? DBUtils.BookEntry.TYPE_BOOK_COMPLETE : DBUtils.BookEntry.TYPE_BOOK, uuid);
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("uuid", uuid);
        data.put("completed", completed);
        return json(envelope(200, "OK", data));
    }

    // ------------------------------------------------------------------ reader

    private Response serveReader(String rest, IHTTPSession session) {
        int slash = rest.indexOf('/');
        String uuid = slash < 0 ? rest : rest.substring(0, slash);
        String sub = slash < 0 ? "" : rest.substring(slash + 1);
        if (uuid.isEmpty()) {
            return notFound();
        }
        if (authenticate(session) == null) {
            return redirect("/shelf/");
        }
        DBUtils.BookEntry entry = findBook(uuid);
        if (entry == null) {
            return notFound();
        }
        try {
            if (sub.isEmpty() || sub.equals("read.html")) {
                ensureExtracted(entry);
                return serveAsset("epubjs/read.html", false);
            }
            if (sub.startsWith("api/")) {
                return serveReaderApi(entry, sub.substring("api/".length()), session);
            }
            if (sub.startsWith("book/")) {
                return serveExtractedFile(entry, sub.substring("book/".length()));
            }
            if (sub.startsWith("static/")) {
                return serveAsset("epubjs/" + sub, true);
            }
            return serveAsset("epubjs/" + sub, true);
        } catch (Throwable t) {
            Log.e(TAG, "Reader request failed: " + rest, t);
            return text(Response.Status.INTERNAL_ERROR, "Internal error: " + t);
        }
    }

    private Response serveReaderApi(DBUtils.BookEntry entry, String api, IHTTPSession session) {
        String uuid = entry.getUUID();
        Map<String, String> params = session.getParms();
        if (api.equals("bmloadall")) {
            return json(envelope(200, "OK", DBUtils.queryBookmarks(ctx, uuid)));
        }
        if (api.startsWith("bmload/")) {
            int slot = parseSlot(api.substring("bmload/".length()));
            List<DBUtils.BookMark> marks = DBUtils.queryBookmarks(ctx, uuid);
            if (slot < 0 || slot >= marks.size()) {
                return json(envelope(400, "存档槽无效", null));
            }
            return json(envelope(200, "OK", marks.get(slot)));
        }
        if (api.startsWith("bmsave/")) {
            int slot = parseSlot(api.substring("bmsave/".length()));
            if (slot < 0 || slot > 11) {
                return json(envelope(400, "存档槽无效", null));
            }
            String name = params.get("name");
            String cfi = params.get("cfi");
            if (cfi == null || cfi.isEmpty()) {
                return json(envelope(400, "缺少阅读位置", null));
            }
            DBUtils.setBookmark(uuid, slot, name == null ? "" : name, cfi);
            return text(Response.Status.OK, "OK");
        }
        if (api.equals("bookname")) {
            return text(Response.Status.OK, entry.getDisplayName());
        }
        if (api.equals("reportmode.js")) {
            return reportModeScript();
        }
        if (api.equals("book")) {
            return json(envelope(200, "OK", bookToJson(entry)));
        }
        if (api.equals("complete")) {
            return setCompleted(session, readJson(session));
        }
        return json(envelope(404, "接口不存在", null));
    }

    // ------------------------------------------------------------------ static files

    private Response serveAsset(String assetPath, boolean cache) {
        String normalized = normalizeAssetPath(assetPath);
        if (normalized == null) {
            return notFound();
        }
        try (InputStream is = assets.open(normalized)) {
            byte[] data = readAll(is);
            Response response = newFixedLengthResponse(
                    Response.Status.OK, mimeTypeOf(normalized), new ByteArrayInputStream(data), data.length);
            // A short cache keeps the browser fast without pinning stale assets after an update.
            response.addHeader("Cache-Control", cache ? "max-age=600" : "no-store");
            return response;
        } catch (IOException e) {
            return notFound();
        }
    }

    // ------------------------------------------------------------------ force font

    /**
     * The same stylesheet the in-app reader uses: every element is forced onto the user's font
     * (or the bundled Roboto fallback). The font URL carries a content version so the browser
     * can cache the TTF forever and still pick up a newly selected font.
     */
    private static final String FORCE_FONT_CSS =
            "@font-face{font-family:'epub-custom';src:url('%s') format('truetype');}\n"
                    + "*{font-family:'epub-custom' !important;}\n";

    private Response fontCss() {
        FontData font = loadFont();
        if (font == null) {
            return notFound();
        }
        String css = String.format(Locale.US, FORCE_FONT_CSS, "/api/font/" + font.key);
        Response response = newFixedLengthResponse(
                Response.Status.OK, "text/css; charset=utf-8", css);
        // Always revalidate the small stylesheet; its font URL changes when the font changes.
        response.addHeader("Cache-Control", "no-cache");
        return response;
    }

    /**
     * Serves the active font (the TTF selected in the app's settings, else the bundled
     * {@code roboto.ttf}) as cacheable font data.
     *
     * <p>Each font gets its own URL ({@code /api/font/<name>-<version>.ttf}), so a browser can
     * cache it forever and a newly selected font simply gets a brand new URL instead of a
     * stale cached one. Requests without (or with an outdated) name are answered with
     * {@code Cache-Control: no-cache}.
     */
    private Response fontFile(IHTTPSession session, String requestedKey) {
        FontData font = loadFont();
        if (font == null) {
            return notFound();
        }
        boolean named = requestedKey != null && !requestedKey.isEmpty();
        if (named && !requestedKey.equals(font.key)) {
            Response gone = newFixedLengthResponse(
                    Response.Status.NOT_FOUND, "text/plain; charset=utf-8",
                    "字体已更换");
            gone.addHeader("Cache-Control", "no-store");
            return gone;
        }
        String etag = "\"" + font.version + "\"";
        String cacheControl = named
                ? "public, max-age=31536000, immutable"
                : "no-cache";
        String ifNoneMatch = headerValue(session, "if-none-match");
        if (ifNoneMatch != null && ifNoneMatch.contains(etag)) {
            Response notModified = newFixedLengthResponse(
                    Response.Status.NOT_MODIFIED, "font/ttf", "");
            notModified.addHeader("ETag", etag);
            notModified.addHeader("Cache-Control", cacheControl);
            return notModified;
        }
        Response response = newFixedLengthResponse(
                Response.Status.OK, "font/ttf",
                new ByteArrayInputStream(font.data), font.data.length);
        response.addHeader("ETag", etag);
        response.addHeader("Cache-Control", cacheControl);
        return response;
    }

    /** @return the active font, or null when even the bundled fallback cannot be read. */
    private FontData loadFont() {
        String uriString = SpUtils.getInstance(ctx).getCustomFontUri();
        String source;
        String displayName = "roboto";
        if (TextUtils.isEmpty(uriString)) {
            source = "asset:roboto.ttf";
        } else {
            try {
                String name = BookStorage.getDisplayName(ctx, Uri.parse(uriString));
                if (!TextUtils.isEmpty(name)) {
                    displayName = name;
                }
            } catch (Throwable ignored) {
            }
            long length = -1;
            try {
                length = BookStorage.getLength(ctx, Uri.parse(uriString));
            } catch (Throwable ignored) {
            }
            // The length invalidates the cache when the user replaces the font file in place.
            source = "saf:" + uriString + ":" + length + ":" + displayName;
        }
        FontData cached = fontCache;
        if (cached != null && source.equals(fontCacheSource)) {
            return cached;
        }
        synchronized (this) {
            if (fontCache != null && source.equals(fontCacheSource)) {
                return fontCache;
            }
            byte[] data = null;
            if (!TextUtils.isEmpty(uriString)) {
                try (InputStream is = BookStorage.openInputStream(ctx, Uri.parse(uriString))) {
                    data = readAll(is);
                } catch (Throwable t) {
                    Log.w(TAG, "Cannot read the selected font, using the bundled fallback", t);
                }
            }
            if (data == null || data.length == 0) {
                source = "asset:roboto.ttf";
                displayName = "roboto";
                try (InputStream is = assets.open("roboto.ttf")) {
                    data = readAll(is);
                } catch (IOException e) {
                    Log.e(TAG, "Bundled font roboto.ttf is missing", e);
                    return null;
                }
            }
            FontData loaded = new FontData(data, displayName);
            fontCacheSource = source;
            fontCache = loaded;
            return loaded;
        }
    }

    private static final class FontData {
        final byte[] data;
        final String version;
        final String key;

        FontData(byte[] data, String displayName) {
            this.data = data;
            CRC32 crc = new CRC32();
            crc.update(data);
            this.version = String.format(Locale.US, "%08x%08x", crc.getValue(), data.length);
            this.key = safeFontName(displayName) + "-" + this.version + ".ttf";
        }

        /** URL-safe file name part for the font, e.g. "LXGWWenKai" or "font". */
        private static String safeFontName(String displayName) {
            String base = displayName == null ? "" : displayName.trim();
            int dot = base.lastIndexOf('.');
            if (dot > 0) {
                base = base.substring(0, dot);
            }
            StringBuilder builder = new StringBuilder();
            for (int i = 0; i < base.length() && builder.length() < 40; i++) {
                char c = base.charAt(i);
                if ((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z')
                        || (c >= '0' && c <= '9') || c == '_' || c == '-') {
                    builder.append(c);
                }
            }
            return builder.length() == 0 ? "font" : builder.toString();
        }
    }

    private Response serveExtractedFile(DBUtils.BookEntry entry, String relative) {
        String decoded = decodePath(relative);
        if (decoded == null || decoded.contains("..")) {
            return notFound();
        }
        File base = EpubUtils.getExtractDir(entry.getUUID());
        File target = new File(base, decoded);
        try {
            String basePath = base.getCanonicalPath();
            String targetPath = target.getCanonicalPath();
            if (!targetPath.startsWith(basePath + File.separator) && !targetPath.equals(basePath)) {
                return notFound();
            }
            if (!target.isFile()) {
                return notFound();
            }
            byte[] data = readFile(target);
            Response response = newFixedLengthResponse(
                    Response.Status.OK, mimeTypeOf(target.getName()),
                    new ByteArrayInputStream(data), data.length);
            response.addHeader("Cache-Control", "max-age=3600");
            return response;
        } catch (IOException e) {
            return notFound();
        }
    }

    // ------------------------------------------------------------------ helpers

    private DBUtils.BookEntry findBook(String uuid) {
        if (uuid == null || uuid.isEmpty()) {
            return null;
        }
        List<DBUtils.BookEntry> entries = DBUtils.queryBooks("uuid = ?", uuid);
        return entries.isEmpty() ? null : entries.get(0);
    }

    private void ensureExtracted(DBUtils.BookEntry entry) throws IOException {
        if (EpubUtils.isExtracted(entry.getUUID())) {
            return;
        }
        Object lock;
        synchronized (extractLocks) {
            lock = extractLocks.get(entry.getUUID());
            if (lock == null) {
                lock = new Object();
                extractLocks.put(entry.getUUID(), lock);
            }
        }
        synchronized (lock) {
            if (EpubUtils.isExtracted(entry.getUUID())) {
                return;
            }
            File target = EpubUtils.getExtractDir(entry.getUUID());
            EpubUtils.extractBookSync(ctx, entry, target.getAbsolutePath(), null);
        }
    }

    private ServerPrefs.TokenRecord authenticate(IHTTPSession session) {
        return auth.validate(WebAuth.readCookie(headerValue(session, "cookie")));
    }

    private Map<String, Object> accountInfo() {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("username", prefs.getUsername());
        data.put("device", deviceName());
        return data;
    }

    private Map<String, Object> bookToJson(DBUtils.BookEntry entry) {
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("uuid", entry.getUUID());
        item.put("name", entry.getDisplayName());
        item.put("completed", entry.getType() == DBUtils.BookEntry.TYPE_BOOK_COMPLETE);
        item.put("lastOpen", entry.getLastOpenTime());
        item.put("folder", entry.getParentUUID());
        item.put("cover", "/api/cover/" + entry.getUUID());
        item.put("open", "/api/open/" + entry.getUUID());
        return item;
    }

    public static String deviceName() {
        String manufacturer = Build.MANUFACTURER == null ? "" : Build.MANUFACTURER.trim();
        String model = Build.MODEL == null ? "" : Build.MODEL.trim();
        if (manufacturer.isEmpty()) {
            return model;
        }
        if (model.toLowerCase(Locale.US).startsWith(manufacturer.toLowerCase(Locale.US))) {
            return model;
        }
        return manufacturer + " " + model;
    }

    private JsonObject readJson(IHTTPSession session) {
        Map<String, String> files = new HashMap<>();
        try {
            session.parseBody(files);
        } catch (Exception e) {
            return new JsonObject();
        }
        String body = files.get("postData");
        if (body == null || body.trim().isEmpty()) {
            return new JsonObject();
        }
        try {
            JsonElement element = JsonParser.parseString(body);
            return element.isJsonObject() ? element.getAsJsonObject() : new JsonObject();
        } catch (Exception e) {
            return new JsonObject();
        }
    }

    private static String stringValue(JsonObject object, String key) {
        if (object == null || !object.has(key) || object.get(key).isJsonNull()) {
            return "";
        }
        try {
            return object.get(key).getAsString();
        } catch (Exception e) {
            return "";
        }
    }

    private static String headerValue(IHTTPSession session, String name) {
        Map<String, String> headers = session.getHeaders();
        if (headers == null) {
            return null;
        }
        String value = headers.get(name);
        if (value == null) {
            value = headers.get(name.toLowerCase(Locale.US));
        }
        return value;
    }

    private static int parseSlot(String value) {
        try {
            return Integer.parseInt(value.trim());
        } catch (Exception e) {
            return -1;
        }
    }

    private Map<String, Object> envelope(int code, String msg, Object data) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("code", code);
        result.put("msg", msg);
        if (data != null) {
            result.put("data", data);
        }
        return result;
    }

    private Response json(Object value) {
        return newFixedLengthResponse(
                Response.Status.OK, "application/json; charset=utf-8", gson.toJson(value));
    }

    /**
     * Bridges the reader iframe's {@code reportMessage(type, content)} calls to the parent
     * reader page (same origin).
     *
     * <p>This is the web-desktop variant of the script the phone app intercepts at the same
     * URL: the app serves an empty body (the reader keeps its nine-grid tap zones and moves
     * pages by tapping the left/right regions), while the browser switches those zones off
     * here and pages with the mouse wheel or the side buttons instead.
     */
    private Response reportModeScript() {
        String script = "window.EPUBIUM_WEB_READER=true;"
                + "window.EPUBIUM_CLICK_REGIONS=false;"
                + "window.reportMessage=function(type,content){"
                + "try{parent.reportMessage(type,content);}"
                + "catch(e){console.log('<::'+type+':'+content);}};";
        return newFixedLengthResponse(
                Response.Status.OK, "application/javascript; charset=utf-8", script);
    }

    private Response text(Response.IStatus status, String body) {
        return newFixedLengthResponse(status, "text/plain; charset=utf-8", body);
    }

    private Response notFound() {
        return newFixedLengthResponse(
                Response.Status.NOT_FOUND, "text/plain; charset=utf-8", "404 Not Found");
    }

    private Response redirect(String location) {
        Response response = newFixedLengthResponse(
                Response.Status.TEMPORARY_REDIRECT, "text/html; charset=utf-8",
                "<a href=\"" + location + "\">Continue</a>");
        response.addHeader("Location", location);
        return response;
    }

    private String mimeTypeOf(String path) {
        int dot = path.lastIndexOf('.');
        if (dot < 0) {
            return "application/octet-stream";
        }
        String extension = path.substring(dot + 1).toLowerCase(Locale.US);
        String mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension);
        if (mime == null) {
            if (extension.equals("js")) {
                return "application/javascript";
            }
            if (extension.equals("mjs")) {
                return "application/javascript";
            }
            if (extension.equals("ttf")) {
                return "font/ttf";
            }
            if (extension.equals("woff")) {
                return "font/woff";
            }
            if (extension.equals("woff2")) {
                return "font/woff2";
            }
            if (extension.equals("xhtml")) {
                return "application/xhtml+xml";
            }
            if (extension.equals("opf")) {
                return "application/oebps-package+xml";
            }
            return "application/octet-stream";
        }
        if (mime.startsWith("text/")) {
            return mime + "; charset=utf-8";
        }
        return mime;
    }

    /** Rejects path traversal in asset paths (assets are packaged, so this is a sanity check). */
    private static String normalizeAssetPath(String assetPath) {
        if (assetPath == null || assetPath.isEmpty()) {
            return null;
        }
        String value = assetPath;
        while (value.startsWith("/")) {
            value = value.substring(1);
        }
        if (value.contains("..") || value.contains("\\")) {
            return null;
        }
        return value;
    }

    private static String decodePath(String path) {
        try {
            return Uri.decode(path);
        } catch (Exception e) {
            return null;
        }
    }

    private static byte[] readAll(InputStream is) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int read;
        while ((read = is.read(buffer)) > 0) {
            output.write(buffer, 0, read);
        }
        return output.toByteArray();
    }

    private static byte[] readFile(File file) throws IOException {
        try (InputStream is = new FileInputStream(file)) {
            return readAll(is);
        }
    }

    private static void sleepQuietly(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
