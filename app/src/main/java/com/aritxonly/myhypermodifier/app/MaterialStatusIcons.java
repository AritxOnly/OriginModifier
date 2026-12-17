package com.aritxonly.myhypermodifier;

import android.content.Context;
import android.content.res.Resources;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.Icon;
import android.graphics.drawable.Animatable;
import android.view.View;
import android.util.Log;
import android.util.SparseArray;
import android.widget.ImageView;
import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.WeakHashMap;
import io.github.libxposed.api.XposedModule;
import static com.aritxonly.myhypermodifier.StatusIconConfig.Kind;
import static com.aritxonly.myhypermodifier.StatusIconConfig.Style;

/** Wifi and VivoMobileSignal bind resource IDs. StatusBarIconView loads its Icon directly. */
final class MaterialStatusIcons implements View.OnAttachStateChangeListener {
    private static final int INSET_TYPE = -1, INSET_5G_TYPE = -2, INSET_5GA_TYPE = -3;
    private static final String HOST = "com.android.systemui";
    private static final class Mapping {
        final Kind kind;
        final int android, colorOs, redraw;
        Mapping(Kind kind, int android, int colorOs, int redraw) {
            this.kind = kind;
            this.android = android;
            this.colorOs = colorOs;
            this.redraw = redraw;
        }
    }

    private static final class Binding {
        Mapping mapping;
        int id;
        Drawable xmlOriginal;
        boolean status, custom;
        WeakReference<Drawable> displayed;
    }

    private final SparseArray<Mapping> ids = new SparseArray<>();
    private final WeakHashMap<ImageView, Binding> images = new WeakHashMap<>();
    private StatusIconHosts hosts;
    private View restoring;
    private Style wifi = Style.SYSTEM, mobile = Style.SYSTEM, other = Style.SYSTEM;
    private StatusIconConfig.Geometry otherGeometry = StatusIconConfig.DEFAULT_GEOMETRY;
    private Resources resources;
    private boolean attempted, triedResources;
    private Method updateStatus;

    void install(XposedModule module, ClassLoader loader) throws ReflectiveOperationException {
        module.hook(ImageView.class.getDeclaredMethod("setImageResource", int.class)).intercept(chain -> {
            ImageView image = (ImageView) chain.getThisObject();
            int id = (int) chain.getArg(0);
            Object result = chain.proceed();
            onImageResource(image, id);
            return result;
        });
        HookReport.installed("移动信号图标");
        // ROM-compiled signal setters can bypass the ImageView hook. After the vendor
        // bind, mDrawableId contains the resource actually displayed (or a drawable hash).
        try {
            Class<?> signal = loader.loadClass("com.vivo.systemui.statusbar.network.VivoMobileSignal");
            Field drawableId = signal.getSuperclass().getDeclaredField("mDrawableId");
            drawableId.setAccessible(true);
            module.hook(signal.getDeclaredMethod("setLevel", int.class, boolean.class, boolean.class)).intercept(chain -> {
                Object result = chain.proceed();
                ImageView image = (ImageView) chain.getThisObject();
                HookReport.hit("VivoMobileSignal.setLevel");
                Binding bound = images.get(image);
                if (bound != null && bound.custom && bound.displayed.get() == image.getDrawable()) return result;
                if (!attempted && HOST.equals(image.getContext().getPackageName())) initialize(image.getContext());
                int id = drawableId.getInt(image);
                Mapping map = ids.get(id);
                if (map != null && map.kind == Kind.MOBILE) onImageResource(image, id);
                return result;
            });
            HookReport.installed("VivoMobileSignal.setLevel");
        } catch (ReflectiveOperationException | RuntimeException error) {
            HookReport.warn("VivoMobileSignal.setLevel", error);
        }
        Class<?> viewClass = loader.loadClass("com.android.systemui.statusbar.StatusBarIconView");
        Class<?> iconClass = loader.loadClass("com.android.internal.statusbar.StatusBarIcon");
        Field source = iconClass.getField("icon");
        Method isNotification = viewClass.getMethod("isNotification");
        updateStatus = viewClass.getDeclaredMethod("updateDrawable", boolean.class);
        module.hook(viewClass.getDeclaredMethod("getIcon", iconClass)).intercept(chain -> {
            Drawable stock = (Drawable) chain.proceed();
            ImageView image = (ImageView) chain.getThisObject();
            Object data = chain.getArg(0);
            if (stock == null || data == null) return stock;
            Icon icon = (Icon) source.get(data);
            if (!attempted) initialize(image.getContext());
            Mapping map = icon != null && icon.getType() == Icon.TYPE_RESOURCE && HOST.equals(icon.getResPackage())
                    ? ids.get(icon.getResId()) : null;
            if (map == null || (boolean) isNotification.invoke(image)) {
                forget(image, true);
                return stock;
            }
            return resolve(image, map, icon.getResId(), stock, true);
        });
    }

