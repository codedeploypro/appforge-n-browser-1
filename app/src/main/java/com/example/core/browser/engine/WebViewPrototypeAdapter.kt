package com.example.core.browser.engine

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.graphics.Canvas
import android.net.http.SslError
import android.os.Build
import android.os.Message
import android.print.PrintAttributes
import android.print.PrintManager
import android.view.View
import android.webkit.CookieManager
import android.webkit.GeolocationPermissions
import android.webkit.HttpAuthHandler
import android.webkit.JavascriptInterface
import android.webkit.PermissionRequest
import android.webkit.RenderProcessGoneDetail
import android.webkit.SslErrorHandler
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.example.core.common.UrlUtils
import com.example.core.security.SafeBrowsingPolicy
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.suspendCancellableCoroutine
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.File
import kotlin.coroutines.resume

/**
 * Prototype Android WebView adapter implementing [BrowserEngine].
 * Strictly enforces TLS certificate validation (never ignores SSL errors), Safe Browsing,
 * tracker blocking, and isolated extension script injection.
 * Clearly labeled as a prototype adapter pending native Chromium Content target integration.
 */
@SuppressLint("SetJavaScriptEnabled")
class WebViewPrototypeAdapter(
    private val context: Context,
    val isPrivateMode: Boolean,
    private val onPageVisited: (url: String, title: String) -> Unit,
    private val onDownloadRequested: (PendingDownloadEvent) -> Unit,
    private val onContextAction: (WebContextAction) -> Unit,
    private val onSitePermissionRequest: (SitePermissionPrompt) -> Unit,
    private val onCredentialCapturePrompt: (origin: String, username: String, password: String) -> Unit,
    private val onRequestScriptsForUrl: (String) -> List<Pair<String, String>>,
    private val shouldBlockRequestByExtensions: (String) -> Boolean,
    private val onOpenNewTabUrl: (String, Boolean) -> Unit,
    private val onRendererCrashRecorded: () -> Unit,
    private val onPageLoadTimingRecorded: (Long) -> Unit,
    private val onHttpAuthRequest: ((host: String, realm: String, port: Int, onResult: (user: String?, pass: String?) -> Unit) -> Unit)? = null,
    private val onRequestObserved: ((url: String) -> Unit)? = null,
    private val onThumbnailCaptured: ((Bitmap) -> Unit)? = null
) : BrowserEngine {

    private var desktopMode = false
    private var trackingProtection = true
    private var safeBrowsingEnabled = true
    private var popupBlockingEnabled = true
    private var httpsFirstEnabled = true
    private var nightPageMode = false
    private var allowHttpOnceUrl: String? = null
    private var pageStartTimeMillis: Long = 0L
    private var customFullscreenCallback: WebChromeClient.CustomViewCallback? = null

    private val defaultUserAgent: String
    private val desktopUserAgent =
        "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/134.0.0.0 Safari/537.36"

    private val _state = MutableStateFlow(EngineUiState())
    override val state: StateFlow<EngineUiState> = _state.asStateFlow()

    val webView: WebView = WebView(context).apply {
        defaultUserAgent = settings.userAgentString
        configureSettings(this)
        configureClients(this)
        addJavascriptInterface(CredentialBridge(), "NBrowserCredentialBridge")
        setDownloadListener { url, userAgent, contentDisposition, mimetype, contentLength ->
            onDownloadRequested(
                PendingDownloadEvent(
                    url = url,
                    userAgent = userAgent,
                    contentDisposition = contentDisposition,
                    mimeType = mimetype,
                    contentLength = contentLength
                )
            )
        }
        setOnLongClickListener { view ->
            val hitResult = (view as? WebView)?.hitTestResult ?: return@setOnLongClickListener false
            when (hitResult.type) {
                WebView.HitTestResult.SRC_ANCHOR_TYPE,
                WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE -> {
                    val extra = hitResult.extra ?: return@setOnLongClickListener false
                    onContextAction(
                        WebContextAction(
                            url = extra,
                            imageUrl = if (hitResult.type == WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE) extra else null,
                            selectedText = null,
                            isLink = true,
                            isImage = hitResult.type == WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE
                        )
                    )
                    true
                }
                WebView.HitTestResult.IMAGE_TYPE -> {
                    val extra = hitResult.extra ?: return@setOnLongClickListener false
                    onContextAction(
                        WebContextAction(
                            url = extra,
                            imageUrl = extra,
                            selectedText = null,
                            isLink = false,
                            isImage = true
                        )
                    )
                    true
                }
                else -> false
            }
        }
        setFindListener { activeMatchOrdinal, numberOfMatches, isDoneCounting ->
            if (isDoneCounting) {
                _state.update {
                    it.copy(
                        findActiveMatchIndex = if (numberOfMatches > 0) activeMatchOrdinal + 1 else 0,
                        findTotalMatches = numberOfMatches
                    )
                }
            }
        }
    }

    override val capabilities: EngineCapabilities by lazy {
        val pkgVersion = runCatching {
            WebViewCompat.getCurrentWebViewPackage(context)?.versionName ?: "System WebView"
        }.getOrDefault("System WebView")
        EngineCapabilities(
            engineKind = BrowserEngineKind.ANDROID_WEBVIEW_PROTOTYPE,
            engineVersion = pkgVersion,
            supportsSafeBrowsing = WebViewFeature.isFeatureSupported(WebViewFeature.SAFE_BROWSING_ENABLE),
            supportsContentScripts = true,
            supportsDeclarativeNetBlocking = true,
            supportsNativeExtensionIsolate = false,
            supportsPictureInPicture = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O,
            supportsWebArchiveSave = true
        )
    }

    private fun configureSettings(view: WebView) {
        view.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = !isPrivateMode
            databaseEnabled = !isPrivateMode
            setSupportZoom(true)
            builtInZoomControls = true
            displayZoomControls = false
            useWideViewPort = true
            loadWithOverviewMode = true
            setSupportMultipleWindows(true)
            javaScriptCanOpenWindowsAutomatically = false
            allowFileAccess = false
            allowContentAccess = false
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            if (isPrivateMode) {
                cacheMode = WebSettings.LOAD_NO_CACHE
            }
        }
        if (WebViewFeature.isFeatureSupported(WebViewFeature.SAFE_BROWSING_ENABLE)) {
            WebSettingsCompat.setSafeBrowsingEnabled(view.settings, true)
        }
        CookieManager.getInstance().setAcceptCookie(!isPrivateMode)
        CookieManager.getInstance().setAcceptThirdPartyCookies(view, false)
    }

    private fun configureClients(view: WebView) {
        view.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val url = request.url.toString()
                if (UrlUtils.isBlockedScheme(url)) {
                    return true
                }
                val verdict = SafeBrowsingPolicy.evaluateUrl(url, safeBrowsingEnabled)
                if (!verdict.isSafe) {
                    _state.update {
                        it.copy(
                            isLoading = false,
                            safeBrowsingWarningUrl = url,
                            safeBrowsingReason = verdict.reason
                        )
                    }
                    return true
                }
                if (httpsFirstEnabled && UrlUtils.isHttp(url) && allowHttpOnceUrl != url) {
                    val upgraded = UrlUtils.upgradeToHttps(url)
                    _state.update { it.copy(httpUpgradeFallbackUrl = url) }
                    view.loadUrl(upgraded)
                    return true
                }
                return false
            }

            override fun shouldInterceptRequest(
                view: WebView,
                request: WebResourceRequest
            ): WebResourceResponse? {
                val url = request.url.toString()
                if (trackingProtection && SafeBrowsingPolicy.isKnownTrackerUrl(url)) {
                    _state.update { it.copy(blockedTrackersCount = it.blockedTrackersCount + 1) }
                    return WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))
                }
                if (shouldBlockRequestByExtensions(url)) {
                    _state.update { it.copy(blockedTrackersCount = it.blockedTrackersCount + 1) }
                    return WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))
                }
                onRequestObserved?.invoke(url)
                return super.shouldInterceptRequest(view, request)
            }

            override fun onReceivedHttpAuthRequest(
                view: WebView,
                handler: HttpAuthHandler,
                host: String,
                realm: String
            ) {
                val callback = onHttpAuthRequest
                if (callback == null) {
                    super.onReceivedHttpAuthRequest(view, handler, host, realm)
                    return
                }
                callback(host, realm, 443) { user, pass ->
                    view.post {
                        if (!user.isNullOrEmpty() || !pass.isNullOrEmpty()) {
                            handler.proceed(user.orEmpty(), pass.orEmpty())
                        } else {
                            handler.cancel()
                        }
                    }
                }
            }

            override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
                pageStartTimeMillis = System.currentTimeMillis()
                val https = UrlUtils.isHttps(url)
                _state.update {
                    it.copy(
                        currentUrl = url,
                        isLoading = true,
                        progress = 10,
                        isSecureHttps = https,
                        securitySummary = if (https) "Encrypted HTTPS connection" else "Unencrypted HTTP connection",
                        tlsErrorMessage = null,
                        safeBrowsingWarningUrl = null,
                        canGoBack = view.canGoBack(),
                        canGoForward = view.canGoForward()
                    )
                }
            }

            override fun onPageFinished(view: WebView, url: String) {
                val elapsed = if (pageStartTimeMillis > 0L) {
                    (System.currentTimeMillis() - pageStartTimeMillis).coerceAtLeast(1L)
                } else 0L
                if (elapsed > 0L) onPageLoadTimingRecorded(elapsed)

                val pageTitle = view.title?.takeIf { it.isNotBlank() } ?: UrlUtils.extractHost(url)
                val https = UrlUtils.isHttps(url)
                _state.update {
                    it.copy(
                        currentUrl = url,
                        title = pageTitle,
                        isLoading = false,
                        progress = 100,
                        isSecureHttps = https,
                        securitySummary = if (https) "Verified TLS / HTTPS connection" else "Not secure (HTTP)",
                        canGoBack = view.canGoBack(),
                        canGoForward = view.canGoForward(),
                        httpUpgradeFallbackUrl = null
                    )
                }
                if (!isPrivateMode && url.startsWith("http")) {
                    onPageVisited(url, pageTitle)
                }
                // Inject enabled extension content scripts matching this URL
                onRequestScriptsForUrl(url).forEach { (extId, script) ->
                    injectContentScript(extId, script)
                }
                if (nightPageMode) {
                    applyNightPageCss(view, true)
                }
                // Attach non-invasive form submission observer for optional password save prompt
                attachFormSubmitObserver(view)
                val thumbCb = onThumbnailCaptured
                if (thumbCb != null && url.startsWith("http")) {
                    view.postDelayed({
                        captureThumbnail()?.let(thumbCb)
                    }, 350L)
                }
            }

            override fun onReceivedSslError(
                view: WebView,
                handler: SslErrorHandler,
                error: SslError
            ) {
                // CRITICAL SECURITY RULE: NEVER call handler.proceed() on TLS errors.
                handler.cancel()
                _state.update {
                    it.copy(
                        isLoading = false,
                        isSecureHttps = false,
                        tlsErrorMessage = "TLS certificate validation failed (code ${error.primaryError}). Connection blocked to protect your security."
                    )
                }
            }

            override fun onRenderProcessGone(
                view: WebView,
                detail: RenderProcessGoneDetail
            ): Boolean {
                onRendererCrashRecorded()
                _state.update {
                    it.copy(
                        isLoading = false,
                        rendererCrashed = true
                    )
                }
                return true
            }
        }

        view.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView, newProgress: Int) {
                _state.update { it.copy(progress = newProgress) }
            }

            override fun onReceivedTitle(view: WebView, title: String?) {
                if (!title.isNullOrBlank()) {
                    _state.update { it.copy(title = title) }
                }
            }

            override fun onCreateWindow(
                view: WebView,
                isDialog: Boolean,
                isUserGesture: Boolean,
                resultMsg: Message?
            ): Boolean {
                if (popupBlockingEnabled && !isUserGesture) {
                    _state.update { it.copy(blockedPopupsCount = it.blockedPopupsCount + 1) }
                    return false
                }
                val href = view.hitTestResult.extra
                if (!href.isNullOrBlank() && !UrlUtils.isBlockedScheme(href)) {
                    onOpenNewTabUrl(href, isPrivateMode)
                    return true
                }
                return false
            }

            override fun onPermissionRequest(request: PermissionRequest) {
                val origin = request.origin?.toString() ?: "Unknown site"
                val wantsCamera = PermissionRequest.RESOURCE_VIDEO_CAPTURE in request.resources
                val wantsMic = PermissionRequest.RESOURCE_AUDIO_CAPTURE in request.resources
                if (!wantsCamera && !wantsMic) {
                    request.deny()
                    return
                }
                val label = when {
                    wantsCamera && wantsMic -> "CAMERA_MIC"
                    wantsCamera -> "CAMERA"
                    else -> "MICROPHONE"
                }
                onSitePermissionRequest(
                    SitePermissionPrompt(
                        origin = origin,
                        permissionType = label,
                        onDecision = { granted ->
                            if (granted) request.grant(request.resources) else request.deny()
                        }
                    )
                )
            }

            override fun onGeolocationPermissionsShowPrompt(
                origin: String,
                callback: GeolocationPermissions.Callback
            ) {
                onSitePermissionRequest(
                    SitePermissionPrompt(
                        origin = origin,
                        permissionType = "LOCATION",
                        onDecision = { granted ->
                            callback.invoke(origin, granted, false)
                        }
                    )
                )
            }

            override fun onShowCustomView(view: View?, callback: CustomViewCallback?) {
                customFullscreenCallback = callback
                _state.update { it.copy(fullscreenView = view) }
            }

            override fun onHideCustomView() {
                customFullscreenCallback = null
                _state.update { it.copy(fullscreenView = null) }
            }
        }
    }

    private fun attachFormSubmitObserver(view: WebView) {
        val observerScript = """
            (function() {
              if (window.__nbrowserCredHook) return;
              window.__nbrowserCredHook = true;
              document.addEventListener('submit', function(e) {
                try {
                  var form = e.target;
                  if (!form) return;
                  var pwd = form.querySelector('input[type="password"]');
                  if (!pwd || !pwd.value) return;
                  var user = form.querySelector('input[type="email"], input[type="text"], input[name*="user"], input[name*="login"]');
                  var username = user ? (user.value || '') : '';
                  if (window.NBrowserCredentialBridge) {
                    window.NBrowserCredentialBridge.onFormSubmitted(window.location.origin, username, pwd.value);
                  }
                } catch (_) {}
              }, true);
            })();
        """.trimIndent()
        view.evaluateJavascript(observerScript, null)
    }

    inner class CredentialBridge {
        @JavascriptInterface
        fun onFormSubmitted(origin: String, username: String, password: String) {
            if (isPrivateMode) return
            if (origin.startsWith("https://") && password.isNotBlank()) {
                webView.post {
                    onCredentialCapturePrompt(origin, username, password)
                }
            }
        }
    }

    override fun loadUrl(url: String) {
        if (UrlUtils.isBlockedScheme(url)) return
        val verdict = SafeBrowsingPolicy.evaluateUrl(url, safeBrowsingEnabled)
        if (!verdict.isSafe) {
            _state.update {
                it.copy(
                    isLoading = false,
                    safeBrowsingWarningUrl = url,
                    safeBrowsingReason = verdict.reason
                )
            }
            return
        }
        val target = if (httpsFirstEnabled && UrlUtils.isHttp(url) && allowHttpOnceUrl != url) {
            UrlUtils.upgradeToHttps(url)
        } else {
            url
        }
        _state.update { it.copy(rendererCrashed = false, tlsErrorMessage = null, safeBrowsingWarningUrl = null) }
        webView.loadUrl(target)
    }

    override fun reload() {
        webView.reload()
    }

    override fun stopLoading() {
        webView.stopLoading()
        _state.update { it.copy(isLoading = false) }
    }

    override fun goBack(): Boolean {
        if (webView.canGoBack()) {
            webView.goBack()
            return true
        }
        return false
    }

    override fun goForward(): Boolean {
        if (webView.canGoForward()) {
            webView.goForward()
            return true
        }
        return false
    }

    override fun setDesktopMode(enabled: Boolean) {
        desktopMode = enabled
        webView.settings.userAgentString = if (enabled) desktopUserAgent else defaultUserAgent
        webView.settings.useWideViewPort = true
        webView.settings.loadWithOverviewMode = true
        if (webView.url != null && webView.url != UrlUtils.ABOUT_HOME) {
            webView.reload()
        }
    }

    override fun setTextZoom(percent: Int) {
        webView.settings.textZoom = percent.coerceIn(50, 250)
    }

    override fun setJavaScriptEnabled(enabled: Boolean) {
        webView.settings.javaScriptEnabled = enabled
    }

    override fun setThirdPartyCookiesEnabled(enabled: Boolean) {
        CookieManager.getInstance().setAcceptThirdPartyCookies(webView, enabled && !isPrivateMode)
    }

    override fun setTrackingProtectionEnabled(enabled: Boolean) {
        trackingProtection = enabled
    }

    override fun setSafeBrowsingEnabled(enabled: Boolean) {
        safeBrowsingEnabled = enabled
        if (WebViewFeature.isFeatureSupported(WebViewFeature.SAFE_BROWSING_ENABLE)) {
            WebSettingsCompat.setSafeBrowsingEnabled(webView.settings, enabled)
        }
    }

    override fun setPopupBlockingEnabled(enabled: Boolean) {
        popupBlockingEnabled = enabled
    }

    override fun setHttpsFirstEnabled(enabled: Boolean) {
        httpsFirstEnabled = enabled
    }

    override fun proceedWithHttpFallback(httpUrl: String) {
        allowHttpOnceUrl = httpUrl
        _state.update { it.copy(httpUpgradeFallbackUrl = null) }
        webView.loadUrl(httpUrl)
    }

    override fun dismissSecurityInterstitial() {
        _state.update {
            it.copy(
                tlsErrorMessage = null,
                safeBrowsingWarningUrl = null,
                safeBrowsingReason = null,
                httpUpgradeFallbackUrl = null
            )
        }
    }

    override fun findInPage(query: String) {
        if (query.isBlank()) {
            clearFindMatches()
        } else {
            webView.findAllAsync(query)
        }
    }

    override fun findNext(forward: Boolean) {
        webView.findNext(forward)
    }

    override fun clearFindMatches() {
        webView.clearMatches()
        _state.update { it.copy(findActiveMatchIndex = 0, findTotalMatches = 0) }
    }

    override suspend fun extractPageText(): String = suspendCancellableCoroutine { cont ->
        val js = "(function(){ return (document.body && document.body.innerText) ? document.body.innerText.slice(0, 12000) : ''; })();"
        webView.evaluateJavascript(js) { raw ->
            val cleaned = raw?.trim()?.removeSurrounding("\"")
                ?.replace("\\n", "\n")
                ?.replace("\\\"", "\"")
                .orEmpty()
            if (cont.isActive) cont.resume(cleaned)
        }
    }

    override suspend fun extractReaderArticle(): ReaderArticle? = suspendCancellableCoroutine { cont ->
        val js = """
            (function() {
              try {
                var title = document.title || '';
                var nodes = Array.from(document.querySelectorAll('article p, main p, p'));
                var paras = nodes.map(function(p){ return (p.innerText || '').trim(); })
                  .filter(function(t){ return t.length > 40; })
                  .slice(0, 60);
                if (paras.length === 0 && document.body) {
                  var fallback = (document.body.innerText || '').split(/\n+/).filter(function(s){ return s.trim().length > 30; }).slice(0, 40);
                  paras = fallback;
                }
                return JSON.stringify({ title: title, byline: window.location.hostname, paragraphs: paras });
              } catch (e) {
                return '';
              }
            })();
        """.trimIndent()
        webView.evaluateJavascript(js) { raw ->
            if (!cont.isActive) return@evaluateJavascript
            val parsed = runCatching {
                if (raw.isNullOrBlank() || raw == "null") return@runCatching null
                val unescaped = org.json.JSONTokener(raw).nextValue() as? String ?: return@runCatching null
                if (unescaped.isBlank()) return@runCatching null
                val json = JSONObject(unescaped)
                val title = json.optString("title", "Article")
                val byline = json.optString("byline", "")
                val arr = json.optJSONArray("paragraphs")
                val paragraphs = buildList {
                    if (arr != null) {
                        for (i in 0 until arr.length()) {
                            val item = arr.optString(i)
                            if (item.isNotBlank()) add(item)
                        }
                    }
                }
                if (paragraphs.isEmpty()) null else {
                    val wc = paragraphs.sumOf { it.split(Regex("\\s+")).size }
                    ReaderArticle(title = title, byline = byline, contentParagraphs = paragraphs, wordCount = wc)
                }
            }.getOrNull()
            cont.resume(parsed)
        }
    }

    override fun injectContentScript(extensionId: String, script: String) {
        val wrapped = """
            (function() {
              try {
                $script
              } catch (err) {
                console.warn('N Browser extension [$extensionId] error:', err);
              }
            })();
        """.trimIndent()
        webView.evaluateJavascript(wrapped, null)
    }

    override fun evaluateJavaScript(script: String, onResult: (String?) -> Unit) {
        webView.evaluateJavascript(script) { result -> onResult(result) }
    }

    override fun captureScreenshot(): Bitmap? {
        if (webView.width <= 0 || webView.height <= 0) return null
        return runCatching {
            val bitmap = Bitmap.createBitmap(webView.width, webView.height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            webView.draw(canvas)
            bitmap
        }.getOrNull()
    }

    override fun captureThumbnail(maxWidth: Int, maxHeight: Int): Bitmap? {
        if (webView.width <= 0 || webView.height <= 0 || maxWidth <= 0 || maxHeight <= 0) return null
        return runCatching {
            val scale = minOf(
                maxWidth.toFloat() / webView.width.toFloat(),
                maxHeight.toFloat() / webView.height.toFloat(),
                1f
            )
            val targetW = (webView.width * scale).toInt().coerceAtLeast(1)
            val targetH = (webView.height * scale).toInt().coerceAtLeast(1)
            val bitmap = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.RGB_565)
            val canvas = Canvas(bitmap)
            canvas.scale(scale, scale)
            webView.draw(canvas)
            bitmap
        }.getOrNull()
    }

    override fun setNightPageMode(enabled: Boolean) {
        nightPageMode = enabled
        applyNightPageCss(webView, enabled)
    }

    private fun applyNightPageCss(view: WebView, enabled: Boolean) {
        val js = if (enabled) {
            """
            (function() {
              try {
                var id = 'nbrowser-night-css';
                if (!document.getElementById(id)) {
                  var s = document.createElement('style');
                  s.id = id;
                  s.textContent = 'html { filter: invert(0.92) hue-rotate(180deg) !important; background: #0f131a !important; } img, video, picture, canvas, svg, [style*="background-image"] { filter: invert(1) hue-rotate(180deg) !important; }';
                  (document.head || document.documentElement).appendChild(s);
                }
              } catch (_) {}
            })();
            """.trimIndent()
        } else {
            """
            (function() {
              try {
                var el = document.getElementById('nbrowser-night-css');
                if (el && el.parentNode) el.parentNode.removeChild(el);
              } catch (_) {}
            })();
            """.trimIndent()
        }
        view.evaluateJavascript(js, null)
    }

    override fun saveWebArchive(targetFile: File, onComplete: (Boolean) -> Unit) {
        runCatching {
            targetFile.parentFile?.mkdirs()
            webView.saveWebArchive(targetFile.absolutePath, false) { path ->
                onComplete(!path.isNullOrBlank())
            }
        }.onFailure { onComplete(false) }
    }

    override fun printCurrentPage(jobName: String) {
        val activity = context.findActivity() ?: return
        val printManager = activity.getSystemService(Context.PRINT_SERVICE) as? PrintManager ?: return
        val adapter = webView.createPrintDocumentAdapter(jobName)
        printManager.print(jobName, adapter, PrintAttributes.Builder().build())
    }

    override fun clearCookiesAndSiteData() {
        CookieManager.getInstance().removeAllCookies(null)
        CookieManager.getInstance().flush()
        WebStorage.getInstance().deleteAllData()
    }

    override fun clearCache() {
        webView.clearCache(true)
        webView.clearFormData()
    }

    override fun exitFullscreen() {
        customFullscreenCallback?.onCustomViewHidden()
        customFullscreenCallback = null
        _state.update { it.copy(fullscreenView = null) }
    }

    override fun onPause() {
        webView.onPause()
    }

    override fun onResume() {
        webView.onResume()
    }

    override fun destroy() {
        if (isPrivateMode) {
            webView.clearCache(true)
            webView.clearHistory()
            webView.clearFormData()
        }
        webView.stopLoading()
        webView.destroy()
    }

    private tailrec fun Context?.findActivity(): Activity? = when (this) {
        is Activity -> this
        is ContextWrapper -> baseContext.findActivity()
        else -> null
    }
}
