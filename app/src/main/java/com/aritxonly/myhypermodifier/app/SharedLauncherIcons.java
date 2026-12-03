package com.aritxonly.myhypermodifier;

import android.app.Application;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import android.os.ResultReceiver;
import android.service.notification.StatusBarNotification;
import android.util.Log;
import android.util.LruCache;
import android.os.UserHandle;
import java.lang.ref.WeakReference;
import java.util.HashSet;
import android.view.View;
import android.widget.ImageView;
import io.github.libxposed.api.XposedModule;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.WeakHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import android.os.SystemClock;

/** Binds the launcher's 1x1 artwork to app-identity views in Quickstep and SystemUI. */
final class SharedLauncherIcons {
    private static final String LAUNCHER = "com.bbk.launcher2";
    private static final String ACTION = "com.aritxonly.originmodifier.READ_DESKTOP_ICON";
    private static final String TAG = "OriginModifier";
    private final Handler main = new Handler(Looper.getMainLooper());
    private final WeakHashMap<View, Binding> views = new WeakHashMap<>();
    private final HashMap<Key, ResultReceiver> pending = new HashMap<>();
    private final XposedModule module;
    private final ClassLoader loader;
    private Application app;
    private Method cacheInstance, cachedIcon;
    private ExecutorService worker;
    private static ExecutorService iconWorker() {
        return new ThreadPoolExecutor(0, 1, 15, TimeUnit.SECONDS, new LinkedBlockingQueue<>());
    }
    private record Loaded(Bitmap bitmap, long at) {}
    private final LruCache<Key, Loaded> recent = new LruCache<>(2 * 1024 * 1024) {
        @Override protected int sizeOf(Key k, Loaded entry) { return Math.max(1, entry.bitmap.getAllocationByteCount()); }
    };
    private volatile Style style = Style.OFF;

    record Style(float dp, int percent) {
        static final Style OFF = new Style(-1f, -1);
        static Style from(DesktopRadiusSettings config) {
            return config.unifiedDp() < 0f && config.iconPercent() < 0 ? OFF
                    : new Style(config.unifiedDp(), config.iconPercent());
        }
    }
    // Preview bitmaps stay owned by the launcher. Never keep their views or contexts here.
    private final LruCache<ComponentName, WeakReference<Bitmap>> visible = new LruCache<>(256);
    private final LruCache<String, Boolean> requestedPackages = new LruCache<>(192);
    private final HashSet<String> changed = new HashSet<>();
    private static final String CHANGED = ACTION + ".CHANGED";
    private final Runnable flush = () -> {
        String[] packages = changed.toArray(new String[0]);
        changed.clear();
        refreshPackages(packages);
        worker.execute(() -> app.sendBroadcast(new Intent(CHANGED).setPackage("com.android.systemui").putExtra("packages", packages),
                "android.permission.STATUS_BAR_SERVICE"));
    };
    private void refreshPackages(String[] packages) {
        if (style == Style.OFF || packages == null) return;
        for (String pkg : packages) {
            views.forEach((v, b) -> {
                if (b.key.pkg.equals(pkg)) {
                    // Replace an in-flight read made before the final desktop bitmap was bound.
                    pending.remove(b.key);
                    recent.remove(b.key);
                }
            });
            views.forEach((v, b) -> { if (b.key.pkg.equals(pkg)) request(b.key); });
        }
    }
    record Key(String pkg, ComponentName component) {}
    private interface Slot {
        Drawable get(View v) throws ReflectiveOperationException;
        void set(View v, Drawable d) throws ReflectiveOperationException;
    }
    private record Binding(Key key, Slot slot) {}
    private static final Slot IMAGE = new Slot() {
        public Drawable get(View v) { return ((ImageView) v).getDrawable(); }
        public void set(View v, Drawable d) { ((ImageView) v).setImageDrawable(d); }
    };
    static class Artwork extends BitmapDrawable {
        final Drawable original;
        Artwork(View v, Bitmap bitmap, Drawable previous) {
            super(v.getResources(), bitmap);
            original = previous instanceof Artwork art ? art.original : previous;
            setFilterBitmap(true);
        }
        @Override public int getIntrinsicWidth() { return original.getIntrinsicWidth(); }
        @Override public int getIntrinsicHeight() { return original.getIntrinsicHeight(); }
        // CachingIconView can carry the monochrome notification glyph's tint.
        @Override public void setTintList(ColorStateList tint) {}
        @Override public void setColorFilter(ColorFilter filter) {}
    }

    static final class TaskArtwork extends Artwork {
        private static final float SCALE = 0.875f;
        private final RectF content = new RectF();

