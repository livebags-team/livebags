package com.castlemints.livebags.trade

import android.content.Context
import com.castlemints.livebags.data.TradePlan
import com.castlemints.livebags.data.TxStep
import com.castlemints.livebags.net.ProxyClient
import com.castlemints.livebags.wallet.Evm
import com.castlemints.livebags.wallet.Vault
import com.castlemints.livebags.wallet.hexToBytes
import com.castlemints.livebags.wallet.toHex
import kotlinx.coroutines.delay
import java.math.BigInteger

/**
 * Signs and sends a Doppler trade from the LiveBags wallet on this phone, one transaction at a time:
 * each step waits for its receipt before the next is signed, so two transactions never share a nonce.
 */
object PhoneTrader {
    class TradeFailed(message: String) : Exception(message)

    data class Sent(val swapHash: String, val hashes: List<String>, val feeWei: BigInteger)

    enum class Phase { SIGNING, CONFIRMING }

    /** Most the plan can cost in ETH (value plus gas at the fee cap), checked before anything is signed. */
    suspend fun maxCostWei(proxy: ProxyClient, from: String, steps: List<TxStep>): BigInteger {
        var total = BigInteger.ZERO
        for (s in steps) {
            total += BigInteger(s.value)
            // Later steps can't be estimated until the earlier ones land (an approval must exist first).
            runCatching { proxy.prepare(from, s) }.onSuccess { total += BigInteger(it.maxGasCostWei) }
        }
        return total
    }

    suspend fun run(
        context: Context,
        proxy: ProxyClient,
        steps: List<TxStep>,
        onPhase: (Phase, TxStep) -> Unit = { _, _ -> },
    ): Sent {
        val from = Vault.address(context) ?: throw TradeFailed("Make your LiveBags wallet first")
        val hashes = mutableListOf<String>()
        var fees = BigInteger.ZERO
        var swap: String? = null
        for (step in steps) {
            onPhase(Phase.SIGNING, step)
            val prep = try {
                proxy.prepare(from, step)
            } catch (e: Exception) {
                throw TradeFailed(gasError(e))
            }
            val eth = runCatching { BigInteger(proxy.balances(from, emptyList()).eth) }.getOrNull()
            val need = BigInteger(step.value) + BigInteger(prep.maxGasCostWei)
            if (eth != null && eth < need) {
                throw TradeFailed("Your LiveBags wallet needs ${TradeMath.ethText(TradeMath.eth(need - eth))} more ETH on Base to send this.")
            }
            val tx = Evm.Tx1559(
                chainId = prep.chainId, nonce = prep.nonce,
                maxPriorityFeePerGas = BigInteger(prep.maxPriorityFeePerGas), maxFeePerGas = BigInteger(prep.maxFeePerGas),
                gasLimit = BigInteger(prep.gasLimit), to = step.to, value = BigInteger(step.value), data = step.data.hexToBytes(),
            )
            val raw = Vault.signTx(context, tx)
            val hash = proxy.send("0x" + raw.toHex())
            hashes += hash
            onPhase(Phase.CONFIRMING, step)
            fees += waitFor(proxy, hash)
            if (step.kind == "swap") swap = hash
        }
        return Sent(swap ?: hashes.lastOrNull() ?: throw TradeFailed("Nothing to send"), hashes, fees)
    }

    /** Polls the receipt (Base makes a block every 2 seconds). Returns the fee paid. */
    private suspend fun waitFor(proxy: ProxyClient, hash: String): BigInteger {
        repeat(75) {
            delay(1_200)
            val r = runCatching { proxy.receipt(hash) }.getOrNull() ?: return@repeat
            when (r.status) {
                "success" -> return r.feeWei?.toBigIntegerOrNull() ?: BigInteger.ZERO
                "reverted" -> throw TradeFailed("The trade was rejected on Base (the price likely moved past your slippage). Nothing was swapped.")
            }
        }
        throw TradeFailed("Sent, but Base hasn't confirmed it yet. Check basescan.org/tx/$hash")
    }

    /** Only the approval steps of a plan: run right after a buy so the lock-screen sale is one transaction. */
    fun approvals(plan: TradePlan): List<TxStep> = plan.steps.filter { it.kind != "swap" }

    private fun gasError(e: Exception): String {
        val m = e.message.orEmpty()
        return when {
            m.contains("insufficient funds", true) -> "Your LiveBags wallet doesn't have enough ETH on Base for this and its gas."
            m.contains("revert", true) -> "Base says this trade would fail right now (the pool may have moved or the bag is empty)."
            else -> m.ifBlank { "Couldn't prepare the transaction" }
        }
    }
}
