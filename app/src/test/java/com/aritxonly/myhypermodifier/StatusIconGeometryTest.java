package com.aritxonly.myhypermodifier;

import android.app.Application;
import android.content.Context;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import static com.aritxonly.myhypermodifier.StatusIconConfig.*;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, qualifiers = "mdpi", application = Application.class)
public class StatusIconGeometryTest {
    private final StatusIconGeometry editor = new StatusIconGeometry();
    private final Context context = RuntimeEnvironment.getApplication();

    private FrameLayout network(Kind kind) {
        FrameLayout root = new FrameLayout(context);
        root.setLayoutParams(new LinearLayout.LayoutParams(-2, 24));
        LinearLayout group = new LinearLayout(context);
        group.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        group.addView(new View(context), new LinearLayout.LayoutParams(12, 12));
        root.addView(group, new FrameLayout.LayoutParams(-2, -1));
        editor.track(root, group, kind, kind == Kind.MOBILE ? group.getChildAt(0) : null);
        return root;
    }

    private void layout(FrameLayout view) {
        int width = view.getLayoutParams().width;
        int spec = width >= 0 ? View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY)
                : View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED);
        view.measure(spec, View.MeasureSpec.makeMeasureSpec(24, View.MeasureSpec.EXACTLY));
        view.layout(0, 0, view.getMeasuredWidth(), 24);
    }

    @Test public void customSlotIsMeasuredWithAsymmetricMarginsAndArtIsCentered() {
        FrameLayout wifi = network(Kind.WIFI);
        LinearLayout group = (LinearLayout) wifi.getChildAt(0);
        group.setPaddingRelative(2, 0, 2, 0); // Native/compact spacing managed separately.
        int stockGravity = group.getGravity();
        editor.update(Kind.WIFI, new Geometry(30, 120, 75, 2, 8));
        layout(wifi);
        assertEquals(40, wifi.getMeasuredWidth());
        assertEquals(30, group.getWidth());
        assertEquals(2, group.getLeft());
        assertEquals(9, group.getChildAt(0).getLeft());
        assertEquals(1.2f, group.getScaleX(), .0001f);
        assertEquals(.9f, group.getScaleY(), .0001f);
        assertEquals(1f, wifi.getScaleX(), 0f);
        editor.update(Kind.WIFI, DEFAULT_GEOMETRY);
        layout(wifi);
        assertEquals(16, wifi.getMeasuredWidth());
        assertEquals(-2, wifi.getLayoutParams().width);
        assertEquals(-2, group.getLayoutParams().width);
        assertEquals(stockGravity, group.getGravity());
        assertEquals(2, group.getPaddingStart());
    }

    @Test public void collapsingActivityDuringWifiUseKeepsSignalAwayFromBadge() {
        LinearLayout row = new LinearLayout(context);
        row.setGravity(Gravity.BOTTOM | Gravity.START);
        View arrows = new View(context), bars = new View(context);
        row.addView(arrows, new LinearLayout.LayoutParams(3, 12));
        row.addView(bars, new LinearLayout.LayoutParams(18, 14));
        MobileRedrawActivity.Position position = new MobileRedrawActivity.Position(arrows);
        arrows.setTranslationX(3f);
        position.setEnabled(true);
        for (int visibility : new int[]{View.VISIBLE, View.GONE, View.VISIBLE}) {
            arrows.setVisibility(visibility);
            row.measure(0, 0);
            row.layout(0, 0, row.getMeasuredWidth(), row.getMeasuredHeight());
            assertEquals(4f, arrows.getTranslationX(), 0f);
            assertEquals(3, bars.getLeft());
            assertEquals(21, row.getWidth());
        }
        position.setEnabled(false);
        assertEquals(3f, arrows.getTranslationX(), 0f);
        arrows.setVisibility(View.GONE);
        row.measure(0, 0);
        row.layout(0, 0, row.getMeasuredWidth(), row.getMeasuredHeight());
        assertEquals(0, bars.getLeft());
        assertEquals(0, row.getMinimumWidth());
        assertEquals(Gravity.BOTTOM | Gravity.START, row.getGravity());
    }

    @Test public void redrawDefaultsYieldToExplicitMarginsAndRestoreOnStyleChange() {
        LinearLayout group = (LinearLayout) network(Kind.MOBILE).getChildAt(0);
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) group.getLayoutParams();
        lp.leftMargin = 4;
        lp.rightMargin = 3;
        editor.setMobileRedraw(true);
        assertEquals(0, lp.leftMargin);
        assertEquals(1, lp.rightMargin);
        editor.update(Kind.MOBILE, new Geometry(-1, 100, 100, -1, 2));
        assertEquals(2, lp.rightMargin);
        editor.setMobileRedraw(false);
        assertEquals(4, lp.leftMargin);
        assertEquals(2, lp.rightMargin);
        editor.update(Kind.MOBILE, DEFAULT_GEOMETRY);
        assertEquals(3, lp.rightMargin);
    }

    @Test public void dualSimUsesOneRuleAndDetachReleasesOnlyThatInstance() {
        FrameLayout sim1 = network(Kind.MOBILE), sim2 = network(Kind.MOBILE), wifi = network(Kind.WIFI);
        editor.update(Kind.MOBILE, new Geometry(-1, 85, 100, 5, 3));
        layout(sim1);
        assertEquals(20, sim1.getMeasuredWidth());
        assertEquals(.85f, sim2.getChildAt(0).getScaleX(), .0001f);
        assertEquals(1f, wifi.getChildAt(0).getScaleX(), 0f);
        editor.onViewDetachedFromWindow(sim1);
        assertEquals(1f, sim1.getChildAt(0).getScaleX(), 0f);
        editor.update(Kind.MOBILE, new Geometry(-1, 125, 90, -1, -1));
        assertEquals(1f, sim1.getChildAt(0).getScaleX(), 0f);
        assertEquals(1.125f, sim2.getChildAt(0).getScaleY(), .0001f);
    }

    @Test public void xmlBoundArrowsPositionOnColdAndLiveSwitchAndRestoreOnDetach() {
        FrameLayout sim1 = network(Kind.MOBILE), wifi = network(Kind.WIFI);
        View first = ((LinearLayout) sim1.getChildAt(0)).getChildAt(0);
        LinearLayout.LayoutParams firstParams = (LinearLayout.LayoutParams) first.getLayoutParams();
        firstParams.bottomMargin = 2;
        first.setClipBounds(new android.graphics.Rect());
        editor.setMobileRedraw(true);
        FrameLayout sim2 = network(Kind.MOBILE);
        LinearLayout.LayoutParams secondParams = (LinearLayout.LayoutParams)
                ((LinearLayout) sim2.getChildAt(0)).getChildAt(0).getLayoutParams();
        assertEquals(3, firstParams.bottomMargin);
        assertEquals(1, secondParams.bottomMargin);
        assertTrue(first.getClipBounds().isEmpty());
        assertEquals(0, ((LinearLayout.LayoutParams)
                ((LinearLayout) wifi.getChildAt(0)).getChildAt(0).getLayoutParams()).bottomMargin);
        editor.onViewDetachedFromWindow(sim1);
        assertEquals(2, firstParams.bottomMargin);
        assertEquals(1, secondParams.bottomMargin);
        secondParams.bottomMargin = 6;
        editor.setMobileRedraw(false);
        assertEquals(6, secondParams.bottomMargin);
        editor.setMobileRedraw(true);
        assertEquals(7, secondParams.bottomMargin);
        assertEquals(2, firstParams.bottomMargin);
    }

    @Test public void wifiRedrawMovesOnlyTheNativeArrowContainerAndRestoresItsGravity() {
        FrameLayout root = new FrameLayout(context);
        LinearLayout group = new LinearLayout(context);
        FrameLayout frame = new FrameLayout(context);
        View arrow = new View(context);
        root.addView(group);
        group.addView(frame);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(14, 10);
        frame.addView(arrow, lp);
        int original = lp.gravity;
        editor.setWifiRedraw(true);
        editor.track(root, group, Kind.WIFI, arrow);
        assertEquals(Gravity.CENTER_HORIZONTAL | Gravity.BOTTOM, lp.gravity);
        assertEquals(14, lp.width);
        assertEquals(10, lp.height);
        editor.setWifiRedraw(false);
        assertEquals(original, lp.gravity);
        editor.setWifiRedraw(true);
        lp.gravity = Gravity.TOP;
        editor.onViewDetachedFromWindow(root);
        assertEquals(Gravity.TOP, lp.gravity);
    }

    @Test public void batteryUsesMeterAndKeepsInnerStockHeightAndExternalUpdates() {
        LinearLayout meter = new LinearLayout(context);
        View icon = new View(context);
        icon.setScaleY(.95f);
        meter.addView(icon, new LinearLayout.LayoutParams(22, 12));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-2, -1);
        params.setMarginEnd(3);
        meter.setLayoutParams(params);
        meter.setScaleX(.8f);
        editor.update(Kind.BATTERY, new Geometry(32, 120, 90, 4, 5));
        editor.track(meter, meter, Kind.BATTERY, null);
        assertEquals(32, params.width);
        assertEquals(5, params.getMarginEnd());
        assertEquals(.96f, meter.getScaleX(), .0001f);
        assertEquals(1.08f, meter.getScaleY(), .0001f);
        assertEquals(.95f, icon.getScaleY(), 0f);
        meter.setScaleY(.7f);
        params.setMarginEnd(9);
        editor.update(Kind.BATTERY, DEFAULT_GEOMETRY);
        assertEquals(.8f, meter.getScaleX(), 0f);
        assertEquals(.7f, meter.getScaleY(), 0f);
        assertEquals(-2, params.width);
        assertEquals(9, params.getMarginEnd());
        assertEquals(.95f, icon.getScaleY(), 0f);
        params.setMarginEnd(Integer.MIN_VALUE);
        assertFalse(params.isMarginRelative()); // The stock start margin was unspecified.
    }
}
