package com.castlemints.livebags.net

import com.castlemints.livebags.data.HoldingsResponse
import com.castlemints.livebags.data.OhlcvResponse
import com.castlemints.livebags.data.PnlResponse
import com.castlemints.livebags.data.PriceQuote
import com.castlemints.livebags.data.PricesResponse
import com.castlemints.livebags.data.SearchResponse
import com.castlemints.livebags.data.TokenDetail
import com.castlemints.livebags.data.TokenResponse
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import com.castlemints.livebags.data.SwapQuote
import com.castlemints.livebags.data.SwapTxResponse
import com.castlemints.livebags.data.TxStatus
import com.castlemints.livebags.data.SeekerStatus
import com.castlemints.livebags.data.TxDelta
import com.castlemints.livebags.data.WalletTokenBalance
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.util.concurrent.TimeUnit

class ProxyException(val status: Int, message: String) : Exception(message)

/** Talks only to the LiveBags proxy. The CoinGecko key lives on the proxy, never in the app. */
class ProxyClient(baseUrl: String, val http: OkHttpClient = defaultHttp()) {
    private val base = baseUrl.trimEnd('/').toHttpUrl()
    private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }

    private suspend fun get(path: String, query: Map<String, String> = emptyMap()): String = call(path, query, null)

    private suspend fun call(path: String, query: Map<String, String>, postJson: String?): String = withContext(Dispatchers.IO) {
        val url = base.newBuilder().apply {
            path.trim('/').split('/').forEach { addPathSegment(it) }
            query.forEach { (k, v) -> addQueryParameter(k, v) }
        }.build()
        val req = Request.Builder().url(url).apply {
            if (postJson != null) post(postJson.toRequestBody("application/json".toMediaType())) else get()
        }.build()
        http.newCall(req).execute().use { res ->
            val body = res.body?.string().orEmpty()
            if (!res.isSuccessful) {
                val msg = runCatching { json.parseToJsonElement(body).jsonObject["error"]?.jsonPrimitive?.content }.getOrNull()
                throw ProxyException(res.code, msg ?: "Proxy returned ${res.code}")
            }
            body
        }
    }

    suspend fun prices(addresses: Collection<String>): Map<String, PriceQuote> {
        if (addresses.isEmpty()) return emptyMap()
        val body = get("v1/prices", mapOf("addresses" to addresses.distinct().joinToString(",")))
        return json.decodeFromString(PricesResponse.serializer(), body).prices
    }

    suspend fun token(address: String): TokenDetail =
        json.decodeFromString(TokenResponse.serializer(), get("v1/token/$address")).token

    suspend fun ohlcv(pool: String, token: String?, timeframe: String = "minute", aggregate: Int = 5, limit: Int = 96) =
        json.decodeFromString(
            OhlcvResponse.serializer(),
            get(
                "v1/ohlcv/$pool",
                buildMap {
                    put("timeframe", timeframe); put("aggregate", aggregate.toString()); put("limit", limit.toString())
                    if (token != null) put("token", token)
                },
            ),
        ).candles

    suspend fun trending() = json.decodeFromString(SearchResponse.serializer(), get("v1/trending")).results

    suspend fun search(q: String) = json.decodeFromString(SearchResponse.serializer(), get("v1/search", mapOf("q" to q))).results

    suspend fun holdings(wallet: String) = json.decodeFromString(HoldingsResponse.serializer(), get("v1/wallet/$wallet/holdings"))

    suspend fun pnl(wallet: String) = json.decodeFromString(PnlResponse.serializer(), get("v1/wallet/$wallet/pnl")).tokens

    /** A Jupiter quote: the summary for the review sheet plus the raw quote to hand back for the transaction. */
    data class Quote(val summary: SwapQuote, val raw: JsonElement)

    suspend fun quote(inputMint: String, outputMint: String, amountBaseUnits: String, slippageBps: Int = 100): Quote {
        val body = get(
            "v1/swap/quote",
            mapOf("inputMint" to inputMint, "outputMint" to outputMint, "amount" to amountBaseUnits, "slippageBps" to slippageBps.toString()),
        )
        val obj = json.parseToJsonElement(body).jsonObject
        return Quote(json.decodeFromJsonElement(SwapQuote.serializer(), obj.getValue("quote")), obj.getValue("raw"))
    }

    /** Builds the unsigned swap transaction (base64) for [user]. */
    suspend fun swapTransaction(quote: Quote, user: String): SwapTxResponse {
        val payload = buildJsonObject {
            put("quote", quote.raw)
            put("userPublicKey", user)
        }
        return json.decodeFromString(SwapTxResponse.serializer(), call("v1/swap/tx", emptyMap(), payload.toString()))
    }

    suspend fun txStatus(signature: String): TxStatus = json.decodeFromString(TxStatus.serializer(), get("v1/tx/$signature"))

    /** What [owner] holds of [mint] right now. */
    suspend fun walletToken(owner: String, mint: String): WalletTokenBalance =
        json.decodeFromString(WalletTokenBalance.serializer(), get("v1/wallet/$owner/token/$mint"))

    /** What transaction [signature] actually moved for [owner] (token [mint] and SOL). */
    suspend fun txDelta(signature: String, owner: String, mint: String): TxDelta =
        json.decodeFromString(TxDelta.serializer(), get("v1/tx/$signature/delta", mapOf("owner" to owner, "mint" to mint)))

    /** Does this wallet hold a Seeker Genesis Token? */
    suspend fun seeker(owner: String): SeekerStatus = json.decodeFromString(SeekerStatus.serializer(), get("v1/seeker/$owner"))

    companion object {
        fun defaultHttp(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .build()
    }
}
