package com.castlemints.livebags.live

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.castlemints.livebags.app
import com.castlemints.livebags.data.BagMode
import com.castlemints.livebags.haptics.Haptics
import com.castlemints.livebags.wallet.Vault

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
            // "Close bag" follows the same one-tap / two-tap choice as tapping Bagsy, for every bag.
            ACTION_CLOSE -> zip(context, bagId)
        }
    }

    /**
     * One tap on Bagsy (or "Close bag"): zip half way, or shut. A paper bag closes when the zip ends (the
     * tracker does it). A LiveBags wallet bag sells right here: the phone signs the sale through the token's
     * Doppler pool while the screen stays locked. With "Fingerprint to sell" on, the second tap asks for it
     * first, over the lock screen.
     */
    private fun zip(context: Context, bagId: String) {
        val bag = context.app.store.get(bagId) ?: return
        val wallet = bag.mode == BagMode.WALLET
        if (wallet && PhoneSale.isRunning(bagId)) return
        // With "Fingerprint to sell" on, a wallet bag always takes two taps: the second goes to ZipActivity.
        val taps = if (wallet && Vault.fingerprintToSell(context)) ZipState.Taps.TWO else ZipState.taps(context)
        when (ZipState.tap(bagId, taps)) {
            ZipState.Tap.ARMED -> {
                Haptics.zip(context, Haptics.ZipRun.HALF)
                if (wallet && Vault.fingerprintToSell(context) && context.getSystemService(android.app.KeyguardManager::class.java).isKeyguardLocked) {
                    ZipState.markLockedArm(bagId)
                }
            }
            ZipState.Tap.CLOSING -> {
                if (wallet) {
                    // With "Fingerprint to sell" on the card sends taps to ZipActivity instead; a stale card
                    // that still points here must not skip the fingerprint, so it just resets.
                    if (Vault.fingerprintToSell(context)) ZipState.clear(bagId) else PhoneSale.start(context, bagId)
                    BagTrackerService.sync(context)
                    return
                }
                Haptics.zip(context, if (taps == ZipState.Taps.ONE) Haptics.ZipRun.FULL else Haptics.ZipRun.SHUT)
            }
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
