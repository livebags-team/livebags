package com.castlemints.livebags

import com.castlemints.livebags.data.BagMath
import com.castlemints.livebags.data.Fmt
import com.castlemints.livebags.haptics.Haptics
import org.junit.Assert.assertEquals
import org.junit.Test

class BagMathTest {
    private val eps = 1e-9

    @Test fun pnlMath() {
        assertEquals(10.0, BagMath.pnlPct(2.0, 2.2), 1e-6)
        assertEquals(-50.0, BagMath.pnlPct(2.0, 1.0), eps)
        assertEquals(0.0, BagMath.pnlPct(0.0, 1.0), eps)
        assertEquals(20.0, BagMath.pnlUsd(1.0, 1.2, 100.0), 1e-6)
    }

    @Test fun bagFullness() {
        assertEquals(0f, BagMath.fullness(1.0, 1.0, 10.0, 10.0), 1e-6f)
        assertEquals(0.5f, BagMath.fullness(1.0, 1.05, 10.0, 10.0), 1e-4f)
        assertEquals(1f, BagMath.fullness(1.0, 3.0, 10.0, 10.0), 1e-6f)
        assertEquals(-0.5f, BagMath.fullness(1.0, 0.9, 10.0, 20.0), 1e-4f)
        assertEquals(-1f, BagMath.fullness(1.0, 0.1, 10.0, 10.0), 1e-6f)
        val (rx, ry) = BagMath.bagScale(0f)
        val (fx, fy) = BagMath.bagScale(1f)
        val (sx, sy) = BagMath.bagScale(-1f)
        assertEquals(rx, ry, 1e-6f)
        // Full: bigger both ways but never past the space it was drawn for.
        org.junit.Assert.assertTrue(fx > rx && fy > ry && fx <= 1f && fy <= 1f)
        // Empty: wider and shorter.
        org.junit.Assert.assertTrue(sx > rx && sy < ry)
    }

    @Test fun targets() {
        assertEquals(1.1, BagMath.takeProfitPrice(1.0, 10.0), 1e-12)
        assertEquals(0.95, BagMath.stopLossPrice(1.0, 5.0), 1e-12)
        assertEquals(BagMath.Outcome.NONE, BagMath.outcome(1.0, 1.05, 10.0, 10.0))
        assertEquals(BagMath.Outcome.TAKE_PROFIT, BagMath.outcome(1.0, 1.1, 10.0, 10.0))
        assertEquals(BagMath.Outcome.STOP_LOSS, BagMath.outcome(1.0, 0.89, 10.0, 10.0))
    }

    @Test fun progressSymmetricTargetsPutEntryInTheMiddle() {
        val m = BagMath.progressModel(entry = 1.0, current = 1.0, tpPct = 10.0, slPct = 10.0)
        assertEquals(500, m.entryPosition)
        assertEquals(500, m.progress)
        assertEquals(BagMath.PROGRESS_MAX, m.lossLength + m.gainLength)
    }

    @Test fun progressAsymmetricTargets() {
        // SL -5% at 0.95, TP +15% at 1.15: entry sits a quarter of the way along.
        val m = BagMath.progressModel(entry = 1.0, current = 1.10, tpPct = 15.0, slPct = 5.0)
        assertEquals(250, m.entryPosition)
        assertEquals(750, m.progress)
    }

    @Test fun progressClampsBeyondTargets() {
        assertEquals(BagMath.PROGRESS_MAX, BagMath.progressModel(1.0, 5.0, 10.0, 10.0).progress)
        assertEquals(0, BagMath.progressModel(1.0, 0.0001, 10.0, 10.0).progress)
    }

    @Test fun progressWorksForTinyLongTailPrices() {
        val m = BagMath.progressModel(entry = 0.0000231, current = 0.0000231 * 1.05, tpPct = 10.0, slPct = 10.0)
        assertEquals(750, m.progress)
    }

    @Test fun chipTextStaysShort() {
        assertEquals("+4.2%", BagMath.chipText(4.24))
        assertEquals("−12.5%", BagMath.chipText(-12.5))
        assertEquals("+250%", BagMath.chipText(250.0))
        assertEquals("+3k%", BagMath.chipText(3400.0))
        listOf(-99.99, 0.0, 9.99, 99.9, 999.0, 12345.0).forEach { assert(BagMath.chipText(it).length <= 7) }
    }

    @Test fun usdFormatting() {
        assertEquals("$0.00002312", Fmt.usd(0.000023123))
        assertEquals("$1.50", Fmt.usd(1.5))
        assertEquals("$12,345", Fmt.usd(12345.4))
        assertEquals("$2.50M", Fmt.usd(2_500_000.0))
        assertEquals("−$3.00", Fmt.usd(-3.0))
        assertEquals("—", Fmt.usd(null))
    }
}

