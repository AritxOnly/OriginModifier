package com.aritxonly.myhypermodifier;

import android.graphics.Matrix;
import android.graphics.Path;

/** The target is in displayed pixels. A folder builder can rasterize in a different pixel grid. */
record SmallFolderShape(float radius, int percent, boolean dockArc) {
    static final SmallFolderShape STOCK = new SmallFolderShape(-1f, -1, false);

    static boolean matches(int columns, int rows) {
        return rows == 1 && (columns == 1 || columns == 2);
    }

    boolean active() { return radius >= 0f || percent >= 0; }

    float rasterRadius(float width, float height, float displaySide) {
        float side = Math.min(width, height);
        if (side <= 0 || !active()) return 0;
        if (radius >= 0) {
            float scale = displaySide > 0 ? side / displaySide : 1f;
            return Math.min(side * .5f, radius * scale);
        }
        return Math.min(side * .5f, side * percent * .014f);
    }

    // The blur compositor takes a circular radius. Match the diagonal inset of the
    // icon's superellipse instead of treating its full extent as a circular radius.
    float materialRadius(float width, float height) {
        float side = Math.min(width, height);
        float extent = side > 0 ? rasterRadius(width, height, 0) : Math.max(0, radius);
        if (dockArc || percent == 50) return extent;
        float exponent = percent < 0 || side <= 0 ? 3f
                : PackageIconShape.cornerExponent(side * percent / 100f * 1.4f, side / 2f);
        return (float) (extent * (1 - Math.pow(.5, 1 / exponent)) / (1 - Math.sqrt(.5)));
    }

    Path path(float left, float top, float right, float bottom, float displaySide) {
        float width = right - left, height = bottom - top;
        if (!(width > 0 && height > 0) || !active()) return null;
        float r = rasterRadius(width, height, displaySide);
        if (dockArc || percent == 50) {
            Path result = new Path();
            result.addRoundRect(left, top, right, bottom, r, r, Path.Direction.CW);
            return result;
        }
        // Construct in the launcher's icon coordinate space, then place it in the padded template.
        int w = Math.max(1, Math.round(width)), h = Math.max(1, Math.round(height));
        Path result = PackageIconShape.contour(w, h, radius >= 0 ? r : -1f, radius >= 0 ? -1 : percent);
        Matrix place = new Matrix();
        place.setScale(width / w, height / h);
        place.postTranslate(left, top);
        result.transform(place);
        return result;
    }
}
