package com.zyfdroid.epub.utils;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.zip.ZipFile;

@RunWith(AndroidJUnit4.class)
public class Azw3NativeTest {

    @Test
    public void readBookInfoExtractsMetadataAndCover() throws Exception {
        Context target = InstrumentationRegistry.getInstrumentation().getTargetContext();
        Context testCtx = InstrumentationRegistry.getInstrumentation().getContext();
        File src = copyAsset(target, testCtx, "epictetus.azw3");
        File cover = new File(target.getCacheDir(), "cover_test.img");
        if (cover.exists()) {
            cover.delete();
        }

        Azw3Converter.BookInfo info = Azw3Converter.readBookInfo(src.getAbsolutePath(), cover.getAbsolutePath());
        assertEquals(0, info.error);
        assertTrue(info.title.contains("Epictetus") || info.title.contains("Short Works"));
        assertNotNull(info.author);
        assertTrue(cover.exists());
        assertTrue(cover.length() > 0);
    }

    @Test
    public void convertSampleAzw3ToEpub() throws Exception {
        Context target = InstrumentationRegistry.getInstrumentation().getTargetContext();
        Context testCtx = InstrumentationRegistry.getInstrumentation().getContext();
        File src = copyAsset(target, testCtx, "epictetus.azw3");
        File dst = new File(target.getCacheDir(), "converted.epub");
        if (dst.exists()) {
            dst.delete();
        }

        int result = Azw3Converter.convertToEpub(src.getAbsolutePath(), dst.getAbsolutePath());
        assertEquals(0, result);
        assertTrue(dst.exists());
        assertTrue(dst.length() > 0);

        ZipFile zip = new ZipFile(dst);
        try {
            assertNotNull(zip.getEntry("mimetype"));
            assertNotNull(zip.getEntry("META-INF/container.xml"));
            assertNotNull(zip.getEntry("OEBPS/content.opf"));
        } finally {
            zip.close();
        }

        String json = Azw3Converter.getBookInfo(src.getAbsolutePath(), null);
        assertNotNull(json);
        assertTrue(json.contains("Epictetus"));
    }

    private File copyAsset(Context target, Context testCtx, String asset) throws Exception {
        File out = new File(target.getCacheDir(), asset);
        if (out.exists()) {
            out.delete();
        }
        InputStream is = testCtx.getAssets().open(asset);
        FileOutputStream fos = new FileOutputStream(out);
        byte[] buf = new byte[8192];
        int len;
        while ((len = is.read(buf)) > 0) {
            fos.write(buf, 0, len);
        }
        fos.close();
        is.close();
        return out;
    }
}
