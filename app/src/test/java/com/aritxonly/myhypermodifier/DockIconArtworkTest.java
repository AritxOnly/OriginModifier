package com.aritxonly.myhypermodifier;

import android.app.Application;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.drawable.AdaptiveIconDrawable;
import android.graphics.drawable.ColorDrawable;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, application = Application.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class DockIconArtworkTest {
    private static final int SIZE = 96, BASE = 0xff226699;

    private static Bitmap plate(int width, int height, int inset, float radius) {
        Bitmap bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setColor(BASE);
        new Canvas(bitmap).drawRoundRect(inset, inset, width - inset, height - inset, radius, radius, paint);
        return bitmap;
    }

    private static AdaptiveIconDrawable adaptive(int color) {
        return new AdaptiveIconDrawable(new ColorDrawable(color), new ColorDrawable(Color.TRANSPARENT));
    }

    @Test public void unknownStockRadiusExtendsOnlyTheRoundedEdgesAndKeepsTheOriginal() {
        Bitmap stock = plate(SIZE, SIZE, 0, 32);
        stock.setPixel(27, 24, Color.TRANSPARENT);
        stock.setPixel(33, 41, 0x6677bb22);
        stock.setDensity(440);
        var adaptive = adaptive(BASE);
        adaptive.setBounds(8, 12, 48, 52);
        Rect originalBounds = new Rect(adaptive.getBounds());

        Bitmap result = DockIconArtwork.render(stock, 48, 48, 4, -1, -1, adaptive);
        Bitmap expected = plate(SIZE, SIZE, 0, 8);
        assertNotSame(stock, result);
        assertEquals(440, result.getDensity());
        assertEquals(originalBounds, adaptive.getBounds());
        assertEquals(Color.TRANSPARENT, stock.getPixel(4, 4));
        assertEquals(BASE, result.getPixel(4, 4));
        for (int y = 0; y < 18; y++) for (int x = 0; x < 18; x++) {
            assertEquals("pixel " + x + "," + y, Color.alpha(expected.getPixel(x, y)),
                    Color.alpha(result.getPixel(x, y)), 3);
        }
        assertEquals(Color.TRANSPARENT, result.getPixel(27, 24));
        assertEquals(stock.getPixel(33, 41), result.getPixel(33, 41));
    }

    @Test public void knownCircleCanRecoverArtworkAndMismatchedResourceKeepsThemedEdges() {
        Bitmap stock = plate(SIZE, SIZE, 0, SIZE / 2);
        Bitmap recovered = DockIconArtwork.render(stock, SIZE, SIZE, 0, -1, 50, adaptive(BASE));
        assertEquals("center edge alpha = " + Color.alpha(stock.getPixel(SIZE / 2, 0))
                + ", " + Color.alpha(stock.getPixel(0, SIZE / 2)), BASE, recovered.getPixel(0, 0));
        for (int y = 0; y < SIZE; y++) {
            assertEquals("old edge at " + y, 255, Color.alpha(recovered.getPixel(13, y)), 3);
        }
        Bitmap mismatch = DockIconArtwork.render(stock, SIZE, SIZE, 0, -1, 50, adaptive(Color.MAGENTA));
        assertTrue(stock.sameAs(mismatch));
        assertTrue(stock.sameAs(DockIconArtwork.render(stock, SIZE, SIZE, 0, -1, 50, null)));
    }

    @Test public void unknownStockPaddingAndDiamondRetainTransparency() {
        Bitmap padded = plate(SIZE, SIZE, 1, 28);
        assertTrue(padded.sameAs(DockIconArtwork.render(padded, SIZE, SIZE, 0, -1, -1, adaptive(BASE))));

        Bitmap diamond = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888);
        Path path = new Path();
        path.moveTo(SIZE / 2f - 2, 0);
        path.lineTo(SIZE / 2f + 2, 0);
        path.lineTo(SIZE, SIZE / 2f - 2);
        path.lineTo(SIZE, SIZE / 2f + 2);
        path.lineTo(SIZE / 2f + 2, SIZE);
        path.lineTo(SIZE / 2f - 2, SIZE);
        path.lineTo(0, SIZE / 2f + 2);
        path.lineTo(0, SIZE / 2f - 2);
        path.close();
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setColor(BASE);
        new Canvas(diamond).drawPath(path, paint);
        assertTrue(diamond.sameAs(DockIconArtwork.render(diamond, SIZE, SIZE, 0, -1, -1, adaptive(BASE))));
    }

    @Test public void largerRadiusUsesTheDockBackplatesCircularArcAndPreservesArtworkPlacement() {
        Bitmap stock = plate(120, 80, 0, 0);
        stock.setPixel(18, 51, Color.YELLOW);
        Bitmap expected = plate(120, 80, 0, 24);
        expected.setPixel(18, 51, Color.YELLOW);
        Bitmap out = DockIconArtwork.render(stock, 60, 40, 12, -1, -1, adaptive(BASE));
        for (int y = 0; y < 80; y++) for (int x = 0; x < 120; x++) {
            assertEquals(Color.alpha(expected.getPixel(x, y)), Color.alpha(out.getPixel(x, y)), 3);
        }
        assertEquals(Color.YELLOW, out.getPixel(18, 51));
        assertEquals(BASE, stock.getPixel(0, 0));
    }

    @Test public void folderArtworkUsesDesktopCurveOrPercentageWhileDockUsesCircularArcs() {
        Bitmap stock = plate(SIZE, SIZE, 0, 0);
        Bitmap desktop = DockIconArtwork.renderDesktop(stock, SIZE, SIZE, 32, -1, null);
        Bitmap dock = DockIconArtwork.render(stock, SIZE, SIZE, 32, -1, -1, null);
        assertEquals(BASE, desktop.getPixel(7, 7));
        assertEquals(Color.TRANSPARENT, dock.getPixel(7, 7));

        Bitmap round = DockIconArtwork.renderDesktop(stock, SIZE / 2, SIZE / 2, -1, 50, null);
        assertEquals(Color.TRANSPARENT, round.getPixel(10, 10));
        assertEquals(BASE, round.getPixel(SIZE / 2, 2));
        assertNull(DockIconArtwork.renderDesktop(stock, SIZE, SIZE, -1, -1, null));
    }
}
