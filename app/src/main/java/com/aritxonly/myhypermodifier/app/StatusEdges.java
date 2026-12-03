package com.aritxonly.myhypermodifier;

import android.graphics.Rect;
import android.util.Log;
import android.view.DisplayCutout;
import android.view.View;
import android.view.WindowInsets;
import android.widget.LinearLayout;
import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.util.WeakHashMap;
import io.github.libxposed.api.XposedModule;

final class StatusEdges {
    private final WeakHashMap<View, Padding> bars = new WeakHashMap<>();
    private int left = -1, right = -1;

    void install(XposedModule module, ClassLoader loader) {
        try {
            Class<?> phone = loader.loadClass("com.android.systemui.statusbar.phone.PhoneStatusBarView");
            Field fetcher = phone.getDeclaredField("mInsetsFetcher");
            fetcher.setAccessible(true);
            module.hook(phone.getDeclaredMethod("updateSafeInsets")).intercept(chain -> {
                Object result = chain.proceed();
                View bar = (View) chain.getThisObject();
                // Before the controller attaches, the OEM method returns without writing padding.
                if (fetcher.get(bar) != null) {
                    WindowInsets insets = bar.getRootWindowInsets();
                    onInsetsWritten(bar, insets == null ? null : insets.getDisplayCutout());
                }
                return result;
            });
        } catch (ReflectiveOperationException e) { Log.w("OriginModifier", "Phone status bar edges unavailable", e); }

        try {
            Class<?> keyguard = loader.loadClass("com.vivo.systemui.statusbar.phone.VivoKeyguardStatusBarView");
            Class<?> provider = loader.loadClass("com.android.systemui.statusbar.layout.StatusBarContentInsetsProvider");
            Field contents = keyguard.getDeclaredField("mKeyguardStatusBar");
            contents.setAccessible(true);
            module.hook(keyguard.getDeclaredMethod("setDisplayCutout", DisplayCutout.class, provider)).intercept(chain -> {
                Object result = chain.proceed();
                // The child receives fresh physical padding even when the method returns false.
                View bar = (View) contents.get(chain.getThisObject());
                if (bar != null) onInsetsWritten(bar, (DisplayCutout) chain.getArg(0));
                return result;
            });
        } catch (ReflectiveOperationException e) { Log.w("OriginModifier", "Keyguard status bar edges unavailable", e); }
    }

    void onInsetsWritten(View bar, DisplayCutout cutout) {
        Padding state = bars.computeIfAbsent(bar, ignored -> new Padding());
        state.stockLeft = bar.getPaddingLeft();
        state.stockRight = bar.getPaddingRight();
        state.applied = false;
        state.cutout = cutout;
        if (left >= 0 || right >= 0) apply(bar, state);
    }

    void update(int nextLeft, int nextRight) {
        if (nextLeft == left && nextRight == right) return;
        left = nextLeft;
        right = nextRight;
        bars.forEach(this::apply);
    }

    private void apply(View bar, Padding state) {
        // Preserve live changes from another owner when a side returns to system control.
        int currentLeft = bar.getPaddingLeft(), currentRight = bar.getPaddingRight();
        if (!state.applied || currentLeft != state.appliedLeft) state.stockLeft = currentLeft;
        if (!state.applied || currentRight != state.appliedRight) state.stockRight = currentRight;

        int l = state.stockLeft, r = state.stockRight;
        if (left >= 0 || right >= 0) {
            int safeLeft = 0, safeRight = 0;
            if (state.cutout != null) {
                safeLeft = state.cutout.getSafeInsetLeft();
                safeRight = state.cutout.getSafeInsetRight();
                Rect top = state.cutout.getBoundingRectTop();
                int width = bar.getRootView().getWidth();
                if (width == 0) width = bar.getResources().getDisplayMetrics().widthPixels;
                if (!top.isEmpty() && top.left <= 0) safeLeft = Math.max(safeLeft, top.right);
                if (!top.isEmpty() && top.right >= width) safeRight = Math.max(safeRight, width - top.left);
            }
            float density = bar.getResources().getDisplayMetrics().density;
            if (left >= 0) l = Math.max(Math.round(left * density), safeLeft);
            if (right >= 0) r = Math.max(Math.round(right * density), safeRight);
        }

        if (currentLeft != l || currentRight != r) bar.setPadding(l, bar.getPaddingTop(), r, bar.getPaddingBottom());
        state.appliedLeft = l;
        state.appliedRight = r;
        state.applied = left >= 0 || right >= 0;
        int deltaLeft = l - state.stockLeft, deltaRight = r - state.stockRight;
        if (state.slots == null && (deltaLeft != 0 || deltaRight != 0)) {
            state.slots = new Slots(find(bar, "status_bar_start_side_container"),
                    find(bar, "status_bar_end_side_container"), find(bar, "cutout_space_view"));
        }
        if (state.slots != null) state.slots.apply(deltaLeft, deltaRight);
    }

    private static View find(View root, String name) {
        int id = root.getResources().getIdentifier(name, "id", "com.android.systemui");
        return id == 0 ? null : root.findViewById(id);
    }

    private static final class Padding {
        int stockLeft, stockRight, appliedLeft, appliedRight;
        boolean applied;
        DisplayCutout cutout;
        Slots slots;
    }

    // Both vivo layouts put the camera spacer between two 0dp, weighted children.
    // Compensate asymmetric edge changes in their measured widths, keeping the camera
    // at its OEM position without changing the OEM weights, spacer, or sensor padding.
    static final class Slots {
        final WeakReference<View> start, end, spacer;
        private int startWidth, endWidth;

        Slots(View start, View end, View spacer) {
            this.start = new WeakReference<>(start);
            this.end = new WeakReference<>(end);
            this.spacer = new WeakReference<>(spacer);
        }

        void apply(int deltaLeft, int deltaRight) {
            View a = start.get(), b = end.get(), gap = spacer.get();
            if (a == null || b == null || gap == null || !(gap.getParent() instanceof LinearLayout row)
                    || a.getParent() != row || b.getParent() != row
                    || !(a.getLayoutParams() instanceof LinearLayout.LayoutParams first)
                    || !(b.getLayoutParams() instanceof LinearLayout.LayoutParams last)) return;
            int nextStart = 0, nextEnd = 0;
            if (first.width == startWidth && last.width == endWidth && gap.getVisibility() != View.GONE
                    && gap.getLayoutParams().width > 0 && first.weight > 0 && last.weight > 0) {
                boolean rtl = row.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL;
                int dStart = rtl ? deltaRight : deltaLeft;
                int dEnd = rtl ? deltaLeft : deltaRight;
                // Positive base width on one side shifts the weighted split. LayoutDirection
                // determines which edge owns the first logical child.
                nextStart = Math.max(0, Math.round(dEnd * first.weight / last.weight - dStart));
                nextEnd = Math.max(0, Math.round(dStart * last.weight / first.weight - dEnd));
            }
            if (first.width == startWidth && first.width != nextStart) {
                first.width = nextStart;
                a.setLayoutParams(first);
            }
            if (last.width == endWidth && last.width != nextEnd) {
                last.width = nextEnd;
                b.setLayoutParams(last);
            }
            startWidth = nextStart;
            endWidth = nextEnd;
        }
    }
}
