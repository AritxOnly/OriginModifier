package com.aritxonly.myhypermodifier.app.iosbar;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.res.Resources;
import android.graphics.Canvas;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;

import io.github.libxposed.api.XposedInterface.ExceptionMode;
import io.github.libxposed.api.XposedModule;

/** Installs the iOS bar inside PhoneStatusBarView and keeps the native glyphs invisible. */
final class IosStatusBar {
    private static final String TAG = "iOSBar";
    private static final String SYSUI = "com.android.systemui";
    private static final String PSBV = "com.android.systemui.statusbar.phone.PhoneStatusBarView";
    private static final String CLOCK = "com.android.systemui.statusbar.policy.Clock";
    private static final String BATTERY = "com.vivo.systemui.battery.VivoBatteryMeterView";

    private final XposedModule module;
    private final Handler main = new Handler(Looper.getMainLooper());
    private volatile boolean enabled = true;

    private View psbv;
    private IosBarView bar;
    private View sysIcons, statusIcons, battery, clock, notifArea, notifIcons, carrier;
    private String[] styledDescriptions = new String[0];
    private View islandView;
    private IosBarView kgBar;
    private View kgIcons, kgBattery, kgCarrier;
    private boolean kgCarrierStyled;
    private volatile boolean expansionRegistered;
    private static volatile float sFraction;
    private long lastShadeSweep;
    private volatile View ncClock;
    private static final java.util.ArrayList<View> NC_CLOCKS = new java.util.ArrayList<>();

    static float shadeFraction() { return sFraction; }
    static volatile String debug = "";

    private final Runnable maintain = new Runnable() {
        @Override public void run() {
            if (enabled) {
                applyHide();
                debug = "";
                syncTintFromBattery();
                syncLayout();
            }
            main.postDelayed(this, 1000);
        }
    };

    private static volatile IosStatusBar CURRENT;

    IosStatusBar(XposedModule module) {
        CURRENT = this;
        this.module = module;
    }

    void install(ClassLoader cl) throws Throwable {
        Method finish = cl.loadClass(PSBV).getDeclaredMethod("onFinishInflate");
        module.hook(finish).setExceptionMode(ExceptionMode.PROTECTIVE).intercept(chain -> {
            Object result = chain.proceed();
            try {
                attach((View) chain.getThisObject());
            } catch (Throwable t) {
                Log.w(TAG, "attach failed", t);
            }
            return result;
        });

        // The system computes light/dark bar appearance. Hook every likely
        // dispatcher so our bar follows it even if the battery callback is late.
        hookDark(cl, PSBV);
        hookDark(cl, "com.android.systemui.statusbar.phone.LightBarController");
        hookDark(cl, "com.android.systemui.statusbar.phone.StatusBar");

        try {
            Method onDraw = cl.loadClass(BATTERY).getDeclaredMethod("onDraw", Canvas.class);
            module.hook(onDraw).setExceptionMode(ExceptionMode.PROTECTIVE).intercept(chain -> {
                if (enabled && battery != null && chain.getThisObject() == battery) {
                    return null;
                }
                return chain.proceed();
            });
        } catch (Throwable t) {
            Log.w(TAG, "battery onDraw hook unavailable", t);
        }

        try {
            Method setAlpha = cl.loadClass(BATTERY).getDeclaredMethod("setAlpha", float.class);
            module.hook(setAlpha).setExceptionMode(ExceptionMode.PROTECTIVE).intercept(chain -> {
                if (enabled && battery != null && chain.getThisObject() == battery) {
                    return chain.proceed(new Object[]{0f});
                }
                return chain.proceed();
            });
        } catch (Throwable ignored) {
        }

        try {
            Method setVis = cl.loadClass(BATTERY).getDeclaredMethod("setVisibility", int.class);
            module.hook(setVis).setExceptionMode(ExceptionMode.PROTECTIVE).intercept(chain -> {
                if (enabled && battery != null && chain.getThisObject() == battery) {
                    return chain.proceed(new Object[]{View.INVISIBLE});
                }
                return chain.proceed();
            });
        } catch (Throwable t) {
            Log.w(TAG, "battery visibility hook unavailable", t);
        }

        try {
            Class<?> ck = cl.loadClass(CLOCK);
            Method setVis = ck.getDeclaredMethod("setVisibility", int.class);
            module.hook(setVis).setExceptionMode(ExceptionMode.PROTECTIVE).intercept(chain -> {
                if (enabled) return chain.proceed(new Object[]{View.GONE});
                return chain.proceed();
            });
            try {
                Method setAlpha = ck.getDeclaredMethod("setAlpha", float.class);
                module.hook(setAlpha).setExceptionMode(ExceptionMode.PROTECTIVE).intercept(chain -> {
                    if (enabled) return chain.proceed(new Object[]{0f});
                    return chain.proceed();
                });
            } catch (Throwable ignored) {
            }

        } catch (Throwable t) {
            Log.w(TAG, "clock hook unavailable", t);
        }

        try {
            Method dark = cl.loadClass(BATTERY).getDeclaredMethod(
                    "onDarkChanged", ArrayList.class, float.class, int.class);
            module.hook(dark).setExceptionMode(ExceptionMode.PROTECTIVE).intercept(chain -> {
                Object result = chain.proceed();
                try {
                    IosBarView b = bar;
                    if (b != null && (battery == null || chain.getThisObject() == battery)) {
                        b.setTint((Integer) chain.getArg(2), (Float) chain.getArg(1));
                    }
                } catch (Throwable ignored) {
                }
                return result;
            });
        } catch (Throwable t) {
            Log.w(TAG, "battery tint hook unavailable", t);
        }

        hookAddView(cl);
        hookCapsuleClass(cl);
        hookIslandCallbacks(cl);
        hookKeyguard(cl);
        hookShadeExpansion(cl);
        hookClockDraw(cl);
        hookClockTransition(cl);
        IosPrefs.subscribe(key -> main.post(this::reload));
        Log.i(TAG, "hooks installed");
    }

