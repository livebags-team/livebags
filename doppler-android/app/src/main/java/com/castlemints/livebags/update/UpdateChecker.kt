package com.castlemints.livebags.update

import com.castlemints.livebags.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Dev builds are published to the "dev-latest" GitHub release, whose notes carry the commit, e.g. "(7e6df1f)".
 * If that commit differs from the one this APK was built from, there is a newer build to install.
 */
class UpdateChecker(private val http: OkHttpClient) {
    data class Update(val commit: String, val downloadUrl: String, val pageUrl: String)

    suspend fun check(): Update? = withContext(Dispatchers.IO) {
        val mine = BuildConfig.GIT_SHA
        if (mine == "dev") return@withContext null // local builds don't nag
        // Ask the API first (it may cache the release), then GitHub: the repo is public.
        fromProxy(mine)?.let { return@withContext it }
        runCatching {
            val req = Request.Builder()
                .url("https://api.github.com/repos/livebags-team/livebags/releases/tags/doppler-dev-latest")
                .header("Accept", "application/vnd.github+json")
                .build()
            http.newCall(req).execute().use { res ->
                if (!res.isSuccessful) return@use null
                val obj = Json.parseToJsonElement(res.body?.string().orEmpty()).jsonObject
                val notes = obj["body"]?.jsonPrimitive?.content.orEmpty()
                val latest = Regex("""\(([0-9a-f]{7})\)""").find(notes)?.groupValues?.get(1) ?: return@use null
                if (mine.startsWith(latest)) return@use null
                val apk = obj["assets"]?.jsonArray
                    ?.map { it.jsonObject }
                    ?.firstOrNull { it["name"]?.jsonPrimitive?.content == "livebags-doppler.apk" }
                    ?.get("browser_download_url")?.jsonPrimitive?.content ?: return@use null
                Update(latest, apk, obj["html_url"]?.jsonPrimitive?.content ?: apk)
            }
        }.getOrNull()
    }

    private fun fromProxy(mine: String): Update? = runCatching {
        val req = Request.Builder().url(BuildConfig.PROXY_URL.trimEnd('/') + "/v1/app/latest").build()
        http.newCall(req).execute().use { res ->
            if (!res.isSuccessful) return@use null
            val obj = Json.parseToJsonElement(res.body?.string().orEmpty()).jsonObject
            val latest = obj["commit"]?.jsonPrimitive?.contentOrNull ?: return@use null
            if (mine.startsWith(latest)) return@use null
            val url = obj["downloadUrl"]?.jsonPrimitive?.contentOrNull ?: return@use null
            Update(latest, url, url)
        }
    }.getOrNull()
}