        TaskArtwork(View view, Bitmap bitmap, Drawable previous) {
            super(view, bitmap, previous);
        }

        // Quickstep assigns the whole IconView to the drawable, including its visual padding.
        @Override protected void onBoundsChange(Rect bounds) {
            super.onBoundsChange(bounds);
            Bitmap bitmap = getBitmap();
            float scale = SCALE * Math.min((float) bounds.width() / bitmap.getWidth(),
                    (float) bounds.height() / bitmap.getHeight());
            float halfWidth = bitmap.getWidth() * scale * 0.5f;
            float halfHeight = bitmap.getHeight() * scale * 0.5f;
            float cx = bounds.exactCenterX(), cy = bounds.exactCenterY();
            content.set(cx - halfWidth, cy - halfHeight, cx + halfWidth, cy + halfHeight);
        }

        @Override public void draw(Canvas canvas) {
            canvas.drawBitmap(getBitmap(), null, content, getPaint());
        }
    }

    SharedLauncherIcons(XposedModule module, ClassLoader loader) {
        this.module = module;
        this.loader = loader;
    }

    void launcher(Application application) {
        app = application;
        try {
            Class<?> cache = loader.loadClass("v3.f");
            cacheInstance = cache.getMethod("X");
            cachedIcon = cache.getMethod("H", ComponentName.class);
            // No thread is started until the first request. Launcher owns this cache and its disk fallback.
            worker = iconWorker();
            app.registerReceiver(new BroadcastReceiver() {
                @Override public void onReceive(Context context, Intent intent) {
                    ResultReceiver reply = intent.getParcelableExtra("reply", ResultReceiver.class);
                    String pkg = intent.getStringExtra("pkg");
                    if (reply == null || pkg == null) return;
                    Key key = new Key(pkg, null);
                    PendingResult lifetime = goAsync();
                    worker.execute(() -> {
                        try { answer(key, reply); } finally { lifetime.finish(); }
                    });
                }
            }, new IntentFilter(ACTION), "android.permission.STATUS_BAR_SERVICE", main, Context.RECEIVER_EXPORTED);
            try { captureBoundArt(); }
            catch (ReflectiveOperationException e) { Log.w(TAG, "Desktop bitmap binding unavailable", e); }
            watchPlugin();
        } catch (ReflectiveOperationException | RuntimeException e) { Log.w(TAG, "Desktop icon sharing unavailable", e); }
    }

    private void captureBoundArt() throws ReflectiveOperationException {
        Class<?> view = loader.loadClass("com.bbk.launcher2.icon.ItemIcon");
        Class<?> item = loader.loadClass("com.bbk.launcher2.launcherCommon.mode.e");
        Class<?> appInfo = loader.loadClass("w3.c");
        Method info = view.getMethod("getInfo"), bound = view.getMethod("getIcon"), user = item.getMethod("M2");
        Method handle = user.getReturnType().getMethod("b"), component = item.getMethod("N2");
        Method spanX = item.getMethod("w9"), spanY = item.getMethod("l9"), container = item.getMethod("a");
        module.hook(view.getMethod("h8", Drawable.class, item)).intercept(chain -> {
            Object result = chain.proceed();
            if (style == Style.OFF || !(bound.invoke(chain.getThisObject()) instanceof BitmapDrawable d)) return result;
            Object model = info.invoke(chain.getThisObject());
            if (!appInfo.isInstance(model)) return result;
            long parent = (long) container.invoke(model);
            if ((parent != -100 && parent != -101) || (int) spanX.invoke(model) != 1 || (int) spanY.invoke(model) != 1) return result;
            Object owner = user.invoke(model);
            if (owner == null || !Process.myUserHandle().equals(handle.invoke(owner))) return result;
            ComponentName c = (ComponentName) component.invoke(model);
            Bitmap bitmap = d.getBitmap();
            if (c == null || bitmap == null || bitmap.isRecycled()) return result;
            WeakReference<Bitmap> previous = visible.get(c);
            if (previous == null || previous.get() != bitmap) {
                visible.put(c, new WeakReference<>(bitmap));
                if (requestedPackages.get(c.getPackageName()) != null && changed.add(c.getPackageName()) && changed.size() == 1)
                    main.postDelayed(flush, 80);
            }
            return result;
        });
    }

    private Bitmap readComponent(Object cache, ComponentName c) throws ReflectiveOperationException {
        WeakReference<Bitmap> ref = visible.get(c);
        Bitmap bitmap = ref == null ? null : ref.get();
        return bitmap != null && !bitmap.isRecycled() ? bitmap : (Bitmap) cachedIcon.invoke(cache, c);
    }

