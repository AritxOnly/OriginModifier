package com.aritxonly.myhypermodifier;

import android.view.View;

/** Preserve the corner-to-width ratio when a quick settings slider expands. */
final class SliderShape {
    private Class<?> compactBrightness, compactVolume, expandedBrightness, expandedVolume;
    private float brightnessWidthDp, volumeWidthDp;

    void install(ClassLoader loader) throws ClassNotFoundException {
        String prefix = "com.vivo.systemuiplugin.systemui.qs.";
        compactBrightness = loader.loadClass(prefix + "ui.VivoQsBrightnessSeekBar");
        compactVolume = loader.loadClass(prefix + "volume.VivoQsVolumeSeekBar");
        expandedBrightness = loader.loadClass(prefix + "ui.VivoQsBrightnessDetailSeekBar");
        expandedVolume = loader.loadClass(prefix + "volume.seekbar.VivoQsVolumeDetailSeekBar");
    }

    float pixels(View view, int dp) {
        float density = view.getResources().getDisplayMetrics().density;
        float original = dp * density;
        Class<?> type = view.getClass();
        if (type == compactBrightness || type == compactVolume) {
            int shortSide = Math.min(view.getWidth(), view.getHeight());
            if (shortSide > 0) {
                if (type == compactBrightness) brightnessWidthDp = shortSide / density;
                else volumeWidthDp = shortSide / density;
            }
            return original;
        }
        View track = view;
        if (type != expandedBrightness && type != expandedVolume) {
            if (!(view.getParent() instanceof View parent)) return original;
            type = parent.getClass();
            if (type != expandedBrightness && type != expandedVolume) return original;
            track = parent;
        }
        float reference = type == expandedBrightness ? brightnessWidthDp : volumeWidthDp;
        int side = Math.min(track.getWidth(), track.getHeight());
        if (reference <= 0 || side <= 0) return original;
        return Math.min(.5f, dp / reference) * side;
    }
}
