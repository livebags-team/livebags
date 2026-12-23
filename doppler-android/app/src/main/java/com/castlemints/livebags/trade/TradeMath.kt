package com.castlemints.livebags.trade

import java.math.BigDecimal
import java.math.BigInteger
import java.math.RoundingMode

/** Unit conversions for Doppler trades paid in ETH. Pure, so they are unit tested. */
object TradeMath {
    const val ETH_DECIMALS = 18

    /** Wei to spend for [usd] at [ethPriceUsd]. */
    fun weiFor(usd: Double, ethPriceUsd: Double): BigInteger =
        BigDecimal(usd).divide(BigDecimal(ethPriceUsd), 24, RoundingMode.DOWN).movePointRight(ETH_DECIMALS).setScale(0, RoundingMode.DOWN).toBigInteger()

    /** UI amount -> integer base units (rounded down so we never try to sell more than we hold). */
    fun toBaseUnits(amount: Double, decimals: Int): String =
        BigDecimal(amount).movePointRight(decimals).setScale(0, RoundingMode.DOWN).toPlainString()

    /** Never sell more than the wallet really holds: the smaller of the bag's amount and the live balance. */
    fun sellAmountRaw(bagRaw: String, walletRaw: String): String {
        val a = BigInteger(bagRaw.ifBlank { "0" })
        val b = BigInteger(walletRaw.ifBlank { "0" })
        return a.min(b).max(BigInteger.ZERO).toString()
    }

    /** Integer base units -> UI amount. */
    fun fromBaseUnits(raw: String, decimals: Int): Double = BigDecimal(raw).movePointLeft(decimals).toDouble()

    fun eth(wei: BigInteger): Double = BigDecimal(wei).movePointLeft(ETH_DECIMALS).toDouble()

    /** USD price per token of a fill: what was paid (in USD) divided by tokens received. */
    fun fillPriceUsd(paidRaw: String, payDecimals: Int, payPriceUsd: Double, tokensOutRaw: String, decimals: Int): Double {
        val tokens = fromBaseUnits(tokensOutRaw, decimals)
        if (tokens <= 0) return 0.0
        return fromBaseUnits(paidRaw, payDecimals) * payPriceUsd / tokens
    }

    /** USD price per token of a sale: what came back (in USD) divided by tokens sold. */
    fun salePriceUsd(tokensInRaw: String, decimals: Int, gotRaw: String, gotDecimals: Int, gotPriceUsd: Double): Double {
        val tokens = fromBaseUnits(tokensInRaw, decimals)
        if (tokens <= 0) return 0.0
        return fromBaseUnits(gotRaw, gotDecimals) * gotPriceUsd / tokens
    }

    /** "0.0123 ETH" with enough digits for small Base amounts. */
    fun ethText(eth: Double): String = when {
        eth == 0.0 -> "0 ETH"
        eth < 0.0001 -> "%.6f ETH".format(java.util.Locale.US, eth)
        else -> "%.4f ETH".format(java.util.Locale.US, eth)
    }
}
