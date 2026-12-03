package com.aritxonly.myhypermodifier;

import android.content.res.Resources;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;

import java.lang.ref.WeakReference;
import java.util.EnumMap;
import java.util.WeakHashMap;

import io.github.libxposed.api.XposedModule;
import static com.aritxonly.myhypermodifier.StatusIconConfig.DEFAULT_GEOMETRY;
import static com.aritxonly.myhypermodifier.StatusIconConfig.Geometry;
import static com.aritxonly.myhypermodifier.StatusIconConfig.Kind;

/** The status icon container owns translations and overflow. Only its actual status-bar slots are edited. */
final class StatusIconGeometry implements View.OnAttachStateChangeListener, View.OnLayoutChangeListener {
    private final EnumMap<Kind, Geometry> rules = new EnumMap<>(Kind.class);
    private final WeakHashMap<View, Slot> slots = new WeakHashMap<>();
    private Ids ids;
    private boolean mobileRedraw, wifiRedraw;

    private MaterialStatusIcons artwork;

    void install(XposedModule module, ClassLoader loader, MaterialStatusIcons artwork) {
        this.artwork = artwork;
        onAttach(module, loader, "com.android.systemui.statusbar.pipeline.shared.ui.view.ModernStatusBarView", false);
        onAttach(module, loader, "com.vivo.systemui.battery.VivoBatteryMeterView", true);
    }

    private void onAttach(XposedModule module, ClassLoader loader, String name, boolean battery) {
        try {
            module.hook(loader.loadClass(name).getDeclaredMethod("onAttachedToWindow")).intercept(chain -> {
                Object result = chain.proceed();
                bind((View) chain.getThisObject(), battery);
                return result;
            });
        } catch (ReflectiveOperationException e) {
            Log.w("OriginModifier", "Status icon geometry unavailable for " + name, e);
        }
    }

    private void bind(View root, boolean battery) {
        if (!(root.getParent() instanceof View)) return;
        if (ids == null) ids = new Ids(root.getResources());
        if (battery) {
            if (ids.hosts.isBattery(root) && root instanceof LinearLayout meter)
                track(root, meter, Kind.BATTERY, null);
            return;
        }
        Kind kind;
        if (root.getId() == ids.wifi) kind = Kind.WIFI;
        else if (root.getId() == ids.mobile) kind = Kind.MOBILE;
        else return;
        if (!ids.hosts.containsIcon(root)) return;
        View group = root.findViewById(kind == Kind.WIFI ? ids.wifiGroup : ids.mobileGroup);
        if (root instanceof FrameLayout && group instanceof LinearLayout content && group.getParent() == root) {
            View activity = content.findViewById(ids.activity);
            track(root, content, kind, activity);
            if (activity != null) {
                boolean wifi = kind == Kind.WIFI;
                artwork.bindXmlArrow(activity.findViewById(wifi ? ids.wifiIn : ids.mobileIn),
                        wifi ? ids.wifiInSrc : ids.mobileInSrc);
                artwork.bindXmlArrow(activity.findViewById(wifi ? ids.wifiOut : ids.mobileOut),
                        wifi ? ids.wifiOutSrc : ids.mobileOutSrc);
            }
        }
    }

    private static final class Ids {
        final StatusIconHosts hosts;
        final int wifi, mobile, wifiGroup, mobileGroup, activity;
        final int wifiIn, wifiOut, mobileIn, mobileOut, wifiInSrc, wifiOutSrc, mobileInSrc, mobileOutSrc;
        Ids(Resources res) {
            wifiIn = id(res, "wifi_in");
            wifiInSrc = res.getIdentifier("vivo_wifi_activity_in", "drawable", "com.android.systemui");
            wifiOut = id(res, "wifi_out");
            wifiOutSrc = res.getIdentifier("vivo_wifi_activity_out", "drawable", "com.android.systemui");
            mobileIn = id(res, "mobile_in");
            mobileInSrc = res.getIdentifier("vivo_data_activity_in", "drawable", "com.android.systemui");
            mobileOut = id(res, "mobile_out");
            mobileOutSrc = res.getIdentifier("vivo_data_activity_out", "drawable", "com.android.systemui");
            hosts = new StatusIconHosts(res);
            wifi = id(res, "wifi_combo");
            mobile = id(res, "mobile_combo");
            wifiGroup = id(res, "wifi_group");
            mobileGroup = id(res, "mobile_group");
            activity = id(res, "inout_container");
        }
        private static int id(Resources res, String name) {
            // Android never assigns 0 to View IDs; unnamed views use -1.
            return res.getIdentifier(name, "id", "com.android.systemui");
        }
    }

