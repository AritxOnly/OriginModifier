package com.aritxonly.myhypermodifier;

import android.app.Application;
import android.content.res.Resources;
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
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, qualifiers = "xxhdpi", application = Application.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class MobileRedrawActivityTest {
    private static Bitmap render(Drawable drawable) {
        Bitmap bitmap = Bitmap.createBitmap(drawable.getIntrinsicWidth(), drawable.getIntrinsicHeight(),
                Bitmap.Config.ARGB_8888);
        drawable.setBounds(0, 0, bitmap.getWidth(), bitmap.getHeight());
        drawable.draw(new Canvas(bitmap));
        return bitmap;
    }

    @Test public void bottomInsetPreservesAllTintedArrowPixelsAtNaturalSize() {
        Resources res = RuntimeEnvironment.getApplication().getResources();
        Drawable original = res.getDrawable(R.drawable.os_vivo_data_activity_out, null).mutate();
        original.setTint(Color.CYAN);
        original.setAlpha(197);
        Bitmap before = render(original);
        Drawable positioned = MobileRedrawActivity.wrap(original, res);
        assertSame(positioned, MobileRedrawActivity.wrap(positioned, res));
        Bitmap after = render(positioned);
        int extra = Math.round(res.getDisplayMetrics().density * MobileRedrawActivity.BOTTOM_INSET_DP);
        assertEquals(before.getWidth(), after.getWidth());
        assertEquals(before.getHeight() + extra, after.getHeight());
        assertTrue(before.sameAs(Bitmap.createBitmap(after, 0, 0, before.getWidth(), before.getHeight())));
        for (int y = before.getHeight(); y < after.getHeight(); y++) {
            for (int x = 0; x < after.getWidth(); x++) assertEquals(0, Color.alpha(after.getPixel(x, y)));
        }
        positioned.setAlpha(92);
        assertEquals(92, original.getAlpha());
    }

    @Test @Config(qualifiers = "520dpi") public void widenedSignalLeavesSpaceForTheLongOemNetworkTypeWithArrowsHidden() {
        assertSignalClearance(R.drawable.redraw_vivo_signal_strength_4, 17.64f, 14.28f, 11.663f, 4.5f);
        assertSignalClearance(R.drawable.redraw_vivo_signal_strength_4_combine, 16.52f, 15.008f, 12.65f, 4.6f);
    }

    private static void assertSignalClearance(int id, float width, float height, float badgeWidth, float badgeHeight) {
        Resources res = RuntimeEnvironment.getApplication().getResources();
        Drawable drawable = res.getDrawable(id, null);
        float density = res.getDisplayMetrics().density;
        assertEquals(Math.round(width * density), drawable.getIntrinsicWidth());
        assertEquals(Math.round(height * density), drawable.getIntrinsicHeight());
        Bitmap bars = render(drawable);
        Drawable badge = new android.graphics.drawable.ShapeDrawable();
        ((android.graphics.drawable.ShapeDrawable) badge).setIntrinsicWidth(Math.round(badgeWidth * density));
        ((android.graphics.drawable.ShapeDrawable) badge).setIntrinsicHeight(Math.round(badgeHeight * density));
        Drawable positioned = MaterialStatusIcons.insetType(badge, res, true, true);
        int right = positioned.getIntrinsicWidth(), bottom = positioned.getIntrinsicHeight();
        int targetHeight = Math.round(5f * density);
        assertEquals(targetHeight + Math.round(1.0304f * density), bottom);
        assertEquals(targetHeight * badgeWidth / badgeHeight, right, 2f);
        // The OEM row stays end-aligned within its reserved width when arrows disappear.
        int rowWidth = Math.round(3.36f * density) + Math.round(17.64f * density);
        int barOffset = rowWidth - bars.getWidth();
        for (int y = 0; y < bottom - Math.round(.3f * density); y++) {
            for (int x = 0; x < right - barOffset; x++) assertEquals(0, Color.alpha(bars.getPixel(x, y)));
        }
    }
}
