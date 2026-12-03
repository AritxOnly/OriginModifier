package com.aritxonly.myhypermodifier;

import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.LayerDrawable;
import android.widget.ImageView;
import android.graphics.Color;
import android.content.res.Resources;
import android.content.pm.PackageManager;
import android.view.View;
import android.util.Log;
import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.util.WeakHashMap;
import io.github.libxposed.api.XposedModule;

/** Replaces the content of the stock icon view. The parent owns position, visibility and external text. */
final class MaterialBattery {
    private AndroidBatteryArtwork artwork;
    private StatusIconConfig.Style style = StatusIconConfig.Style.SYSTEM;
    private Resources moduleResources;
    private boolean triedResources;
    private Field chargeMode, inCharge, textTint;
    private int stockHeightPercent = 100;
    private int stockCornerPercent;
    private StatusIconHosts hosts;
    private Field level, charging, tint, inner, unknown, chargeIcon;
    // Null entries are tracked for Material style changes but do not own stock status bar settings.
    private final WeakHashMap<View, StockIcon> attached = new WeakHashMap<>();

    private static final class StockIcon {
        WeakReference<Drawable> lastBody;
        boolean isOemBody;
        StockBatteryCorners corners;
        ColorBatteryFrame frame;
        float stock, applied;
        boolean ownsScale;

        void applyHeight(View icon, int percent) {
            float current = icon.getScaleY();
            if (!ownsScale || current != applied) stock = current;
            applied = percent == 100 ? stock : stock * (percent / 100f);
            ownsScale = percent != 100;
            if (current != applied) icon.setScaleY(applied);
        }
    }

    static final class ShellFields {
        final Field normal, full;
        final boolean vertical;

        ShellFields(Class<?> type, boolean vertical) throws NoSuchFieldException {
            normal = type.getField("mNormalBatteryIcon");
            full = type.getField("mFullBatteryIcon");
            this.vertical = vertical;
        }
    }

    private static ShellFields shellFields(Class<?> type, String style) {
        if ("Cir".equals(style)) return null;
        try {
            return new ShellFields(type, "Ver".equals(style));
        } catch (NoSuchFieldException e) {
            Log.w("OriginModifier", "Stock battery corners unavailable for " + style, e);
            return null;
        }
    }

    void install(XposedModule module, ClassLoader loader) throws ReflectiveOperationException {
        String prefix = "com.vivo.systemui.battery.Vivo";
        Class<?> base = loader.loadClass(prefix + "BatteryIconBaseView");
        chargeMode = base.getField("mBatteryChargeMode");
        textTint = base.getField("mTextColor");
        inCharge = base.getField("mInCharge");
        chargeIcon = base.getField("mChargeIcon");
        level = base.getField("mBatteryLevel");
        charging = base.getField("mCharging");
        tint = base.getField("mIconTint");
        inner = base.getField("mPercentInner");
        unknown = base.getField("mIsBatteryStateUnknown");
        module.hook(base.getDeclaredMethod("onAttachedToWindow")).intercept(chain -> {
            Object result = chain.proceed();
            View icon = (View) chain.getThisObject();
            if (hosts == null) hosts = new StatusIconHosts(icon.getResources());
            track(icon, icon.getParent() instanceof View meter && hosts.isBattery(meter));
            return result;
        });
        module.hook(base.getDeclaredMethod("onDetachedFromWindow")).intercept(chain -> {
            Object result = chain.proceed();
            untrack((View) chain.getThisObject());
            return result;
        });
        for (var event : new java.lang.reflect.Method[]{
                base.getDeclaredMethod("updateBatteryStatusInner", boolean.class, boolean.class),
                base.getDeclaredMethod("onDarkChanged", java.util.ArrayList.class, float.class, int.class)}) {
            module.hook(event).intercept(chain -> {
                Object result = chain.proceed();
                if (style == StatusIconConfig.Style.COLOR_OS) {
                    View view = (View) chain.getThisObject();
                    prepareColor(view, attached.get(view));
                }
                return result;
            });
        }
        for (String style : new String[]{"Hor", "Ver", "Cir"}) {
            try {
                Class<?> type = loader.loadClass(prefix + style + "BatteryIconView");
                ShellFields shell = shellFields(type, style);
                module.hook(type.getDeclaredMethod("onDraw", Canvas.class)).intercept(chain -> {
                    if (this.style == StatusIconConfig.Style.COLOR_OS) {
                        View view = (View) chain.getThisObject();
                        StockIcon state = attached.get(view);
                        if (state == null || state.frame == null) return chain.proceed();
                        state.frame.drawIn((Canvas) chain.getArg(0), view.getPaddingLeft(), view.getPaddingTop(),
                                view.getWidth() - view.getPaddingRight(), view.getHeight() - view.getPaddingBottom());
                        return null;
                    }
                    if (this.style == StatusIconConfig.Style.SYSTEM) {
                        if (stockCornerPercent == 0 || shell == null) return chain.proceed();
                        Canvas canvas = (Canvas) chain.getArg(0);
                        int save = clipStock(canvas, (ImageView) chain.getThisObject(), shell);
                        if (save == 0) return chain.proceed();
                        try {
                            return chain.proceed();
                        } finally {
                            canvas.restoreToCount(save);
                        }
                    }
                    View view = (View) chain.getThisObject();
                    if (attached.get(view) == null || unknown.getBoolean(view)) return chain.proceed();
                    draw(view, (Canvas) chain.getArg(0));
                    return null;
                });
            } catch (ReflectiveOperationException e) { Log.w("OriginModifier", "Battery style " + style, e); }
        }
    }
    void track(View icon, boolean statusBar) {
        StockIcon state = attached.get(icon);
        if (statusBar) {
            if (state == null) {
                state = new StockIcon();
                attached.put(icon, state);
            }
            state.applyHeight(icon, stockHeightPercent);
            if (style == StatusIconConfig.Style.COLOR_OS) prepareColor(icon, state);
            if (style == StatusIconConfig.Style.ANDROID && artwork == null) artwork = new AndroidBatteryArtwork();
        } else {
            if (state != null) state.applyHeight(icon, 100);
            attached.put(icon, null);
        }
    }

