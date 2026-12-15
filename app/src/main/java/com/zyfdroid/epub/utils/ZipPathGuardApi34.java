package com.zyfdroid.epub.utils;

import android.os.Build;

import androidx.annotation.RequiresApi;

import java.util.zip.ZipException;

import dalvik.system.ZipPathValidator;

/** Kept in a separate class so devices below API 34 never load the newer platform type. */
@RequiresApi(api = Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
final class ZipPathGuardApi34 {

    private ZipPathGuardApi34() {
    }

    static void install() {
        ZipPathValidator.setCallback(new ZipPathValidator.Callback() {
            @Override
            public void onZipEntryAccess(String path) throws ZipException {
                if (ZipPathGuard.normalizeEntryName(path) == null) {
                    throw new ZipException("Unsafe zip entry path: " + path);
                }
            }
        });
    }
}