    void onImageResource(ImageView image, int id) {
        if (!attempted && HOST.equals(image.getContext().getPackageName())) initialize(image.getContext());
        Mapping map = ids.get(id);
        if (map == null || !HOST.equals(image.getContext().getPackageName())) {
            if (!images.isEmpty()) forget(image, false);
            return;
        }
        Drawable stock = image.getDrawable();
        Drawable chosen = resolve(image, map, id, stock, false);
        if (chosen == stock) return;
        image.setImageDrawable(chosen);
        // ImageView detaches the previous image during replacement. When that same
        // image is now the inset's child, reconnect its tint invalidations to the view.
        if (chosen instanceof android.graphics.drawable.InsetDrawable inset && stock != null
                && inset.getDrawable() == stock && image.getDrawable() == inset && stock.getCallback() == null) {
            stock.setCallback(inset);
        }
    }

    void bindXmlArrow(View target, int sourceId) {
        if (!(target instanceof ImageView image) || images.containsKey(image) || sourceId == 0
                || !(image.getDrawable() instanceof android.graphics.drawable.VectorDrawable)) return;
        Drawable original = image.getDrawable();
        onImageResource(image, sourceId);
        Binding binding = images.get(image);
        if (binding != null) binding.xmlOriginal = original;
    }

    private void initialize(Context context) {
        attempted = true;
        Resources host = context.getResources();
        hosts = new StatusIconHosts(host);
        // Resolve this ROM's IDs once. Module IDs are linked at build time.
        add(host, "vivo_data_activity_in", Kind.MOBILE, 0, R.drawable.os_vivo_data_activity_in, R.drawable.redraw_vivo_data_activity_in);
        add(host, "vivo_data_activity_in_combine", Kind.MOBILE, 0, R.drawable.os_vivo_data_activity_in_combine, R.drawable.redraw_vivo_data_activity_in_combine);
        add(host, "vivo_data_activity_in_combine_plus", Kind.MOBILE, 0, R.drawable.os_vivo_data_activity_in_combine_plus, R.drawable.redraw_vivo_data_activity_in_combine_plus);
        add(host, "vivo_data_activity_in_combine_wider", Kind.MOBILE, 0, R.drawable.os_vivo_data_activity_in_combine_wider, R.drawable.redraw_vivo_data_activity_in_combine_wider);
        add(host, "vivo_data_activity_inout", Kind.MOBILE, 0, R.drawable.os_vivo_data_activity_inout, R.drawable.redraw_vivo_data_activity_inout);
        add(host, "vivo_data_activity_out", Kind.MOBILE, 0, R.drawable.os_vivo_data_activity_out, R.drawable.redraw_vivo_data_activity_out);
        add(host, "vivo_data_activity_out_combine", Kind.MOBILE, 0, R.drawable.os_vivo_data_activity_out_combine, R.drawable.redraw_vivo_data_activity_out_combine);
        add(host, "vivo_data_activity_out_combine_plus", Kind.MOBILE, 0, R.drawable.os_vivo_data_activity_out_combine_plus, R.drawable.redraw_vivo_data_activity_out_combine_plus);
        add(host, "vivo_data_activity_out_combine_wider", Kind.MOBILE, 0, R.drawable.os_vivo_data_activity_out_combine_wider, R.drawable.redraw_vivo_data_activity_out_combine_wider);
        add(host, "vivo_ic_2g_mobiledata", Kind.MOBILE, 0, R.drawable.os_vivo_ic_2g_mobiledata, INSET_TYPE);
        add(host, "vivo_ic_2g_mobiledata_combine", Kind.MOBILE, 0, R.drawable.os_vivo_ic_2g_mobiledata_combine, INSET_TYPE);
        add(host, "vivo_ic_3g_mobiledata", Kind.MOBILE, 0, R.drawable.os_vivo_ic_3g_mobiledata, INSET_TYPE);
        add(host, "vivo_ic_3g_mobiledata_combine", Kind.MOBILE, 0, R.drawable.os_vivo_ic_3g_mobiledata_combine, INSET_TYPE);
        add(host, "vivo_ic_4g_mobiledata", Kind.MOBILE, 0, R.drawable.os_vivo_ic_4g_mobiledata, INSET_TYPE);
        add(host, "vivo_ic_4g_mobiledata_combine", Kind.MOBILE, 0, R.drawable.os_vivo_ic_4g_mobiledata_combine, INSET_TYPE);
        add(host, "vivo_ic_4g_plus_mobiledata", Kind.MOBILE, 0, R.drawable.os_vivo_ic_4g_plus_mobiledata, INSET_TYPE);
        add(host, "vivo_ic_4g_plus_mobiledata_combine", Kind.MOBILE, 0, R.drawable.os_vivo_ic_4g_plus_mobiledata_combine, INSET_TYPE);
        add(host, "vivo_ic_5g_a_mobiledata", Kind.MOBILE, 0, R.drawable.os_vivo_ic_5g_a_mobiledata, INSET_5GA_TYPE);
        add(host, "vivo_ic_5g_a_mobiledata_combine", Kind.MOBILE, 0, R.drawable.os_vivo_ic_5g_a_mobiledata_combine, INSET_5GA_TYPE);
        add(host, "vivo_ic_5g_mobiledata", Kind.MOBILE, 0, R.drawable.os_vivo_ic_5g_mobiledata, INSET_5G_TYPE);
        add(host, "vivo_ic_5g_mobiledata_combine", Kind.MOBILE, 0, R.drawable.os_vivo_ic_5g_mobiledata_combine, INSET_5G_TYPE);
        add(host, "vivo_no_sim_color", Kind.MOBILE, 0, R.drawable.os_vivo_signal_no_sim);
        add(host, "vivo_no_sim_white", Kind.MOBILE, 0, R.drawable.os_vivo_signal_no_sim);
        add(host, "vivo_signal_flightmode", Kind.MOBILE, R.drawable.vivo_signal_flightmode, 0);
        add(host, "vivo_signal_flightmode_sim1", Kind.MOBILE, R.drawable.vivo_signal_flightmode_sim1, 0);
        add(host, "vivo_signal_flightmode_sim2", Kind.MOBILE, R.drawable.vivo_signal_flightmode_sim2, 0);
        add(host, "vivo_signal_no_sim", Kind.MOBILE, 0, R.drawable.os_vivo_signal_no_sim);
        add(host, "vivo_signal_strength_0", Kind.MOBILE, R.drawable.vivo_signal_strength_0, R.drawable.os_vivo_signal_strength_0, R.drawable.redraw_vivo_signal_strength_0);
        add(host, "vivo_signal_strength_0_combine", Kind.MOBILE, R.drawable.vivo_signal_strength_0_combine, R.drawable.os_vivo_signal_strength_0, R.drawable.redraw_vivo_signal_strength_0_combine);
        add(host, "vivo_signal_strength_1", Kind.MOBILE, R.drawable.vivo_signal_strength_1, R.drawable.os_vivo_signal_strength_1, R.drawable.redraw_vivo_signal_strength_1);
        add(host, "vivo_signal_strength_1_combine", Kind.MOBILE, R.drawable.vivo_signal_strength_1_combine, R.drawable.os_vivo_signal_strength_1, R.drawable.redraw_vivo_signal_strength_1_combine);
        add(host, "vivo_signal_strength_2", Kind.MOBILE, R.drawable.vivo_signal_strength_2, R.drawable.os_vivo_signal_strength_2, R.drawable.redraw_vivo_signal_strength_2);
        add(host, "vivo_signal_strength_2_combine", Kind.MOBILE, R.drawable.vivo_signal_strength_2_combine, R.drawable.os_vivo_signal_strength_2, R.drawable.redraw_vivo_signal_strength_2_combine);
        add(host, "vivo_signal_strength_3", Kind.MOBILE, R.drawable.vivo_signal_strength_3, R.drawable.os_vivo_signal_strength_3, R.drawable.redraw_vivo_signal_strength_3);
        add(host, "vivo_signal_strength_3_combine", Kind.MOBILE, R.drawable.vivo_signal_strength_3_combine, R.drawable.os_vivo_signal_strength_3, R.drawable.redraw_vivo_signal_strength_3_combine);
        add(host, "vivo_signal_strength_4", Kind.MOBILE, R.drawable.vivo_signal_strength_4, R.drawable.os_vivo_signal_strength_4, R.drawable.redraw_vivo_signal_strength_4);
        add(host, "vivo_signal_strength_4_combine", Kind.MOBILE, R.drawable.vivo_signal_strength_4_combine, R.drawable.os_vivo_signal_strength_4, R.drawable.redraw_vivo_signal_strength_4_combine);
        add(host, "vivo_stat_sys_no_sim", Kind.MOBILE, 0, R.drawable.os_vivo_stat_sys_no_sim);
        add(host, "stat_sys_airplane_mode", Kind.OTHER, R.drawable.stat_sys_airplane_mode, R.drawable.os_vivo_stat_sys_airplane_mode);
        add(host, "stat_sys_alarm", Kind.OTHER, R.drawable.stat_sys_alarm, R.drawable.os_vivo_alarm_white);
        add(host, "stat_sys_data_saver", Kind.OTHER, R.drawable.stat_sys_data_saver, 0);
        add(host, "stat_sys_dnd", Kind.OTHER, R.drawable.stat_sys_dnd, 0);
        add(host, "stat_sys_headset", Kind.OTHER, R.drawable.stat_sys_headset, R.drawable.os_vivo_headset_without_mic_white);
        add(host, "stat_sys_ringer_silent", Kind.OTHER, R.drawable.stat_sys_ringer_silent, R.drawable.os_vivo_ringer_silent_white);
        add(host, "stat_sys_ringer_vibrate", Kind.OTHER, R.drawable.stat_sys_ringer_vibrate, R.drawable.os_vivo_ringer_vibrate_white);
        add(host, "stat_sys_vpn_ic", Kind.OTHER, R.drawable.stat_sys_vpn_ic, R.drawable.os_vivo_vpn_white);
        add(host, "vivo_alarm_color", Kind.OTHER, 0, R.drawable.os_vivo_alarm_color);
        add(host, "vivo_alarm_white", Kind.OTHER, R.drawable.vivo_alarm_white, R.drawable.os_vivo_alarm_white);
        add(host, "vivo_bluetooth_color", Kind.OTHER, 0, R.drawable.os_vivo_bluetooth_color);
        add(host, "vivo_bluetooth_connected_color", Kind.OTHER, 0, R.drawable.os_vivo_bluetooth_connected_color);
        add(host, "vivo_bluetooth_connected_dark", Kind.OTHER, 0, R.drawable.os_vivo_bluetooth_connected_dark);
        add(host, "vivo_bluetooth_connected_white", Kind.OTHER, 0, R.drawable.os_vivo_bluetooth_connected_white);
        add(host, "vivo_bluetooth_in_color", Kind.OTHER, 0, R.drawable.os_vivo_bluetooth_in_color);
        add(host, "vivo_bluetooth_in_white", Kind.OTHER, 0, R.drawable.os_vivo_bluetooth_in_white);
        add(host, "vivo_bluetooth_out_color", Kind.OTHER, 0, R.drawable.os_vivo_bluetooth_out_color);
        add(host, "vivo_bluetooth_out_white", Kind.OTHER, 0, R.drawable.os_vivo_bluetooth_out_white);
        add(host, "vivo_bluetooth_white", Kind.OTHER, 0, R.drawable.os_vivo_bluetooth_white);
        add(host, "vivo_digital_alarm_white", Kind.OTHER, R.drawable.vivo_digital_alarm_white, R.drawable.os_vivo_alarm_white);
        add(host, "vivo_headset_with_mic_white", Kind.OTHER, 0, R.drawable.os_vivo_headset_with_mic_white);
        add(host, "vivo_headset_without_mic_white", Kind.OTHER, R.drawable.vivo_headset_without_mic_white, R.drawable.os_vivo_headset_without_mic_white);
        add(host, "vivo_ic_data_saver", Kind.OTHER, R.drawable.vivo_ic_data_saver, 0);
        add(host, "vivo_performance_mode_white", Kind.OTHER, 0, R.drawable.os_vivo_performance_mode_white);
        add(host, "vivo_ringer_silent_white", Kind.OTHER, R.drawable.vivo_ringer_silent_white, R.drawable.os_vivo_ringer_silent_white);
        add(host, "vivo_ringer_vibrate_white", Kind.OTHER, R.drawable.vivo_ringer_vibrate_white, R.drawable.os_vivo_ringer_vibrate_white);
        add(host, "vivo_stat_sys_airplane_mode", Kind.OTHER, R.drawable.vivo_stat_sys_airplane_mode, R.drawable.os_vivo_stat_sys_airplane_mode);
        add(host, "vivo_stat_sys_branded_vpn", Kind.OTHER, R.drawable.vivo_stat_sys_branded_vpn, 0);
        add(host, "vivo_stat_sys_vpn_ic", Kind.OTHER, R.drawable.vivo_stat_sys_vpn_ic, R.drawable.os_vivo_vpn_white);
        add(host, "vivo_vpn_color", Kind.OTHER, 0, R.drawable.os_vivo_vpn_color);
        add(host, "vivo_vpn_white", Kind.OTHER, R.drawable.vivo_vpn_white, R.drawable.os_vivo_vpn_white);
        add(host, "vivo_wifi_hotspot_white", Kind.OTHER, 0, R.drawable.os_vivo_wifi_hotspot_white);
        add(host, "vivo_deputy_merge_wifi_signal_0", Kind.WIFI, 0, R.drawable.os_vivo_deputy_merge_wifi_signal_0, R.drawable.color_redraw_vivo_wifi_signal_0);
        add(host, "vivo_deputy_merge_wifi_signal_1", Kind.WIFI, 0, R.drawable.os_vivo_deputy_merge_wifi_signal_1, R.drawable.color_redraw_vivo_wifi_signal_1);
        add(host, "vivo_deputy_merge_wifi_signal_2", Kind.WIFI, 0, R.drawable.os_vivo_deputy_merge_wifi_signal_2, R.drawable.color_redraw_vivo_wifi_signal_2);
        add(host, "vivo_deputy_merge_wifi_signal_3", Kind.WIFI, 0, R.drawable.os_vivo_deputy_merge_wifi_signal_3, R.drawable.color_redraw_vivo_wifi_signal_3);
        add(host, "vivo_deputy_wifi_activity_in", Kind.WIFI, 0, R.drawable.os_vivo_deputy_wifi_activity_in, R.drawable.redraw_vivo_deputy_wifi_activity_in);
        add(host, "vivo_deputy_wifi_activity_out", Kind.WIFI, 0, R.drawable.os_vivo_deputy_wifi_activity_out, R.drawable.redraw_vivo_deputy_wifi_activity_out);
        add(host, "vivo_double_wifi_signal_0", Kind.WIFI, 0, R.drawable.os_vivo_double_wifi_signal_0, R.drawable.color_redraw_vivo_double_wifi_signal_0);
        add(host, "vivo_double_wifi_signal_1", Kind.WIFI, 0, R.drawable.os_vivo_double_wifi_signal_1, R.drawable.color_redraw_vivo_double_wifi_signal_1);
        add(host, "vivo_double_wifi_signal_2", Kind.WIFI, 0, R.drawable.os_vivo_double_wifi_signal_2, R.drawable.color_redraw_vivo_double_wifi_signal_2);
        add(host, "vivo_double_wifi_signal_3", Kind.WIFI, 0, R.drawable.os_vivo_double_wifi_signal_3, R.drawable.color_redraw_vivo_double_wifi_signal_3);
        add(host, "vivo_wifi_6_white", Kind.WIFI, 0, R.drawable.os_vivo_wifi_6_white);
        add(host, "vivo_wifi_7_white", Kind.WIFI, 0, R.drawable.os_vivo_wifi_7_white);
        add(host, "vivo_wifi_activity_in", Kind.WIFI, 0, R.drawable.os_vivo_wifi_activity_in, R.drawable.redraw_vivo_wifi_activity_in);
        add(host, "vivo_wifi_activity_inout", Kind.WIFI, 0, R.drawable.os_vivo_wifi_activity_inout, R.drawable.redraw_vivo_wifi_activity_inout);
        add(host, "vivo_wifi_activity_out", Kind.WIFI, 0, R.drawable.os_vivo_wifi_activity_out, R.drawable.redraw_vivo_wifi_activity_out);
        add(host, "vivo_wifi_deputy_badge", Kind.WIFI, 0, R.drawable.os_vivo_wifi_deputy_badge);
        add(host, "vivo_wifi_signal_0", Kind.WIFI, R.drawable.vivo_wifi_signal_0, R.drawable.os_vivo_wifi_signal_0, R.drawable.color_redraw_vivo_wifi_signal_0);
        add(host, "vivo_wifi_signal_1", Kind.WIFI, R.drawable.vivo_wifi_signal_1, R.drawable.os_vivo_wifi_signal_1, R.drawable.color_redraw_vivo_wifi_signal_1);
        add(host, "vivo_wifi_signal_2", Kind.WIFI, R.drawable.vivo_wifi_signal_2, R.drawable.os_vivo_wifi_signal_2, R.drawable.color_redraw_vivo_wifi_signal_2);
        add(host, "vivo_wifi_signal_3", Kind.WIFI, R.drawable.vivo_wifi_signal_3, R.drawable.os_vivo_wifi_signal_3, R.drawable.color_redraw_vivo_wifi_signal_3);
        add(host, "vivo_wifi_signal_empty", Kind.WIFI, R.drawable.vivo_wifi_signal_empty, 0, R.drawable.color_redraw_vivo_wifi_signal_empty);
        add(host, "vivo_wifi_unavailable", Kind.WIFI, 0, R.drawable.os_vivo_wifi_unavailable);
    }

