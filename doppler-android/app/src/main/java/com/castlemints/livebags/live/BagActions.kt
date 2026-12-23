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
    /** Live Updates you can pin at once, the same on every phone. */
    const val MAX_PINNED = 5

    /** Pins a bag; returns false when the pin cap is reached. */
    fun setPinned(context: Context, bagId: String, pinned: Boolean): Boolean {
        val store = context.app.store
        if (pinned && store.pinnedOpen().none { it.id == bagId } && store.pinnedOpen().size >= MAX_PINNED) {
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
        if (bag.mode != BagMode.PAPER && bag.targetAlerted) return
        if (bag.mode == BagMode.PAPER) {
            close(context, bag.id, price, reason)
        } else if (com.castlemints.livebags.wallet.Vault.autoSellAtTargets(context)) {
            // Auto-sell is on: the phone sells it now, from the lock screen, through the Doppler pool.
            context.app.store.update(bag.id) { it.copy(lastPriceUsd = price, targetAlerted = true) }
            if (!PhoneSale.isRunning(bag.id)) PhoneSale.start(context, bag.id, reason)
        } else {
            // Keep the card on the lock screen so two taps on Bagsy can still sell it; the alert says so.
            context.app.store.update(bag.id) { it.copy(lastPriceUsd = price, targetAlerted = true) }
        }
        LiveUpdates.postTargetHit(context, bag, reason, price)
        Haptics.play(context, if (reason == CloseReason.TAKE_PROFIT) Haptics.Cue.HIT_TP else Haptics.Cue.HIT_SL)
    }
}
