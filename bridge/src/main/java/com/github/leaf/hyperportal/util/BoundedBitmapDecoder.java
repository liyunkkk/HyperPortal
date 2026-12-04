package com.github.leaf.hyperportal.util;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.ImageDecoder;
import android.net.Uri;
import android.os.Build;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;

/** Preview/OCR decoding only. Original payload files are never rewritten. */
public final class BoundedBitmapDecoder {
    private BoundedBitmapDecoder() { }

    public static Bitmap decode(Context context, Uri uri, int edge, long pixels) throws IOException {
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inJustDecodeBounds = true;
        try (InputStream stream = context.getContentResolver().openInputStream(uri)) {
            if (stream == null) return null;
            BitmapFactory.decodeStream(stream, null, options);
        }
        if (options.outWidth <= 0 || options.outHeight <= 0) return null;
        options.inSampleSize = BitmapDecodePolicy.sampleSize(options.outWidth, options.outHeight, edge, pixels);
        options.inJustDecodeBounds = false;
        options.inPreferredConfig = Bitmap.Config.ARGB_8888;
        try (InputStream stream = context.getContentResolver().openInputStream(uri)) {
            return stream == null ? null : BitmapFactory.decodeStream(stream, null, options);
        }
    }

    public static Bitmap decodeBytes(byte[] data, int edge, long pixels) {
        if (data == null || data.length == 0) return null;
        try {
            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(data, 0, data.length, options);
            if (options.outWidth <= 0 || options.outHeight <= 0) return null;
            options.inSampleSize = BitmapDecodePolicy.sampleSize(
                    options.outWidth, options.outHeight, edge, pixels);
            options.inJustDecodeBounds = false;
            options.inPreferredConfig = Bitmap.Config.ARGB_8888;
            return BitmapFactory.decodeByteArray(data, 0, data.length, options);
        } catch (Throwable ignored) {
            return null;
        }
    }

    public static Bitmap thumbnail(String path) {
        return decodeFile(path, 320, 320L * 320);
    }

    public static Bitmap decodeFile(String path, int edge, long pixels) {
        if (path == null) return null;
        File file = new File(path);
        if (!file.isFile()) return null;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            try {
                ImageDecoder.Source source = ImageDecoder.createSource(file);
                return ImageDecoder.decodeBitmap(source, (decoder, info, src) -> {
                    int w = info.getSize().getWidth();
                    int h = info.getSize().getHeight();
                    int sample = BitmapDecodePolicy.sampleSize(w, h, edge, pixels);
                    if (sample > 1) {
                        decoder.setTargetSize(Math.max(1, w / sample), Math.max(1, h / sample));
                    }
                    decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
                });
            } catch (Throwable ignored) {
            }
        }
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(path, options);
        if (options.outWidth <= 0 || options.outHeight <= 0) return null;
        options.inSampleSize = BitmapDecodePolicy.sampleSize(options.outWidth, options.outHeight, edge, pixels);
        options.inJustDecodeBounds = false;
        options.inPreferredConfig = Bitmap.Config.ARGB_8888;
        return BitmapFactory.decodeFile(path, options);
    }
}
