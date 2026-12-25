// SPDX-License-Identifier: GPL-3.0-or-later
package com.github.leaf.hyperportal.transferdock;

import android.animation.ValueAnimator;
import android.content.Context;
import android.content.Intent;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.DisplayMetrics;
import com.github.leaf.hyperportal.util.PortalLog;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.view.animation.PathInterpolator;
import android.widget.Toast;

import androidx.annotation.Nullable;

import java.util.function.Consumer;

/**
 * Manages the presentation, lifecycle, and WindowManager integration
 * of ColorOS TransferDock Capsule, FloatBar Handle, and Drawer Panel.
 *
 * The drawer is split into two windows:
 * - a full-screen dim/touch scrim, and
 * - a bounded 146dp x 578dp panel window with compositor background blur.
 *
 * Keeping the panel window bounded is important: Window.setBackgroundBlurRadius
 * (and WindowManager.LayoutParams.setBlurBehindRadius) blurs behind the whole
 * window.  A full-screen panel window would therefore blur the whole screen.
 */
public class TransferDockController {

    private static final String TAG = "TransferDockController";

    private final Context mContext;
    private final WindowManager mWindowManager;
    private volatile boolean mDisposed;
    private final Handler mMainHandler = new Handler(Looper.getMainLooper()) {
        @Override
        public void dispatchMessage(android.os.Message message) {
            if (!mDisposed) super.dispatchMessage(message);
        }
        @Override
        public boolean sendMessageAtTime(android.os.Message message, long time) {
            return !mDisposed && super.sendMessageAtTime(message, time);
        }
    };

    private TransferDockCapsuleView mCapsuleView;
    private WindowManager.LayoutParams mCapsuleParams;
    private boolean mCapsuleAttached = false;

    private TransferDockFloatBarView mFloatBarView;
    private WindowManager.LayoutParams mFloatBarParams;
    private boolean mFloatBarAttached = false;

    private TransferDockPanel mPanelView;
    private WindowManager.LayoutParams mPanelParams;
    private boolean mPanelAttached = false;
    private ValueAnimator mPanelSlideAnim;
    private int mPanelRestX;
    private int mPanelDragOutX;
    private Rect mLastDockBounds;
    private int mLastDockCornerRadiusPx;
    private int mLastDockScreenW;
    private int mLastDockScreenH;
    private int mPanelEnvTop;
    private int mPanelEnvWidth;
    private int mPanelEnvHeight;
    private int mLastFloatBarColor;
    private boolean mHasFloatBarColor;

    private View mScrimView;
    private WindowManager.LayoutParams mScrimParams;
    private boolean mScrimAttached = false;

    private boolean mBlurAvailable;
    private Consumer<Boolean> mBlurEnabledListener;
    private boolean mBlurListenerRegistered = false;
    private boolean mSidebarEnabled = true;
    /**
     * True once HyperDock has opened the drawer with an explicit anchor rect.
     * From then on the screen-edge handle must stay hidden — HyperDock owns the
     * entry point — so a later config broadcast cannot resurrect it.
     */
    private boolean mAnchorDriven;

    public TransferDockController(Context context) {
        this.mContext = context.getApplicationContext() != null ? context.getApplicationContext() : context;
        this.mWindowManager = (WindowManager) mContext.getSystemService(Context.WINDOW_SERVICE);
        mBlurAvailable = queryBlurAvailable();
        registerBlurListener();
    }

    public void setSidebarEnabled(boolean enabled) {
        if (mDisposed) return;
        mSidebarEnabled = enabled && !mAnchorDriven;
        if (mSidebarEnabled) {
            showFloatBar();
        } else {
            dismissCapsule();
            hideFloatBar();
            if (mPanelAttached) removePanelWindows();
        }
    }

