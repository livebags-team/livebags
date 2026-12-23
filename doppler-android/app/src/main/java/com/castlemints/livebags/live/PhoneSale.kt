package com.castlemints.livebags.live

import android.content.Context
import com.castlemints.livebags.app
import com.castlemints.livebags.data.BagMath
import com.castlemints.livebags.data.BagMode
import com.castlemints.livebags.data.CloseReason
import com.castlemints.livebags.data.Fmt
import com.castlemints.livebags.haptics.Haptics
import com.castlemints.livebags.trade.PhoneTrader
import com.castlemints.livebags.trade.TradeMath
import com.castlemints.livebags.wallet.Vault
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

/**
 * The moat: closing a Doppler trade from the lock screen. Bagsy's second tap (or a target, when auto-sell
 * is on) lands here, with the phone still locked and no app open. The LiveBags wallet on the phone signs
 * the sale through the token's Doppler pool, the proceeds go to the user's main wallet as ETH, and the
 * Live Update follows it: zipper held half way while it signs and confirms, then zipped shut with the
 * result. Nothing here needs an unlock or another app.
 */
object PhoneSale {
    private val running: MutableSet<String> = ConcurrentHashMap.newKeySet()

    /** Debug builds only: bags whose sale runs every stage on the card but sends nothing (CI films it). */
    val dryRun: MutableSet<String> = ConcurrentHashMap.newKeySet()

    data class Outcome(val ok: Boolean, val title: String, val detail: String, val hash: String? = null, val profit: Boolean = true)

    fun isRunning(bagId: String) = bagId in running

    /** Starts the sale in the app's own scope, so it carries on while the screen stays locked. */
    fun start(context: Context, bagId: String, reason: CloseReason = CloseReason.MANUAL, onDone: (Outcome) -> Unit = {}) {
        val app = context.app
        app.appScope.launch { onDone(sell(app, bagId, reason)) }
    }

    private suspend fun dry(context: Context, bag: com.castlemints.livebags.data.Bag): Outcome {
        delay(1_400)
        ZipState.stage(bag.id, ZipState.Stage.CONFIRMING)
        delay(2_200)
        ZipState.finish(bag.id)
        Haptics.zip(context, Haptics.ZipRun.SHUT)
        delay(ZipState.CLOSE_MS + 400)
        val exit = bag.lastPriceUsd ?: bag.entryPriceUsd
        BagActions.close(context, bag.id, exit, CloseReason.MANUAL)
        LiveUpdates.postSecured(context, bag, exit, "Demo sale · nothing was sent")
        return Outcome(true, bag.symbol, "Demo sale")
    }

    suspend fun sell(context: Context, bagId: String, reason: CloseReason = CloseReason.MANUAL): Outcome {
        val app = context.app
        val bag = app.store.get(bagId)?.takeIf { it.isOpen && it.mode == BagMode.WALLET }
            ?: return Outcome(false, "Couldn't zip it", "This bag isn't held in your LiveBags wallet.")
        if (!running.add(bagId)) return Outcome(false, "Already zipping", "This bag is already being sold.")
        ZipState.hold(bagId)
        ZipState.stage(bagId, ZipState.Stage.APPROVE)
        Haptics.zip(context, Haptics.ZipRun.HALF)
        BagTrackerService.sync(context)
        try {
            if (com.castlemints.livebags.BuildConfig.DEBUG && bagId in dryRun) return dry(context, bag)
            val me = Vault.address(context) ?: throw PhoneTrader.TradeFailed("No LiveBags wallet on this phone")
            if (bag.walletAddress != null && !bag.walletAddress.equals(me, true)) throw PhoneTrader.TradeFailed("This bag belongs to a different wallet")
            val proxy = app.proxy
            val state = proxy.tokenState(bag.mint)
            val decimals = bag.decimals ?: state.token.decimals
            val held = proxy.balances(me, listOf(bag.mint)).tokens.firstOrNull()?.balance ?: "0"
            val raw = TradeMath.sellAmountRaw(TradeMath.toBaseUnits(bag.amountTokens, decimals), held)
            if (raw == "0") throw PhoneTrader.TradeFailed("Your LiveBags wallet doesn't hold any ${bag.symbol} any more")
            val payout = Vault.payout(context)
            val plan = proxy.trade(bag.mint, "sell", raw, me, payout)
            val sent = PhoneTrader.run(context, proxy, plan.steps) { phase, step ->
                if (step.kind == "swap" && phase == PhoneTrader.Phase.CONFIRMING) ZipState.stage(bagId, ZipState.Stage.CONFIRMING)
            }
            // Confirmed on Base: run the zip shut on the card, then record the result.
            ZipState.finish(bagId)
            Haptics.zip(context, Haptics.ZipRun.SHUT)
            delay(ZipState.CLOSE_MS + 400)
            val gotDecimals = state.numeraire.decimals
            val got = TradeMath.fromBaseUnits(plan.quote.amountOut, gotDecimals)
            val numUsd = state.numeraire.usd ?: (state.priceUsd?.let { p -> state.priceNumeraire?.takeIf { it > 0 }?.let { p / it } }) ?: 0.0
            val exit = if (numUsd > 0) TradeMath.salePriceUsd(raw, decimals, plan.quote.amountOut, gotDecimals, numUsd) else (bag.lastPriceUsd ?: bag.entryPriceUsd)
            BagActions.close(context, bagId, exit, reason)
            app.store.update(bagId) { it.copy(closeTxSig = sent.swapHash) }
            val sym = if (plan.ethOut) "ETH" else state.numeraire.symbol
            val gotText = if (sym == "ETH") TradeMath.ethText(got) else "${Fmt.amount(got)} $sym"
            val where = if (payout != null) "to your main wallet" else "to your LiveBags wallet"
            LiveUpdates.postSecured(context, bag, exit, "Sent ≈ $gotText $where · confirmed on Base")
            val pct = BagMath.pnlPct(bag.entryPriceUsd, exit)
            val usd = BagMath.pnlUsd(bag.entryPriceUsd, exit, bag.amountTokens)
            com.castlemints.livebags.diag.Diag.record(context, "phone sale ok ${bag.symbol} ${sent.swapHash.take(10)}")
            return Outcome(true, "${bag.symbol} ${BagMath.signedPct(pct)} · ${Fmt.signedUsd(usd)}", "Sent ≈ $gotText $where", sent.swapHash, usd >= 0)
        } catch (e: Exception) {
            val why = (e as? PhoneTrader.TradeFailed)?.message ?: e.message ?: "Couldn't reach the LiveBags API"
            com.castlemints.livebags.diag.Diag.record(context, "phone sale failed: ${why.take(80)}")
            LiveUpdates.postSaleFailed(context, bag, why)
            return Outcome(false, "Couldn't zip it", "$why Your bag is still live.")
        } finally {
            ZipState.clear(bagId)
            running.remove(bagId)
            BagTrackerService.sync(context)
        }
    }
}
