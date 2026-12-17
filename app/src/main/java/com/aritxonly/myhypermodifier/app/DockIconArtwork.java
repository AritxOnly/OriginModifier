package com.aritxonly.myhypermodifier;

import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Shader;
import android.graphics.drawable.AdaptiveIconDrawable;
import android.graphics.drawable.Drawable;
import androidx.core.graphics.ColorUtils;

/** Renders private Dock and folder artwork in the displayed icon's coordinates. */
final class DockIconArtwork {
    private DockIconArtwork() {}

    static Bitmap render(Bitmap themed, int visibleWidth, int visibleHeight, float targetRadiusPx,
                         float desktopRadiusPx, int desktopPercent, AdaptiveIconDrawable adaptive) {
        if (visibleWidth <= 0 || visibleHeight <= 0
                || !Float.isFinite(targetRadiusPx) || targetRadiusPx < 0) return null;

        float fitted = DesktopRadiusSettings.fitRadius(targetRadiusPx, visibleWidth, visibleHeight);
        Path target = new Path();
        target.addRoundRect(0, 0, visibleWidth, visibleHeight, fitted, fitted, Path.Direction.CW);
        return render(themed, visibleWidth, visibleHeight, target, desktopRadiusPx, desktopPercent, adaptive);
    }

    static Bitmap renderDesktop(Bitmap themed, int visibleWidth, int visibleHeight, float desktopPx,
                                int percent, AdaptiveIconDrawable adaptive) {
        if (visibleWidth <= 0 || visibleHeight <= 0 || !Float.isFinite(desktopPx)
                || (desktopPx < 0 && percent < 0)) return null;
        Path target = PackageIconShape.contour(visibleWidth, visibleHeight, desktopPx, percent);
        // The folder cache can contain OEM-shaped pixels even with desktop rounding active.
        return render(themed, visibleWidth, visibleHeight, target, -1f, -1, adaptive);
    }

    private static Bitmap render(Bitmap themed, int visibleWidth, int visibleHeight, Path target,
                                 float desktopRadiusPx, int desktopPercent, AdaptiveIconDrawable adaptive) {
        if (themed == null || themed.isRecycled() || themed.getConfig() == Bitmap.Config.HARDWARE) return null;
        int width = themed.getWidth(), height = themed.getHeight();
        Matrix toBitmap = new Matrix();
        toBitmap.setScale((float) width / visibleWidth, (float) height / visibleHeight);
        target.transform(toBitmap);

        Bitmap content = themed;
        // An adaptive icon's viewport is square. A stretched or padded glyph has no reliable
        // correspondence between its corners and the app resource's unmasked layers.
        if (adaptive != null && visibleWidth == visibleHeight && width == height) {
            Path previous = null;
            if (desktopRadiusPx >= 0 || desktopPercent >= 0) {
                previous = PackageIconShape.contour(visibleWidth, visibleHeight, desktopRadiusPx, desktopPercent);
                previous.transform(toBitmap);
            }
            Path exposed = new Path();
            if (previous == null || (exposed.op(target, previous, Path.Op.DIFFERENCE) && !exposed.isEmpty())) {
                // Some adaptive layers contain hardware bitmaps that a software canvas cannot draw.
                try { content = restoreCorners(themed, previous, adaptive); }
                catch (IllegalArgumentException | IllegalStateException unsupported) { content = themed; }
            }
        }

        Bitmap output = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        output.setDensity(themed.getDensity());
        new Canvas(output).drawPath(target, bitmapPaint(content));
        return output;
    }

