package com.zyfdroid.epub.utils;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.net.Uri;
import android.os.AsyncTask;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.util.Log;

import com.zy.myapplication.utils.FileUtils;
import com.zyfdroid.epub.R;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Created by ZYFDroid on 2020-06-18.
 */

public class EpubUtils {
    private static final String TAG = "EPUB";

    /**
     * Version of the extracted book cache. Bump it whenever the extraction changes in a way that
     * makes previously extracted books invalid (e.g. they were extracted with the streaming reader
     * that silently stopped on some epubs).
     */
    private static final int EXTRACT_CACHE_VERSION = 3;

    public static String cacheImagePath = null;
    public static String cacheBookPath = null;

    public static final String FLAG_EXTRACTED = "extracted.flag";

    public static void initFolders(Context ctx){
        File coverCache = new File(ctx.getFilesDir(),"cover");
        File bookCache = new File(ctx.getCacheDir(),"book");
        if(!coverCache.exists()){coverCache.mkdirs();}
        if(!bookCache.exists()){bookCache.mkdirs();}
        cacheImagePath = coverCache.getAbsolutePath();
        cacheBookPath = bookCache.getAbsolutePath();
        // Drop temporary book copies left over by a previous run.
        BookTempFile.clearCache(ctx);
        // Books extracted by an older version may be incomplete, extract them again.
        SpUtils sp = SpUtils.getInstance(ctx);
        if(sp.getExtractCacheVersion() < EXTRACT_CACHE_VERSION){
            FileUtils.deleteDir(bookCache);
            bookCache.mkdirs();
            sp.setExtractCacheVersion(EXTRACT_CACHE_VERSION);
        }
    }


    /** The jpeg file that caches the cover of the book with the given uuid. It may not exist. */
    public static File getBookCoverFile(String uuid){
        return new File(cacheImagePath, uuid + ".jpg");
    }

    /** The jpeg file that caches the cover of the given book. It may not exist. */
    public static File getBookCoverFile(DBUtils.BookEntry entry){
        return getBookCoverFile(entry.getUUID());
    }

    /** Drops every cached cover, used when the library folder is changed. */
    public static void clearCoverCache(){
        if(cacheImagePath == null){
            return;
        }
        File[] files = new File(cacheImagePath).listFiles();
        if(files == null){
            return;
        }
        for (File file : files) {
            file.delete();
        }
    }

    /** Returns the cover file of the book, generating a placeholder cover when it is missing. */
    public static File ensureBookCover(DBUtils.BookEntry entry) throws IOException {
        File coverFile = getBookCoverFile(entry);
        if(coverFile.exists() && coverFile.length() > 0){
            return coverFile;
        }
        File parent = coverFile.getParentFile();
        if(parent != null && !parent.exists()){
            parent.mkdirs();
        }
        Bitmap bitmap = makeCoverImage(entry.getDisplayName());
        try (FileOutputStream os = new FileOutputStream(coverFile)) {
            bitmap.compress(Bitmap.CompressFormat.JPEG, 92, os);
        } finally {
            bitmap.recycle();
        }
        return coverFile;
    }

    /** The directory a book gets extracted into. */
    public static File getExtractDir(String uuid){
        return new File(cacheBookPath, uuid);
    }

    /** Whether the book was already extracted into its cache directory. */
    public static boolean isExtracted(String uuid){
        return new File(getExtractDir(uuid), FLAG_EXTRACTED).exists();
    }

    /** Called while a book is extracted; both arguments are entry counts. */
    public interface ExtractProgress {
        void onProgress(int done, int total);
    }

