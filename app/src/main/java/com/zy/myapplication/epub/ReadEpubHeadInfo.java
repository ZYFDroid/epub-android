package com.zy.myapplication.epub;

import android.content.Context;
import android.net.Uri;
import android.text.TextUtils;

import com.zy.myapplication.utils.FileUtils;
import com.zy.myapplication.utils.LogUtils;
import com.zy.myapplication.utils.XmlUtils;
import com.zyfdroid.epub.utils.BookTempFile;
import com.zyfdroid.epub.utils.ZipPathGuard;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * @作者: JJ
 * @创建时间: 2018/9/12 上午11:58
 * @Version 1.0
 * @描述: 直接获取Epub的书名+封面图片。
 *
 * <p>Books are read with {@link ZipFile}, which uses the zip central directory. A streaming
 * {@link java.util.zip.ZipInputStream} must not be used here: epubs whose uncompressed entries (the
 * mimetype entry, directory entries) carry a data descriptor are not readable that way. Android's
 * implementation of ZipInputStream does not even report that as an error, it silently stops after
 * the first entry, which makes the book look readable while nothing was read.
 */
public class ReadEpubHeadInfo {

    /**
     * 存储content.opf文件路径
     */
    public static final String META_INF_CONTAINER = "META-INF/container.xml";
    /**
     * 默认解压后进行暂存的地址
     */
    private static String SAVE_INFO_PATH = "/sdcard/cache/";

    public static void setCachePath(Context ctx){
        SAVE_INFO_PATH = ctx.getCacheDir().getAbsolutePath()+"/cache/";
        SAVE_IMAGE_PATH = ctx.getCacheDir().getAbsolutePath()+"/result/";
    }

    /**
     * 默认图片存放路径
     */
    private static String SAVE_IMAGE_PATH = "/sdcard/cache2/";

    public String getSaveInfoPath() {
        return SAVE_INFO_PATH;
    }

    public void setSaveInfoPath(String saveInfoPath) {
        SAVE_INFO_PATH = saveInfoPath;
        SAVE_IMAGE_PATH = new File(saveInfoPath,"cover").getAbsolutePath();
        new File(SAVE_IMAGE_PATH).mkdirs();
        new File(SAVE_INFO_PATH).mkdirs();
    }

    public ReadEpubHeadInfo() {

    }

    /**
     * 从传统文件路径读取（供PC端的RenameEpubInDir工具使用）。
     */
    public static BookModel getePubBook(String ePubPath) {
        //路径是否存在
        if (TextUtils.isEmpty(ePubPath))
            return null;
        //是否是epub书籍
        if (!FileUtils.getFileExtension(ePubPath).equals("epub")) {
            return null;
        }
        ZipPathGuard.install();
        File epubFile = new File(ePubPath);
        try (ZipFile zipFile = new ZipFile(epubFile)) {
            return readBookModel(zipFile, epubFile.getName());
        } catch (IOException e) {
            e.printStackTrace();
            return null;
        }
    }

    /**
     * 通过SAF文档uri读取书籍信息。
     *
     * <p>The document is copied to the cache directory first because {@link ZipFile} needs a real
     * file path. The copy is deleted as soon as the metadata has been read.
     *
     * @param ePubUri  书籍的content uri
     * @param fileName 书籍的显示文件名（仅用作封面缓存目录名）
     */
    public static BookModel getePubBook(Context ctx, Uri ePubUri, String fileName) {
        if (ctx == null || ePubUri == null || TextUtils.isEmpty(fileName))
            return null;
        if (!fileName.toLowerCase().endsWith(".epub")) {
            return null;
        }
        ZipPathGuard.install();
        File tempFile = null;
        try {
            tempFile = BookTempFile.copyToCache(ctx.getApplicationContext(), ePubUri);
            try (ZipFile zipFile = new ZipFile(tempFile)) {
                return readBookModel(zipFile, fileName);
            }
        } catch (Exception e) {
            e.printStackTrace();
            return null;
        } finally {
            BookTempFile.delete(tempFile);
        }
    }

