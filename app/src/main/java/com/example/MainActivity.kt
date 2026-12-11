package com.example

import android.app.SearchManager
import android.content.Intent
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.example.core.common.NBrowserAppContainer
import com.example.core.designsystem.AppThemeMode
import com.example.core.designsystem.NBrowserTheme
import com.example.data.firebase.configureAppCheck
import com.example.features.aiassistant.AiAssistantScreen
import com.example.features.aiassistant.AiAssistantViewModel
import com.example.features.bookmarks.BookmarksScreen
import com.example.features.browser.BrowserViewModel
import com.example.features.browser.MainBrowserScreen
import com.example.features.downloads.DownloadManagerScreen
import com.example.features.extensions.ExtensionCenterScreen
import com.example.features.history.HistoryScreen
import com.example.features.home.HomeScreen
import com.example.features.navigation.NBrowserRoute
import com.example.features.passwords.PasswordManagerScreen
import com.example.features.privacy.PrivacySecurityScreen
import com.example.features.scanner.QrScannerScreen
import com.example.features.settings.SettingsScreen
import com.example.features.tabs.TabManagerScreen
import kotlinx.coroutines.launch

class MainActivity : FragmentActivity() {

    private var pendingExternalQuery by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val appContainer = NBrowserAppContainer.get(applicationContext)
        appContainer.performanceMonitor.markAppInitStart()

        // Must run before setContent or any Firebase AI Logic / App Check calls
        configureAppCheck(this, intent)
        enableEdgeToEdge()

        pendingExternalQuery = extractLaunchTarget(intent)

        setContent {
            NBrowserRootApp(
                container = appContainer,
                externalLaunchTarget = pendingExternalQuery,
                onExternalLaunchConsumed = { pendingExternalQuery = null }
            )
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val extracted = extractLaunchTarget(intent)
        if (!extracted.isNullOrBlank()) {
            pendingExternalQuery = extracted
        }
    }

    private fun extractLaunchTarget(intent: Intent?): String? {
        if (intent == null) return null
        return when (intent.action) {
            Intent.ACTION_VIEW -> intent.dataString?.takeIf { it.isNotBlank() }
            Intent.ACTION_WEB_SEARCH -> intent.getStringExtra(SearchManager.QUERY)?.takeIf { it.isNotBlank() }
            else -> null
        }
    }
}

