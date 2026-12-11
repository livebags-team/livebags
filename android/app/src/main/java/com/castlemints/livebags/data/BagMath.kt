package com.castlemints.livebags.data

import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * All position math lives here so it can be unit tested without Android.
 * Take-profit and stop-loss are LiveBags' own rules, not CoinGecko data.
 */
object BagMath {
    /** Resolution of the Live Update progress bar. */
    const val PROGRESS_MAX = 1000

    fun pnlPct(entry: Double, current: Double): Double =
        if (entry <= 0.0) 0.0 else (current - entry) / entry * 100.0

    fun pnlUsd(entry: Double, current: Double, amount: Double): Double = (current - entry) * amount

    fun takeProfitPrice(entry: Double, tpPct: Double): Double = entry * (1 + tpPct / 100.0)

    fun stopLossPrice(entry: Double, slPct: Double): Double = entry * (1 - slPct / 100.0)

    /**
     * How "full" the bag is, from -1 (at stop-loss) through 0 (at entry) to +1 (at take-profit).
     * Bagsy swells with it on a win and sags on a loss, so you feel the position before you read a number.
     */
    fun fullness(entry: Double, current: Double, tpPct: Double, slPct: Double): Float {
        val pct = pnlPct(entry, current)
        val f = if (pct >= 0) pct / tpPct.coerceAtLeast(0.01) else pct / slPct.coerceAtLeast(0.01)
        return f.coerceIn(-1.0, 1.0).toFloat()
    }

    /**
     * Width and height scale for Bagsy at a given [fullness]. Kept subtle (a few percent) and inside
     * a 0.92 resting size so the swollen bag still fits the space it was drawn for.
     * A full bag grows round; an empty one gets a little wider and shorter, like it slumped.
     */
    fun bagScale(fullness: Float): Pair<Float, Float> {
        val f = fullness.coerceIn(-1f, 1f)
        val up = f.coerceAtLeast(0f)
        val down = (-f).coerceAtLeast(0f)
        val base = 0.92f
        return base * (1f + 0.085f * up + 0.035f * down) to base * (1f + 0.085f * up - 0.09f * down)
    }

    enum class Outcome { NONE, TAKE_PROFIT, STOP_LOSS }

    fun outcome(entry: Double, current: Double, tpPct: Double, slPct: Double): Outcome = when {
        current >= takeProfitPrice(entry, tpPct) -> Outcome.TAKE_PROFIT
        current <= stopLossPrice(entry, slPct) -> Outcome.STOP_LOSS
        else -> Outcome.NONE
    }

    /**
     * Maps a bag onto the Live Update bar: [stop-loss ... entry ... take-profit].
     * The red segment runs from stop-loss to entry, the green one from entry to take-profit,
     * and [progress] is where the current price sits (clamped to the bar).
     */
    data class ProgressModel(val progress: Int, val entryPosition: Int, val lossLength: Int, val gainLength: Int)

    fun progressModel(entry: Double, current: Double, tpPct: Double, slPct: Double): ProgressModel {
        val low = stopLossPrice(entry, slPct)
        val high = takeProfitPrice(entry, tpPct)
        val span = high - low
        val entryPos = if (span <= 0) PROGRESS_MAX / 2 else ((entry - low) / span * PROGRESS_MAX).roundToInt()
        val clampedEntry = entryPos.coerceIn(1, PROGRESS_MAX - 1)
        val raw = if (span <= 0) clampedEntry.toDouble() else (current - low) / span * PROGRESS_MAX
        return ProgressModel(
            progress = raw.roundToInt().coerceIn(0, PROGRESS_MAX),
            entryPosition = clampedEntry,
            lossLength = clampedEntry,
            gainLength = PROGRESS_MAX - clampedEntry,
        )
    }

    /**
     * How far along the way to a target the price is, 0..100.
     * Positive side: share of the entry -> take-profit distance covered. Negative side: share of entry -> stop-loss.
     */
    fun towardTarget(entry: Double, current: Double, tpPct: Double, slPct: Double): Pair<Boolean, Int> {
        return if (current >= entry) {
            val span = takeProfitPrice(entry, tpPct) - entry
            true to (if (span <= 0) 0 else ((current - entry) / span * 100).roundToInt().coerceIn(0, 100))
        } else {
            val span = entry - stopLossPrice(entry, slPct)
            false to (if (span <= 0) 0 else ((entry - current) / span * 100).roundToInt().coerceIn(0, 100))
        }
    }

    /** Direction of the latest move from a short price history: +1 rising, -1 falling, 0 flat. */
    fun trend(history: List<Double>, lookback: Int = 4): Int {
        if (history.size < 2) return 0
        val last = history.last()
        val ref = history[maxOf(0, history.size - 1 - lookback)]
        return when {
            last > ref * 1.000001 -> 1
            last < ref * 0.999999 -> -1
            else -> 0
        }
    }

    /** Text for the status-bar chip. Kept to 7 characters or fewer. */
    fun chipText(pnlPct: Double): String {
        val sign = if (pnlPct >= 0) "+" else "−"
        val a = abs(pnlPct)
        val body = when {
            a >= 1000 -> "${(a / 1000).roundToInt()}k%"
            a >= 100 -> "${a.roundToInt()}%"
            else -> "${"%.1f".format(java.util.Locale.US, a)}%"
        }
        return sign + body
    }

    fun signedPct(p: Double): String {
        val sign = if (p >= 0) "+" else "−"
        return sign + "%.2f".format(java.util.Locale.US, abs(p)) + "%"
    }
}

/** Formatting helpers shared by the UI and notifications. */
object Fmt {
    /** Prices of long-tail tokens span 12 orders of magnitude; keep 4 significant digits. */
    fun usd(v: Double?): String {
        if (v == null || v.isNaN()) return "—"
        val a = abs(v)
        val sign = if (v < 0) "−" else ""
        val s = when {
            a == 0.0 -> "0"
            a >= 1_000_000_000 -> "%.2fB".format(java.util.Locale.US, a / 1_000_000_000)
            a >= 1_000_000 -> "%.2fM".format(java.util.Locale.US, a / 1_000_000)
            a >= 10_000 -> "%,.0f".format(java.util.Locale.US, a)
            a >= 1 -> "%,.2f".format(java.util.Locale.US, a)
            else -> BigDecimal(a).round(MathContext(4, RoundingMode.HALF_UP)).stripTrailingZeros().toPlainString()
        }
        return sign + "\$" + s
    }

    fun signedUsd(v: Double): String = (if (v >= 0) "+" else "−") + usd(abs(v))

    fun amount(v: Double): String {
        val a = abs(v)
        return when {
            a >= 1_000_000_000 -> "%.2fB".format(java.util.Locale.US, v / 1_000_000_000)
            a >= 1_000_000 -> "%.2fM".format(java.util.Locale.US, v / 1_000_000)
            a >= 1_000 -> "%,.0f".format(java.util.Locale.US, v)
            a >= 1 -> "%.2f".format(java.util.Locale.US, v)
            else -> BigDecimal(v).round(MathContext(4)).stripTrailingZeros().toPlainString()
        }
    }

    fun shortAddress(a: String): String = if (a.length <= 10) a else a.take(4) + "…" + a.takeLast(4)
}
