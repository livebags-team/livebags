package com.castlemints.livebags

import android.app.Activity
import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.Bundle
import android.os.CancellationSignal
import android.view.WindowManager
import com.castlemints.livebags.live.BagTrackerService
import com.castlemints.livebags.live.PhoneSale
import com.castlemints.livebags.live.ZipState

/**
 * Only used when "Fingerprint to sell" is on. Bagsy's taps on a LiveBags wallet bag then come here instead
 * of the broadcast. This screen is see-through and declared showWhenLocked, so it runs over the lock
 * screen: the first tap zips Bagsy half way and closes at once; the second asks for a fingerprint (or the
 * screen lock), and on a match the phone signs the sale (PhoneSale) and this screen goes away. The rest of
 * the app is never reachable from here. With the setting off (the default), none of this runs: the two
 * taps alone guard the sale, and it signs from a broadcast with no screen at all.
 */
class ZipActivity : Activity() {
    private var cancel: CancellationSignal? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON)
        }
        handle(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    private fun handle(intent: Intent?) {
        val bagId = intent?.getStringExtra(EXTRA_BAG_ID) ?: run { finish(); return }
        if (PhoneSale.isRunning(bagId)) { finish(); return }
        // This is the armed card's second tap. Android asks for the phone's own unlock (fingerprint, face or
        // PIN) before it opens this screen from the lock screen, so a fresh unlock is the check; from the
        // shade of an unlocked phone, ask for the fingerprint here.
        ZipState.hold(bagId)
        BagTrackerService.sync(this)
        // The unlock broadcast can land a moment after this screen starts, so look once it has had time to.
        window.decorView.postDelayed({
            if (System.currentTimeMillis() - lastUnlockAt < 20_000) {
                PhoneSale.start(applicationContext, bagId)
                finish()
            } else {
                askThenSell(bagId)
            }
        }, 1_200)
    }

    private fun askThenSell(bagId: String) {
        val sym = app.store.get(bagId)?.symbol ?: "this bag"
        val onYes = {
            PhoneSale.start(applicationContext, bagId)
            finish()
        }
        val onNo = {
            ZipState.clear(bagId)
            BagTrackerService.sync(this)
            finish()
        }
        if (Build.VERSION.SDK_INT >= 28) {
            val b = BiometricPrompt.Builder(this)
                .setTitle("Sell $sym")
                .setSubtitle("Through its Doppler pool on Base, from your LiveBags wallet")
            when {
                Build.VERSION.SDK_INT >= 30 ->
                    b.setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.DEVICE_CREDENTIAL)
                Build.VERSION.SDK_INT >= 29 -> {
                    @Suppress("DEPRECATION")
                    b.setDeviceCredentialAllowed(true)
                }
                else -> b.setNegativeButton("Cancel", mainExecutor) { _, _ -> onNo() }
            }
            val signal = CancellationSignal().also { cancel = it }
            b.build().authenticate(signal, mainExecutor, object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) = onYes()
                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) = onNo()
            })
        } else {
            // Android 8.x: no BiometricPrompt, so confirm with the screen lock.
            val km = getSystemService(KeyguardManager::class.java)
            @Suppress("DEPRECATION")
            val i = km.createConfirmDeviceCredentialIntent("Sell $sym", "Through its Doppler pool on Base")
            if (i == null) onYes() else { pendingBag = bagId; startActivityForResult(i, REQ_CONFIRM) }
        }
    }

    private var pendingBag: String? = null

    @Deprecated("Android 8 path only")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        val bagId = pendingBag ?: return finish()
        if (requestCode == REQ_CONFIRM && resultCode == RESULT_OK) PhoneSale.start(applicationContext, bagId)
        else { ZipState.clear(bagId); BagTrackerService.sync(this) }
        finish()
    }

    override fun onDestroy() {
        cancel?.cancel()
        super.onDestroy()
    }

    companion object {
        const val EXTRA_BAG_ID = "bag_id"

        /** When the phone was last unlocked (LiveBagsApp listens for it). */
        @Volatile var lastUnlockAt = 0L
        private const val REQ_CONFIRM = 7

        fun intent(context: Context, bagId: String): Intent = Intent(context, ZipActivity::class.java)
            .putExtra(EXTRA_BAG_ID, bagId)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
    }
}
