package com.shilapi.xcertplay.hud

import org.junit.Assert.*
import org.junit.Test

class HudDiagnosticPublicationTest {
    @Test fun idleSamplingKeepsTransitionsImmediate() {
        val publication = HudDiagnosticPublication()
        val state = listOf("disabled", false)
        assertTrue(publication.shouldPublish(state, 0, true))
        assertFalse(publication.shouldPublish(state, 500_000_000, true))
        assertTrue(publication.shouldPublish(state, 5_000_000_000, true))
        assertTrue(publication.shouldPublish(listOf("clear_failed", false), 5_100_000_000, true))
    }

    @Test fun activeSamplingAndClockResetRemainObservable() {
        val publication = HudDiagnosticPublication()
        val state = listOf("waiting_for_approach", true)
        assertTrue(publication.shouldPublish(state, 0, false))
        assertFalse(publication.shouldPublish(state, 500_000_000, false))
        assertTrue(publication.shouldPublish(state, 1_000_000_000, false))
        assertTrue(publication.shouldPublish(state, 0, false))
    }
}
