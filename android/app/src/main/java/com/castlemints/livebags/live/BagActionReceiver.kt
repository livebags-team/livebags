package com.castlemints.livebags.live

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.castlemints.livebags.app
import com.castlemints.livebags.data.CloseReason
import com.castlemints.livebags.haptics.Haptics
import kotlinx.coroutines.launch

/** Handles the "Close bag" and "Unpin" buttons on a Live Update. */
class BagActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val bagId = intent.getStringExtra(EXTRA_BAG_ID) ?: return
        com.castlemints.livebags.diag.Diag.record(context, "notification tap: ${intent.action?.substringAfterLast('.')}")
        when (intent.action) {
            ACTION_UNPIN -> BagActions.setPinned(context, bagId, false)
            ACTION_ZIP -> zip(context, bagId)
            ACTION_DETAILS -> {
                val shown = CardDetails.toggle(bagId)
                com.castlemints.livebags.diag.Diag.record(context, "card details: ${if (shown) "shown" else "hidden"}")
                BagTrackerService.sync(context)
            }
            ACTION_CLOSE -> {
                val bag = context.app.store.get(bagId) ?: return
                if (bag.mode == com.castlemints.livebags.data.BagMode.PAPER) {
                    // "Close bag" follows the same one-tap / two-tap choice as tapping Bagsy.
                    zip(context, bagId)
                    return
                }
                val pending = goAsync()
                val app = context.app
                app.appScope.launch {
                    try {
                        val fresh = runCatching { app.proxy.prices(listOf(bag.mint))[bag.mint]?.priceUsd }.getOrNull()
                        BagActions.close(context, bagId, fresh, CloseReason.MANUAL)
                    } finally {
                        pending.finish()
                    }
                }
            }
        }
    }

    /** One tap on Bagsy (or "Close bag"): zip halfway or shut, with a zipper buzz to match; the tracker closes the bag. */
    private fun zip(context: Context, bagId: String) {
        val taps = ZipState.taps(context)
        when (ZipState.tap(bagId, taps)) {
            ZipState.Tap.ARMED -> Haptics.zip(context, Haptics.ZipRun.HALF)
            ZipState.Tap.CLOSING -> Haptics.zip(context, if (taps == ZipState.Taps.ONE) Haptics.ZipRun.FULL else Haptics.ZipRun.SHUT)
            ZipState.Tap.BUSY -> return
        }
        BagTrackerService.sync(context)
    }

    companion object {
        const val ACTION_CLOSE = "com.castlemints.livebags.CLOSE_BAG"
        const val ACTION_UNPIN = "com.castlemints.livebags.UNPIN_BAG"
        const val ACTION_ZIP = "com.castlemints.livebags.ZIP_BAG"
        const val ACTION_DETAILS = "com.castlemints.livebags.CARD_DETAILS"
        const val EXTRA_BAG_ID = "bag_id"
    }
}
