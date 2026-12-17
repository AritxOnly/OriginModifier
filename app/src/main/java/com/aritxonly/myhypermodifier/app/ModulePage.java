package com.aritxonly.myhypermodifier;

import android.content.BroadcastReceiver;
import android.content.IntentFilter;
import android.content.pm.ResolveInfo;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.content.res.ColorStateList;
import android.content.res.Resources;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.ContextThemeWrapper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.Future;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * 抽屉里的「LSPosed」页。
 * 卡片用系统 Material 动态色（system_neutral1），并随深色模式切换即时重绘。
 */
public final class ModulePage {

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final ThreadPoolExecutor IO = new ThreadPoolExecutor(0, 1, 15, TimeUnit.SECONDS,
            new LinkedBlockingQueue<>(), runnable -> new Thread(runnable, "OriginModifier-module-scan"));
    private static final ModuleArchives ARCHIVES = new ModuleArchives();
    // Accessed only on IO. Revalidate these package names against the current user on every scan.
    private static Set<String> rootPackages = Set.of();

    static final String SELF_PKG = BuildConfig.APPLICATION_ID;
    private static final String AUTHORITY = SELF_PKG + ".modules";
    private static final Uri URI_MODULES = Uri.parse("content://" + AUTHORITY);
    private static final String CAT_SETTINGS = "de.robv.android.xposed.category.MODULE_SETTINGS";

    static final class Item {
        String pkg;
        String label;
        String desc;
        Drawable icon;
        boolean self;
        boolean visible = true;
    }

    /** ViewPager2 also attaches neighboring pages, before the user has selected them. */
    static final class Tab extends FrameLayout {
        private final SharedLauncherIcons icons;
        private PageScroll page;
        private boolean selectedPage;

        Tab(Context context, SharedLauncherIcons icons) {
            super(context);
            this.icons = icons;
        }

        void setSelectedPage(boolean selected) {
            selectedPage = selected;
            syncPage(isShown() && getWindowVisibility() == VISIBLE);
        }

        @Override protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            syncPage(isShown() && getWindowVisibility() == VISIBLE);
        }

        @Override protected void onWindowVisibilityChanged(int visibility) {
            super.onWindowVisibilityChanged(visibility);
            syncPage(visibility == VISIBLE && isShown());
        }

        @Override public void onVisibilityAggregated(boolean isVisible) {
            super.onVisibilityAggregated(isVisible);
            syncPage(isVisible);
        }

        @Override protected void onDetachedFromWindow() {
            syncPage(false);
            super.onDetachedFromWindow();
        }

        private void syncPage(boolean visible) {
            boolean active = selectedPage && visible && isAttachedToWindow();
            if (active && page == null) {
                page = createPage(getContext(), icons);
                addView(page, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
            }
            if (page != null) page.setPageSelected(active);
            if (active) HookReport.hit(DrawerModules.LIST_POINT);
        }
    }

    /** 能在配置（深色模式）变化时自我重建的滚动容器 */
    static final class PageScroll extends ScrollView {
        final LinearLayout rows;
        final TextView summary, refresh;
        final SharedLauncherIcons icons;
        List<Item> displayed;
        Runnable rebuild;
        private Future<?> pending;
        private int generation;
        private boolean observing, pageSelected = true, visible;
        private boolean fullScan;
        private final Runnable refreshPackages = () -> {
            if (!fullScan) startScan(false);
        };
        private final BroadcastReceiver packagesChanged = new BroadcastReceiver() {
            @Override public void onReceive(Context context, Intent intent) {
                removeCallbacks(refreshPackages);
                postDelayed(refreshPackages, 300);
            }
        };

        PageScroll(Context ctx, LinearLayout rows, TextView summary, TextView refresh, SharedLauncherIcons icons) {
            super(ctx);
            this.rows = rows;
            this.summary = summary;
            this.refresh = refresh;
            this.icons = icons;
        }

        @Override public void onVisibilityAggregated(boolean visible) {
            super.onVisibilityAggregated(visible);
            this.visible = visible;
            syncObserver();
        }

        void setPageSelected(boolean selected) {
            pageSelected = selected;
            visible = isShown() && getWindowVisibility() == VISIBLE;
            syncObserver();
        }

