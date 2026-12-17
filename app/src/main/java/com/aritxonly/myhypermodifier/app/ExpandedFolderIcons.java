package com.aritxonly.myhypermodifier;

import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.inspector.WindowInspector;
import java.lang.reflect.Method;
import java.util.ArrayList;

/** Identifies an app in the live page of an open workspace or Dock folder. */
final class ExpandedFolderIcons {
    static final String POINT = "展开文件夹图标绘制";
    record Layout(Class<?> host, Class<?> page, Class<?> drawerIcon, Method isOpen, Method folderInfo,
                  Method currentPages, Method icon) {
        Layout(Class<?> host, Class<?> page, Class<?> drawerIcon, String getter) throws ReflectiveOperationException {
            this(host, page, drawerIcon, host.getMethod("isOpen"), host.getMethod("getFolderInfo"),
                    host.getMethod(getter), host.getMethod("getIcon"));
        }
    }

    private final Class<?> slots, app;
    private final Method itemInfo, container, id;
    private final Layout[] layouts;

    ExpandedFolderIcons(Class<?> slots, Class<?> app, Method itemInfo, Method container, Method id, Layout... layouts) {
        this.slots = slots;
        this.app = app;
        this.itemInfo = itemInfo;
        this.container = container;
        this.id = id;
        this.layouts = layouts;
    }

    static ExpandedFolderIcons resolve(ClassLoader loader, LauncherSymbols symbols, Method itemInfo, Class<?> model)
            throws ReflectiveOperationException {
        String prefix = "com.bbk.launcher2.";
        Class<?> slots = loader.loadClass(prefix + "ui.ShortcutAndWidgetContainer");
        Class<?> app = loader.loadClass(symbols.name("w3.c", "v3.c"));
        ArrayList<Layout> layouts = new ArrayList<>(2);
        for (String name : new String[]{"Folder", "OriginFolder"}) {
            String base = prefix + "folder." + name;
            try {
                layouts.add(new Layout(loader.loadClass(base + "Main"), loader.loadClass(base + "PagedView"),
                        loader.loadClass(prefix + "folder." + (name.equals("Folder") ? "DrawerFolderIcon" : "OriginDrawerFolderIcon")),
                        "get" + name + "PagedView"));
            } catch (ReflectiveOperationException | LinkageError e) {
                HookReport.warn(POINT + " · " + name, e);
            }
        }
        if (layouts.isEmpty()) throw new NoSuchMethodException("Folder pagers unavailable");
        return new ExpandedFolderIcons(slots, app, itemInfo, model.getMethod(symbols.name("a", "b")),
                model.getMethod("getId"), layouts.toArray(new Layout[0]));
    }

    boolean contains(View item) throws ReflectiveOperationException {
        if (!item.isAttachedToWindow() || !slots.isInstance(item.getParent())) return false;
        // Both pagers address ItemIcon as a direct child of CellLayout's shortcut container.
        // The normal Workspace also contains CellLayouts, so verify the pager and its owner.
        ViewParent cell = item.getParent().getParent();
        if (cell == null) return false;
        ViewParent page = cell.getParent();
        for (Layout layout : layouts) {
            if (!layout.page.isInstance(page)) continue;
            for (ViewParent host = page.getParent(); host != null; host = host.getParent()) {
                if (!layout.host.isInstance(host)) continue;
                if (layout.currentPages.invoke(host) != page || !(boolean) layout.isOpen.invoke(host)) return false;
                if (layout.drawerIcon.isInstance(layout.icon.invoke(host))) return false;
                Object folder = layout.folderInfo.invoke(host);
                Object child = itemInfo.invoke(item);
                if (folder == null || !app.isInstance(child)) return false;
                long home = (long) container.invoke(folder);
                long folderId = (long) id.invoke(folder);
                return (home == -100L || home == -101L) && folderId >= 0 && folderId == (long) container.invoke(child);
            }
        }
        return false;
    }

    void invalidateVisibleIcons() {
        // This also reaches an already-open folder when the first setting is enabled.
        for (View root : WindowInspector.getGlobalWindowViews()) invalidateVisibleIcons(root, false);
    }

    private void invalidateVisibleIcons(View view, boolean inFolder) {
        if (view.getVisibility() != View.VISIBLE) return;
        if (slots.isInstance(view)) {
            if (inFolder) {
                ViewGroup icons = (ViewGroup) view;
                for (int i = 0; i < icons.getChildCount(); i++) icons.getChildAt(i).invalidate();
            }
            // Open folder sheets are mounted outside workspace shortcut containers.
            return;
        }
        if (!(view instanceof ViewGroup group)) return;
        if (!inFolder) {
            for (Layout layout : layouts) {
                if (layout.host.isInstance(view)) {
                    inFolder = true;
                    break;
                }
            }
        }
        for (int i = 0; i < group.getChildCount(); i++) invalidateVisibleIcons(group.getChildAt(i), inFolder);
    }
}
