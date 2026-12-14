package com.zyfdroid.epub.utils;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.AsyncTask;
import android.util.Log;

import com.zy.myapplication.epub.BookModel;
import com.zy.myapplication.epub.ReadEpubHeadInfo;
import com.zyfdroid.epub.R;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Created by ZYFDroid on 2020-06-18.
 */

public class BookScanner {

    public static final String TAG="ScanBook";

    private static final int PROGRESS_UPDATE_INTERVAL = 8;

    private static class TempBookInfo{
        String title;
        Bitmap cover;

        public TempBookInfo(String title, Bitmap cover) {
            this.title = title;
            this.cover = cover;
        }
    }

    /** One epub file found while walking the library tree. */
    private static class ScannedBook{
        final Uri uri;
        final String name;
        final String parentUuid;
        final long lastModified;
        final String virtualPath;

        ScannedBook(Uri uri, String name, String parentUuid, long lastModified,
                    String virtualPath) {
            this.uri = uri;
            this.name = name;
            this.parentUuid = parentUuid;
            this.lastModified = lastModified;
            this.virtualPath = virtualPath;
        }
    }

    /** A directory that still has to be listed. */
    private static class DirectoryTask{
        final Uri uri;
        final String uuid;
        final String virtualPath;

        DirectoryTask(Uri uri, String uuid, String virtualPath) {
            this.uri = uri;
            this.uuid = uuid;
            this.virtualPath = virtualPath;
        }
    }

    public interface OnBookFinished{
        void onFinish();
    }

    private static boolean isEpubFile(String name){
        return name.toLowerCase().endsWith(".epub");
    }

    private static TempBookInfo readBookInfo(Context ctx, ScannedBook book){
        Log.i(TAG, "Reading " + book.uri);
        String fileName = book.name;
        String title = null;
        Bitmap cover = null;
        try {
            BookModel model = ReadEpubHeadInfo.getePubBook(ctx, book.uri, fileName);
            if(model != null){
                String name = model.getName();
                if(name == null || name.isEmpty()){
                    name = fileName;
                }
                String author = model.getAuthor();
                title = (author == null || author.isEmpty()) ? name : name + " - " + author;
                try {
                    if(model.getCover() != null){
                        cover = BitmapFactory.decodeFile(model.getCover());
                    }
                } catch (Exception ex){
                    ex.printStackTrace();
                }
                if(cover == null){
                    cover = EpubUtils.makeCoverImage(author == null ? name : name + "\r\n" + author);
                }
            }
        } catch (Exception e) {
            e.printStackTrace();
        }
        if(cover == null){
            cover = EpubUtils.makeCoverImage(fileName);
        }
        if(title == null){
            title = fileName;
        }
        return new TempBookInfo(title, cover);
    }

    /**
     * Walks the library folder and refreshes the database.
     *
     * <p>The walk is a breadth first traversal over content uris. Every directory is listed with a
     * single bulk query (see {@link BookStorage#listChildren}) instead of one query per child,
     * which is the difference between a scan that takes seconds and one that takes minutes on a big
     * library.
     *
     * @param fullscan when true the database is rebuilt from scratch instead of incrementally
     *                 refreshed
     */
    public static void scanBooks(final Context ctx, final OnBookFinished finishListener, final boolean fullscan){
        final Uri rootUri = BookStorage.getRootDocumentUri(ctx);
        if(rootUri == null){
            Log.e(TAG, "No library folder configured");
            if(finishListener != null){
                finishListener.onFinish();
            }
            return;
        }
        ReadEpubHeadInfo.setCachePath(ctx);
        new ScanTask(ctx, rootUri, finishListener, fullscan).execute();
    }

    private static class ScanTask extends AsyncTask<Void, String, String> {

        private final Context ctx;
        private final Uri rootUri;
        private final OnBookFinished finishListener;
        private final boolean fullscan;

        private final List<DBUtils.BookEntry> newFolderEntries = new ArrayList<>();
        private final List<DBUtils.BookEntry> newBookEntries = new ArrayList<>();
        private final Set<String> scannedBookPaths = new HashSet<>();
        private final Set<String> unreadableFolderUuids = new HashSet<>();
        private final Map<String, String> folderUuidByPath = new HashMap<>();
        private final Map<String, ScannedBook> scannedBookByPath = new HashMap<>();

