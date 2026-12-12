package com.castlemints.livebags

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.castlemints.livebags.ui.TradeSheet
import com.castlemints.livebags.ui.theme.LiveBagsTheme
import com.solanamobile.seekerconnect.compose.SeekerConnectDialogs
import kotlinx.coroutines.delay

/**
 * Zip-to-sell straight from the Live Update, over the lock screen.
 *
 * Tapping Bagsy (or "Close bag") on a wallet bag starts this invisible screen instead of the app. It is
 * declared showWhenLocked, so from the lock screen it starts on top of it without asking for an unlock.
 * It draws nothing of its own: it only hosts the wallet request, so the user sees the wallet's approval
 * (Seed Vault on a Seeker) while the Live Update shows the zip, then it closes itself. Nothing else of the
 * app is reachable from here, and nothing is sold without the wallet's own approval.
 */
class ZipActivity : ComponentActivity() {
    private val vm: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON)
        }
        val bagId = intent.getStringExtra(EXTRA_BAG_ID) ?: run { finish(); return }
        if (savedInstanceState == null) vm.zipSell(this, bagId)

        setContent {
            LiveBagsTheme {
                val trade by vm.trade.collectAsStateWithLifecycle()
                val started = remember { mutableStateOf(false) }
                LaunchedEffect(trade) {
                    when (val t = trade) {
                        is TradeState.Zipping -> {
                            started.value = true
                            // Success: the Live Update zips shut and posts "Profit bagged"; nothing to show here.
                            if (t.done) { vm.dismissTrade(); finish() }
                            // Cancelled in the wallet: the card simply goes back to live.
                            else if (t.failed && t.stage == "Sale cancelled") { vm.dismissTrade(); finish() }
                        }
                        TradeState.Idle -> if (started.value) finish() else { delay(15_000); if (vm.trade.value == TradeState.Idle) finish() }
                        else -> started.value = true
                    }
                }
                // No LiveBags screen during a normal zip: the only thing on screen is the wallet's own approval,
                // and the progress lives on the Live Update. A sheet appears only when something needs the
                // user: a sale that failed, or a big price impact that falls back to the full review.
                val needsSheet = when (val t = trade) {
                    is TradeState.Zipping -> t.failed && t.stage != "Sale cancelled"
                    TradeState.Idle -> false
                    else -> true
                }
                if (needsSheet) {
                    TradeSheet(
                        state = trade,
                        onConfirm = { vm.confirmTrade(this@ZipActivity) },
                        onDismiss = { vm.dismissTrade(); finish() },
                        onViewTx = { sig -> startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://solscan.io/tx/$sig"))) },
                    )
                }
                SeekerConnectDialogs(vm.dialogs)
            }
        }
    }

    companion object {
        const val EXTRA_BAG_ID = "bag_id"
    }
}
