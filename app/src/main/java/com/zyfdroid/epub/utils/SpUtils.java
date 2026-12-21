package com.zyfdroid.epub.utils;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;

import androidx.appcompat.app.AppCompatDelegate;

import java.util.ArrayList;
import java.util.List;

public class SpUtils{
    private SharedPreferences sp;
    private SpUtils(Context ctx){
        sp = ctx.getSharedPreferences("default",Context.MODE_PRIVATE);
    }

    public static SpUtils getInstance(Context ctx){
        return new SpUtils(ctx);
    }

    public void setTextSize(int ts){
        sp.edit().putInt("readingFontSize",ts).apply();
    }

    public int getTextSize(){
        return sp.getInt("readingFontSize",15);
    }

    /** Reading page content margins, in dp. The reader is fullscreen, so the bottom margin starts at 0. */
    public int getReadingMarginTop(){
        return sp.getInt("readingMarginTop",9);
    }

    /** False while the user has not overridden the mode-dependent default top margin. */
    public boolean hasReadingMarginTop(){
        return sp.contains("readingMarginTop");
    }

    public void setReadingMarginTop(int margin){
        sp.edit().putInt("readingMarginTop",margin).apply();
    }

    public int getReadingMarginBottom(){
        return sp.getInt("readingMarginBottom",0);
    }

    public void setReadingMarginBottom(int margin){
        sp.edit().putInt("readingMarginBottom",margin).apply();
    }

    /** 横屏阅读的底部边距单独保存，默认 0，避免和竖屏的底部留白互相覆盖。 */
    public int getReadingMarginBottomLandscape(){
        return sp.getInt("readingMarginBottomLandscape",0);
    }

    public void setReadingMarginBottomLandscape(int margin){
        sp.edit().putInt("readingMarginBottomLandscape",margin).apply();
    }

    public int getReadingMarginHorizontal(){
        return sp.getInt("readingMarginHorizontal",0);
    }

    public void setReadingMarginHorizontal(int margin){
        sp.edit().putInt("readingMarginHorizontal",margin).apply();
    }

    /** 阅读页横屏时是否按双栏排版，只影响 APP 内嵌的 epub.js。 */
    public boolean getReaderLandscapeTwoColumn(){
        return sp.getBoolean("readerLandscapeTwoColumn", true);
    }

    public void setReaderLandscapeTwoColumn(boolean enabled){
        sp.edit().putBoolean("readerLandscapeTwoColumn", enabled).apply();
    }

    public boolean getEinkMode(){return sp.getBoolean("eink",false);}
    public void setEinkMode(boolean b){sp.edit().putBoolean("eink",b).apply();}


    /** App theme modes, also understood by the old reading-theme setting. */
    public static final int THEME_FOLLOW_SYSTEM = 0;
    public static final int THEME_LIGHT = 1;
    public static final int THEME_DARK = 2;

    /**
     * 0 = follow system, 1 = light, 2 = dark.  The "nightmode2" key is kept from the old
     * reading-page theme so existing users keep their choice after it became the app theme.
     */
    public int getThemeMode(){
        int mode = sp.getInt("nightmode2", THEME_FOLLOW_SYSTEM);
        if(mode < THEME_FOLLOW_SYSTEM || mode > THEME_DARK){
            return THEME_FOLLOW_SYSTEM;
        }
        return mode;
    }

    public void setThemeMode(int value){
        sp.edit().putInt("nightmode2",value).apply();
    }

    /**
     * Applies the saved app theme to all activities through AppCompat.  E-ink mode is always
     * light, so it ignores the saved dark theme until the user turns e-ink mode off.
     */
    public static void applyAppTheme(Context ctx){
        SpUtils prefs = getInstance(ctx);
        int mode;
        if(prefs.getEinkMode()){
            mode = AppCompatDelegate.MODE_NIGHT_NO;
        }else{
            switch (prefs.getThemeMode()){
                case THEME_LIGHT:
                    mode = AppCompatDelegate.MODE_NIGHT_NO;
                    break;
                case THEME_DARK:
                    mode = AppCompatDelegate.MODE_NIGHT_YES;
                    break;
                default:
                    mode = AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM;
                    break;
            }
        }
        AppCompatDelegate.setDefaultNightMode(mode);
    }

    /**
     * Whether content (the reading WebView) should be rendered dark.  Follow-system reads the
     * system configuration from the application context because AppCompat's forced mode only
     * changes activity contexts.
     */
    public static boolean isDarkTheme(Context ctx){
        SpUtils prefs = getInstance(ctx);
        if(prefs.getEinkMode()){
            return false;
        }
        switch (prefs.getThemeMode()){
            case THEME_DARK:
                return true;
            case THEME_LIGHT:
                return false;
            default:
                Configuration config =
                        ctx.getApplicationContext().getResources().getConfiguration();
                return (config.uiMode & Configuration.UI_MODE_NIGHT_MASK)
                        == Configuration.UI_MODE_NIGHT_YES;
        }
    }
    public void setOpenWithExternalReader(boolean b){
        sp.edit().putBoolean("openWithExternalReader",b).apply();
    }

