package com.aritxonly.myhypermodifier;

import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.util.Log;
import android.util.TypedValue;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import java.lang.ref.WeakReference;
import java.lang.reflect.Method;
import java.util.WeakHashMap;
import io.github.libxposed.api.XposedModule;

/** Scale the contents inside each OEM cutout slot. The clock participates in normal text measurement. */
final class StatusBarScale implements View.OnAttachStateChangeListener {
    static final String LEGACY = "status_scale";
    static final String CLOCK = "status_clock_scale";
    static final String ICONS = "status_icon_scale";
    private final WeakHashMap<ViewGroup, Side> sides = new WeakHashMap<>();
    private final WeakHashMap<TextView, ClockSize> clocks = new WeakHashMap<>();
    private Ids ids;
    private int clockPercent = 100, iconPercent = 100;

    void install(XposedModule module, ClassLoader loader) {
        installBar(module, loader, "com.android.systemui.statusbar.phone.PhoneStatusBarView", false);
        installBar(module, loader, "com.vivo.systemui.statusbar.phone.VivoKeyguardStatusBarView", true);
        try {
            Class<?> clock = loader.loadClass("com.android.systemui.statusbar.policy.Clock");
            hookClockConfig(module, clock.getDeclaredMethod("onConfigurationChanged", Configuration.class));
            hookClockConfig(module, clock.getDeclaredMethod("onDensityOrFontScaleChanged"));
        } catch (ReflectiveOperationException e) {
            Log.w("OriginModifier", "Clock configuration callback unavailable", e);
        }
    }

    private void installBar(XposedModule module, ClassLoader loader, String name, boolean keyguard) {
        try {
            module.hook(loader.loadClass(name).getDeclaredMethod("onAttachedToWindow")).intercept(chain -> {
                Object result = chain.proceed();
                bind((View) chain.getThisObject(), keyguard);
                return result;
            });
        } catch (ReflectiveOperationException e) {
            Log.w("OriginModifier", "Status bar scaling unavailable for " + name, e);
        }
    }

    void bind(View bar, boolean keyguard) {
        if (ids == null) ids = new Ids(bar.getResources());
        View start = bar.findViewById(keyguard ? ids.lockStart : ids.phoneStart);
        View end = bar.findViewById(keyguard ? ids.lockEnd : ids.phoneEnd);
        trackSide(start, true);
        trackSide(end, false);
        // The vivo lock header has carrier/notification views on the left and no small clock.
        if (!keyguard && start != null && start.findViewById(ids.clock) instanceof TextView clock) {
            ClockSize size = clocks.get(clock);
            if (size == null) {
                size = new ClockSize();
                clocks.put(clock, size);
                clock.addOnAttachStateChangeListener(this);
            }
            size.apply(clock, clockPercent, iconPercent);
        }
    }

    private static final class Ids {
        final int phoneStart, phoneEnd, lockStart, lockEnd, clock;

        Ids(Resources res) {
            phoneStart = id(res, "status_bar_start_side_content");
            phoneEnd = id(res, "status_bar_end_side_content");
            lockStart = id(res, "status_bar_start_side_except_heads_up");
            lockEnd = id(res, "system_icons");
            clock = id(res, "clock");
        }

        private static int id(Resources res, String name) {
            int id = res.getIdentifier(name, "id", "com.android.systemui");
            return id == 0 ? View.NO_ID : id;
        }
    }

    private void trackSide(View content, boolean start) {
        if (content != null && content.getParent() instanceof ViewGroup parent) track(parent, content, start);
    }

    void track(ViewGroup parent, View content, boolean start) {
        Side previous = sides.get(parent);
        if (previous != null) {
            if (previous.content.get() == content) return;
            previous.set(parent, 100);
        } else {
            parent.addOnAttachStateChangeListener(this);
        }
        Side side = new Side(content, start);
        sides.put(parent, side);
        side.set(parent, iconPercent);
    }

    @Override public void onViewAttachedToWindow(View view) {}

    @Override public void onViewDetachedFromWindow(View view) {
        view.removeOnAttachStateChangeListener(this);
        if (view instanceof TextView clock) {
            ClockSize size = clocks.remove(clock);
            if (size != null) size.restore(clock);
        } else if (view instanceof ViewGroup parent) {
            Side side = sides.remove(parent);
            if (side != null) side.set(parent, 100);
        }
    }

    void read(SharedPreferences prefs) {
        int old = prefs.getInt(LEGACY, -1);
        update(prefs.getInt(CLOCK, old), prefs.getInt(ICONS, old));
    }

    void update(int clock, int icons) {
        int nextClock = normalize(clock);
        int nextIcons = normalize(icons);
        if (nextClock == clockPercent && nextIcons == iconPercent) return;
        if (nextIcons != iconPercent) sides.forEach((parent, side) -> side.set(parent, nextIcons));
        clockPercent = nextClock;
        iconPercent = nextIcons;
        clocks.forEach((view, size) -> size.apply(view, nextClock, nextIcons));
    }