    /** Main-thread teardown; callbacks from a retired runtime cannot re-add windows. */
    public void dispose() {
        mDisposed = true;
        mSidebarEnabled = false;
        mMainHandler.removeCallbacksAndMessages(null);
        if (mBlurListenerRegistered) {
            try { mWindowManager.removeCrossWindowBlurEnabledListener(mBlurEnabledListener); }
            catch (RuntimeException ignored) { }
            mBlurListenerRegistered = false;
        }
        if (mPanelSlideAnim != null) {
            mPanelSlideAnim.removeAllListeners();
            mPanelSlideAnim.cancel();
            mPanelSlideAnim = null;
        }
        for (View view : new View[]{mPanelView, mScrimView, mCapsuleView, mFloatBarView}) {
            if (view == null) continue;
            view.animate().cancel();
            if (view.isAttachedToWindow()) {
                try { mWindowManager.removeViewImmediate(view); } catch (RuntimeException ignored) { }
            }
        }
        mPanelAttached = mScrimAttached = mCapsuleAttached = mFloatBarAttached = false;
        TransferDockDragGuard.setDragging(false);
    }

    private int dp(float value) {
        return (int) (value * mContext.getResources().getDisplayMetrics().density + 0.5f);
    }

    private int resolveWindowType() {
        if ("com.android.systemui".equals(mContext.getPackageName())) {
            return 2024; // TYPE_NAVIGATION_BAR_PANEL (SystemUI root window privilege)
        }
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                : WindowManager.LayoutParams.TYPE_PHONE;
    }

    private boolean queryBlurAvailable() {
        if (Build.VERSION.SDK_INT < 31) {
            return false;
        }
        try {
            return mWindowManager.isCrossWindowBlurEnabled();
        } catch (Throwable t) {
            PortalLog.w(TAG, "isCrossWindowBlurEnabled failed", t);
            return false;
        }
    }

    private void registerBlurListener() {
        if (Build.VERSION.SDK_INT < 31) {
            return;
        }
        mBlurEnabledListener = enabled -> mMainHandler.post(() -> {
            mBlurAvailable = Boolean.TRUE.equals(enabled);
            if (mPanelAttached && mPanelView != null) {
                mPanelView.setBackdropBlurAvailable(mBlurAvailable);
            }
        });
        try {
            mWindowManager.addCrossWindowBlurEnabledListener(mBlurEnabledListener);
            mBlurListenerRegistered = true;
        } catch (Throwable t) {
            PortalLog.w(TAG, "addCrossWindowBlurEnabledListener failed", t);
        }
    }

    private void clearNativePanelBlur(WindowManager.LayoutParams params) {
        if (params == null || Build.VERSION.SDK_INT < 31) {
            return;
        }
        try {
            // Window-level blur is full-display on this HyperOS build.  The
            // panel uses BackgroundBlurDrawable instead for a local region.
            params.setBlurBehindRadius(0);
            params.flags &= ~WindowManager.LayoutParams.FLAG_BLUR_BEHIND;
        } catch (Throwable t) {
            PortalLog.w(TAG, "clear native blur failed", t);
        }
    }

    /**
     * Show the ColorOS TransferDock floating capsule on the right screen edge.
     */
    public void showCapsule(final TransferDockItem item) {
        mMainHandler.post(() -> {
            if (!mSidebarEnabled) return;
            try {
                hideFloatBar();

                if (mPanelAttached && mPanelView != null) {
                    mPanelView.reloadItems();
                    return;
                }

                if (mCapsuleView == null) {
                    mCapsuleView = new TransferDockCapsuleView(mContext);
                    mCapsuleView.setListeners(
                            this::openDrawer,
                            () -> dismissCapsule()
                    );
                }
                mCapsuleView.refreshTheme();

                DisplayMetrics dm = mContext.getResources().getDisplayMetrics();
                int windowType = resolveWindowType();

                if (mCapsuleParams == null) {
                    mCapsuleParams = new WindowManager.LayoutParams(
                            dp(146), dp(112),
                            windowType,
                            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                                    | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                                    | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
                                    | WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
                            PixelFormat.TRANSLUCENT
                    );
                    if (Build.VERSION.SDK_INT >= 28) {
                        mCapsuleParams.layoutInDisplayCutoutMode =
                                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
                    }
                }

                // Keep the +1 capsule centered on the collapsed FloatBar
                // handle (both use the 25% vertical anchor).
                int handleTop = (int) (dm.heightPixels * 0.25f);
                mCapsuleParams.gravity = Gravity.TOP | Gravity.END;
                // The dock panel sits 8dp off the right edge; the capsule
                // must use the same inset instead of being flush to the edge.
                mCapsuleParams.x = dp(8);
                mCapsuleParams.y = handleTop + (dp(68) - dp(112)) / 2;

                if (!mCapsuleAttached) {
                    mWindowManager.addView(mCapsuleView, mCapsuleParams);
                    mCapsuleAttached = true;
                } else {
                    mWindowManager.updateViewLayout(mCapsuleView, mCapsuleParams);
                }

                int totalCount = TransferDockManager.getInstance(mContext).getItemCount();
                mCapsuleView.showSavedItem(item, totalCount);
                PortalLog.i(TAG, "TransferDock capsule displayed: " + item.getTitle());
            } catch (Throwable t) {
                PortalLog.w(TAG, "showCapsule failed", t);
            }
        });
    }

