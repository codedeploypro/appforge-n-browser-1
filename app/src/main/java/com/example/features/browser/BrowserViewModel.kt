package com.example.features.browser

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.os.Environment
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.browser.engine.BrowserEngine
import com.example.core.browser.engine.EngineUiState
import com.example.core.browser.engine.PendingDownloadEvent
import com.example.core.browser.engine.ReaderArticle
import com.example.core.browser.engine.SitePermissionPrompt
import com.example.core.browser.engine.WebContextAction
import com.example.core.browser.engine.WebViewPrototypeAdapter
import com.example.core.common.NBrowserAppContainer
import com.example.core.common.UrlUtils
import com.example.core.database.Bookmark
import com.example.core.database.BrowserHistory
import com.example.core.database.BrowserSettings
import com.example.core.database.BrowserTab
import com.example.core.database.DownloadItem
import com.example.core.database.InstalledExtension
import com.example.core.database.SearchEngine
import com.example.core.extensions.ActiveExtensionProxy
import com.example.core.extensions.CrxUrlUtils
import com.example.core.extensions.ExtensionCompatibilityReport
import com.example.core.extensions.ExtensionManifest
import com.example.core.extensions.UnpackedCrxPackage
import com.example.data.repository.QuickShortcut
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import java.io.FileOutputStream

data class CredentialSavePrompt(
    val originUrl: String,
    val username: String,
    val password: String
)

data class BrowserScreenUiState(
    val activeTabId: String = "",
    val activeTab: BrowserTab? = null,
    val engineState: EngineUiState = EngineUiState(),
    val omniboxInput: String = "",
    val searchSuggestions: List<String> = emptyList(),
    val isCurrentUrlBookmarked: Boolean = false,
    val isReaderModeOpen: Boolean = false,
    val readerArticle: ReaderArticle? = null,
    val isFindInPageVisible: Boolean = false,
    val findQuery: String = "",
    val contextAction: WebContextAction? = null,
    val pendingSitePermission: SitePermissionPrompt? = null,
    val pendingCredentialSave: CredentialSavePrompt? = null,
    val pendingDownloadConfirm: PendingDownloadEvent? = null,
    val statusMessage: String? = null,
    val lastExtractedPageText: String = "",
    val lastCapturedScreenshotPath: String? = null,
    val detectedChromeWebStoreId: String? = null,
    val isInstallingCwsExtension: Boolean = false,
    val pendingCwsPackage: UnpackedCrxPackage? = null,
    val pendingCwsManifest: ExtensionManifest? = null,
    val pendingCwsReport: ExtensionCompatibilityReport? = null,
    val isNightPageMode: Boolean = false
)