    private void add(Resources host, String name, Kind kind, int android, int color) {
        add(host, name, kind, android, color, 0);
    }

    private void add(Resources host, String name, Kind kind, int android, int color, int redraw) {
        int id = host.getIdentifier(name, "drawable", HOST);
        if (id != 0) ids.put(id, new Mapping(kind, android, color, redraw));
    }

    private Drawable resolve(ImageView image, Mapping map, int id, Drawable stock, boolean status) {
        boolean eligible = restoring != image && hosts.containsIcon(image);
        if (!eligible && restoring != image && image.isAttachedToWindow()) {
            forget(image, status);
            return stock;
        }
        Binding binding = images.get(image);
        if (binding == null) {
            binding = new Binding();
            images.put(image, binding);
            image.addOnAttachStateChangeListener(this);
        }
        Drawable selected = eligible ? drawable(map, stock, image.getContext()) : stock;
        binding.xmlOriginal = null;
        binding.status = status;
        binding.mapping = map;
        binding.id = id;
        binding.custom = selected != stock;
        if (binding.custom && map.kind == Kind.MOBILE) HookReport.hit("移动信号图标");
        if (binding.displayed == null || binding.displayed.get() != selected)
            binding.displayed = new WeakReference<>(selected);
        return selected;
    }

    private void forget(ImageView image, boolean status) {
        Binding b = images.get(image);
        if (b == null || b.status != status) return;
        images.remove(image);
        image.removeOnAttachStateChangeListener(this);
    }

