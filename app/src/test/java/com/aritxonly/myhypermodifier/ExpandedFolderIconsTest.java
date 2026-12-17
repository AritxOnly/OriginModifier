package com.aritxonly.myhypermodifier;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.widget.FrameLayout;
import android.widget.TextView;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, application = Application.class)
public class ExpandedFolderIconsTest {
    public static class Model {
        long parent;
        Model(long parent) { this.parent = parent; }
        public long getContainer() { return parent; }
        public long getId() { return 47; }
    }
    public static class App extends Model { App(long parent) { super(parent); } }
    public static class Icon extends TextView {
        Model model = new App(47);
        Icon(Context c) { super(c); }
        public Model getInfo() { return model; }
    }
    public static class Host extends FrameLayout {
        boolean open = true;
        Model model = new Model(-100);
        Object anchor;
        Pages pages;
        Host(Context c) { super(c); }
        public Pages getPages() { return pages; }
        public boolean isOpen() { return open; }
        public Model getFolderInfo() { return model; }
        public Object getIcon() { return anchor; }
    }
    public static class DrawerFolder {}
    public static class Pages extends FrameLayout { Pages(Context c) { super(c); } }
    public static class Slots extends FrameLayout { Slots(Context c) { super(c); } }
    private Host host;
    private Slots slots;
    private ExpandedFolderIcons scope;
    private Icon icon;

    @Before public void attachFolder() throws Exception {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        host = new Host(activity);
        host.pages = new Pages(activity);
        FrameLayout cell = new FrameLayout(activity);
        slots = new Slots(activity);
        icon = new Icon(activity);
        slots.addView(icon);
        cell.addView(slots);
        host.pages.addView(cell);
        host.addView(host.pages);
        activity.setContentView(host);
        scope = new ExpandedFolderIcons(Slots.class, App.class, Icon.class.getMethod("getInfo"),
                Model.class.getMethod("getContainer"), Model.class.getMethod("getId"),
                new ExpandedFolderIcons.Layout(Host.class, Pages.class, DrawerFolder.class, "getPages"));
    }

    @Test public void matchesOnlyTheOpenedDesktopOrDockFolderOwningTheApp() throws Exception {
        assertTrue(scope.contains(icon));
        host.model.parent = -101;
        assertTrue(scope.contains(icon));
        host.anchor = new DrawerFolder();
        assertFalse(scope.contains(icon));
        host.anchor = null;
        host.open = false;
        assertFalse(scope.contains(icon));
        host.open = true;
        host.model.parent = -102;
        assertFalse(scope.contains(icon));
        host.model.parent = -100;
        icon.model.parent = 98;
        assertFalse(scope.contains(icon));
        icon.model = new Model(47);
        assertFalse(scope.contains(icon));
    }

    @Test public void ignoresOldPagesDetachedCellsAndWorkspaceReparenting() throws Exception {
        host.pages = new Pages(host.getContext());
        assertFalse(scope.contains(icon));
        slots.removeView(icon);
        assertFalse(scope.contains(icon));
        host.addView(icon);
        assertFalse(scope.contains(icon));
    }
}
