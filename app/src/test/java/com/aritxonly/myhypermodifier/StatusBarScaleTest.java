package com.aritxonly.myhypermodifier;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Resources;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.shadows.ShadowLooper;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, application = Application.class)
public class StatusBarScaleTest {
    private final StatusBarScale scale = new StatusBarScale();
    private final FrameLayout parent = new FrameLayout(RuntimeEnvironment.getApplication());
    private final LinearLayout content = new LinearLayout(parent.getContext());

    private void layout(int width) {
        parent.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(80, View.MeasureSpec.EXACTLY));
        parent.layout(0, 0, width, 80);
    }

    @Test public void endSideReflowsTowardsCutoutAndRestoresOemProperties() {
        parent.addView(content, new FrameLayout.LayoutParams(-2, -1, Gravity.END));
        content.setPivotX(8f);
        content.setPivotY(20f);
        content.setScaleY(.9f);
        layout(420);
        scale.track(parent, content, false);
        scale.update(100, 120);
        layout(420);
        assertEquals(350, content.getWidth());
        assertEquals(420, content.getRight());
        assertEquals(350f, content.getPivotX(), .001f);
        assertEquals(40f, content.getPivotY(), .001f);
        assertEquals(1.2f, content.getScaleX(), .001f);
        assertEquals(1.08f, content.getScaleY(), .001f);
        scale.track(parent, content, false);
        scale.update(100, 80);
        layout(420);
        assertEquals(525, content.getWidth());
        assertEquals(.8f, content.getScaleX(), .001f);
        content.setScaleY(.7f); // An independent owner changed this axis.
        scale.update(100, -1);
        assertEquals(-2, content.getLayoutParams().width);
        assertEquals(.7f, content.getScaleY(), .001f);
        assertEquals(1f, content.getScaleX(), .001f);
        assertEquals(8f, content.getPivotX(), .001f);
        assertEquals(20f, content.getPivotY(), .001f);
    }

    @Test public void startSideFollowsFirstLayoutAndRotationAndRestoresAutoPivot() {
        parent.addView(content, new FrameLayout.LayoutParams(-1, -1, Gravity.START));
        scale.update(100, 125);
        scale.track(parent, content, true);
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        FrameLayout host = new FrameLayout(activity);
        activity.setContentView(host);
        host.addView(parent, new FrameLayout.LayoutParams(500, 80));
        ShadowLooper.idleMainLooper();
        assertEquals(400, content.getWidth());
        assertEquals(0f, content.getPivotX(), .001f);
        assertEquals(1.25f, content.getScaleX(), .001f);
        parent.setLayoutParams(new FrameLayout.LayoutParams(300, 80));
        ShadowLooper.idleMainLooper();
        assertEquals(240, content.getWidth());
        scale.update(100, 100);
        assertFalse(content.isPivotSet());
        assertEquals(-1, content.getLayoutParams().width);
    }

    // The IDs and hierarchy match the extracted ordinary and vivo_keyguard_status_bar layouts.
    private final class Header extends FrameLayout {
        private final Resources ids;

        Header() {
            super(RuntimeEnvironment.getApplication());
            Resources app = super.getResources();
            ids = new Resources(app.getAssets(), app.getDisplayMetrics(), app.getConfiguration()) {
                @Override public int getIdentifier(String name, String type, String pkg) {
                    if (!"com.android.systemui".equals(pkg) || !"id".equals(type)) return 0;
                    return switch (name) {
                        case "status_bar_start_side_content" -> 1;
                        case "status_bar_end_side_content" -> 2;
                        case "status_bar_start_side_except_heads_up" -> 3;
                        case "system_icons" -> 4;
                        case "clock" -> 5;
                        default -> 0;
                    };
                }
            };
        }

        @Override public Resources getResources() { return ids == null ? super.getResources() : ids; }
    }

    @Test public void separateClockAndIconSizesMigrateIndependentlyAndRestore() {
        Header header = new Header();
        header.addView(parent);
        parent.addView(content, new FrameLayout.LayoutParams(-1, -1, Gravity.START));
        content.setId(1);
        TextView clock = new TextView(parent.getContext());
        clock.setId(5);
        clock.setText("10:08");
        clock.setTextSize(TypedValue.COMPLEX_UNIT_PX, 40f);
        content.addView(clock);
        layout(400);
        SharedPreferences prefs = parent.getContext().getSharedPreferences("scale_test", Context.MODE_PRIVATE);
        prefs.edit().putInt("status_scale", 80).apply();
        scale.read(prefs);
        scale.bind(header, false);
        assertEquals(32f, clock.getTextSize() * content.getScaleY(), .001f);

        prefs.edit().putInt("status_clock_scale", 125).apply();
        scale.read(prefs);
        assertEquals(50f, clock.getTextSize() * content.getScaleY(), .001f);
        assertEquals(.8f, content.getScaleX(), .001f);
        prefs.edit().putInt("status_icon_scale", -1).apply();
        scale.read(prefs);
        assertEquals(50f, clock.getTextSize(), .001f);
        assertEquals(1f, content.getScaleY(), 0f);
        scale.bind(header, false);
        assertEquals(50f, clock.getTextSize(), .001f);

        // A density/configuration change can supply a different OEM size.
        clock.setTextSize(TypedValue.COMPLEX_UNIT_PX, 44f);
        scale.update(110, 100);
        assertEquals(48.4f, clock.getTextSize(), .001f);
        scale.onViewDetachedFromWindow(clock);
        assertEquals(44f, clock.getTextSize(), .001f);
        scale.update(120, 100);
        assertEquals(44f, clock.getTextSize(), .001f);
    }

    @Test public void vivoKeyguardBindsBothSlotsAndAnchorsLinearEndToScreenEdge() {
        Header header = new Header();
        LinearLayout end = new LinearLayout(parent.getContext());
        end.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        end.setPadding(3, 0, 13, 0);
        header.addView(end);
        end.addView(content, new LinearLayout.LayoutParams(-1, -1));
        content.setId(4);
        header.addView(parent);
        View start = new LinearLayout(parent.getContext());
        start.setId(3);
        parent.addView(start, new FrameLayout.LayoutParams(-1, -1));
        // A separate large clock in the lock screen theme must retain its own size.
        TextView themeClock = new TextView(parent.getContext());
        themeClock.setId(5);
        themeClock.setTextSize(TypedValue.COMPLEX_UNIT_PX, 84f);
        header.addView(themeClock);
        layout(400);
        int width = View.MeasureSpec.makeMeasureSpec(416, View.MeasureSpec.EXACTLY);
        int height = View.MeasureSpec.makeMeasureSpec(80, View.MeasureSpec.EXACTLY);
        end.measure(width, height);
        end.layout(0, 0, 416, 80);
        scale.update(125, 80);
        scale.bind(header, true);
        end.measure(width, height);
        end.layout(0, 0, 416, 80);
        assertEquals(500, content.getWidth());
        assertEquals(403, content.getRight());
        assertEquals(500f, content.getPivotX(), .001f);
        assertEquals(.8f, start.getScaleY(), .001f);
        assertEquals(.8f, content.getScaleY(), .001f);
        assertEquals(84f, themeClock.getTextSize(), .001f);
        scale.update(70, 130);
        assertEquals(1.3f, content.getScaleY(), .001f);
        scale.update(-1, -1);
        assertEquals(-1, content.getLayoutParams().width);
        assertEquals(-1, start.getLayoutParams().width);
        assertFalse(content.isPivotSet());
    }
}