    /**
     * Dismiss the capsule window without spawning the edge FloatBar handle
     * (TransferDock is now opened from the HyperDock sidebar button).
     */
    public void dismissCapsule() {
        mMainHandler.post(() -> {
            if (mCapsuleAttached && mCapsuleView != null) {
                try {
                    mWindowManager.removeView(mCapsuleView);
                } catch (Throwable ignored) {
                }
                mCapsuleAttached = false;
            }
            hideFloatBar();
        });
    }

    /**
     * Edge FloatBar handle is disabled; ensure any attached handle is removed.
     */
    public void showFloatBar() {
        mMainHandler.post(this::showFloatBarImmediate);
    }

    private void showFloatBarImmediate() {
        try {
            if (!mSidebarEnabled || mPanelAttached || mCapsuleAttached) {
                return;
            }
            int count = TransferDockManager.getInstance(mContext).getItemCount();
            if (count <= 0) {
                removeFloatBarImmediate();
                return;
            }

            if (mFloatBarView == null) {
                mFloatBarView = new TransferDockFloatBarView(mContext);
                mFloatBarView.setOnHandleClickListener(this::openDrawer);
            }
            mFloatBarView.refreshTheme();

            DisplayMetrics dm = mContext.getResources().getDisplayMetrics();
            int windowType = resolveWindowType();

            if (mFloatBarParams == null) {
                mFloatBarParams = new WindowManager.LayoutParams(
                        dp(20), dp(68),
                        windowType,
                        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                                | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                                | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
                                | WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
                        PixelFormat.TRANSLUCENT
                );
                if (Build.VERSION.SDK_INT >= 28) {
                    mFloatBarParams.layoutInDisplayCutoutMode =
                            WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
                }
                mFloatBarParams.gravity = Gravity.TOP | Gravity.END;
                mFloatBarParams.x = 0;
            }
            mFloatBarParams.y = (int) (dm.heightPixels * 0.25f);

            if (!mFloatBarAttached) {
                mWindowManager.addView(mFloatBarView, mFloatBarParams);
                mFloatBarAttached = true;
            } else {
                mWindowManager.updateViewLayout(mFloatBarView, mFloatBarParams);
            }
            mFloatBarView.setVisibility(View.VISIBLE);
            PortalLog.i(TAG, "TransferDock FloatBar handle displayed");
        } catch (Throwable t) {
            PortalLog.w(TAG, "showFloatBar failed", t);
        }
    }

    /**
     * Hide ColorOS FloatBar edge handle.
     */
    public void hideFloatBar() {
        mMainHandler.post(() -> {
            if (mFloatBarAttached && mFloatBarView != null) {
                try {
                    mWindowManager.removeView(mFloatBarView);
                } catch (Throwable ignored) {
                }
                mFloatBarAttached = false;
            }
        });
    }

