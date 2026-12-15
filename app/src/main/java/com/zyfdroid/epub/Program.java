package com.zyfdroid.epub;

import android.app.Application;

import com.zy.myapplication.epub.ReadEpubHeadInfo;
import com.zyfdroid.epub.utils.DBUtils;
import com.zyfdroid.epub.utils.EpubUtils;
import com.zyfdroid.epub.utils.SpUtils;
import com.zyfdroid.epub.utils.ZipPathGuard;

public class Program extends Application {
    @Override
    public void onCreate() {
        super.onCreate();
        SpUtils.applyAppTheme(this);
        ZipPathGuard.install();
        DBUtils.init(this);
        ReadEpubHeadInfo.setCachePath(this);
        EpubUtils.initFolders(this);

    }
}
