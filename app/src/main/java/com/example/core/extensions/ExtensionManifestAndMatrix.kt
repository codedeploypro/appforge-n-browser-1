package com.example.core.extensions

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

enum class ApiSupportLevel {
    SUPPORTED,
    PARTIAL,
    UNSUPPORTED
}

data class ExtensionApiCompatibilityItem(
    val apiName: String,
    val supportLevel: ApiSupportLevel,
    val notes: String
)

data class ExtensionCompatibilityReport(
    val isInstallable: Boolean,
    val manifestVersion: Int,
    val supportedApis: List<String>,
    val partialApis: List<String>,
    val unsupportedApis: List<String>,
    val summary: String
)

@Serializable
data class ExtensionManifest(
    @SerialName("manifest_version") val manifestVersion: Int = 0,
    val name: String = "",
    val version: String = "",
    val description: String = "",
    val author: String = "Third-party Developer",
    @SerialName("default_locale") val defaultLocale: String? = null,
    val permissions: List<String> = emptyList(),
    @SerialName("host_permissions") val hostPermissions: List<String> = emptyList(),
    @SerialName("content_scripts") val contentScripts: List<ContentScriptEntry> = emptyList(),
    val action: ActionEntry? = null,
    @SerialName("options_ui") val optionsUi: OptionsEntry? = null,
    val background: BackgroundEntry? = null,
    @SerialName("declarative_net_request") val declarativeNetRequest: DeclarativeNetRequestEntry? = null
)

@Serializable
data class ContentScriptEntry(
    val matches: List<String> = emptyList(),
    val js: List<String> = emptyList(),
    val css: List<String> = emptyList(),
    @SerialName("run_at") val runAt: String = "document_idle",
    val inlineCode: String = ""
)

@Serializable
data class ActionEntry(
    @SerialName("default_title") val defaultTitle: String = "",
    @SerialName("default_popup") val defaultPopup: String = "",
    val popupHtml: String = ""
)

@Serializable
data class OptionsEntry(
    val page: String = "",
    val optionsHtml: String = ""
)

@Serializable
data class BackgroundEntry(
    @SerialName("service_worker") val serviceWorker: String = "",
    val type: String = "classic"
)

@Serializable
data class DnrRuleResource(
    val id: String = "",
    val enabled: Boolean = true,
    val path: String = ""
)

@Serializable
data class DeclarativeNetRequestEntry(
    val blockedDomains: List<String> = emptyList(),
    @SerialName("rule_resources") val ruleResources: List<DnrRuleResource> = emptyList()
)

object CompatibilityMatrix {
    val fullMatrix: List<ExtensionApiCompatibilityItem> = listOf(
        ExtensionApiCompatibilityItem(
            apiName = "Chrome Web Store (.crx3 / .crx2 / .zip) Unpacking",
            supportLevel = ApiSupportLevel.SUPPORTED,
            notes = "Downloads official CRX3 packages directly from Chrome Web Store URLs or local .crx/.zip files with SHA-256 verification and Zip Slip isolation."
        ),
        ExtensionApiCompatibilityItem(
            apiName = "manifest_version: 3",
            supportLevel = ApiSupportLevel.SUPPORTED,
            notes = "Strictly validated; MV2 packages are rejected for security."
        ),
        ExtensionApiCompatibilityItem(
            apiName = "background.service_worker (Headless MV3 Isolate)",
            supportLevel = ApiSupportLevel.PARTIAL,
            notes = "Executes classic & ES-module service_worker scripts in an isolated offscreen virtual-origin WebView with two-way chrome.runtime messaging."
        ),
        ExtensionApiCompatibilityItem(
            apiName = "chrome.proxy (ProxyController Override)",
            supportLevel = ApiSupportLevel.PARTIAL,
            notes = "Routes WebView HTTP/HTTPS/SOCKS traffic via AndroidX ProxyController for fixed_servers and dynamic PAC FindProxyForURL configs."
        ),
        ExtensionApiCompatibilityItem(
            apiName = "chrome.webRequest & webRequestAuthProvider",
            supportLevel = ApiSupportLevel.PARTIAL,
            notes = "Supports onAuthRequired proxy/HTTP authentication credentials via HttpAuthHandler and non-blocking onBeforeRequest observation."
        ),
        ExtensionApiCompatibilityItem(
            apiName = "chrome.notifications",
            supportLevel = ApiSupportLevel.SUPPORTED,
            notes = "Posts extension alerts via Android NotificationManager on the dedicated browser extensions channel."
        ),
        ExtensionApiCompatibilityItem(
            apiName = "chrome.management (Read-Only Scope)",
            supportLevel = ApiSupportLevel.PARTIAL,
            notes = "Exposes installed extension metadata via getAll(), getSelf(), and get(id)."
        ),
        ExtensionApiCompatibilityItem(
            apiName = "content_scripts (.js / .css files & inline)",
            supportLevel = ApiSupportLevel.SUPPORTED,
            notes = "Reads unpacked JS and CSS files from the extension package and injects them into matching URLs with a scoped MV3 chrome.* shim."
        ),
        ExtensionApiCompatibilityItem(
            apiName = "chrome.storage.local & chrome.i18n",
            supportLevel = ApiSupportLevel.SUPPORTED,
            notes = "Persistent per-extension storage shared across popup, options, and background runner plus _locales/__MSG_*__ localization."
        ),
        ExtensionApiCompatibilityItem(
            apiName = "chrome.runtime (getManifest / getURL / sendMessage)",
            supportLevel = ApiSupportLevel.SUPPORTED,
            notes = "Bidirectional message passing between popup/options UI and background service worker."
        ),
        ExtensionApiCompatibilityItem(
            apiName = "chrome.tabs (query / create / update)",
            supportLevel = ApiSupportLevel.PARTIAL,
            notes = "Safe subset exposed; tabCapture and debugger attachment unsupported."
        ),
        ExtensionApiCompatibilityItem(
            apiName = "declarativeNetRequest (rule_resources & blockedDomains)",
            supportLevel = ApiSupportLevel.PARTIAL,
            notes = "Static block rulesets (requestDomains & domain urlFilter) enforced in network request interceptor."
        ),
        ExtensionApiCompatibilityItem(
            apiName = "action.default_popup & options_ui",
            supportLevel = ApiSupportLevel.SUPPORTED,
            notes = "Unpacked popup and options HTML/CSS/JS served from isolated per-extension virtual origin with full chrome.* bridge."
        ),
        ExtensionApiCompatibilityItem(
            apiName = "webRequestBlocking / debugger / nativeMessaging / offscreen",
            supportLevel = ApiSupportLevel.UNSUPPORTED,
            notes = "Blocked by MV3 and Android sandbox policy; clearly reported before install."
        ),
        ExtensionApiCompatibilityItem(
            apiName = "tabCapture / desktopCapture / cookies (global) / sidePanel",
            supportLevel = ApiSupportLevel.UNSUPPORTED,
            notes = "Not available in Android mobile browser extension runtime."
        )
    )

