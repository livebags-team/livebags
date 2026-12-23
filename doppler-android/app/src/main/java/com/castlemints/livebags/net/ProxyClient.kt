package com.castlemints.livebags.net

import com.castlemints.livebags.data.Candle
import com.castlemints.livebags.data.DopplerTokenState
import com.castlemints.livebags.data.Holding
import com.castlemints.livebags.data.HoldingsResponse
import com.castlemints.livebags.data.PhoneHoldings
import com.castlemints.livebags.data.PhonePrice
import com.castlemints.livebags.data.PhonePrices
import com.castlemints.livebags.data.PoolSummary
import com.castlemints.livebags.data.PriceQuote
import com.castlemints.livebags.data.RecentLaunch
import com.castlemints.livebags.data.SearchHit
import com.castlemints.livebags.data.SentTx
import com.castlemints.livebags.data.TokenDetail
import com.castlemints.livebags.data.TokenPnl
import com.castlemints.livebags.data.TradePlan
import com.castlemints.livebags.data.TxPrep
import com.castlemints.livebags.data.TxReceipt
import com.castlemints.livebags.data.TxStep
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.math.BigDecimal
import java.util.concurrent.TimeUnit

class ProxyException(val status: Int, message: String) : Exception(message)

/**
 * Talks only to the LiveBags for Doppler API (Vercel functions in the repo's doppler folder). Every price
 * comes from the token's own Doppler pool on Base, and every trade goes through Doppler's pool and
 * Universal Router. The API never holds a key: it builds unsigned steps and relays what the phone signed.
 */
