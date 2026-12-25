// SPDX-License-Identifier: GPL-3.0-or-later
package com.github.leaf.hyperportal.system;

import java.util.List;

/** Narrow boundary for grants made immediately before a native dock drop. */
public final class PortalDropGrantPolicy {
    private PortalDropGrantPolicy() {}

    public static boolean canGrant(boolean dockDrag, boolean readRequested, String sourcePackage,
            String targetPackage, boolean activityWindow, boolean notifiedWindow) {
        return dockDrag && readRequested && "com.android.systemui".equals(sourcePackage)
                && targetPackage != null && !targetPackage.isEmpty()
                && !targetPackage.equals(sourcePackage) && activityWindow && notifiedWindow;
    }

    public static boolean isOwnFile(String scheme, String authority, List<String> path) {
        if (!"content".equals(scheme) || !"com.android.systemui.fileprovider".equals(authority)
                || path == null || path.size() != 2) return false;
        if (!"hyperportal_transfer_dock".equals(path.get(0))
                && !"hyperportal_incoming".equals(path.get(0))) return false;
        String name = path.get(1);
        return name != null && !name.isEmpty() && !name.startsWith("__")
                && !".".equals(name) && !"..".equals(name)
                && name.indexOf('/') < 0 && name.indexOf('\\') < 0;
    }
}