        private void syncObserver() {
            if (visible && pageSelected && isAttachedToWindow()) {
                if (observing) return;
                IntentFilter filter = new IntentFilter();
                filter.addAction(Intent.ACTION_PACKAGE_ADDED);
                filter.addAction(Intent.ACTION_PACKAGE_REMOVED);
                filter.addAction(Intent.ACTION_PACKAGE_CHANGED);
                filter.addDataScheme("package");
                getContext().registerReceiver(packagesChanged, filter, Context.RECEIVER_NOT_EXPORTED);
                observing = true;
                startScan(false);
            } else stopObserving();
        }

        @Override protected void onDetachedFromWindow() {
            visible = false;
            stopObserving();
            super.onDetachedFromWindow();
        }

        private void stopObserving() {
            if (!observing) return;
            observing = false;
            getContext().unregisterReceiver(packagesChanged);
            removeCallbacks(refreshPackages);
            cancelScan();
        }

        private void cancelScan() {
            generation++;
            fullScan = false;
            if (pending != null) {
                pending.cancel(true);
                if (pending instanceof Runnable task) IO.remove(task);
                pending = null;
            }
        }

        void startScan(boolean full) {
            if (!observing) return;
            cancelScan();
            fullScan = full;
            refresh.setEnabled(false);
            if (displayed == null) summary.setText("正在扫描…");
            WeakReference<PageScroll> target = new WeakReference<>(this);
            Context context = getContext();
            int request = generation;
            pending = IO.submit(() -> scanAsync(context, target, request, full));
        }

        void show(int request, List<Item> items, boolean rootFailed) {
            if (request != generation || !observing) return;
            pending = null;
            fullScan = false;
            refresh.setEnabled(true);
            if (items == null) {
                summary.setText("读取已安装模块失败");
                return;
            }
            displayed = items;
            render(getContext(), rows, summary, items, icons);
            if (rootFailed) summary.append(" · Root 扫描失败");
        }

        @Override
        protected void onConfigurationChanged(Configuration newConfig) {
            super.onConfigurationChanged(newConfig);
            if (rebuild != null) {
                rebuild.run();
            }
        }
    }

    private ModulePage() {
    }

    public static View create(Context host, SharedLauncherIcons icons) {
        return createPage(host, icons);
    }

