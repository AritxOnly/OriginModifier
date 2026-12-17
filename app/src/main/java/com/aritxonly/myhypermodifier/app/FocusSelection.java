package com.aritxonly.myhypermodifier;

import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.VectorDrawable;
import android.view.View;
import java.util.WeakHashMap;
import io.github.libxposed.api.XposedModule;

/** The selected row uses a white vector pill when blur is unavailable. */
final class FocusSelection {
    private static final class Background {
        Drawable stock;
        GradientDrawable replacement;
    }
    private final WeakHashMap<View, Background> rows = new WeakHashMap<>();
    private final WeakHashMap<Object, float[]> materialRadii = new WeakHashMap<>();
    private java.lang.reflect.Method setCustomRadius;
    private int radius = -1;

    void install(XposedModule module, ClassLoader loader) throws ReflectiveOperationException {
        Class<?> item = loader.loadClass("com.vivo.systemuiplugin.systemui.vivoqscenter.view.VivoFocusDetailItemView");
        var field = item.getDeclaredField("mItemBg");
        field.setAccessible(true);
        module.hook(item.getDeclaredMethod("onFinishInflate")).intercept(chain -> {
            Object result = chain.proceed();
            View view = (View) field.get(chain.getThisObject());
            if (view != null) {
                Background bg = new Background();
                rows.put(view, bg);
                bind(view, bg);
            }
            return result;
        });
        Class<?> backgroundType = field.getType();
        // Blur and glass transitions can reinstall the stock vector after inflation.
        module.hook(View.class.getMethod("setBackgroundResource", int.class)).intercept(chain -> {
            Object result = chain.proceed();
            View view = (View) chain.getThisObject();
            if (backgroundType.isInstance(view)) {
                Background bg = rows.get(view);
                if (bg != null) bind(view, bg);
            }
            return result;
        });
    }

    void installMaterial(XposedModule module, ClassLoader loader) throws ReflectiveOperationException {
        Class<?> helper = loader.loadClass("com.vivo.systemuiplugin.systemui.qs.utils.VivoEffectHelper");
        Class<?> item = loader.loadClass("com.vivo.systemuiplugin.systemui.vivoqscenter.view.VivoFocusDetailItemView");
        var owner = helper.getDeclaredField("mView");
        owner.setAccessible(true);
        setCustomRadius = helper.getDeclaredMethod("setCustomRadius", float.class, float.class);
        module.hook(setCustomRadius).intercept(chain -> {
            View view = (View) owner.get(chain.getThisObject());
            for (View node = view; node != null; node = node.getParent() instanceof View parent ? parent : null) {
                if (!item.isInstance(node)) continue;
                float[] stock = materialRadii.computeIfAbsent(chain.getThisObject(), ignored -> new float[2]);
                stock[0] = (float) chain.getArg(0);
                stock[1] = (float) chain.getArg(1);
                HookReport.hit("专注模式材质圆角");
                if (radius >= 0) {
                    float px = radius * view.getResources().getDisplayMetrics().density;
                    return chain.proceed(new Object[]{px, px});
                }
                break;
            }
            return chain.proceed();
        });
    }

    private void bind(View view, Background bg) {
        Drawable drawable = view.getBackground();
        if (drawable == null || drawable != bg.replacement)
            bg.stock = drawable instanceof VectorDrawable || drawable instanceof GradientDrawable ? drawable : null;
        apply(view, bg);
    }

    void update(int next) {
        if (next == radius) return;
        radius = next;
        rows.forEach(this::apply);
        materialRadii.forEach((helper, stock) -> {
            try { setCustomRadius.invoke(helper, stock[0], stock[1]); }
            catch (ReflectiveOperationException ex) { HookReport.warn("专注模式材质刷新", ex); }
        });
    }

    private void apply(View view, Background bg) {
        Drawable current = view.getBackground();
        if (bg.stock == null || (current != bg.stock && current != bg.replacement)) return;
        if (radius < 0) {
            if (current == bg.replacement) view.setBackground(bg.stock);
            return;
        }
        if (bg.replacement == null) {
            bg.replacement = new GradientDrawable();
            bg.replacement.setColor(Color.WHITE);
        }
        bg.replacement.setCornerRadius(radius * view.getResources().getDisplayMetrics().density);
        if (current != bg.replacement) view.setBackground(bg.replacement);
        HookReport.hit("专注模式选中背景");
    }
}
