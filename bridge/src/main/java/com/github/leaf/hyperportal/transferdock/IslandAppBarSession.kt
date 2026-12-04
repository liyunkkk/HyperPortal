// SPDX-License-Identifier: GPL-3.0-or-later
package com.github.leaf.hyperportal.transferdock

/** A terminal session cannot be revived by delayed position broadcasts. */
internal class IslandAppBarSession {
    enum class Phase { IDLE, HINT, EXPANDING, EXPANDED, CONFIRMING, FINISHED }
    enum class DropDestination { NONE, TRANSFER_DOCK, APP_TARGET }
    var phase = Phase.IDLE
        private set
    val active get() = phase == Phase.HINT || phase == Phase.EXPANDING || phase == Phase.EXPANDED
    val showing get() = active || phase == Phase.CONFIRMING
    private var lastDestination = DropDestination.NONE

    fun prepare() {
        phase = Phase.IDLE
        lastDestination = DropDestination.NONE
    }
    fun begin(): Boolean {
        if (phase != Phase.IDLE) return false
        phase = Phase.HINT
        return true
    }
    fun requestExpansion(): Boolean {
        if (phase != Phase.HINT) return false
        phase = Phase.EXPANDING
        return true
    }
    fun expanded() {
        if (active) phase = Phase.EXPANDED
    }
    fun expansionFailed() {
        if (phase == Phase.EXPANDING) phase = Phase.HINT
    }
    fun claimDrop(
        validTarget: Boolean,
        saveEnabled: Boolean = false,
        summaryHit: Boolean = false,
    ): DropDestination {
        if (!active) return DropDestination.NONE
        val destination = when {
            phase == Phase.HINT && saveEnabled && summaryHit -> DropDestination.TRANSFER_DOCK
            phase == Phase.EXPANDED && validTarget -> DropDestination.APP_TARGET
            else -> DropDestination.NONE
        }
        phase = Phase.FINISHED
        lastDestination = destination
        return destination
    }
    fun confirmAppDrop(): Boolean {
        if (phase != Phase.FINISHED || lastDestination != DropDestination.APP_TARGET) return false
        phase = Phase.CONFIRMING
        lastDestination = DropDestination.NONE
        return true
    }
    fun finish(preserveFeedback: Boolean = false) {
        if (preserveFeedback && phase == Phase.CONFIRMING) return
        phase = Phase.FINISHED
        lastDestination = DropDestination.NONE
    }
}
