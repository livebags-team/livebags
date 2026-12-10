package com.castlemints.livebags.live

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.castlemints.livebags.app
import com.castlemints.livebags.data.CloseReason
import kotlinx.coroutines.launch

/** Handles the "Close bag" and "Unpin" buttons on a Live Update. */
class BagActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val bagId = intent.getStringExtra(EXTRA_BAG_ID) ?: return
        com.castlemints.livebags.diag.Diag.record(context, "notification tap: ${intent.action?.substringAfterLast('.')}")
        when (intent.action) {
            ACTION_UNPIN -> BagActions.setPinned(context, bagId, false)
            ACTION_ZIP -> {
                // First tap arms (half zip), second tap zips shut; the tracker animates and closes the bag.
                val closing = ZipState.tap(bagId)
                com.castlemints.livebags.haptics.Haptics.zipTick(context, closing)
                BagTrackerService.sync(context)
            }
            ACTION_CLOSE -> {
                val pending = goAsync()
                val app = context.app
                app.appScope.launch {
                    try {
                        val bag = app.store.get(bagId) ?: return@launch
                        val fresh = runCatching { app.proxy.prices(listOf(bag.mint))[bag.mint]?.priceUsd }.getOrNull()
                        BagActions.close(context, bagId, fresh, CloseReason.MANUAL)
                    } finally {
                        pending.finish()
                    }
                }
            }
        }
    }

    companion object {
        const val ACTION_CLOSE = "com.castlemints.livebags.CLOSE_BAG"
        const val ACTION_UNPIN = "com.castlemints.livebags.UNPIN_BAG"
        const val ACTION_ZIP = "com.castlemints.livebags.ZIP_BAG"
        const val EXTRA_BAG_ID = "bag_id"
    }
}
