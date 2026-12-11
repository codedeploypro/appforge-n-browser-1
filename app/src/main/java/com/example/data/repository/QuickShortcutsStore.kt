package com.example.data.repository

import android.content.Context
import com.example.core.common.UrlUtils
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

data class QuickShortcut(
    val title: String,
    val url: String,
    val badge: String,
    val isPinnedDefault: Boolean = false
)

class QuickShortcutsStore(context: Context) {

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _shortcuts = MutableStateFlow(loadShortcuts())
    val shortcuts: StateFlow<List<QuickShortcut>> = _shortcuts.asStateFlow()

    private fun loadShortcuts(): List<QuickShortcut> {
        val raw = prefs.getString(KEY_SHORTCUTS_JSON, null) ?: return DEFAULT_SHORTCUTS
        return runCatching {
            val arr = JSONArray(raw)
            val list = buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    val title = obj.optString("title").trim()
                    val url = obj.optString("url").trim()
                    val badge = obj.optString("badge").trim()
                    val pinned = obj.optBoolean("isPinnedDefault", false)
                    if (title.isNotEmpty() && url.isNotEmpty()) {
                        add(
                            QuickShortcut(
                                title = title,
                                url = url,
                                badge = badge.ifEmpty { computeBadge(title, url) },
                                isPinnedDefault = pinned
                            )
                        )
                    }
                }
            }
            list.ifEmpty { DEFAULT_SHORTCUTS }
        }.getOrDefault(DEFAULT_SHORTCUTS)
    }

    fun addShortcut(rawTitle: String, rawUrl: String): Result<QuickShortcut> = runCatching {
        val normalizedUrl = normalizeUrl(rawUrl)
        require(normalizedUrl.startsWith("http://") || normalizedUrl.startsWith("https://")) {
            "Enter a valid web address"
        }
        val cleanTitle = rawTitle.trim().ifBlank { UrlUtils.extractHost(normalizedUrl) }
        val badge = computeBadge(cleanTitle, normalizedUrl)
        val created = QuickShortcut(
            title = cleanTitle,
            url = normalizedUrl,
            badge = badge,
            isPinnedDefault = false
        )
        val current = _shortcuts.value.filterNot { it.url.equals(normalizedUrl, ignoreCase = true) }
        val updated = listOf(created) + current
        persist(updated)
        created
    }

    fun removeShortcut(url: String) {
        val updated = _shortcuts.value.filterNot { it.url == url }
        persist(updated.ifEmpty { DEFAULT_SHORTCUTS })
    }

    fun resetDefaults() {
        persist(DEFAULT_SHORTCUTS)
    }

    private fun persist(list: List<QuickShortcut>) {
        val arr = JSONArray()
        list.forEach { item ->
            arr.put(
                JSONObject().apply {
                    put("title", item.title)
                    put("url", item.url)
                    put("badge", item.badge)
                    put("isPinnedDefault", item.isPinnedDefault)
                }
            )
        }
        prefs.edit().putString(KEY_SHORTCUTS_JSON, arr.toString()).apply()
        _shortcuts.value = list
    }

    private fun normalizeUrl(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return ""
        return if (trimmed.startsWith("http://", ignoreCase = true) ||
            trimmed.startsWith("https://", ignoreCase = true)
        ) trimmed else "https://$trimmed"
    }

    private fun computeBadge(title: String, url: String): String {
        val words = title.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
        if (words.size >= 2) {
            return "${words[0].first().uppercaseChar()}${words[1].first().uppercaseChar()}"
        }
        val base = title.ifBlank { UrlUtils.extractHost(url) }
            .replace(Regex("[^A-Za-z0-9]"), "")
        return base.take(2).uppercase().ifBlank { "NB" }
    }

    companion object {
        private const val PREFS_NAME = "nbrowser_quick_shortcuts"
        private const val KEY_SHORTCUTS_JSON = "shortcuts_json"

        val DEFAULT_SHORTCUTS = listOf(
            QuickShortcut("Chromium", "https://www.chromium.org", "CR", isPinnedDefault = true),
            QuickShortcut("Android Dev", "https://developer.android.com", "AD", isPinnedDefault = true),
            QuickShortcut("Wikipedia", "https://en.wikipedia.org", "WK", isPinnedDefault = true),
            QuickShortcut("MDN Docs", "https://developer.mozilla.org", "MD", isPinnedDefault = true),
            QuickShortcut("DuckDuckGo", "https://duckduckgo.com", "DD", isPinnedDefault = true),
            QuickShortcut("GitHub", "https://github.com", "GH", isPinnedDefault = true)
        )
    }
}