    private void ensureScrim() {
        if (mScrimView == null) {
            mScrimView = new View(mContext);
            mScrimView.setOnClickListener(v -> dismissDrawer());
        }
        mScrimView.setBackgroundColor(TransferDockTheme.scrimColor(mContext));
        // A drag can leave the scrim GONE + NOT_TOUCHABLE; every reopen must
        // restore both flags, otherwise the dim layer silently disappears.
        mScrimView.setVisibility(View.VISIBLE);

        if (mScrimParams == null) {
            mScrimParams = new WindowManager.LayoutParams(
                    WindowManager.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.MATCH_PARENT,
                    resolveWindowType(),
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                            | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                            | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
                            | WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
                    PixelFormat.TRANSLUCENT
            );
            if (Build.VERSION.SDK_INT >= 28) {
                mScrimParams.layoutInDisplayCutoutMode =
                        WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
            }
            mScrimParams.gravity = Gravity.FILL;
        }
        mScrimParams.flags &= ~WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
        if (mScrimAttached) {
            try {
                mWindowManager.updateViewLayout(mScrimView, mScrimParams);
            } catch (Throwable t) {
                PortalLog.w(TAG, "refresh scrim layout failed", t);
            }
        }

        if (!mScrimAttached) {
            mScrimView.setAlpha(0f);
            mWindowManager.addView(mScrimView, mScrimParams);
            mScrimAttached = true;
            mScrimView.animate().alpha(1f).setDuration(300).start();
        } else {
            mScrimView.setVisibility(View.VISIBLE);
            mScrimView.animate().alpha(1f).setDuration(220).start();
        }
    }

    private void removeCapsuleImmediate() {
        if (mCapsuleAttached && mCapsuleView != null) {
            try {
                mWindowManager.removeView(mCapsuleView);
            } catch (Throwable ignored) {
            }
            mCapsuleAttached = false;
        }
    }

    private void removeFloatBarImmediate() {
        if (mFloatBarAttached && mFloatBarView != null) {
            mLastFloatBarColor = mFloatBarView.getCurrentBarColor();
            mHasFloatBarColor = true;
            try {
                mWindowManager.removeView(mFloatBarView);
            } catch (Throwable ignored) {
            }
            mFloatBarAttached = false;
        }
    }

    private TransferDockPanel.MorphEndpoint buildFloatBarEndpoint(
            DisplayMetrics dm, int envTop, int winWidth) {
        int barY = mFloatBarParams != null ? mFloatBarParams.y : (int) (dm.heightPixels * 0.25f);
        float barW = mFloatBarView != null ? mFloatBarView.getVisualBarWidthPx() : dp(5);
        float barH = mFloatBarView != null ? mFloatBarView.getVisualBarHeightPx() : dp(52);
        float barRadius = mFloatBarView != null ? mFloatBarView.getVisualCornerRadiusPx() : dp(2.5f);
        float top = barY + (dp(68) - barH) / 2f - envTop;
        int color;
        if (mFloatBarView != null) {
            color = mFloatBarView.getCurrentBarColor();
        } else if (mHasFloatBarColor) {
            color = mLastFloatBarColor;
        } else {
            color = TransferDockTheme.isNight(mContext) ? 0x33C7C7C7 : 0x33191919;
        }
        return new TransferDockPanel.MorphEndpoint(
                winWidth - barW, top, winWidth, top + barH,
                barRadius, color, true);
    }

    private TransferDockPanel.MorphEndpoint buildCapsuleEndpoint(
            DisplayMetrics dm, int envTop, int winWidth) {
        int handleTop = (int) (dm.heightPixels * 0.25f);
        int capY = mCapsuleParams != null ? mCapsuleParams.y : handleTop + (dp(68) - dp(112)) / 2;
        float tx = mCapsuleView != null ? mCapsuleView.getTranslationX() : 0f;
        float right = winWidth - dp(8) + tx;
        float left = right - dp(146);
        float top = capY - envTop;
        return new TransferDockPanel.MorphEndpoint(
                left, top, right, top + dp(112),
                dp(20), 0, false);
    }

    /**
     * Open the TransferDock drawer panel using the last known HyperDock anchor
     * bounds (if any) or the default two-column dock geometry.
     */
    public void openDrawer() {
        openDrawer(null, 0);
    }

