package com.aritxonly.myhypermodifier;

import android.content.res.Resources;
import android.graphics.*;
import android.graphics.drawable.Drawable;
import androidx.core.graphics.PathParser;
import java.util.WeakHashMap;

/** Shared renderer for the vivo-Material3 overlays in SystemUI and the settings preview. */
final class AndroidBatteryArtwork {
    private static final class Artwork {
        final Path body = PathParser.createPathFromPathData(BatteryArtwork.BODY);
        final Path[] fill = new Path[BatteryArtwork.FILLS.length];
        final String[] percent = new String[101];
        final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        Artwork() {
            for (int i = 1; i < fill.length; i++) fill[i] = PathParser.createPathFromPathData(BatteryArtwork.FILLS[i]);
            for (int i = 0; i < percent.length; i++) percent[i] = Integer.toString(i);
            paint.setTypeface(Typeface.DEFAULT_BOLD);
            paint.setTextAlign(Paint.Align.CENTER);
            paint.setTextSize(8);
        }
    }
    private final Artwork artwork = new Artwork();
    private final WeakHashMap<Drawable, Drawable> badgeCopies = new WeakHashMap<>();
    void draw(Canvas canvas, Resources resources, float left, float top, float width, float height,
              int charge, int ink, boolean plugged, boolean percentInside, Drawable badge) {
        float badgeRatio = badge == null ? 0f : (float) Math.max(1, badge.getIntrinsicWidth()) / Math.max(1, badge.getIntrinsicHeight());
        float badgeWidth = badge == null ? 0f : 9f * Math.min(1.5f, badgeRatio);
        float totalWidth = 23f;
        float scale = Math.min(width / totalWidth, height / 12f);
        if (scale <= 0) return;
        int saved = canvas.save();
        try {
            canvas.translate(left + (width - totalWidth * scale) / 2,
                    top + (height - 12 * scale) / 2);
            canvas.scale(scale, scale);
            Paint p = artwork.paint;
            p.setColor(ink);
            p.setAlpha(Color.alpha(ink) * 102 / 255);
            canvas.drawPath(artwork.body, p);
            Path fill = artwork.fill[Math.round(charge * 19 / 100f)];
            if (fill != null) {
                p.setColor(plugged ? 0xff34c759 : ink);
                canvas.drawPath(fill, p);
            }
            if (badge != null) {
                // Draw the stock charging asset selected by the system, with its existing tint.
                Drawable copy = badgeCopies.get(badge);
                if (copy == null && badge.getConstantState() != null) {
                    copy = badge.getConstantState().newDrawable(resources).mutate();
                    badgeCopies.put(badge, copy);
                }
                if (copy != null) {
                    copy.setTint(charge >= 50 || Color.luminance(ink) > .5f ? Color.BLACK : Color.WHITE);
                    int w = Math.min(percentInside ? 5 : 8, Math.max(1, Math.round(badgeWidth)));
                    int x = percentInside ? 1 : (21 - w) / 2;
                    copy.setBounds(x, 2, x + w, 10);
                    copy.draw(canvas);
                }
            }
            if (percentInside) {
                p.setColor(plugged || Color.luminance(ink) > .5f ? Color.BLACK : Color.WHITE);
                p.setTextSize(plugged ? 6.5f : 8f);
                canvas.drawText(artwork.percent[charge], plugged ? 13f : 10.25f, plugged ? 8.3f : 8.8f, p);
            }
        } finally { canvas.restoreToCount(saved); }
    }
}
