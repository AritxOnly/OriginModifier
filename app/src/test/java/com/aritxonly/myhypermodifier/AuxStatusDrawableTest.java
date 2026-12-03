package com.aritxonly.myhypermodifier;

import android.app.Application;
import android.content.res.Resources;
import android.graphics.Rect;
import android.graphics.drawable.AnimationDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.view.View;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, qualifiers = "mdpi", application = Application.class)
public class AuxStatusDrawableTest {
    @Test public void independentSlotScaleHeightAndDirectionalMarginsRestoreToOriginal() {
        Resources res = RuntimeEnvironment.getApplication().getResources();
        GradientDrawable child = new GradientDrawable();
        child.setSize(16, 20);
        var edit = new StatusIconConfig.Geometry(24, 125, 80, 2, 8);
        Drawable image = AuxStatusDrawable.wrap(child, edit, res);
        assertEquals(34, image.getIntrinsicWidth());
        assertEquals(20, image.getIntrinsicHeight());
        image.setBounds(0, 0, 34, 20);
        assertEquals(new Rect(4, 0, 24, 20), child.getBounds());
        image.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        assertEquals(new Rect(10, 0, 30, 20), child.getBounds());
        assertSame(child, AuxStatusDrawable.wrap(image, StatusIconConfig.DEFAULT_GEOMETRY, res));
        AnimationDrawable animation = new AnimationDrawable();
        animation.addFrame(child, 200);
        assertSame(animation, AuxStatusDrawable.wrap(animation, edit, res));
    }
}