        private int scannedFolders = 0;
        private int scannedBooks = 0;

        CinematicProgressDialog pdd;

        ScanTask(Context ctx, Uri rootUri, OnBookFinished finishListener, boolean fullscan) {
            this.ctx = ctx;
            this.rootUri = rootUri;
            this.finishListener = finishListener;
            this.fullscan = fullscan;
        }

        private void delay(int mill){
            try {
                Thread.sleep(mill);
            } catch (InterruptedException e) {
                e.printStackTrace();
            }
        }

        @Override
        protected void onPreExecute() {
            pdd = new CinematicProgressDialog(ctx);
            CinematicProgressDialog.setPromptWin(pdd);
            pdd.show();
            pdd.setCanceledOnTouchOutside(false);
            CinematicProgressDialog.setPromptWin(pdd);
        }

        @Override
        protected String doInBackground(Void... voids) {
            try {
                if(!fullscan){
                    for (DBUtils.BookEntry entry : DBUtils.queryBooks("type=?", String.valueOf(DBUtils.BookEntry.TYPE_FOLDER))) {
                        folderUuidByPath.put(entry.getPath(), entry.getUUID());
                    }
                }
                folderUuidByPath.put(BookStorage.VIRTUAL_ROOT, DBUtils.BookEntry.ROOT_UUID);

                pdd.setProgress(0, 1);
                publishProgress(ctx.getString(R.string.scan_rescure_dictionary));
                List<ScannedBook> foundBooks = walkTree();
                if(fullscan){
                    // Only drop the old library once the tree was walked successfully, so a broken
                    // permission can never wipe the database.
                    DBUtils.clearLibrary();
                }

                pdd.setProgress(1, 1);
                publishProgress(ctx.getString(R.string.scan_found, scannedBooks, scannedFolders));
                delay(300);

                List<ScannedBook> newBooks = filterNewBooks(foundBooks);
                publishProgress(ctx.getString(R.string.scan_going_to_add, newBooks.size()));

                pdd.setProgress(0, 1);
                delay(200);
                publishProgress(ctx.getString(R.string.scan_begin_adding));

                for (int i = 0; i < newBooks.size(); i++) {
                    pdd.setProgress(i, newBooks.size());
                    publishProgress(ctx.getString(R.string.scan_add_progress, i + 1, newBooks.size()));
                    importBook(newBooks.get(i));
                    if(i % 30 == 0){
                        System.gc();
                    }
                }

                // Books scanned while their metadata could not be read keep the file name as their
                // title; retry them now that the reader is fixed.
                refreshBrokenMetadata();

                pdd.setProgress(1, 1);
                publishProgress(ctx.getString(R.string.scan_save_to_database));
                delay(300);

                DBUtils.InsertBooks(newFolderEntries);
                DBUtils.InsertBooks(newBookEntries);

                publishProgress(ctx.getString(R.string.scan_removed));
                delay(300);
                int removed = cleanDB();
                int removedFolders = cleanEmptyDir();
                while (removedFolders > 0){
                    removedFolders = cleanEmptyDir();
                }

                publishProgress(ctx.getString(R.string.scan_report, newBookEntries.size(), removed));
                delay(1500);
            } catch (Exception ex){
                ex.printStackTrace();
                publishProgress(ctx.getString(R.string.scan_error) + ex.getMessage());
                delay(1500);
            }
            return "";
        }

