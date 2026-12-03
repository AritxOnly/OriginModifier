package com.aritxonly.myhypermodifier;

import android.app.Application;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, application = Application.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class ThemeIconSourceTest {
    static final class Engine {
        final class Template {
            private Bitmap mMaskBitmap;
            private int radius;
        }
    }

    @Test public void unknownDestinationSidePreservesFrameworkTemplate() throws Exception {
        Engine engine = new Engine();
        Engine.Template original = engine.new Template();
        original.mMaskBitmap = Bitmap.createBitmap(80, 80, Bitmap.Config.ARGB_8888);
        original.mMaskBitmap.eraseColor(Color.BLUE);
        var templates = new ThemeIconSource.Templates(Engine.class, Engine.Template.class);
        var method = DesktopIconMasks.findSmoothCorners(DesktopIconMasksTest.LauncherCurves.class);
        var masks = new DesktopIconMasks.Masks(10f, 1.4f, method);
        assertSame(original, templates.replace(engine, original, masks, 0));
        assertNotSame(original, templates.replace(engine, original, masks, 40));
        assertEquals(20f / 1.4f, DesktopIconMasksTest.LauncherCurves.lastRadius, 0.0001f);
    }
    @Test public void frameworkReceivesPrivateMaskBeforePaintingSourcePixels() throws Exception {
        Engine engine = new Engine();
        Engine.Template original = engine.new Template();
        original.mMaskBitmap = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888);
        new Canvas(original.mMaskBitmap).drawCircle(16, 16, 14, new Paint(Paint.ANTI_ALIAS_FLAG));
        original.radius = 14;

        var templates = new ThemeIconSource.Templates(Engine.class, Engine.Template.class);
        var masks = new DesktopIconMasks.Masks(0, null);
        var square = (Engine.Template) templates.replace(engine, original, masks);
        assertNotSame(original, square);
        assertSame(square, templates.replace(engine, original, masks));
        assertEquals(14, square.radius);
        assertEquals(0, Color.alpha(original.mMaskBitmap.getPixel(3, 3)));
        assertEquals(255, Color.alpha(square.mMaskBitmap.getPixel(3, 3)));
        assertEquals(0, Color.alpha(square.mMaskBitmap.getPixel(0, 0)));

        original.radius = 10;
        var changed = (Engine.Template) templates.replace(engine, original, masks);
        assertNotSame(square, changed);
        assertSame(square.mMaskBitmap, changed.mMaskBitmap);
        assertEquals(14, square.radius);
        assertEquals(10, changed.radius);
        var round = (Engine.Template) templates.replace(engine, original, new DesktopIconMasks.Masks(50, null));
        assertEquals(0, Color.alpha(round.mMaskBitmap.getPixel(3, 3)));
        original.mMaskBitmap = null;
        assertSame(original, templates.replace(engine, original, masks));
        assertNull(templates.replace(engine, null, masks));
    }
}
