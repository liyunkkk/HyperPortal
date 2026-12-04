// SPDX-License-Identifier: GPL-3.0-or-later
package com.github.leaf.hyperportal.view;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.animation.PathInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;

/** Native-view styling for the focus host; does not change the ColorOS bottom/right shelf. */
final class IslandAppBarItemView extends FrameLayout {
    static final int WIDTH_DP = 64;
    static final int HEIGHT_DP = 88;
    static final long DROP_FEEDBACK_MS = 280L;
    private static final int SELECTION_COLOR = 0xFF2C2C2E;
    private static final int LABEL_COLOR = 0xFF9C9CA1;
    private static final float HOVER_SCALE = 1.08f;
    private static final PathInterpolator MOTION = new PathInterpolator(0.2f, 0f, 0.2f, 1f);

    private final float density;
    private final Paint selectionPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final ImageView icon;
    private final TextView label;
    private ValueAnimator selectionAnimator;
    private ValueAnimator dropAnimator;
    private float selection;
    private boolean highlighted;

    IslandAppBarItemView(Context context, ColorOSDockBar.DockItem item, Drawable drawable) {
        super(context);
        density = getResources().getDisplayMetrics().density;
        setTag(item);
        setWillNotDraw(false);
        setClipChildren(false);
        setContentDescription(item.label);
        setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);

        label = new TextView(context);
        label.setId(ColorOSDockBar.ID_TEXT);
        label.setText(item.label);
        label.setTextColor(LABEL_COLOR);
        label.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 10);
        label.setSingleLine(true);
        label.setEllipsize(TextUtils.TruncateAt.END);
        label.setGravity(Gravity.CENTER);
        label.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        LayoutParams labelParams = new LayoutParams(dp(58), dp(18), Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        labelParams.topMargin = dp(6);
        addView(label, labelParams);

        icon = new ImageView(context);
        icon.setId(ColorOSDockBar.ID_ICON);
        icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
        icon.setImageDrawable(drawable);
        icon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        LayoutParams iconParams = new LayoutParams(dp(44), dp(44), Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        iconParams.bottomMargin = dp(10);
        addView(icon, iconParams);
    }

    private int dp(float value) { return Math.round(value * density); }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        selectionPaint.setColor(SELECTION_COLOR);
        selectionPaint.setAlpha(Math.round(255 * selection));
        canvas.drawRoundRect(dp(2), dp(2), getWidth() - dp(2), getHeight() - dp(2),
                dp(14), dp(14), selectionPaint);
    }

    void setHighlighted(boolean value, boolean animate) {
        if (highlighted == value && animate) return;
        highlighted = value;
        setSelected(value);
        label.setTypeface(Typeface.DEFAULT, value ? Typeface.BOLD : Typeface.NORMAL);
        cancelAnimations();
        float target = value ? 1f : 0f;
        if (!animate) {
            applySelection(target);
            return;
        }
        selectionAnimator = ValueAnimator.ofFloat(selection, target);
        selectionAnimator.setDuration(140L);
        selectionAnimator.setInterpolator(MOTION);
        selectionAnimator.addUpdateListener(animation -> applySelection((Float) animation.getAnimatedValue()));
        selectionAnimator.start();
    }

    private void applySelection(float progress) {
        selection = progress;
        float scale = 1f + (HOVER_SCALE - 1f) * progress;
        icon.setScaleX(scale);
        icon.setScaleY(scale);
        label.setTextColor(Color.rgb(
                Math.round(Color.red(LABEL_COLOR) + (255 - Color.red(LABEL_COLOR)) * progress),
                Math.round(Color.green(LABEL_COLOR) + (255 - Color.green(LABEL_COLOR)) * progress),
                Math.round(Color.blue(LABEL_COLOR) + (255 - Color.blue(LABEL_COLOR)) * progress)));
        invalidate();
    }

    void playDropFeedback() {
        float startScale = icon.getScaleX();
        setHighlighted(true, false);
        // The 1.24x peak stays inside the item and below its label, including clipping by the host.
        dropAnimator = ValueAnimator.ofFloat(startScale, 1.24f, 1f);
        dropAnimator.setDuration(DROP_FEEDBACK_MS);
        dropAnimator.setInterpolator(MOTION);
        dropAnimator.addUpdateListener(animation -> {
            float scale = (Float) animation.getAnimatedValue();
            icon.setScaleX(scale);
            icon.setScaleY(scale);
        });
        dropAnimator.start();
    }

    private void cancelAnimations() {
        if (selectionAnimator != null) {
            selectionAnimator.cancel();
            selectionAnimator = null;
        }
        if (dropAnimator != null) {
            dropAnimator.cancel();
            dropAnimator = null;
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        cancelAnimations();
        super.onDetachedFromWindow();
    }
}
