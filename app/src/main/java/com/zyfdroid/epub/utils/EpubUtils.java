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

import com.zyfdroid.epub.R;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Created by ZYFDroid on 2020-06-18.
 */

public class EpubUtils {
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
     * WebView. The book is read straight from the SAF document uri, the archive is streamed once.
     */
    public static void ExtractBook(final Context ctx, DBUtils.BookEntry be, String destinationLocation,final BookLoadCallback callback){
        final Uri bookUri = Uri.parse(be.getPath());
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
                File targetDir = new File(target);
                if(!targetDir.exists()){targetDir.mkdirs();}
                long totalBytes = BookStorage.getLength(ctx, bookUri);
                byte[] buffer = new byte[8192];
                int entries = 0;
                try (CountingInputStream raw = new CountingInputStream(new BufferedInputStream(BookStorage.openInputStream(ctx, bookUri)));
                     ZipInputStream zis = new ZipInputStream(raw)) {
                    pdd.setMessage(ctx.getString(R.string.load_prepare));
                    pdd.setProgress(0, 1);
                    ZipEntry ze;
                    while ((ze = zis.getNextEntry()) != null) {
                        String entryName = ze.getName();
                        if(entryName.contains("../")){
                            Log.e("EPUB","Unsafe zip entry: "+entryName);
                            continue;
                        }
                        File dest = new File(targetDir, entryName);
                        if(ze.isDirectory()){
                            dest.mkdirs();
                        }
                        else{
                            File parent = dest.getParentFile();
                            if(parent != null && !parent.exists()){parent.mkdirs();}
                            try (FileOutputStream os = new FileOutputStream(dest)) {
                                int len;
                                while ((len = zis.read(buffer)) > 0){
                                    os.write(buffer, 0, len);
                                }
                            }
                            entries++;
                            if(totalBytes > 0){
                                long read = Math.min(raw.count, totalBytes);
                                pdd.setProgress((int)(read / 1024), (int)(totalBytes / 1024));
                            }
                            else{
                                pdd.setMessage(ctx.getString(R.string.load_loading) + " (" + entries + ")");
                            }
                        }
                        zis.closeEntry();
                    }
                    File flag = new File(targetDir,FLAG_EXTRACTED);
                    if(!flag.exists()){flag.createNewFile();}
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

    /** Counts the bytes actually read from the book file, used for the extraction progress. */
    private static final class CountingInputStream extends FilterInputStream {
        long count;

        CountingInputStream(InputStream in) {
            super(in);
        }

        @Override
        public int read() throws IOException {
            int result = super.read();
            if(result >= 0){
                count++;
            }
            return result;
        }

        @Override
        public int read(byte[] b, int off, int len) throws IOException {
            int result = super.read(b, off, len);
            if(result > 0){
                count += result;
            }
            return result;
        }

        @Override
        public long skip(long n) throws IOException {
            long result = super.skip(n);
            if(result > 0){
                count += result;
            }
            return result;
        }
    }

    public interface BookLoadCallback{
        void onResult(boolean b);
    }
}