    /** Tracks the notification-shade pull progress so the clock can hand over. */
    private void hookShadeExpansion(ClassLoader cl) {
        try {
            Class<?> mgr = cl.loadClass("com.android.systemui.shade.ShadeExpansionStateManager");
            Class<?> lis = cl.loadClass("com.android.systemui.shade.ShadeExpansionListener");
            Object proxy = java.lang.reflect.Proxy.newProxyInstance(
                    lis.getClassLoader(), new Class<?>[]{lis}, (p, m, a) -> {
                        if (m.getName().equals("onPanelExpansionChanged") && a != null && a.length > 0) {
                            try {
                                Object ev = a[0];
                                Object f = ev.getClass().getMethod("getFraction").invoke(ev);
                                if (f instanceof Float) sFraction = (Float) f;
                            } catch (Throwable ignored) {
                            }
                        }
                        return null;
                    });
            for (Method m : mgr.getDeclaredMethods()) {
                if (!m.getName().equals("addExpansionListener")) continue;
                module.hook(m).setExceptionMode(ExceptionMode.PROTECTIVE).intercept(chain -> {
                    Object r = chain.proceed();
                    synchronized (IosStatusBar.this) {
                        if (!expansionRegistered) {
                            expansionRegistered = true;
                            try {
                                chain.getThisObject().getClass()
                                        .getMethod("addExpansionListener", lis)
                                        .invoke(chain.getThisObject(), proxy);
                                Log.i(TAG, "shade expansion listener registered");
                            } catch (Throwable t) {
                                expansionRegistered = false;
                                Log.w(TAG, "shade listener register failed", t);
                            }
                        }
                    }
                    return r;
                });
            }
        } catch (Throwable t) {
            Log.w(TAG, "shade expansion hook unavailable", t);
        }
    }

    /**
     * vivo keeps re-showing its clock during the shade animation, so hiding it
     * is a losing race. TextView.onDraw is the one place every clock must go
     * through; skip the ones that are the system status-bar clock.
     */
    private void hookClockDraw(ClassLoader cl) {
        try {
            Method m = cl.loadClass("android.widget.TextView")
                    .getDeclaredMethod("onDraw", Canvas.class);
            module.hook(m).setExceptionMode(ExceptionMode.PROTECTIVE).intercept(chain -> {
                if (enabled) {
                    Object o = chain.getThisObject();
                    if (o instanceof View && isClockView((View) o)) return null;
                }
                return chain.proceed();
            });
        } catch (Throwable t) {
            Log.w(TAG, "clock text guard unavailable", t);
        }
        // vivo's clock may be a custom container that paints its own text, so
        // suppress the whole subtree of the native clock view.
        try {
            Method d = cl.loadClass("android.view.View").getDeclaredMethod("draw", Canvas.class);
            module.hook(d).setExceptionMode(ExceptionMode.PROTECTIVE).intercept(chain -> {
                if (enabled) {
                    Object o = chain.getThisObject();
                    if (o instanceof View && isClockViewOrChild((View) o)) return null;
                }
                return chain.proceed();
            });
            Log.i(TAG, "View.draw clock guard installed");
        } catch (Throwable t) {
            Log.w(TAG, "clock draw guard unavailable", t);
        }
    }

    private static boolean isClockViewOrChild(View v) {
        View c = CURRENT.clock;
        if (c == null) return false;
        View cur = v;
        for (int i = 0; i < 4 && cur != null; i++) {
            if (cur == c) return true;
            Object p = cur.getParent();
            cur = p instanceof View ? (View) p : null;
        }
        return false;
    }

    private static boolean isClockView(View v) {
        // Only the real status-bar clock instance: vivo clones it for the
        // fly-in animation, and that clone must stay drawable.
        return v == CURRENT.clock;
    }

    /** System status-bar clock: package 0x7f, id name "clock". */
    /**
     * vivo animates a "fake clock" from the status-bar clock position into the
     * notification-centre header; that fake clock is the one that flashes at the
     * native position. FucSuperX turns this off by hooking the transition
     * controller, and the header then simply fades in where it belongs.
     */
    private void hookClockTransition(ClassLoader cl) {
        try {
            Class<?> ctl = Class.forName(
                    "com.vivo.systemui.animation.header.VivoQsHeaderTransitionAnimationController",
                    false, cl);
            for (Method m : ctl.getDeclaredMethods()) {
                if (!m.getName().equals("enableAnimation")) continue;
                module.hook(m).setExceptionMode(ExceptionMode.PROTECTIVE).intercept(chain -> {
                    // vivo's "fake clock" flies in from the native clock position;
                    // turn it off so the header clock just fades in where it is.
                    if (enabled) return false;
                    return chain.proceed();
                });
                transitionHooked = true;
                Log.i(TAG, "native clock fly animation disabled");
            }
        } catch (Throwable t) {
            Log.w(TAG, "clock transition controller unavailable", t);
        }
        try {
            Class<?> header = cl.loadClass(
                    "com.vivo.systemuiplugin.systemui.statusbar.header.VivoQSHeader");
            Method shortAnim = header.getDeclaredMethod("runShortAnimation");
            module.hook(shortAnim).setExceptionMode(ExceptionMode.PROTECTIVE).intercept(chain -> {
                if (enabled) return true;
                return chain.proceed();
            });
            transitionHooked = true;
            Log.i(TAG, "header short animation forced");
        } catch (Throwable t) {
            Log.w(TAG, "header short animation hook unavailable", t);
        }
    }

