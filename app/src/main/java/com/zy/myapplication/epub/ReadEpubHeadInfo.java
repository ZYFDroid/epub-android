package com.zy.myapplication.epub;

import android.content.Context;
import android.net.Uri;
import android.text.TextUtils;

import com.zy.myapplication.utils.FileUtils;
import com.zy.myapplication.utils.LogUtils;
import com.zy.myapplication.utils.XmlUtils;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipInputStream;

/**
 * @作者: JJ
 * @创建时间: 2018/9/12 上午11:58
 * @Version 1.0
 * @描述: 直接获取Epub的书名+封面图片。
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
        final File epubFile = new File(ePubPath);
        return readBookModel(new EntrySource() {
            @Override
            public boolean extract(String entryName, File destination) {
                return extractFromFile(epubFile, entryName, destination);
            }
        }, epubFile.getName());
    }

    /**
     * 通过SAF文档uri读取书籍信息。书籍文件不再以文件路径直接访问。
     *
     * @param ePubUri  书籍的content uri
     * @param fileName 书籍的显示文件名（可能带目录分隔符，仅用作封面缓存目录名）
     */
    public static BookModel getePubBook(Context ctx, Uri ePubUri, String fileName) {
        if (ctx == null || ePubUri == null || TextUtils.isEmpty(fileName))
            return null;
        if (!fileName.toLowerCase().endsWith(".epub")) {
            return null;
        }
        final Context context = ctx.getApplicationContext();
        final Uri uri = ePubUri;
        return readBookModel(new EntrySource() {
            @Override
            public boolean extract(String entryName, File destination) {
                return extractFromUri(context, uri, entryName, destination);
            }
        }, fileName);
    }

    private interface EntrySource {
        boolean extract(String entryName, File destination);
    }

    private static BookModel readBookModel(EntrySource source, String fileName) {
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
            File containerFile = new File(SAVE_INFO_PATH, META_INF_CONTAINER);
            if (source.extract(META_INF_CONTAINER, containerFile)) {
                contentOpfPath = XmlUtils.xmlSubtagNameAnalysis(containerFile.getAbsolutePath(), "rootfiles", "rootfile", "full-path");
            }
            if (TextUtils.isEmpty(contentOpfPath)) {
                LogUtils.e("epub解析", fileName + "解析错误，请检查书本");
                return null;
            }
            //2.解压获取到的content.opf路径，并用xml解析获取书名、作者等信息
            File opfFile = new File(SAVE_INFO_PATH + contentOpfPath);
            if (source.extract(contentOpfPath, opfFile)) {
                book.setName(XmlUtils.xmlSubtagNameAnalysis(opfFile.getAbsolutePath(), "metadata", "title", null));
                book.setAuthor(XmlUtils.xmlSubtagNameAnalysis(opfFile.getAbsolutePath(), "metadata", "creator", null));
                //3.获取封面图片路径
                String imgXmlFlag = XmlUtils.xmlSubtagConditionAnalysis(opfFile.getAbsolutePath(), "metadata", "name", "cover", "content");
                if (imgXmlFlag != null) {
                    String imgPath = parentPathOf(contentOpfPath)
                            + XmlUtils.xmlSubtagConditionAnalysis(opfFile.getAbsolutePath(), "manifest", "id", imgXmlFlag, "href");
                    String saveImagePath = SAVE_IMAGE_PATH + FileUtils.delFileSuffix(fileName) + "/";
                    //4.根据路径解压图片
                    File coverFile = new File(saveImagePath + imgPath);
                    if (source.extract(imgPath, coverFile)) {
                        book.setCover(coverFile.getAbsolutePath());
                    } else {
                        book.setCover(null);
                    }
                }
            } else {
                LogUtils.e("epub解析", fileName + "解析错误，请检查书本（可能原因，书籍被加密）");
                return null;
            }

        } catch (Exception e) {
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

    /** 从SAF文档uri中读取zip包内的单个文件。 */
    private static boolean extractFromUri(Context ctx, Uri uri, String entryName, File destination) {
        try (InputStream raw = ctx.getContentResolver().openInputStream(uri)) {
            if (raw == null) {
                return false;
            }
            try (ZipInputStream zis = new ZipInputStream(new BufferedInputStream(raw))) {
                ZipEntry entry;
                while ((entry = zis.getNextEntry()) != null) {
                    if (entry.getName().equals(entryName)) {
                        writeEntry(zis, destination);
                        return true;
                    }
                }
            }
        } catch (IOException e) {
            e.printStackTrace();
        }
        return false;
    }

    /** 从传统文件路径中读取zip包内的单个文件。 */
    private static boolean extractFromFile(File zipFile, String entryName, File destination) {
        ZipFile zf = null;
        try {
            zf = new ZipFile(zipFile);
            ZipEntry entry = zf.getEntry(entryName);
            if (entry == null) {
                return false;
            }
            try (InputStream is = zf.getInputStream(entry)) {
                writeEntry(is, destination);
            }
            return true;
        } catch (IOException e) {
            e.printStackTrace();
        } finally {
            if (zf != null) {
                try {
                    zf.close();
                } catch (IOException ignored) {
                    // Nothing to close.
                }
            }
        }
        return false;
    }

    private static void writeEntry(InputStream is, File destination) throws IOException {
        File parent = destination.getParentFile();
        if (parent != null && !parent.exists()) {
            parent.mkdirs();
        }
        try (FileOutputStream os = new FileOutputStream(destination)) {
            byte[] buffer = new byte[8192];
            int len;
            while ((len = is.read(buffer)) > 0) {
                os.write(buffer, 0, len);
            }
        }
    }

}