    /**
     * Open the TransferDock drawer panel, optionally anchored directly onto the
     * HyperDock sidebar's screen bounds for a seamless in-place transition.
     */
    public void openDrawer(@Nullable Rect anchorBounds, int cornerRadiusPx) {
        final Rect boundsCopy = anchorBounds != null ? new Rect(anchorBounds) : null;
        if (boundsCopy != null) {
            mAnchorDriven = true;
            mSidebarEnabled = false;
            hideFloatBar();
        }
        mMainHandler.post(() -> {
            // mSidebarEnabled only gates the automatic edge handle; an explicit
            // openDrawer call (from HyperDock or a direct broadcast) must always
            // open the drawer as long as the controller has not been disposed.
            if (mDisposed) return;
            try {
                boolean fromCapsule = mCapsuleAttached && mCapsuleView != null;
                boolean fromFloatBar = !fromCapsule && mFloatBarAttached && mFloatBarView != null;
                if (fromFloatBar) {
                    mLastFloatBarColor = mFloatBarView.getCurrentBarColor();
                    mHasFloatBarColor = true;
                }

                if (mPanelView == null) {
                    mPanelView = new TransferDockPanel(mContext);
                    mPanelView.setOnDismissListener(this::removePanelWindows);
                }
                mPanelView.setController(this);
                mPanelView.setCollapseTargetProvider(() -> {
                    if (!mSidebarEnabled || !mPanelAttached || mPanelParams == null || mPanelParams.x != mPanelRestX) {
                        return null;
                    }
                    if (TransferDockManager.getInstance(mContext).getItemCount() <= 0) {
                        return null;
                    }
                    DisplayMetrics curDm = mContext.getResources().getDisplayMetrics();
                    return buildFloatBarEndpoint(curDm, mPanelEnvTop, mPanelEnvWidth);
                });
                mPanelView.setOnThemeChangedListener(night -> {
                    if (mScrimView != null) {
                        mScrimView.setBackgroundColor(TransferDockTheme.scrimColor(night));
                    }
                });

                if (!mPanelAttached) {
                    ensureScrim();
                } else if (mScrimView != null) {
                    mScrimView.setVisibility(View.VISIBLE);
                    mScrimView.setBackgroundColor(TransferDockTheme.scrimColor(mContext));
                    mScrimView.animate().cancel();
                    mScrimView.animate().alpha(1f).setDuration(260).start();
                    if (mScrimParams != null) {
                        mScrimParams.flags &= ~WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
                        try {
                            mWindowManager.updateViewLayout(mScrimView, mScrimParams);
                        } catch (Throwable t) {
                            PortalLog.w(TAG, "restore scrim layout failed", t);
                        }
                    }
                }

                mPanelView.setBackdropBlurAvailable(mBlurAvailable);

                DisplayMetrics dm = mContext.getResources().getDisplayMetrics();
                if (boundsCopy != null && boundsCopy.width() >= dp(72) && boundsCopy.height() >= dp(160)) {
                    mLastDockBounds = new Rect(boundsCopy);
                    mLastDockCornerRadiusPx = cornerRadiusPx;
                    mLastDockScreenW = dm.widthPixels;
                    mLastDockScreenH = dm.heightPixels;
                }

                Rect activeBounds = null;
                int activeCornerRadius = 0;
                if (mLastDockBounds != null
                        && mLastDockScreenW == dm.widthPixels
                        && mLastDockScreenH == dm.heightPixels) {
                    activeBounds = mLastDockBounds;
                    activeCornerRadius = mLastDockCornerRadiusPx;
                }

                int panelWidth;
                int panelHeight;
                int panelTop;
                int panelRestX;
                boolean alignRight;

                if (activeBounds != null) {
                    panelWidth = Math.max(dp(104), Math.min(activeBounds.width(), dm.widthPixels - dp(24)));
                    panelHeight = Math.max(dp(240), Math.min(activeBounds.height(), dm.heightPixels - dp(48)));
                    panelTop = Math.max(dp(20), Math.min(activeBounds.top, Math.max(dp(20), dm.heightPixels - panelHeight - dp(8))));
                    alignRight = (activeBounds.left + activeBounds.right) >= dm.widthPixels;
                    panelRestX = alignRight
                            ? Math.max(dp(4), dm.widthPixels - activeBounds.right)
                            : Math.max(dp(4), activeBounds.left);
                } else {
                    panelWidth = dp(132);
                    int defaultH = (int) (dm.heightPixels * 0.58f);
                    panelHeight = Math.min(Math.max(defaultH, dp(420)), Math.max(dp(360), dm.heightPixels - dp(120)));
                    panelTop = Math.max(dp(24), dm.heightPixels - panelHeight - dp(24));
                    alignRight = true;
                    panelRestX = dp(12);
                }

                mPanelView.setPanelGeometry(panelWidth, panelHeight, activeCornerRadius, alignRight);
                mPanelView.refreshTheme();

                int barAnchorTop = (int) (dm.heightPixels * 0.25f);
                int barY = mFloatBarParams != null ? mFloatBarParams.y : barAnchorTop;
                float barH = mFloatBarView != null ? mFloatBarView.getVisualBarHeightPx() : dp(52);
                int barScreenTop = (int) Math.floor(barY + (dp(68) - barH) / 2f);
                int barScreenBottom = (int) Math.ceil(barScreenTop + barH);
                int capScreenTop = mCapsuleParams != null ? mCapsuleParams.y : barAnchorTop + (dp(68) - dp(112)) / 2;
                int capScreenBottom = capScreenTop + dp(112);

                int slackLeft = alignRight ? dp(12) : panelRestX;
                int slackRight = alignRight ? panelRestX : dp(12);
                int slackV = dp(16);
                mPanelEnvWidth = slackLeft + panelWidth + slackRight;
                mPanelEnvTop = Math.max(0, Math.min(panelTop, Math.min(barScreenTop, capScreenTop)) - slackV);
                int envBottom = Math.max(panelTop + panelHeight, Math.max(barScreenBottom, capScreenBottom)) + slackV;
                mPanelEnvHeight = envBottom - mPanelEnvTop;

                TransferDockPanel.MorphEndpoint morphOrigin;
                if (activeBounds != null) {
                    // Grow out of the HyperDock tile: convert the screen-space
                    // dock rect into the envelope's window-local coordinates.
                    int localLeft;
                    int localRight;
                    if (alignRight) {
                        localRight = mPanelEnvWidth - (dm.widthPixels - activeBounds.right);
                        localLeft = localRight - activeBounds.width();
                    } else {
                        localLeft = activeBounds.left;
                        localRight = localLeft + activeBounds.width();
                    }
                    float originRadius = activeCornerRadius > 0 ? activeCornerRadius : dp(20);
                    morphOrigin = new TransferDockPanel.MorphEndpoint(
                            localLeft,
                            activeBounds.top - mPanelEnvTop,
                            localRight,
                            activeBounds.top - mPanelEnvTop + activeBounds.height(),
                            originRadius,
                            0,
                            false);
                } else if (fromCapsule) {
                    morphOrigin = buildCapsuleEndpoint(dm, mPanelEnvTop, mPanelEnvWidth);
                } else {
                    morphOrigin = buildFloatBarEndpoint(dm, mPanelEnvTop, mPanelEnvWidth);
                }

                removeCapsuleImmediate();
                removeFloatBarImmediate();

                int flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        // The panel slides mostly off the edge while a
                        // card is being dragged; allow that negative x offset.
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
                        | WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED;

                if (mPanelParams == null) {
                    mPanelParams = new WindowManager.LayoutParams(
                            mPanelEnvWidth, mPanelEnvHeight,
                            resolveWindowType(),
                            flags,
                            PixelFormat.TRANSLUCENT
                    );
                    if (Build.VERSION.SDK_INT >= 28) {
                        mPanelParams.layoutInDisplayCutoutMode =
                                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
                    }
                } else {
                    mPanelParams.width = mPanelEnvWidth;
                    mPanelParams.height = mPanelEnvHeight;
                    mPanelParams.flags = flags;
                }
                mPanelParams.gravity = Gravity.TOP | (alignRight ? Gravity.END : Gravity.START);
                mPanelRestX = 0;
                // Slide the whole envelope off the anchored edge while a card is
                // being dragged out, leaving a 36dp grab strip on screen.
                mPanelDragOutX = dp(36) - mPanelEnvWidth;
                mPanelParams.x = mPanelRestX;
                mPanelParams.y = mPanelEnvTop;
                clearNativePanelBlur(mPanelParams);

                mPanelView.setRestBounds(slackLeft, panelTop - mPanelEnvTop);

                if (!mPanelAttached) {
                    mWindowManager.addView(mPanelView, mPanelParams);
                    mPanelAttached = true;
                } else {
                    mWindowManager.updateViewLayout(mPanelView, mPanelParams);
                }

                mPanelView.reloadItems();
                mPanelView.showWithMorph(morphOrigin);
                PortalLog.i(TAG, "TransferDock drawer panel opened w=" + panelWidth
                        + " h=" + panelHeight + " top=" + panelTop
                        + " anchored=" + (activeBounds != null) + " right=" + alignRight);
            } catch (Throwable t) {
                PortalLog.w(TAG, "openDrawer failed", t);
            }
        });
    }