    /**
     * Extracts the book into {@code target} on the calling thread.
     *
     * <p>The epub is first copied out of SAF with {@link BookTempFile} and then opened with
     * {@link ZipFile}; see {@link BookTempFile} for why a streaming reader cannot be used.
     * Entry names are normalized by {@link ZipPathGuard} so entries such as
     * {@code OEBPS/../image.png} are still extracted inside the target directory.
     */
    public static void extractBookSync(Context ctx, DBUtils.BookEntry be, String target, ExtractProgress progress) throws IOException {
        ZipPathGuard.install();
        File tempFile = null;
        File targetDir = new File(target);
        if(!targetDir.exists() && !targetDir.mkdirs()){
            throw new IOException("Cannot create " + targetDir);
        }
        try {
            Uri documentUri = BookStorage.toDocumentUri(ctx, be.getPath());
            if (documentUri == null) {
                throw new IOException("Cannot resolve " + be.getPath());
            }
            tempFile = BookTempFile.copyToCache(ctx, documentUri);
            try (ZipFile zipFile = new ZipFile(tempFile)) {
                List<SafeZipEntry> entries = new ArrayList<>();
                Enumeration<? extends ZipEntry> enumeration = zipFile.entries();
                while (enumeration.hasMoreElements()) {
                    ZipEntry entry = enumeration.nextElement();
                    String safeName = ZipPathGuard.normalizeEntryName(entry.getName());
                    if(safeName == null){
                        Log.e(TAG,"Unsafe zip entry: "+entry.getName());
                        continue;
                    }
                    if(safeName.isEmpty()){
                        // Such an entry resolves to the archive root, e.g. "OEBPS/../".
                        continue;
                    }
                    entries.add(new SafeZipEntry(entry, safeName));
                }
                if(progress != null){
                    progress.onProgress(0, entries.size());
                }
                for (int i = 0; i < entries.size(); i++) {
                    if(progress != null){
                        progress.onProgress(i + 1, entries.size());
                    }
                    SafeZipEntry safeEntry = entries.get(i);
                    ZipEntry entry = safeEntry.entry;
                    File dest = new File(targetDir, safeEntry.name);
                    if(entry.isDirectory()){
                        dest.mkdirs();
                        continue;
                    }
                    File parent = dest.getParentFile();
                    if(parent != null && !parent.exists()){parent.mkdirs();}
                    try (InputStream is = zipFile.getInputStream(entry);
                         FileOutputStream os = new FileOutputStream(dest)) {
                        byte[] buffer = new byte[8192];
                        int len;
                        while ((len = is.read(buffer)) > 0) {
                            os.write(buffer, 0, len);
                        }
                    }
                }
            }
            File flag = new File(targetDir, FLAG_EXTRACTED);
            if(!flag.exists()){
                flag.createNewFile();
            }
        } finally {
            BookTempFile.delete(tempFile);
        }
    }

    /** A zip entry paired with its normalized, archive-root-relative destination path. */
    private static final class SafeZipEntry {
        final ZipEntry entry;
        final String name;

        SafeZipEntry(ZipEntry entry, String name) {
            this.entry = entry;
            this.name = name;
        }
    }

    public static Bitmap makeCoverImage(String title) {
        Bitmap bmp = Bitmap.createBitmap(150, 200, Bitmap.Config.RGB_565);
        Canvas g = new Canvas(bmp);
        Paint white = new Paint();
        white.setColor(Color.WHITE);
        white.setStyle(Paint.Style.FILL);
        g.drawRect(0, 0, bmp.getWidth(), bmp.getHeight(), white);
        TextPaint tp = new TextPaint();
        tp.setTextSize(20);
        tp.setTextAlign(Paint.Align.CENTER);
        tp.setColor(Color.BLACK);
        tp.setAntiAlias(true);
        g.translate(bmp.getWidth() / 2, bmp.getHeight() / 2.5f);
        StaticLayout staticLayout = new StaticLayout(title, tp, bmp.getWidth() - 10, Layout.Alignment.ALIGN_NORMAL, 1.0f, 0.0f, true);
        g.translate(0, -staticLayout.getHeight() / 2);
        staticLayout.draw(g);
        return bmp;
    }

    /**
     * Extracts the book into the cache directory so that the reader can serve its files to the
     * WebView.
     *
     * <p>The book is first copied out of the SAF document into a cache file, because the archive
     * must be opened with {@link ZipFile} (central directory based). A streaming
     * {@link java.util.zip.ZipInputStream} cannot be used: some epubs store uncompressed entries
     * with a data descriptor, and Android's streaming reader then silently stops after the first
     * entry instead of reporting an error, which leaves a half extracted book behind.
     */
    public static void ExtractBook(final Context ctx, DBUtils.BookEntry be, String destinationLocation,final BookLoadCallback callback){
        final String target = destinationLocation;
        new AsyncTask<Void, Void, Boolean>() {
            CinematicProgressDialog pdd;
            void delay(int mill){
                try {
                    Thread.sleep(mill);
                } catch (InterruptedException e) {
                    e.printStackTrace();
                }
            }
            @Override
            protected void onPreExecute() {
                super.onPreExecute();
                pdd = new CinematicProgressDialog(ctx);
                CinematicProgressDialog.setPromptWin(pdd);
                pdd.show();
                CinematicProgressDialog.setPromptWin(pdd);
            }

            @Override
            protected void onPostExecute(Boolean aBoolean) {
                super.onPostExecute(aBoolean);
                pdd.dismiss();
                callback.onResult(aBoolean);
            }

            @Override
            protected Boolean doInBackground(Void... voids) {
                try {
                    pdd.setMessage(ctx.getString(R.string.load_prepare));
                    pdd.setProgress(0, 1);
                    extractBookSync(ctx, be, target, new ExtractProgress() {
                        @Override
                        public void onProgress(int done, int total) {
                            pdd.setMessage(ctx.getString(R.string.load_loading));
                            pdd.setProgress(done, total);
                        }
                    });
                    return true;
                } catch (IOException | SecurityException e) {
                    e.printStackTrace();
                    pdd.setMessage(ctx.getString(R.string.load_error)+e.getMessage());
                    pdd.setProgress(0,1);
                    delay(1500);
                    return false;
                }
            }
        }.execute();
    }

    public interface BookLoadCallback{
        void onResult(boolean b);
    }
}
