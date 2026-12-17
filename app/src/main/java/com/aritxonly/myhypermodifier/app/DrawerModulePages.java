package com.aritxonly.myhypermodifier;

import android.view.View;
import android.widget.FrameLayout;
import java.util.List;

final class DrawerModulePages {
    private DrawerModulePages() {}

    static int widgetIndex(List<?> pages, Object widget) {
        if (widget == null || pages == null || pages.isEmpty() || pages.size() > 2) return -1;
        int last = pages.size() - 1;
        if (last == 1 && (pages.get(0) == null || pages.get(0) == widget)) return -1;
        return pages.get(last) == widget ? last : -1;
    }

    static void insert(List<View> pages, List<String> labels, View modulePage) {
        if (modulePage == null || pages.isEmpty() || pages.size() > 2 || pages.size() != labels.size()
                || labels.contains(DrawerModules.TITLE)) return;
        for (View page : pages) {
            if (page == null || page == modulePage) return;
        }
        int index = pages.size();
        pages.add(modulePage);
        try {
            labels.add(DrawerModules.TITLE);
        } catch (RuntimeException error) {
            pages.remove(index);
            throw error;
        }
    }

    static void remove(List<View> pages, List<String> labels, View modulePage) {
        int last = pages.size() - 1;
        if (modulePage == null || last < 0 || pages.size() != labels.size()
                || pages.get(last) != modulePage || !DrawerModules.TITLE.equals(labels.get(last))) return;
        pages.remove(last);
        try {
            labels.remove(last);
        } catch (RuntimeException error) {
            pages.add(modulePage);
            throw error;
        }
    }

    static void clearStaleChildren(FrameLayout holder, View target) {
        for (int i = holder.getChildCount() - 1; i >= 0; i--) {
            if (holder.getChildAt(i) != target) holder.removeViewAt(i);
        }
    }
}
