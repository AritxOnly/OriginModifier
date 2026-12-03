package com.aritxonly.myhypermodifier;

import android.content.res.Configuration;
import android.graphics.Rect;
import android.util.Log;
import android.view.View;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.WeakHashMap;
import io.github.libxposed.api.XposedModule;

/** Adjust native geometry on binding, configuration or preference changes, outside frame callbacks. */
final class NetworkIndicators {
    private static final Rect EMPTY = new Rect();
    private final WeakHashMap<View, Rect> arrows = new WeakHashMap<>();
    private final WeakHashMap<View, Integer> stockGaps = new WeakHashMap<>();
    private final WeakHashMap<View, Integer> signalPadding = new WeakHashMap<>();
    private Field gap;
    private boolean hide, compact, redrawMobile;

    void install(XposedModule module, ClassLoader loader) {
        bind(module, loader, "wifi.ui.view.ModernStatusBarWifiView");
        bind(module, loader, "mobile.ui.view.ModernStatusBarMobileView");
        try {
            Class<?> container = loader.loadClass("com.android.systemui.statusbar.phone.StatusIconContainer");
            gap = container.getField("mIconSpacing");
            for (Method candidate : container.getDeclaredMethods()) {
                if (candidate.getName().startsWith("reloadDimens") && candidate.getParameterCount() == 0
                        && candidate.getReturnType() == void.class)
                    patchReload(module, candidate);
            }
            patchReload(module, container.getDeclaredMethod("onConfigurationChanged", Configuration.class));
        } catch (ReflectiveOperationException e) { Log.w("OriginModifier", "Status icon spacing", e); }
    }

    private void patchReload(XposedModule module, Method method) {
        module.hook(method).intercept(chain -> {
            View view = (View) chain.getThisObject();
            Object result = chain.proceed();
            int px = gap.getInt(view);
            // A nested reload may already have applied compact spacing.
            Integer previous = stockGaps.get(view);
            if (method.getParameterCount() == 0 || previous == null || px != compactGap(view, previous))
                stockGaps.put(view, px);
            if (compact) gap.setInt(view, compactGap(view, stockGaps.get(view)));
            return result;
        });
    }

    private static int compactGap(View view, int stock) {
        return Math.min(stock, Math.round(view.getResources().getDisplayMetrics().density));
    }

    private final View.OnAttachStateChangeListener networkAttachment = new View.OnAttachStateChangeListener() {
        @Override public void onViewAttachedToWindow(View root) {
            if (root.getClass().getName().endsWith("ModernStatusBarMobileView") && gap != null
                    && gap.getDeclaringClass().isInstance(root.getParent())) {
                View group = mobileGroup(root);
                if (group != null) {
                    if (!signalPadding.containsKey(group)) signalPadding.put(group, group.getPaddingStart());
                    setSignalPadding(group, signalPadding.get(group));
                }
            }
            int id = root.getResources().getIdentifier("inout_container", "id", "com.android.systemui");
            View activity = id == 0 ? null : root.findViewById(id);
            if (activity != null && !arrows.containsKey(activity)) {
                arrows.put(activity, activity.getClipBounds());
                if (hide) activity.setClipBounds(EMPTY);
            }
        }
        @Override public void onViewDetachedFromWindow(View root) {
            if (signalPadding.isEmpty() || !root.getClass().getName().endsWith("ModernStatusBarMobileView")) return;
            View group = mobileGroup(root);
            Integer original = signalPadding.remove(group);
            if (original != null) group.setPaddingRelative(original, group.getPaddingTop(),
                    group.getPaddingEnd(), group.getPaddingBottom());
        }
    };
    private static View mobileGroup(View root) {
        // StatusIconContainer counts padding on the slot again when positioning its neighbour.
        int id = root.getResources().getIdentifier("mobile_group", "id", "com.android.systemui");
        return id == 0 ? null : root.findViewById(id);
    }

    private void setSignalPadding(View view, int original) {
        int target = redrawMobile ? 0 : original + (compact ? Math.round(3 * view.getResources().getDisplayMetrics().density) : 0);
        if (target != view.getPaddingStart()) view.setPaddingRelative(target, view.getPaddingTop(),
                view.getPaddingEnd(), view.getPaddingBottom());
    }
    private void bind(XposedModule module, ClassLoader loader, String className) {
        try {
            Class<?> type = loader.loadClass("com.android.systemui.statusbar.pipeline." + className);
            var constructor = type.getDeclaredConstructor(android.content.Context.class, android.util.AttributeSet.class);
            module.hook(constructor).intercept(chain -> {
                Object result = chain.proceed();
                ((View) chain.getThisObject()).addOnAttachStateChangeListener(networkAttachment);
                return result;
            });
        } catch (ReflectiveOperationException e) { Log.w("OriginModifier", className, e); }
    }

    void update(boolean hideNext, boolean compactNext, boolean redrawNext) {
        if (hide != hideNext) {
            hide = hideNext;
            arrows.replaceAll((view, saved) -> {
                if (!hide) { view.setClipBounds(saved); return saved; }
                Rect stock = view.getClipBounds();
                view.setClipBounds(EMPTY);
                return stock;
            });
        }
        if (compact != compactNext || redrawMobile != redrawNext) {
            redrawMobile = redrawNext;
            boolean gapChanged = compact != compactNext;
            compact = compactNext;
            signalPadding.forEach(this::setSignalPadding);
            if (!gapChanged) return;
            stockGaps.forEach((view, stock) -> {
                try {
                    gap.setInt(view, compact ? compactGap(view, stock) : stock);
                    view.requestLayout();
                } catch (IllegalAccessException e) { Log.w("OriginModifier", "Restore status spacing", e); }
            });
        }
    }
}