    void untrack(View icon) {
        StockIcon state = attached.remove(icon);
        if (state != null) state.applyHeight(icon, 100);
    }

    void setStockHeightPercent(int percent) {
        int next = Math.max(50, Math.min(150, percent));
        if (stockHeightPercent == next) return;
        stockHeightPercent = next;
        attached.forEach((icon, state) -> {
            if (state != null) state.applyHeight(icon, next);
        });
    }

    void setStockCornerPercent(int percent) {
        int next = Math.max(0, Math.min(100, percent));
        if (stockCornerPercent == next) return;
        stockCornerPercent = next;
        attached.forEach((view, state) -> {
            if (state != null) view.invalidate();
        });
    }

    int clipStock(Canvas canvas, ImageView view, ShellFields shell) throws IllegalAccessException {
        StockIcon state = attached.get(view);
        if (state == null || stockCornerPercent == 0) return 0;
        Drawable body = view.getDrawable();
        if (body instanceof LayerDrawable layers && layers.getNumberOfLayers() == 2) {
            // Vivo installs charging/unknown artwork at index 0 and the battery shell at index 1.
            body = layers.getDrawable(1);
        }
        if (body == null) return 0;
        if (state.lastBody == null || state.lastBody.get() != body) {
            state.isOemBody = body == shell.normal.get(view) || body == shell.full.get(view);
            state.lastBody = new WeakReference<>(body);
        }
        if (!state.isOemBody) return 0;
        if (state.corners == null) state.corners = new StockBatteryCorners();
        return state.corners.clip(canvas, view, body, shell.vertical, stockCornerPercent);
    }

    void setStyle(StatusIconConfig.Style next) {
        if (style == next) return;
        style = next;
        if (next == StatusIconConfig.Style.ANDROID && artwork == null && !attached.isEmpty()) artwork = new AndroidBatteryArtwork();
        attached.forEach((view, state) -> {
            if (next == StatusIconConfig.Style.COLOR_OS) prepareColor(view, state);
            else if (state != null) state.frame = null;
            view.invalidate();
        });
    }

    private void prepareColor(View view, StockIcon state) {
        if (state == null) return;
        if (!triedResources) {
            triedResources = true;
            try {
                moduleResources = view.getContext().getPackageManager().getResourcesForApplication(BuildConfig.APPLICATION_ID);
            } catch (PackageManager.NameNotFoundException ex) { Log.w("OriginModifier", "Battery artwork unavailable", ex); }
        }
        if (moduleResources == null) return;
        try {
            int mode = chargeMode.getInt(view);
            if (unknown.getBoolean(view) || mode == 8 || mode == 3) { // OEM reverse-wireless and bypass-charging glyphs.
                state.frame = null;
                return;
            }
            if (state.frame == null) state.frame = new ColorBatteryFrame(moduleResources);
            int color = textTint.getInt(view); // DarkIconDispatcher resolves this against the battery position.
            if (Color.alpha(color) == 0) color = tint.getInt(view);
            state.frame.update(level.getInt(view), mode, inCharge.getBoolean(view), inner.getBoolean(view),
                    Color.alpha(color) != 0 && Color.luminance(color) < .5f);
        } catch (IllegalAccessException ex) {
            state.frame = null;
        }
    }

    private void draw(View view, Canvas canvas) throws IllegalAccessException {
        int charge = Math.min(100, Math.max(0, level.getInt(view)));
        int ink = tint.getInt(view);
        if (Color.alpha(ink) == 0) ink = Color.WHITE;
        boolean plugged = charging.getBoolean(view);
        float width = view.getWidth() - view.getPaddingLeft() - view.getPaddingRight();
        float height = view.getHeight() - view.getPaddingTop() - view.getPaddingBottom();
        Drawable badge = plugged ? (Drawable) chargeIcon.get(view) : null;
        Drawable stock = ((ImageView) view).getDrawable();
        if (badge != null && stock instanceof LayerDrawable layers && layers.getNumberOfLayers() == 2
                && layers.getDrawable(0) != null && layers.getDrawable(0).getIntrinsicWidth() > 0)
            badge = layers.getDrawable(0);
        artwork.draw(canvas, view.getResources(), view.getPaddingLeft(), view.getPaddingTop(), width, height,
                charge, ink, plugged, inner.getBoolean(view), badge);
    }
}