    public boolean shouldOpenWithExternalReader(){
        return sp.getBoolean("openWithExternalReader",false);
    }

    public boolean getFullscreen(){
        return sp.getBoolean("fullscreen3",false);
    }
    public boolean getShouldClearCache(){
        return sp.getBoolean("webViewShouldClearCache",false);
    }
    public void setFullscreen(boolean fullscreen){
        sp.edit().putBoolean("fullscreen3",fullscreen).apply();
    }
    public void setShouldClearCache(boolean shouldClearCache){
        sp.edit().putBoolean("webViewShouldClearCache",shouldClearCache).apply();
    }

    public boolean getShowStatusBar(){
        return sp.getBoolean("showStatusBar",true);
    }

    public void setShowStatusBar(boolean b){
        sp.edit().putBoolean("showStatusBar",b).apply();
    }

    public boolean firstRun(){
        boolean firstRun = sp.getBoolean("firstRun",true);
        sp.edit().putBoolean("firstRun",false).apply();
        return firstRun;
    }

    /** The SAF tree uri of the library folder, or an empty string when none was chosen yet. */
    public String getLibraryTreeUri(){
        return sp.getString("libraryTreeUri","");
    }

    public void setLibraryTreeUri(String treeUri){
        sp.edit().putString("libraryTreeUri",treeUri).apply();
    }

    /** Version of the extracted book cache, used to drop books extracted by older builds. */
    public int getExtractCacheVersion(){
        return sp.getInt("extractCacheVersion",0);
    }

    public void setExtractCacheVersion(int version){
        sp.edit().putInt("extractCacheVersion",version).apply();
    }

    public int getHintRemainCount(String key,int defaultCount){
        String hintKey = "hint_"+key;
        int result = sp.getInt(hintKey,defaultCount+1);
        if(result > 0){
            result--;
            sp.edit().putInt(hintKey,result).apply();
        }
        return result;
    }

    public boolean shouldShowFullscreenHint(){
        return getHintRemainCount("fullscreenhint",3) > 0;
    }

    /** The SAF document uri of the chosen custom font, or an empty string. */
    public String getCustomFontUri(){
        return sp.getString("fontUri","");
    }

    public void setCustomFontUri(String fontUri){
        sp.edit().putString("fontUri", fontUri).apply();
    }

    public String getDesktopSlot(int index){
        return sp.getString("desktop_"+index,"");
    }

    public void setDesktopSlot(int index,String uuid){
        sp.edit().putString("desktop_"+index,uuid).apply();
    }

    public boolean isDesktopEmpty(){
        for (int i = 0; i < DESKTOP_SLOT_COUNT; i++) {
            if(!TextUtils.isEmpty(getDesktopSlot(i))){
                return false;
            }
        }
        return true;
    }

    public static final int DESKTOP_SLOT_COUNT = 18;

    public boolean isInDesktop(String uuid){
        for (int i = 0; i < DESKTOP_SLOT_COUNT; i++) {
            if(getDesktopSlot(i).equals(uuid)){
                return true;
            }
        }
        return false;
    }

    public void removeFromDesktop(String uuid){
        for (int i = 0; i < DESKTOP_SLOT_COUNT; i++) {
            if(getDesktopSlot(i).equals(uuid)){
                setDesktopSlot(i,"");
            }
        }
    }

    /** Drops every desktop pin, used when the library folder is changed. */
    public void clearDesktopSlots(){
        SharedPreferences.Editor editor = sp.edit();
        for (int i = 0; i < DESKTOP_SLOT_COUNT; i++) {
            editor.putString("desktop_"+i, "");
        }
        editor.apply();
    }

    public List<DBUtils.BookEntry> getDesktopBooks(){
        List<DBUtils.BookEntry> desktopBooks = new ArrayList<>();
        for (int i = 0; i < DESKTOP_SLOT_COUNT; i++) {
            String uuid = getDesktopSlot(i);
            if(TextUtils.isEmpty(uuid)){
                desktopBooks.add(null);
            }
            else{
                List<DBUtils.BookEntry> result = DBUtils.queryBooks("uuid = ?",uuid);
                if(result.size() > 0){
                    desktopBooks.add(result.get(0));
                }
                else{
                    desktopBooks.add(null);
                    setDesktopSlot(i,"");
                }
            }
        }
        return desktopBooks;
    }
}
