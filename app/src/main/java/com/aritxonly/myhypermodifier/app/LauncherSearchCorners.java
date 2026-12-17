package com.aritxonly.myhypermodifier;

import android.content.res.Resources;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.util.Log;
import android.view.View;
import android.view.ViewGroup;
import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.WeakHashMap;
import io.github.libxposed.api.XposedModule;

/** The workspace search indicator has independent software, material and edge-light geometry. */
final class LauncherSearchCorners {
    private static final String OWNER = "com.bbk.launcher2.ui.indicator.IndicatorSearchView";
    private final XposedModule module;
    private final ClassLoader loader;
    private final DesktopIconMasks masks;
    private final WeakHashMap<View, Boolean> owners = new WeakHashMap<>();
    private final WeakHashMap<View, Original> originals = new WeakHashMap<>();
    private int heightResource;
    private float radius = -1f;
    private Field background, contentRadius, contentPath, supportBlur;
    private Method rebuild, setVendorRadius;
    private Field clipEnabled;
    private Method touchEffect, touchConfig, touchRadius;

    LauncherSearchCorners(XposedModule module, ClassLoader loader, DesktopIconMasks masks) {
        this.module = module;
        this.loader = loader;
        this.masks = masks;
    }

    void install() {
        try {
            Class<?> owner = loader.loadClass(OWNER);
            Class<?> bg = loader.loadClass(OWNER + "$IndicatorSearchBg");
            background = owner.getField("a");
            contentRadius = field(bg, "mContentRadius");
            contentPath = field(bg, "mContentPath");
            supportBlur = field(bg, "isSupportBlur");
            clipEnabled = loader.loadClass("com.bbk.launcher2.ui.indicator.SliderIndicator")
                    .getField("v2");
            rebuild = owner.getDeclaredMethod("c");
            setVendorRadius = loader.loadClass("com.bbk.launcher2.launcherCommon.util.w1")
                    .getMethod("j", float.class);
            module.hook(rebuild).intercept(chain -> {
                View host = (View) chain.getThisObject();
                if (radius < 0f && originals.isEmpty() && owners.containsKey(host)) return chain.proceed();
                View view = (View) background.get(host);
                if (view == null) return chain.proceed();
                if (!owners.containsKey(host)) owners.put(host, Boolean.TRUE);
                if (radius < 0f && !originals.containsKey(view)) return chain.proceed();
                float px = radius >= 0f ? localRadius(view) : -1f;
                setGeometry(host, view, px);
                Object result = chain.proceed();
                if (radius >= 0f) {
                    // c() obtains a new wallpaper-tinted drawable on each non-material rebuild.
                    Drawable fill = view.getBackground();
                    Original saved = originals.get(view);
                    boolean stockClips = saved != null && saved.clip != null && !supportBlur.getBoolean(view);
                    float fillRadius = stockClips ? 0f : px;
                    if (fill instanceof GradientDrawable gradient) {
                        ((GradientDrawable) gradient.mutate()).setCornerRadius(fillRadius);
                    } else if (setVendorRadius.getDeclaringClass().isInstance(fill)) {
                        setVendorRadius.invoke(fill, fillRadius);
                    }
                }
                view.invalidate();
                return result;
            });
            Method material = loader.loadClass(masks.symbols.name("d9.c", "c9.d")).getDeclaredMethod("G", View.class, float.class);
            module.hook(material).intercept(chain -> {
                if (radius < 0f || !bg.isInstance(chain.getArg(0))) return chain.proceed();
                View view = (View) chain.getArg(0);
                return chain.proceed(new Object[]{view, localRadius(view)});
            });
            touchEffect = bg.getMethod("getTouchLightEffect");
            touchConfig = touchEffect.getReturnType().getMethod("p");
            touchRadius = touchConfig.getReturnType().getMethod("I", float.class);
            module.hook(bg.getDeclaredMethod("initTouchLightEffect")).intercept(chain -> {
                Object result = chain.proceed();
                View view = (View) chain.getThisObject();
                if (radius >= 0f) updateTouch(view, localRadius(view));
                return result;
            });
        } catch (ReflectiveOperationException | LinkageError e) {
            HookReport.warn("Workspace search geometry unavailable", e);
        }
    }

    private static Field field(Class<?> type, String name) throws NoSuchFieldException {
        Field field = type.getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }

    private final View.OnLayoutChangeListener layout = (view,l,t,r,b,ol,ot,or_,ob) -> {
        if (radius < 0f || (b - t == ob - ot && r - l == or_ - ol)) return;
        Original saved = originals.get(view);
        if (saved == null) return;
        float px = localRadius(view);
        if (px != saved.applied) {
            View host = saved.host.get();
            if (host != null) refresh(host, view);
        } else if (saved.clip != null && b - t != ob - ot) {
            saved.clip.prepare(b - t);
        }
    };

    private float stockHeight(Resources res) {
        if (heightResource == 0) {
            heightResource = res.getIdentifier("anim_indicator_height", "dimen", "com.bbk.launcher2");
        }
        return heightResource == 0 ? 28f * res.getDisplayMetrics().density : res.getDimension(heightResource);
    }