    /**
     * Called when user starts dragging a card out of the drawer.
     * Both the panel and the scrim become non-touchable so the target app
     * below can receive the drop.
     */
    /**
     * The payload is back over the transfer dock: expand the panel so the
     * user can see where it will land.  The drag itself is not interrupted;
     * moving out again slides the panel aside.
     */
    public void onPanelDragEntered() {
        mMainHandler.post(() -> animatePanelTo(mPanelRestX, 260));
    }

    /**
     * The payload left the transfer dock again: slide the panel aside so it
     * stops covering app targets.  Called repeatedly while the drag crosses
     * the panel edge.
     */
    public void onPanelDragExited() {
        mMainHandler.post(() -> animatePanelTo(mPanelDragOutX, 220));
    }

    public void onPanelDragStarted() {
        notifyTransferDockDragState(true);
        mMainHandler.post(() -> {
            if (mPanelAttached && mPanelView != null && mPanelParams != null) {
                try {
                    // Keep the panel touchable so its own drag listener can
                    // detect the payload coming back.  It is moved almost
                    // entirely off-screen, so it does not cover app targets.
                    mPanelParams.flags &= ~WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
                    mWindowManager.updateViewLayout(mPanelView, mPanelParams);
                    animatePanelTo(mPanelDragOutX, 240);
                } catch (Throwable t) {
                    PortalLog.w(TAG, "onPanelDragStarted panel failed", t);
                }
            }
            if (mScrimAttached && mScrimView != null && mScrimParams != null) {
                try {
                    mScrimView.setVisibility(View.GONE);
                    mScrimParams.flags |= WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
                    mWindowManager.updateViewLayout(mScrimView, mScrimParams);
                } catch (Throwable t) {
                    PortalLog.w(TAG, "onPanelDragStarted scrim failed", t);
                }
            }
            PortalLog.i(TAG, "onPanelDragStarted: panel moved aside, scrim hidden");
        });
    }

