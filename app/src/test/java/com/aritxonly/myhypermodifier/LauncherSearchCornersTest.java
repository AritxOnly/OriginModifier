package com.aritxonly.myhypermodifier;

import android.app.Application;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.View;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, application = Application.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class LauncherSearchCornersTest {
    @Test public void searchUsesItsOwnBoundsForTheThirtyTwoDpSetting() {
        View view = new View(RuntimeEnvironment.getApplication());
        var search = new LauncherSearchCorners(null, null, null);
        search.update(32f * 2.5f);
        view.layout(0, 0, 300, 70);
        assertEquals(35f, search.localRadius(view), 0f);
        view.layout(0, 0, 44, 70);
        assertEquals(22f, search.localRadius(view), 0f);
        view.layout(0, 0, 300, 225);
        assertEquals(80f, search.localRadius(view), 0f);
        search.update(6.25f);
        assertEquals(6.25f, search.localRadius(view), 0f);
        search.update(0f);
        assertEquals(0f, search.localRadius(view), 0f);
    }

    @Test public void animatedWidthsReuseNativeCapsAndCoverTheWholeCenter() {
        int[] calls = {0};
        var clip = new LauncherSearchCorners.SearchClip((l,t,r,b) -> {
            calls[0]++;
            Path path = new Path();
            path.moveTo(0f, 9f);
            path.lineTo(9f, 0f);
            path.lineTo(r - 9f, 0f);
            path.lineTo(r, 9f);
            path.lineTo(r, b - 9f);
            path.lineTo(r - 9f, b);
            path.lineTo(9f, b);
            path.lineTo(0f, b - 9f);
            path.close();
            return path;
        });
        clip.setRadius(9f);
        clip.prepare(32f);
        for (int width : new int[]{32, 80, 67, 67}) {
            clip.reset();
            clip.addRoundRect(new RectF(2, 3, 2 + width, 35), 9f, 9f, Path.Direction.CW);
            var frame = draw(clip);
            assertEquals(0, Color.alpha(frame.getPixel(2,3)));
            assertEquals(255, Color.alpha(frame.getPixel(2,13)));
            assertEquals(0, Color.alpha(frame.getPixel(1 + width,3)));
            for (int x=11; x<2+width-9; x++) {
                assertEquals(255, Color.alpha(frame.getPixel(x, 4)));
                assertEquals(255, Color.alpha(frame.getPixel(x, 33)));
            }
        }
        assertEquals(1, calls[0]);
        clip.setRadius(6.5f);
        clip.prepare(32f);
        clip.reset();
        clip.addRoundRect(new RectF(2, 3, 69, 35), 6.5f, 6.5f, Path.Direction.CW);
        assertEquals(2, calls[0]);
    }

    @Test public void missingCurveKeepsAndroidRadiusAndBounds() {
        var clip = new LauncherSearchCorners.SearchClip((l,t,r,b) -> null);
        clip.setRadius(7.5f);
        clip.prepare(27f);
        RectF bounds = new RectF(3, 1, 80, 28);
        clip.addRoundRect(bounds, 7.5f, 7.5f, Path.Direction.CW);
        Path expected = new Path();
        expected.addRoundRect(bounds, 7.5f, 7.5f, Path.Direction.CW);
        assertTrue(draw(expected).sameAs(draw(clip)));
    }

    private static Bitmap draw(Path path) {
        var bitmap = Bitmap.createBitmap(90, 40, Bitmap.Config.ARGB_8888);
        new Canvas(bitmap).drawPath(path, new Paint(Paint.ANTI_ALIAS_FLAG));
        return bitmap;
    }
}