    private static int normalize(int value) {
        return value <= 0 ? 100 : Math.max(70, Math.min(130, value));
    }

    private void hookClockConfig(XposedModule module, Method method) {
        module.hook(method).intercept(chain -> {
            if (clockPercent == iconPercent) return chain.proceed();
            TextView clock = (TextView) chain.getThisObject();
            ClockSize size = clocks.get(clock);
            if (size == null) return chain.proceed();
            size.restore(clock);
            try {
                return chain.proceed();
            } finally {
                size.apply(clock, clockPercent, iconPercent);
            }
        });
    }

    private static final class ClockSize {
        float stockPx, appliedPx;
        boolean applied;

        void apply(TextView view, int clock, int icons) {
            if (clock == icons) {
                restore(view);
                return;
            }
            // The parent already scales its whole slot. Measure text at the relative size so
            // the final clock has the requested size and notifications start after its real width.
            float current = view.getTextSize();
            if (!applied || current != appliedPx) stockPx = current;
            appliedPx = stockPx * clock / icons;
            if (current != appliedPx) view.setTextSize(TypedValue.COMPLEX_UNIT_PX, appliedPx);
            applied = true;
        }

        void restore(TextView view) {
            if (applied && view.getTextSize() == appliedPx) {
                view.setTextSize(TypedValue.COMPLEX_UNIT_PX, stockPx);
            }
            applied = false;
        }
    }

    private static final class Side implements View.OnLayoutChangeListener {
        final WeakReference<View> content;
        final boolean start;
        float factor = 1f;
        float stockX, stockY, stockPivotX, stockPivotY;
        float appliedX, appliedY, appliedPivotX, appliedPivotY;
        boolean stockPivotSet, applied;
        int stockWidth, appliedWidth;

        Side(View content, boolean start) {
            this.content = new WeakReference<>(content);
            this.start = start;
        }

        void set(ViewGroup parent, int percent) {
            View view = content.get();
            if (view == null) return;
            if (percent == 100) {
                if (factor == 1f) return;
                parent.removeOnLayoutChangeListener(this);
                factor = 1f;
                if (applied) restore(view);
                applied = false;
                return;
            }
            if (factor == 1f) parent.addOnLayoutChangeListener(this);
            factor = percent / 100f;
            layout(parent, view);
        }

        @Override public void onLayoutChange(View parent, int l, int t, int r, int b,
                int oldL, int oldT, int oldR, int oldB) {
            View view = content.get();
            if (view != null && view.getParent() == parent) layout((ViewGroup) parent, view);
        }

        private void layout(ViewGroup parent, View view) {
            if (!(view.getLayoutParams() instanceof ViewGroup.MarginLayoutParams params)) return;
            int available = parent.getWidth() - parent.getPaddingLeft() - parent.getPaddingRight()
                    - params.leftMargin - params.rightMargin;
            if (available <= 0) return;
            if (!applied || params.width != appliedWidth) stockWidth = params.width;
            if (!applied || view.getScaleX() != appliedX) stockX = view.getScaleX();
            if (!applied || view.getScaleY() != appliedY) stockY = view.getScaleY();
            if (!applied || !view.isPivotSet() || view.getPivotX() != appliedPivotX || view.getPivotY() != appliedPivotY) {
                stockPivotSet = view.isPivotSet();
                stockPivotX = view.getPivotX();
                stockPivotY = view.getPivotY();
            }
            // Match the OEM icon overflow measurement to the visual space on this side of the cutout.
            appliedWidth = Math.max(1, (int) Math.floor(available / factor));
            if (stockWidth >= 0) appliedWidth = Math.min(stockWidth, appliedWidth);
            boolean rightEdge = start == (parent.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL);
            appliedPivotX = rightEdge ? appliedWidth : 0f;
            appliedPivotY = view.getHeight() * .5f;
            appliedX = stockX * factor;
            appliedY = stockY * factor;
            if (params.width != appliedWidth) {
                params.width = appliedWidth;
                view.setLayoutParams(params);
            }
            if (!view.isPivotSet() || view.getPivotX() != appliedPivotX) view.setPivotX(appliedPivotX);
            if (view.getPivotY() != appliedPivotY) view.setPivotY(appliedPivotY);
            if (view.getScaleX() != appliedX) view.setScaleX(appliedX);
            if (view.getScaleY() != appliedY) view.setScaleY(appliedY);
            applied = true;
        }

        private void restore(View view) {
            ViewGroup.LayoutParams params = view.getLayoutParams();
            if (params != null && params.width == appliedWidth && params.width != stockWidth) {
                params.width = stockWidth;
                view.setLayoutParams(params);
            }
            if (view.getScaleX() == appliedX) view.setScaleX(stockX);
            if (view.getScaleY() == appliedY) view.setScaleY(stockY);
            if (view.isPivotSet() && view.getPivotX() == appliedPivotX && view.getPivotY() == appliedPivotY) {
                if (stockPivotSet) {
                    view.setPivotX(stockPivotX);
                    view.setPivotY(stockPivotY);
                } else view.resetPivot();
            }
        }
    }
}