    float localRadius(View view) {
        int width = view.getWidth(), height = view.getHeight();
        if (width <= 0 || height <= 0) {
            ViewGroup.LayoutParams params = view.getLayoutParams();
            if (params != null) {
                if (width <= 0) width = params.width;
                if (height <= 0) height = params.height;
            }
            if (height <= 0) height = (int) stockHeight(view.getResources());
            if (width <= 0) width = height;
        }
        return DesktopRadiusSettings.fitRadius(radius, width, height);
    }

    private void updateTouch(View bg, float px) throws ReflectiveOperationException {
        if (touchRadius == null) return;
        Object effect = touchEffect.invoke(bg);
        if (effect != null) {
            Object config = touchConfig.invoke(effect);
            if (config != null) touchRadius.invoke(config, px);
        }
    }

    void update(float radiusPx) {
        if (radius == radiusPx) return;
        radius = radiusPx;
        for (View host : owners.keySet()) {
            try {
                View bg = (View) background.get(host);
                if (bg == null) continue;
                Original saved = originals.get(bg);
                if (radiusPx >= 0f && saved != null && localRadius(bg) == saved.applied) continue;
                refresh(host, bg);
            } catch (IllegalAccessException e) {
                HookReport.warn("Reading workspace search background", e);
            }
        }
    }

    private void refresh(View host, View bg) {
        try {
            rebuild.invoke(host);
            updateTouch(bg, radius < 0f ? stockHeight(bg.getResources()) / 2f : localRadius(bg));
        } catch (ReflectiveOperationException e) {
            HookReport.warn("Refreshing workspace search corners", e);
        }
    }

    private static final class Original {
        final WeakReference<View> host;
        Original(View host) { this.host = new WeakReference<>(host); }
        float radius, applied;
        Path path;
        SearchClip clip;
    }

    private void setGeometry(View host, View view, float px) throws ReflectiveOperationException {
        Original saved = originals.get(view);
        if (radius < 0f && saved == null) return;
        float current = contentRadius.getFloat(view);
        Path path = (Path) contentPath.get(view);
        if (radius < 0f) {
            if (current == saved.applied) contentRadius.setFloat(view, saved.radius);
            if (saved.clip != null && path == saved.clip) contentPath.set(view, saved.path);
            view.removeOnLayoutChangeListener(layout);
            originals.remove(view);
            return;
        }
        if (saved == null) {
            saved = new Original(host);
            view.addOnLayoutChangeListener(layout);
            saved.radius = current;
            originals.put(view, saved);
            if (clipEnabled.getBoolean(null) && path != null && path.getClass() == Path.class) {
                saved.path = path;
                saved.clip = new SearchClip(masks::unifiedPath);
                contentPath.set(view, saved.clip);
            }
        } else {
            if (current != saved.applied) saved.radius = current;
            if (path != saved.clip) saved.clip = null;
        }
        if (saved.clip != null) {
            saved.clip.setRadius(px);
            saved.clip.prepare(view.getHeight());
        }
        saved.applied = px;
        contentRadius.setFloat(view, px);
    }

    interface Curves { Path get(float l, float t, float r, float b); }

    /** SearchBg resets then fills this private Path from its current animated content rect.
     * Split the stock square once. Width-only animations translate the two caps without
     * resampling the 360-point launcher curve or allocating paths on each frame. */
    static final class SearchClip extends Path {
        private final Curves curves;
        private final Path left = new Path(), right = new Path(), box = new Path(), result = new Path();
        private final RectF bounds = new RectF();
        private float size = -1f, radius = -1f;
        private boolean hasCaps;
        SearchClip(Curves curves) { this.curves = curves; }

        void setRadius(float value) {
            if (radius == value) return;
            radius = value;
            size = -1f;
            bounds.setEmpty();
        }

        void prepare(float height) {
            if (height <= 0f || size == height) return;
            size = height;
            Path square = curves.get(0f, 0f, height, height);
            hasCaps = square != null && half(left, square, 0f, height / 2f)
                    && half(right, square, height / 2f, height);
            bounds.setEmpty();
        }

        @Override public void addRoundRect(RectF rect, float rx, float ry, Direction dir) {
            float height = rect.height();
            if (!hasCaps || size != height || rect.width() < height) {
                float limit = Math.max(0f, Math.min(rect.width(), height) * .5f);
                super.addRoundRect(rect, Math.min(rx, limit), Math.min(ry, limit), dir);
                return;
            }
            if (!bounds.equals(rect)) {
                bounds.set(rect);
                result.rewind();
                result.addPath(left, rect.left, rect.top);
                result.addPath(right, rect.right - height, rect.top);
                if (rect.width() > height) {
                    result.addRect(rect.left + height / 2f, rect.top,
                            rect.right - height / 2f, rect.bottom, Direction.CW);
                }
            }
            set(result);
        }

        private boolean half(Path out, Path square, float start, float end) {
            box.rewind();
            box.addRect(start, 0f, end, size, Direction.CW);
            return out.op(square, box, Op.INTERSECT);
        }
    }
}