    /**
     * Called when the drag ends (either dropped into an app or cancelled).
     */
    public void onPanelDragEnded(boolean success) {
        notifyTransferDockDragState(false);
        mMainHandler.post(() -> {
            PortalLog.i(TAG, "onPanelDragEnded success=" + success);
            if (success) {
                // The drag hid the scrim.  Restore it before the exit
                // animation; otherwise the next open reuses a GONE,
                // non-touchable scrim and the dim layer is missing.
                if (mScrimAttached && mScrimView != null && mScrimParams != null) {
                    try {
                        mScrimParams.flags &= ~WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
                        mScrimView.setVisibility(View.VISIBLE);
                        mScrimView.setAlpha(1f);
                        mWindowManager.updateViewLayout(mScrimView, mScrimParams);
                    } catch (Throwable t) {
                        PortalLog.w(TAG, "restore scrim after drag failed", t);
                    }
                }
                dismissDrawer();
                Toast.makeText(mContext, "已拖出发送", Toast.LENGTH_SHORT).show();
            } else {
                if (mPanelAttached && mPanelView != null && mPanelParams != null) {
                    try {
                        mPanelParams.flags &= ~WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
                        mWindowManager.updateViewLayout(mPanelView, mPanelParams);
                    } catch (Throwable t) {
                        PortalLog.w(TAG, "restore panel failed", t);
                    }
                    mPanelView.restoreFromDrag();
                    animatePanelTo(mPanelRestX, 300);
                }
                if (mScrimAttached && mScrimView != null && mScrimParams != null) {
                    try {
                        mScrimParams.flags &= ~WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
                        mWindowManager.updateViewLayout(mScrimView, mScrimParams);
                        mScrimView.setVisibility(View.VISIBLE);
                        mScrimView.setAlpha(1f);
                    } catch (Throwable t) {
                        PortalLog.w(TAG, "restore scrim failed", t);
                    }
                }
            }
        });
    }

