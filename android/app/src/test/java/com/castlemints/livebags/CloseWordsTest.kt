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
        assertEquals("💰 Profit bagged", CloseWords.headline(Outcome.PROFIT))
        assertEquals("🌱 Lesson bagged", CloseWords.headline(Outcome.LOSS))
        assertEquals("Cut and closed at \$1.00. Live to trade another day.", CloseWords.line(Outcome.LOSS, "\$1.00"))
    }
}