    @Override public void onViewAttachedToWindow(View view) {
        ImageView image = (ImageView) view;
        Binding b = images.get(image);
        if (b == null) return;
        if (!hosts.containsIcon(image)) {
            if (b.custom) rebind(image, b);
            forget(image, b.status);
        } else if (!b.custom && hasCustom(b.mapping)) {
            rebind(image, b);
        }
    }

    @Override public void onViewDetachedFromWindow(View view) {
        ImageView image = (ImageView) view;
        Binding b = images.get(image);
        if (b == null || !b.custom) return;
        View previous = restoring;
        restoring = image;
        try { rebind(image, b); }
        finally { restoring = previous; }
    }

    private boolean hasCustom(Mapping map) {
        return replacementId(map) != 0 ||
                map.kind == Kind.OTHER && !otherGeometry.equals(StatusIconConfig.DEFAULT_GEOMETRY);
    }

    private int replacementId(Mapping map) {
        Style style = switch (map.kind) {
            case WIFI -> wifi;
            case MOBILE -> mobile;
            default -> other;
        };
        return switch (style) {
            case SYSTEM -> 0;
            case COLOR_OS -> map.colorOs;
            case ANDROID -> map.android;
            case VIVO_REDRAW, COLOR_REDRAW -> map.redraw;
        };
    }