    private void hookKeyguard(ClassLoader cl) {
        String[] classes = {
                "com.android.systemui.statusbar.phone.KeyguardStatusBarView",
                "com.vivo.systemui.statusbar.phone.VivoKeyguardStatusBarView"
        };
        for (String cn : classes) {
            try {
                Class<?> kc = cl.loadClass(cn);
                Method fin = kc.getDeclaredMethod("onFinishInflate");
                module.hook(fin).setExceptionMode(ExceptionMode.PROTECTIVE).intercept(chain -> {
                    Object r = chain.proceed();
                    try { attachKeyguard((View) chain.getThisObject()); }
                    catch (Throwable t) { Log.w(TAG, "keyguard attach failed", t); }
                    return r;
                });
                try {
                    Method dark = kc.getDeclaredMethod("onDarkChanged",
                            ArrayList.class, float.class, int.class);
                    module.hook(dark).setExceptionMode(ExceptionMode.PROTECTIVE).intercept(chain -> {
                        Object r = chain.proceed();
                        try {
                            IosBarView b = kgBar;
                            if (b != null) b.setTint((Integer) chain.getArg(2), (Float) chain.getArg(1));
                        } catch (Throwable ignored) {
                        }
                        return r;
                    });
                } catch (Throwable ignored) {
                }
                try {
                    Method dk = kc.getDeclaredMethod("setDarkOnKeyguard", int.class, boolean.class);
                    module.hook(dk).setExceptionMode(ExceptionMode.PROTECTIVE).intercept(chain -> {
                        Object r = chain.proceed();
                        try {
                            IosBarView b = kgBar;
                            if (b != null) {
                                b.setTint((Integer) chain.getArg(0),
                                        ((Boolean) chain.getArg(1)) ? 1f : 0f);
                            }
                        } catch (Throwable ignored) {
                        }
                        return r;
                    });
                } catch (Throwable ignored) {
                }
                Log.i(TAG, "keyguard hooked: " + cn);
            } catch (Throwable t) {
                Log.w(TAG, "keyguard class unavailable: " + cn, t);
            }
        }
    }