@Composable
fun NBrowserRootApp(
    container: NBrowserAppContainer,
    externalLaunchTarget: String? = null,
    onExternalLaunchConsumed: () -> Unit = {}
) {
    val context = LocalContext.current.applicationContext
    val navController = rememberNavController()
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    val browserViewModel: BrowserViewModel = viewModel(
        factory = viewModelFactory {
            initializer { BrowserViewModel(context, container) }
        }
    )
    val aiViewModel: AiAssistantViewModel = viewModel(
        factory = viewModelFactory {
            initializer { AiAssistantViewModel(container.aiAssistantRepository) }
        }
    )

    val settings by browserViewModel.settings.collectAsStateWithLifecycle()
    val openTabs by browserViewModel.openTabs.collectAsStateWithLifecycle()
    val recentlyClosedTabs by browserViewModel.recentlyClosedTabs.collectAsStateWithLifecycle()
    val searchEngines by browserViewModel.searchEngines.collectAsStateWithLifecycle()
    val bookmarks by browserViewModel.bookmarks.collectAsStateWithLifecycle()
    val bookmarkFolders by container.bookmarkRepository.folders.collectAsStateWithLifecycle(initialValue = emptyList())
    val topSites by browserViewModel.topSites.collectAsStateWithLifecycle()
    val history by browserViewModel.history.collectAsStateWithLifecycle()
    val downloads by browserViewModel.downloads.collectAsStateWithLifecycle()
    val installedExtensions by browserViewModel.installedExtensions.collectAsStateWithLifecycle()
    val activeExtensionProxy by browserViewModel.activeExtensionProxy.collectAsStateWithLifecycle()
    val allPermissions by container.database.extensionDao().observeAllPermissions()
        .collectAsStateWithLifecycle(initialValue = emptyList())
    val savedCredentials by container.passwordRepository.credentials
        .collectAsStateWithLifecycle(initialValue = emptyList())
    val uiState by browserViewModel.uiState.collectAsStateWithLifecycle()
    val quickShortcuts by browserViewModel.quickShortcuts.collectAsStateWithLifecycle()
    val tabThumbnails by browserViewModel.tabThumbnails.collectAsStateWithLifecycle()
    val aiUiState by aiViewModel.uiState.collectAsStateWithLifecycle()
    val perfSnapshot by container.performanceMonitor.snapshot.collectAsStateWithLifecycle()

    LaunchedEffect(Unit) {
        container.performanceMonitor.markFirstUiReady()
    }

    LaunchedEffect(uiState.statusMessage) {
        val msg = uiState.statusMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        browserViewModel.consumeStatus()
    }

    LaunchedEffect(externalLaunchTarget) {
        val target = externalLaunchTarget ?: return@LaunchedEffect
        browserViewModel.openUrlInNewTab(target)
        navController.navigate(NBrowserRoute.Browser) {
            launchSingleTop = true
        }
        onExternalLaunchConsumed()
    }

    fun showToast(message: String) {
        scope.launch { snackbarHostState.showSnackbar(message) }
    }

    fun navigateAndLoad(input: String) {
        browserViewModel.navigateToInput(input)
        navController.navigate(NBrowserRoute.Browser) {
            launchSingleTop = true
        }
    }

    NBrowserTheme(themeMode = AppThemeMode.fromRaw(settings.themeMode)) {
        Box(modifier = Modifier.fillMaxSize()) {
            NavHost(
                navController = navController,
                startDestination = NBrowserRoute.Home
            ) {
                composable<NBrowserRoute.Home> {
                    HomeScreen(
                        selectedEngine = searchEngines.firstOrNull { it.isSelected } ?: searchEngines.firstOrNull(),
                        availableEngines = searchEngines,
                        topSites = topSites,
                        recentHistory = history,
                        openTabCount = openTabs.size,
                        suggestions = uiState.searchSuggestions,
                        shortcuts = quickShortcuts,
                        activeExtensionCount = installedExtensions.count { it.enabled },
                        blockedTrackersCount = uiState.engineState.blockedTrackersCount,
                        activeExtensionProxy = activeExtensionProxy,
                        onQueryChanged = { browserViewModel.updateOmniboxInput(it) },
                        onNavigateUrl = { navigateAndLoad(it) },
                        onSelectSearchEngine = { browserViewModel.selectSearchEngine(it) },
                        onAddShortcut = { title, url -> browserViewModel.addQuickShortcut(title, url) },
                        onRemoveShortcut = { url -> browserViewModel.removeQuickShortcut(url) },
                        onOpenTabs = {
                            browserViewModel.captureActiveTabThumbnail()
                            navController.navigate(NBrowserRoute.Tabs)
                        },
                        onOpenBookmarks = { navController.navigate(NBrowserRoute.Bookmarks) },
                        onOpenHistory = { navController.navigate(NBrowserRoute.History) },
                        onOpenDownloads = { navController.navigate(NBrowserRoute.Downloads) },
                        onOpenExtensions = { navController.navigate(NBrowserRoute.Extensions) },
                        onOpenPrivacy = { navController.navigate(NBrowserRoute.Privacy) },
                        onOpenPasswords = { navController.navigate(NBrowserRoute.Passwords) },
                        onOpenSettings = { navController.navigate(NBrowserRoute.Settings) },
                        onOpenAiAssistant = { navController.navigate(NBrowserRoute.AiAssistant) },
                        onOpenQrScanner = { navController.navigate(NBrowserRoute.QrScanner) },
                        onNewPrivateTab = {
                            browserViewModel.createEmptyTab(isPrivate = true)
                            navController.navigate(NBrowserRoute.Browser) {
                                launchSingleTop = true
                            }
                        },
                        onShowMessage = { showToast(it) }
                    )
                }

                composable<NBrowserRoute.Browser> {
                    val activeTab = uiState.activeTab
                    val adapter = remember(activeTab?.id) {
                        activeTab?.let { browserViewModel.getOrCreateEngineForTab(it) }
                    }
                    MainBrowserScreen(
                        uiState = uiState,
                        openTabCount = openTabs.size,
                        activeAdapter = adapter,
                        onOmniboxChange = { browserViewModel.updateOmniboxInput(it) },
                        onNavigateInput = { browserViewModel.navigateToInput(it) },
                        onBack = { browserViewModel.goBack() },
                        onForward = { browserViewModel.goForward() },
                        onReload = { browserViewModel.reload() },
                        onStop = { browserViewModel.stopLoading() },
                        onGoHome = {
                            browserViewModel.captureActiveTabThumbnail()
                            navController.popBackStack(NBrowserRoute.Home, inclusive = false)
                        },
                        onOpenTabs = {
                            browserViewModel.captureActiveTabThumbnail()
                            navController.navigate(NBrowserRoute.Tabs)
                        },
                        onToggleDesktopMode = { browserViewModel.toggleDesktopMode() },
                        onToggleReaderMode = { browserViewModel.toggleReaderMode() },
                        onToggleBookmark = { browserViewModel.toggleCurrentBookmark() },
                        onToggleFindInPage = { browserViewModel.toggleFindInPage(it) },
                        onFindQueryChange = { browserViewModel.updateFindQuery(it) },
                        onFindNext = { browserViewModel.findNext(it) },
                        onCaptureScreenshot = { browserViewModel.capturePageScreenshot() },
                        onSaveOfflinePage = { browserViewModel.saveCurrentPageArchive() },
                        onPrintPage = { browserViewModel.printCurrentPage() },
                        onOpenAiAssistant = { navController.navigate(NBrowserRoute.AiAssistant) },
                        onOpenExtensions = { navController.navigate(NBrowserRoute.Extensions) },
                        onOpenDownloads = { navController.navigate(NBrowserRoute.Downloads) },
                        onOpenSettings = { navController.navigate(NBrowserRoute.Settings) },
                        onOpenNewTab = { url, private ->
                            browserViewModel.openUrlInNewTab(url, private)
                        },
                        onStartImageDownload = { url -> browserViewModel.startDirectDownload(url) },
                        onDismissContextAction = { browserViewModel.dismissContextAction() },
                        onResolveSitePermission = { browserViewModel.resolveSitePermission(it) },
                        onResolveCredentialSave = { browserViewModel.savePendingCredential(it) },
                        onResolvePendingDownload = { browserViewModel.resolvePendingDownload(it) },
                        onProceedHttpFallback = { browserViewModel.proceedWithHttpFallback(it) },
                        onDismissSecurityWarning = { browserViewModel.dismissSecurityInterstitial() },
                        onInstallCwsExtension = { browserViewModel.prepareChromeWebStoreInstall(it) },
                        onConfirmCwsInstall = { browserViewModel.confirmChromeWebStoreInstall(it) },
                        onDismissCwsInstall = { browserViewModel.dismissChromeWebStoreInstall() },
                        onShowMessage = { showToast(it) },
                        activeExtensionProxy = activeExtensionProxy,
                        onClearExtensionProxy = { browserViewModel.clearExtensionProxy() },
                        textZoomPercent = settings.textZoomPercent,
                        onToggleNightPageMode = { browserViewModel.toggleNightPageMode() },
                        onAdjustTextZoom = { delta -> browserViewModel.adjustTextZoom(delta) },
                        onResetTextZoom = { browserViewModel.resetTextZoom() },
                        onOpenBookmarks = { navController.navigate(NBrowserRoute.Bookmarks) },
                        onOpenHistory = { navController.navigate(NBrowserRoute.History) }
                    )
                }

                composable<NBrowserRoute.Tabs> {
                    TabManagerScreen(
                        openTabs = openTabs,
                        recentlyClosedTabs = recentlyClosedTabs,
                        activeTabId = uiState.activeTabId,
                        tabThumbnails = tabThumbnails,
                        onNavigateBack = { navController.popBackStack() },
                        onSelectTab = { tabId ->
                            browserViewModel.selectTab(tabId)
                            navController.navigate(NBrowserRoute.Browser) {
                                launchSingleTop = true
                            }
                        },
                        onNewTab = { private ->
                            browserViewModel.createEmptyTab(isPrivate = private)
                            navController.navigate(NBrowserRoute.Home) {
                                popUpTo(NBrowserRoute.Home) { inclusive = true }
                            }
                        },
                        onCloseTab = { browserViewModel.closeTab(it) },
                        onCloseAllRegularTabs = { browserViewModel.closeAllRegularTabs() },
                        onAssignGroup = { tabId, group ->
                            scope.launch { container.tabRepository.assignTabGroup(tabId, group) }
                        },
                        onRestoreClosedTab = { tabId ->
                            browserViewModel.restoreClosedTab(tabId)
                            navController.navigate(NBrowserRoute.Browser) {
                                launchSingleTop = true
                            }
                        }
                    )
                }

                composable<NBrowserRoute.Extensions> {
                    ExtensionCenterScreen(
                        installedExtensions = installedExtensions,
                        allPermissions = allPermissions,
                        extensionInstaller = container.extensionInstaller,
                        extensionRuntime = container.extensionRuntime,
                        extensionDao = container.database.extensionDao(),
                        crxExtractor = container.crxExtractor,
                        extensionsRootDir = container.extensionsRootDir,
                        onOpenBrowserUrl = { url -> navigateAndLoad(url) },
                        onNavigateBack = { navController.popBackStack() },
                        onShowMessage = { showToast(it) },
                        activeExtensionProxy = activeExtensionProxy,
                        onClearExtensionProxy = { browserViewModel.clearExtensionProxy() }
                    )
                }

                composable<NBrowserRoute.Downloads> {
                    DownloadManagerScreen(
                        downloads = downloads,
                        downloadManager = container.downloadManager,
                        onNavigateBack = { navController.popBackStack() },
                        onShowMessage = { showToast(it) }
                    )
                }

                composable<NBrowserRoute.Bookmarks> {
                    BookmarksScreen(
                        bookmarks = bookmarks,
                        folders = bookmarkFolders,
                        bookmarkRepository = container.bookmarkRepository,
                        onNavigateBack = { navController.popBackStack() },
                        onOpenUrl = { url -> navigateAndLoad(url) },
                        onShowMessage = { showToast(it) }
                    )
                }

                composable<NBrowserRoute.History> {
                    HistoryScreen(
                        history = history,
                        historyRepository = container.historyRepository,
                        onNavigateBack = { navController.popBackStack() },
                        onOpenUrl = { url -> navigateAndLoad(url) },
                        onShowMessage = { showToast(it) }
                    )
                }

                composable<NBrowserRoute.Privacy> {
                    PrivacySecurityScreen(
                        settings = settings,
                        perfSnapshot = perfSnapshot,
                        settingsRepository = container.settingsRepository,
                        historyRepository = container.historyRepository,
                        tabRepository = container.tabRepository,
                        onClearCookies = { browserViewModel.clearCookies() },
                        onClearCache = { browserViewModel.clearCache() },
                        onRefreshTelemetry = { container.performanceMonitor.refreshSystemMetrics() },
                        onNavigateBack = { navController.popBackStack() },
                        onShowMessage = { showToast(it) }
                    )
                }

                composable<NBrowserRoute.Passwords> {
                    PasswordManagerScreen(
                        credentials = savedCredentials,
                        passwordRepository = container.passwordRepository,
                        onNavigateBack = { navController.popBackStack() },
                        onShowMessage = { showToast(it) }
                    )
                }

                composable<NBrowserRoute.Settings> {
                    SettingsScreen(
                        settings = settings,
                        searchEngines = searchEngines,
                        appContainer = container,
                        onNavigateBack = { navController.popBackStack() },
                        onOpenPrivacy = { navController.navigate(NBrowserRoute.Privacy) },
                        onShowMessage = { showToast(it) }
                    )
                }

                composable<NBrowserRoute.AiAssistant> {
                    AiAssistantScreen(
                        currentPageUrl = uiState.engineState.currentUrl,
                        currentPageTitle = uiState.engineState.title,
                        uiState = aiUiState,
                        onLoadPageText = { browserViewModel.extractPageTextForAssistant() },
                        onSummarize = { url, title, text -> aiViewModel.summarizePage(url, title, text) },
                        onExplain = { text -> aiViewModel.explainText(text) },
                        onAskQuestion = { url, text, q -> aiViewModel.askAboutPage(url, text, q) },
                        onTranslate = { text, lang -> aiViewModel.translateText(text, lang) },
                        onGenerateNotes = { title, text -> aiViewModel.generateNotes(title, text) },
                        onReset = { aiViewModel.reset() },
                        onNavigateBack = { navController.popBackStack() }
                    )
                }

                composable<NBrowserRoute.QrScanner> {
                    QrScannerScreen(
                        onQrScanned = { raw ->
                            navController.popBackStack()
                            navigateAndLoad(raw)
                        },
                        onNavigateBack = { navController.popBackStack() }
                    )
                }
            }

            SnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(bottom = 16.dp)
            )
        }
    }
}
