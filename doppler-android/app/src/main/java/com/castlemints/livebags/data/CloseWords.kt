package com.castlemints.livebags.data

import kotlin.math.abs

/**
 * What LiveBags says when a bag is zipped shut: "Profit bagged" on a win, "Bag secured" at break-even, "Bag closed"
 * on a loss, and a second line that names the token, e.g. "BONK bag closed at $0.0000186. Tap to see it."
 */
object CloseWords {
    enum class Outcome { PROFIT, EVEN, LOSS }

    /** Under half a cent either way counts as even. */
    fun outcome(pnlUsd: Double): Outcome = when {
        abs(pnlUsd) < 0.005 -> Outcome.EVEN
        pnlUsd > 0 -> Outcome.PROFIT
        else -> Outcome.LOSS
    }

    fun headline(o: Outcome): String = when (o) {
        Outcome.PROFIT -> "Profit bagged"
        Outcome.EVEN -> "Bag secured"
        Outcome.LOSS -> "Bag closed"
    }

    /** One line under the headline; [symbol] is the token that was closed, [exit] the formatted closing price. */
    fun line(symbol: String, exit: String): String = "$symbol bag closed at $exit. Tap to see it."
}
