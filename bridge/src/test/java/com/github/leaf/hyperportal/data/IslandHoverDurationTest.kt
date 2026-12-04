// SPDX-License-Identifier: GPL-3.0-or-later
package com.github.leaf.hyperportal.data

import org.junit.Assert.assertEquals
import org.junit.Test

class IslandHoverDurationTest {
    @Test fun clampsOutOfRangeDurationsBeforeRounding() {
        assertEquals(100, HyperPortalPreferences.normalizeIslandHoverDuration(Int.MIN_VALUE))
        assertEquals(2000, HyperPortalPreferences.normalizeIslandHoverDuration(Int.MAX_VALUE))
    }

    @Test fun roundsToTheNearestSliderStep() {
        assertEquals(100, HyperPortalPreferences.normalizeIslandHoverDuration(124))
        assertEquals(150, HyperPortalPreferences.normalizeIslandHoverDuration(125))
        assertEquals(500, HyperPortalPreferences.normalizeIslandHoverDuration(524))
        assertEquals(550, HyperPortalPreferences.normalizeIslandHoverDuration(525))
        assertEquals(2000, HyperPortalPreferences.normalizeIslandHoverDuration(1999))
    }

    @Test fun preservesDefaultAndEverySliderValue() {
        val default = HyperPortalPreferences.DEFAULT_ISLAND_HOVER_DURATION
        assertEquals(default, HyperPortalPreferences.normalizeIslandHoverDuration(default))
        for (duration in HyperPortalPreferences.MIN_ISLAND_HOVER_DURATION..
            HyperPortalPreferences.MAX_ISLAND_HOVER_DURATION step HyperPortalPreferences.ISLAND_HOVER_DURATION_STEP) {
            assertEquals(duration, HyperPortalPreferences.normalizeIslandHoverDuration(duration))
        }
    }
}
