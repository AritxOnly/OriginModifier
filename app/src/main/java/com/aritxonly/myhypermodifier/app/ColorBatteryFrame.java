package com.aritxonly.myhypermodifier;

import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;

/** The theme supplies twenty individual PNGs per state, packed losslessly into one sheet per palette/state. */
final class ColorBatteryFrame extends Drawable {
    private static final int HEIGHT = 36;
    private static final int BODY = 79;
    private static final int WITH_CHARGE = 103;
    private static final int[][] SHEETS = {
            {R.drawable.os_battery_white, R.drawable.os_battery_color},
            {R.drawable.os_battery_charge_white, R.drawable.os_battery_charge_color},
            {R.drawable.os_battery_percent_in_charge_white, R.drawable.os_battery_percent_in_charge_color},
            {R.drawable.os_save_mode_battery_white, R.drawable.os_save_mode_battery_color},
            {R.drawable.os_save_mode_battery_charge_white, R.drawable.os_save_mode_battery_charge_color},
            {R.drawable.os_battery_engine_charge_white, R.drawable.os_battery_engine_charge_color},
            {R.drawable.os_battery_flash_charge_white, R.drawable.os_battery_flash_charge_color}
    };

    private final Resources resources;
    private final Paint bitmapPaint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Rect source = new Rect();
    private final RectF target = new RectF();
    // Keep the constant state reachable so Resources can share the bitmap between home and lock screen.
    private BitmapDrawable sheet;
    private int resourceId, previousLevel = -1;
    private Drawable wireless;
    private boolean showWireless, darkWireless;
    private boolean percentInside;
    private String text;
    private final float baseline;

    ColorBatteryFrame(Resources resources) {
        this.resources = resources;
        textPaint.setTypeface(Typeface.DEFAULT_BOLD);
        textPaint.setTextSize(24f);
        textPaint.setTextAlign(Paint.Align.CENTER);
        baseline = (HEIGHT - textPaint.ascent() - textPaint.descent()) * .5f;
    }

    static int frameIndex(int level) {
        return (Math.max(1, Math.min(100, level)) - 1) / 5;
    }

    void update(int level, int mode, boolean charging, boolean inner, boolean darkInk) {

        showWireless = mode == 7;
        if (showWireless && (wireless == null || darkWireless != darkInk)) {
            if (wireless == null) wireless = resources.getDrawable(R.drawable.os_vivo_wireless_charge, null).mutate();
            darkWireless = darkInk;
            wireless.setTint(darkInk ? Color.BLACK : Color.WHITE);
        }
        int group = switch (mode) {
            case 4 -> charging ? 4 : 3;
            case 5 -> 5;
            case 6 -> 6;
            default -> charging ? (inner ? 2 : 1) : 0;
        };
        int id = SHEETS[group][darkInk ? 1 : 0];
        if (resourceId != id) {
            sheet = (BitmapDrawable) resources.getDrawable(id, null);
            resourceId = id;
        }
        int y = frameIndex(level) * HEIGHT;
        source.set(0, y, group == 0 || group == 3 || showWireless ? BODY : WITH_CHARGE, y + HEIGHT);
        percentInside = inner;
        level = Math.max(0, Math.min(100, level));
        if (level != previousLevel) {
            text = Integer.toString(level);
            previousLevel = level;
        }
        textPaint.setColor(darkInk ? Color.WHITE : Color.BLACK);
    }

    void drawIn(Canvas canvas, float left, float top, float right, float bottom) {
        if (sheet == null) return;
        int width = getIntrinsicWidth();
        float scale = Math.min((right - left) / width, (bottom - top) / HEIGHT);
        if (scale <= 0) return;
        float x = (left + right - width * scale) * .5f;
        float y = (top + bottom - HEIGHT * scale) * .5f;
        target.set(x, y, x + source.width() * scale, y + HEIGHT * scale);
        Bitmap bitmap = sheet.getBitmap();
        canvas.drawBitmap(bitmap, source, target, bitmapPaint);
        if (showWireless) {
            wireless.setBounds(Math.round(x + BODY * scale), Math.round(y),
                    Math.round(x + width * scale), Math.round(y + HEIGHT * scale));
            wireless.draw(canvas);
        }
        if (percentInside) {
            int save = canvas.save();
            canvas.translate(x, y);
            canvas.scale(scale, scale);
            canvas.drawText(text, 37f, baseline, textPaint);
            canvas.restoreToCount(save);
        }
    }

    @Override public void draw(Canvas canvas) {
        Rect r = getBounds();
        drawIn(canvas, r.left, r.top, r.right, r.bottom);
    }

    @Override public int getIntrinsicWidth() { return showWireless ? BODY + 37 : source.width(); }
    @Override public int getIntrinsicHeight() { return HEIGHT; }
    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    @Override public void setAlpha(int alpha) { bitmapPaint.setAlpha(alpha); textPaint.setAlpha(alpha); }
    @Override public void setColorFilter(ColorFilter filter) {
        bitmapPaint.setColorFilter(filter);
        textPaint.setColorFilter(filter);
    }
}
