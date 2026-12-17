package com.aritxonly.myhypermodifier;

import android.content.Context;
import android.content.pm.PackageManager;
import android.content.res.Resources;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;

/** Editor-only sample of Vivo's type overlay, activity frame and signal ImageView. */
final class NetworkSample extends Drawable {
    private final Drawable[] layers;
    private final int width, height;

    static Drawable create(Context context, StatusIconConfig.Kind kind, StatusIconConfig.Style style,
                           Drawable body, boolean weak, boolean hideArrows, boolean darkInk) {
        if (body == null || (kind != StatusIconConfig.Kind.MOBILE && kind != StatusIconConfig.Kind.WIFI)) return body;
        Resources res = context.getResources();
        boolean color = style == StatusIconConfig.Style.COLOR_OS;
        boolean wifi = kind == StatusIconConfig.Kind.WIFI;
        int tint = darkInk ? Color.BLACK : Color.WHITE;
        Resources host = null;
        if (!color) {
            try {
                host = context.getPackageManager().getResourcesForApplication("com.android.systemui");
            } catch (PackageManager.NameNotFoundException ignored) {
                // Use samples from the X200 Pro mini firmware on devices without OriginOS.
            }
        }
        if (wifi) {
            if (hideArrows) return body;
            Drawable activity = style == StatusIconConfig.Style.COLOR_REDRAW
                    ? res.getDrawable(R.drawable.redraw_vivo_wifi_activity_inout, null).mutate()
                    : color ? res.getDrawable(R.drawable.os_vivo_wifi_activity_inout, null).mutate()
                    : oem(res, host, "vivo_wifi_activity_inout", R.drawable.status_preview_vivo_wifi_activity_inout);
            activity.setTint(tint);
            return new NetworkSample(body, null, activity, null, false, style == StatusIconConfig.Style.COLOR_REDRAW, 0);
        }
        Drawable type = color
                ? res.getDrawable(weak ? R.drawable.os_vivo_ic_4g_mobiledata : R.drawable.os_vivo_ic_5g_mobiledata, null).mutate()
                : oem(res, host, weak ? "vivo_ic_4g_mobiledata" : "vivo_ic_5g_mobiledata",
                        weak ? R.drawable.status_preview_vivo_ic_4g_mobiledata : R.drawable.status_preview_vivo_ic_5g_mobiledata);
        Drawable in = color ? res.getDrawable(R.drawable.os_vivo_data_activity_in, null).mutate()
                : oem(res, host, "vivo_data_activity_in", R.drawable.status_preview_vivo_data_activity_in);
        Drawable out = color ? res.getDrawable(R.drawable.os_vivo_data_activity_out, null).mutate()
                : oem(res, host, "vivo_data_activity_out", R.drawable.status_preview_vivo_data_activity_out);
        if (style == StatusIconConfig.Style.VIVO_REDRAW) {
            type = MaterialStatusIcons.insetType(type, res, !weak, false);
            in = MobileRedrawActivity.wrap(res.getDrawable(R.drawable.redraw_vivo_data_activity_in, null).mutate(), res);
            out = MobileRedrawActivity.wrap(res.getDrawable(R.drawable.redraw_vivo_data_activity_out, null).mutate(), res);
        }
        type.setTint(tint);
        in.setTint(tint);
        out.setTint(tint);
        return new NetworkSample(body, type, in, out, hideArrows, false,
                style == StatusIconConfig.Style.VIVO_REDRAW ? MobileRedrawActivity.towardBars(res) : 0);
    }

    private static Drawable oem(Resources local, Resources host, String name, int fallback) {
        if (host != null) {
            int id = host.getIdentifier(name, "drawable", "com.android.systemui");
            if (id != 0) return host.getDrawable(id, null).mutate();
        }
        return local.getDrawable(fallback, null).mutate();
    }

    private NetworkSample(Drawable body, Drawable type, Drawable in, Drawable out, boolean hideArrows, boolean positionWifiArrows, int mobileArrowX) {
        int arrowsWidth = Math.max(in.getIntrinsicWidth(), out == null ? 0 : out.getIntrinsicWidth());
        int arrowsHeight = Math.max(in.getIntrinsicHeight(), out == null ? 0 : out.getIntrinsicHeight());
        // In mobile_group the activity frame precedes the bars. The type is anchored to
        // the top-left of their common parent. Wi-Fi overlays its native activity container on the signal canvas.
        if (type != null) {
            width = Math.max(type.getIntrinsicWidth(), arrowsWidth + body.getIntrinsicWidth());
            height = Math.max(type.getIntrinsicHeight(), Math.max(arrowsHeight, body.getIntrinsicHeight()));
            position(type, 0, 0);
            position(in, mobileArrowX, height - arrowsHeight);
            position(out, mobileArrowX, height - arrowsHeight);
            position(body, arrowsWidth, height - body.getIntrinsicHeight());
            layers = hideArrows ? new Drawable[]{type, body} : new Drawable[]{type, in, out, body};
        } else {
            width = Math.max(body.getIntrinsicWidth(), arrowsWidth);
            height = Math.max(body.getIntrinsicHeight(), arrowsHeight);
            position(body, (width - body.getIntrinsicWidth()) / 2, (height - body.getIntrinsicHeight()) / 2);
            position(in, positionWifiArrows ? (width - arrowsWidth) / 2 : 0,
                    positionWifiArrows ? height - arrowsHeight : 0);
            layers = new Drawable[]{in, body};
        }
    }

    private static void position(Drawable image, int x, int y) {
        image.setBounds(x, y, x + image.getIntrinsicWidth(), y + image.getIntrinsicHeight());
    }

    @Override public int getIntrinsicWidth() { return width; }
    @Override public int getIntrinsicHeight() { return height; }
    @Override public void draw(Canvas canvas) {
        Rect b = getBounds();
        int save = canvas.save();
        canvas.translate(b.left, b.top);
        canvas.scale(b.width() / (float) width, b.height() / (float) height);
        for (Drawable layer : layers) layer.draw(canvas);
        canvas.restoreToCount(save);
    }
    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    @Override public void setAlpha(int alpha) { for (Drawable layer : layers) layer.setAlpha(alpha); }
    @Override public void setColorFilter(ColorFilter filter) { for (Drawable layer : layers) layer.setColorFilter(filter); }
}
