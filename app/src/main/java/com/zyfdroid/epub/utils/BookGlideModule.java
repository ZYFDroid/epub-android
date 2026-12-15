package com.zyfdroid.epub.utils;

import android.content.Context;

import androidx.annotation.NonNull;

import com.bumptech.glide.Glide;
import com.bumptech.glide.Registry;
import com.bumptech.glide.annotation.GlideModule;
import com.bumptech.glide.module.AppGlideModule;

import java.io.InputStream;

/**
 * Glide configuration of the application.
 *
 * <p>Registers {@link BookCoverLoader} for {@link BookCover} models, which is what the bookshelf
 * uses to display the cover of every book, and {@link FontPreviewLoader} for the font previews of
 * the font picker. The annotation processor in the app module generates the glue that makes Glide
 * pick this module up at start up.
 */
@GlideModule
public final class BookGlideModule extends AppGlideModule {

    @Override
    public void registerComponents(
            @NonNull Context context, @NonNull Glide glide, @NonNull Registry registry) {
        registry.append(BookCover.class, InputStream.class, new BookCoverLoader.Factory());
        registry.append(FontPreview.class, InputStream.class,
                new FontPreviewLoader.Factory(context));
    }

    @Override
    public boolean isManifestParsingEnabled() {
        // All Glide modules of this app are registered through the annotation processor.
        return false;
    }
}