    private Drawable drawable(Mapping map, Drawable stock, Context host) {
        if (stock instanceof Animatable || stock != null && stock.getCurrent() instanceof Animatable) return stock;
        int id = replacementId(map);
        if (id == INSET_TYPE || id == INSET_5G_TYPE || id == INSET_5GA_TYPE)
            return insetType(stock, host.getResources(), id != INSET_TYPE, id == INSET_5GA_TYPE);
        if (id != 0 && !triedResources) {
            triedResources = true;
            try {
                resources = host.getPackageManager().getResourcesForApplication(BuildConfig.APPLICATION_ID);
            } catch (android.content.pm.PackageManager.NameNotFoundException e) {
                HookReport.failed("状态栏图标资源", e);
                Log.w("OriginModifier", "Cannot load status icon artwork", e);
            }
        }
        Drawable selected = id == 0 || resources == null ? stock : resources.getDrawable(id, null).mutate();
        if (selected != null && map.kind == Kind.OTHER && !otherGeometry.equals(StatusIconConfig.DEFAULT_GEOMETRY))
            return AuxStatusDrawable.wrap(selected, otherGeometry, host.getResources());
        return selected;
    }

    static Drawable insetType(Drawable type, Resources res, boolean fiveG, boolean advanced) {
        if (type == null || type.getIntrinsicWidth() <= 0 || type.getIntrinsicHeight() <= 0) return type;
        float density = res.getDisplayMetrics().density;
        boolean longBadge = type.getIntrinsicWidth() > Math.round(8.4f * density);
        int left = longBadge ? 0 : Math.round(1.568f * density);
        int top = Math.round(1.0304f * density);
        float aspect = type.getIntrinsicWidth() / (float) type.getIntrinsicHeight();
        int width = advanced ? Math.round(5f * density * aspect)
                : Math.round(1.12f * (longBadge ? 8.4f * density : type.getIntrinsicWidth()));
        int height = Math.max(1, Math.round(advanced ? 5f * density : width / aspect));
        float lift = fiveG ? .3f * density : 0f;
        return new android.graphics.drawable.InsetDrawable(type, left, top, 0, 0) {
            @Override public int getIntrinsicWidth() { return left + width; }
            @Override public int getIntrinsicHeight() { return top + height; }
            @Override public void draw(android.graphics.Canvas canvas) {
                if (lift == 0f) { super.draw(canvas); return; }
                int saved = canvas.save();
                canvas.translate(0f, -lift);
                super.draw(canvas);
                canvas.restoreToCount(saved);
            }
        };
    }

