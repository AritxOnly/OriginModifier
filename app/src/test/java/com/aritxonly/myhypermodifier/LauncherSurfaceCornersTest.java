package com.aritxonly.myhypermodifier;

import android.app.Application;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Path;
import android.graphics.Paint;
import android.graphics.drawable.GradientDrawable;
import android.view.View;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, application = Application.class)
public class LauncherSurfaceCornersTest {
    public static final class Widget extends View {
        int requests;
        @Override public void requestLayout() { super.requestLayout(); requests++; }
        Widget(Context context) { super(context); }
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void smallFolderUsesAppContourEvenWhenStockCornersAreLarger() throws Exception {
        var curves = DesktopIconMasks.findSmoothCorners(DesktopIconMasksTest.LauncherCurves.class);
        var masks = new DesktopIconMasks.Masks(8f, 1.4f, curves);
        Path path = masks.launcherPath(0, 0, 64, 64);
        GradientDrawable stock = new GradientDrawable();
        stock.setColor(0x804488cc);
        stock.setCornerRadius(30f);
        stock.setBounds(0, 0, 64, 64);
        Bitmap bitmap = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        assertEquals(false, LauncherSurfaceCorners.drawSmallFolderPlate(stock, canvas, null));
        assertEquals(true, LauncherSurfaceCorners.drawSmallFolderPlate(stock, canvas, path));
        assertEquals(0, Color.alpha(bitmap.getPixel(0, 0)));
        assertEquals(128, Color.alpha(bitmap.getPixel(4, 4)));
        assertEquals(bitmap.getPixel(32, 32), bitmap.getPixel(4, 4));
        assertEquals(30f, stock.getCornerRadius(), 0f);
    }

    @Test public void largeMaterialRadiusOnlySaturatesOnSmallSurfaces() {
        assertEquals(32f, DesktopRadiusSettings.fitRadius(32f, 160f, 72f), 0f);
        assertEquals(18.5f, DesktopRadiusSettings.fitRadius(32f, 37f, 90f), 0f);
        assertEquals(17.25f, DesktopRadiusSettings.fitRadius(17.25f, 90f, 37f), 0f);
        assertEquals(0f, DesktopRadiusSettings.fitRadius(32f, 0f, 90f), 0f);
    }

    @Test public void wholeViewMaterialUsesCurrentSizeWhenAvailable() {
        Widget view = new Widget(RuntimeEnvironment.getApplication());
        var surfaces = new LauncherSurfaceCorners(null, null, null);
        assertEquals(32f, surfaces.blurRadius(view, 32f), 0f);
        view.layout(10, 20, 90, 51);
        assertEquals(15.5f, surfaces.blurRadius(view, 32f), 0f);
        view.layout(10, 20, 90, 90);
        assertEquals(32f, surfaces.blurRadius(view, 32f), 0f);
    }

