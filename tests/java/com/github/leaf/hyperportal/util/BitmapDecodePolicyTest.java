package com.github.leaf.hyperportal.util;

import java.util.Random;

public final class BitmapDecodePolicyTest {
    private static void check(boolean value) {
        if (!value) throw new AssertionError("Unsafe bitmap allocation");
    }

    private static void bounded(int width, int height, int edge, long pixels) {
        int sample = BitmapDecodePolicy.sampleSize(width, height, edge, pixels);
        check(sample > 0 && (sample & (sample - 1)) == 0);
        long w = ((long) width + sample - 1) / sample;
        long h = ((long) height + sample - 1) / sample;
        check(w <= edge && h <= edge && w * h <= pixels);
    }

    public static void main(String[] args) {
        check(BitmapDecodePolicy.sampleSize(360, 240, 4096, 4L * 1024 * 1024) == 1);
        check(BitmapDecodePolicy.sampleSize(4096, 4096, 4096, 4L * 1024 * 1024) == 2);
        bounded(65535, 65535, 4096, 4L * 1024 * 1024);
        bounded(Integer.MAX_VALUE, Integer.MAX_VALUE, 320, 320L * 320);
        bounded(1, Integer.MAX_VALUE, 4096, 4L * 1024 * 1024);
        bounded(641, 1, 320, 320L * 320);
        Random random = new Random(42);
        for (int i = 0; i < 10000; i++) {
            bounded(1 + random.nextInt(Integer.MAX_VALUE - 1),
                    1 + random.nextInt(Integer.MAX_VALUE - 1), 4096, 4L * 1024 * 1024);
        }
        for (int[] bounds : new int[][]{{0, 100}, {100, -1}, {-1, -1}}) {
            try {
                BitmapDecodePolicy.sampleSize(bounds[0], bounds[1], 320, 320L * 320);
                throw new AssertionError("Invalid header accepted");
            } catch (IllegalArgumentException expected) { }
        }
        try {
            BitmapDecodePolicy.sampleSize(Integer.MAX_VALUE, Integer.MAX_VALUE, 1, 1);
            throw new AssertionError("Overflowing sample accepted");
        } catch (IllegalArgumentException expected) { }
        System.out.println("Bitmap allocation regression checks passed");
    }
}
