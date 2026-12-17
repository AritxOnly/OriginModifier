package com.aritxonly.myhypermodifier;

import android.app.Application;
import android.graphics.RectF;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import static org.junit.Assert.assertEquals;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, application = Application.class)
public class LauncherDockGeometryTest {
    @Test public void horizontalDockUsesTheIconArtAndIgnoresSpaceBetweenColumns() {
        RectF art = new RectF(30, 16, 94, 80);
        assertEquals(24, LauncherDockGeometry.innerRadius(480, 96, 40, art, 64));
        art.offset(256, 0);
        assertEquals(24, LauncherDockGeometry.innerRadius(480, 96, 40, art, 64));
        art.offset(0, 2);
        assertEquals(24, LauncherDockGeometry.innerRadius(480, 96, 40, art, 64));
    }

    @Test public void verticalDockUsesItsHorizontalGapAndConvertsToLocalPixels() {
        RectF art = new RectF(16, 130, 80, 194);
        // The icon is drawn at half scale, so a 24px visible radius needs a 48px local mask.
        assertEquals(48, LauncherDockGeometry.innerRadius(96, 480, 40, art, 128));
    }

    @Test public void stockCapsuleAndSmallOuterRadiusHaveValidEndpoints() {
        RectF art = new RectF(80, 16, 144, 80);
        assertEquals(32, LauncherDockGeometry.innerRadius(480, 96, 100, art, 64));
        assertEquals(0, LauncherDockGeometry.innerRadius(480, 96, 12, art, 64));
    }

    @Test public void missingRadiusEmptyArtworkAndIconsOutsideTheDockAreSkipped() {
        RectF art = new RectF(80, 16, 144, 80);
        assertEquals(-1, LauncherDockGeometry.innerRadius(480, 96, -1, art, 64));
        assertEquals(-1, LauncherDockGeometry.innerRadius(480, 96, 40, art, 0));
        art.offset(0, 20);
        assertEquals(-1, LauncherDockGeometry.innerRadius(480, 96, 40, art, 64));
        assertEquals(-1, LauncherDockGeometry.innerRadius(480, 96, 40, new RectF(), 64));
    }
}
