package com.example.core.browser.engine

import android.graphics.Bitmap
import android.view.View
import kotlinx.coroutines.flow.StateFlow
import java.io.File

enum class BrowserEngineKind(val displayLabel: String, val isPrototypeAdapter: Boolean) {
    CHROMIUM_NATIVE("Chromium Content Engine", isPrototypeAdapter = false),
    ANDROID_WEBVIEW_PROTOTYPE("WebView Prototype Adapter (Chromium Target Ready)", isPrototypeAdapter = true)
}

data class EngineCapabilities(
    val engineKind: BrowserEngineKind,
    val engineVersion: String,
    val supportsSafeBrowsing: Boolean,
    val supportsContentScripts: Boolean,
    val supportsDeclarativeNetBlocking: Boolean,
    val supportsNativeExtensionIsolate: Boolean,
    val supportsPictureInPicture: Boolean,
    val supportsWebArchiveSave: Boolean
)

data class ReaderArticle(
    val title: String,
    val byline: String,
    val contentParagraphs: List<String>,
    val wordCount: Int
)

data class WebContextAction(
    val url: String,
    val imageUrl: String?,
    val selectedText: String?,
    val isLink: Boolean,
    val isImage: Boolean
)

data class PendingDownloadEvent(
    val url: String,
    val userAgent: String,
    val contentDisposition: String,
    val mimeType: String,
    val contentLength: Long
)

data class SitePermissionPrompt(
    val origin: String,
    val permissionType: String, // CAMERA, MICROPHONE, LOCATION
    val onDecision: (Boolean) -> Unit
)

data class EngineUiState(
    val currentUrl: String = "nbrowser://home",
    val title: String = "N Browser",
    val progress: Int = 0,
    val isLoading: Boolean = false,
    val canGoBack: Boolean = false,
    val canGoForward: Boolean = false,
    val isSecureHttps: Boolean = true,
    val securitySummary: String = "Encrypted HTTPS connection",
    val tlsErrorMessage: String? = null,
    val safeBrowsingWarningUrl: String? = null,
    val safeBrowsingReason: String? = null,
    val httpUpgradeFallbackUrl: String? = null,
    val blockedTrackersCount: Int = 0,
    val blockedPopupsCount: Int = 0,
    val findActiveMatchIndex: Int = 0,
    val findTotalMatches: Int = 0,
    val rendererCrashed: Boolean = false,
    val fullscreenView: View? = null
)

/**
 * Isolated BrowserEngine abstraction separating UI/features from the underlying rendering runtime.
 * Designed so the native Chromium Content/WebLayer target can replace the WebView prototype adapter
 * without modifying feature modules or ViewModels.
 */
interface BrowserEngine {
    val capabilities: EngineCapabilities
    val state: StateFlow<EngineUiState>

    fun loadUrl(url: String)
    fun reload()
    fun stopLoading()
    fun goBack(): Boolean
    fun goForward(): Boolean
    fun setDesktopMode(enabled: Boolean)
    fun setTextZoom(percent: Int)
    fun setJavaScriptEnabled(enabled: Boolean)
    fun setThirdPartyCookiesEnabled(enabled: Boolean)
    fun setTrackingProtectionEnabled(enabled: Boolean)
    fun setSafeBrowsingEnabled(enabled: Boolean)
    fun setPopupBlockingEnabled(enabled: Boolean)
    fun setHttpsFirstEnabled(enabled: Boolean)
    fun proceedWithHttpFallback(httpUrl: String)
    fun dismissSecurityInterstitial()
    fun findInPage(query: String)
    fun findNext(forward: Boolean)
    fun clearFindMatches()
    suspend fun extractPageText(): String
    suspend fun extractReaderArticle(): ReaderArticle?
    fun injectContentScript(extensionId: String, script: String)
    fun evaluateJavaScript(script: String, onResult: (String?) -> Unit = {})
    fun captureScreenshot(): Bitmap?
    fun captureThumbnail(maxWidth: Int = 360, maxHeight: Int = 240): Bitmap?
    fun setNightPageMode(enabled: Boolean)
    fun saveWebArchive(targetFile: File, onComplete: (Boolean) -> Unit)
    fun printCurrentPage(jobName: String)
    fun clearCookiesAndSiteData()
    fun clearCache()
    fun exitFullscreen()
    fun onPause()
    fun onResume()
    fun destroy()
}