    void setStyles(Style nextWifi, Style nextMobile, Style nextOther) {
        boolean w = wifi != nextWifi, m = mobile != nextMobile, o = other != nextOther;
        if (!w && !m && !o) return;
        wifi = nextWifi;
        mobile = nextMobile;
        other = nextOther;
        replay(w, m, o);
    }

    void setOtherGeometry(StatusIconConfig.Geometry geometry) {
        if (otherGeometry.equals(geometry)) return;
        otherGeometry = geometry;
        replay(false, false, true);
    }

    private void replay(boolean w, boolean m, boolean o) {
        // Rebinding can remove/reinsert a record when clearing the OEM resource ID cache.
        for (ImageView image : new java.util.ArrayList<>(images.keySet())) {
            Binding b = images.get(image);
            if (b != null && changed(b.mapping.kind, w, m, o) && (b.custom || hasCustom(b.mapping))
                    && image.isAttachedToWindow() && hosts.containsIcon(image)) rebind(image, b);
        }
    }

    private void rebind(ImageView image, Binding b) {
        // A theme, a subsequent animation, or a different module may now own the image.
        if (image.getDrawable() != b.displayed.get()) return;
        if (b.xmlOriginal != null) {
            Drawable original = b.xmlOriginal;
            Drawable chosen = restoring == image || !hosts.containsIcon(image) ? original
                    : drawable(b.mapping, original, image.getContext());
            if (image.getDrawable() != chosen) image.setImageDrawable(chosen);
            b.custom = chosen != original;
            b.displayed = new WeakReference<>(chosen);
        } else if (b.status) {
            try { updateStatus.invoke(image, true); }
            catch (ReflectiveOperationException e) { Log.w("OriginModifier", "Cannot rebind status icon", e); }
        } else {
            int id = b.id;
            image.setImageResource(0);
            image.setImageResource(id);
        }
    }

    private static boolean changed(Kind kind, boolean wifi, boolean mobile, boolean other) {
        return kind == Kind.WIFI ? wifi : kind == Kind.MOBILE ? mobile : other;
    }
}