    private void attachKeyguard(View view) {
        if (!(view instanceof ViewGroup)) return;
        ViewGroup frame = (ViewGroup) view;
        View existing = frame.findViewWithTag("iosbar_keyguard");
        if (existing instanceof IosBarView) {
            kgBar = (IosBarView) existing;
            reload();
            return;
        }
        Resources res = view.getResources();
        try {
            Method end = view.getClass().getMethod("getStatusBarEndSide");
            Object r = end.invoke(view);
            if (r instanceof View) kgIcons = (View) r;
        } catch (Throwable ignored) {
        }
        if (kgIcons == null) kgIcons = find(view, res, "statusIcons");
        kgBattery = find(view, res, "battery");
        kgCarrier = null;
        try {
            java.lang.reflect.Field f = null;
            Class<?> c = view.getClass();
            while (c != null && f == null) {
                try { f = c.getDeclaredField("mUeLogoCarrierContainer"); }
                catch (Throwable ignored) { c = c.getSuperclass(); }
            }
            if (f != null) {
                f.setAccessible(true);
                Object o = f.get(view);
                if (o instanceof View) kgCarrier = (View) o;
            }
        } catch (Throwable ignored) {
        }
        kgBar = new IosBarView(view.getContext());
        kgBar.setTag("iosbar_keyguard");
        kgBar.setRightOnly(true);
        kgBar.setKeyguard(true);
        kgBar.setTintSource(b -> {
            try {
                if (kgBattery != null) {
                    Integer tint = readInt(kgBattery, "mIconTint");
                    Float dark = readFloat(kgBattery, "mDarkIntensity");
                    if (tint != null && tint != 0) {
                        b.setTint(tint, dark != null ? dark : 0f);
                        return;
                    }
                }
                View bv = battery;
                if (bv != null) {
                    Integer tint = readInt(bv, "mIconTint");
                    Float dark = readFloat(bv, "mDarkIntensity");
                    if (tint != null && tint != 0) b.setTint(tint, dark != null ? dark : 0f);
                }
            } catch (Throwable ignored) {
            }
        });
        if (kgCarrier != null) {
            kgCarrier.getViewTreeObserver().addOnPreDrawListener(() -> {
                IosBarView b = kgBar;
                if (b != null && enabled) styleKeyguardCarrier(b);
                return true;
            });
        }
        frame.addView(kgBar, 0);
        ViewGroup.LayoutParams lp = kgBar.getLayoutParams();
        if (lp == null) {
            lp = new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT);
            kgBar.setLayoutParams(lp);
        } else {
            lp.width = ViewGroup.LayoutParams.MATCH_PARENT;
            lp.height = ViewGroup.LayoutParams.MATCH_PARENT;
            kgBar.setLayoutParams(lp);
        }
        main.removeCallbacks(kgMaintain);
        main.post(kgMaintain);
        Log.i(TAG, "keyguard bar attached, icons=" + (kgIcons != null)
                + " battery=" + (kgBattery != null));
    }

    private static View findCarrier(View root) {
        if (root == null) return null;
        if (root.getClass().getName().toLowerCase().contains("carriertext")) return root;
        if (root instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) root;
            for (int i = 0; i < g.getChildCount(); i++) {
                View r = findCarrier(g.getChildAt(i));
                if (r != null) return r;
            }
        }
        return null;
    }

    private final Runnable kgMaintain = new Runnable() {
        @Override public void run() {
            IosBarView b = kgBar;
            if (b != null) {
                b.setVisibility(enabled ? View.VISIBLE : View.GONE);
                if (enabled) {
                    hide(kgIcons);
                    if (kgBattery != null) {
                        kgBattery.setVisibility(View.INVISIBLE);
                        kgBattery.setAlpha(0f);
                    }
                    try {
                        if (kgBattery != null) {
                            Integer tint = readInt(kgBattery, "mIconTint");
                            Float dark = readFloat(kgBattery, "mDarkIntensity");
                            if (tint != null && tint != 0) {
                                b.setTint(tint, dark != null ? dark : 0f);
                            }
                        }
                        if (kgBattery != null && kgBattery.getHeight() > 0) {
                            int[] rb = new int[2], rv = new int[2];
                            b.getLocationOnScreen(rb);
                            kgBattery.getLocationOnScreen(rv);
                            float cy = rv[1] + kgBattery.getHeight() / 2f - rb[1];
                            b.setContentCenterY(cy);
                        }
                        styleKeyguardCarrier(b);
                    } catch (Throwable ignored) {
                    }
                } else {
                    show(kgIcons);
                    if (kgBattery != null) {
                        kgBattery.setAlpha(1f);
                        kgBattery.setVisibility(View.VISIBLE);
                    }
                    if (kgCarrier != null) kgCarrier.setVisibility(View.VISIBLE);
                }
            }
            main.postDelayed(this, 1000);
        }
    };

    private void styleKeyguardCarrier(IosBarView b) {
        View v = kgCarrier;
        if (v == null || b == null) return;
        try {
            android.graphics.Typeface tf = Fonts.semibold(v.getContext());
            float targetSize = 13f * b.getTextU();
            styleCarrierText(v, tf, targetSize, b.getForegroundColor());
            View anchor = findFirstCarrierText(v);
            if (anchor == null) anchor = v;
            int[] rc = new int[2], rb = new int[2];
            anchor.getLocationOnScreen(rc);
            b.getLocationOnScreen(rb);
            float baseX = rc[0] - v.getTranslationX();
            float targetX = rb[0] + b.getLeftTextX();
            float tx = targetX - baseX;
            if (Math.abs(v.getTranslationX() - tx) > 0.5f) v.setTranslationX(tx);
            float baseCy = rc[1] + anchor.getHeight() / 2f - v.getTranslationY();
            float targetCy = rb[1] + b.getContentCenterY();
            float ty = targetCy - baseCy;
            if (Math.abs(v.getTranslationY() - ty) > 0.5f) v.setTranslationY(ty);
        } catch (Throwable ignored) {
        }
    }

    private static void styleCarrierText(View v, android.graphics.Typeface tf,
                                         float size, int color) {
        if (v instanceof android.widget.TextView) {
            android.widget.TextView ct = (android.widget.TextView) v;
            if (ct.getVisibility() != View.VISIBLE) return;
            if (ct.getTypeface() != tf) ct.setTypeface(tf);
            if (Math.abs(ct.getTextSize() - size) > 0.5f) {
                ct.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, size);
            }
            if (ct.getLetterSpacing() != 0.01f) ct.setLetterSpacing(0.01f);
            if (ct.getCurrentTextColor() != color) ct.setTextColor(color);
            ct.setShadowLayer(1.6f * size / 13f, 0f, 0.5f * size / 13f, 0x80000000);
        }
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                styleCarrierText(g.getChildAt(i), tf, size, color);
            }
        }
    }

    private static View findFirstCarrierText(View v) {
        if (v instanceof android.widget.TextView && v.getVisibility() == View.VISIBLE
                && ((android.widget.TextView) v).getText().length() > 0) {
            return v;
        }
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                View r = findFirstCarrierText(g.getChildAt(i));
                if (r != null) return r;
            }
        }
        return null;
    }

    private void hookIslandCallbacks(ClassLoader cl) {
        try {
            Class<?> c = cl.loadClass(
                    "com.vivo.systemuiplugin.systemui.islands.IslandServiceProxy$mListener$1");
            hookIslandMethods(c);
            Log.i(TAG, "island listener class loaded");
        } catch (Throwable t) {
            Log.w(TAG, "island listener direct load failed", t);
        }
        try {
            for (String mn : new String[]{"findClass"}) {
                Method fc = ClassLoader.class.getDeclaredMethod(mn, String.class);
                module.hook(fc).setExceptionMode(ExceptionMode.PROTECTIVE).intercept(chain -> {
                    Object r = chain.proceed();
                    if (r instanceof Class) {
                        String n = ((Class<?>) r).getName();
                        if (n.contains("VivoQSHeader")) hookNcHeader((Class<?>) r);
                    }
                    return r;
                });
            }
            Method lc = ClassLoader.class.getDeclaredMethod("loadClass", String.class, boolean.class);
            module.hook(lc).setExceptionMode(ExceptionMode.PROTECTIVE).intercept(chain -> {
                Object r = chain.proceed();
                String n = String.valueOf(chain.getArg(0));
                if (r instanceof Class && (n.contains("IslandServiceProxy")
                        || n.contains("StatusBarIslandImpl"))) {
                    hookIslandMethods((Class<?>) r);
                }
                if (r instanceof Class && n.contains("VivoQSHeader")) {
                    hookNcHeader((Class<?>) r);
                }
                return r;
            });
        } catch (Throwable t) {
            Log.w(TAG, "classloader hook failed", t);
        }
    }

    /**
     * The notification-centre header is a vivo plugin view; its own clock sits
     * exactly where the status-bar clock used to be, so during a pull it
     * "flashes in" there before sliding to the header position. Hide that child
     * as soon as it is inflated.
     */
    private static volatile int classCount;
    private volatile boolean transitionHooked;

    private void hookNcHeader(Class<?> c) {
        if (c == null) return;
        classCount++;
        try {
            Method fin = c.getDeclaredMethod("onFinishInflate");
            module.hook(fin).setExceptionMode(ExceptionMode.PROTECTIVE).intercept(chain -> {
                Object r = chain.proceed();
                try {
                    View header = (View) chain.getThisObject();
                    int id = header.getResources()
                            .getIdentifier("clock", "id", "com.vivo.systemuiplugin");
                    if (id != 0) {
                        View v = header.findViewById(id);
                        if (v != null) {
                            ncClock = v;
                            synchronized (NC_CLOCKS) {
                                if (!NC_CLOCKS.contains(v)) NC_CLOCKS.add(v);
                            }
                            v.setVisibility(View.VISIBLE);
                            v.setAlpha(1f);
                            header.getViewTreeObserver().addOnPreDrawListener(() -> {
                                syncNcClock();
                                return true;
                            });
                            Log.i(TAG, "nc header clock hooked: "
                                    + v.getClass().getSimpleName());
                        }
                    }
                } catch (Throwable t) {
                    Log.w(TAG, "nc header clock lookup failed", t);
                }
                return r;
            });
        } catch (Throwable t) {
            Log.w(TAG, "nc header hook failed", t);
        }
    }

    private void hookIslandMethods(Class<?> c) {
        try {
            for (Method m : c.getDeclaredMethods()) {
                if (m.getName().equals("notifyIslandTouchableRegion")) {
                    module.hook(m).setExceptionMode(ExceptionMode.PROTECTIVE).intercept(chain -> {
                        try {
                            int l = (Integer) chain.getArg(0);
                            int t = (Integer) chain.getArg(1);
                            int r = (Integer) chain.getArg(2);
                            int b = (Integer) chain.getArg(3);
                            IosBarView.setIslandScreenBounds(l, t, r, b);
                        } catch (Throwable ignored) {
                        }
                        return chain.proceed();
                    });
                } else if (m.getName().equals("onIslandWidthChangedListener")) {
                    module.hook(m).setExceptionMode(ExceptionMode.PROTECTIVE).intercept(chain -> {
                        try {
                            float w = (Float) chain.getArg(0);
                            float tx = (Float) chain.getArg(1);
                            int sw = bar != null ? bar.getWidth() : 1080;
                            int cx = sw / 2;
                            int l = (int) (cx + tx - w / 2f);
                            int r = (int) (cx + tx + w / 2f);
                            IosBarView.setIslandScreenBounds(l, 0, r, 4000);
                        } catch (Throwable ignored) {
                        }
                        return chain.proceed();
                    });
                }
            }
        } catch (Throwable ignored) {
        }
    }

    private void hookCapsuleClass(ClassLoader cl) {
        String[] names = {
                "com.vivo.systemuiplugin.superx.statusbar.CapsuleFrameLayout",
                "com.vivo.systemuiplugin.superx.statusbar.SuperXCapsuleViewController"
        };
        for (String n : names) {
            try {
                Class<?> c = cl.loadClass(n);
                for (Method m : c.getDeclaredMethods()) {
                    if (m.getName().equals("onAttachedToWindow")
                            || m.getName().equals("initSuperXNotificationAreaController")) {
                        module.hook(m).setExceptionMode(ExceptionMode.PROTECTIVE).intercept(chain -> {
                            Object r = chain.proceed();
                            Object self = chain.getThisObject();
                            if (self instanceof View) {
                                islandView = (View) self;
                                IosBarView b = bar;
                                if (b != null) b.setIslandView(islandView);
                            }
                            if (r instanceof View) {
                                islandView = (View) r;
                                IosBarView b = bar;
                                if (b != null) b.setIslandView(islandView);
                            }
                            return r;
                        });
                        Log.i(TAG, "capsule hook: " + n + "#" + m.getName());
                    }
                }
            } catch (Throwable ignored) {
            }
        }
    }

    private void hookAddView(ClassLoader cl) {
        try {
            Class<?> vg = cl.loadClass("android.view.ViewGroup");
            for (Method m : vg.getDeclaredMethods()) {
                if (!"addView".equals(m.getName())) continue;
                Class<?>[] ps = m.getParameterTypes();
                if (ps.length < 1 || !ps[0].equals(View.class)) continue;
                module.hook(m).setExceptionMode(ExceptionMode.PROTECTIVE).intercept(chain -> {
                    Object a = chain.getArg(0);
                    if (a instanceof View) {
                        String cn = a.getClass().getName().toLowerCase();
                        if (cn.contains("capsule") || cn.contains("island")) {
                            islandView = (View) a;
                            IosBarView b = bar;
                            if (b != null) b.setIslandView(islandView);
                            Log.i(TAG, "island view: " + cn);
                        }
                    }
                    return chain.proceed();
                });
            }
        } catch (Throwable t) {
            Log.w(TAG, "addView hook failed", t);
        }
    }

    private void hookDark(ClassLoader cl, String className) {
        try {
            Class<?> c = cl.loadClass(className);
            Method m = c.getDeclaredMethod("onDarkChanged",
                    ArrayList.class, float.class, int.class);
            module.hook(m).setExceptionMode(ExceptionMode.PROTECTIVE).intercept(chain -> {
                Object result = chain.proceed();
                try {
                    updateTint((Integer) chain.getArg(2), (Float) chain.getArg(1));
                } catch (Throwable ignored) {
                }
                return result;
            });
            Log.i(TAG, "dark hook: " + className);
        } catch (Throwable t) {
            Log.i(TAG, "dark hook unavailable: " + className);
        }
    }

    private void updateTint(int color, float dark) {
        IosBarView b = bar;
        if (b != null && color != 0) b.setTint(color, dark);
    }

    /** Align with the native status bar: clock x and battery center y. */
    private void syncLayout() {
        IosBarView b = bar;
        if (b == null) return;
        try {
            int[] rb = new int[2];
            b.getLocationOnScreen(rb);
            // Keep the iOS time at the far left; shift the native notification
            // icons to the right of the time (and location arrow) instead.
            View target = notifIcons != null ? notifIcons : notifArea;
            if (target != null) {
                int[] rt = new int[2];
                target.getLocationOnScreen(rt);
                float base = rt[0] - rb[0] - target.getTranslationX();
                float desired = b.getLeftClusterRight();
                if (desired > 0 && desired < b.getWidth() * 0.5f) {
                    target.setTranslationX(desired - base);
                }
            }
            View ref = battery;
            if (ref != null && ref.getHeight() > 0) {
                int[] rr = new int[2];
                ref.getLocationOnScreen(rr);
                float cy = rr[1] + ref.getHeight() / 2f - rb[1];
                if (cy > b.getHeight() * 0.25f && cy < b.getHeight() * 0.75f) {
                    b.setContentCenterY(cy);
                    // Keep mute/alarm/Bluetooth/location on the same centerline.
                    if (statusIcons != null && statusIcons.getHeight() > 0) {
                        int[] ri = new int[2];
                        statusIcons.getLocationOnScreen(ri);
                        float cc = ri[1] + statusIcons.getHeight() / 2f - rb[1];
                        statusIcons.setTranslationY(statusIcons.getTranslationY() + (cy - cc));
                    }
                }
            }
        } catch (Throwable ignored) {
        }
    }

    /** Fallback for missed callbacks: read the native battery view's current tint. */
    private void syncTintFromBattery() {
        View b = battery;
        if (b == null) return;
        Integer tint = readInt(b, "mIconTint");
        Float dark = readFloat(b, "mDarkIntensity");
        if (tint != null && tint != 0) {
            updateTint(tint, dark != null ? dark : 0f);
        } else if (dark != null) {
            updateTint(dark > 0.5f ? 0xFF000000 : 0xFFFFFFFF, dark);
        }
    }

    private static final java.util.HashMap<String, Field> FIELD_CACHE =
            new java.util.HashMap<>();

    /** Cached field lookup: the appearance poll runs 10×/s on the UI thread. */
    private static Field field(Object target, String name) {
        String key = target.getClass().getName() + "#" + name;
        Field f = FIELD_CACHE.get(key);
        if (f != null) return f;
        Class<?> c = target.getClass();
        while (c != null) {
            try {
                f = c.getDeclaredField(name);
                f.setAccessible(true);
                FIELD_CACHE.put(key, f);
                return f;
            } catch (Throwable ignored) {
                c = c.getSuperclass();
            }
        }
        FIELD_CACHE.put(key, null);
        return null;
    }

    private static Integer readInt(Object target, String name) {
        try {
            Field f = field(target, name);
            return f == null ? null : f.getInt(target);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static Float readFloat(Object target, String name) {
        try {
            Field f = field(target, name);
            return f == null ? null : f.getFloat(target);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private void attach(View view) {
        if (!(view instanceof FrameLayout)) {
            Log.w(TAG, "PhoneStatusBarView is not a FrameLayout: " + view);
            return;
        }
        psbv = view;
        FrameLayout frame = (FrameLayout) view;
        View existing = frame.findViewWithTag("iosbar");
        if (existing instanceof IosBarView) {
            bar = (IosBarView) existing;
            reload();
            syncTintFromBattery();
            return;
        }

        Resources res = view.getResources();
        sysIcons = find(view, res, "system_icons");
        statusIcons = find(view, res, "statusIcons");
        battery = find(view, res, "battery");
        clock = find(view, res, "clock");
        notifArea = find(view, res, "notification_icon_area");
        notifIcons = find(view, res, "notificationIcons");
        carrier = find(view, res, "carrier");
        String[] names = {"status_bar_mute", "status_bar_volume", "status_bar_zen",
                "status_bar_alarm_clock", "status_bar_headset", "status_bar_vivo_headset",
                "status_bar_rotate", "status_bar_location"};
        java.util.ArrayList<String> styled = new java.util.ArrayList<>();
        for (String n : names) {
            int id = res.getIdentifier(n, "string", SYSUI);
            if (id != 0) {
                try { styled.add(res.getString(id)); } catch (Throwable ignored) {}
            }
        }
        styledDescriptions = styled.toArray(new String[0]);

        bar = new IosBarView(view.getContext());
        bar.setTag("iosbar");
        if (islandView != null) bar.setIslandView(islandView);
        if (statusIcons != null) bar.setIslandWidthView(statusIcons);
        bar.setTintSource(b -> syncTintFromBattery());
        bar.setFastTick(this::hideNativeClock);
        bar.setSlowTick(this::hideShadeClocks);
        try {
            IntentFilter iif = new IntentFilter("com.vos.iosbar.ISLAND_RECT");
            view.getContext().registerReceiver(new BroadcastReceiver() {
                @Override public void onReceive(Context context, Intent intent) {
                    IosBarView.setIslandScreenBounds(
                            intent.getIntExtra("l", 0), intent.getIntExtra("t", 0),
                            intent.getIntExtra("r", 0), intent.getIntExtra("b", 0));
                }
            }, iif, Context.RECEIVER_EXPORTED);
        } catch (Throwable ignored) {
        }
        // Index 0 keeps the system's own island / top-center overlays above our bar.
        frame.addView(bar, 0, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        reload();
        syncTintFromBattery();
        bar.post(this::syncLayout);
        main.removeCallbacks(maintain);
        main.post(maintain);
        Log.i(TAG, "attached to status bar, h=" + view.getHeight()
                + " sys=" + (sysIcons != null) + " icons=" + (statusIcons != null)
                + " battery=" + (battery != null) + " clock=" + (clock != null)
                + " notif=" + (notifArea != null || notifIcons != null));
    }

    private static View find(View root, Resources res, String name) {
        int id = res.getIdentifier(name, "id", SYSUI);
        return id == 0 ? null : root.findViewById(id);
    }

    private void reload() {
        enabled = IosPrefs.flag("enabled", true);
        if (bar != null) {
            bar.reload();
            bar.setVisibility(enabled ? View.VISIBLE : View.GONE);
        }
        if (enabled) applyHide();
        else restoreNative();
    }

    private void applyHide() {
        // Hide only the native glyphs we replace; keep the rest of the real
        // status bar (notifications, location, alarm, Bluetooth, headset...).
        // Hide the whole native status-icon container. We draw the iOS
        // replacements ourselves, so this also removes the native 5G badge,
        // headset icon and charging animation that popped up with the island.
        hide(statusIcons);
        hide(sysIcons);
        // Keep the native battery attached and visible (alpha 0) so SystemUI
        // keeps delivering onDarkChanged / mDarkIntensity for automatic themes.
        if (battery != null) {
            battery.setVisibility(View.INVISIBLE);
            battery.setAlpha(0f);
        }
        hideNativeClock();
        hide(carrier);
        hideStrayBattery(psbv, 0);
    }

    /**
     * vivo swaps / re-creates its battery view when Low Power Mode is toggled,
     * so the instance captured at attach time can go stale and a visible
     * native battery reappears (looking like a full solid shell). Sweep the
     * tree every second and hide anything battery-shaped we did not draw.
     */
    /**
     * The shade re-shows the native clock (and vivo may swap the instance), so
     * hide every visible clock we can find right away instead of once a second.
     */
    /**
     * Keep the notification-centre clock, but line it up with OUR status-bar
     * time so the pull-down reads as one continuous label instead of a second
     * time popping up at the native position.
     */
    private void syncNcClock() {
        IosBarView b = bar;
        if (b == null || !enabled) return;
        synchronized (NC_CLOCKS) {
            for (View v : NC_CLOCKS) syncOneClock(v, b);
        }
        syncOneClock(ncClock, b);
    }

    private void syncOneClock(View nc, IosBarView b) {
        if (nc == null) return;
        try {
            if (nc.getVisibility() != View.VISIBLE) nc.setVisibility(View.VISIBLE);
            if (nc.getAlpha() != 1f) nc.setAlpha(1f);
            int[] rc = new int[2], rb = new int[2];
            nc.getLocationOnScreen(rc);
            b.getLocationOnScreen(rb);
            float baseX = rc[0] - nc.getTranslationX();
            float targetX = rb[0] + b.getLeftTextX();
            float tx = targetX - baseX;
            if (Math.abs(nc.getTranslationX() - tx) > 0.5f) nc.setTranslationX(tx);

            // Hand-over: while the shade is barely open the header clock sits on
            // our status-bar time line, then slides to its own place as the
            // panel expands (FucSuperX keeps the pivot on the clock centre for
            // the same reason).
            float baseCy = rc[1] - nc.getTranslationY() + nc.getHeight() / 2f;
            float ourCy = rb[1] + b.getContentCenterY();
            // While the header clock is still above our time line it is pushed
            // onto it; once the panel pulls it past, it is released and travels
            // naturally. No fraction callback needed, so it never lags a frame.
            float ty = Math.max(0f, ourCy - baseCy);
            if (Math.abs(nc.getTranslationY() - ty) > 0.5f) nc.setTranslationY(ty);

            android.graphics.Typeface tf = Fonts.semibold(nc.getContext());
            styleCarrierText(nc, tf, 17f * b.getTextU(), b.getForegroundColor());
        } catch (Throwable ignored) {
        }
    }

    /**
     * The notification-centre header draws its own clock (vivo plugin, id
     * "clock" in com.vivo.systemuiplugin) which lands next to ours. Sweep all
     * window roots for top-band time labels and hide them.
     */
    private void hideShadeClocks() {
        long now = android.os.SystemClock.uptimeMillis();
        if (!enabled) return;
        if (now - lastShadeSweep < 120L) return;
        lastShadeSweep = now;
        try {
            Class<?> wmg = Class.forName("android.view.WindowManagerGlobal");
            Object inst = wmg.getMethod("getInstance").invoke(null);
            Field f = wmg.getDeclaredField("mViews");
            f.setAccessible(true);
            Object obj = f.get(inst);
            if (!(obj instanceof java.util.List)) return;
            for (Object o : (java.util.List<?>) obj) {
                if (o instanceof View) sweepClocks((View) o, 0);
            }
        } catch (Throwable ignored) {
        }
    }

    /** com.vivo.systemuiplugin:id/clock — the notification-centre header clock. */
    private static final int ID_NC_CLOCK = 0x770b019e;

    private void sweepClocks(View v, int depth) {
        if (v == null || depth > 16 || v == bar || v == kgBar) return;
        if (v.getId() == ID_NC_CLOCK) {
            boolean add = false;
            synchronized (NC_CLOCKS) {
                if (!NC_CLOCKS.contains(v)) { NC_CLOCKS.add(v); add = true; }
            }
            if (add) {
                ncClock = v;
                Log.i(TAG, "nc clock found by id: " + v.getClass().getSimpleName());
            }
            syncOneClock(v, bar);
            if (v instanceof ViewGroup) {
                ViewGroup g0 = (ViewGroup) v;
                for (int i = 0; i < g0.getChildCount(); i++) sweepClocks(g0.getChildAt(i), depth + 1);
            }
            return;
        }
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) sweepClocks(g.getChildAt(i), depth + 1);
            return;
        }
        if (!(v instanceof android.widget.TextView)) return;
        if (v.getVisibility() != View.VISIBLE || !v.isShown()) return;
        CharSequence cs = ((android.widget.TextView) v).getText();
        if (cs == null) return;
        String t = cs.toString().trim();
        if (!TIME_PATTERN.matcher(t).matches()) return;
        if (!nearTop(v)) return;
        v.setVisibility(View.INVISIBLE);
        v.setAlpha(0f);
    }

    private static final java.util.regex.Pattern TIME_PATTERN =
            java.util.regex.Pattern.compile("^\\d{1,2}:\\d{2}(\\s*[APap][Mm])?$");

    /** Only the status-bar band, so notification timestamps stay untouched. */
    private static boolean nearTop(View v) {
        int[] loc = new int[2];
        v.getLocationOnScreen(loc);
        int h = v.getResources().getDisplayMetrics().heightPixels;
        return loc[1] >= 0 && loc[1] < h * 0.075f && v.getHeight() <= h * 0.05f;
    }

    private void hideNativeClock() {
        syncNcClock();
        View c = clock;
        if (c != null) {
            if (c.getVisibility() != View.INVISIBLE) c.setVisibility(View.INVISIBLE);
            if (c.getAlpha() != 0f) c.setAlpha(0f);
        }
        hideClockIn(psbv, 0);
    }

    private void hideClockIn(View v, int depth) {
        if (v == null || depth > 14 || v == bar || v == kgBar) return;
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) hideClockIn(g.getChildAt(i), depth + 1);
            return;
        }
        if (v.getVisibility() != View.VISIBLE) return;
        String cls = v.getClass().getName().toLowerCase();
        if (!cls.contains("clock")) return;
        // Only touch the time view itself, not containers or the alarm clock.
        if (!(v instanceof android.widget.TextView)) return;
        String id = "";
        try {
            id = v.getResources().getResourceEntryName(v.getId());
        } catch (Throwable ignored) {
        }
        if (!id.isEmpty() && !id.equals("clock")) return;
        v.setVisibility(View.INVISIBLE);
        v.setAlpha(0f);
    }

    private void hideStrayBattery(View v, int depth) {
        if (v == null || depth > 14 || v == bar || v == this.kgBar) return;
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                hideStrayBattery(g.getChildAt(i), depth + 1);
            }
            return;
        }
        String cn = v.getClass().getName().toLowerCase();
        if (!cn.contains("battery")) return;
        if (v.getVisibility() != View.INVISIBLE || v.getAlpha() != 0f) {
            v.setVisibility(View.INVISIBLE);
            v.setAlpha(0f);
        }
        if (battery == null || !battery.isAttachedToWindow()) battery = v;
    }

    private void hideNativeIcons(View v, int[] count) {
        if (v == null) return;
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                hideNativeIcons(g.getChildAt(i), count);
            }
            return;
        }
        if (v == battery || v == bar || v == clock) return;
        String cn = v.getClass().getName().toLowerCase();
        String id = "";
        try {
            if (v.getId() != 0) id = v.getResources().getResourceEntryName(v.getId()).toLowerCase();
        } catch (Throwable ignored) {
        }
        boolean nativeIcon = cn.contains("statusbarmobile") || cn.contains("statusbarwifi")
                || cn.contains("mobilesignal") || cn.contains("wifisignal")
                || id.equals("mobile") || id.equals("wifi")
                || id.equals("mobile_signal") || id.equals("wifi_signal")
                || id.contains("airplane") || cn.contains("airplane")
                || id.contains("mute") || id.contains("volume") || id.contains("zen")
                || id.contains("alarm") || id.contains("headset") || id.contains("rotate")
                || id.contains("location");
        if (nativeIcon) {
            hide(v);
            count[0]++;
        }
    }

    private void restoreNative() {
        showAll(statusIcons);
        if (statusIcons == null) show(sysIcons);
        if (battery != null) {
            battery.setAlpha(1f);
            show(battery);
        }
        if (clock != null) {
            clock.setVisibility(View.VISIBLE);
            clock.setAlpha(1f);
        }
        show(notifArea);
        show(notifIcons);
        show(carrier);
    }

    private static void showAll(View v) {
        if (v == null) return;
        show(v);
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) showAll(g.getChildAt(i));
        }
    }

    private static void hide(View v) {
        if (v != null && v.getVisibility() == View.VISIBLE) v.setVisibility(View.INVISIBLE);
    }

    private static void show(View v) {
        if (v == null) return;
        if (v.getVisibility() == View.INVISIBLE) v.setVisibility(View.VISIBLE);
        if (v.getAlpha() == 0f) v.setAlpha(1f);
    }
}
