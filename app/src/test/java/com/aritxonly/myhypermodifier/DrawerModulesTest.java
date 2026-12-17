package com.aritxonly.myhypermodifier;

import android.app.Application;
import android.view.View;
import android.widget.FrameLayout;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, application = Application.class)
public class DrawerModulesTest {
    private static View view() {
        return new View(RuntimeEnvironment.getApplication());
    }

    @Test public void recognizesOuterWidgetPagesByIdentityInEachDrawerMode() {
        View widget = view(), apps = view(), workContainer = view(), workApps = view();
        assertEquals(0, DrawerModulePages.widgetIndex(List.of(widget), widget));
        assertEquals(1, DrawerModulePages.widgetIndex(List.of(apps, widget), widget));
        assertEquals(1, DrawerModulePages.widgetIndex(List.of(workContainer, widget), widget));
        assertEquals(-1, DrawerModulePages.widgetIndex(List.of(apps, workApps), widget));
        assertEquals(-1, DrawerModulePages.widgetIndex(List.of(apps), widget));
        assertEquals(-1, DrawerModulePages.widgetIndex(List.of(widget, apps), widget));
        assertEquals(-1, DrawerModulePages.widgetIndex(List.of(apps, workApps, widget), widget));
        assertEquals(-1, DrawerModulePages.widgetIndex(List.of(), widget));
        assertEquals(-1, DrawerModulePages.widgetIndex(List.of(widget), null));
        assertEquals(-1, DrawerModulePages.widgetIndex(Arrays.asList(null, widget), widget));
    }

    @Test public void appendAndRemoveKeepNativePagesAndTitlesAcrossRepeatedCalls() {
        View apps = view(), widget = view(), modules = view();
        List<View> pages = new ArrayList<>(List.of(apps, widget));
        List<String> labels = new ArrayList<>(List.of("应用", "原子组件"));

        DrawerModulePages.insert(pages, labels, modules);
        DrawerModulePages.insert(pages, labels, modules);
        DrawerModulePages.insert(pages, labels, view());
        assertEquals(List.of(apps, widget, modules), pages);
        assertEquals(List.of("应用", "原子组件", DrawerModules.TITLE), labels);

        DrawerModulePages.remove(pages, labels, widget);
        assertEquals(List.of(apps, widget, modules), pages);
        DrawerModulePages.remove(pages, labels, modules);
        DrawerModulePages.remove(pages, labels, modules);
        assertEquals(List.of(apps, widget), pages);
        assertEquals(List.of("应用", "原子组件"), labels);
    }

    @Test public void oneNativePageDoesNotAcquireDuplicateOrMisalignedTitles() {
        View widget = view(), modules = view();
        List<View> pages = new ArrayList<>(List.of(widget));
        List<String> labels = new ArrayList<>();
        DrawerModulePages.insert(pages, labels, modules);
        assertEquals(List.of(widget), pages);
        assertEquals(List.of(), labels);

        labels.add("原子组件");
        DrawerModulePages.insert(pages, labels, modules);
        assertEquals(List.of(widget, modules), pages);
        assertEquals(List.of("原子组件", DrawerModules.TITLE), labels);
        DrawerModulePages.insert(pages, labels, view());
        assertEquals(List.of(widget, modules), pages);

        labels.set(1, "其他");
        DrawerModulePages.insert(pages, labels, modules);
        DrawerModulePages.remove(pages, labels, modules);
        assertEquals(List.of(widget, modules), pages);
        assertEquals(List.of("原子组件", "其他"), labels);
        labels.remove(1);
        DrawerModulePages.remove(pages, labels, modules);
        assertEquals(List.of(widget, modules), pages);
    }

    @Test public void failedTitleMutationLeavesBothListsConsistent() {
        View widget = view(), modules = view();
        List<View> pages = new ArrayList<>(List.of(widget));
        List<String> fixedNativeLabels = List.of("原子组件");
        assertThrows(UnsupportedOperationException.class,
                () -> DrawerModulePages.insert(pages, fixedNativeLabels, modules));
        assertEquals(List.of(widget), pages);

        pages.add(modules);
        List<String> fixedExtendedLabels = List.of("原子组件", DrawerModules.TITLE);
        assertThrows(UnsupportedOperationException.class,
                () -> DrawerModulePages.remove(pages, fixedExtendedLabels, modules));
        assertEquals(List.of(widget, modules), pages);
    }

    @Test public void recycledHolderOnlyRetainsThePageAboutToBeBound() {
        FrameLayout holder = new FrameLayout(RuntimeEnvironment.getApplication());
        View nativePage = view(), modulePage = view(), incoming = view();
        holder.addView(nativePage);
        holder.addView(modulePage);
        DrawerModulePages.clearStaleChildren(holder, modulePage);
        DrawerModulePages.clearStaleChildren(holder, modulePage);
        assertEquals(1, holder.getChildCount());
        assertSame(modulePage, holder.getChildAt(0));
        assertNull(nativePage.getParent());

        FrameLayout oldHolder = new FrameLayout(holder.getContext());
        oldHolder.addView(incoming);
        DrawerModulePages.clearStaleChildren(holder, incoming);
        assertEquals(0, holder.getChildCount());
        assertNull(modulePage.getParent());
        assertSame(oldHolder, incoming.getParent());
    }
}
