package com.aritxonly.myhypermodifier;

import android.app.Application;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.widget.ImageView;
import android.view.View;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, application = Application.class)
public class MaterialBatteryTest {
    private final MaterialBattery battery = new MaterialBattery();

    private View stockIcon(float height) {
        View icon = new View(RuntimeEnvironment.getApplication());
        icon.setScaleX(.85f);
        icon.setScaleY(height);
        return icon;
    }

    @Test public void changesOnlyStatusBatteryHeightRelativeToItsOwnStockValue() {
        View phone = stockIcon(.8f);
        View keyguard = stockIcon(1f);
        View quickSettings = stockIcon(1f);
        battery.track(phone, true);
        battery.setStockHeightPercent(95);
        battery.track(keyguard, true);
        battery.track(quickSettings, false);
        battery.track(phone, true);
        assertEquals(.76f, phone.getScaleY(), .0001f);
        assertEquals(.85f, phone.getScaleX(), .0001f);
        assertEquals(.95f, keyguard.getScaleY(), .0001f);
        assertEquals(1f, quickSettings.getScaleY(), 0f);

        battery.setStockHeightPercent(110);
        assertEquals(.88f, phone.getScaleY(), .0001f);
        battery.setStockHeightPercent(100);
        assertEquals(.8f, phone.getScaleY(), 0f);
        assertEquals(1f, keyguard.getScaleY(), 0f);
    }

    @Test public void rebasesOnExternalChangesAndReleasesIconOnDetach() {
        View icon = stockIcon(1f);
        battery.setStockHeightPercent(95);
        battery.track(icon, true);
        icon.setScaleY(.8f);
        battery.setStockHeightPercent(90);
        assertEquals(.72f, icon.getScaleY(), .0001f);

        battery.untrack(icon);
        assertEquals(.8f, icon.getScaleY(), 0f);
        battery.setStockHeightPercent(80);
        assertEquals(.8f, icon.getScaleY(), 0f);
        battery.track(icon, true);
        icon.setScaleY(.9f);
        battery.setStockHeightPercent(100);
        assertEquals(.9f, icon.getScaleY(), 0f);
    }

    public static final class OemBatteryView extends ImageView {
        public final Drawable mNormalBatteryIcon = shell();
        public final Drawable mFullBatteryIcon = shell();

        OemBatteryView() {
            super(RuntimeEnvironment.getApplication());
            setScaleType(ScaleType.FIT_XY);
            layout(0, 0, 70, 40);
        }

        private static Drawable shell() {
            GradientDrawable d = new GradientDrawable();
            d.setColor(Color.WHITE);
            d.setSize(70, 40);
            return d;
        }
    }

    @Test public void cornersFollowTheLiveStockShellIncludingChargingAndFull() throws Exception {
        OemBatteryView view = new OemBatteryView();
        MaterialBattery.ShellFields fields = new MaterialBattery.ShellFields(OemBatteryView.class, false);
        Canvas canvas = new Canvas(Bitmap.createBitmap(70, 40, Bitmap.Config.ARGB_8888));
        battery.setStockCornerPercent(50);
        view.setImageDrawable(view.mNormalBatteryIcon);
        battery.track(view, false);
        assertEquals(0, battery.clipStock(canvas, view, fields)); // Other meters, including QS.
        battery.track(view, true);
        int save = battery.clipStock(canvas, view, fields);
        assertTrue(save > 0);
        canvas.restoreToCount(save);

        Drawable badge = OemBatteryView.shell();
        LayerDrawable charged = new LayerDrawable(new Drawable[]{badge, view.mFullBatteryIcon});
        view.setImageDrawable(charged);
        save = battery.clipStock(canvas, view, fields);
        assertTrue(save > 0);
        canvas.restoreToCount(save);
        assertEquals(badge, charged.getDrawable(0));
        view.setImageDrawable(OemBatteryView.shell()); // A theme or a different module supplied its own artwork.
        assertEquals(0, battery.clipStock(canvas, view, fields));
        view.setImageDrawable(view.mNormalBatteryIcon);
        battery.setStockCornerPercent(0);
        assertEquals(0, battery.clipStock(canvas, view, fields));
        battery.setStockCornerPercent(50);
        battery.untrack(view);
        assertEquals(0, battery.clipStock(canvas, view, fields));
    }
}
