package com.aritxonly.myhypermodifier;

import android.content.res.Resources;
import android.view.View;
import android.view.ViewParent;

/** SystemUI owns these header views even when the control-center plugin hosts the split header. */
final class StatusIconHosts {
    private final int splitLeft, splitRight;
    private final int statusIcons, systemIcons, splitHeader, battery, splitBattery;

    StatusIconHosts(Resources resources) {
        statusIcons = id(resources, "statusIcons");
        systemIcons = id(resources, "system_icons");
        splitHeader = id(resources, "vivo_split_qs_status_icons_container");
        splitLeft = id(resources, "vivo_split_qs_status_icons_left");
        splitRight = id(resources, "vivo_split_qs_status_icons_right");
        battery = id(resources, "battery");
        splitBattery = id(resources, "vivo_split_qs_realbar_battery");
    }

    private static int id(Resources res, String name) {
        return res.getIdentifier(name, "id", "com.android.systemui");
    }

    boolean containsIcon(View view) {
        for (ViewParent p = view.getParent(); p instanceof View ancestor; p = ancestor.getParent()) {
            int id = ancestor.getId();
            if (id != 0 && (id == splitHeader || id == splitLeft || id == splitRight)) return true;
            if (statusIcons != 0 && id == statusIcons && ancestor.getParent() instanceof View host
                    && systemIcons != 0 && host.getId() == systemIcons) return true;
        }
        return false;
    }

    boolean isBattery(View meter) {
        if (battery != 0 && meter.getId() == battery && meter.getParent() instanceof View host)
            return systemIcons != 0 && host.getId() == systemIcons;
        return splitBattery != 0 && meter.getId() == splitBattery && containsIcon(meter);
    }
}
