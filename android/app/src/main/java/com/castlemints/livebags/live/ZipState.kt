package com.castlemints.livebags.live

import kotlinx.coroutines.flow.MutableStateFlow
import java.util.concurrent.ConcurrentHashMap

/**
 * "Secure the bag": tap Bagsy on the Live Update to zip him halfway (armed), tap again within
 * [ARM_MS] to zip him shut and close the bag. Lives in memory; the tracker service renders the frames.
 */
object ZipState {
    const val ARM_MS = 6_000L
    /** Zipper run from half to shut; the bag closes at [CLOSE_MS]. */
    const val ZIP_MS = 900L
    const val CLOSE_MS = 1_400L

    data class Frame(
        val zip: Float = 0f,
        val armed: Boolean = false,
        val closing: Boolean = false,
        val sparkle: Boolean = false,
        val done: Boolean = false,
    )

    private val armedAt = ConcurrentHashMap<String, Long>()
    private val closingAt = ConcurrentHashMap<String, Long>()

    /** Bumped on every tap so the tracker redraws at once. */
    val ticks = MutableStateFlow(0)

    /** Returns true when this tap starts closing the bag. */
    fun tap(bagId: String, now: Long = System.currentTimeMillis()): Boolean {
        if (closingAt.containsKey(bagId)) return false
        val armed = armedAt[bagId]
        val closes = armed != null && now - armed < ARM_MS
        if (closes) {
            armedAt.remove(bagId)
            closingAt[bagId] = now
        } else {
            armedAt[bagId] = now
        }
        ticks.value = ticks.value + 1
        return closes
    }

    fun frame(bagId: String, now: Long = System.currentTimeMillis()): Frame {
        closingAt[bagId]?.let { t ->
            val e = now - t
            val zip = 0.5f + 0.5f * (e / ZIP_MS.toFloat()).coerceIn(0f, 1f)
            return Frame(zip = zip, closing = true, sparkle = e >= ZIP_MS, done = e >= CLOSE_MS)
        }
        armedAt[bagId]?.let { t ->
            val e = now - t
            if (e >= ARM_MS) {
                armedAt.remove(bagId)
                return Frame()
            }
            // Slide in quickly, then hold half-zipped while waiting for the second tap.
            return Frame(zip = if (e < 250) 0.3f else 0.5f, armed = true)
        }
        return Frame()
    }

    fun active(): Boolean = armedAt.isNotEmpty() || closingAt.isNotEmpty()

    fun clear(bagId: String) {
        armedAt.remove(bagId)
        closingAt.remove(bagId)
    }
}
