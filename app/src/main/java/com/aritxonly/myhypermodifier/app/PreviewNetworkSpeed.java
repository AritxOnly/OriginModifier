package com.aritxonly.myhypermodifier;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;

/** A static sample of the two-line OriginOS throughput label. */
final class PreviewNetworkSpeed {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

    PreviewNetworkSpeed() {
        paint.setTypeface(Typeface.DEFAULT_BOLD);
        paint.setTextAlign(Paint.Align.CENTER);
    }

    void draw(Canvas canvas, float width, float height, boolean darkInk) {
        int save = canvas.save();
        canvas.scale(width / 15.5f, height / 12f);
        paint.setColor(darkInk ? Color.BLACK : Color.WHITE);
        paint.setTextSize(7.4f);
        canvas.drawText("23.3", 7.75f, 5.5f, paint);
        paint.setTextSize(5.9f);
        canvas.drawText("KB/s", 7.75f, 11.9f, paint);
        canvas.restoreToCount(save);
    }
}
