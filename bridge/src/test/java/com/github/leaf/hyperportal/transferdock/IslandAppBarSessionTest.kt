// SPDX-License-Identifier: GPL-3.0-or-later
package com.github.leaf.hyperportal.transferdock

import com.github.leaf.hyperportal.transferdock.IslandAppBarSession.DropDestination
import org.junit.Assert.*
import org.junit.Test

class IslandAppBarSessionTest {
    @Test fun acceptedAppFeedbackSurvivesLateDragEndButCannotDispatchAgain() {
        val session = IslandAppBarSession()
        session.begin()
        session.requestExpansion()
        session.expanded()
        assertEquals(DropDestination.APP_TARGET, session.claimDrop(true))
        assertTrue(session.confirmAppDrop())
        assertFalse(session.active)
        assertTrue(session.showing)
        session.finish(preserveFeedback = true) // native ENDED / broadcast state 0
        assertEquals(IslandAppBarSession.Phase.CONFIRMING, session.phase)
        assertEquals(DropDestination.NONE, session.claimDrop(true, true, true))
        assertFalse(session.begin())
        assertFalse(session.confirmAppDrop())
        session.finish() // animation completion, lock, disposal or config change
        assertFalse(session.showing)
    }

    @Test fun newPayloadCancelsOldFeedbackAndStartsAFreshSession() {
        val session = IslandAppBarSession()
        session.begin()
        session.expanded()
        session.claimDrop(true)
        session.confirmAppDrop()
        session.prepare()
        assertFalse(session.showing)
        assertTrue(session.begin())
        assertFalse(session.confirmAppDrop())
    }

    @Test fun summarySaveAndRejectedDropCannotStartAppFeedback() {
        for (save in listOf(false, true)) {
            val session = IslandAppBarSession()
            session.begin()
            session.claimDrop(false, saveEnabled = save, summaryHit = true)
            assertFalse(session.confirmAppDrop())
            session.finish(preserveFeedback = true)
            assertFalse(session.showing)
        }
    }

    @Test fun expansionSurvivesLossOfSummaryBounds() {
        val session = IslandAppBarSession()
        assertTrue(session.begin())
        assertTrue(session.requestExpansion())
        assertFalse(session.begin()) // duplicate state-1 broadcasts during animation
        assertEquals(IslandAppBarSession.Phase.EXPANDING, session.phase)
        session.expanded()
        assertEquals(DropDestination.APP_TARGET, session.claimDrop(true))
        assertEquals(DropDestination.NONE, session.claimDrop(true))
    }

    @Test fun noTargetOrAnimationOnlyDropIsRejectedAndTerminal() {
        for (expand in listOf(false, true)) {
            val session = IslandAppBarSession()
            session.begin()
            session.requestExpansion()
            if (expand) session.expanded()
            assertEquals(DropDestination.NONE, session.claimDrop(false))
            assertFalse(session.begin())
            assertEquals(DropDestination.NONE, session.claimDrop(true))
        }
        val session = IslandAppBarSession()
        session.begin()
        session.requestExpansion()
        assertEquals(DropDestination.NONE, session.claimDrop(true)) // fake transition view is not interactive
    }

    @Test fun cancellationCannotBeRevivedUntilANewPayload() {
        val session = IslandAppBarSession()
        session.begin()
        session.finish()
        session.expanded()
        assertFalse(session.active)
        assertFalse(session.begin())
        session.prepare()
        assertTrue(session.begin())
    }

    @Test fun failedNativeExpansionCanRetryWithoutLosingTheDrag() {
        val session = IslandAppBarSession()
        session.begin()
        session.requestExpansion()
        session.expansionFailed()
        assertTrue(session.active)
        assertTrue(session.requestExpansion())
        session.expanded()
        assertEquals(DropDestination.APP_TARGET, session.claimDrop(true))
    }

    @Test fun releaseOnSummarySavesOnceAndCannotAlsoLaunchAnApp() {
        val session = IslandAppBarSession()
        session.begin()
        assertEquals(DropDestination.TRANSFER_DOCK,
            session.claimDrop(validTarget = false, saveEnabled = true, summaryHit = true))
        session.expanded() // late native layout cannot revive an already saved drag
        assertEquals(DropDestination.NONE,
            session.claimDrop(validTarget = true, saveEnabled = true, summaryHit = true))
        assertFalse(session.begin())
    }

    @Test fun releaseOutsideSummaryOrWithIslandDockDisabledDoesNotSave() {
        for ((enabled, hit) in listOf(true to false, false to true, false to false)) {
            val session = IslandAppBarSession()
            session.begin()
            assertEquals(DropDestination.NONE,
                session.claimDrop(validTarget = false, saveEnabled = enabled, summaryHit = hit))
        }
    }

    @Test fun dwellThenReleaseOnAnAppOnlyLaunchesTheApp() {
        val session = IslandAppBarSession()
        session.begin()
        session.requestExpansion()
        session.expanded()
        assertEquals(DropDestination.APP_TARGET,
            session.claimDrop(validTarget = true, saveEnabled = true, summaryHit = true))
        assertEquals(DropDestination.NONE,
            session.claimDrop(validTarget = false, saveEnabled = true, summaryHit = true))
    }

    @Test fun expandingOrBlankExpandedDropsNeverFallBackToSaving() {
        for (expanded in listOf(false, true)) {
            val session = IslandAppBarSession()
            session.begin()
            session.requestExpansion()
            if (expanded) session.expanded()
            assertEquals(DropDestination.NONE,
                session.claimDrop(validTarget = false, saveEnabled = true, summaryHit = true))
        }
    }
}
