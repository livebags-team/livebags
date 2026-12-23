package com.castlemints.livebags.live

import java.util.concurrent.ConcurrentHashMap

/**
 * Which bags have the details side of the compact Live Update card showing.
 *
 * Android gives an app no way to expand its own notification, and phones like Xiaomi's hide the system's
 * expand arrow, so the compact card has its own arrow: a tap flips the card to a details side (bag size,
 * entry and now price, how far to take-profit or stop-loss) in the same space, and the up arrow flips it back.
 * Swiping down on the card still opens the full film card wherever the phone allows it.
 */
object CardDetails {
    private val open: MutableSet<String> = ConcurrentHashMap.newKeySet()

    fun isOpen(bagId: String): Boolean = bagId in open

    fun set(bagId: String, show: Boolean) {
        if (show) open += bagId else open -= bagId
    }

    /** Flips the card and returns whether the details side is now showing. */
    fun toggle(bagId: String): Boolean {
        val now = !isOpen(bagId)
        set(bagId, now)
        return now
    }
}
