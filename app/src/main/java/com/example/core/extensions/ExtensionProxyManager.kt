package com.example.core.extensions

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.webkit.ProxyConfig
import androidx.webkit.ProxyController
import androidx.webkit.WebViewFeature
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import java.util.concurrent.Executor

data class ActiveExtensionProxy(
    val extensionId: String,
    val extensionName: String,
    val mode: String,
    val proxyRules: List<String>,
    val bypassRules: List<String>,
    val appliedToWebView: Boolean
) {
    val summary: String
        get() = if (proxyRules.isEmpty()) {
            "Direct ($mode)"
        } else {
            "${proxyRules.first()} via $extensionName"
        }
}

data class ParsedProxyConfig(
    val mode: String,
    val proxyUrls: List<String>,
    val bypassRules: List<String>
)

/**
 * Applies MV3 chrome.proxy.settings configurations to Android System WebView via
 * [ProxyController] when [WebViewFeature.PROXY_OVERRIDE] is supported.
 */
class ExtensionProxyManager(
    context: Context
) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val mainExecutor = Executor { runnable -> mainHandler.post(runnable) }

    private val _activeProxy = MutableStateFlow<ActiveExtensionProxy?>(null)
    val activeProxy: StateFlow<ActiveExtensionProxy?> = _activeProxy.asStateFlow()

    private val perExtensionSettingsJson = mutableMapOf<String, String>()

    fun isProxyOverrideSupported(): Boolean =
        runCatching { WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE) }.getOrDefault(false)

    fun getSettingsJson(extensionId: String): String =
        perExtensionSettingsJson[extensionId] ?: """{"value":{"mode":"system"},"levelOfControl":"controllable_by_this_extension"}"""

    fun applyChromeProxySettings(
        extensionId: String,
        extensionName: String,
        configJson: String,
        resolvedPacDirective: String? = null
    ): Result<ActiveExtensionProxy?> = runCatching {
        val root = JSONObject(configJson)
        val valueObj = root.optJSONObject("value") ?: root
        val parsed = parseChromeProxyValue(valueObj, resolvedPacDirective)

        perExtensionSettingsJson[extensionId] = JSONObject().apply {
            put("value", valueObj)
            put("levelOfControl", "controlled_by_this_extension")
        }.toString()

        if (parsed.mode == "direct" || parsed.mode == "system" || parsed.proxyUrls.isEmpty()) {
            clearProxyOverrideInternal()
            if (_activeProxy.value?.extensionId == extensionId) {
                _activeProxy.value = null
            }
            return@runCatching null
        }

        var appliedToWebView = false
        if (isProxyOverrideSupported()) {
            val builder = ProxyConfig.Builder()
            parsed.proxyUrls.forEach { ruleUrl ->
                builder.addProxyRule(ruleUrl)
            }
            parsed.bypassRules.forEach { bypass ->
                builder.addBypassRule(bypass)
            }
            // Keep internal virtual extension origin direct so local UI/worker assets always resolve
            builder.addBypassRule(ExtensionRuntime.EXTENSION_VIRTUAL_HOST)
            if (WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE_REVERSE_BYPASS)) {
                builder.setReverseBypassEnabled(false)
            }
            val config = builder.build()
            runOnMainThread {
                runCatching {
                    ProxyController.getInstance().setProxyOverride(config, mainExecutor) {}
                }
            }
            appliedToWebView = true
        }

        val status = ActiveExtensionProxy(
            extensionId = extensionId,
            extensionName = extensionName,
            mode = parsed.mode,
            proxyRules = parsed.proxyUrls,
            bypassRules = parsed.bypassRules,
            appliedToWebView = appliedToWebView
        )
        _activeProxy.value = status
        status
    }

    fun clearForExtension(extensionId: String) {
        perExtensionSettingsJson.remove(extensionId)
        if (_activeProxy.value?.extensionId == extensionId) {
            clearAllProxies()
        }
    }

    fun clearAllProxies() {
        _activeProxy.value = null
        clearProxyOverrideInternal()
    }

    private fun clearProxyOverrideInternal() {
        if (!isProxyOverrideSupported()) return
        runOnMainThread {
            runCatching {
                ProxyController.getInstance().clearProxyOverride(mainExecutor) {}
            }
        }
    }

    private fun runOnMainThread(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            block()
        } else {
            mainHandler.post(block)
        }
    }

    companion object {
        fun parseChromeProxyValue(
            valueObj: JSONObject,
            resolvedPacDirective: String? = null
        ): ParsedProxyConfig {
            val mode = valueObj.optString("mode", "direct").lowercase(Locale.ROOT)
            val proxyUrls = linkedSetOf<String>()
            val bypassRules = linkedSetOf<String>()

            when (mode) {
                "direct", "system", "auto_detect" -> Unit
                "fixed_servers" -> {
                    val rules = valueObj.optJSONObject("rules")
                    if (rules != null) {
                        listOf("singleProxy", "proxyForHttps", "proxyForHttp", "fallbackProxy").forEach { key ->
                            rules.optJSONObject(key)?.let { server ->
                                formatProxyServerUrl(server)?.let { proxyUrls += it }
                            }
                        }
                        val bypassArr = rules.optJSONArray("bypassList") ?: JSONArray()
                        for (i in 0 until bypassArr.length()) {
                            val b = bypassArr.optString(i).trim()
                            if (b.isNotBlank()) bypassRules += b
                        }
                    }
                }
                "pac_script" -> {
                    val directiveSource = resolvedPacDirective?.takeIf { it.isNotBlank() }
                        ?: valueObj.optJSONObject("pacScript")?.optString("data").orEmpty()
                    proxyUrls += extractProxyRulesFromPacString(directiveSource)
                }
            }

            return ParsedProxyConfig(
                mode = mode,
                proxyUrls = proxyUrls.toList(),
                bypassRules = bypassRules.toList()
            )
        }

        private fun formatProxyServerUrl(server: JSONObject): String? {
            val host = server.optString("host").trim()
            if (host.isBlank()) return null
            val rawScheme = server.optString("scheme", "http").trim().lowercase(Locale.ROOT)
            val scheme = when (rawScheme) {
                "https" -> "https"
                "socks", "socks5" -> "socks5"
                "socks4" -> "socks4"
                else -> "http"
            }
            val port = server.optInt("port", -1)
            return if (port > 0) "$scheme://$host:$port" else "$scheme://$host"
        }

        fun extractProxyRulesFromPacString(pacText: String): List<String> {
            if (pacText.isBlank()) return emptyList()
            val regex = Regex("""\b(HTTPS|PROXY|HTTP|SOCKS5|SOCKS4|SOCKS)\s+([A-Za-z0-9.\-\[\]:]+):(\d{1,5})""", RegexOption.IGNORE_CASE)
            return regex.findAll(pacText).mapNotNull { match ->
                val keyword = match.groupValues[1].uppercase(Locale.ROOT)
                val host = match.groupValues[2]
                val port = match.groupValues[3].toIntOrNull() ?: return@mapNotNull null
                if (port !in 1..65535) return@mapNotNull null
                val scheme = when (keyword) {
                    "HTTPS" -> "https"
                    "SOCKS5", "SOCKS" -> "socks5"
                    "SOCKS4" -> "socks4"
                    else -> "http"
                }
                "$scheme://$host:$port"
            }.distinct().toList()
        }
    }
}
