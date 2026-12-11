package com.castlemints.livebags.data

import kotlinx.serialization.Serializable

/** Where a bag's numbers come from. */
@Serializable
enum class BagMode {
    /** Simulated position at the live CoinGecko price. No funds move. */
    PAPER,

    /** A token the connected wallet actually holds, tracked read-only. */
    WALLET,
}

@Serializable
enum class BagStatus { OPEN, CLOSED }

/** Why a bag was closed. Targets are LiveBags' own logic, not CoinGecko fields. */
@Serializable
enum class CloseReason { MANUAL, TAKE_PROFIT, STOP_LOSS }

@Serializable
data class Bag(
    val id: String,
    val mint: String,
    val symbol: String,
    val name: String,
    val logoUrl: String? = null,
    val poolAddress: String? = null,
    val mode: BagMode,
    val entryPriceUsd: Double,
    /** True when the entry price is our estimate (current price at import), not a real fill. */
    val entryEstimated: Boolean = false,
    val amountTokens: Double,
    val takeProfitPct: Double,
    val stopLossPct: Double,
    val pinned: Boolean = false,
    val status: BagStatus = BagStatus.OPEN,
    val openedAt: Long,
    val lastPriceUsd: Double? = null,
    val lastPriceAt: Long? = null,
    val closedPriceUsd: Double? = null,
    val closedAt: Long? = null,
    val closeReason: CloseReason? = null,
    val walletAddress: String? = null,
    /** Token decimals, needed to sell the exact amount. */
    val decimals: Int? = null,
    /** Signature of the buy, for real (wallet) bags opened in LiveBags. */
    val openTxSig: String? = null,
    /** Signature of the sell that closed the bag. */
    val closeTxSig: String? = null,
) {
    val sizeUsd: Double get() = entryPriceUsd * amountTokens
    val isOpen: Boolean get() = status == BagStatus.OPEN
}

// ---- Shapes returned by the LiveBags proxy (see proxy/src/normalize.ts) ----

@Serializable
data class PriceQuote(
    val priceUsd: Double? = null,
    val change24hPct: Double? = null,
    val liquidityUsd: Double? = null,
    val lastTradeAt: Double? = null,
)

@Serializable
data class PricesResponse(val prices: Map<String, PriceQuote> = emptyMap(), val attribution: String? = null)

@Serializable
data class PoolSummary(
    val address: String,
    val name: String? = null,
    val dex: String? = null,
    val liquidityUsd: Double? = null,
    val volume24hUsd: Double? = null,
    val createdAt: String? = null,
)

@Serializable
data class Safety(
    val gtScore: Double? = null,
    val mintAuthority: String? = null,
    val freezeAuthority: String? = null,
    val holders: Double? = null,
    val top10Pct: Double? = null,
)

@Serializable
data class TokenDetail(
    val address: String,
    val name: String? = null,
    val symbol: String? = null,
    val imageUrl: String? = null,
    val decimals: Int? = null,
    val priceUsd: Double? = null,
    val fdvUsd: Double? = null,
    val marketCapUsd: Double? = null,
    val volume24hUsd: Double? = null,
    val liquidityUsd: Double? = null,
    val topPool: PoolSummary? = null,
    val safety: Safety = Safety(),
)

@Serializable
data class TokenResponse(val token: TokenDetail)

@Serializable
data class Candle(val t: Double, val o: Double, val h: Double, val l: Double, val c: Double, val v: Double = 0.0)

@Serializable
data class OhlcvResponse(val candles: List<Candle> = emptyList())

@Serializable
data class SearchHit(
    val address: String,
    val name: String? = null,
    val symbol: String? = null,
    val imageUrl: String? = null,
    val priceUsd: Double? = null,
    val liquidityUsd: Double? = null,
    val change24hPct: Double? = null,
    val poolAddress: String,
    val poolName: String? = null,
)

@Serializable
data class SearchResponse(val results: List<SearchHit> = emptyList())

@Serializable
data class Holding(
    val address: String,
    val name: String? = null,
    val symbol: String? = null,
    val tokenType: String? = null,
    val balance: Double? = null,
    val priceUsd: Double? = null,
    val valueUsd: Double? = null,
    val change24hPct: Double? = null,
    val liquidityUsd: Double? = null,
)

@Serializable
data class HoldingsResponse(val totalValueUsd: Double? = null, val holdings: List<Holding> = emptyList())

@Serializable
data class TokenPnl(
    val address: String,
    val symbol: String? = null,
    val averageBuyPriceUsd: Double? = null,
    val realizedPnlUsd: Double? = null,
    val unrealizedPnlUsd: Double? = null,
    val buyCount: Double? = null,
)

@Serializable
data class PnlResponse(val tokens: List<TokenPnl> = emptyList())

// ---- Trading (Jupiter via the proxy) ----

@Serializable
data class SwapQuote(
    val inputMint: String,
    val outputMint: String,
    val inAmount: String,
    val outAmount: String,
    val minOutAmount: String? = null,
    val priceImpactPct: Double? = null,
    val slippageBps: Double? = null,
    val route: List<String> = emptyList(),
)

@Serializable
data class SwapTxResponse(val swapTransaction: String, val lastValidBlockHeight: Double? = null)

@Serializable
data class TxStatus(val status: String? = null, val failed: Boolean = false)

@kotlinx.serialization.Serializable
data class SeekerStatus(val owner: String, val seeker: Boolean, val memberNumber: Int? = null, val mint: String? = null)

/** What a wallet holds of one token right now (base units). */
@kotlinx.serialization.Serializable
data class WalletTokenBalance(val owner: String, val mint: String, val raw: String, val decimals: Int? = null)

/** What a confirmed transaction actually moved for a wallet. */
@kotlinx.serialization.Serializable
data class TxDelta(
    val signature: String,
    val failed: Boolean = false,
    val tokenDeltaRaw: String,
    val decimals: Int? = null,
    val solDeltaLamports: String,
    val feeLamports: String = "0",
)
