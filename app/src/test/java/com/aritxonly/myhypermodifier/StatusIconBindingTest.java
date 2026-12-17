package com.aritxonly.myhypermodifier;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import static com.aritxonly.myhypermodifier.StatusIconConfig.Style;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, application = Application.class)
public class StatusIconBindingTest {
    final MaterialStatusIcons hooks = new MaterialStatusIcons();
    final int hostId = View.generateViewId(), groupId = View.generateViewId();
    final int splitHeaderId = View.generateViewId(), splitBatteryId = View.generateViewId();
    final int wifi = R.drawable.vivo_wifi_signal_3;

    class HostImage extends ImageView {
        Drawable original;
        int redrawRequests;
        @Override public void invalidateDrawable(Drawable who) {
            if (who == getDrawable()) redrawRequests++;
            super.invalidateDrawable(who);
        }
        HostImage(Context ctx) { super(ctx); }
        @Override public void setImageResource(int id) {
            // Simulate the OEM setter loading the original first, followed by the real hook.
            original = id == R.drawable.os_vivo_ic_4g_mobiledata ? getContext().getDrawable(R.drawable.status_preview_vivo_ic_4g_mobiledata)
                    : id == 0 ? null : id == R.drawable.os_vivo_ic_5g_mobiledata
                    ? getContext().getDrawable(R.drawable.status_preview_vivo_ic_5g_mobiledata) : new ColorDrawable(Color.RED);
            setImageDrawable(original);
            hooks.onImageResource(this, id);
        }
    }

    private Context sysUiContext(Activity a) {
        Resources base = a.getResources();
        Resources hostRes = new Resources(base.getAssets(), base.getDisplayMetrics(), base.getConfiguration()) {
            @Override public int getIdentifier(String name, String type, String pkg) {
                if (!"com.android.systemui".equals(pkg)) return super.getIdentifier(name, type, pkg);
                return switch (name) {
                    case "vivo_split_qs_status_icons_left" -> 0x123478;
                    case "vivo_split_qs_status_icons_right" -> 0x123479;
                    case "vivo_split_qs_status_icons_container" -> splitHeaderId;
                    case "vivo_split_qs_realbar_battery" -> splitBatteryId;
                    case "system_icons" -> hostId;
                    case "statusIcons" -> groupId;
                    case "vivo_wifi_signal_3" -> wifi;
                    case "vivo_wifi_signal_empty" -> R.drawable.vivo_wifi_signal_empty;
                    case "vivo_wifi_6_white" -> R.drawable.os_vivo_wifi_6_white;
                    case "vivo_wifi_unavailable" -> R.drawable.os_vivo_wifi_unavailable;
                    case "vivo_signal_strength_4" -> R.drawable.vivo_signal_strength_4;
                    case "vivo_signal_strength_4_combine" -> R.drawable.vivo_signal_strength_4_combine;
                    case "vivo_deputy_merge_wifi_signal_2" -> R.drawable.os_vivo_deputy_merge_wifi_signal_2;
                    case "vivo_double_wifi_signal_2" -> R.drawable.os_vivo_double_wifi_signal_2;
                    case "vivo_ic_4g_mobiledata" -> R.drawable.os_vivo_ic_4g_mobiledata;
                    case "vivo_ic_5g_mobiledata" -> R.drawable.os_vivo_ic_5g_mobiledata;
                    case "vivo_wifi_activity_in" -> R.drawable.os_vivo_wifi_activity_in;
                    default -> 0;
                };
            }
        };
        return new ContextWrapper(a) {
            @Override public String getPackageName() { return "com.android.systemui"; }
            @Override public Resources getResources() { return hostRes; }
        };
    }

    @Test public void splitHeaderColumnsAcceptSignalsWithoutTheLegacyWrapper() {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        Context context = sysUiContext(activity);
        StatusIconHosts hosts = new StatusIconHosts(context.getResources());
        FrameLayout column = new FrameLayout(context);
        HostImage signal = new HostImage(context);
        column.addView(signal);
        assertFalse(hosts.containsIcon(signal));
        for (String name : new String[]{"vivo_split_qs_status_icons_left", "vivo_split_qs_status_icons_right"}) {
            column.setId(context.getResources().getIdentifier(name, "id", "com.android.systemui"));
            assertTrue(hosts.containsIcon(signal));
        }
    }

