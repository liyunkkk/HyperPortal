// SPDX-License-Identifier: GPL-3.0-or-later
package com.github.leaf.hyperportal.view

import org.junit.Assert.*
import org.junit.Test

class DockViewportTest {
    private fun direction(x: Float, y: Float) =
        DockViewport.scrollDirection(x, y, 200f, 80f, 500f, 184f, 200f)

    @Test fun nativeViewportEdgesScrollAndItsMiddleDoesNot() {
        assertEquals(-1, direction(205f, 120f))
        assertEquals(1, direction(495f, 120f))
        assertEquals(0, direction(350f, 120f))
    }

    @Test fun outOfViewportPointsNeverScrollOrHit() {
        for ((x, y) in listOf(190f to 120f, 510f to 120f, 205f to 79f, 495f to 184f)) {
            assertEquals(0, direction(x, y))
            assertFalse(DockViewport.contains(x, y, 200f, 80f, 500f, 184f))
        }
    }

    @Test fun narrowCardsKeepDisjointEdgeBandsAndAnEmptyViewportIsInactive() {
        assertEquals(0, DockViewport.scrollDirection(10f, 10f, 0f, 0f, 20f, 20f, 200f))
        assertEquals(0, DockViewport.scrollDirection(0f, 0f, 0f, 0f, 0f, 0f, 200f))
    }
}
