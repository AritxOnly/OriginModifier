package com.aritxonly.myhypermodifier;

import android.app.Activity;
import android.app.Application;
import android.content.Intent;
import android.net.Uri;
import android.view.View;
import android.widget.FrameLayout;
import java.util.concurrent.TimeUnit;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.annotation.LooperMode;
import org.robolectric.shadow.api.Shadow;
import org.robolectric.shadows.ShadowApplication;
import org.robolectric.shadows.ShadowLooper;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, application = Application.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)
public class ModuleTabTest {
    private FrameLayout host;
    private ModulePage.Tab tab;
    private ShadowApplication application;
    private int initialObservers;

    @Before public void openLauncher() {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        host = new FrameLayout(activity);
        activity.setContentView(host);
        // Advance through the first Choreographer traversal so the window is visible.
        ShadowLooper.idleMainLooper(100, TimeUnit.MILLISECONDS);
        tab = new ModulePage.Tab(activity, new SharedLauncherIcons(null, null));
        application = Shadow.extract(RuntimeEnvironment.getApplication());
        initialObservers = observers();
    }

    private int observers() {
        Intent changed = new Intent(Intent.ACTION_PACKAGE_CHANGED, Uri.parse("package:example.module"));
        return application.getReceiversForIntent(changed).size();
    }

    @Test public void prefetchDoesNotScanAndReturningReusesThePageWithAFreshScan() {
        host.addView(tab);
        assertEquals(0, tab.getChildCount());
        assertEquals(initialObservers, observers());
        tab.setSelectedPage(true);
        ModulePage.PageScroll page = (ModulePage.PageScroll) tab.getChildAt(0);
        assertNotNull(page);
        assertEquals(initialObservers + 1, observers());
        tab.setSelectedPage(true);
        assertEquals(1, tab.getChildCount());
        assertEquals(initialObservers + 1, observers());
        tab.setSelectedPage(false);
        assertEquals(initialObservers, observers());
        page.refresh.setEnabled(true);
        tab.setSelectedPage(true);
        assertSame(page, tab.getChildAt(0));
        assertFalse(page.refresh.isEnabled());
        assertEquals(initialObservers + 1, observers());
        host.removeView(tab);
        assertEquals(initialObservers, observers());
    }

    @Test public void selectionBeforeAttachmentAndWhileHiddenWaitsForVisibility() {
        tab.setSelectedPage(true);
        assertEquals(0, tab.getChildCount());
        tab.setVisibility(View.INVISIBLE);
        host.addView(tab);
        assertEquals(0, tab.getChildCount());
        assertEquals(initialObservers, observers());
        tab.setVisibility(View.VISIBLE);
        assertEquals(1, tab.getChildCount());
        assertEquals(initialObservers + 1, observers());
        tab.setVisibility(View.GONE);
        assertEquals(initialObservers, observers());
        tab.setSelectedPage(false);
        tab.setVisibility(View.VISIBLE);
        assertEquals(initialObservers, observers());
    }
}