    private static PageScroll createPage(Context host, SharedLauncherIcons icons) {
        final Context ctx = host.getApplicationContext() != null ? host.getApplicationContext() : host;
        final float density = ctx.getResources().getDisplayMetrics().density;


        final LinearLayout content = new LinearLayout(ctx);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(px(density, 20), px(density, 12), px(density, 20), px(density, 36));

        LinearLayout head = new LinearLayout(ctx);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        content.addView(head, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        final TextView sub = new TextView(ctx);
        sub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        sub.setTextColor(palette(ctx).sub);
        sub.setText("正在扫描…");
        head.addView(sub, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1.0f));

        final TextView refresh = new TextView(ctx);
        refresh.setText("完整扫描（Root）");
        refresh.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        refresh.setTextColor(palette(ctx).text);
        refresh.setPadding(px(density, 12), px(density, 6), px(density, 12), px(density, 6));
        GradientDrawable rbg = new GradientDrawable();
        rbg.setCornerRadius(px(density, 14));
        rbg.setColor(palette(ctx).chip);
        refresh.setBackground(rbg);
        head.addView(refresh, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView manager = new TextView(ctx);
        manager.setText("打开 LSPosed 管理器");
        manager.setTextColor(palette(ctx).text);
        manager.setPadding(0, px(density, 12), 0, px(density, 8));
        manager.setOnClickListener(v -> openManager(ctx));
        content.addView(manager);

        final LinearLayout list = new LinearLayout(ctx);
        list.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams listLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        listLp.topMargin = px(density, 12);
        content.addView(list, listLp);

        final PageScroll sv = new PageScroll(ctx, list, sub, refresh, icons);
        sv.setFillViewport(true);
        sv.setClipToPadding(false);
        sv.setVerticalScrollBarEnabled(false);
        sv.setOverScrollMode(View.OVER_SCROLL_NEVER);
        sv.addView(content, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        refresh.setOnClickListener(v -> sv.startScan(true));

        // 深色模式切换时重绘（颜色全部按当前 Configuration 重新取）
        sv.rebuild = new Runnable() {
            @Override
            public void run() {
                List<Item> items = sv.displayed;
                if (items == null) {
                    return;
                }
                try {
                    manager.setTextColor(palette(ctx).text);
                    sub.setTextColor(palette(ctx).sub);
                    refresh.setTextColor(palette(ctx).text);
                    GradientDrawable bg = new GradientDrawable();
                    bg.setCornerRadius(px(density, 14));
                    bg.setColor(palette(ctx).chip);
                    refresh.setBackground(bg);
                    render(ctx, list, sub, items, icons);
                } catch (Throwable t) {
                    android.util.Log.w("OriginModifier", "rebuild failed: " + t);
                }
            }
        };
        return sv;
    }

    private static void scanAsync(Context context, WeakReference<PageScroll> target, int request, boolean full) {
        boolean rootFailed = false;
        if (full) {
            Bundle result = callProvider(context, "refresh", null);
            List<String> packages = result == null || result.getBoolean("error")
                    ? null : result.getStringArrayList("packages");
            if (packages == null) rootFailed = true;
            else rootPackages = new HashSet<>(packages);
            // A Root approval screen may cover the drawer before the provider replies.
            // Keep a successful user-requested lookup, then skip work for the hidden page.
            if (Thread.currentThread().isInterrupted()) return;
        }
        List<Item> found = null;
        try { found = scan(context, rootPackages); }
        catch (RuntimeException e) { android.util.Log.w("OriginModifier", "读取模块列表失败", e); }
        if (Thread.currentThread().isInterrupted()) return;
        List<Item> items = found;
        boolean failed = rootFailed;
        MAIN.post(() -> {
            PageScroll page = target.get();
            if (page != null) page.show(request, items, failed);
        });
    }

    private static void render(Context ctx, LinearLayout list, TextView sub, List<Item> items, SharedLauncherIcons icons) {
        try {
            list.removeAllViews();
            Palette pal = palette(ctx);
            int hidden = 0;
            for (Item it : items) {
                if (!it.visible) {
                    hidden++;
                }
                list.addView(card(ctx, it, pal, icons));
            }
            String text = "共 " + items.size() + " 个模块";
            if (hidden > 0) {
                text = text + " · " + hidden + " 个已隐藏";
            }
            sub.setText(text);
        } catch (Throwable t) {
            android.util.Log.w("OriginModifier", "render failed: " + t);
        }
    }

    // --------------------------------------------------------------- 系统材质色

    /**
     * 页面所在 context 是 cardstore 用 createConfigurationContext 冻结的配置，读不到全局深浅色，
     * 所以先看 Settings.Secure.ui_night_mode，auto 再退回系统资源配置。
     */
    private static boolean isDark(Context ctx) {
        try {
            int night = Settings.Secure.getInt(ctx.getContentResolver(), "ui_night_mode", -1);
            if (night == 2) {
                return true;
            }
            if (night == 1) {
                return false;
            }
        } catch (Throwable ignored) {
            // ignore
        }
        try {
            int mode = Resources.getSystem().getConfiguration().uiMode
                    & Configuration.UI_MODE_NIGHT_MASK;
            if (mode == Configuration.UI_MODE_NIGHT_YES) {
                return true;
            }
            if (mode == Configuration.UI_MODE_NIGHT_NO) {
                return false;
            }
        } catch (Throwable ignored) {
            // ignore
        }
        int mode = ctx.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        return mode == Configuration.UI_MODE_NIGHT_YES;
    }

    /** 一套按当前深浅模式解析好的系统材质色 */
    static final class Palette {
        int bg;
        int text;
        int sub;
        int chip;
    }

    private static Palette palette(Context ctx) {
        boolean dark = isDark(ctx);
        Context themed = themeContext(ctx, dark);
        Palette p = new Palette();
        int base = attrColor(themed, android.R.attr.colorBackground,
                dark ? 0xFF1C1C1E : 0xFFFFFFFF);
        p.bg = overlay(base, dark ? 0x1AFFFFFF : 0x0A000000);
        p.text = attrColor(themed, android.R.attr.textColorPrimary,
                dark ? 0xFFF2F2F2 : 0xFF141414);
        p.sub = attrColor(themed, android.R.attr.textColorSecondary,
                dark ? 0xFF9A9A9A : 0xFF7A7A7A);
        p.chip = overlay(p.bg, dark ? 0x24FFFFFF : 0x0E000000);
        return p;
    }

    private static Context themeContext(Context ctx, boolean dark) {
        try {
            return new ContextThemeWrapper(sysContext(ctx, dark),
                    android.R.style.Theme_DeviceDefault_DayNight);
        } catch (Throwable t) {
            return ctx;
        }
    }

    /** 从系统主题里取真实材质色（颜色或 ColorStateList 都处理） */
    private static int attrColor(Context themed, int attr, int fallback) {
        try {
            TypedValue tv = new TypedValue();
            if (!themed.getTheme().resolveAttribute(attr, tv, true)) {
                return fallback;
            }
            if (tv.type >= TypedValue.TYPE_FIRST_COLOR_INT && tv.type <= TypedValue.TYPE_LAST_COLOR_INT) {
                return tv.data;
            }
            if (tv.resourceId != 0) {
                try {
                    return themed.getColor(tv.resourceId);
                } catch (Throwable ignored) {
                    // 可能是 state list
                }
                try {
                    ColorStateList csl = themed.getColorStateList(tv.resourceId);
                    if (csl != null) {
                        return csl.getDefaultColor();
                    }
                } catch (Throwable ignored) {
                    // ignore
                }
            }
        } catch (Throwable ignored) {
            // ignore
        }
        return fallback;
    }

    /** 在底色上叠一层半透明色，做 Material 的层次差 */
    private static int overlay(int base, int top) {
        float a = ((top >>> 24) & 0xFF) / 255f;
        int r = Math.round(((top >> 16) & 0xFF) * a + ((base >> 16) & 0xFF) * (1 - a));
        int g = Math.round(((top >> 8) & 0xFF) * a + ((base >> 8) & 0xFF) * (1 - a));
        int b = Math.round((top & 0xFF) * a + (base & 0xFF) * (1 - a));
        return 0xFF000000 | (r << 16) | (g << 8) | b;
    }

    /** 页面 context 的配置是冻结的（始终浅色），这里按实际深浅重建一个用于解析资源 */
    private static Context sysContext(Context ctx, boolean dark) {
        try {
            Configuration cfg = new Configuration();
            cfg.setTo(Resources.getSystem().getConfiguration());
            int mode = cfg.uiMode & ~Configuration.UI_MODE_NIGHT_MASK;
            cfg.uiMode = mode | (dark ? Configuration.UI_MODE_NIGHT_YES : Configuration.UI_MODE_NIGHT_NO);
            Context c = ctx.createConfigurationContext(cfg);
            return c == null ? ctx : c;
        } catch (Throwable t) {
            return ctx;
        }
    }

    // --------------------------------------------------------------- 卡片

    private static Item selfItem(Context ctx) {
        Item it = new Item();
        it.pkg = SELF_PKG;
        it.self = true;
        it.label = "OriginModifier";
        it.desc = "本模块设置";
        try {
            PackageManager pm = ctx.getPackageManager();
            ApplicationInfo ai = pm.getApplicationInfo(SELF_PKG, PackageManager.GET_META_DATA);
            CharSequence label = ai.loadLabel(pm);
            if (label != null && label.length() > 0) {
                it.label = label.toString();
            }
            try {
                it.icon = ai.loadIcon(pm);
            } catch (Throwable ignored) {
                it.icon = null;
            }
        } catch (Throwable t) {
            android.util.Log.w("OriginModifier", "selfItem fallback: " + t);
        }
        return it;
    }

    private static View card(Context ctx, final Item it, Palette pal, SharedLauncherIcons icons) {
        float density = ctx.getResources().getDisplayMetrics().density;

        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(px(density, 16), px(density, 14), px(density, 16), px(density, 14));

        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(px(density, 20));
        bg.setColor(pal.bg);
        row.setBackground(bg);

        LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rowLp.bottomMargin = px(density, 10);
        row.setLayoutParams(rowLp);

        LinearLayout.LayoutParams iconLp = new LinearLayout.LayoutParams(
                px(density, 42), px(density, 42));
        iconLp.rightMargin = px(density, 14);
        if (it.icon != null) {
            ImageView icon = icons.drawerIcon(ctx, it.pkg, it.icon);
            row.addView(icon, iconLp);
        } else {
            TextView placeholder = new TextView(ctx);
            placeholder.setText(it.self ? "L" : "?");
            placeholder.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
            placeholder.setTextColor(pal.bg);
            placeholder.setGravity(Gravity.CENTER);
            GradientDrawable ph = new GradientDrawable();
            ph.setCornerRadius(px(density, 12));
            ph.setColor(it.self ? pal.chip : pal.sub);
            placeholder.setBackground(ph);
            row.addView(placeholder, iconLp);
        }

        LinearLayout texts = new LinearLayout(ctx);
        texts.setOrientation(LinearLayout.VERTICAL);
        row.addView(texts, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1.0f));

        TextView name = new TextView(ctx);
        name.setText(it.label);
        name.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        name.setTextColor(pal.text);
        name.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        name.setSingleLine(true);
        name.setEllipsize(TextUtils.TruncateAt.END);
        texts.addView(name);

        TextView desc = new TextView(ctx);
        desc.setText(it.desc);
        desc.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        desc.setTextColor(pal.sub);
        desc.setSingleLine(true);
        desc.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams descLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        descLp.topMargin = px(density, 3);
        texts.addView(desc, descLp);

        TextView arrow = new TextView(ctx);
        arrow.setText("›");
        arrow.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
        arrow.setTextColor(pal.sub);
        LinearLayout.LayoutParams arrowLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        arrowLp.leftMargin = px(density, 8);
        row.addView(arrow, arrowLp);

        row.setClickable(true);
        row.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                open(ctx, it);
            }
        });
        return row;
    }

    // --------------------------------------------------------------- 启动

    /** 先普通启动；失败再走 provider 的「临时解锁」；仍失败退到应用详情 */
    private static void open(final Context ctx, final Item it) {
        Intent intent = resolve(ctx, it.pkg);
        if (intent != null) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
            try {
                ctx.startActivity(intent);
                return;
            } catch (Throwable t) {
                android.util.Log.w("OriginModifier", "start failed: " + it.pkg + " " + t);
            }
        }
        if (!it.visible) {
            launchHiddenAsync(ctx, it);
            return;
        }
        try {
            Intent details = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:" + it.pkg));
            details.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(details);
        } catch (Throwable t) {
            android.util.Log.w("OriginModifier", "open failed: " + it.pkg + " " + t);
            try {
                Toast.makeText(ctx, "打不开 " + it.pkg, Toast.LENGTH_SHORT).show();
            } catch (Throwable ignored) {
                // ignore
            }
        }
    }

    private static void openManager(Context ctx) {
        Intent standalone = ctx.getPackageManager().getLaunchIntentForPackage("org.lsposed.manager");
        if (standalone != null) {
            try {
                ctx.startActivity(standalone.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                return;
            } catch (RuntimeException e) {
                android.util.Log.w("OriginModifier", "独立管理器无法打开", e);
            }
        }
        new Thread(() -> {
            Bundle result = callProvider(ctx, "manager", null);
            if (result == null || !result.getBoolean("ok")) {
                new Handler(Looper.getMainLooper()).post(() -> Toast.makeText(ctx,
                        "寄生管理器启动失败，可从框架通知或 Root 管理器的模块操作打开", Toast.LENGTH_LONG).show());
            }
        }, "csentry-manager").start();
    }

    private static void launchHiddenAsync(final Context ctx, final Item it) {
        try {
            Toast.makeText(ctx, "正在临时解锁并打开…", Toast.LENGTH_SHORT).show();
        } catch (Throwable ignored) {
            // ignore
        }
        new Thread(new Runnable() {
            @Override
            public void run() {
                Bundle result = callProvider(ctx, "launch", it.pkg);
                if (result == null || !result.getBoolean("ok")) {
                    new Handler(Looper.getMainLooper()).post(() ->
                            Toast.makeText(ctx, "打开失败，请重新完整扫描并检查 Root 授权", Toast.LENGTH_LONG).show());
                }
            }
        }, "csentry-launch").start();
    }

    private static Bundle callProvider(Context ctx, String method, String arg) {
        try {
            return ctx.getContentResolver().call(URI_MODULES, method, arg, null);
        } catch (Throwable t) {
            android.util.Log.w("OriginModifier", "provider " + method + " failed: " + t);
            return null;
        }
    }

    // --------------------------------------------------------------- 扫描

    static List<Item> scan(Context ctx, Set<String> knownRootPackages) {
        LinkedHashMap<String, Item> map = new LinkedHashMap<>();
        PackageManager pm = ctx.getPackageManager();
        map.put(SELF_PKG, selfItem(ctx));

        Set<String> settingsPackages = new HashSet<>();
        Intent settings = new Intent(Intent.ACTION_MAIN).addCategory(CAT_SETTINGS);
        for (ResolveInfo info : pm.queryIntentActivities(settings, PackageManager.MATCH_DISABLED_COMPONENTS)) {
            if (info.activityInfo != null) settingsPackages.add(info.activityInfo.packageName);
        }
        for (ApplicationInfo ai : pm.getInstalledApplications(PackageManager.GET_META_DATA)) {
            if (Thread.currentThread().isInterrupted()) return null;
            if (ai == null || SELF_PKG.equals(ai.packageName)) continue;
            if (isModule(ai.metaData) || settingsPackages.contains(ai.packageName)
                    || knownRootPackages.contains(ai.packageName) || ARCHIVES.containsModule(ai.sourceDir, ai.splitSourceDirs)) {
                map.put(ai.packageName, visibleItem(ctx, ai));
            }
        }
        // The database is global. Keep only packages installed for this user, including hidden ones.
        for (String pkg : knownRootPackages) {
            if (Thread.currentThread().isInterrupted()) return null;
            if (map.containsKey(pkg)) continue;
            try {
                ApplicationInfo ai = pm.getApplicationInfo(pkg, PackageManager.MATCH_UNINSTALLED_PACKAGES);
                if (ai.sourceDir == null || (ai.flags & ApplicationInfo.FLAG_INSTALLED) == 0) continue;
                Item it = new Item();
                it.pkg = pkg;
                it.label = pkg;
                it.visible = false;
                it.desc = "已隐藏 · 尝试临时解除隐藏并打开";
                map.put(pkg, it);
            } catch (PackageManager.NameNotFoundException missing) {
                // Uninstalled packages can remain in an older LSPosed snapshot.
            }
        }
        List<Item> out = new ArrayList<>(map.values());
        out.sort(Comparator.comparing(item -> item.label, String.CASE_INSENSITIVE_ORDER));
        return out;
    }

    private static Item visibleItem(Context ctx, ApplicationInfo ai) {
        PackageManager pm = ctx.getPackageManager();
        Item it = new Item();
        it.pkg = ai.packageName;
        it.label = ai.packageName;
        it.desc = ai.packageName;
        try {
            CharSequence label = ai.loadLabel(pm);
            if (!TextUtils.isEmpty(label)) it.label = label.toString();
            Object value = ai.metaData == null ? null : ai.metaData.get("xposeddescription");
            CharSequence desc = value instanceof Integer resourceId ? pm.getText(ai.packageName, resourceId, ai)
                    : value instanceof CharSequence text ? text : null;
            if (!TextUtils.isEmpty(desc)) it.desc = desc.toString();
            if (resolve(ctx, ai.packageName) == null) it.desc += " · 应用详情";
            it.icon = ai.loadIcon(pm);
        } catch (RuntimeException e) {
            android.util.Log.w("OriginModifier", "读取模块信息失败 " + ai.packageName, e);
        }
        return it;
    }

    private static Intent resolve(Context ctx, String pkg) {
        PackageManager pm = ctx.getPackageManager();
        for (String category : new String[]{CAT_SETTINGS, Intent.CATEGORY_INFO, Intent.CATEGORY_LAUNCHER}) {
            Intent intent = new Intent(Intent.ACTION_MAIN).addCategory(category).setPackage(pkg);
            for (ResolveInfo info : pm.queryIntentActivities(intent, 0)) {
                var activity = info.activityInfo;
                if (activity != null && activity.exported && activity.enabled && (activity.permission == null
                        || pm.checkPermission(activity.permission, ctx.getPackageName()) == PackageManager.PERMISSION_GRANTED)) {
                    return intent.setClassName(pkg, activity.name);
                }
            }
        }
        return null;
    }

    private static boolean isModule(Bundle md) {
        Object flag = md == null ? null : md.get("xposedmodule");
        if (flag instanceof Boolean) {
            return ((Boolean) flag).booleanValue();
        }
        if (flag instanceof String) {
            return Boolean.parseBoolean((String) flag);
        }
        return false;
    }

    private static int px(float density, float dp) {
        return (int) (density * dp + 0.5f);
    }
}
