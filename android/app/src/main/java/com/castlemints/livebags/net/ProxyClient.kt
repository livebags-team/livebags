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
import okhttp3.Request
import java.util.concurrent.TimeUnit

class ProxyException(val status: Int, message: String) : Exception(message)

/** Talks only to the LiveBags proxy. The CoinGecko key lives on the proxy, never in the app. */
class ProxyClient(baseUrl: String, val http: OkHttpClient = defaultHttp()) {
    private val base = baseUrl.trimEnd('/').toHttpUrl()
    private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }

    private suspend fun get(path: String, query: Map<String, String> = emptyMap()): String = withContext(Dispatchers.IO) {
        val url = base.newBuilder().apply {
            path.trim('/').split('/').forEach { addPathSegment(it) }
            query.forEach { (k, v) -> addQueryParameter(k, v) }
        }.build()
        http.newCall(Request.Builder().url(url).get().build()).execute().use { res ->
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

    companion object {
        fun defaultHttp(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .build()
    }
}
