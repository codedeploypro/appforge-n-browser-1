package com.example.core.common

import android.net.Uri
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.Locale

object UrlUtils {
    const val ABOUT_HOME = "nbrowser://home"
    const val ABOUT_BLANK = "about:blank"

    private val BLOCKED_SCHEMES = setOf("javascript", "vbscript", "file")

    fun isBlockedScheme(url: String): Boolean {
        val scheme = runCatching { Uri.parse(url.trim()).scheme?.lowercase(Locale.ROOT) }.getOrNull()
        return scheme != null && scheme in BLOCKED_SCHEMES
    }

    fun isWebUrl(input: String): Boolean {
        val trimmed = input.trim()
        if (trimmed.isEmpty() || trimmed.contains(" ")) return false
        if (trimmed.startsWith("http://", ignoreCase = true) ||
            trimmed.startsWith("https://", ignoreCase = true) ||
            trimmed.startsWith("nbrowser://", ignoreCase = true) ||
            trimmed == ABOUT_BLANK
        ) {
            return true
        }
        val domainPattern = Regex("^[a-zA-Z0-9]([a-zA-Z0-9\\-]{0,61}[a-zA-Z0-9])?(\\.[a-zA-Z]{2,})+(/.*)?$")
        val localhostPattern = Regex("^(localhost|127\\.0\\.0\\.1)(:\\d+)?(/.*)?$")
        return domainPattern.matches(trimmed) || localhostPattern.matches(trimmed)
    }

    /**
     * Resolves user omnibox input to either a normalized URL (preferring HTTPS when HTTPS-First is active)
     * or a search query URL using the configured search engine template.
     */
    fun resolveInputToUrl(
        input: String,
        searchTemplateUrl: String,
        httpsFirst: Boolean = true
    ): String {
        val trimmed = input.trim()
        if (trimmed.isEmpty()) return ABOUT_HOME
        if (isBlockedScheme(trimmed)) return ABOUT_BLANK
        if (trimmed.startsWith("nbrowser://", ignoreCase = true) || trimmed == ABOUT_BLANK) {
            return trimmed
        }
        if (isWebUrl(trimmed)) {
            return when {
                trimmed.startsWith("https://", ignoreCase = true) -> trimmed
                trimmed.startsWith("http://", ignoreCase = true) -> trimmed
                trimmed.startsWith("localhost", ignoreCase = true) ||
                    trimmed.startsWith("127.0.0.1") -> "http://$trimmed"
                httpsFirst -> "https://$trimmed"
                else -> "http://$trimmed"
            }
        }
        val encoded = URLEncoder.encode(trimmed, StandardCharsets.UTF_8.name())
        return if (searchTemplateUrl.contains("{query}")) {
            searchTemplateUrl.replace("{query}", encoded)
        } else {
            "$searchTemplateUrl$encoded"
        }
    }

    fun extractHost(url: String): String {
        if (url == ABOUT_HOME) return "N Browser Home"
        return runCatching {
            val uri = Uri.parse(url)
            uri.host?.removePrefix("www.") ?: url
        }.getOrDefault(url)
    }

    fun isHttps(url: String): Boolean = url.startsWith("https://", ignoreCase = true)

    fun isHttp(url: String): Boolean = url.startsWith("http://", ignoreCase = true)

    fun upgradeToHttps(url: String): String {
        return if (url.startsWith("http://", ignoreCase = true)) {
            "https://" + url.substring(7)
        } else {
            url
        }
    }
}