        /** Lists the whole tree and returns every epub file that was found. */
        private List<ScannedBook> walkTree() throws IOException {
            List<ScannedBook> books = new ArrayList<>();
            Deque<DirectoryTask> queue = new ArrayDeque<>();
            queue.add(new DirectoryTask(rootUri, DBUtils.BookEntry.ROOT_UUID,
                    BookStorage.VIRTUAL_ROOT));
            while (!queue.isEmpty()){
                DirectoryTask task = queue.poll();
                List<BookStorage.Doc> children = BookStorage.listChildrenOrNull(ctx, task.uri);
                if(children == null){
                    if(task.uri.equals(rootUri)){
                        // The whole tree is unreadable, abort instead of deleting the library.
                        throw new IOException("Cannot read the library folder");
                    }
                    Log.w(TAG, "Skipping unreadable folder " + task.uri);
                    unreadableFolderUuids.add(task.uuid);
                    continue;
                }
                for (BookStorage.Doc child : children) {
                    if(child.getName().startsWith(".")){
                        continue;
                    }
                    if(child.isDirectory()){
                        String folderPath = BookStorage.joinVirtualPath(task.virtualPath,
                                child.getName());
                        String folderUuid = folderUuidByPath.get(folderPath);
                        if(folderUuid == null){
                            DBUtils.BookEntry folderEntry = DBUtils.BookEntry.createFolder(
                                    task.uuid, child.getName(), folderPath,
                                    child.getUri().toString());
                            folderUuid = folderEntry.getUUID();
                            folderUuidByPath.put(folderPath, folderUuid);
                            newFolderEntries.add(folderEntry);
                        }
                        queue.add(new DirectoryTask(child.getUri(), folderUuid, folderPath));
                    }
                    else if(isEpubFile(child.getName())){
                        String bookPath = BookStorage.joinVirtualPath(task.virtualPath,
                                child.getName());
                        scannedBooks++;
                        scannedBookPaths.add(bookPath);
                        ScannedBook scannedBook = new ScannedBook(child.getUri(), child.getName(),
                                task.uuid, child.getLastModified(), bookPath);
                        scannedBookByPath.put(bookPath, scannedBook);
                        books.add(scannedBook);
                    }
                }
                scannedFolders++;
                // Report how many book files have been walked so far, the user asked for it and it
                // is also the only feedback available while the provider is slow.
                if(scannedFolders == 1 || queue.isEmpty() || scannedFolders % PROGRESS_UPDATE_INTERVAL == 0){
                    publishProgress(ctx.getString(R.string.scan_progress, scannedFolders, scannedBooks));
                    pdd.setProgress(scannedFolders, scannedFolders + queue.size());
                }
            }
            if(scannedFolders > 0){
                publishProgress(ctx.getString(R.string.scan_progress, scannedFolders, scannedBooks));
            }
            return books;
        }

        /** Drops the books that are already known to the database. */
        private List<ScannedBook> filterNewBooks(List<ScannedBook> foundBooks){
            Set<String> knownPaths = new HashSet<>();
            List<DBUtils.BookEntry> booksInDb = DBUtils.queryBooks("type=? or type=?",
                    String.valueOf(DBUtils.BookEntry.TYPE_BOOK),
                    String.valueOf(DBUtils.BookEntry.TYPE_BOOK_COMPLETE));
            for (DBUtils.BookEntry entry : booksInDb) {
                knownPaths.add(entry.getPath());
            }
            List<ScannedBook> result = new ArrayList<>();
            for (ScannedBook book : foundBooks) {
                if(!knownPaths.contains(book.virtualPath)){
                    result.add(book);
                }
            }
            return result;
        }

        private void importBook(ScannedBook book){
            try {
                TempBookInfo readinfo = readBookInfo(ctx, book);
                DBUtils.BookEntry entry = DBUtils.BookEntry.createBook(book.parentUuid,
                        readinfo.title, book.virtualPath, book.uri.toString());
                entry.lastOpenTime = book.lastModified;
                File coverFile = EpubUtils.getBookCoverFile(entry);
                if(coverFile.exists()){coverFile.delete();}
                coverFile.createNewFile();
                try (FileOutputStream os = new FileOutputStream(coverFile)) {
                    readinfo.cover.compress(Bitmap.CompressFormat.JPEG, 95, os);
                }
                readinfo.cover.recycle();
                newBookEntries.add(entry);
            } catch (Exception ex) {
                ex.printStackTrace();
            }
        }

