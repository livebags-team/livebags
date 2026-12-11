package com.castlemints.livebags.trade

import java.math.BigDecimal
import java.math.RoundingMode

/** Unit conversions for swaps. Pure, so they are unit tested. */
object TradeMath {
    const val WSOL = "So11111111111111111111111111111111111111112"
    const val SOL_DECIMALS = 9

    /** Lamports to spend for [usd] at [solPriceUsd]. */
    fun lamportsFor(usd: Double, solPriceUsd: Double): Long =
        BigDecimal(usd).divide(BigDecimal(solPriceUsd), 12, RoundingMode.DOWN).movePointRight(SOL_DECIMALS).setScale(0, RoundingMode.DOWN).toLong()

    /** UI amount -> integer base units (rounded down so we never try to sell more than we hold). */
    fun toBaseUnits(amount: Double, decimals: Int): String =
        BigDecimal(amount).movePointRight(decimals).setScale(0, RoundingMode.DOWN).toPlainString()

    /** Never sell more than the wallet really holds: the smaller of the bag's amount and the live balance. */
    fun sellAmountRaw(bagRaw: String, walletRaw: String): String {
        val a = java.math.BigInteger(bagRaw.ifBlank { "0" })
        val b = java.math.BigInteger(walletRaw.ifBlank { "0" })
        return a.min(b).max(java.math.BigInteger.ZERO).toString()
    }

    /** Integer base units (as Jupiter returns them) -> UI amount. */
    fun fromBaseUnits(raw: String, decimals: Int): Double = BigDecimal(raw).movePointLeft(decimals).toDouble()

    /** USD price per token of a fill: SOL paid (in USD) divided by tokens received. */
    fun fillPriceUsd(lamportsIn: String, solPriceUsd: Double, tokensOutRaw: String, decimals: Int): Double {
        val tokens = fromBaseUnits(tokensOutRaw, decimals)
        if (tokens <= 0) return 0.0
        return fromBaseUnits(lamportsIn, SOL_DECIMALS) * solPriceUsd / tokens
    }

    /** USD price per token of a sale: SOL received (in USD) divided by tokens sold. */
    fun salePriceUsd(tokensInRaw: String, decimals: Int, lamportsOut: String, solPriceUsd: Double): Double {
        val tokens = fromBaseUnits(tokensInRaw, decimals)
        if (tokens <= 0) return 0.0
        return fromBaseUnits(lamportsOut, SOL_DECIMALS) * solPriceUsd / tokens
    }
}
