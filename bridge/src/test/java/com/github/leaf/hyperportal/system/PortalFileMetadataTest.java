// SPDX-License-Identifier: GPL-3.0-or-later
package com.github.leaf.hyperportal.system;

import org.junit.Test;

import static org.junit.Assert.*;

public class PortalFileMetadataTest {
    private static final String DOCK =
            "content://com.android.systemui.fileprovider/hyperportal_transfer_dock/item-id";
    private static final String INCOMING =
            "content://com.android.systemui.fileprovider/hyperportal_incoming/drag.png";

    @Test
    public void weChatAllColumnsQueryReturnsContentUriForBothFileNamespaces() {
        for (String uri : new String[]{DOCK, INCOMING}) {
            PortalFileMetadata metadata = PortalFileMetadata.forQuery(uri, "image.png", 324339L, null);
            assertArrayEquals(new String[]{"_data", "_display_name", "_size"}, metadata.columns);
            assertArrayEquals(new Object[]{uri, "image.png", 324339L}, metadata.values);
            assertTrue(((String) metadata.values[0]).startsWith("content://"));
        }
    }

    @Test
    public void emptyProjectionHasTheSameCompatibilityAsNullProjection() {
        PortalFileMetadata metadata = PortalFileMetadata.forQuery(DOCK, "image.gif", 12L, new String[0]);
        assertArrayEquals(new String[]{"_data", "_display_name", "_size"}, metadata.columns);
        assertArrayEquals(new Object[]{DOCK, "image.gif", 12L}, metadata.values);
    }

    @Test
    public void weiboExplicitDataQueryOmitsDataSoItFallsBackToReadingTheStream() {
        for (String uri : new String[]{DOCK, INCOMING}) {
            PortalFileMetadata metadata = PortalFileMetadata.forQuery(uri, "image.png", 12L,
                    new String[]{"_data"});
            assertArrayEquals(new String[]{"_display_name"}, metadata.columns);
            assertArrayEquals(new Object[]{"image.png"}, metadata.values);
        }
    }

    @Test
    public void explicitOpenableColumnsRetainOrderAndCorrectValueTypes() {
        PortalFileMetadata metadata = PortalFileMetadata.forQuery(DOCK, "image.png", 324339L,
                new String[]{"_size", "_display_name"});
        assertArrayEquals(new String[]{"_size", "_display_name"}, metadata.columns);
        assertArrayEquals(new Object[]{324339L, "image.png"}, metadata.values);
    }

    @Test
    public void mixedProjectionDoesNotLeakPrivatePathsOrCreateDuplicateColumns() {
        PortalFileMetadata metadata = PortalFileMetadata.forQuery(INCOMING, "image.png", 12L,
                new String[]{null, "_data", "unknown", "_size", "_size", "_display_name"});
        assertArrayEquals(new String[]{"unknown", "_size", "_display_name"}, metadata.columns);
        assertArrayEquals(new Object[]{null, 12L, "image.png"}, metadata.values);
    }

    @Test
    public void nullOnlyProjectionStillHasAUsableDisplayName() {
        PortalFileMetadata metadata = PortalFileMetadata.forQuery(DOCK, "image.png", 0L,
                new String[]{null});
        assertArrayEquals(new String[]{"_display_name"}, metadata.columns);
        assertArrayEquals(new Object[]{"image.png"}, metadata.values);
    }
}