    private void animatePanelTo(int targetX, long duration) {
        if (!mPanelAttached || mPanelView == null || mPanelParams == null) {
            return;
        }
        if (mPanelSlideAnim != null) {
            mPanelSlideAnim.cancel();
            mPanelSlideAnim = null;
        }
        final int startX = mPanelParams.x;
        if (startX == targetX) {
            return;
        }
        ValueAnimator animator = ValueAnimator.ofInt(startX, targetX);
        animator.setDuration(duration);
        animator.setInterpolator(new PathInterpolator(0.2f, 0f, 0f, 1f));
        animator.addUpdateListener(animation -> {
            if (!mPanelAttached || mPanelParams == null) {
                return;
            }
            mPanelParams.x = (Integer) animation.getAnimatedValue();
            try {
                mWindowManager.updateViewLayout(mPanelView, mPanelParams);
            } catch (Throwable t) {
                PortalLog.w(TAG, "panel slide update failed", t);
            }
        });
        animator.addListener(new android.animation.AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(android.animation.Animator animation) {
                if (mPanelSlideAnim == animation) {
                    mPanelSlideAnim = null;
                }
            }
        });
        mPanelSlideAnim = animator;
        animator.start();
    }

    /**
     * Start the panel exit animation.  The panel's dismiss callback removes
     * both windows once the slide-out has finished.
     */
    public void dismissDrawer() {
        mMainHandler.post(() -> {
            if (mPanelAttached && mPanelView != null) {
                if (mScrimView != null) {
                    mScrimView.animate().cancel();
                    mScrimView.animate().alpha(0f).setDuration(320).start();
                }
                mPanelView.dismissWithAnim();
            } else {
                removePanelWindows();
            }
        });
    }

    public void refreshPanelItems() {
        mMainHandler.post(() -> {
            if (mPanelAttached && mPanelView != null) {
                mPanelView.reloadItems();
            }
        });
    }

    private void notifyTransferDockDragState(boolean dragging) {
        TransferDockDragGuard.setDragging(dragging);
        try {
            Intent intent = new Intent(TransferDockDragGuard.ACTION_STATE);
            intent.setPackage("com.android.systemui");
            intent.putExtra("state", dragging ? 1 : 0);
            mContext.sendBroadcast(intent);
        } catch (Throwable t) {
            PortalLog.w(TAG, "notify transfer dock drag state failed", t);
        }
    }

    private void removePanelWindows() {
        notifyTransferDockDragState(false);
        if (mPanelSlideAnim != null) {
            mPanelSlideAnim.cancel();
            mPanelSlideAnim = null;
        }
        if (mPanelAttached && mPanelView != null) {
            try {
                mWindowManager.removeView(mPanelView);
            } catch (Throwable ignored) {
            }
            mPanelAttached = false;
        }
        if (mScrimAttached && mScrimView != null) {
            try {
                mWindowManager.removeView(mScrimView);
            } catch (Throwable ignored) {
            }
            mScrimAttached = false;
        }
        if (mScrimView != null && mScrimParams != null) {
            mScrimParams.flags &= ~WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
            mScrimView.setVisibility(View.VISIBLE);
            mScrimView.setAlpha(1f);
        }
        if (TransferDockManager.getInstance(mContext).getItemCount() > 0) {
            showFloatBarImmediate();
        } else {
            removeFloatBarImmediate();
        }
    }
}