class BrowserViewModel(
    private val appContext: Context,
    private val container: NBrowserAppContainer
) : ViewModel() {

    private val engines = mutableMapOf<String, WebViewPrototypeAdapter>()
    private var activeEngineObserverJob: Job? = null
    private var suggestionJob: Job? = null

    val settings: StateFlow<BrowserSettings> = container.settingsRepository.settings
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), BrowserSettings())

    val openTabs: StateFlow<List<BrowserTab>> = container.tabRepository.openTabs
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val recentlyClosedTabs: StateFlow<List<BrowserTab>> = container.tabRepository.recentlyClosedTabs
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val searchEngines: StateFlow<List<SearchEngine>> = container.searchEngineRepository.engines
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val bookmarks: StateFlow<List<Bookmark>> = container.bookmarkRepository.bookmarks
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val topSites: StateFlow<List<BrowserHistory>> = container.historyRepository.topSites
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val history: StateFlow<List<BrowserHistory>> = container.historyRepository.history
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val downloads: StateFlow<List<DownloadItem>> = container.downloadManager.downloads
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val installedExtensions: StateFlow<List<InstalledExtension>> =
        container.extensionRuntime.installedExtensions
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val activeExtensionProxy: StateFlow<ActiveExtensionProxy?> =
        container.extensionProxyManager.activeProxy

    val quickShortcuts: StateFlow<List<QuickShortcut>> =
        container.quickShortcutsStore.shortcuts

    private val _tabThumbnails = MutableStateFlow<Map<String, Bitmap>>(emptyMap())
    val tabThumbnails: StateFlow<Map<String, Bitmap>> = _tabThumbnails.asStateFlow()

    private val _uiState = MutableStateFlow(BrowserScreenUiState())
    val uiState: StateFlow<BrowserScreenUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            container.extensionRuntime.refreshCache(
                currentTabSupplier = {
                    val es = _uiState.value.engineState
                    es.currentUrl to es.title
                },
                onOpenTabUrl = { url -> openUrlInNewTab(url, isPrivate = false) }
            )
            val initial = container.tabRepository.ensureInitialTab()
            selectTab(initial.id)
        }
        viewModelScope.launch {
            container.extensionRuntime.installedExtensions.collectLatest {
                container.extensionRuntime.refreshCache()
            }
        }
        viewModelScope.launch {
            combine(settings, openTabs, bookmarks) { s, tabs, bms ->
                Triple(s, tabs, bms)
            }.collectLatest { (currentSettings, tabs, bms) ->
                engines.values.forEach { adapter -> applySettingsToEngine(adapter, currentSettings) }
                val activeId = _uiState.value.activeTabId
                val activeTab = tabs.firstOrNull { it.id == activeId } ?: tabs.firstOrNull()
                if (activeTab != null && activeTab.id != activeId) {
                    selectTab(activeTab.id)
                }
                val currentUrl = _uiState.value.engineState.currentUrl
                val bookmarked = bms.any { it.url == currentUrl }
                _uiState.update {
                    it.copy(
                        activeTab = activeTab ?: it.activeTab,
                        isCurrentUrlBookmarked = bookmarked
                    )
                }
            }
        }
    }

    fun getOrCreateEngineForTab(tab: BrowserTab): WebViewPrototypeAdapter {
        val existing = engines[tab.id]
        if (existing != null) return existing
        val adapter = WebViewPrototypeAdapter(
            context = appContext,
            isPrivateMode = tab.isPrivate,
            onPageVisited = { url, title ->
                viewModelScope.launch {
                    container.tabRepository.updateTabMetadata(tab.id, title, url)
                    container.historyRepository.recordVisit(url, title, tab.isPrivate)
                }
            },
            onDownloadRequested = { event ->
                val isCrxDownload = event.mimeType.equals("application/x-chrome-extension", ignoreCase = true) ||
                    event.url.substringBefore('?').endsWith(".crx", ignoreCase = true) ||
                    event.url.contains("clients2.google.com/service/update2/crx", ignoreCase = true)
                if (isCrxDownload) {
                    prepareDirectCrxUrlInstall(event.url)
                } else {
                    viewModelScope.launch {
                        val s = settings.value
                        if (s.askBeforeDownload) {
                            _uiState.update { it.copy(pendingDownloadConfirm = event) }
                        } else {
                            container.downloadManager.enqueueFromWebEvent(event)
                            showStatus("Downloading file...")
                        }
                    }
                }
            },
            onContextAction = { action ->
                _uiState.update { it.copy(contextAction = action) }
            },
            onSitePermissionRequest = { prompt ->
                handleSitePermissionPrompt(prompt)
            },
            onCredentialCapturePrompt = { origin, username, password ->
                _uiState.update {
                    it.copy(pendingCredentialSave = CredentialSavePrompt(origin, username, password))
                }
            },
            onRequestScriptsForUrl = { url ->
                container.extensionRuntime.getMatchingContentScripts(url)
            },
            shouldBlockRequestByExtensions = { url ->
                container.extensionRuntime.shouldBlockUrlByDeclarativeNetRequest(url)
            },
            onOpenNewTabUrl = { url, private ->
                openUrlInNewTab(url, private)
            },
            onRendererCrashRecorded = {
                container.performanceMonitor.recordRendererCrash()
                showStatus("Renderer recovered from crash")
            },
            onPageLoadTimingRecorded = { durationMs ->
                container.performanceMonitor.recordPageLoad(durationMs)
            },
            onHttpAuthRequest = { host, realm, port, onResult ->
                container.extensionBackgroundHost.requestAuthCredentials(
                    host = host,
                    realm = realm,
                    port = port,
                    isProxy = true
                ) { creds ->
                    onResult(creds?.username, creds?.password)
                }
            },
            onRequestObserved = { url ->
                container.extensionBackgroundHost.notifyBeforeRequest(url)
            },
            onThumbnailCaptured = { bitmap ->
                _tabThumbnails.update { current ->
                    (current + (tab.id to bitmap)).let { map ->
                        if (map.size > 12) map.entries.drop(map.size - 12).associate { it.key to it.value } else map
                    }
                }
            }
        )
        applySettingsToEngine(adapter, settings.value)
        adapter.setDesktopMode(tab.isDesktopMode || settings.value.desktopModeDefault)
        adapter.setNightPageMode(_uiState.value.isNightPageMode)
        if (tab.url != UrlUtils.ABOUT_HOME) {
            adapter.loadUrl(tab.url)
        }
        engines[tab.id] = adapter
        return adapter
    }

    private fun applySettingsToEngine(engine: BrowserEngine, s: BrowserSettings) {
        engine.setJavaScriptEnabled(s.javascriptEnabled)
        engine.setThirdPartyCookiesEnabled(s.thirdPartyCookiesEnabled)
        engine.setTrackingProtectionEnabled(s.trackingProtection)
        engine.setSafeBrowsingEnabled(s.safeBrowsingEnabled)
        engine.setPopupBlockingEnabled(s.blockPopups)
        engine.setHttpsFirstEnabled(s.httpsFirst)
        engine.setTextZoom(s.textZoomPercent)
    }

    private fun handleSitePermissionPrompt(prompt: SitePermissionPrompt) {
        val s = settings.value
        val policy = when (prompt.permissionType) {
            "CAMERA" -> s.cameraSitePermission
            "MICROPHONE" -> s.microphoneSitePermission
            "LOCATION" -> s.locationSitePermission
            else -> "ASK"
        }
        when (policy) {
            "ALLOW" -> prompt.onDecision(true)
            "BLOCK" -> prompt.onDecision(false)
            else -> _uiState.update { it.copy(pendingSitePermission = prompt) }
        }
    }

    fun resolveSitePermission(allow: Boolean) {
        val prompt = _uiState.value.pendingSitePermission ?: return
        prompt.onDecision(allow)
        _uiState.update { it.copy(pendingSitePermission = null) }
    }

    fun captureActiveTabThumbnail() {
        val currentId = _uiState.value.activeTabId
        if (currentId.isBlank()) return
        val adapter = engines[currentId] ?: return
        val url = adapter.state.value.currentUrl
        if (!url.startsWith("http")) return
        adapter.captureThumbnail()?.let { bmp ->
            _tabThumbnails.update { it + (currentId to bmp) }
        }
    }

    fun selectTab(tabId: String) {
        captureActiveTabThumbnail()
        viewModelScope.launch {
            val tabs = container.tabRepository.openTabs.first()
            val target = tabs.firstOrNull { it.id == tabId } ?: return@launch
            val adapter = getOrCreateEngineForTab(target)
            activeEngineObserverJob?.cancel()
            activeEngineObserverJob = viewModelScope.launch {
                adapter.state.collectLatest { engineState ->
                    val bookmarked = bookmarks.value.any { it.url == engineState.currentUrl }
                    val cwsId = CrxUrlUtils.extractChromeWebStoreId(engineState.currentUrl)
                    _uiState.update {
                        it.copy(
                            activeTabId = target.id,
                            activeTab = target,
                            engineState = engineState,
                            isCurrentUrlBookmarked = bookmarked,
                            detectedChromeWebStoreId = cwsId,
                            omniboxInput = if (engineState.currentUrl == UrlUtils.ABOUT_HOME) "" else engineState.currentUrl
                        )
                    }
                }
            }
            _uiState.update {
                it.copy(
                    activeTabId = target.id,
                    activeTab = target,
                    isReaderModeOpen = false,
                    isFindInPageVisible = false
                )
            }
        }
    }

    fun navigateToInput(rawInput: String) {
        val selectedEngine = searchEngines.value.firstOrNull { it.isSelected }
            ?: searchEngines.value.firstOrNull()
        val template = selectedEngine?.queryUrlTemplate ?: "https://duckduckgo.com/?q={query}"
        val targetUrl = UrlUtils.resolveInputToUrl(
            input = rawInput,
            searchTemplateUrl = template,
            httpsFirst = settings.value.httpsFirst
        )
        val tab = _uiState.value.activeTab ?: return
        val adapter = getOrCreateEngineForTab(tab)
        _uiState.update { it.copy(searchSuggestions = emptyList(), isReaderModeOpen = false) }
        if (targetUrl == UrlUtils.ABOUT_HOME) {
            viewModelScope.launch {
                container.tabRepository.updateTabMetadata(tab.id, "Home", UrlUtils.ABOUT_HOME)
            }
            adapter.loadUrl(UrlUtils.ABOUT_BLANK)
        } else {
            viewModelScope.launch {
                container.tabRepository.updateTabMetadata(tab.id, UrlUtils.extractHost(targetUrl), targetUrl)
            }
            adapter.loadUrl(targetUrl)
        }
    }

    fun updateOmniboxInput(query: String) {
        _uiState.update { it.copy(omniboxInput = query) }
        suggestionJob?.cancel()
        if (query.isBlank() || UrlUtils.isWebUrl(query)) {
            _uiState.update { it.copy(searchSuggestions = emptyList()) }
            return
        }
        suggestionJob = viewModelScope.launch {
            delay(220L)
            val template = searchEngines.value.firstOrNull { it.isSelected }?.suggestionUrlTemplate
            val list = container.suggestionService.fetchSuggestions(query, template)
            _uiState.update { it.copy(searchSuggestions = list) }
        }
    }

    fun openUrlInNewTab(url: String, isPrivate: Boolean = false) {
        viewModelScope.launch {
            val tab = container.tabRepository.createTab(
                url = url,
                title = UrlUtils.extractHost(url),
                isPrivate = isPrivate,
                isDesktopMode = settings.value.desktopModeDefault
            )
            selectTab(tab.id)
        }
    }

    fun createEmptyTab(isPrivate: Boolean = false) {
        viewModelScope.launch {
            val tab = container.tabRepository.createTab(
                url = UrlUtils.ABOUT_HOME,
                title = if (isPrivate) "Private tab" else "Home",
                isPrivate = isPrivate
            )
            selectTab(tab.id)
        }
    }

    fun closeTab(tab: BrowserTab) {
        viewModelScope.launch {
            engines.remove(tab.id)?.destroy()
            _tabThumbnails.update { it - tab.id }
            container.tabRepository.closeTab(tab)
            val remaining = container.tabRepository.ensureInitialTab()
            if (_uiState.value.activeTabId == tab.id) {
                selectTab(remaining.id)
            }
        }
    }

    fun restoreClosedTab(tabId: String) {
        viewModelScope.launch {
            container.tabRepository.restoreClosedTab(tabId)
            selectTab(tabId)
        }
    }

    fun closeAllRegularTabs() {
        viewModelScope.launch {
            val closedIds = openTabs.value.filter { !it.isPrivate }.map { it.id }.toSet()
            closedIds.forEach { id ->
                engines.remove(id)?.destroy()
            }
            _tabThumbnails.update { it - closedIds }
            container.tabRepository.closeAllRegularTabs()
            val fallback = container.tabRepository.ensureInitialTab()
            selectTab(fallback.id)
        }
    }

    fun activeEngine(): WebViewPrototypeAdapter? {
        val tab = _uiState.value.activeTab ?: return null
        return getOrCreateEngineForTab(tab)
    }

    fun goBack(): Boolean = activeEngine()?.goBack() ?: false
    fun goForward() { activeEngine()?.goForward() }
    fun reload() { activeEngine()?.reload() }
    fun stopLoading() { activeEngine()?.stopLoading() }

    fun toggleDesktopMode() {
        val tab = _uiState.value.activeTab ?: return
        val next = !tab.isDesktopMode
        viewModelScope.launch {
            container.tabRepository.setDesktopMode(tab.id, next)
            activeEngine()?.setDesktopMode(next)
            showStatus(if (next) "Desktop site enabled" else "Mobile site enabled")
        }
    }

    fun toggleNightPageMode() {
        val next = !_uiState.value.isNightPageMode
        _uiState.update { it.copy(isNightPageMode = next) }
        engines.values.forEach { it.setNightPageMode(next) }
        showStatus(if (next) "Night Web dark pages enabled" else "Night Web disabled")
    }

    fun adjustTextZoom(deltaPercent: Int) {
        viewModelScope.launch {
            val current = settings.value.textZoomPercent
            val next = (current + deltaPercent).coerceIn(75, 200)
            if (next != current) {
                container.settingsRepository.updateSettings { it.copy(textZoomPercent = next) }
            }
        }
    }

    fun resetTextZoom() {
        viewModelScope.launch {
            container.settingsRepository.updateSettings { it.copy(textZoomPercent = 100) }
            showStatus("Page text zoom reset to 100%")
        }
    }

    fun selectSearchEngine(engineId: String) {
        viewModelScope.launch {
            container.searchEngineRepository.selectEngine(engineId)
        }
    }

    fun addQuickShortcut(title: String, url: String) {
        container.quickShortcutsStore.addShortcut(title, url)
            .onSuccess { showStatus("Added shortcut: ${it.title}") }
            .onFailure { showStatus(it.localizedMessage ?: "Invalid shortcut URL") }
    }

    fun removeQuickShortcut(url: String) {
        container.quickShortcutsStore.removeShortcut(url)
        showStatus("Shortcut removed")
    }

    fun toggleCurrentBookmark() {
        val engineState = _uiState.value.engineState
        if (!engineState.currentUrl.startsWith("http")) return
        viewModelScope.launch {
            val added = container.bookmarkRepository.toggleBookmark(
                url = engineState.currentUrl,
                title = engineState.title
            )
            showStatus(if (added) "Bookmark saved" else "Bookmark removed")
        }
    }

    fun toggleReaderMode() {
        if (_uiState.value.isReaderModeOpen) {
            _uiState.update { it.copy(isReaderModeOpen = false) }
            return
        }
        viewModelScope.launch {
            val article = activeEngine()?.extractReaderArticle()
            if (article != null) {
                _uiState.update { it.copy(isReaderModeOpen = true, readerArticle = article) }
            } else {
                showStatus("Reader mode unavailable for this page")
            }
        }
    }

    fun toggleFindInPage(visible: Boolean) {
        if (!visible) activeEngine()?.clearFindMatches()
        _uiState.update { it.copy(isFindInPageVisible = visible, findQuery = if (visible) it.findQuery else "") }
    }

    fun updateFindQuery(query: String) {
        _uiState.update { it.copy(findQuery = query) }
        activeEngine()?.findInPage(query)
    }

    fun findNext(forward: Boolean) {
        activeEngine()?.findNext(forward)
    }

    fun capturePageScreenshot(): File? {
        val bitmap = activeEngine()?.captureScreenshot() ?: return null
        val dir = File(appContext.cacheDir, "screenshots").apply { mkdirs() }
        val file = File(dir, "nbrowser_shot_${System.currentTimeMillis()}.png")
        return runCatching {
            FileOutputStream(file).use { out ->
                bitmap.compress(Bitmap.CompressFormat.PNG, 95, out)
            }
            _uiState.update { it.copy(lastCapturedScreenshotPath = file.absolutePath) }
            showStatus("Screenshot saved: ${file.name}")
            file
        }.getOrNull()
    }

    fun saveCurrentPageArchive() {
        val title = _uiState.value.engineState.title
            .replace(Regex("[^a-zA-Z0-9_\\-]"), "_")
            .take(40)
            .ifBlank { "page" }
        val dir = File(appContext.filesDir, "saved_pages").apply { mkdirs() }
        val file = File(dir, "${title}_${System.currentTimeMillis()}.mht")
        activeEngine()?.saveWebArchive(file) { ok ->
            showStatus(if (ok) "Saved offline page: ${file.name}" else "Unable to save page archive")
        }
    }

    fun printCurrentPage() {
        val title = _uiState.value.engineState.title.ifBlank { "N Browser Page" }
        activeEngine()?.printCurrentPage(title)
    }

    suspend fun extractPageTextForAssistant(): String {
        val text = activeEngine()?.extractPageText().orEmpty()
        _uiState.update { it.copy(lastExtractedPageText = text) }
        return text
    }

    fun dismissContextAction() {
        _uiState.update { it.copy(contextAction = null) }
    }

    fun savePendingCredential(save: Boolean) {
        val pending = _uiState.value.pendingCredentialSave ?: return
        _uiState.update { it.copy(pendingCredentialSave = null) }
        if (save) {
            viewModelScope.launch {
                container.passwordRepository.saveCredential(
                    originUrl = pending.originUrl,
                    username = pending.username.ifBlank { "Account" },
                    plaintextPassword = pending.password
                )
                showStatus("Password encrypted & saved locally")
            }
        }
    }

    fun resolvePendingDownload(confirm: Boolean) {
        val pending = _uiState.value.pendingDownloadConfirm ?: return
        _uiState.update { it.copy(pendingDownloadConfirm = null) }
        if (confirm) {
            container.downloadManager.enqueueFromWebEvent(pending)
            showStatus("Download started")
        }
    }

    fun proceedWithHttpFallback(httpUrl: String) {
        activeEngine()?.proceedWithHttpFallback(httpUrl)
    }

    fun dismissSecurityInterstitial() {
        activeEngine()?.dismissSecurityInterstitial()
    }

    fun startDirectDownload(url: String) {
        container.downloadManager.enqueueUrl(url)
        showStatus("Download queued")
    }

    fun prepareChromeWebStoreInstall(rawUrlOrId: String) {
        if (_uiState.value.isInstallingCwsExtension) return
        viewModelScope.launch {
            _uiState.update { it.copy(isInstallingCwsExtension = true) }
            handleUnpackedResult(
                container.crxExtractor.downloadFromChromeWebStore(rawUrlOrId, container.extensionsRootDir)
            )
        }
    }

    fun prepareDirectCrxUrlInstall(crxUrl: String) {
        if (_uiState.value.isInstallingCwsExtension) return
        viewModelScope.launch {
            _uiState.update { it.copy(isInstallingCwsExtension = true) }
            handleUnpackedResult(
                container.crxExtractor.downloadFromCrxUrl(crxUrl, container.extensionsRootDir)
            )
        }
    }

    private fun handleUnpackedResult(result: Result<UnpackedCrxPackage>) {
        result
            .onSuccess { pkg ->
                container.extensionInstaller.prepareCrxInstallPreview(pkg)
                    .onSuccess { (manifest, report) ->
                        _uiState.update {
                            it.copy(
                                isInstallingCwsExtension = false,
                                pendingCwsPackage = pkg,
                                pendingCwsManifest = manifest,
                                pendingCwsReport = report
                            )
                        }
                    }
                    .onFailure { err ->
                        pkg.unpackedDir.deleteRecursively()
                        _uiState.update { it.copy(isInstallingCwsExtension = false) }
                        showStatus(err.localizedMessage ?: "Extension rejected by Manifest V3 validator")
                    }
            }
            .onFailure { err ->
                _uiState.update { it.copy(isInstallingCwsExtension = false) }
                showStatus(err.localizedMessage ?: "Failed to fetch Chrome Web Store CRX package")
            }
    }

    fun confirmChromeWebStoreInstall(grantedPermissions: Set<String>) {
        val pkg = _uiState.value.pendingCwsPackage ?: return
        _uiState.update {
            it.copy(
                pendingCwsPackage = null,
                pendingCwsManifest = null,
                pendingCwsReport = null
            )
        }
        viewModelScope.launch {
            container.extensionInstaller.installUnpackedPackage(pkg, grantedPermissions)
                .onSuccess { installed ->
                    container.extensionRuntime.refreshCache()
                    showStatus("Installed ${installed.name} (${pkg.packageFormat}) — reload page to activate")
                }
                .onFailure { err ->
                    showStatus(err.localizedMessage ?: "Extension installation failed")
                }
        }
    }

    fun dismissChromeWebStoreInstall() {
        _uiState.value.pendingCwsPackage?.unpackedDir?.deleteRecursively()
        _uiState.update {
            it.copy(
                pendingCwsPackage = null,
                pendingCwsManifest = null,
                pendingCwsReport = null
            )
        }
    }

    fun clearExtensionProxy() {
        container.extensionProxyManager.clearAllProxies()
        showStatus("Extension proxy disconnected")
    }

    fun clearCookies() {
        activeEngine()?.clearCookiesAndSiteData()
        showStatus("Cookies & site storage cleared")
    }

    fun clearCache() {
        activeEngine()?.clearCache()
        showStatus("Browser cache cleared")
    }

    fun showStatus(message: String) {
        _uiState.update { it.copy(statusMessage = message) }
    }

    fun consumeStatus() {
        _uiState.update { it.copy(statusMessage = null) }
    }

    override fun onCleared() {
        super.onCleared()
        engines.values.forEach { it.destroy() }
        engines.clear()
    }
}