    private static Paint bitmapPaint(Bitmap bitmap) {
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setShader(new BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP));
        return paint;
    }

    private static Bitmap restoreCorners(Bitmap themed, Path previous, AdaptiveIconDrawable adaptive) {
        Drawable.ConstantState state = adaptive.getConstantState();
        if (state == null || !(state.newDrawable().mutate() instanceof AdaptiveIconDrawable copy)
                || copy.getBackground() == null) return themed;
        int side = themed.getWidth();
        if (side < 12) return themed;
        copy.setState(adaptive.getState());
        copy.setLayoutDirection(adaptive.getLayoutDirection());
        copy.setBounds(0, 0, side, side);
        // setBounds positions the individual layers with the platform's adaptive-icon inset.
        Bitmap raw = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(raw);
        copy.getBackground().draw(canvas);
        if (copy.getForeground() != null) copy.getForeground().draw(canvas);

        // A themed pack can replace an app's whole design. Compare the colors immediately
        // inside the four straight edges before extending any of them with package artwork.
        int middle = side / 2, far = side - 1;
        if (!matchingEdge(themed, raw, middle, 0) || !matchingEdge(themed, raw, middle, far)
                || !matchingEdge(themed, raw, 0, middle) || !matchingEdge(themed, raw, far, middle)) return themed;

        Edges edges = Edges.read(themed);
        if (edges == null || (previous == null && !edges.roundedPlate())) return themed;
        Bitmap content = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888);
        if (previous != null) new Canvas(content).drawPath(previous, new Paint(Paint.ANTI_ALIAS_FLAG));
        int[] mask = new int[side], original = new int[side], layers = new int[side];
        for (int y = 0; y < side; y++) {
            if (previous != null) content.getPixels(mask, 0, side, 0, y, side, 1);
            themed.getPixels(original, 0, side, 0, y, side, 1);
            raw.getPixels(layers, 0, side, 0, y, side, 1);
            for (int x = 0; x < side; x++) {
                // Restore partial edge samples against the unmasked artwork. Filling only
                // the inverse fractional coverage leaves a translucent seam at the old edge.
                if ((x < edges.left[y] || x >= side - edges.right[y]) && Color.alpha(mask[x]) < 255
                        && Color.alpha(original[x]) < 255) {
                    original[x] = ColorUtils.compositeColors(original[x], layers[x]);
                }
            }
            content.setPixels(original, 0, side, 0, y, side, 1);
        }
        return content;
    }

    /** Distances from each side to the first solid pixel, so holes inside the silhouette stay intact. */
    private record Edges(int[] left, int[] right) {
        static Edges read(Bitmap themed) {
            int side = themed.getWidth();
            int[] row = new int[side], left = new int[side], right = new int[side];
            for (int y = 0; y < side; y++) {
                themed.getPixels(row, 0, side, 0, y, side, 1);
                int threshold = 0;
                for (int pixel : row) threshold = Math.max(threshold, Color.alpha(pixel));
                if (threshold < 192) return null;
                // The outermost row of a circular 1x1 icon can contain antialiased samples only.
                while (Color.alpha(row[left[y]]) < threshold) left[y]++;
                while (Color.alpha(row[side - 1 - right[y]]) < threshold) right[y]++;
            }
            return new Edges(left, right);
        }

        boolean roundedPlate() {
            int side = left.length;
            int tolerance = Math.max(1, Math.round(side * .015f));
            if (left[0] <= tolerance) return false;
            for (int y = 0; y < side / 2; y++) {
                int opposite = side - 1 - y;
                if (Math.abs(left[y] - right[y]) > tolerance || Math.abs(left[y] - left[opposite]) > tolerance
                        || Math.abs(left[y] - right[opposite]) > tolerance
                        || left[y + 1] > left[y] + tolerance) return false;
            }
            // Match a circular or continuous rounded plate. A diamond or a centered transparent
            // glyph can also have symmetric edges, but its row profile differs from either curve.
            for (double exponent : new double[]{2, 2.5, 3}) {
                for (int radius = 1; radius <= side / 2; radius += Math.max(1, side / 150)) {
                    if (matches(radius, exponent, tolerance)) return true;
                }
            }
            return false;
        }

        private boolean matches(int radius, double exponent, int tolerance) {
            for (int y = 0; y < left.length / 2; y += Math.max(1, left.length / 100)) {
                // At the topmost scanline a near-opaque sample lies just inside the pixel edge.
                double dy = Math.max(0, 1 - (y + .2) / radius);
                double predicted = radius * (1 - Math.pow(1 - Math.pow(dy, exponent), 1 / exponent));
                if (Math.abs(left[y] - predicted) > tolerance + (y == 0 ? 2 : 1)) return false;
            }
            return true;
        }
    }

    private static boolean matchingEdge(Bitmap themed, Bitmap raw, int x, int y) {
        int a = themed.getPixel(x, y), b = raw.getPixel(x, y);
        // Allow small launcher color-profile/PNG variations, but preserve translucent artwork.
        return Color.alpha(a) >= 192 && Color.alpha(b) >= 250
                && Math.abs(Color.red(a) - Color.red(b)) <= 16
                && Math.abs(Color.green(a) - Color.green(b)) <= 16
                && Math.abs(Color.blue(a) - Color.blue(b)) <= 16;
    }
}
