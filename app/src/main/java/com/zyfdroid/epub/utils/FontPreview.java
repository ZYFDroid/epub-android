package com.zyfdroid.epub.utils;

import androidx.annotation.NonNull;

import com.bumptech.glide.load.Key;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/**
 * Glide model of the preview image of one font in the font picker.
 *
 * <p>The image is rendered by {@link FontPreviewLoader} with the font selected by
 * {@link #getFontUri()}, or with the system default typeface when the uri is empty. Everything
 * that changes the rendered pixels (font file version, text colour and size) is part of the cache
 * key, so switching between light and dark mode never serves a preview drawn in the wrong colour.
 */
public final class FontPreview implements Key {

    private final String fontUri;
    private final long fontLastModified;
    private final String sampleText;
    private final int textColor;
    private final float textSizePx;

    private FontPreview(String fontUri, long fontLastModified, String sampleText,
                        int textColor, float textSizePx) {
        this.fontUri = fontUri;
        this.fontLastModified = fontLastModified;
        this.sampleText = sampleText;
        this.textColor = textColor;
        this.textSizePx = textSizePx;
    }

    @NonNull
    public static FontPreview create(@NonNull String fontUri, long fontLastModified,
                                     @NonNull String sampleText, int textColor,
                                     float textSizePx) {
        return new FontPreview(fontUri, fontLastModified, sampleText, textColor, textSizePx);
    }

    /** SAF document uri of the font file, or an empty string for the system default font. */
    @NonNull
    public String getFontUri() {
        return fontUri;
    }

    /** Last modified time of the font document, used to drop a stale cached copy. */
    public long getFontLastModified() {
        return fontLastModified;
    }

    @NonNull
    public String getSampleText() {
        return sampleText;
    }

    public int getTextColor() {
        return textColor;
    }

    public float getTextSizePx() {
        return textSizePx;
    }

    @Override
    public void updateDiskCacheKey(@NonNull MessageDigest messageDigest) {
        String signature = fontUri + '|' + fontLastModified + '|' + sampleText + '|'
                + textColor + '|' + Float.floatToIntBits(textSizePx);
        messageDigest.update(signature.getBytes(StandardCharsets.UTF_8));
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof FontPreview)) {
            return false;
        }
        FontPreview other = (FontPreview) o;
        return fontLastModified == other.fontLastModified
                && textColor == other.textColor
                && Float.floatToIntBits(textSizePx) == Float.floatToIntBits(other.textSizePx)
                && fontUri.equals(other.fontUri)
                && sampleText.equals(other.sampleText);
    }

    @Override
    public int hashCode() {
        int result = fontUri.hashCode();
        result = 31 * result + (int) (fontLastModified ^ (fontLastModified >>> 32));
        result = 31 * result + sampleText.hashCode();
        result = 31 * result + textColor;
        result = 31 * result + Float.floatToIntBits(textSizePx);
        return result;
    }

    @NonNull
    @Override
    public String toString() {
        return "FontPreview{fontUri='" + fontUri + "', lastModified=" + fontLastModified
                + ", textColor=" + textColor + ", textSizePx=" + textSizePx + '}';
    }
}
