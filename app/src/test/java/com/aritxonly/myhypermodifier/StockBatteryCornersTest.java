package com.aritxonly.myhypermodifier;

import android.app.Application;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.LayerDrawable;
import android.view.View;
import android.widget.ImageView;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, application = Application.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class StockBatteryCornersTest {
    private final StockBatteryCorners corners = new StockBatteryCorners();

    // Intrinsic sizes mirror the aspect ratios of the extracted vivo shell vectors.
    private static Drawable solid(int width, int height) {
        return new ColorDrawable(Color.WHITE) {
            @Override public int getIntrinsicWidth() { return width; }
            @Override public int getIntrinsicHeight() { return height; }
        };
    }

    private static ImageView icon(Drawable drawable, int width, int height, ImageView.ScaleType scaleType) {
        ImageView icon = new ImageView(RuntimeEnvironment.getApplication());
        icon.setScaleType(scaleType);
        icon.setImageDrawable(drawable);
        icon.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        icon.layout(0, 0, width, height);
        return icon;
    }

    private Bitmap render(ImageView icon, Drawable body, boolean vertical, int percent) {
        Bitmap pixels = Bitmap.createBitmap(icon.getWidth(), icon.getHeight(), Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(pixels);
        int save = corners.clip(canvas, icon, body, vertical, percent);
        if (percent == 0) assertEquals(0, save);
        else assertTrue(save > 0);
        // Paint across the whole canvas, so the tests catch a clip leaking outside the shell.
        canvas.drawColor(Color.WHITE);
        if (save != 0) canvas.restoreToCount(save);
        assertEquals(1, canvas.getSaveCount());
        return pixels;
    }

    private static int visibleBodyPixels(Bitmap pixels) {
        int count = 0;
        for (int y = 0; y < pixels.getHeight(); y++) {
            for (int x = 0; x < 200; x++) {
                if (Color.alpha(pixels.getPixel(x, y)) > 127) count++;
            }
        }
        return count;
    }

    @Test public void horizontalCornersIncreaseProgressivelyAndZeroRestoresStockDrawing() {
        Drawable shell = solid(211, 120);
        ImageView view = icon(shell, 211, 120, ImageView.ScaleType.FIT_XY);
        Bitmap stock = render(view, shell, false, 0);
        Bitmap middle = render(view, shell, false, 50);
        Bitmap maximum = render(view, shell, false, 100);
        assertTrue(visibleBodyPixels(stock) > visibleBodyPixels(middle));
        assertTrue(visibleBodyPixels(middle) > visibleBodyPixels(maximum));
        assertEquals(Color.TRANSPARENT, maximum.getPixel(2, 2));
        assertEquals(Color.TRANSPARENT, maximum.getPixel(197, 2));
        assertEquals(Color.TRANSPARENT, maximum.getPixel(2, 117));
        assertEquals(Color.TRANSPARENT, maximum.getPixel(197, 117));
        assertEquals(Color.WHITE, maximum.getPixel(100, 60)); // Percentage or normal-charge emblem.
        assertEquals(Color.WHITE, maximum.getPixel(199, 60)); // Shell-to-terminal connection.
        assertEquals(Color.WHITE, maximum.getPixel(208, 60)); // Terminal.
        assertTrue(stock.sameAs(render(view, shell, false, 0)));
    }

    @Test public void bodyBoundsExcludeTheSeparateFastChargeBadge() {
        Drawable shell = solid(211, 120);
        Drawable badge = solid(39, 120);
        LayerDrawable icon = new LayerDrawable(new Drawable[]{badge, shell});
        icon.setLayerInset(0, 211, 0, 0, 0);
        icon.setLayerInset(1, 0, 0, 39, 0);
        ImageView view = icon(icon, 250, 120, ImageView.ScaleType.FIT_XY);
        assertEquals(211, shell.getBounds().right);
        Bitmap clipped = render(view, shell, false, 100);
        assertEquals(Color.TRANSPARENT, clipped.getPixel(170, 2));
        assertEquals(Color.WHITE, clipped.getPixel(207, 56));
        assertEquals(Color.WHITE, clipped.getPixel(217, 3));
        assertEquals(Color.WHITE, clipped.getPixel(247, 116));

        // A different charging mode removes the external badge inset on the same view.
        icon.setLayerInset(1, 0, 0, 0, 0);
        icon.setBounds(0, 0, 249, 120);
        icon.setBounds(0, 0, 250, 120);
        assertEquals(250, shell.getBounds().right);
        Bitmap centered = render(view, shell, false, 100);
        assertEquals(Color.WHITE, centered.getPixel(170, 2));
        assertEquals(Color.TRANSPARENT, centered.getPixel(234, 2));
        assertEquals(Color.WHITE, centered.getPixel(126, 60));
    }

    @Test public void verticalCornersFollowTheImageMatrixAndPaddingAroundTopTerminal() {
        Drawable shell = solid(75, 120);
        ImageView view = icon(shell, 250, 300, ImageView.ScaleType.MATRIX);
        view.setPadding(7, 11, 3, 1);
        Matrix transform = new Matrix();
        transform.setScale(2, 2);
        transform.postTranslate(21, 17);
        view.setImageMatrix(transform);
        Bitmap clipped = render(view, shell, true, 100);
        // (28,28) is the top-left of the asset. Its body starts about 12px below the tip.
        assertEquals(Color.WHITE, clipped.getPixel(103, 29));
        assertEquals(Color.WHITE, clipped.getPixel(103, 41));
        assertEquals(Color.TRANSPARENT, clipped.getPixel(30, 43));
        assertEquals(Color.TRANSPARENT, clipped.getPixel(174, 263));
        assertEquals(Color.WHITE, clipped.getPixel(23, 43));
        transform.postTranslate(30, 0);
        view.setImageMatrix(transform);
        Bitmap shifted = render(view, shell, true, 100);
        assertEquals(Color.WHITE, shifted.getPixel(30, 43));
        assertEquals(Color.TRANSPARENT, shifted.getPixel(60, 43));
    }
}