class ProxyClient(baseUrl: String, val http: OkHttpClient = defaultHttp(), val chain: String = "base") {
    private val base = baseUrl.trimEnd('/').toHttpUrl()
    private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true; explicitNulls = false }

    private suspend fun call(path: String, query: Map<String, String> = emptyMap(), postJson: String? = null): String = withContext(Dispatchers.IO) {
        val url = base.newBuilder().apply {
            path.trim('/').split('/').forEach { addPathSegment(it) }
            addQueryParameter("chain", chain)
            query.forEach { (k, v) -> addQueryParameter(k, v) }
        }.build()
        val req = Request.Builder().url(url).apply {
            if (postJson != null) post(postJson.toRequestBody("application/json".toMediaType())) else get()
        }.build()
        http.newCall(req).execute().use { res ->
            val body = res.body?.string().orEmpty()
            if (!res.isSuccessful) {
                val msg = runCatching { json.parseToJsonElement(body).jsonObject["error"]?.jsonPrimitive?.content }.getOrNull()
                throw ProxyException(res.code, msg ?: "LiveBags API returned ${res.code}")
            }
            body
        }
    }

    /** Token logos come through the API's /api/logo, which fetches IPFS images and caches them small. */
    fun logoUrl(image: String?): String? = image?.takeIf { it.isNotBlank() }?.let {
        base.newBuilder().addPathSegments("api/logo").addQueryParameter("u", it).build().toString()
    }

    // ---------- Reads ----------

    suspend fun phonePrices(addresses: Collection<String>): List<PhonePrice> {
        if (addresses.isEmpty()) return emptyList()
        val body = call("api/phone", mapOf("op" to "prices", "tokens" to addresses.distinct().joinToString(",")))
        return json.decodeFromString(PhonePrices.serializer(), body).tokens
    }

    /** Live USD prices keyed by token address, as the tracker and screens read them. */
    suspend fun prices(addresses: Collection<String>): Map<String, PriceQuote> =
        phonePrices(addresses).filter { it.priceUsd != null }.associate { it.address to PriceQuote(priceUsd = it.priceUsd) }

    suspend fun tokenState(address: String): DopplerTokenState =
        json.decodeFromString(DopplerTokenState.serializer(), call("api/token", mapOf("address" to address)))

    suspend fun token(address: String): TokenDetail {
        val s = tokenState(address)
        return TokenDetail(
            address = s.token.address,
            name = s.token.name.ifBlank { null },
            symbol = s.token.symbol.ifBlank { null },
            imageUrl = logoUrl(s.token.image),
            decimals = s.token.decimals,
            priceUsd = s.priceUsd,
            fdvUsd = s.marketCapUsd,
            marketCapUsd = s.marketCapUsd,
            topPool = s.poolId?.let { PoolSummary(address = it, name = "${s.token.symbol} / ${s.numeraire.symbol}", dex = "Doppler") },
        )
    }

    /** Doppler pools have no candle feed here; the bag's own sparkline fills in from live prices. */
    @Suppress("UNUSED_PARAMETER")
    suspend fun ohlcv(pool: String, token: String?, timeframe: String = "minute", aggregate: Int = 5, limit: Int = 96): List<Candle> = emptyList()

    suspend fun recent(limit: Int = 20): List<RecentLaunch> =
        json.decodeFromString(ListSerializer(RecentLaunch.serializer()), call("api/recent", mapOf("limit" to limit.toString())))

    /** "Trending" is what just launched on Doppler: the New column of app.doppler.lol. */
    suspend fun trending(): List<SearchHit> {
        val r = recent(20)
        val p = runCatching { phonePrices(r.take(12).map { it.address }).associateBy { it.address.lowercase() } }.getOrDefault(emptyMap())
        return r.map { t ->
            SearchHit(
                address = t.address, name = t.name, symbol = t.symbol, imageUrl = logoUrl(t.image),
                priceUsd = p[t.address.lowercase()]?.priceUsd, poolAddress = t.address, poolName = "Doppler",
            )
        }
    }

    /** A 0x address opens that token; words filter the latest Doppler launches by name or symbol. */
    suspend fun search(q: String): List<SearchHit> {
        val s = q.trim()
        if (Regex("^0x[0-9a-fA-F]{40}$").matches(s)) {
            val t = token(s)
            return listOf(SearchHit(address = t.address, name = t.name, symbol = t.symbol, imageUrl = t.imageUrl, priceUsd = t.priceUsd, poolAddress = t.topPool?.address ?: t.address, poolName = "Doppler"))
        }
        return trending().filter { (it.symbol ?: "").contains(s, true) || (it.name ?: "").contains(s, true) }
    }

    suspend fun balances(wallet: String, tokens: Collection<String>): PhoneHoldings =
        json.decodeFromString(PhoneHoldings.serializer(), call("api/phone", mapOf("op" to "holdings", "wallet" to wallet, "tokens" to tokens.distinct().joinToString(","))))

    /** What [wallet] holds among the latest Doppler launches and [extra] tokens, priced from their pools. */
    suspend fun holdings(wallet: String, extra: Collection<String> = emptyList()): HoldingsResponse {
        val recent = runCatching { recent(30) }.getOrDefault(emptyList())
        val list = (extra + recent.map { it.address }).distinctBy { it.lowercase() }.take(30)
        val bal = balances(wallet, list).tokens.filter { (it.balance.toBigIntegerOrNull()?.signum() ?: 0) > 0 }
        if (bal.isEmpty()) return HoldingsResponse(0.0, emptyList())
        val prices = phonePrices(bal.map { it.address }).associateBy { it.address.lowercase() }
        val meta = recent.associateBy { it.address.lowercase() }
        val holdings = bal.map { b ->
            val p = prices[b.address.lowercase()]
            val dec = p?.decimals ?: meta[b.address.lowercase()]?.decimals ?: 18
            val amount = BigDecimal(b.balance).movePointLeft(dec).toDouble()
            Holding(
                address = b.address, name = meta[b.address.lowercase()]?.name, symbol = p?.symbol ?: meta[b.address.lowercase()]?.symbol,
                tokenType = "erc20", balance = amount, priceUsd = p?.priceUsd, valueUsd = p?.priceUsd?.let { it * amount },
            )
        }
        return HoldingsResponse(holdings.sumOf { it.valueUsd ?: 0.0 }, holdings)
    }

    @Suppress("UNUSED_PARAMETER")
    suspend fun pnl(wallet: String): List<TokenPnl> = emptyList()

    // ---------- Trading for the phone wallet ----------

    suspend fun trade(address: String, side: String, amountRaw: String, wallet: String, recipient: String?, slippageBps: Int = 300): TradePlan {
        val payload = buildJsonObject {
            put("chain", chain); put("address", address); put("side", side); put("amount", amountRaw)
            put("wallet", wallet); put("eth", true); put("slippageBps", slippageBps.toString())
            if (recipient != null) put("recipient", recipient)
        }
        return json.decodeFromString(TradePlan.serializer(), call("api/phone", mapOf("op" to "trade"), payload.toString()))
    }

    suspend fun prepare(from: String, step: TxStep): TxPrep {
        val payload = buildJsonObject { put("chain", chain); put("from", from); put("to", step.to); put("data", step.data); put("value", step.value) }
        return json.decodeFromString(TxPrep.serializer(), call("api/phone", mapOf("op" to "prepare"), payload.toString()))
    }

    suspend fun send(raw: String): String {
        val payload = buildJsonObject { put("chain", chain); put("raw", raw) }
        return json.decodeFromString(SentTx.serializer(), call("api/phone", mapOf("op" to "send"), payload.toString())).hash
    }

    suspend fun receipt(hash: String): TxReceipt =
        json.decodeFromString(TxReceipt.serializer(), call("api/phone", mapOf("op" to "receipt", "hash" to hash)))

    companion object {
        fun defaultHttp(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(25, TimeUnit.SECONDS)
            .build()
    }
}
