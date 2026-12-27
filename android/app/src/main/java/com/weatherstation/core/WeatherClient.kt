package com.weatherstation.core

import java.net.HttpURLConnection
import java.net.URL

sealed class FetchResult<out T> {
    data class Ok<T>(val value: T, val rawJson: String) : FetchResult<T>()
    data class SchemaMismatch(val foundVersion: Int) : FetchResult<Nothing>()
    data class Error(val message: String) : FetchResult<Nothing>()
}

/**
 * Plain LAN HTTP client targeting the Termux Python backend.
 * Runs synchronously — always call from a background thread.
 */
object WeatherClient {
    private const val CONNECT_TIMEOUT_MS = 5_000
    private const val READ_TIMEOUT_MS = 8_000

    fun fetchSnapshot(baseUrl: String): FetchResult<WeatherSnapshot> {
        val url = normalizeBaseUrl(baseUrl) + "/api/snapshot"
        return when (val raw = httpGet(url)) {
            is FetchResult.Ok -> try {
                val snap = WeatherSnapshot.fromJson(raw.rawJson)
                if (snap.schemaVersion != SUPPORTED_SCHEMA_VERSION) {
                    FetchResult.SchemaMismatch(snap.schemaVersion)
                } else {
                    FetchResult.Ok(snap, raw.rawJson)
                }
            } catch (e: Exception) {
                FetchResult.Error("Parse error: ${e.message}")
            }
            is FetchResult.Error -> raw
            is FetchResult.SchemaMismatch -> raw
        }
    }

    fun fetchHistory(baseUrl: String, window: HistoryWindow): FetchResult<HistoryPayload> {
        val url = normalizeBaseUrl(baseUrl) + "/api/history?window=${window.queryKey}"
        return when (val raw = httpGet(url)) {
            is FetchResult.Ok -> try {
                val payload = WeatherSnapshot.historyFromJson(raw.rawJson, window)
                if (payload.schemaVersion != SUPPORTED_SCHEMA_VERSION) {
                    FetchResult.SchemaMismatch(payload.schemaVersion)
                } else {
                    FetchResult.Ok(payload, raw.rawJson)
                }
            } catch (e: Exception) {
                FetchResult.Error("Parse error: ${e.message}")
            }
            is FetchResult.Error -> raw
            is FetchResult.SchemaMismatch -> raw
        }
    }

    fun normalizeBaseUrl(raw: String): String = raw.trim().trimEnd('/')

    private fun httpGet(urlStr: String): FetchResult<String> {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                useCaches = false
                setRequestProperty("Accept-Encoding", "identity")
            }
            val code = conn.responseCode
            if (code !in 200..299) {
                FetchResult.Error("HTTP $code")
            } else {
                val body = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                FetchResult.Ok(body, body)
            }
        } catch (e: Exception) {
            FetchResult.Error("${e.javaClass.simpleName}: ${e.message ?: "Network error"}")
        } finally {
            conn?.disconnect()
        }
    }
}
