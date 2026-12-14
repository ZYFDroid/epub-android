package com.zyfdroid.epub.utils;

import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.UriPermission;
import android.database.Cursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.DocumentsContract;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * Access layer for the book library, which lives in a folder the user picked through the Storage
 * Access Framework (SAF) instead of a hard coded path on the external storage.
 *
 * <p>Reading the tree one {@code DocumentFile} at a time is slow: every {@code DocumentFile}
 * operation is a separate content query. {@link #listChildren(Context, Uri)} therefore asks the
 * provider for all children of a directory with a single query and builds the child document URIs
 * locally, which is what makes scanning a large library bearable.
 *
 * <p>The database stores virtual paths under {@link #VIRTUAL_ROOT}.  The {@code content://}
 * document uri is derived from the selected library root only when a file is opened, which keeps
 * the stored data independent of the provider's uri format.
 */
public final class BookStorage {

    private static final String TAG = "BookStorage";

    /** Folder under the library root that holds custom reading fonts. */
    public static final String FONT_FOLDER = ".font";

    /** Prefix of the virtual path stored in the database; the SAF uri is derived at runtime. */
    public static final String VIRTUAL_ROOT = "/mnt/books";

    private BookStorage() {
    }

    public static boolean isConfigured(Context ctx) {
        String treeUri = SpUtils.getInstance(ctx).getLibraryTreeUri();
        if (treeUri == null || treeUri.isEmpty()) {
            return false;
        }
        return hasReadPermission(ctx, Uri.parse(treeUri));
    }

    public static boolean hasReadPermission(Context ctx, Uri treeUri) {
        if (treeUri == null) {
            return false;
        }
        try {
            for (UriPermission permission : ctx.getContentResolver().getPersistedUriPermissions()) {
                if (permission.isReadPermission() && permission.getUri().equals(treeUri)) {
                    return true;
                }
            }
        } catch (Exception e) {
            Log.w(TAG, "Cannot read persisted uri permissions", e);
        }
        return false;
    }

    /** Persists the access granted by the folder picker. Write access is best effort. */
    public static void persistPermissions(Context ctx, @NonNull Uri treeUri) {
        ContentResolver resolver = ctx.getContentResolver();
        int readWrite = Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION;
        try {
            resolver.takePersistableUriPermission(treeUri, readWrite);
        } catch (SecurityException e) {
            resolver.takePersistableUriPermission(treeUri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
        }
    }

    /** The document uri of the library root, or {@code null} when no library was chosen. */
    @Nullable
    public static Uri getRootDocumentUri(Context ctx) {
        String treeUri = SpUtils.getInstance(ctx).getLibraryTreeUri();
        if (treeUri == null || treeUri.isEmpty()) {
            return null;
        }
        return rootDocumentUri(Uri.parse(treeUri));
    }

    public static Uri rootDocumentUri(@NonNull Uri treeUri) {
        return DocumentsContract.buildDocumentUriUsingTree(
                treeUri, DocumentsContract.getTreeDocumentId(treeUri));
    }

    /**
     * Converts the virtual path kept in the database to the SAF document uri used to open it.
     * The SAF uri is the root document uri plus the percent-encoded relative path, the same
     * representation as the validated backup-ftp-server / NightPlayer implementations.
     */
    @Nullable
    public static Uri toDocumentUri(Context ctx, @Nullable String virtualPath) {
        if (virtualPath == null) {
            return null;
        }
        Uri root = getRootDocumentUri(ctx);
        if (root == null) {
            return null;
        }
        if (VIRTUAL_ROOT.equals(virtualPath) || (VIRTUAL_ROOT + "/").equals(virtualPath)) {
            return root;
        }
        if (!virtualPath.startsWith(VIRTUAL_ROOT + "/")) {
            return null;
        }
        String relative = virtualPath.substring(VIRTUAL_ROOT.length() + 1);
        if (relative.endsWith("/")) {
            relative = relative.substring(0, relative.length() - 1);
        }
        if (relative.isEmpty()) {
            return root;
        }
        String base = root.toString();
        if (!base.endsWith("%2F") && !base.endsWith("%2f")) {
            base += "%2F";
        }
        base += Uri.encode(relative);
        if (base.endsWith("%2F") || base.endsWith("%2f")) {
            base = base.substring(0, base.length() - 3);
        }
        return Uri.parse(base);
    }

    /**
     * Converts a SAF document uri below the library root back to the stored virtual path.
     * Returns {@code null} when the uri does not belong to the currently selected library.
     */
    @Nullable
    public static String toVirtualPath(Context ctx, @Nullable String documentUri) {
        if (documentUri == null) {
            return null;
        }
        Uri root = getRootDocumentUri(ctx);
        if (root == null) {
            return null;
        }
        String rootString = root.toString();
        if (documentUri.equals(rootString)) {
            return VIRTUAL_ROOT;
        }
        if (!documentUri.startsWith(rootString)) {
            return null;
        }
        String suffix = documentUri.substring(rootString.length());
        if (suffix.startsWith("%2F") || suffix.startsWith("%2f")) {
            suffix = suffix.substring(3);
        }
        String decoded = Uri.decode(suffix);
        if (decoded.isEmpty()) {
            return VIRTUAL_ROOT;
        }
        if (!decoded.startsWith("/")) {
            decoded = "/" + decoded;
        }
        return VIRTUAL_ROOT + decoded;
    }

    /** Appends one child name to a virtual directory path. */
    public static String joinVirtualPath(String parent, String name) {
        if (parent == null || parent.isEmpty()
                || VIRTUAL_ROOT.equals(parent) || (VIRTUAL_ROOT + "/").equals(parent)) {
            return VIRTUAL_ROOT + "/" + name;
        }
        if (parent.endsWith("/")) {
            parent = parent.substring(0, parent.length() - 1);
        }
        return parent + "/" + name;
    }

    /** The final name component of a virtual path, without opening or querying any document. */
    public static String virtualFileName(@Nullable String virtualPath) {
        if (virtualPath == null || VIRTUAL_ROOT.equals(virtualPath)
                || (VIRTUAL_ROOT + "/").equals(virtualPath)) {
            return "";
        }
        int slash = virtualPath.lastIndexOf('/');
        return slash >= 0 ? virtualPath.substring(slash + 1) : virtualPath;
    }

    /**
     * Lists the direct children of a directory with a single query.
     *
     * @param dirUri directory document uri (the root uri returned by {@link #getRootDocumentUri})
     * @return the children, or {@code null} when the provider failed to answer (for example when
     * the permission was revoked). Callers must not treat a failure as an empty directory.
     */
    @Nullable
    public static List<Doc> listChildrenOrNull(Context ctx, @NonNull Uri dirUri) {
        List<Doc> children = new ArrayList<>();
        Uri childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(
                dirUri, DocumentsContract.getDocumentId(dirUri));
        String[] projection = {
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE,
                DocumentsContract.Document.COLUMN_LAST_MODIFIED
        };
        Cursor cursor = null;
        try {
            cursor = ctx.getContentResolver().query(childrenUri, projection, null, null, null);
            if (cursor != null) {
                while (cursor.moveToNext()) {
                    String documentId = cursor.getString(0);
                    String displayName = cursor.getString(1);
                    String mimeType = cursor.getString(2);
                    long lastModified = cursor.isNull(3) ? 0L : cursor.getLong(3);
                    children.add(new Doc(
                            DocumentsContract.buildDocumentUriUsingTree(dirUri, documentId),
                            displayName == null ? "" : displayName,
                            DocumentsContract.Document.MIME_TYPE_DIR.equals(mimeType),
                            lastModified));
                }
            }
        } catch (Exception e) {
            Log.w(TAG, "Cannot list children of " + dirUri, e);
            return null;
        } finally {
            if (cursor != null) {
                cursor.close();
            }
        }
        return children;
    }

    @NonNull
    public static List<Doc> listChildren(Context ctx, @NonNull Uri dirUri) {
        List<Doc> children = listChildrenOrNull(ctx, dirUri);
        return children == null ? new ArrayList<Doc>() : children;
    }

    @Nullable
    public static Uri findChild(Context ctx, @NonNull Uri dirUri, String name) {
        Doc child = findChildDoc(ctx, dirUri, name);
        return child == null ? null : child.getUri();
    }

    @Nullable
    public static Doc findChildDoc(Context ctx, @NonNull Uri dirUri, String name) {
        for (Doc child : listChildren(ctx, dirUri)) {
            if (child.getName().equals(name)) {
                return child;
            }
        }
        return null;
    }

    public static String getDisplayName(Context ctx, @NonNull Uri documentUri) {
        Cursor cursor = null;
        try {
            cursor = ctx.getContentResolver().query(
                    documentUri,
                    new String[]{DocumentsContract.Document.COLUMN_DISPLAY_NAME},
                    null, null, null);
            if (cursor != null && cursor.moveToFirst()) {
                return cursor.getString(0);
            }
        } catch (Exception e) {
            Log.w(TAG, "Cannot read display name of " + documentUri, e);
        } finally {
            if (cursor != null) {
                cursor.close();
            }
        }
        return "";
    }

    public static boolean exists(Context ctx, @NonNull Uri documentUri) {
        Cursor cursor = null;
        try {
            cursor = ctx.getContentResolver().query(
                    documentUri,
                    new String[]{DocumentsContract.Document.COLUMN_DOCUMENT_ID},
                    null, null, null);
            return cursor != null && cursor.moveToFirst();
        } catch (Exception e) {
            return false;
        } finally {
            if (cursor != null) {
                cursor.close();
            }
        }
    }

    /** Length of a document in bytes, or a negative value when the provider cannot tell. */
    public static long getLength(Context ctx, @NonNull Uri documentUri) {
        ParcelFileDescriptor descriptor = null;
        try {
            descriptor = ctx.getContentResolver().openFileDescriptor(documentUri, "r");
            return descriptor == null ? -1L : descriptor.getStatSize();
        } catch (Exception e) {
            return -1L;
        } finally {
            if (descriptor != null) {
                try {
                    descriptor.close();
                } catch (IOException ignored) {
                    // Nothing to do.
                }
            }
        }
    }

    public static InputStream openInputStream(Context ctx, @NonNull Uri documentUri)
            throws FileNotFoundException {
        InputStream stream = ctx.getContentResolver().openInputStream(documentUri);
        if (stream == null) {
            throw new FileNotFoundException(documentUri.toString());
        }
        return stream;
    }

    public static OutputStream openOutputStream(Context ctx, @NonNull Uri documentUri)
            throws FileNotFoundException {
        OutputStream stream = ctx.getContentResolver().openOutputStream(documentUri, "wt");
        if (stream == null) {
            throw new FileNotFoundException(documentUri.toString());
        }
        return stream;
    }

    /** Creates a document in the given directory and returns its uri. */
    public static Uri createFile(Context ctx, @NonNull Uri dirUri, String mimeType, String name)
            throws IOException {
        Uri created = DocumentsContract.createDocument(
                ctx.getContentResolver(), dirUri, mimeType, name);
        if (created == null) {
            throw new IOException("Cannot create " + name + " in " + dirUri);
        }
        return created;
    }

    /** One child of a directory, as reported by a single bulk query. */
    public static final class Doc {
        private final Uri uri;
        private final String name;
        private final boolean directory;
        private final long lastModified;

        Doc(Uri uri, String name, boolean directory, long lastModified) {
            this.uri = uri;
            this.name = name;
            this.directory = directory;
            this.lastModified = lastModified;
        }

        public Uri getUri() {
            return uri;
        }

        public String getName() {
            return name;
        }

        public boolean isDirectory() {
            return directory;
        }

        public long getLastModified() {
            return lastModified;
        }
    }
}
