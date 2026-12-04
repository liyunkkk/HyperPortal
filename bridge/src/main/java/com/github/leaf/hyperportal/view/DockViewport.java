// SPDX-License-Identifier: GPL-3.0-or-later
package com.github.leaf.hyperportal.view;

/** Geometry shared by compact native-island scrolling and drop clipping. No screen-edge assumptions. */
public final class DockViewport {
    private DockViewport() {}

    public static boolean contains(float x, float y, float left, float top, float right, float bottom) {
        return right > left && bottom > top && x >= left && x < right && y >= top && y < bottom;
    }

    public static int scrollDirection(float x, float y, float left, float top,
                                      float right, float bottom, float requestedMargin) {
        if (!contains(x, y, left, top, right, bottom)) return 0;
        // Keep a genuine middle zone even in a narrow island or with a large user setting.
        float margin = Math.min(Math.max(0f, requestedMargin), (right - left) * 0.28f);
        if (x < left + margin) return -1;
        if (x >= right - margin) return 1;
        return 0;
    }
}