    private val supportedSet = setOf(
        "storage",
        "activeTab",
        "scripting",
        "alarms",
        "notifications",
        "unlimitedStorage"
    )
    private val partialSet = setOf(
        "tabs",
        "declarativeNetRequest",
        "declarativeNetRequestWithHostAccess",
        "declarativeNetRequestFeedback",
        "contextMenus",
        "proxy",
        "webRequest",
        "webRequestAuthProvider",
        "management"
    )
    private val unsupportedSet = setOf(
        "webRequestBlocking", "debugger", "nativeMessaging",
        "tabCapture", "desktopCapture", "cookies",
        "history", "offscreen", "sidePanel", "webNavigation", "bookmarks",
        "downloads", "identity"
    )

    fun isPermissionSupported(permission: String): Boolean =
        permission in supportedSet || permission in partialSet

    fun evaluateManifest(manifest: ExtensionManifest): ExtensionCompatibilityReport {
        if (manifest.manifestVersion != 3) {
            return ExtensionCompatibilityReport(
                isInstallable = false,
                manifestVersion = manifest.manifestVersion,
                supportedApis = emptyList(),
                partialApis = emptyList(),
                unsupportedApis = listOf("manifest_version:${manifest.manifestVersion} (MV3 required)"),
                summary = "Rejected: Only Manifest V3 extensions are supported."
            )
        }
        val supported = mutableListOf<String>()
        val partial = mutableListOf<String>()
        val unsupported = mutableListOf<String>()

        if (manifest.contentScripts.isNotEmpty()) supported += "content_scripts"
        if (manifest.action != null) supported += "action.default_popup"
        if (manifest.optionsUi != null) supported += "options_ui"
        if (manifest.background != null) partial += "background.service_worker"
        if (manifest.declarativeNetRequest != null) partial += "declarativeNetRequest"

        manifest.permissions.forEach { perm ->
            when (perm) {
                in supportedSet -> supported += perm
                in partialSet -> partial += perm
                in unsupportedSet -> unsupported += perm
                else -> unsupported += "$perm (unrecognized API)"
            }
        }

        val summary = when {
            unsupported.isEmpty() && partial.isEmpty() -> "Full compatibility with N Browser MV3 runtime"
            unsupported.isEmpty() -> "Compatible (${partial.size} scoped partial APIs)"
            else -> "Partial compatibility — ${unsupported.size} unsupported API(s) disabled"
        }

        return ExtensionCompatibilityReport(
            isInstallable = manifest.name.isNotBlank() && manifest.version.isNotBlank(),
            manifestVersion = manifest.manifestVersion,
            supportedApis = supported.distinct(),
            partialApis = partial.distinct(),
            unsupportedApis = unsupported.distinct(),
            summary = summary
        )
    }
}

object ManifestV3Parser {
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    fun parse(manifestJson: String): Result<ExtensionManifest> = runCatching {
        val manifest = json.decodeFromString<ExtensionManifest>(manifestJson)
        require(manifest.manifestVersion == 3) {
            "Unsupported manifest_version=${manifest.manifestVersion}. Only Manifest V3 is allowed."
        }
        require(manifest.name.isNotBlank()) { "Manifest missing extension name." }
        require(manifest.version.isNotBlank()) { "Manifest missing extension version." }
        manifest
    }
}