class HapticsCueTest {
    private val H = Haptics

    @Test fun noCueWithoutHistoryOrWhenStepUnchanged() {
        assertEquals(null, H.cueFor(null, 2.5, 10.0, 10.0, 1.0))
        assertEquals(null, H.cueFor(2, 2.9, 10.0, 10.0, 1.0))
    }

    @Test fun stepUpAndDown() {
        assertEquals(Haptics.Cue.RISE, H.cueFor(2, 3.1, 10.0, 10.0, 1.0))
        assertEquals(Haptics.Cue.FALL, H.cueFor(0, -0.2, 10.0, 10.0, 1.0))
    }

    @Test fun nearTargetsWinOverSteps() {
        assertEquals(Haptics.Cue.NEAR_TP, H.cueFor(8, 9.2, 10.0, 10.0, 1.0))
        assertEquals(Haptics.Cue.NEAR_SL, H.cueFor(-9, -9.4, 10.0, 10.0, 1.0))
    }
}

class TradeMathTest {
    private val T = com.castlemints.livebags.trade.TradeMath

    @Test fun weiForUsd() {
        assertEquals(java.math.BigInteger("50000000000000000"), T.weiFor(100.0, 2000.0))
        assertEquals(java.math.BigInteger("3333333333333333"), T.weiFor(10.0, 3000.0))
    }

    @Test fun baseUnitsRoundDown() {
        assertEquals("1234567", T.toBaseUnits(1.2345679, 6))
        assertEquals("53140000000", T.toBaseUnits(53_140_000.0, 3))
        assertEquals(1.5, T.fromBaseUnits("1500000", 6), 1e-12)
    }

    @Test fun fillAndSalePrices() {
        // 0.05 ETH at $2000 = $100 for 50M tokens (18 decimals) -> $0.000002 each
        assertEquals(0.000002, T.fillPriceUsd("50000000000000000", 18, 2000.0, "50000000000000000000000000", 18), 1e-15)
        assertEquals(0.000002, T.salePriceUsd("50000000000000000000000000", 18, "50000000000000000", 18, 2000.0), 1e-15)
        assertEquals(0.0, T.fillPriceUsd("500", 18, 2000.0, "0", 18), 0.0)
    }

    @Test fun ethText() {
        assertEquals("0.0123 ETH", T.ethText(0.0123))
        assertEquals("0.000012 ETH", T.ethText(0.000012))
    }
}

class ProgressTextTest {
    @Test fun towardTarget() {
        assertEquals(true to 50, BagMath.towardTarget(1.0, 1.05, 10.0, 10.0))
        assertEquals(false to 30, BagMath.towardTarget(1.0, 0.97, 10.0, 10.0))
        assertEquals(true to 100, BagMath.towardTarget(1.0, 1.5, 10.0, 10.0))
        assertEquals(true to 0, BagMath.towardTarget(1.0, 1.0, 10.0, 10.0))
    }

    @Test fun trend() {
        assertEquals(1, BagMath.trend(listOf(1.0, 1.0, 1.0, 1.0, 1.01)))
        assertEquals(-1, BagMath.trend(listOf(1.0, 1.0, 0.99)))
        assertEquals(0, BagMath.trend(listOf(1.0, 1.0)))
        assertEquals(0, BagMath.trend(listOf(1.0)))
    }

    @Test fun smallHapticSteps() {
        assertEquals(Haptics.Cue.RISE, Haptics.cueFor(2, 0.61, 10.0, 10.0, 0.2))
        assertEquals(null, Haptics.cueFor(0, 20.0, 100.0, 50.0, 25.0))
        assertEquals(Haptics.Cue.RISE, Haptics.cueFor(0, 26.0, 100.0, 50.0, 25.0))
    }
}

class SellAmountTest {
    @org.junit.Test
    fun sellsTheSmallerOfBagAndWallet() {
        val t = com.castlemints.livebags.trade.TradeMath
        // Buy filled a little under its quote: sell what the wallet really holds.
        org.junit.Assert.assertEquals("31699000", t.sellAmountRaw("31734000", "31699000"))
        // Wallet holds more of the token than this bag (e.g. older holdings): sell only the bag.
        org.junit.Assert.assertEquals("31734000", t.sellAmountRaw("31734000", "90000000"))
        org.junit.Assert.assertEquals("0", t.sellAmountRaw("100", "0"))
    }
}
