package com.aritxonly.myhypermodifier;

import android.app.Application;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import java.util.Map;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, application = Application.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class DesktopIconMasksTest {
    // A distinctive contour makes a local drawRoundRect fallback visible in every rendering path.
    public static class LauncherCurves {
        static int calls;
        static float lastRadius;
        public static Path b(float left, float top, float right, float bottom, float radius, Path out) {
            calls++;
            lastRadius = radius;
            assertNull(out);
            Path path = new Path();
            path.moveTo(left, top + radius);
            path.lineTo(left + radius, top);
            path.lineTo(right, top);
            path.lineTo(right, bottom);
            path.lineTo(left, bottom);
            path.close();
            return path;
        }
    }

    @Test public void absoluteRadiusKeepsTheSameGeometricLengthOnDifferentShapes() throws Exception {
        var method = DesktopIconMasks.findSmoothCorners(LauncherCurves.class);
        var masks = new DesktopIconMasks.Masks(12.75f, 1.4f, method);
        for (int width : new int[]{80, 240, 600}) {
            Path path = masks.launcherPath(8, 2, 8 + width, 42);
            RectF bounds = new RectF();
            path.computeBounds(bounds, true);
            assertEquals(new RectF(8, 2, 8 + width, 42), bounds);
            assertEquals(12.75f / 1.4f, LauncherCurves.lastRadius, 0.0001f);
        }
        Path narrow = masks.launcherPath(5, 8, 205, 28);
        RectF bounds = new RectF();
        narrow.computeBounds(bounds, true);
        assertEquals(new RectF(5, 8, 205, 28), bounds);
        assertEquals(10f / 1.4f, LauncherCurves.lastRadius, 0.0001f);
    }

    @Test public void templateCompensatesForPngScalingAndPaddingAndChangesSizeWithoutStaleCaches() throws Exception {
        var method = DesktopIconMasks.findSmoothCorners(LauncherCurves.class);
        var masks = new DesktopIconMasks.Masks(8f, 1.4f, method);
        Bitmap template = Bitmap.createBitmap(200, 260, Bitmap.Config.ARGB_8888);
        new Canvas(template).drawRect(20, 5, 180, 165, new Paint());
        Bitmap first = masks.themeMask(template, false, 100, true);
        assertEquals(16f / 1.4f, LauncherCurves.lastRadius, 0.0001f);
        assertSame(first, masks.themeMask(template, false, 100, true));
        Bitmap second = masks.themeMask(template, false, 50, true);
        assertNotSame(first, second);
        assertEquals(32f / 1.4f, LauncherCurves.lastRadius, 0.0001f);
        masks.themeMask(template, false, 100, false);
        assertEquals(12.8f / 1.4f, LauncherCurves.lastRadius, 0.0001f);
    }

    @Test public void vectorHonorsAsymmetricTitlePaddingAndBothEndpoints() {
        for (int percent : new int[]{0, 50}) {
            var masks = new DesktopIconMasks.Masks(percent, null);
            Path path = masks.launcherPath(4, 2, 44, 42);
            RectF bounds = new RectF();
            path.computeBounds(bounds, true);
            assertEquals(new RectF(4, 2, 44, 42), bounds);
            Bitmap bitmap = Bitmap.createBitmap(48, 56, Bitmap.Config.ARGB_8888);
            new Canvas(bitmap).drawPath(path, new Paint(Paint.ANTI_ALIAS_FLAG));
            assertEquals(0, Color.alpha(bitmap.getPixel(24, 46)));
            assertEquals(255, Color.alpha(bitmap.getPixel(24, 3)));
            assertEquals(percent == 0 ? 255 : 0, Color.alpha(bitmap.getPixel(4, 2)));
            assertEquals(percent == 50 ? 0 : 255, Color.alpha(bitmap.getPixel(8, 5)));
        }
    }

    @Test public void nativeCurveAndBoundsAreSharedByVectorMaskAndSolidThemeBackdrop() throws Exception {
        LauncherCurves.calls = 0;
        var method = DesktopIconMasks.findSmoothCorners(LauncherCurves.class);
        var masks = new DesktopIconMasks.Masks(25, method);
        Path path = masks.launcherPath(4, 2, 44, 42);
        assertEquals(10f, LauncherCurves.lastRadius, 0f);
        Bitmap vector = Bitmap.createBitmap(48, 56, Bitmap.Config.ARGB_8888);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        new Canvas(vector).drawPath(path, paint);
        path.reset();
        assertFalse(masks.launcherPath(4, 2, 44, 42).isEmpty());

        Bitmap source = Bitmap.createBitmap(48, 56, Bitmap.Config.ARGB_8888);
        paint.setColor(Color.YELLOW);
        new Canvas(source).drawCircle(24, 22, 20, paint);
        Bitmap mask = masks.themeMask(source, false);
        Bitmap backdrop = masks.themeMask(source, true);
        for (int y = 0; y < vector.getHeight(); y++) {
            for (int x = 0; x < vector.getWidth(); x++) {
                int expected = Color.alpha(vector.getPixel(x, y));
                assertEquals(expected, Color.alpha(mask.getPixel(x, y)));
                assertEquals(expected, Color.alpha(backdrop.getPixel(x, y)));
            }
        }
        assertEquals(0, Color.alpha(source.getPixel(43, 41)));
        assertEquals(Color.YELLOW, backdrop.getPixel(43, 41));
        assertEquals(1, LauncherCurves.calls);
        assertNotNull(masks.launcherPath(0, 0, 40, 40));
        assertEquals(2, LauncherCurves.calls);
    }

    @Test public void unsupportedNativeGeneratorLeavesIntermediateTemplatesUntouched() {
        var masks = new DesktopIconMasks.Masks(20, null);
        Bitmap source = Bitmap.createBitmap(24, 24, Bitmap.Config.ARGB_8888);
        source.eraseColor(Color.WHITE);
        assertNull(masks.launcherPath(0, 0, 24, 24));
        assertSame(source, masks.themeMask(source, false));
        assertSame(source, masks.themeMask(source, true));
    }

    @Test public void openArtworkClipsOnlyOutsideThePathAndKeepsCanvasPadding() throws Exception {
        var masks = new DesktopIconMasks.Masks(25, DesktopIconMasks.findSmoothCorners(LauncherCurves.class));
        Bitmap source = Bitmap.createBitmap(48, 48, Bitmap.Config.ARGB_8888);
        source.eraseColor(Color.BLUE);
        source.setPixel(20, 20, Color.TRANSPARENT);
        source.setPixel(30, 25, Color.argb(127, 255, 0, 0));
        Bitmap scaled = source.copy(Bitmap.Config.ARGB_8888, true);
        assertSame(scaled, masks.clipOpenArtwork(source, scaled));
        assertEquals(Color.TRANSPARENT, scaled.getPixel(2, 2));
        assertEquals(Color.BLUE, source.getPixel(2, 2));
        assertEquals(Color.BLUE, scaled.getPixel(42, 4));
        assertEquals(source.getPixel(20, 20), scaled.getPixel(20, 20));
        assertEquals(source.getPixel(30, 25), scaled.getPixel(30, 25));
        Bitmap padded = Bitmap.createBitmap(48, 48, Bitmap.Config.ARGB_8888);
        Paint fill = new Paint();
        fill.setColor(Color.GREEN);
        new Canvas(padded).drawRect(15, 15, 33, 33, fill);
        Bitmap copy = padded.copy(Bitmap.Config.ARGB_8888, true);
        masks.clipOpenArtwork(padded, copy);
        assertTrue(padded.sameAs(copy));
    }

    @Test public void openArtworkLeavesAliasedImmutableAndZeroPercentResultsUntouched() {
        Bitmap original = Bitmap.createBitmap(40, 40, Bitmap.Config.ARGB_8888);
        original.eraseColor(Color.RED);
        var round = new DesktopIconMasks.Masks(50, null);
        assertSame(original, round.clipOpenArtwork(original, original));
        assertEquals(Color.RED, original.getPixel(1, 1));
        Bitmap immutable = original.copy(Bitmap.Config.ARGB_8888, false);
        assertSame(immutable, round.clipOpenArtwork(original, immutable));
        assertTrue(original.sameAs(immutable));
        Bitmap mutable = original.copy(Bitmap.Config.ARGB_8888, true);
        assertSame(mutable, new DesktopIconMasks.Masks(0, null).clipOpenArtwork(original, mutable));
        assertTrue(original.sameAs(mutable));
    }

    @Test public void openEdgesMatchForwardMaskAtEveryPixelRegardlessOfDensity() {
        var masks = new DesktopIconMasks.Masks(50, null);
        Bitmap source = Bitmap.createBitmap(121, 121, Bitmap.Config.ARGB_8888);
        source.eraseColor(Color.BLUE);
        Bitmap scaled = source.copy(Bitmap.Config.ARGB_8888, true);
        scaled.setDensity(460);
        scaled.setHasAlpha(false);
        masks.clipOpenArtwork(source, scaled);
        Bitmap template = masks.themeMask(source, false);
        for (int y = 0; y < 121; y++) {
            for (int x = 0; x < 121; x++) {
                assertEquals(Color.alpha(template.getPixel(x, y)), Color.alpha(scaled.getPixel(x, y)));
            }
        }
        assertEquals(460, scaled.getDensity());
        assertEquals(Color.BLUE, source.getPixel(0, 0));
    }

    @Test public void globalThemeBackdropKeepsItsColorsWithinTheNewContour() {
        Bitmap source = Bitmap.createBitmap(30, 30, Bitmap.Config.ARGB_8888);
        source.eraseColor(Color.YELLOW);
        var masks = new DesktopIconMasks.Masks(50, null);
        var stock = Map.of("icon_bg_4x7_1x1.png", source);
        Bitmap rounded = (Bitmap) masks.forTheme(stock, true).get("icon_bg_4x7_1x1.png");
        assertEquals(Color.YELLOW, rounded.getPixel(15, 15));
        assertEquals(0, Color.alpha(rounded.getPixel(1, 1)));
        assertEquals(Color.YELLOW, source.getPixel(1, 1));
    }

    @Test public void coloredAndTransparentDetailsSurviveInsideTheBackdrop() {
        Bitmap source = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888);
        var masks = new DesktopIconMasks.Masks(50, null);
        source.eraseColor(Color.BLUE);
        source.setPixel(9, 12, Color.TRANSPARENT);
        assertEquals(0, Color.alpha(masks.themeMask(source, true).getPixel(9, 12)));
        source.setPixel(9, 12, Color.RED);
        assertEquals(Color.RED, masks.themeMask(source, true).getPixel(9, 12));
    }

    @Test public void globalThemeUsesAlphaBoundsAndNeverEditsTheOriginalTemplate() {
        Bitmap source = Bitmap.createBitmap(48, 56, Bitmap.Config.ARGB_8888);
        source.setDensity(440);
        new Canvas(source).drawRoundRect(4, 2, 44, 42, 20, 20, new Paint(Paint.ANTI_ALIAS_FLAG));
        var stock = Map.of("icon_mask_4x7_rectangle_big_1x1.png", source);
        var masks = new DesktopIconMasks.Masks(0, null);
        Map<?, ?> lookup = masks.forTheme(stock, false);
        String key = stock.keySet().iterator().next();
        Bitmap square = (Bitmap) lookup.get(key);
        assertSame(square, lookup.get(key));
        assertNull(lookup.get("missing"));
        assertSame(source, stock.get(key));
        assertEquals(0, Color.alpha(source.getPixel(4, 2)));
        assertEquals(255, Color.alpha(square.getPixel(4, 2)));
        assertEquals(0, Color.alpha(square.getPixel(24, 42)));
        assertEquals(440, square.getDensity());
        var round = (Bitmap) new DesktopIconMasks.Masks(50, null).forTheme(stock, false).get(key);
        assertEquals(0, Color.alpha(round.getPixel(4, 2)));
        source.eraseColor(Color.TRANSPARENT);
        new Canvas(source).drawRect(8, 3, 40, 35, new Paint());
        Bitmap resized = (Bitmap) lookup.get(key);
        assertNotSame(square, resized);
        assertEquals(0, Color.alpha(resized.getPixel(4, 2)));
        assertEquals(255, Color.alpha(resized.getPixel(8, 3)));
    }
}
