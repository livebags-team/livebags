package com.castlemints.livebags

import com.castlemints.livebags.live.LiveUpdates
import org.junit.Assert.assertEquals
import org.junit.Test

class CompactCardTest {
    @Test
    fun dollarPnlFitsTheCompactCard() {
        assertEquals("+$0.18", LiveUpdates.compactUsd(0.1782))
        assertEquals("−$12.40", LiveUpdates.compactUsd(-12.4))
        assertEquals("+$1.2K", LiveUpdates.compactUsd(1_234.0))
        assertEquals("+$0.00", LiveUpdates.compactUsd(0.004))
        assertEquals("−$0.00", LiveUpdates.compactUsd(-0.003))
    }

    @Test
    fun hintNamesTheBag() {
        assertEquals("Tap the bag to close →", LiveUpdates.tapHint(wallet = false))
        assertEquals("Tap the bag to sell →", LiveUpdates.tapHint(wallet = true))
    }

    @Test
    fun arrowFlipsTheCardAndBack() {
        val id = "flip"
        com.castlemints.livebags.live.CardDetails.set(id, false)
        org.junit.Assert.assertTrue(com.castlemints.livebags.live.CardDetails.toggle(id))
        org.junit.Assert.assertTrue(com.castlemints.livebags.live.CardDetails.isOpen(id))
        org.junit.Assert.assertFalse(com.castlemints.livebags.live.CardDetails.toggle(id))
        org.junit.Assert.assertFalse(com.castlemints.livebags.live.CardDetails.isOpen(id))
    }

    @Test
    fun statusShrinksToSitBesideTheBar() {
        assertEquals("▼ 7% to stop-loss", LiveUpdates.shortStatus("▼ 7% of the way to stop-loss"))
        assertEquals("▲ 40% to take-profit", LiveUpdates.shortStatus("▲ 40% of the way to take-profit"))
        assertEquals("⚠ Near stop-loss · 85%", LiveUpdates.shortStatus("⚠ Close to stop-loss · 85% of the way"))
    }
}
