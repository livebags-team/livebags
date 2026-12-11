package com.castlemints.livebags.live

import android.content.Context
import com.castlemints.livebags.app
import com.castlemints.livebags.data.Bag
import com.castlemints.livebags.data.BagMode
import com.castlemints.livebags.data.BagStatus
import com.castlemints.livebags.data.BagStore
import com.castlemints.livebags.data.CloseReason
import com.castlemints.livebags.haptics.Haptics

/** State changes shared by the UI, the notification actions and the tracker service. */
object BagActions {

    /** Pins a bag; returns false when the pin cap is reached. */
    fun setPinned(context: Context, bagId: String, pinned: Boolean): Boolean {
        val store = context.app.store
        if (pinned && store.pinnedOpen().none { it.id == bagId } && store.pinnedOpen().size >= com.castlemints.livebags.seeker.Seeker.maxPinned(context)) {
            return false
        }
        store.update(bagId) { it.copy(pinned = pinned) }
        if (!pinned) LiveUpdates.cancel(context, bagId)
        BagTrackerService.sync(context)
        return true
    }

    /** Closes a paper bag at [price]; wallet bags are just stopped being tracked. */
    fun close(context: Context, bagId: String, price: Double?, reason: CloseReason) {
        val store = context.app.store
        val bag = store.get(bagId) ?: return
        val exit = price ?: bag.lastPriceUsd ?: bag.entryPriceUsd
        store.update(bagId) {
            it.copy(
                status = BagStatus.CLOSED,
                pinned = false,
                closedPriceUsd = exit,
                closedAt = System.currentTimeMillis(),
                closeReason = reason,
            )
        }
        LiveUpdates.cancel(context, bagId)
        BagTrackerService.sync(context)
    }

    /** Called by the tracker when a target is crossed. */
    fun onTargetHit(context: Context, bag: Bag, reason: CloseReason, price: Double) {
        if (bag.mode == BagMode.PAPER) {
            close(context, bag.id, price, reason)
        } else {
            // We can't sell from a notification yet, so stop the Live Update and alert.
            context.app.store.update(bag.id) { it.copy(pinned = false, lastPriceUsd = price) }
            LiveUpdates.cancel(context, bag.id)
        }
        LiveUpdates.postTargetHit(context, bag, reason, price)
        Haptics.play(context, if (reason == CloseReason.TAKE_PROFIT) Haptics.Cue.HIT_TP else Haptics.Cue.HIT_SL)
    }
}
