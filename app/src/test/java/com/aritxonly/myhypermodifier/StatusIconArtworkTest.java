package com.aritxonly.myhypermodifier;

import android.app.Application;
import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import static com.aritxonly.myhypermodifier.StatusIconConfig.Kind;
import static com.aritxonly.myhypermodifier.StatusIconConfig.Style;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, application = Application.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class StatusIconArtworkTest {
    @Test public void frameBoundariesFollowVivoLevelList() {
        assertEquals(0, ColorBatteryFrame.frameIndex(-10));
        for (int i = 0; i < 20; i++) {
            assertEquals(i, ColorBatteryFrame.frameIndex(i * 5 + 1));
            assertEquals(i, ColorBatteryFrame.frameIndex(i * 5 + 5));
        }
        assertEquals(19, ColorBatteryFrame.frameIndex(150));
    }

    private static Bitmap render(Drawable drawable, int w, int h) {
        assertNotNull(drawable);
        Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        drawable.setBounds(0, 0, w, h);
        drawable.draw(new Canvas(b));
        return b;
    }

    private static Rect inkBounds(Bitmap bitmap, int endX) {
        Rect bounds = new Rect(bitmap.getWidth(), bitmap.getHeight(), 0, 0);
        for (int y = 0; y < bitmap.getHeight(); y++) {
            for (int x = 0; x < endX; x++) {
                if (Color.alpha(bitmap.getPixel(x, y)) < 128) continue;
                bounds.left = Math.min(bounds.left, x);
                bounds.top = Math.min(bounds.top, y);
                bounds.right = Math.max(bounds.right, x + 1);
                bounds.bottom = Math.max(bounds.bottom, y + 1);
            }
        }
        assertFalse(bounds.isEmpty());
        return bounds;
    }

    @Test @Config(qualifiers = "520dpi")
    public void chargingSampleKeepsTheFullStockBodyAndExternalBolt() {
        Application app = RuntimeEnvironment.getApplication();
        Drawable stock = StatusIconArtwork.preview(app, Kind.BATTERY, Style.SYSTEM, 54, false, false);
        StatusIconArtwork.BatterySample charging = (StatusIconArtwork.BatterySample)
                StatusIconArtwork.preview(app, Kind.BATTERY, Style.SYSTEM, 54, true, false);
        int height = Math.round(stock.getIntrinsicHeight() * .95f);
        int width = charging.getIntrinsicWidth();
        assertEquals(69, stock.getIntrinsicWidth(), 1);
        assertEquals(37, height, 1);
        charging.setBounds(0, 0, width, height);
        Bitmap sample = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        charging.draw(new Canvas(sample), 10);
        assertEquals(stock.getIntrinsicWidth(), charging.shell.getBounds().width());
        Rect bolt = charging.bolt.getBounds();
        assertEquals(10, bolt.left - stock.getIntrinsicWidth(), 1);
        assertEquals(31, bolt.height(), 1);
        assertTrue(inkBounds(Bitmap.createBitmap(sample, bolt.left, 0, bolt.width(), height), bolt.width()).width() > 0);
        Bitmap rounded = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        charging.draw(new Canvas(rounded), 100);
        assertFalse(sample.sameAs(rounded));
        for (int x = stock.getIntrinsicWidth(); x < width; x++) {
            for (int y = 0; y < height; y++) assertEquals(sample.getPixel(x, y), rounded.getPixel(x, y));
        }
    }

    @Test public void mobileRedrawWidensTheSlotAndKeepsTallerBars() {
        Application app = RuntimeEnvironment.getApplication();
        Drawable original = StatusIconArtwork.preview(app, Kind.MOBILE, Style.SYSTEM, 4, false, false);
        Drawable redraw = StatusIconArtwork.preview(app, Kind.MOBILE, Style.VIVO_REDRAW, 4, false, false);
        assertTrue(redraw.getIntrinsicWidth() > original.getIntrinsicWidth());
        Bitmap before = render(original, 148, 120);
        Bitmap after = render(redraw, 168, 128);
        Rect stock = inkBounds(before, 148);
        Rect revised = inkBounds(after, 168);
        assertTrue(revised.width() > stock.width());
        assertTrue(revised.height() > stock.height());
        assertTrue(inkBounds(after, 45).height() > inkBounds(before, 37).height());
    }

    @Test public void regularAndDualSimBarsIncreaseInEqualSteps() {
        Application app = RuntimeEnvironment.getApplication();
        int[] ids = {R.drawable.redraw_vivo_signal_strength_4, R.drawable.redraw_vivo_signal_strength_4_combine};
        for (int i = 0; i < ids.length; i++) {
            Bitmap bars = render(app.getDrawable(ids[i]), i == 0 ? 315 : 295, i == 0 ? 255 : 268);
            int previous = 0;
            for (int column = 0; column < 4; column++) {
                int center = (i == 0 ? 63 : 46) + column * 73;
                int top = 0;
                while (top < bars.getHeight() && Color.alpha(bars.getPixel(center, top)) < 128) top++;
                if (column > 0) assertEquals(41, previous - top, 1);
                previous = top;
            }
        }
    }

    @Test public void trafficSamplesKeepSlotSizeWhenArrowsAreHidden() {
        Application app = RuntimeEnvironment.getApplication();
        for (Kind kind : java.util.List.of(Kind.MOBILE, Kind.WIFI)) {
            Style style = kind == Kind.WIFI ? Style.COLOR_REDRAW : Style.VIVO_REDRAW;
            Bitmap[] results = new Bitmap[2];
            int width = 0, height = 0;
            for (int i = 0; i < results.length; i++) {
                Drawable glyph = StatusIconArtwork.preview(app, kind, style, 4, false, false);
                Drawable sample = NetworkSample.create(app, kind, style, glyph, false, i == 1, false);
                if (i == 0) {
                    width = sample.getIntrinsicWidth();
                    height = sample.getIntrinsicHeight();
                }
                assertEquals(width, sample.getIntrinsicWidth());
                assertEquals(height, sample.getIntrinsicHeight());
                results[i] = render(sample, width * 3, height * 3);
            }
            assertFalse(kind.toString(), results[0].sameAs(results[1]));
        }
    }

    @Test public void colorWifiUsesTheFullThemeCanvasAtEachLevelAndTheOemEmptyState() {
        Application app = RuntimeEnvironment.getApplication();
        int[] levels = {R.drawable.os_vivo_wifi_signal_0, R.drawable.os_vivo_wifi_signal_1,
                R.drawable.os_vivo_wifi_signal_2, R.drawable.os_vivo_wifi_signal_3};
        for (boolean darkInk : new boolean[]{false, true}) {
            for (int i = 0; i < levels.length; i++) {
                Drawable expected = app.getDrawable(levels[i]).mutate();
                expected.setTint(darkInk ? Color.BLACK : Color.WHITE);
                Drawable preview = StatusIconArtwork.preview(app, Kind.WIFI, Style.COLOR_OS, i + 1, false, darkInk);
                assertEquals(expected.getIntrinsicWidth(), preview.getIntrinsicWidth());
                assertEquals(expected.getIntrinsicHeight(), preview.getIntrinsicHeight());
                assertTrue(render(expected, 58, 36).sameAs(render(preview, 58, 36)));
            }
            Drawable empty = StatusIconArtwork.preview(app, Kind.WIFI, Style.COLOR_OS, 0, false, darkInk);
            Drawable nativeEmpty = StatusIconArtwork.preview(app, Kind.WIFI, Style.SYSTEM, 0, false, darkInk);
            assertTrue(render(nativeEmpty, 58, 36).sameAs(render(empty, 58, 36)));
            Drawable weak = StatusIconArtwork.preview(app, Kind.WIFI, Style.COLOR_OS, 1, false, darkInk);
            assertFalse(render(empty, 58, 36).sameAs(render(weak, 58, 36)));
        }
    }

    @Test public void externalPercentLeavesThemeFrameIntactAndChargingSelectsItsOwnArtwork() {
        Resources res = RuntimeEnvironment.getApplication().getResources();
        ColorBatteryFrame frame = new ColorBatteryFrame(res);
        int[] states = {1, 2, 4, 5, 6};
        int[] sheets = {R.drawable.os_battery_white, R.drawable.os_battery_charge_white,
                R.drawable.os_save_mode_battery_charge_white, R.drawable.os_battery_engine_charge_white,
                R.drawable.os_battery_flash_charge_white};
        for (int i = 0; i < states.length; i++) {
            boolean charging = i != 0;
            frame.update(73, states[i], charging, false, false);
            int width = charging ? 103 : 79;
            assertEquals(width, frame.getIntrinsicWidth());
            Bitmap actual = render(frame, width, 36);
            Bitmap sheet = ((BitmapDrawable) res.getDrawable(sheets[i], null)).getBitmap();
            assertTrue(actual.sameAs(Bitmap.createBitmap(sheet, 0, 14 * 36, width, 36)));
        }
        frame.update(73, 1, false, false, true);
        Bitmap dark = render(frame, 79, 36);
        frame.update(73, 1, false, true, true);
        assertFalse(dark.sameAs(render(frame, 79, 36)));
        frame.update(73, 1, false, false, false);
        assertFalse(dark.sameAs(render(frame, 79, 36)));
    }

    @Test public void stylePreviewsUseDifferentAndStatefulArtwork() {
        Application app = RuntimeEnvironment.getApplication();
        for (Kind kind : Kind.values()) {
            int level = kind == Kind.BATTERY ? 73 : 4;
            java.util.List<Bitmap> artwork = new java.util.ArrayList<>();
            for (Style style : StatusIconConfig.stylesFor(kind)) {
                Drawable sample = StatusIconArtwork.preview(app, kind, style, level, false, false);
                Bitmap normal = render(sample, 80, 36);
                for (Bitmap previous : artwork) assertFalse(kind + " / " + style, normal.sameAs(previous));
                artwork.add(normal);
                Bitmap dark = render(StatusIconArtwork.preview(app, kind, style, level, false, true), 80, 36);
                assertFalse(kind + " / " + style + " palette", normal.sameAs(dark));
                if (kind != Kind.OTHER) {
                    Bitmap low = render(StatusIconArtwork.preview(app, kind, style, 1, false, false), 80, 36);
                    assertFalse(kind + " / " + style + " level", normal.sameAs(low));
                }
                if (kind == Kind.BATTERY) {
                    Bitmap charged = render(StatusIconArtwork.preview(app, kind, style, level, true, false), 80, 36);
                    assertFalse(style + " charging", normal.sameAs(charged));
                }
            }
        }
    }
}