    void track(View root, LinearLayout group, Kind kind, View activityView) {
        if (slots.containsKey(root)) return;
        Slot slot = new Slot(kind, group, activityView);
        slots.put(root, slot);
        root.addOnAttachStateChangeListener(this);
        if (slot.activity != null) slot.activity.setEnabled(mobileRedraw);
        if (wifiRedraw) slot.positionWifiActivity(true);
        applyRule(root, slot, effectiveRule(kind));
    }

    void setWifiRedraw(boolean enabled) {
        if (wifiRedraw == enabled) return;
        wifiRedraw = enabled;
        slots.forEach((root, slot) -> slot.positionWifiActivity(enabled));
    }

    void setMobileRedraw(boolean enabled) {
        if (mobileRedraw == enabled) return;
        mobileRedraw = enabled;
        slots.forEach((root, slot) -> {
            if (slot.kind != Kind.MOBILE) return;
            if (slot.activity != null) slot.activity.setEnabled(enabled);
            applyRule(root, slot, effectiveRule(slot.kind));
        });
    }

    void update(Kind kind, Geometry rule) {
        if (rule.equals(rules.getOrDefault(kind, DEFAULT_GEOMETRY))) return;
        rules.put(kind, rule);
        slots.forEach((root, slot) -> {
            if (slot.kind == kind) applyRule(root, slot, effectiveRule(kind));
        });
    }

    private Geometry effectiveRule(Kind kind) {
        return StatusIconConfig.spacedGeometry(rules.getOrDefault(kind, DEFAULT_GEOMETRY), kind == Kind.MOBILE && mobileRedraw);
    }

    private void applyRule(View root, Slot slot, Geometry rule) {
        boolean active = !rule.equals(DEFAULT_GEOMETRY);
        slot.rule = rule;
        boolean wasActive = slot.active;
        if (wasActive != active) {
            slot.active = active;
            if (active) root.addOnLayoutChangeListener(this);
            else root.removeOnLayoutChangeListener(this);
        }
        if (active || wasActive) slot.apply(root, rule);
    }

    @Override public void onLayoutChange(View root, int l, int t, int r, int b, int ol, int ot, int or, int ob) {
        Slot slot = slots.get(root);
        if (slot != null && slot.needsRefresh(root)) slot.apply(root, slot.rule);
    }

    @Override public void onViewAttachedToWindow(View v) {}

    @Override public void onViewDetachedFromWindow(View root) {
        Slot slot = slots.remove(root);
        if (slot != null && slot.activity != null) slot.activity.setEnabled(false);
        if (slot != null && wifiRedraw) slot.positionWifiActivity(false);
        if (slot != null && slot.active) applyRule(root, slot, DEFAULT_GEOMETRY);
        root.removeOnAttachStateChangeListener(this);
    }

    /** Each axis restores the most recent external value and writes only if the effective value changes. */
    private static final class IntProperty {
        private int stock, applied;
        private boolean owned;
        int next(int actual, boolean override, int target) {
            if (!owned || actual != applied) stock = actual;
            owned = override;
            applied = override ? target : stock;
            return applied;
        }
    }

    private static final class Scale {
        float stock, applied;
        boolean owned;
        float next(float current, float factor) {
            if (!owned || current != applied) stock = current;
            owned = factor != 1f;
            applied = owned ? stock * factor : stock;
            return applied;
        }
    }

    private static final class Slot {
        final Kind kind;
        final WeakReference<LinearLayout> content;
        final MobileRedrawActivity.Position activity;
        final WeakReference<View> wifiActivity;
        int previousWifiGravity;
        boolean ownsWifiGravity;
        final IntProperty width = new IntProperty(), outerWidth = new IntProperty(), gravity = new IntProperty();
        final IntProperty firstMargin = new IntProperty(), secondMargin = new IntProperty();
        final Scale x = new Scale(), y = new Scale();
        boolean active;
        Geometry rule;
        float density;
        int direction;
        ViewGroup.LayoutParams lastParams, lastRootParams;

        Slot(Kind kind, LinearLayout group, View activityView) {
            this.kind = kind;
            content = new WeakReference<>(group);
            wifiActivity = kind == Kind.WIFI && activityView != null && activityView.getLayoutParams() instanceof FrameLayout.LayoutParams
                    ? new WeakReference<>(activityView) : null;
            activity = kind == Kind.MOBILE && activityView != null && activityView.getLayoutParams() instanceof LinearLayout.LayoutParams
                    ? new MobileRedrawActivity.Position(activityView) : null;
        }

