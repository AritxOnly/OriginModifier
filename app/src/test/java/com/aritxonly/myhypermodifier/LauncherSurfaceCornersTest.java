package com.aritxonly.myhypermodifier;

import android.app.Application;
import android.content.Context;
import android.view.View;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import static org.junit.Assert.assertEquals;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, application = Application.class)
public class LauncherSurfaceCornersTest {
    public static final class Widget extends View {
        int requests;
        @Override public void requestLayout() { super.requestLayout(); requests++; }
        Widget(Context context) { super(context); }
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
}