    private void answer(Key key, ResultReceiver reply) {
        Bundle data = new Bundle();
        Style requested = style;
        if (requested != Style.OFF) try {
            Bitmap bitmap = lookup(key);
            if (style.equals(requested) && bitmap != null && !bitmap.isRecycled()) {
                int side = Math.max(bitmap.getWidth(), bitmap.getHeight());
                if (side > 256) bitmap = Bitmap.createScaledBitmap(bitmap,
                        Math.max(1, Math.round(256f * bitmap.getWidth() / side)),
                        Math.max(1, Math.round(256f * bitmap.getHeight() / side)), true);
                data.putParcelable("bitmap", bitmap);
            }
        } catch (ReflectiveOperationException | RuntimeException e) { Log.w(TAG, "Desktop icon lookup", e); }
        reply.send(0, data);
    }

    private Bitmap lookup(Key key) throws ReflectiveOperationException {
        requestedPackages.put(key.pkg, Boolean.TRUE);
        Object cache = cacheInstance.invoke(null);
        if (key.component != null) {
            Bitmap exact = readComponent(cache, key.component);
            if (exact != null) return exact;
        }
        Intent launch = app.getPackageManager().getLaunchIntentForPackage(key.pkg);
        ComponentName activity = launch == null ? null : launch.getComponent();
        return activity == null || activity.equals(key.component) ? null : readComponent(cache, activity);
    }

    private void watchPlugin() throws ReflectiveOperationException {
        Class<?> hub = loader.loadClass("com.android.quickstep.recents.plugin.RecentsPluginHub");
        Class<?> api = loader.loadClass("com.android.systemui.plugins.RecentsPlugin");
        Method loaded = hub.getDeclaredMethod("onPluginLoaded", api, Context.class,
                loader.loadClass("com.android.systemui.plugins.PluginLifecycleManager"));
        module.hook(loaded).intercept(chain -> {
            installTaskView(chain.getArg(0).getClass().getClassLoader());
            return chain.proceed();
        });
        Object plugin = hub.getMethod("getRecentsPlugin").invoke(hub.getMethod("getInstance").invoke(null));
        if (plugin != null) installTaskView(plugin.getClass().getClassLoader());
    }
    private final WeakHashMap<ClassLoader, Boolean> plugins = new WeakHashMap<>();
    private void installTaskView(ClassLoader plugin) {
        if (plugins.put(plugin, Boolean.TRUE) != null) return;
        try {
            Class<?> cls = plugin.loadClass("com.vivo.recents.views.TaskView");
            Class<?> task = plugin.loadClass("com.vivo.recents.shared.model.Task");
            Field key = task.getField("key"), icon = task.getField("icon");
            Class<?> taskKey = key.getType();
            Method component = taskKey.getMethod("getComponent"), getView = cls.getMethod("getIconView");
            Field user = taskKey.getField("userId"), extension = task.getField("ext");
            Method multi = extension.getType().getMethod("isMultiTask");
            int hostUser = (int) UserHandle.class.getMethod("getIdentifier").invoke(Process.myUserHandle());
            Class<?> iconView = getView.getReturnType();
            Method get = iconView.getMethod("getDrawable"), set = iconView.getMethod("setDrawable", Drawable.class);
            Slot slot = new Slot() {
                public Drawable get(View v) throws ReflectiveOperationException { return (Drawable) get.invoke(v); }
                public void set(View v, Drawable d) throws ReflectiveOperationException { set.invoke(v, d); }
            };
            module.hook(cls.getDeclaredMethod("setIcon", task)).intercept(chain -> {
                Object result = chain.proceed();
                View v = (View) getView.invoke(chain.getThisObject());
                if (v == null) return result;
                Object t = chain.getArg(0), k = t == null ? null : key.get(t);
                ComponentName c = k == null ? null : (ComponentName) component.invoke(k);
                // Preserve profile badges and the launcher's restricted-app presentation.
                Object ext = t == null ? null : extension.get(t);
                bind(v, c != null && user.getInt(k) == hostUser && (ext == null || !(boolean) multi.invoke(ext))
                        && icon.get(t) == slot.get(v) ? new Key(c.getPackageName(), c) : null, slot);
                return result;
            });
        } catch (ReflectiveOperationException | LinkageError e) { Log.w(TAG, "Quickstep task icon unavailable", e); }
    }

