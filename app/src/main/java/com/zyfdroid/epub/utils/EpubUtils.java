package com.zyfdroid.epub.utils;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import android.os.Environment;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.util.Log;


import com.zyfdroid.epub.R;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;


/**
 * Created by ZYFDroid on 2020-06-18.
 */

public class EpubUtils {
    public static String cacheImagePath = null;
    public static String cacheBookPath = null;

    public static final String FLAG_EXTRACTED = "extracted.flag";

    public static String bookRoot = null;
    public static void initFolders(Context ctx){
        File coverCache = new File(ctx.getFilesDir(),"cover");
        File bookCache = new File(ctx.getCacheDir(),"book");
        if(!coverCache.exists()){coverCache.mkdirs();}
        if(!bookCache.exists()){bookCache.mkdirs();}
        cacheImagePath = coverCache.getAbsolutePath();
        cacheBookPath = bookCache.getAbsolutePath();
        File bookRootFile = new File(Environment.getExternalStorageDirectory(),"Books");
        if(!bookRootFile.exists()){bookRootFile.mkdirs();}
        bookRoot = bookRootFile.getAbsolutePath();
    }


    public static Bitmap getBookCoverInCache(DBUtils.BookEntry entry){
        File cacheFile = new File(cacheImagePath,entry.getUUID()+".jpg");
        if(cacheFile.exists()){
            try {
                return BitmapFactory.decodeFile(cacheFile.getAbsolutePath());
            }catch (Exception ex){
                Log.w("EPUB","Cannot load cache?",ex);
                try{
                    cacheFile.delete();
                }catch (Exception ex2){
                    ex2.printStackTrace();
                }
            }
        }
        return makeCoverImage(entry.getDisplayName());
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

    public static void ExtractBook(final Context ctx, final String sourcePath,
                                   final String destinationLocation,
                                   final BookLoadCallback callback){
        final CinematicProgressDialog pdd = new CinematicProgressDialog(ctx);
        CinematicProgressDialog.setPromptWin(pdd);
        pdd.show();
        CinematicProgressDialog.setPromptWin(pdd);
        BackgroundExecutor.execute(new Runnable() {
            @Override
            public void run() {
                final boolean result = extractBook(ctx, sourcePath, destinationLocation,
                        new ExtractProgressListener() {
                            @Override
                            public void onProgress(int current, int maximum, String message) {
                                pdd.setMessage(message);
                                pdd.setProgress(current, maximum);
                            }
                        });
                BackgroundExecutor.postToMain(new Runnable() {
                    @Override
                    public void run() {
                        pdd.dismiss();
                        callback.onResult(result);
                    }
                });
            }
        });
    }

    public static boolean extractBook(Context ctx, String sourcePath, String destinationLocation,
                                      ExtractProgressListener listener) {
        try (ZipFile zf = new ZipFile(new File(sourcePath), ZipFile.OPEN_READ)) {
            File target = new File(destinationLocation);
            ArrayList<ZipEntry> entries = new ArrayList<>();
            Enumeration<?> enumeration = zf.entries();
            reportExtractProgress(listener, 0, 1, ctx.getString(R.string.load_prepare));
            while (enumeration.hasMoreElements()) {
                ZipEntry entry = (ZipEntry) enumeration.nextElement();
                if (entry.getName().contains("../")) {
                    Log.e("Invalid zip entry", entry.getName());
                    continue;
                }
                entries.add(entry);
            }
            reportExtractProgress(listener, 1, 1, ctx.getString(R.string.load_prepare));
            for (int i = 0; i < entries.size(); i++) {
                reportExtractProgress(listener, i + 1, entries.size(), ctx.getString(R.string.load_loading));
                ZipEntry entry = entries.get(i);
                File destination = new File(target, entry.getName());
                if (entry.isDirectory()) {
                    destination.mkdirs();
                    continue;
                }
                if (destination.exists()) {
                    destination.delete();
                }
                File parent = destination.getParentFile();
                if (parent != null && !parent.exists()) {
                    parent.mkdirs();
                }
                try (InputStream input = zf.getInputStream(entry);
                     FileOutputStream output = new FileOutputStream(destination)) {
                    byte[] buffer = new byte[1024];
                    int length;
                    while ((length = input.read(buffer)) > 0) {
                        output.write(buffer, 0, length);
                    }
                }
            }
            File flag = new File(target, FLAG_EXTRACTED);
            if (!flag.exists()) {
                flag.createNewFile();
            }
            return true;
        } catch (IOException e) {
            Log.e("EPUB", "Cannot extract book", e);
            reportExtractProgress(listener, 0, 1, ctx.getString(R.string.load_error) + e.getMessage());
            return false;
        }
    }

    private static void reportExtractProgress(ExtractProgressListener listener, int current,
                                              int maximum, String message) {
        if (listener != null) {
            listener.onProgress(current, Math.max(maximum, 1), message);
        }
    }

    public interface BookLoadCallback{
        void onResult(boolean b);
    }

    public interface ExtractProgressListener {
        void onProgress(int current, int maximum, String message);
    }
}
