package com.aritxonly.myhypermodifier;

import android.content.res.Resources;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.InsetDrawable;
import android.view.View;
import android.view.Gravity;
import android.widget.LinearLayout;
import java.lang.ref.WeakReference;

/** The ROM bottom-aligns the two wrap-content activity images next to the signal bars. */
final class MobileRedrawActivity extends InsetDrawable {
    static final float BOTTOM_INSET_DP = 0.784f;

    private MobileRedrawActivity(Drawable arrow, int bottom) {
        super(arrow, 0, 0, 0, bottom);
    }

    static int towardBars(Resources resources) {
        return Math.round(.5f * resources.getDisplayMetrics().density);
    }

    private static int offset(Resources resources) {
        return Math.round(BOTTOM_INSET_DP * resources.getDisplayMetrics().density);
    }

    /** The live ROM assigns the arrows in XML and subsequently changes only image alpha. */
    static final class Position extends WeakReference<View> implements View.OnLayoutChangeListener {
        private boolean enabled, owned;
        private int stock, applied;
        private float originalX, appliedX;

        private final WeakReference<LinearLayout> signalRow;
        private int originalWidth, appliedWidth, originalGravity, appliedGravity;
        private boolean ownsRow;

        Position(View container) {
            super(container);
            // The extracted vivo layout has a wrap-content horizontal row: activity, then signal.
            LinearLayout row = container.getParent() instanceof LinearLayout parent
                    && parent.getOrientation() == LinearLayout.HORIZONTAL && parent.getChildCount() == 2
                    && parent.getChildAt(0) == container ? parent : null;
            signalRow = new WeakReference<>(row);
        }

        void setEnabled(boolean next) {
            if (next == enabled) return;
            enabled = next;
            View container = get();
            if (container == null) return;
            LinearLayout row = signalRow.get();
            View observed = row != null ? row : container;
            if (next) observed.addOnLayoutChangeListener(this);
            else observed.removeOnLayoutChangeListener(this);
            apply(container);
        }

        @Override public void onLayoutChange(View view, int l, int t, int r, int b, int ol, int ot, int or, int ob) {
            // Layout also refreshes the pixel offset after density or OEM layout-param changes.
            View container = get();
            if (enabled && container != null) apply(container);
        }

        private void apply(View container) {
            LinearLayout row = signalRow.get();
            if (row != null) reserveSignalSlot(row);
            if (!(container.getLayoutParams() instanceof LinearLayout.LayoutParams params)) return;
            if (!owned || params.bottomMargin != applied) stock = params.bottomMargin;
            float x = container.getTranslationX();
            if (!owned || x != appliedX) originalX = x;
            appliedX = originalX + (enabled ? towardBars(container.getResources()) : 0);
            if (x != appliedX) container.setTranslationX(appliedX);
            owned = enabled;
            applied = stock + (enabled ? offset(container.getResources()) : 0);
            if (params.bottomMargin != applied) {
                params.bottomMargin = applied;
                container.setLayoutParams(params);
            }
        }

        private void reserveSignalSlot(LinearLayout row) {
            int width = row.getMinimumWidth();
            int gravity = row.getGravity();
            if (!ownsRow || width != appliedWidth) originalWidth = width;
            if (!ownsRow || gravity != appliedGravity) originalGravity = gravity;
            // Match the editor's 3.36dp activity slot even when the ROM removes it during Wi-Fi use.
            // LinearLayout aligns the bars at END in its normal measure/layout pass.
            float density = row.getResources().getDisplayMetrics().density;
            appliedWidth = enabled ? Math.max(originalWidth,
                    Math.round(3.36f * density) + Math.round(17.64f * density)) : originalWidth;
            appliedGravity = enabled ? (originalGravity & ~Gravity.RELATIVE_HORIZONTAL_GRAVITY_MASK)
                    | Gravity.END : originalGravity;
            ownsRow = enabled;
            if (width != appliedWidth) row.setMinimumWidth(appliedWidth);
            if (gravity != appliedGravity) row.setGravity(appliedGravity);
        }
    }

    static Drawable wrap(Drawable arrow, Resources resources) {
        if (arrow == null || arrow instanceof MobileRedrawActivity ||
                arrow.getIntrinsicWidth() <= 0 || arrow.getIntrinsicHeight() <= 0) return arrow;
        int bottom = offset(resources);
        // Adding to intrinsic height keeps the glyph at its original dimensions. The inset
        // moves its baseline up, even when the two overlaid views switch from up to down.
        return bottom == 0 ? arrow : new MobileRedrawActivity(arrow, bottom);
    }
}
