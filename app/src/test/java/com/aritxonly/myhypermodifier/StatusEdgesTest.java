package com.aritxonly.myhypermodifier;

import android.app.Application;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.graphics.Insets;
import android.graphics.Rect;
import android.view.DisplayCutout;
import android.view.View;
import android.widget.LinearLayout;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, qualifiers = "mdpi", application = Application.class)
public class StatusEdgesTest {
    private final Context context = RuntimeEnvironment.getApplication();
    private final StatusEdges edges = new StatusEdges();

    @Test public void freshKeyguardAndPhoneStockPadsAreRestoredIndependently() {
        View phone = new View(context), keyguardContent = new View(context);
        phone.setPadding(10, 1, 11, 2);
        edges.onInsetsWritten(phone, null);
        edges.update(7, 14);
        keyguardContent.setPadding(30, 17, 31, 0);
        edges.onInsetsWritten(keyguardContent, null);
        assertEquals(7, keyguardContent.getPaddingLeft());
        assertEquals(14, keyguardContent.getPaddingRight());
        assertEquals(17, keyguardContent.getPaddingTop());
        assertEquals(7, phone.getPaddingLeft());
        // setDisplayCutout writes new OEM padding during rotation, even when its
        // boolean result says the cutout layout state did not change.
        keyguardContent.setPadding(7, 18, 32, 0);
        edges.onInsetsWritten(keyguardContent, null);
        edges.update(-1, 4);
        assertEquals(7, keyguardContent.getPaddingLeft());
        assertEquals(18, keyguardContent.getPaddingTop());
        keyguardContent.setPadding(9, 19, 4, 2);
        edges.update(-1, -1);
        assertEquals(9, keyguardContent.getPaddingLeft());
        assertEquals(19, keyguardContent.getPaddingTop());
        assertEquals(32, keyguardContent.getPaddingRight());
        assertEquals(2, keyguardContent.getPaddingBottom());
        assertEquals(10, phone.getPaddingLeft());
        assertEquals(11, phone.getPaddingRight());
    }

    @Test public void explicitEdgesRespectPhysicalSideAndTopCornerCutouts() {
        View bar = new View(context);
        bar.layout(0, 0, 500, 80);
        bar.setPadding(50, 1, 48, 2);
        edges.update(0, 0);
        DisplayCutout cutout = new DisplayCutout(Insets.of(0, 40, 32, 0), null,
                new Rect(0, 0, 25, 40), new Rect(468, 10, 500, 40), null);
        edges.onInsetsWritten(bar, cutout);
        assertEquals(25, bar.getPaddingLeft());
        assertEquals(32, bar.getPaddingRight());
        edges.update(-1, -1);
        assertEquals(50, bar.getPaddingLeft());
        assertEquals(48, bar.getPaddingRight());
    }

    @Test public void asymmetricMarginsKeepWeightedCameraSpacerFixed() {
        checkCameraPosition(false);
    }

    @Test @Config(qualifiers = "ldrtl-mdpi")
    public void asymmetricMarginsKeepCameraFixedInRtl() {
        ApplicationInfo app = context.getApplicationInfo();
        int flags = app.flags;
        app.flags |= ApplicationInfo.FLAG_SUPPORTS_RTL; // Mirrors the SystemUI host manifest.
        try { checkCameraPosition(true); } finally { app.flags = flags; }
    }

    private void checkCameraPosition(boolean rtl) {
        LinearLayout row = new LinearLayout(context);
        row.setLayoutDirection(rtl ? View.LAYOUT_DIRECTION_RTL : View.LAYOUT_DIRECTION_LTR);
        View start = new View(context), gap = new View(context), end = new View(context);
        row.addView(start, new LinearLayout.LayoutParams(0, 30, 1f));
        row.addView(gap, new LinearLayout.LayoutParams(40, 30));
        row.addView(end, new LinearLayout.LayoutParams(0, 30, 1f));
        row.setPadding(20, 0, 20, 0);
        layout(row);
        assertEquals(rtl ? View.LAYOUT_DIRECTION_RTL : View.LAYOUT_DIRECTION_LTR, row.getLayoutDirection());
        int cameraX = gap.getLeft();
        StatusEdges.Slots slots = new StatusEdges.Slots(start, end, gap);
        row.setPadding(0, 0, 48, 0);
        slots.apply(-20, 28);
        layout(row);
        assertEquals(cameraX, gap.getLeft());
        assertEquals(0, Math.min(start.getLeft(), end.getLeft()));
        assertEquals(500 - 48, Math.max(start.getRight(), end.getRight()));
        assertEquals(40, gap.getWidth());
        row.setPadding(20, 0, 20, 0);
        slots.apply(0, 0);
        layout(row);
        assertEquals(cameraX, gap.getLeft());
        assertEquals(0, start.getLayoutParams().width);
        assertEquals(0, end.getLayoutParams().width);
    }

    private static void layout(View row) {
        row.measure(View.MeasureSpec.makeMeasureSpec(500, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(80, View.MeasureSpec.EXACTLY));
        row.layout(0, 0, 500, 80);
    }
}
