package com.example.core.network

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.ConnectionSpec
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.concurrent.TimeUnit

object NetworkClientProvider {
    val secureHttpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectionSpecs(listOf(ConnectionSpec.MODERN_TLS, ConnectionSpec.COMPATIBLE_TLS))
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }
}

class SearchSuggestionService(
    private val client: OkHttpClient = NetworkClientProvider.secureHttpClient
) {
    suspend fun fetchSuggestions(
        query: String,
        suggestionUrlTemplate: String?
    ): List<String> = withContext(Dispatchers.IO) {
        if (query.isBlank() || suggestionUrlTemplate.isNullOrBlank()) return@withContext emptyList()
        val encoded = URLEncoder.encode(query.trim(), StandardCharsets.UTF_8.name())
        val targetUrl = suggestionUrlTemplate.replace("{query}", encoded)
        if (!targetUrl.startsWith("https://")) return@withContext emptyList()

        runCatching {
            val request = Request.Builder()
                .url(targetUrl)
                .header("Accept", "application/json")
                .build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@use emptyList()
                val body = response.body?.string().orEmpty()
                if (body.isBlank()) return@use emptyList()
                val root = JSONArray(body)
                if (root.length() < 2) return@use emptyList()
                val suggestions = root.getJSONArray(1)
                buildList {
                    for (i in 0 until minOf(suggestions.length(), 6)) {
                        val item = suggestions.optString(i)
                        if (item.isNotBlank()) add(item)
                    }
                }
            }
        }.getOrDefault(emptyList())
    }
}
