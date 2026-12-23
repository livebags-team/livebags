package com.castlemints.livebags

import com.castlemints.livebags.haptics.Haptics
import com.castlemints.livebags.live.ZipState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ZipStateTest {
    @Test
    fun twoTapsArmThenClose() {
        val id = "two"
        ZipState.clear(id)
        assertEquals(ZipState.Tap.ARMED, ZipState.tap(id, ZipState.Taps.TWO, now = 1_000))
        val armed = ZipState.frame(id, now = 1_000 + ZipState.ARM_SLIDE_MS)
        assertTrue(armed.armed)
        assertEquals(0.5f, armed.zip, 0.001f)
        assertEquals(ZipState.Tap.CLOSING, ZipState.tap(id, ZipState.Taps.TWO, now = 2_000))
        assertEquals(ZipState.Tap.BUSY, ZipState.tap(id, ZipState.Taps.TWO, now = 2_100))
        val mid = ZipState.frame(id, now = 2_000 + ZipState.ZIP_MS / 2)
        assertTrue(mid.zip > 0.5f && mid.zip < 1f)
        assertFalse(mid.done)
        assertTrue(ZipState.frame(id, now = 2_000 + ZipState.ZIP_MS + ZipState.SETTLE_MS).done)
        ZipState.clear(id)
    }

    @Test
    fun twoTapsTooSlowRearms() {
        val id = "slow"
        ZipState.clear(id)
        ZipState.tap(id, ZipState.Taps.TWO, now = 0)
        assertEquals(ZipState.Tap.ARMED, ZipState.tap(id, ZipState.Taps.TWO, now = ZipState.ARM_MS + 1))
        ZipState.clear(id)
    }

    @Test
    fun oneTapZipsAllTheWay() {
        val id = "one"
        ZipState.clear(id)
        assertEquals(ZipState.Tap.CLOSING, ZipState.tap(id, ZipState.Taps.ONE, now = 0))
        assertEquals(0f, ZipState.frame(id, now = 0).zip, 0.001f)
        val half = ZipState.frame(id, now = ZipState.FULL_ZIP_MS / 2)
        assertEquals(0.5f, half.zip, 0.01f)
        assertFalse(ZipState.frame(id, now = ZipState.FULL_ZIP_MS).done)
        assertTrue(ZipState.frame(id, now = ZipState.FULL_ZIP_MS + ZipState.SETTLE_MS).done)
        ZipState.clear(id)
    }

    @Test
    fun buzzMatchesTheZipper() {
        Haptics.ZipRun.values().forEach { run ->
            val (gaps, levels) = Haptics.zipPlan(run)
            assertEquals(run.ticks, gaps.size)
            // The ticks span the same time as the zipper run they go with.
            assertTrue(kotlin.math.abs(gaps.sum() - run.ms) <= run.ms / run.ticks)
            assertTrue(levels.toList().zipWithNext().all { (a, b) -> b >= a })
        }
        Haptics.ZipRun.values().forEach { run ->
            val (timings, amps) = Haptics.zipWaveform(run)
            assertEquals(timings.size, amps.size)
            // Strong enough to feel: every tooth at least 70% power, ending on a full-power hit of 90 ms or more.
            assertTrue(amps.filter { it > 0 }.all { it >= 178 })
            assertEquals(255, amps.last())
            assertTrue(timings.zip(amps.toTypedArray()).filter { it.second == 255 }.maxOf { it.first } >= 90L)
        }
        assertEquals(ZipState.FULL_ZIP_MS, Haptics.ZipRun.FULL.ms)
        assertEquals(ZipState.ZIP_MS, Haptics.ZipRun.SHUT.ms)
        assertEquals(ZipState.ARM_SLIDE_MS, Haptics.ZipRun.HALF.ms)
    }
}