        /** Re-reads the metadata of books that still show a file name as their title. */
        private void refreshBrokenMetadata(){
            List<DBUtils.BookEntry> broken = new ArrayList<>();
            for (DBUtils.BookEntry be : DBUtils.queryBooks("type=? or type=?",
                    String.valueOf(DBUtils.BookEntry.TYPE_BOOK),
                    String.valueOf(DBUtils.BookEntry.TYPE_BOOK_COMPLETE))) {
                String name = be.getDisplayName();
                if(name != null && name.toLowerCase().endsWith(".epub")
                        && scannedBookByPath.containsKey(be.getPath())){
                    broken.add(be);
                }
            }
            if(broken.isEmpty()){
                return;
            }
            publishProgress(ctx.getString(R.string.scan_refreshing, broken.size()));
            pdd.setProgress(0, broken.size());
            for (int i = 0; i < broken.size(); i++) {
                pdd.setProgress(i + 1, broken.size());
                publishProgress(ctx.getString(R.string.scan_refreshing_progress, i + 1, broken.size()));
                refreshBook(broken.get(i));
            }
        }

        private void refreshBook(DBUtils.BookEntry be){
            ScannedBook scannedBook = scannedBookByPath.get(be.getPath());
            if(scannedBook == null){
                return;
            }
            try {
                TempBookInfo readinfo = readBookInfo(ctx, scannedBook);
                DBUtils.execSql("update library set display_name=? where uuid=?", readinfo.title, be.getUUID());
                File coverFile = EpubUtils.getBookCoverFile(be);
                if(coverFile.exists()){coverFile.delete();}
                coverFile.createNewFile();
                try (FileOutputStream os = new FileOutputStream(coverFile)) {
                    readinfo.cover.compress(Bitmap.CompressFormat.JPEG, 95, os);
                }
                readinfo.cover.recycle();
            } catch (Exception ex) {
                ex.printStackTrace();
            }
        }

        /** Deletes books that are no longer part of the library, using the paths collected above. */
        private int cleanDB(){
            int deleted = 0;
            List<String> deletionUUIDs = new ArrayList<>();
            List<String> deletionIDs = new ArrayList<>();
            Set<String> completedPaths = new HashSet<>();
            for (DBUtils.BookEntry bk : DBUtils.queryBooks("type=?", String.valueOf(DBUtils.BookEntry.TYPE_BOOK_COMPLETE))) {
                completedPaths.add(bk.getPath());
            }
            for (DBUtils.BookEntry bk : DBUtils.queryBooks("1=1")) {
                if(bk.getType() == DBUtils.BookEntry.TYPE_BOOK) {
                    if(unreadableFolderUuids.contains(bk.getParentUUID())){
                        // The folder could not be listed during this scan, keep its books.
                        continue;
                    }
                    if (!scannedBookPaths.contains(bk.getPath())){
                        deletionUUIDs.add(bk.getUUID());
                        deleted++;
                    }
                    else if(completedPaths.contains(bk.getPath())){
                        deletionIDs.add(bk.getUUID());
                    }
                }
            }
            for (String delete : deletionUUIDs) {
                DBUtils.execSql("delete from library where uuid=?",delete);
                File imgCover = EpubUtils.getBookCoverFile(delete);
                if(imgCover.exists()){
                    imgCover.delete();
                }
            }
            for (String delete : deletionIDs) {
                DBUtils.execSql("delete from library where type = 0 and uuid = ?",delete);
                deleted++;
            }
            return deleted;
        }

        /** Deletes folder entries that have no children left. */
        private int cleanEmptyDir(){
            int deleted = 0;
            List<String> deletionUUIDs = new ArrayList<>();
            for (DBUtils.BookEntry bk : DBUtils.queryBooks("type=?", String.valueOf(DBUtils.BookEntry.TYPE_FOLDER))) {
                if(bk.getUUID().equals(DBUtils.BookEntry.ROOT_UUID)){continue;}
                if(DBUtils.getCount("parent_uuid=?",bk.getUUID())==0){
                    deletionUUIDs.add(bk.getUUID());
                }
            }
            for (String delete : deletionUUIDs) {
                DBUtils.execSql("delete from library where uuid=?",delete);
                deleted++;
            }
            return deleted;
        }

        @Override
        protected void onProgressUpdate(String... values) {
            if(null != pdd){
                pdd.setMessage(values[0]);
            }
        }

        @Override
        protected void onPostExecute(String s) {
            pdd.dismiss();
            if(null != finishListener){finishListener.onFinish();}
        }
    }
}