    @Test public void radiusChangesPublishOnceAfterEachWidgetsOwnLayout() {
        Widget clock = new Widget(RuntimeEnvironment.getApplication());
        Widget weather = new Widget(RuntimeEnvironment.getApplication());
        var layouts = new LauncherSurfaceCorners.WidgetLayouts();
        assertEquals(false, layouts.didLayout(clock));
        assertEquals(false, layouts.didLayout(weather));
        int initial = clock.requests;
        layouts.refresh();
        layouts.refresh();
        assertEquals(initial + 1, clock.requests);
        assertEquals(true, layouts.didLayout(clock));
        assertEquals(false, layouts.didLayout(clock));
        assertEquals(true, layouts.didLayout(weather));
        layouts.refresh(); // disabling also republishes the stock geometry
        assertEquals(true, layouts.didLayout(clock));
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void smallFolderPreviewAndPlateUseDisplayedRadiusAfterTemplateIsResized() {
        SmallFolderShape dock = new SmallFolderShape(20f, -1, true);
        Bitmap preview = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888);
        Bitmap plate = Bitmap.createBitmap(160, 150, Bitmap.Config.ARGB_8888);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        new Canvas(preview).drawPath(dock.path(0, 0, 64, 64, 64), paint);
        new Canvas(plate).drawPath(dock.path(12, 7, 140, 135, 64), paint);
        assertEquals(40f, dock.rasterRadius(128, 128, 64), 0f);
        for (int i = 0; i < 12; i++) {
            int previewAlpha = Color.alpha(preview.getPixel(i, i));
            int plateAlpha = Color.alpha(plate.getPixel(12 + 2*i, 7 + 2*i));
            if (previewAlpha == 0 || previewAlpha == 255 && i >= 7) assertEquals(previewAlpha, plateAlpha);
        }
        assertEquals(0, Color.alpha(plate.getPixel(11, 70)));
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void dockArcCanBeSwitchedToDesktopShapeAtTheSameRadius() {
        Bitmap stockArc = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888);
        Bitmap desktop = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        new Canvas(stockArc).drawPath(new SmallFolderShape(20, -1, true).path(0, 0, 64, 64, 0), paint);
        new Canvas(desktop).drawPath(new SmallFolderShape(20, -1, false).path(0, 0, 64, 64, 0), paint);
        assertEquals(0, Color.alpha(stockArc.getPixel(4, 4)));
        assertTrue(Color.alpha(desktop.getPixel(4, 4)) > 128);
        assertEquals(0f, new SmallFolderShape(-1, 0, false).rasterRadius(80, 80, 0), 0f);
        assertEquals(14f, new SmallFolderShape(-1, 10, false).rasterRadius(100, 100, 0), .001f);
        assertNull(SmallFolderShape.STOCK.path(0, 0, 64, 64, 0));
    }

    @Test public void onlyOneByOneAndTwoByOneUseCompactCovers() {
        assertTrue(SmallFolderShape.matches(1, 1));
        assertTrue(SmallFolderShape.matches(2, 1));
        assertEquals(false, SmallFolderShape.matches(1, 2));
        assertEquals(false, SmallFolderShape.matches(2, 2));
        assertEquals(false, SmallFolderShape.matches(3, 1));
        assertEquals(false, SmallFolderShape.matches(0, 1));
    }

    @Test public void circularMaterialMatchesTheDiagonalOfTheIconCurve() {
        var shape = new SmallFolderShape(56, -1, false);
        float radius = shape.materialRadius(454, 176);
        assertEquals(56 * (1 - Math.cbrt(.5)), radius * (1 - Math.sqrt(.5)), .001);
        assertEquals(radius, shape.materialRadius(176, 176), 0);
        assertEquals(radius, shape.materialRadius(0, 0), 0);
        assertEquals(56f, new SmallFolderShape(56, -1, true).materialRadius(454, 176), 0);
        assertEquals(88f, new SmallFolderShape(-1, 50, false).materialRadius(454, 176), 0);
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void widePlateKeepsBothEndsAndHasSameCornersAsSquareAtEverySetting() {
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        for (SmallFolderShape shape : new SmallFolderShape[]{
                new SmallFolderShape(56, -1, false), new SmallFolderShape(30, -1, true),
                new SmallFolderShape(-1, 24, false), new SmallFolderShape(-1, 50, false)}) {
            Bitmap square = Bitmap.createBitmap(176, 176, Bitmap.Config.ARGB_8888);
            Bitmap wide = Bitmap.createBitmap(454, 176, Bitmap.Config.ARGB_8888);
            new Canvas(square).drawPath(shape.path(0, 0, 176, 176, 176), paint);
            new Canvas(wide).drawPath(shape.path(0, 0, 454, 176, 176), paint);
            assertEquals(255, Color.alpha(wide.getPixel(1, 88)));
            assertEquals(255, Color.alpha(wide.getPixel(452, 88)));
            for (int i = 0; i < 88; i++) {
                assertEquals(Color.alpha(square.getPixel(i, i)), Color.alpha(wide.getPixel(i, i)), 3);
                assertEquals(Color.alpha(square.getPixel(175-i, i)), Color.alpha(wide.getPixel(453-i, i)), 3);
            }
        }
    }
}
