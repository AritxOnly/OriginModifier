package com.aritxonly.myhypermodifier;

import android.app.Application;
import android.app.Notification;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.os.Bundle;
import android.os.Process;
import android.os.ResultReceiver;
import android.service.notification.StatusBarNotification;
import android.widget.ImageView;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import static org.junit.Assert.*;
import org.robolectric.shadows.ShadowLooper;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, application = SharedLauncherIconsTest.TestApp.class)
public class SharedLauncherIconsTest {
    public static class TestApp extends Application {
        final LinkedBlockingQueue<Intent> reads = new LinkedBlockingQueue<>();
        @Override public void sendBroadcast(Intent intent) { reads.add(intent); }
        ResultReceiver next() throws Exception {
            Intent i = reads.poll(3, TimeUnit.SECONDS);
            assertNotNull(i);
            return i.getParcelableExtra("reply", ResultReceiver.class);
        }
    }

    private static StatusBarNotification row(String pkg) {
        return new StatusBarNotification(pkg, pkg, 1, null, Process.myUid(), 0, 0,
                new Notification(), Process.myUserHandle(), 1L);
    }

    private static void reply(ResultReceiver receiver, Bitmap art) {
        Bundle bundle = new Bundle();
        bundle.putParcelable("bitmap", art);
        receiver.send(0, bundle);
        ShadowLooper.idleMainLooper();
    }

    @Test public void lateResponsesCannotReplaceReboundRowsAndDisablingRestoresOriginal() throws Exception {
        TestApp app = (TestApp) RuntimeEnvironment.getApplication();
        var icons = new SharedLauncherIcons(null, getClass().getClassLoader());
        icons.notifications(app);
        ImageView view = new ImageView(app);
        ColorDrawable stock = new ColorDrawable(0xff4477aa);
        view.setImageDrawable(stock);
        icons.update(new SharedLauncherIcons.Style(16f, -1));
        icons.bindNotification(view, row("first.app"));
        ResultReceiver first = app.next();
        icons.bindNotification(view, row("second.app"));
        ResultReceiver second = app.next();
        Bitmap art = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888);
        reply(first, art);
        assertSame(stock, view.getDrawable());
        reply(second, art);
        assertSame(art, ((SharedLauncherIcons.Artwork)view.getDrawable()).getBitmap());
        icons.update(SharedLauncherIcons.Style.OFF);
        assertSame(stock, view.getDrawable());
        icons.update(new SharedLauncherIcons.Style(-1f, 30));
        ResultReceiver old = app.next();
        icons.update(SharedLauncherIcons.Style.OFF);
        reply(old, art);
        assertSame(stock, view.getDrawable());
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void taskArtworkCentersAndScalesAgainWhenQuickstepResizesItsView() {
        var view = new ImageView(RuntimeEnvironment.getApplication());
        var stock = new ColorDrawable(Color.BLACK);
        Bitmap bitmap = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888);
        bitmap.eraseColor(Color.WHITE);
        var task = new SharedLauncherIcons.TaskArtwork(view, bitmap, stock);
        Bitmap output = Bitmap.createBitmap(112, 96, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(output);

        task.setBounds(0, 0, 80, 80);
        task.draw(canvas);
        assertEquals(Color.TRANSPARENT, output.getPixel(4, 40));
        assertEquals(Color.WHITE, output.getPixel(5, 40));
        assertEquals(Color.WHITE, output.getPixel(74, 40));
        assertEquals(Color.TRANSPARENT, output.getPixel(75, 40));

        output.eraseColor(Color.TRANSPARENT);
        task.setBounds(8, 16, 104, 80);
        task.draw(canvas);
        assertEquals(Color.TRANSPARENT, output.getPixel(27, 48));
        assertEquals(Color.WHITE, output.getPixel(28, 20));
        assertEquals(Color.WHITE, output.getPixel(83, 75));
        assertEquals(Color.TRANSPARENT, output.getPixel(84, 48));
        assertSame(bitmap, task.getBitmap());

        var notification = new SharedLauncherIcons.Artwork(view, bitmap, stock);
        notification.setBounds(0, 0, 80, 80);
        notification.draw(canvas);
        assertEquals(Color.WHITE, output.getPixel(0, 0));
        assertEquals(Color.WHITE, output.getPixel(79, 79));
    }

    @Test public void twoViewsOfOnePackageShareOneReadAndKeepSeparateOriginals() throws Exception {
        TestApp app = (TestApp) RuntimeEnvironment.getApplication();
        var icons = new SharedLauncherIcons(null, getClass().getClassLoader());
        icons.notifications(app);
        icons.update(new SharedLauncherIcons.Style(0f, -1));
        var a = new ImageView(app);
        var b = new ImageView(app);
        var first = new ColorDrawable(7);
        var second = new ColorDrawable(9);
        a.setImageDrawable(first);
        b.setImageDrawable(second);
        icons.bindNotification(a, row("one.app"));
        icons.bindNotification(b, row("one.app"));
        reply(app.next(), Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888));
        assertTrue(app.reads.isEmpty());
        assertSame(first, ((SharedLauncherIcons.Artwork)a.getDrawable()).original);
        assertSame(second, ((SharedLauncherIcons.Artwork)b.getDrawable()).original);
        icons.bindNotification(a, null);
        assertSame(first, a.getDrawable());
        assertTrue(b.getDrawable() instanceof SharedLauncherIcons.Artwork);
    }
}
