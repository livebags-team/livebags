package com.castlemints.livebags.data

import kotlin.math.abs

/**
 * What LiveBags says when a bag is zipped shut. A win is "Profit bagged"; a loss is framed as a
 * disciplined exit ("Lesson bagged", live to trade another day) rather than a failure, so the
 * card never scolds and never nudges anyone into chasing the loss back.
 */
object CloseWords {
    enum class Outcome { PROFIT, EVEN, LOSS }

    /** Under half a cent either way counts as even, so "+$0.00" is never called a profit. */
    fun outcome(pnlUsd: Double): Outcome = when {
        abs(pnlUsd) < 0.005 -> Outcome.EVEN
        pnlUsd > 0 -> Outcome.PROFIT
        else -> Outcome.LOSS
    }

    fun headline(o: Outcome): String = when (o) {
        Outcome.PROFIT -> "💰 Profit bagged"
        Outcome.EVEN -> "🤝 Bagged even"
        Outcome.LOSS -> "🌱 Lesson bagged"
    }

    /** One line under the headline; [exit] is the formatted closing price. */
    fun line(o: Outcome, exit: String): String = when (o) {
        Outcome.PROFIT -> "Zipped and locked in at $exit. Tap to see it."
        Outcome.EVEN -> "No gain, no loss. Closed at $exit."
        Outcome.LOSS -> "Cut and closed at $exit. Live to trade another day."
    }
}
