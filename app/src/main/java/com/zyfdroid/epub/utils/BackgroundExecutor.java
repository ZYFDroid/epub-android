package com.zyfdroid.epub.utils;

import android.os.Handler;
import android.os.Looper;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Shared executor for background work and main-thread callbacks.
 */
public final class BackgroundExecutor {
    private static final ExecutorService EXECUTOR = Executors.newSingleThreadExecutor();
    private static final Handler MAIN_HANDLER = new Handler(Looper.getMainLooper());

    private BackgroundExecutor() {
    }

    public static void execute(Runnable task) {
        EXECUTOR.execute(task);
    }

    public static void postToMain(Runnable task) {
        MAIN_HANDLER.post(task);
    }
}
