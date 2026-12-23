package com.castlemints.livebags.live

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * After an app update (or a reboot) Android kills the tracker, and a stale card can linger.
 * Restart it straight away so the new code redraws every pinned bag's Live Update.
 */
class RestartReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_MY_PACKAGE_REPLACED, Intent.ACTION_BOOT_COMPLETED -> {
                LiveUpdates.cancelAll(context)
                BagTrackerService.sync(context)
            }
        }
    }
}
