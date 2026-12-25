// SPDX-License-Identifier: GPL-3.0-or-later
package com.github.leaf.hyperportal.system;

import org.junit.Test;
import java.util.Arrays;
import static org.junit.Assert.*;

public class PortalDropGrantPolicyTest {
    @Test
    public void grantOnlyTheActivityThatReceivedDragStarted() {
        assertTrue(PortalDropGrantPolicy.canGrant(true, true, "com.android.systemui",
                "com.tencent.mm", true, true));
        assertTrue(PortalDropGrantPolicy.canGrant(true, true, "com.android.systemui",
                "com.sina.weibo", true, true));
        assertFalse(PortalDropGrantPolicy.canGrant(true, true, "com.android.systemui",
                "com.tencent.mm", true, false));
        assertFalse(PortalDropGrantPolicy.canGrant(true, true, "com.android.systemui",
                "com.tencent.mm", false, true));
    }

    @Test
    public void unmarkedDragsAndOtherSourcesCannotEscalatePermissions() {
        assertFalse(PortalDropGrantPolicy.canGrant(false, true, "com.android.systemui",
                "com.tencent.mm", true, true));
        assertFalse(PortalDropGrantPolicy.canGrant(true, false, "com.android.systemui",
                "com.tencent.mm", true, true));
        assertFalse(PortalDropGrantPolicy.canGrant(true, true, "untrusted.app",
                "com.tencent.mm", true, true));
        assertFalse(PortalDropGrantPolicy.canGrant(true, true, "com.android.systemui",
                "com.android.systemui", true, true));
        assertFalse(PortalDropGrantPolicy.canGrant(true, true, "com.android.systemui",
                null, true, true));
    }

    @Test
    public void allowOnlyOurTwoFileNamespaces() {
        assertTrue(own("content", "com.android.systemui.fileprovider", "hyperportal_transfer_dock", "id"));
        assertTrue(own("content", "com.android.systemui.fileprovider", "hyperportal_incoming", "drag.gif"));
        assertFalse(own("file", "com.android.systemui.fileprovider", "hyperportal_transfer_dock", "id"));
        assertFalse(own("content", "external.provider", "hyperportal_transfer_dock", "id"));
        assertFalse(own("content", "com.android.systemui.fileprovider", "other_files", "id"));
    }

    @Test
    public void excludeControlEndpointsAndInvalidNames() {
        for (String name : new String[]{"__config__", "__status__", "__commit__", "", ".", "..", "a/b", "a\\b"}) {
            assertFalse(name, own("content", "com.android.systemui.fileprovider", "hyperportal_incoming", name));
        }
        assertFalse(PortalDropGrantPolicy.isOwnFile("content", "com.android.systemui.fileprovider", null));
        assertFalse(PortalDropGrantPolicy.isOwnFile("content", "com.android.systemui.fileprovider",
                Arrays.asList("hyperportal_transfer_dock", "id", "extra")));
    }

    private static boolean own(String scheme, String authority, String directory, String name) {
        return PortalDropGrantPolicy.isOwnFile(scheme, authority, Arrays.asList(directory, name));
    }
}
