// SPDX-License-Identifier: GPL-3.0-or-later
package com.github.leaf.hyperportal.util;

import org.junit.After;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

public class PortalLogTest {
    @After
    public void resetLevel() {
        PortalLog.setLevel(PortalLog.DEFAULT_LEVEL);
    }

    @Test
    public void eachLevelIncludesOnlyThatSeverityAndAbove() {
        int[] levels = {PortalLog.VERBOSE, PortalLog.DEBUG, PortalLog.INFO,
                PortalLog.WARN, PortalLog.ERROR, PortalLog.OFF};
        for (int level : levels) {
            PortalLog.setLevel(level);
            assertEquals(level, PortalLog.getLevel());
            for (int priority = PortalLog.VERBOSE; priority <= android.util.Log.ASSERT; priority++) {
                assertEquals("level=" + level + " priority=" + priority,
                        level != PortalLog.OFF && priority >= level, PortalLog.isEnabled(priority));
            }
        }
    }

    @Test
    public void invalidSavedValuesFallBackToInfo() {
        for (int level : new int[]{Integer.MIN_VALUE, -1, 0, 1, 7, 9, Integer.MAX_VALUE}) {
            PortalLog.setLevel(level);
            assertEquals(PortalLog.INFO, PortalLog.getLevel());
            assertFalse(PortalLog.isEnabled(PortalLog.DEBUG));
        }
    }

    @Test
    public void disabledCallsNeverReachAndroidLogging() {
        // Android's JVM stub throws if reached; no device/logger mock is needed.
        PortalLog.setLevel(PortalLog.OFF);
        Throwable error = new IllegalStateException("suppressed");
        assertEquals(0, PortalLog.v("test", "verbose"));
        assertEquals(0, PortalLog.d("test", "debug"));
        assertEquals(0, PortalLog.d("test", "debug", error));
        assertEquals(0, PortalLog.i("test", "info"));
        assertEquals(0, PortalLog.w("test", "warning"));
        assertEquals(0, PortalLog.w("test", "warning", error));
        assertEquals(0, PortalLog.e("test", "error"));
        assertEquals(0, PortalLog.e("test", "error", error));
        assertEquals(0, PortalLog.println(android.util.Log.ASSERT, "test", "assert"));
    }
}
