package com.aritxonly.myhypermodifier;

import android.app.Application;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.drawable.Drawable;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import static com.aritxonly.myhypermodifier.StatusIconConfig.Kind.WIFI;
import static com.aritxonly.myhypermodifier.StatusIconConfig.Style.COLOR_REDRAW;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, application = Application.class, qualifiers = "xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class ColorRedrawWifiTest {
    private static Bitmap render(Drawable d) {
        assertNotNull(d);
        assertEquals(57, d.getIntrinsicWidth());
        assertEquals(40, d.getIntrinsicHeight());
        Bitmap result = Bitmap.createBitmap(57, 40, Bitmap.Config.ARGB_8888);
        d.setBounds(0, 0, 57, 40);
        d.draw(new Canvas(result));
        return result;
    }

    @Test public void previewMatchesMountedVectorsAtAllStrengthsAndInBothPalettes() {
        Application app = RuntimeEnvironment.getApplication();
        int[] ids = {R.drawable.color_redraw_vivo_wifi_signal_empty, R.drawable.color_redraw_vivo_wifi_signal_0,
                R.drawable.color_redraw_vivo_wifi_signal_1, R.drawable.color_redraw_vivo_wifi_signal_2,
                R.drawable.color_redraw_vivo_wifi_signal_3};
        for (boolean darkInk : new boolean[]{false, true}) {
            int previousInk = 0;
            for (int level = 0; level < ids.length; level++) {
                Drawable expected = app.getDrawable(ids[level]).mutate();
                expected.setTint(darkInk ? Color.BLACK : Color.WHITE);
                Bitmap actual = render(StatusIconArtwork.preview(app, WIFI, COLOR_REDRAW, level, false, darkInk));
                assertTrue(render(expected).sameAs(actual));
                int totalInk = 0;
                for (int y = 0; y < 40; y++) {
                    for (int x = 0; x < 57; x++) totalInk += Color.alpha(actual.getPixel(x, y));
                }
                assertTrue("brightness must increase at level " + level, totalInk > previousInk);
                previousInk = totalInk;
            }
        }
    }

    @Test public void mobileIsSlightlyNarrowerThanWifi() {
        Application app = RuntimeEnvironment.getApplication();
        int[] mobile = {R.drawable.redraw_vivo_signal_strength_4, R.drawable.redraw_vivo_signal_strength_4_combine};
        int[] wifi = {R.drawable.color_redraw_vivo_wifi_signal_3, R.drawable.color_redraw_vivo_double_wifi_signal_3};
        for (int i = 0; i < mobile.length; i++) {
            Drawable bars = app.getDrawable(mobile[i]);
            Bitmap mask = Bitmap.createBitmap(bars.getIntrinsicWidth(), bars.getIntrinsicHeight(), Bitmap.Config.ARGB_8888);
            bars.setBounds(0, 0, mask.getWidth(), mask.getHeight());
            bars.draw(new Canvas(mask));
            assertEquals(3, visibleWidth(render(app.getDrawable(wifi[i]))) - visibleWidth(mask), 1);
        }
    }

    private static int visibleWidth(Bitmap image) {
        int left = image.getWidth(), right = -1;
        for (int x = 0; x < image.getWidth(); x++) {
            for (int y = 0; y < image.getHeight(); y++) {
                if (Color.alpha(image.getPixel(x, y)) < 128) continue;
                left = Math.min(left, x);
                right = Math.max(right, x);
                break;
            }
        }
        return right - left + 1;
    }
}
