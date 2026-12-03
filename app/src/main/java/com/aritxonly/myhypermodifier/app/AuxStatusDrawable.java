package com.aritxonly.myhypermodifier;

import android.content.res.Resources;
import android.graphics.Rect;
import android.graphics.drawable.Animatable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.DrawableWrapper;
import android.view.View;

/** Intrinsic slot and artwork bounds for static auxiliary status glyphs. Tint and drawing stay with the child. */
final class AuxStatusDrawable extends DrawableWrapper {
    private final StatusIconConfig.Geometry geometry;
    private final int stockWidth, slotWidth, start, end;

    static Drawable wrap(Drawable drawable, StatusIconConfig.Geometry geometry, Resources resources) {
        if (drawable instanceof AuxStatusDrawable wrapper) drawable = wrapper.getDrawable();
        if (drawable == null || StatusIconConfig.DEFAULT_GEOMETRY.equals(geometry)
                || drawable instanceof Animatable || drawable.getCurrent() instanceof Animatable
                || drawable.getIntrinsicWidth() <= 0 || drawable.getIntrinsicHeight() <= 0) return drawable;
        return new AuxStatusDrawable(drawable, geometry, resources.getDisplayMetrics().density);
    }

    private AuxStatusDrawable(Drawable child, StatusIconConfig.Geometry geometry, float density) {
        super(child);
        this.geometry = geometry;
        stockWidth = child.getIntrinsicWidth();
        slotWidth = geometry.slotWidthDp() < 0 ? stockWidth : Math.max(1, Math.round(geometry.slotWidthDp() * density));
        start = Math.round(Math.max(0, geometry.startMarginDp()) * density);
        end = Math.round(Math.max(0, geometry.endMarginDp()) * density);
    }

    @Override public int getIntrinsicWidth() { return slotWidth + start + end; }

    @Override protected void onBoundsChange(Rect bounds) {
        Drawable child = getDrawable();
        if (geometry == null || child == null) return;
        float unitX = bounds.width() / (float) getIntrinsicWidth();
        int leftMargin = getLayoutDirection() == View.LAYOUT_DIRECTION_RTL ? end : start;
        float centerX = bounds.left + unitX * (leftMargin + slotWidth * .5f);
        float halfWidth = unitX * stockWidth * geometry.sizePercent() / 200f;
        float halfHeight = bounds.height() * geometry.sizePercent() * geometry.heightPercent() / 20000f;
        float centerY = bounds.exactCenterY();
        child.setBounds(Math.round(centerX - halfWidth), Math.round(centerY - halfHeight),
                Math.round(centerX + halfWidth), Math.round(centerY + halfHeight));
    }

    @Override public boolean onLayoutDirectionChanged(int direction) {
        super.onLayoutDirectionChanged(direction);
        onBoundsChange(getBounds());
        return true;
    }
}