    void notifications(Application application) {
        app = application;
        worker = iconWorker();
        app.registerReceiver(new BroadcastReceiver() {
            @Override public void onReceive(Context c, Intent i) { if (i.getBooleanExtra("ready", false)) {
                    recent.evictAll();
                    pending.clear();
                    if (style != Style.OFF) views.forEach((v, b) -> request(b.key));
                } else refreshPackages(i.getStringArrayExtra("packages")); }
        }, new IntentFilter(CHANGED), "com.bbk.launcher2.permission.WRITE_SETTINGS", main, Context.RECEIVER_EXPORTED);
        try {
            String root = "com.android.systemui.statusbar.notification.row.";
            Class<?> cls = loader.loadClass(root + "wrapper.NotificationHeaderViewWrapper");
            Class<?> row = loader.loadClass(root + "ExpandableNotificationRow");
            Method sbn = row.getMethod("getStatusBarNotification");
            Field icon = cls.getField("mIcon");
            module.hook(cls.getDeclaredMethod("onContentUpdated", row)).intercept(chain -> {
                Object result = chain.proceed();
                ImageView v = (ImageView) icon.get(chain.getThisObject());
                if (v == null) return result;
                StatusBarNotification n = (StatusBarNotification) sbn.invoke(chain.getArg(0));
                bindNotification(v, n);
                return result;
            });
        } catch (ReflectiveOperationException | LinkageError e) { Log.w(TAG, "Notification header icon unavailable", e); }
    }

    void bindNotification(ImageView v, StatusBarNotification n) {
        bind(v, n != null && n.getUser().equals(Process.myUserHandle()) && n.getNotification().getShortcutId() == null
                ? new Key(n.getPackageName(), null) : null, IMAGE);
    }

    void update(Style next) {
        if (style.equals(next)) return;
        style = next;
        if (cacheInstance != null && worker != null && next != Style.OFF) {
            worker.execute(() -> app.sendBroadcast(new Intent(CHANGED).setPackage("com.android.systemui")
                    .putExtra("ready", true), "android.permission.STATUS_BAR_SERVICE"));
        }
        recent.evictAll();
        visible.evictAll();
        pending.clear(); // Late replies from the previous preset cannot change a view.
        views.forEach((v, binding) -> {
            restore(v, binding.slot);
            if (next != Style.OFF) request(binding.key);
        });
    }

    private void bind(View v, Key key, Slot slot) {
        if (key == null) {
            views.remove(v);
            restore(v, slot);
            return;
        }
        Binding old = views.get(v);
        if (old == null || !old.key.equals(key)) {
            restore(v, slot);
            views.put(v, new Binding(key, slot));
        }
        if (style != Style.OFF) {
            Loaded hit = recent.get(key);
            if (hit != null && SystemClock.uptimeMillis() - hit.at < 2000) {
                apply(v, slot, hit.bitmap);
            } else request(key);
        }
    }

    private void restore(View v, Slot slot) {
        try {
            if (slot.get(v) instanceof Artwork art) slot.set(v, art.original);
        } catch (ReflectiveOperationException e) { Log.w(TAG, "Restore application icon", e); }
    }

    private void apply(View v, Slot slot, Bitmap bitmap) {
        try {
            Drawable stock = slot.get(v);
            if (stock instanceof Artwork current && current.getBitmap() == bitmap) return;
            if (stock != null) slot.set(v, slot == IMAGE ? new Artwork(v, bitmap, stock)
                    : new TaskArtwork(v, bitmap, stock));
        } catch (ReflectiveOperationException e) { Log.w(TAG, "Bind desktop icon", e); }
    }

    private void request(Key key) {
        if (app == null || pending.containsKey(key)) return;
        class Reply extends ResultReceiver implements Runnable {
            Reply() { super(main); }
            @Override public void run() { pending.remove(key, this); }
            @Override protected void onReceiveResult(int code, Bundle data) {
                main.removeCallbacks(this);
                if (!pending.remove(key, this)) return;
                Bitmap bitmap = data == null ? null : data.getParcelable("bitmap", Bitmap.class);
                if (bitmap != null) recent.put(key, new Loaded(bitmap, SystemClock.uptimeMillis()));
                views.forEach((v, b) -> {
                    if (!key.equals(b.key)) return;
                    if (bitmap == null) { restore(v, b.slot); return; }
                    apply(v, b.slot, bitmap);
                });
            }
        }
        Reply reply = new Reply();
        pending.put(key, reply);
        if (cacheInstance != null) worker.execute(() -> answer(key, reply));
        else {
            worker.execute(() -> app.sendBroadcast(new Intent(ACTION).setPackage(LAUNCHER)
                    .putExtra("pkg", key.pkg).putExtra("reply", reply)));
            // A stopped launcher may have no receiver. Allow a later bind to try again.
            main.postDelayed(reply, 3000);
        }
    }
}
