package com.aritxonly.myhypermodifier;

import android.content.SharedPreferences;
import android.view.View;
import java.util.WeakHashMap;

/** Classify only attached plugin views. Recompute after a RecyclerView detach/rebind. */
enum ControlCorner {
    DEFAULT("qs"), TILE("qs_tile"), CONNECTION("qs_connection"), BRIGHTNESS("qs_brightness"), VOLUME("qs_volume"), MUSIC("qs_music"), IOT("qs_iot");
    final String key;
    private int radius = -1;
    ControlCorner(String key) { this.key = key; }

    static final class Settings implements View.OnAttachStateChangeListener {
        private final WeakHashMap<View, ControlCorner> groups = new WeakHashMap<>();
        private boolean anyOverride;
        int read(SharedPreferences prefs, boolean active) {
            int mask = 0;
            anyOverride = false;
            for (ControlCorner group : values()) {
                int next = active ? prefs.getInt(group.key, -1) : -1;
                if (group.radius != next) mask |= 1 << group.ordinal();
                group.radius = next;
                anyOverride |= group != DEFAULT && next >= 0;
            }
            return mask;
        }

        int radius(View v) {
            if (!anyOverride) return DEFAULT.radius;
            return effective(group(v));
        }
        int detailRadius(View view) {
            if (!anyOverride && DEFAULT.radius < 0) return -1;
            ControlCorner group = group(view);
            return group == TILE || group == BRIGHTNESS || group == VOLUME ? effective(group) : -1;
        }
        int effective(ControlCorner group) {
            return group.radius >= 0 ? group.radius : DEFAULT.radius;
        }
        boolean changed(View v, int mask) {
            return changed(group(v), mask);
        }
        boolean changed(ControlCorner group, int mask) {
            return (mask & (1 << group.ordinal())) != 0 || ((mask & 1) != 0 && group.radius < 0);
        }
        private ControlCorner group(View v) {
            ControlCorner known = groups.get(v);
            if (known != null) return known;
            ControlCorner result = DEFAULT;
            for (View node = v; node != null; node = node.getParent() instanceof View parent ? parent : null) {
                String name = node.getClass().getName();
                if (name.endsWith("MixMusicContainer") || name.endsWith("MusicBridgeContainer")) { result = MUSIC; break; }
                if (name.endsWith("IotBridgeContainer")) { result = IOT; break; }
                if (name.endsWith("SuperQSTileViewImpl") || name.endsWith("PanelTileViewImpl")) result = TILE;
                if (name.endsWith("SuperQSFocusModeViewImpl") || name.endsWith("VivoFocusDetailItemView")
                        || name.endsWith("VivoFocusModeFake")) { result = TILE; break; }
                if (result == TILE && (name.endsWith("VivoQsBrightnessDetail") || name.endsWith("VivoVolumeDetail"))) break;
                if (name.contains("QsBrightness") || name.contains("QSBrightness")) { result = BRIGHTNESS; break; }
                if (name.contains("QsVolume") || name.contains("QSVolume")) { result = VOLUME; break; }
                if (name.endsWith("ConnectGroupTileViewImpl")) { result = CONNECTION; break; }
            }
            if (v.isAttachedToWindow()) {
                groups.put(v, result);
                v.addOnAttachStateChangeListener(this);
            }
            return result;
        }
        public void onViewAttachedToWindow(View v) {}
        public void onViewDetachedFromWindow(View v) {
            groups.remove(v);
            v.removeOnAttachStateChangeListener(this);
        }
    }
}
