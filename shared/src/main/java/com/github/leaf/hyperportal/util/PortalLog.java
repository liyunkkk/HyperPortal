// SPDX-License-Identifier: GPL-3.0-or-later
package com.github.leaf.hyperportal.util;

/** Android-only logging contract shared by the companion/module and the standalone AES dex. */
public final class PortalLog {
    public static final String KEY_LOG_LEVEL = "log_level";
    public static final int VERBOSE = android.util.Log.VERBOSE;
    public static final int DEBUG = android.util.Log.DEBUG;
    public static final int INFO = android.util.Log.INFO;
    public static final int WARN = android.util.Log.WARN;
    public static final int ERROR = android.util.Log.ERROR;
    public static final int OFF = android.util.Log.ASSERT + 1;
    public static final int DEFAULT_LEVEL = INFO;

    private static volatile int sLevel = DEFAULT_LEVEL;

    private PortalLog() {}

    public static int normalizeLevel(int level) {
        return (level >= VERBOSE && level <= ERROR) || level == OFF ? level : DEFAULT_LEVEL;
    }

    public static void setLevel(int level) {
        sLevel = normalizeLevel(level);
    }

    public static int getLevel() {
        return sLevel;
    }

    public static boolean isEnabled(int priority) {
        int level = sLevel;
        return level != OFF && priority >= level;
    }

    public static int println(int priority, String tag, String message) {
        return isEnabled(priority) ? android.util.Log.println(priority, tag, message) : 0;
    }

    public static int v(String tag, String message) {
        return isEnabled(VERBOSE) ? android.util.Log.v(tag, message) : 0;
    }

    public static int d(String tag, String message) {
        return isEnabled(DEBUG) ? android.util.Log.d(tag, message) : 0;
    }

    public static int d(String tag, String message, Throwable error) {
        return isEnabled(DEBUG) ? android.util.Log.d(tag, message, error) : 0;
    }

    public static int i(String tag, String message) {
        return isEnabled(INFO) ? android.util.Log.i(tag, message) : 0;
    }

    public static int w(String tag, String message) {
        return isEnabled(WARN) ? android.util.Log.w(tag, message) : 0;
    }

    public static int w(String tag, String message, Throwable error) {
        return isEnabled(WARN) ? android.util.Log.w(tag, message, error) : 0;
    }

    public static int e(String tag, String message) {
        return isEnabled(ERROR) ? android.util.Log.e(tag, message) : 0;
    }

    public static int e(String tag, String message, Throwable error) {
        return isEnabled(ERROR) ? android.util.Log.e(tag, message, error) : 0;
    }

    public static String getStackTraceString(Throwable error) {
        return android.util.Log.getStackTraceString(error);
    }
}
