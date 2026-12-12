package com.castlemints.livebags

import com.castlemints.livebags.data.CloseWords
import com.castlemints.livebags.data.CloseWords.Outcome
import org.junit.Assert.assertEquals
import org.junit.Test

class CloseWordsTest {
    @Test fun outcomes() {
        assertEquals(Outcome.PROFIT, CloseWords.outcome(0.41))
        assertEquals(Outcome.LOSS, CloseWords.outcome(-0.18))
        assertEquals(Outcome.EVEN, CloseWords.outcome(0.004))
        assertEquals(Outcome.EVEN, CloseWords.outcome(-0.004))
    }

    @Test fun words() {
        assertEquals("Profit bagged", CloseWords.headline(Outcome.PROFIT))
        assertEquals("Bag secured", CloseWords.headline(Outcome.EVEN))
        assertEquals("Bag closed", CloseWords.headline(Outcome.LOSS))
        assertEquals("BONK bag closed at \$1.00. Tap to see it.", CloseWords.line("BONK", "\$1.00"))
    }
}
