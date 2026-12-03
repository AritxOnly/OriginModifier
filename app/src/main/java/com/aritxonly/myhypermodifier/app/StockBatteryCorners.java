package com.aritxonly.myhypermodifier;

import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.widget.ImageView;

/** A per-icon clip around the four shoulders of the stock OriginOS 7 battery body. */
final class StockBatteryCorners {
    private final Rect lastBounds = new Rect();
    private final Matrix lastImageMatrix = new Matrix();
    private final Matrix viewportToView = new Matrix();
    private final Path cut = new Path();
    private final Path keep = new Path();
    private int lastPercent, lastPaddingLeft, lastPaddingTop;
    private boolean lastVertical;

    int clip(Canvas canvas, ImageView icon, Drawable body, boolean vertical, int percent) {
        if (percent <= 0 || body == null) return 0;
        Rect bounds = body.getBounds();
        Drawable image = icon.getDrawable();
        if (bounds.isEmpty() || image == null) return 0;
        int left = icon.getPaddingLeft();
        int top = icon.getPaddingTop();
        // ImageView.getImageMatrix() creates a new identity Matrix when the drawable
        // already fits. Both vivo views normally take this identity path.
        Rect imageBounds = image.getBounds();
        ImageView.ScaleType scaleType = icon.getScaleType();
        boolean fits = imageBounds.width() == icon.getWidth() - left - icon.getPaddingRight()
                && imageBounds.height() == icon.getHeight() - top - icon.getPaddingBottom();
        Matrix matrix = scaleType == ImageView.ScaleType.FIT_XY || (fits && scaleType != ImageView.ScaleType.MATRIX)
                ? Matrix.IDENTITY_MATRIX : icon.getImageMatrix();
        return clip(canvas, bounds, vertical, percent, matrix, left, top);
    }

    /** The settings preview draws the horizontal battery directly into these canvas bounds. */
    int clip(Canvas canvas, Rect bounds, int percent) {
        if (percent <= 0 || bounds.isEmpty()) return 0;
        return clip(canvas, bounds, false, percent, Matrix.IDENTITY_MATRIX, 0, 0);
    }

    private int clip(Canvas canvas, Rect bounds, boolean vertical, int percent, Matrix matrix, int left, int top) {
        percent = Math.min(100, percent);
        if (percent != lastPercent || vertical != lastVertical || !bounds.equals(lastBounds)
                || left != lastPaddingLeft || top != lastPaddingTop || !lastImageMatrix.equals(matrix)) {
            rebuild(bounds, vertical, percent, matrix, left, top);
        }
        int save = canvas.save();
        canvas.clipOutPath(cut);
        return save;
    }

    private void rebuild(Rect bounds, boolean vertical, int percent, Matrix matrix, int left, int top) {
        // Local viewport and electrode shoulders from vivo_battery[_full_icon].xml
        // and vivo_vertical_[full_]battery_icon.xml. The two horizontal resources
        // differ by <0.03 viewport units at the body edge and share this cap envelope.
        float width = vertical ? 7.5f : 21.09f;
        float height = 12f;
        float bodyTop = vertical ? .579f : 0f;
        float bodyRight = vertical ? width : 20.06f;
        float stockRadius = vertical ? 1.6f : 2.8f;
        float maxRadius = Math.min(bodyRight, height - bodyTop) / 2f;
        float radius = stockRadius + (maxRadius - stockRadius) * percent / 100f;
        keep.rewind();
        keep.addRoundRect(0f, bodyTop, bodyRight, height, radius, radius, Path.Direction.CW);
        if (vertical) {
            keep.addRect(2.56f, 0f, 4.94f, height / 2f, Path.Direction.CW);
        } else {
            keep.addRect(bodyRight / 2f, 3.74f, width, 8.25f, Path.Direction.CW);
        }
        cut.rewind();
        cut.addRect(0f, 0f, width, height, Path.Direction.CW);
        if (!cut.op(keep, Path.Op.DIFFERENCE)) cut.rewind();
        viewportToView.setScale(bounds.width() / width, bounds.height() / height);
        viewportToView.postTranslate(bounds.left, bounds.top);
        viewportToView.postConcat(matrix);
        viewportToView.postTranslate(left, top);
        cut.transform(viewportToView);

        lastBounds.set(bounds);
        lastImageMatrix.set(matrix);
        lastPaddingLeft = left;
        lastPaddingTop = top;
        lastVertical = vertical;
        lastPercent = percent;
    }
}
