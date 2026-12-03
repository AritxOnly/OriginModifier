package com.aritxonly.myhypermodifier;

import android.content.Context;
import android.content.pm.PackageManager;
import android.content.res.Resources;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import static com.aritxonly.myhypermodifier.StatusIconConfig.Kind;
import static com.aritxonly.myhypermodifier.StatusIconConfig.Style;

/** Samples the same module resources as the hooks and resolves OEM artwork on the target device. */
final class StatusIconArtwork {
    private static final String HOST = "com.android.systemui";

    static Drawable preview(Context context, Kind kind, Style style, int strength, boolean charging, boolean darkInk) {
        int ink = darkInk ? Color.BLACK : Color.WHITE;
        Resources res = context.getResources();
        // The theme starts at the weakest connected signal. SystemUI uses a separate empty glyph.
        if (kind == Kind.WIFI && strength <= 0 && style == Style.COLOR_OS) style = Style.SYSTEM;
        Resources host = null;
        if (style == Style.SYSTEM) {
            try {
                host = context.getPackageManager().getResourcesForApplication(HOST);
            } catch (PackageManager.NameNotFoundException unavailable) {
                // Devices without visible OEM resources use the extracted X200 Pro mini preview vectors.
            }
        }
        if (kind == Kind.BATTERY) {
            int level = Math.max(0, Math.min(100, strength));
            if (style == Style.COLOR_OS) {
                ColorBatteryFrame frame = new ColorBatteryFrame(res);
                frame.update(level, charging ? 2 : 1, charging, true, darkInk);
                return frame;
            }
            Drawable shell = null, bolt = null;
            if (style == Style.SYSTEM) {
                shell = stockPreview(host, res, level == 100 ? "vivo_battery_full_icon" : "vivo_battery");
                if (shell == null) return null;
                if (charging) bolt = stockPreview(host, res, "vivo_battery_charge");
            } else if (charging) {
                bolt = res.getDrawable(R.drawable.status_preview_charge, null);
            }
            return new BatterySample(res, shell, bolt, level, ink, charging);
        }
        int bars = Math.max(0, Math.min(4, strength));
        String name = switch (kind) {
            case WIFI -> bars == 0 ? "vivo_wifi_signal_empty"
                    : "vivo_wifi_signal_" + Math.max(0, bars - 1);
            case MOBILE -> "vivo_signal_strength_" + bars;
            default -> "vivo_ringer_silent_white";
        };
        Drawable image = switch (style) {
            case SYSTEM -> stockPreview(host, res, name);
            case COLOR_OS -> lookup(res, BuildConfig.APPLICATION_ID, "os_" + name);
            case ANDROID -> lookup(res, BuildConfig.APPLICATION_ID, name);
            case VIVO_REDRAW -> lookup(res, BuildConfig.APPLICATION_ID, "redraw_" + name);
            case COLOR_REDRAW -> lookup(res, BuildConfig.APPLICATION_ID, "color_redraw_" + name);
        };
        if (image != null) image.setTint(ink);
        return image;
    }

    private static Drawable stockPreview(Resources host, Resources local, String name) {
        if (host != null) {
            Drawable live = lookup(host, HOST, name);
            if (live != null) return live;
        }
        // These vectors are used only here, never as substitutes when the live hook is set to SYSTEM.
        String fallback = name.equals("vivo_battery_charge") ? "status_preview_charge" : "status_preview_" + name;
        return lookup(local, BuildConfig.APPLICATION_ID, fallback);
    }

    private static Drawable lookup(Resources res, String pkg, String name) {
        int id = res.getIdentifier(name, "drawable", pkg);
        return id == 0 ? null : res.getDrawable(id, null).mutate();
    }

    static final class BatterySample extends Drawable {
        final Resources res;
        final Drawable shell, fill, bolt;
        final int level, ink;
        final String percent;
        final boolean charging;
        final int intrinsicWidth;
        final StockBatteryCorners corners = new StockBatteryCorners();
        final Paint letters = new Paint(Paint.ANTI_ALIAS_FLAG);
        final AndroidBatteryArtwork android;

        BatterySample(Resources res, Drawable shell, Drawable bolt, int level, int ink, boolean charging) {
            this.res = res;
            this.shell = shell;
            this.bolt = bolt;
            this.level = level;
            this.ink = ink;
            this.charging = charging;
            percent = Integer.toString(level);
            if (shell == null) {
                android = new AndroidBatteryArtwork();
                fill = null;
            } else {
                android = null;
                fill = shell.getConstantState().newDrawable(res).mutate();
                fill.setTint(ink);
                shell.setTint(ink);
                shell.setAlpha(90);
                if (bolt != null) bolt.setTint(ink);
            }
            intrinsicWidth = shell == null ? 23 : shell.getIntrinsicWidth() + (bolt == null ? 0 :
                    Math.round(3f * res.getDisplayMetrics().density) + bolt.getIntrinsicWidth());
            letters.setColor(ink == Color.WHITE ? Color.BLACK : Color.WHITE);
            letters.setTypeface(Typeface.DEFAULT_BOLD);
            letters.setTextAlign(Paint.Align.CENTER);
        }

        @Override public void draw(Canvas canvas) {
            draw(canvas, 0);
        }

        void draw(Canvas canvas, int cornerPercent) {
            Rect b = getBounds();
            if (android != null) {
                android.draw(canvas, res, b.left, b.top, b.width(), b.height(), level, ink, charging, true, bolt);
                return;
            }
            Rect body = shell.getBounds();
            int clip = corners.clip(canvas, body, cornerPercent);
            try {
                shell.draw(canvas);
                int save = canvas.save();
                canvas.clipRect(body.left, body.top, body.left + body.width() * level / 100f, body.bottom);
                fill.draw(canvas);
                canvas.restoreToCount(save);
                if (!charging) {
                    letters.setTextSize(body.height() * .57f);
                    canvas.drawText(percent, body.left + body.width() * .475f,
                            body.exactCenterY() - (letters.ascent() + letters.descent()) / 2f, letters);
                }
            } finally {
                if (clip != 0) canvas.restoreToCount(clip);
            }
            if (bolt != null) bolt.draw(canvas);
        }

        @Override protected void onBoundsChange(Rect b) {
            if (shell == null || intrinsicWidth <= 0) return;
            float sx = b.width() / (float) intrinsicWidth;
            shell.setBounds(b.left, b.top, b.left + Math.round(shell.getIntrinsicWidth() * sx), b.bottom);
            fill.setBounds(shell.getBounds());
            if (bolt != null) {
                int height = Math.round(b.height() * bolt.getIntrinsicHeight() / (float) shell.getIntrinsicHeight());
                int top = b.top + (b.height() - height) / 2;
                bolt.setBounds(b.right - Math.round(bolt.getIntrinsicWidth() * sx), top, b.right, top + height);
            }
        }

        @Override public int getIntrinsicWidth() { return intrinsicWidth; }
        @Override public int getIntrinsicHeight() { return shell == null ? 12 : shell.getIntrinsicHeight(); }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
        @Override public void setAlpha(int alpha) {}
        @Override public void setColorFilter(ColorFilter filter) {}
    }
}