    @Test public void preboundImageIsStyledOnlyInStatusBarRestoresOnDetachAndRebindsAfterReturning() {
        Activity a = Robolectric.buildActivity(Activity.class).setup().get();
        Context hostContext = sysUiContext(a);
        FrameLayout host = new FrameLayout(a), status = new FrameLayout(a), qs = new FrameLayout(a);
        host.setId(hostId);
        status.setId(groupId);
        host.addView(status);
        a.setContentView(host);
        HostImage image = new HostImage(hostContext);
        hooks.setStyles(Style.COLOR_OS, Style.SYSTEM, Style.SYSTEM);
        image.setImageResource(wifi);
        assertSame(image.original, image.getDrawable());
        status.addView(image);
        assertTrue(image.getDrawable() instanceof BitmapDrawable);
        hooks.setStyles(Style.SYSTEM, Style.SYSTEM, Style.SYSTEM);
        assertSame(image.original, image.getDrawable());
        hooks.setStyles(Style.COLOR_OS, Style.SYSTEM, Style.SYSTEM);
        assertTrue(image.getDrawable() instanceof BitmapDrawable);

        status.removeView(image);
        assertSame(image.original, image.getDrawable());
        status.addView(image);
        assertTrue(image.getDrawable() instanceof BitmapDrawable);
        Drawable independent = new ColorDrawable(Color.BLUE);
        image.setImageDrawable(independent);
        hooks.setStyles(Style.SYSTEM, Style.SYSTEM, Style.SYSTEM);
        assertSame(independent, image.getDrawable());

        // QS can use the same drawable ID in a different container.
        a.setContentView(qs);
        HostImage qsImage = new HostImage(hostContext);
        qs.addView(qsImage);
        hooks.setStyles(Style.COLOR_OS, Style.SYSTEM, Style.SYSTEM);
        qsImage.setImageResource(wifi);
        assertSame(qsImage.original, qsImage.getDrawable());
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void mixesRedrawnCellularWithOriginalColorWifiImagesIncludingBadgesAndActivity() {
        Activity a = Robolectric.buildActivity(Activity.class).setup().get();
        FrameLayout host = new FrameLayout(a), status = new FrameLayout(a);
        host.setId(hostId);
        status.setId(groupId);
        host.addView(status);
        a.setContentView(host);
        HostImage image = new HostImage(sysUiContext(a));
        status.addView(image);

        hooks.setStyles(Style.SYSTEM, Style.VIVO_REDRAW, Style.SYSTEM);
        image.setImageResource(wifi);
        assertSame(image.original, image.getDrawable());
        assertResource(a, image, R.drawable.vivo_signal_strength_4, R.drawable.redraw_vivo_signal_strength_4);
        assertResource(a, image, R.drawable.vivo_signal_strength_4_combine, R.drawable.redraw_vivo_signal_strength_4_combine);
        image.setImageResource(R.drawable.os_vivo_ic_5g_mobiledata);
        assertSame(image.original, ((android.graphics.drawable.InsetDrawable) image.getDrawable()).getDrawable());

        hooks.setStyles(Style.COLOR_OS, Style.VIVO_REDRAW, Style.SYSTEM);
        assertResource(a, image, wifi, R.drawable.os_vivo_wifi_signal_3);
        assertResource(a, image, R.drawable.os_vivo_deputy_merge_wifi_signal_2, R.drawable.os_vivo_deputy_merge_wifi_signal_2);
        assertResource(a, image, R.drawable.os_vivo_double_wifi_signal_2, R.drawable.os_vivo_double_wifi_signal_2);
        assertResource(a, image, R.drawable.os_vivo_wifi_activity_in, R.drawable.os_vivo_wifi_activity_in);
        assertResource(a, image, R.drawable.os_vivo_wifi_6_white, R.drawable.os_vivo_wifi_6_white);
        assertResource(a, image, R.drawable.os_vivo_wifi_unavailable, R.drawable.os_vivo_wifi_unavailable);
        image.setImageResource(R.drawable.vivo_wifi_signal_empty);
        assertSame(image.original, image.getDrawable());

        image.setImageResource(wifi);
        hooks.setStyles(Style.SYSTEM, Style.SYSTEM, Style.SYSTEM);
        assertSame(image.original, image.getDrawable());
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void redrawsWifiBodyAndActivityAndRestoresStock() {
        Activity a = Robolectric.buildActivity(Activity.class).setup().get();
        FrameLayout host = new FrameLayout(a), group = new FrameLayout(a);
        host.setId(hostId);
        group.setId(groupId);
        host.addView(group);
        a.setContentView(host);
        HostImage wifiImage = new HostImage(sysUiContext(a));
        group.addView(wifiImage);

        hooks.setStyles(Style.COLOR_REDRAW, Style.SYSTEM, Style.SYSTEM);
        assertResource(a, wifiImage, wifi, R.drawable.color_redraw_vivo_wifi_signal_3);
        assertResource(a, wifiImage, R.drawable.vivo_wifi_signal_empty, R.drawable.color_redraw_vivo_wifi_signal_empty);
        assertResource(a, wifiImage, R.drawable.os_vivo_double_wifi_signal_2, R.drawable.color_redraw_vivo_double_wifi_signal_2);
        assertResource(a, wifiImage, R.drawable.os_vivo_deputy_merge_wifi_signal_2, R.drawable.color_redraw_vivo_wifi_signal_2);
        wifiImage.setImageResource(R.drawable.os_vivo_wifi_unavailable);
        assertSame(wifiImage.original, wifiImage.getDrawable());
        wifiImage.setImageResource(R.drawable.os_vivo_wifi_6_white);
        assertSame(wifiImage.original, wifiImage.getDrawable());
        assertResource(a, wifiImage, R.drawable.os_vivo_wifi_activity_in, R.drawable.redraw_vivo_wifi_activity_in);

        hooks.setStyles(Style.COLOR_OS, Style.VIVO_REDRAW, Style.SYSTEM);
        assertTrue(render(a.getDrawable(R.drawable.os_vivo_wifi_activity_in)).sameAs(render(wifiImage.getDrawable())));
        hooks.setStyles(Style.SYSTEM, Style.SYSTEM, Style.SYSTEM);
        assertSame(wifiImage.original, wifiImage.getDrawable());
    }

    @Test public void xmlActivityRestoresTheOriginalDrawableAndRespectsExternalReplacement() {
        Activity a = Robolectric.buildActivity(Activity.class).setup().get();
        FrameLayout host = new FrameLayout(a), status = new FrameLayout(a);
        host.setId(hostId);
        status.setId(groupId);
        host.addView(status);
        a.setContentView(host);
        HostImage image = new HostImage(sysUiContext(a));
        status.addView(image);
        Drawable original = a.getDrawable(R.drawable.status_preview_vivo_wifi_activity_inout);
        image.setImageDrawable(original);
        hooks.bindXmlArrow(image, R.drawable.os_vivo_wifi_activity_in);
        hooks.setStyles(Style.COLOR_REDRAW, Style.SYSTEM, Style.SYSTEM);
        assertNotSame(original, image.getDrawable());
        hooks.setStyles(Style.SYSTEM, Style.SYSTEM, Style.SYSTEM);
        assertSame(original, image.getDrawable());
        hooks.setStyles(Style.COLOR_REDRAW, Style.SYSTEM, Style.SYSTEM);
        Drawable external = new ColorDrawable(Color.BLUE);
        image.setImageDrawable(external);
        hooks.setStyles(Style.SYSTEM, Style.SYSTEM, Style.SYSTEM);
        assertSame(external, image.getDrawable());
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void splitHeaderStylesBothNetworkBranchesAndRestoresAfterReparenting() {
        Activity a = Robolectric.buildActivity(Activity.class).setup().get();
        Context ctx = sysUiContext(a);
        FrameLayout panel = new FrameLayout(a), header = new FrameLayout(a), tile = new FrameLayout(a);
        header.setId(splitHeaderId);
        panel.addView(header);
        panel.addView(tile);
        a.setContentView(panel);
        FrameLayout carrierRow = new FrameLayout(a), iconRow = new FrameLayout(a);
        header.addView(carrierRow);
        header.addView(iconRow);
        HostImage signal = new HostImage(ctx), wireless = new HostImage(ctx);
        carrierRow.addView(signal);
        iconRow.addView(wireless);
        hooks.setStyles(Style.COLOR_REDRAW, Style.VIVO_REDRAW, Style.SYSTEM);
        assertResource(a, signal, R.drawable.vivo_signal_strength_4, R.drawable.redraw_vivo_signal_strength_4);
        assertResource(a, wireless, wifi, R.drawable.color_redraw_vivo_wifi_signal_3);
        StatusIconHosts hosts = new StatusIconHosts(ctx.getResources());
        FrameLayout meter = new FrameLayout(a);
        meter.setId(splitBatteryId);
        iconRow.addView(meter);
        assertTrue(hosts.isBattery(meter));
        iconRow.removeView(meter);
        tile.addView(meter);
        assertFalse(hosts.isBattery(meter));
        carrierRow.removeView(signal);
        tile.addView(signal);
        assertSame(signal.original, signal.getDrawable());
        hooks.setStyles(Style.SYSTEM, Style.SYSTEM, Style.SYSTEM);
        assertSame(wireless.original, wireless.getDrawable());
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void redrawNetworkBadgesInvalidateTheHostOnEveryTintChange() {
        Activity a = Robolectric.buildActivity(Activity.class).setup().get();
        FrameLayout host = new FrameLayout(a), group = new FrameLayout(a);
        host.setId(hostId);
        group.setId(groupId);
        host.addView(group);
        a.setContentView(host);
        HostImage badge = new HostImage(sysUiContext(a));
        group.addView(badge);
        hooks.setStyles(Style.SYSTEM, Style.VIVO_REDRAW, Style.SYSTEM);
        for (int id : new int[]{R.drawable.os_vivo_ic_4g_mobiledata, R.drawable.os_vivo_ic_5g_mobiledata}) {
            badge.setImageTintList(null);
            badge.setImageResource(id);
            assertSame(badge.getDrawable(), badge.original.getCallback());
            for (int color : new int[]{Color.BLACK, Color.WHITE, Color.BLACK}) {
                badge.redrawRequests = 0;
                badge.setImageTintList(android.content.res.ColorStateList.valueOf(color));
                assertTrue("Tint change must invalidate the attached badge", badge.redrawRequests > 0);
                Bitmap bitmap = render(badge.getDrawable());
                int[] pixels = new int[bitmap.getWidth() * bitmap.getHeight()];
                bitmap.getPixels(pixels, 0, bitmap.getWidth(), 0, 0, bitmap.getWidth(), bitmap.getHeight());
                assertTrue(java.util.Arrays.stream(pixels).anyMatch(pixel -> pixel == color));
            }
        }
        hooks.setStyles(Style.SYSTEM, Style.SYSTEM, Style.SYSTEM);
        assertSame(badge.original, badge.getDrawable());
        assertSame(badge, badge.original.getCallback());
    }

    private static void assertResource(Activity activity, HostImage image, int id, int moduleDrawable) {
        image.setImageResource(id);
        Drawable expected = activity.getDrawable(moduleDrawable);
        assertEquals(expected.getIntrinsicWidth(), image.getDrawable().getIntrinsicWidth());
        assertEquals(expected.getIntrinsicHeight(), image.getDrawable().getIntrinsicHeight());
        assertTrue(render(expected).sameAs(render(image.getDrawable())));
    }

    private static Bitmap render(Drawable drawable) {
        Bitmap image = Bitmap.createBitmap(90, 70, Bitmap.Config.ARGB_8888);
        drawable.setBounds(0, 0, image.getWidth(), image.getHeight());
        drawable.draw(new Canvas(image));
        return image;
    }
}
