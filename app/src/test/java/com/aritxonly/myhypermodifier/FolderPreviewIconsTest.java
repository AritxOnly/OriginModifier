package com.aritxonly.myhypermodifier;

import android.app.Application;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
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
public class FolderPreviewIconsTest {
    private static final int PLATE = 0xff367987;

    private static Bitmap tile(int side, int padding, int radius) {
        Bitmap bitmap = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setColor(PLATE);
        new Canvas(bitmap).drawRoundRect(padding, padding, side - padding, side - padding, radius, radius, paint);
        return bitmap;
    }

    @Test public void directSlotAndMiniatureUseTheSameCornerProportionAsTheDock() {
        Bitmap full = tile(120, 0, 0);
        Bitmap expected = DockIconArtwork.render(full, 120, 120, 30, -1, -1, null);
        for (int displayed : new int[]{24, 60, 120}) {
            Bitmap result = FolderPreviewIcons.render(full, displayed, displayed, 30, 50, -1, null, 120);
            for (int y = 0; y < 32; y++) for (int x = 0; x < 32; x++) {
                assertEquals(Color.alpha(expected.getPixel(x, y)), Color.alpha(result.getPixel(x, y)), 3);
            }
        }
        assertEquals(PLATE, full.getPixel(0, 0));
    }

    @Test public void restoresSmallRadiusWithinOemPaddingAndPreservesTransparentDots() {
        Bitmap original = tile(100, 10, 29);
        original.setDensity(460);
        original.setPixel(31, 40, Color.TRANSPARENT);
        var adaptive = new AdaptiveIconDrawable(new ColorDrawable(PLATE), new ColorDrawable(Color.TRANSPARENT));
        Bitmap result = FolderPreviewIcons.render(original, 50, 50, 0, -1, -1, adaptive, 110);
        assertEquals(460, result.getDensity());
        assertEquals(PLATE, result.getPixel(10, 10));
        assertEquals(Color.TRANSPARENT, result.getPixel(9, 10));
        assertEquals(Color.TRANSPARENT, result.getPixel(31, 40));
        assertEquals(Color.TRANSPARENT, original.getPixel(10, 10));
    }

    @Test public void percentageRemainsUsableBeforeTheDesktopSizeIsAvailable() {
        Bitmap stock = tile(80, 0, 0);
        Bitmap expected = DockIconArtwork.renderDesktop(stock, 40, 40, -1, 50, null);
        Bitmap result = FolderPreviewIcons.render(stock, 40, 40, -1, -1, 50, null, 0);
        assertTrue(expected.sameAs(result));
        assertEquals(Color.TRANSPARENT, result.getPixel(4, 4));
        assertNull(FolderPreviewIcons.render(stock, 40, 40, 30, -1, -1, null, 0));
        assertNull(FolderPreviewIcons.render(stock, 40, 40, -1, -1, -1, null, 0));
    }
}
