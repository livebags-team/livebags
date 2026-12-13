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
}
