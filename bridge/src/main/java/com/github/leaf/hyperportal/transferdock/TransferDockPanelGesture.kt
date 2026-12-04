// SPDX-License-Identifier: GPL-3.0-or-later
package com.github.leaf.hyperportal.transferdock

import kotlin.math.abs

/** Decide ownership once, so scrolling/dragging cannot turn into a native collapse. */
internal class TransferDockPanelGesture(
    private val downX: Float,
    private val downY: Float,
    private val touchSlop: Int,
) {
    enum class Owner { PENDING, PANEL, NATIVE }

    var owner = Owner.PENDING
        private set

    fun move(x: Float, y: Float): Owner {
        if (owner != Owner.PENDING) return owner
        val dx = abs(x - downX)
        val dy = y - downY
        if (dx > touchSlop || abs(dy) > touchSlop) {
            // Match the native interactor's direction test, including diagonal ties.
            owner = if (dy < 0 && -dy >= dx) Owner.NATIVE else Owner.PANEL
        }
        return owner
    }

    fun keepInPanel() {
        if (owner == Owner.PENDING) owner = Owner.PANEL
    }
}
