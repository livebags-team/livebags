package com.castlemints.livebags.data

import kotlinx.serialization.Serializable

/** Where a bag's numbers come from. */
@Serializable
enum class BagMode {
    /** Simulated position at the live Doppler pool price. No funds move. */
    PAPER,

    /** Held in the LiveBags wallet on this phone, so it can be sold from the lock screen. */
    WALLET,
}

@Serializable
enum class BagStatus { OPEN, CLOSED }

/** Why a bag was closed. Targets are LiveBags' own logic. */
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
    /** Hash of the sell that closed the bag. */
    val closeTxSig: String? = null,
    /** A wallet bag already alerted (or auto-sold) for crossing a target, so the tracker doesn't repeat it. */
    val targetAlerted: Boolean = false,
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

// ---- Doppler API shapes (doppler/api in the repo) ----

@Serializable
data class DopplerToken(val address: String, val name: String = "", val symbol: String = "", val decimals: Int = 18, val image: String? = null)

@Serializable
data class DopplerNumeraire(val address: String, val symbol: String = "ETH", val decimals: Int = 18, val usd: Double? = null)

@Serializable
data class DopplerPoolKey(val currency0: String, val currency1: String, val fee: Int = 0, val tickSpacing: Int = 0, val hooks: String = "")

/** GET /api/token: price and pool facts straight from the token's Doppler pool. */
@Serializable
data class DopplerTokenState(
    val chain: String = "base",
    val token: DopplerToken,
    val numeraire: DopplerNumeraire,
    val kind: String? = null,
    val stage: String? = null,
    val poolKey: DopplerPoolKey? = null,
    val poolId: String? = null,
    val priceNumeraire: Double? = null,
    val priceUsd: Double? = null,
    val totalSupply: String? = null,
    val marketCapUsd: Double? = null,
    val updatedAt: Double? = null,
)

@Serializable
data class PhonePrice(
    val address: String,
    val symbol: String? = null,
    val decimals: Int? = null,
    val priceUsd: Double? = null,
    val numeraire: String? = null,
    val numeraireUsd: Double? = null,
    val marketCapUsd: Double? = null,
    val error: String? = null,
)

@Serializable
data class PhonePrices(val tokens: List<PhonePrice> = emptyList(), val at: Double? = null)

@Serializable
data class RecentLaunch(val address: String, val name: String = "", val symbol: String = "", val decimals: Int = 18, val image: String? = null, val block: String? = null)

@Serializable
data class PhoneHoldings(val wallet: String, val eth: String = "0", val tokens: List<RawBalance> = emptyList())

@Serializable
data class RawBalance(val address: String, val balance: String = "0")

@Serializable
data class TradeQuote(val side: String, val amountIn: String, val amountOut: String, val minAmountOut: String, val slippageBps: Int = 300)

@Serializable
data class TxStep(val label: String, val to: String, val data: String, val value: String = "0", val kind: String)

/** POST /api/phone?op=trade: unsigned steps for the phone to sign, in order. */
@Serializable
data class TradePlan(
    val quote: TradeQuote,
    val steps: List<TxStep>,
    val currencyIn: String,
    val currencyOut: String,
    val ethIn: Boolean = false,
    val ethOut: Boolean = false,
)

@Serializable
data class TxPrep(
    val chainId: Long,
    val nonce: Long,
    val gasLimit: String,
    val maxFeePerGas: String,
    val maxPriorityFeePerGas: String,
    val maxGasCostWei: String = "0",
)

@Serializable
data class SentTx(val hash: String)

@Serializable
data class TxReceipt(val status: String, val block: String? = null, val gasUsed: String? = null, val feeWei: String? = null)