    private static BookModel readBookModel(ZipFile zipFile, String fileName) {
        BookModel book = new BookModel();
        //思路是将指定部分文件解压至指定目录，上一次如果解析过会有残留，当然也可以不清。
        if (FileUtils.isDir(SAVE_INFO_PATH)) {
            FileUtils.deleteDir(SAVE_INFO_PATH);
        }
        new File(SAVE_INFO_PATH).mkdirs();
        try {
            //存储content.opf文件路径信息
            String contentOpfPath = "";
            //1.解压MEAT-INF文件，解析container.xml的rootfile标签，获取content.opf的路径。
            ZipEntry containerEntry = zipFile.getEntry(META_INF_CONTAINER);
            if (containerEntry != null) {
                File containerFile = new File(SAVE_INFO_PATH, META_INF_CONTAINER);
                extractEntry(zipFile, containerEntry, containerFile);
                contentOpfPath = XmlUtils.xmlSubtagNameAnalysis(containerFile.getAbsolutePath(), "rootfiles", "rootfile", "full-path");
            }
            if (TextUtils.isEmpty(contentOpfPath)) {
                LogUtils.e("epub解析", fileName + "解析错误，请检查书本");
                return null;
            }
            //2.解压获取到的content.opf路径，并用xml解析获取书名、作者等信息
            String safeContentOpfPath = ZipPathGuard.normalizeEntryName(contentOpfPath);
            if (TextUtils.isEmpty(safeContentOpfPath)) {
                LogUtils.e("epub解析", fileName + "解析错误，OPF路径不安全：" + contentOpfPath);
                return null;
            }
            ZipEntry opfEntry = zipFile.getEntry(contentOpfPath);
            if (opfEntry == null && !safeContentOpfPath.equals(contentOpfPath)) {
                opfEntry = zipFile.getEntry(safeContentOpfPath);
            }
            if (opfEntry == null) {
                LogUtils.e("epub解析", fileName + "解析错误，找不到OPF文件：" + contentOpfPath);
                return null;
            }
            File opfFile = new File(SAVE_INFO_PATH, safeContentOpfPath);
            extractEntry(zipFile, opfEntry, opfFile);
            book.setName(XmlUtils.xmlSubtagNameAnalysis(opfFile.getAbsolutePath(), "metadata", "title", null));
            book.setAuthor(XmlUtils.xmlSubtagNameAnalysis(opfFile.getAbsolutePath(), "metadata", "creator", null));
            //3.获取封面图片路径
            String imgXmlFlag = XmlUtils.xmlSubtagConditionAnalysis(opfFile.getAbsolutePath(), "metadata", "name", "cover", "content");
            if (imgXmlFlag != null) {
                String imgHref = XmlUtils.xmlSubtagConditionAnalysis(
                        opfFile.getAbsolutePath(), "manifest", "id", imgXmlFlag, "href");
                String rawImgPath = parentPathOf(opfEntry.getName()) + imgHref;
                String imgPath = TextUtils.isEmpty(imgHref)
                        ? null : ZipPathGuard.normalizeEntryName(rawImgPath);
                //4.根据路径解压图片
                ZipEntry coverEntry = null;
                if (!TextUtils.isEmpty(imgPath)) {
                    coverEntry = zipFile.getEntry(rawImgPath);
                    if (coverEntry == null && !imgPath.equals(rawImgPath)) {
                        coverEntry = zipFile.getEntry(imgPath);
                    }
                }
                if (coverEntry != null) {
                    String saveImagePath = SAVE_IMAGE_PATH
                            + FileUtils.delFileSuffix(fileName) + "/";
                    File coverFile = new File(saveImagePath, imgPath);
                    extractEntry(zipFile, coverEntry, coverFile);
                    book.setCover(coverFile.getAbsolutePath());
                } else {
                    book.setCover(null);
                }
            }
        } catch (Exception e) {
            e.printStackTrace();
            return null;
        }
        if (book.getName() == null) {
            //获取文件名，作为备用，如果获取不到书名的话用文件名代替
            book.setName(fileName);
        }
        return book;
    }

    private static String parentPathOf(String path) {
        int index = path.lastIndexOf('/');
        return index < 0 ? "" : path.substring(0, index + 1);
    }

    private static void extractEntry(ZipFile zipFile, ZipEntry entry, File destination) throws IOException {
        File parent = destination.getParentFile();
        if (parent != null && !parent.exists()) {
            parent.mkdirs();
        }
        try (InputStream is = zipFile.getInputStream(entry);
             FileOutputStream os = new FileOutputStream(destination)) {
            byte[] buffer = new byte[8192];
            int len;
            while ((len = is.read(buffer)) > 0) {
                os.write(buffer, 0, len);
            }
        }
    }

}