        void positionWifiActivity(boolean enabled) {
            if (wifiActivity == null) return;
            View view = wifiActivity.get();
            if (view == null || !(view.getLayoutParams() instanceof FrameLayout.LayoutParams lp)) return;
            // The two OEM arrows share a 14 x 10 dp canvas, with both glyphs at its right edge.
            int target = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
            if (enabled) {
                if (ownsWifiGravity) return;
                previousWifiGravity = lp.gravity;
                ownsWifiGravity = true;
            } else {
                if (!ownsWifiGravity) return;
                ownsWifiGravity = false;
                if (lp.gravity != target) return;
                target = previousWifiGravity;
            }
            if (lp.gravity != target) {
                lp.gravity = target;
                view.setLayoutParams(lp);
            }
        }

        boolean needsRefresh(View root) {
            LinearLayout group = content.get();
            return group != null && (density != root.getResources().getDisplayMetrics().density
                    || direction != root.getLayoutDirection() || lastRootParams != root.getLayoutParams()
                    || lastParams != group.getLayoutParams());
        }

        void apply(View root, Geometry g) {
            LinearLayout group = content.get();
            if (group == null || !(group.getLayoutParams() instanceof ViewGroup.MarginLayoutParams lp)) return;
            density = root.getResources().getDisplayMetrics().density;
            direction = root.getLayoutDirection();
            lastRootParams = root.getLayoutParams();
            lastParams = lp;
            int start = g.startMarginDp(), end = g.endMarginDp();
            int newWidth = width.next(lp.width, g.slotWidthDp() >= 0, px(g.slotWidthDp()));
            boolean paramsChanged = lp.width != newWidth;
            lp.width = newWidth;
            paramsChanged |= margins(lp, start, end);
            if (paramsChanged) group.setLayoutParams(lp);

            // Preserve the OEM vertical alignment. Center the whole glyph group (including badges)
            // within an explicitly sized slot. The circular overflow dot remains owned by the container.
            int currentGravity = group.getGravity();
            int newGravity = gravity.next(currentGravity, g.slotWidthDp() >= 0,
                    (currentGravity & ~Gravity.RELATIVE_HORIZONTAL_GRAVITY_MASK) | Gravity.CENTER_HORIZONTAL);
            if (currentGravity != newGravity) group.setGravity(newGravity);
            if (root != group && lastRootParams != null) {
                // In StatusIconContainer, measureChild and the translation pass ignore the root's
                // layout margins. FrameLayout measures the inner group's margins as part of the slot.
                int physicalWidth = newWidth + lp.getMarginStart() + lp.getMarginEnd()
                        + root.getPaddingLeft() + root.getPaddingRight();
                int next = outerWidth.next(lastRootParams.width, g.slotWidthDp() >= 0, physicalWidth);
                if (lastRootParams.width != next) {
                    lastRootParams.width = next;
                    root.setLayoutParams(lastRootParams);
                }
            }
            float size = g.sizePercent() / 100f;
            float sx = x.next(group.getScaleX(), size);
            float sy = y.next(group.getScaleY(), size * (g.heightPercent() / 100f));
            if (group.getScaleX() != sx) group.setScaleX(sx);
            if (group.getScaleY() != sy) group.setScaleY(sy);
        }

        private int px(int dp) { return Math.round(dp * density); }

        private boolean margins(ViewGroup.MarginLayoutParams lp, int start, int end) {
            if (lp.isMarginRelative()) {
                boolean changed = relativeMargin(lp, firstMargin, true, start);
                return relativeMargin(lp, secondMargin, false, end) || changed;
            }
            // Keep absolute OEM layout params absolute, including after a live RTL change.
            boolean rtl = direction == View.LAYOUT_DIRECTION_RTL;
            int left = rtl ? end : start, right = rtl ? start : end;
            int a = firstMargin.next(lp.leftMargin, left >= 0, px(left));
            int b = secondMargin.next(lp.rightMargin, right >= 0, px(right));
            boolean changed = a != lp.leftMargin || b != lp.rightMargin;
            lp.leftMargin = a;
            lp.rightMargin = b;
            return changed;
        }

        private boolean relativeMargin(ViewGroup.MarginLayoutParams lp, IntProperty edge, boolean start, int dp) {
            if (!edge.owned && dp < 0) return false;
            int current = start ? lp.getMarginStart() : lp.getMarginEnd();
            if (!edge.owned || current != edge.applied) {
                // Getters resolve an unspecified relative side to a physical margin. Probe a copy
                // only when taking ownership, so restoring "unspecified" preserves future RTL changes.
                ViewGroup.MarginLayoutParams probe = new ViewGroup.MarginLayoutParams(lp);
                if (start) probe.setMarginEnd(Integer.MIN_VALUE);
                else probe.setMarginStart(Integer.MIN_VALUE);
                if (!probe.isMarginRelative()) current = Integer.MIN_VALUE;
            }
            int next = edge.next(current, dp >= 0, px(dp));
            if (current == next) return false;
            if (start) lp.setMarginStart(next);
            else lp.setMarginEnd(next);
            return true;
        }
    }
}
