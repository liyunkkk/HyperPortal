// SPDX-License-Identifier: GPL-3.0-or-later
package com.github.leaf.hyperportal.transferdock

import com.github.leaf.hyperportal.transferdock.TransferDockPanelGesture.Owner
import org.junit.Assert.assertEquals
import org.junit.Test

class TransferDockPanelGestureTest {
    private fun gesture() = TransferDockPanelGesture(100f, 200f, 8)

    @Test
    fun aTapOrSmallJitterStaysWithThePanel() {
        val gesture = gesture()
        assertEquals(Owner.PENDING, gesture.move(101f, 198f))
        assertEquals(Owner.PENDING, gesture.move(108f, 192f))
    }

    @Test
    fun anUpwardSwipePassesToTheNativeIsland() {
        assertEquals(Owner.NATIVE, gesture().move(102f, 180f))
        assertEquals(Owner.NATIVE, gesture().move(120f, 180f))
    }

    @Test
    fun horizontalScrollingCannotBecomeACollapseWhenTheFingerTurnsUp() {
        for (x in listOf(80f, 120f)) {
            val gesture = gesture()
            assertEquals(Owner.PANEL, gesture.move(x, 198f))
            assertEquals(Owner.PANEL, gesture.move(x, 100f))
        }
    }

    @Test
    fun reversingAnUpwardSwipeStaysNativeForItsSpringBackAnimation() {
        val gesture = gesture()
        assertEquals(Owner.NATIVE, gesture.move(100f, 180f))
        assertEquals(Owner.NATIVE, gesture.move(100f, 205f))
    }

    @Test
    fun aDownwardGestureStaysWithThePanel() {
        val gesture = gesture()
        assertEquals(Owner.PANEL, gesture.move(100f, 220f))
        assertEquals(Owner.PANEL, gesture.move(100f, 160f))
    }

    @Test
    fun aStartedDragOrMultiplePointersCannotTriggerNativeCollapse() {
        val gesture = gesture()
        gesture.keepInPanel()
        assertEquals(Owner.PANEL, gesture.move(100f, 140f))
    }
}
