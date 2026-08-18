package com.zyfdroid.epub;

import android.app.Application;

import com.zy.myapplication.epub.ReadEpubHeadInfo;
import com.zyfdroid.epub.utils.DBUtils;
import com.zyfdroid.epub.utils.EpubUtils;
import com.zyfdroid.epub.utils.SpUtils;

public class Program extends Application {
    @Override
    public void onCreate() {
        super.onCreate();
        DBUtils.init(this);
        ReadEpubHeadInfo.setCachePath(this);
        EpubUtils.initFolders(this);
        // 冷启动时把保存的夜间模式应用到整个 app（书架、设置等所有界面）
        SpUtils.getInstance(this).applyNightMode();

    }
}
