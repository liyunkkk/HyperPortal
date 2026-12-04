package com.github.leaf.hyperportal.util;

/** Allocation limits shared by sampled decoders; arithmetic must also handle corrupt headers. */
public final class BitmapDecodePolicy {
    private BitmapDecodePolicy() { }

    public static int sampleSize(int width, int height, int maxEdge, long maxPixels) {
        if (width <= 0 || height <= 0 || maxEdge <= 0 || maxPixels <= 0) {
            throw new IllegalArgumentException("Invalid bitmap bounds");
        }
        int sample = 1;
        while (true) {
            long w = ((long) width + sample - 1) / sample;
            long h = ((long) height + sample - 1) / sample;
            if (w <= maxEdge && h <= maxEdge && w * h <= maxPixels) return sample;
            if (sample >= (1 << 30)) throw new IllegalArgumentException("Bitmap bounds exceed sampling range");
            sample *= 2;
        }
    }
}
