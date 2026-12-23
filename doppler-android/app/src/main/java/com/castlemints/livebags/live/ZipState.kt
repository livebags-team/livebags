package com.castlemints.livebags.live

import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import java.util.concurrent.ConcurrentHashMap

/**
 * "Secure the bag" from the Live Update. The user picks how a bag closes there:
 *  - two taps (default): the first tap zips Bagsy halfway (armed), a second tap within [ARM_MS] zips him
 *    shut and closes the bag, so a stray pocket tap can't close a trade;
 *  - one tap: a single tap zips him all the way shut and closes the bag.
 * Lives in memory; the tracker service renders the frames and closes the bag when the zip is done.
 */
object ZipState {
    const val ARM_MS = 6_000L
    /** Zipper run from half to shut (second of two taps). */
    const val ZIP_MS = 900L
    /** Zipper run from open to shut (one-tap mode). */
    const val FULL_ZIP_MS = 1_300L
    /** Pause on the shut zipper before the bag closes. */
    const val SETTLE_MS = 500L
    /** Zipper run from open to half (first of two taps). */
    const val ARM_SLIDE_MS = 300L
    /** Kept for callers that only know the two-tap timing. */
    const val CLOSE_MS = ZIP_MS + SETTLE_MS

    enum class Taps { ONE, TWO }

    enum class Tap { ARMED, CLOSING, BUSY }

    private const val PREFS = "zip"
    private const val KEY_TAPS = "close_taps"

    /** How a bag closes from the Live Update. Two taps unless the user picked one. */
    fun taps(context: Context): Taps =
        if (context.getSharedPreferences(PREFS, 0).getInt(KEY_TAPS, 2) == 1) Taps.ONE else Taps.TWO

    fun setTaps(context: Context, taps: Taps) =
        context.getSharedPreferences(PREFS, 0).edit { putInt(KEY_TAPS, if (taps == Taps.ONE) 1 else 2) }

    data class Frame(
        val zip: Float = 0f,
        val armed: Boolean = false,
        val closing: Boolean = false,
        val sparkle: Boolean = false,
        val done: Boolean = false,
        /** Wallet bag waiting on the wallet: zipper held half way, no time-out. */
        val held: Boolean = false,
        /** Where a wallet zip-to-sell is, for the card's status line. */
        val stage: Stage? = null,
    )

    /** Wallet zip-to-sell stages shown on the card: waiting for approval, sent, confirmed on chain. */
    enum class Stage { APPROVE, CONFIRMING, CONFIRMED }

    private val stages = ConcurrentHashMap<String, Stage>()

    /** "Fingerprint to sell": when a bag was armed with the phone locked (its second tap then needs the unlock). */
    private val lockedArms = ConcurrentHashMap<String, Long>()
    fun markLockedArm(bagId: String, now: Long = System.currentTimeMillis()) { lockedArms[bagId] = now }
    /** True when the bag was armed on the locked screen in the last minute: reaching the sale meant unlocking. */
    fun armedWhileLocked(bagId: String, now: Long = System.currentTimeMillis()): Boolean =
        lockedArms.remove(bagId)?.let { now - it < 60_000 } ?: false

    /** Moves a wallet bag's zip-to-sell to [stage] and redraws its card. */
    fun stage(bagId: String, stage: Stage) {
        stages[bagId] = stage
        ticks.value = ticks.value + 1
    }

    private val armedAt = ConcurrentHashMap<String, Long>()
    private val closingAt = ConcurrentHashMap<String, Long>()
    /** Where the zipper starts its closing run: 0.5 after an armed tap, 0 in one-tap mode. */
    private val closingFrom = ConcurrentHashMap<String, Float>()

    /** Bumped on every tap so the tracker redraws at once. */
    val ticks = MutableStateFlow(0)

    /** Registers a tap on a bag's Live Update and says what it did. */
    fun tap(bagId: String, taps: Taps = Taps.TWO, now: Long = System.currentTimeMillis()): Tap {
        if (closingAt.containsKey(bagId)) return Tap.BUSY
        val armed = armedAt[bagId]
        val result = when {
            taps == Taps.ONE -> {
                armedAt.remove(bagId)
                closingFrom[bagId] = if (armed != null && now - armed < ARM_MS) 0.5f else 0f
                closingAt[bagId] = now
                Tap.CLOSING
            }
            armed != null && now - armed < ARM_MS -> {
                armedAt.remove(bagId)
                closingFrom[bagId] = 0.5f
                closingAt[bagId] = now
                Tap.CLOSING
            }
            else -> {
                armedAt[bagId] = now
                Tap.ARMED
            }
        }
        ticks.value = ticks.value + 1
        return result
    }

    /** Wallet bags: hold the zipper half way (no time-out) while the wallet approval and sale run. */
    private val held = ConcurrentHashMap<String, Long>()

    fun hold(bagId: String, now: Long = System.currentTimeMillis()) {
        armedAt.remove(bagId)
        closingAt.remove(bagId)
        held[bagId] = now
        ticks.value = ticks.value + 1
    }

    /** The sale confirmed: run the rest of the zip shut. */
    fun finish(bagId: String, now: Long = System.currentTimeMillis()) {
        held.remove(bagId)
        stages[bagId] = Stage.CONFIRMED
        closingFrom[bagId] = 0.5f
        closingAt[bagId] = now
        ticks.value = ticks.value + 1
    }

    /** How long the closing run takes from [from] to shut. */
    fun zipMs(from: Float): Long = if (from < 0.25f) FULL_ZIP_MS else ZIP_MS

    fun frame(bagId: String, now: Long = System.currentTimeMillis()): Frame {
        closingAt[bagId]?.let { t ->
            val e = now - t
            val from = closingFrom[bagId] ?: 0.5f
            val run = zipMs(from)
            val zip = from + (1f - from) * (e / run.toFloat()).coerceIn(0f, 1f)
            return Frame(zip = zip, closing = true, sparkle = e >= run, done = e >= run + SETTLE_MS, stage = stages[bagId])
        }
        held[bagId]?.let { t ->
            return Frame(zip = if (now - t < ARM_SLIDE_MS) 0.3f else 0.5f, held = true, stage = stages[bagId] ?: Stage.APPROVE)
        }
        armedAt[bagId]?.let { t ->
            val e = now - t
            if (e >= ARM_MS) {
                armedAt.remove(bagId)
                return Frame()
            }
            // Slide in quickly, then hold half-zipped while waiting for the second tap.
            return Frame(zip = if (e < ARM_SLIDE_MS) 0.3f else 0.5f, armed = true)
        }
        return Frame()
    }

    fun active(): Boolean = armedAt.isNotEmpty() || closingAt.isNotEmpty() || held.isNotEmpty()

    fun clear(bagId: String) {
        held.remove(bagId)
        stages.remove(bagId)
        armedAt.remove(bagId)
        closingAt.remove(bagId)
        closingFrom.remove(bagId)
        ticks.value = ticks.value + 1
    }
}
