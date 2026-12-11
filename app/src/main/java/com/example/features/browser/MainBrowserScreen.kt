package com.example.features.browser

import android.app.Activity
import android.app.PictureInPictureParams
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.util.Rational
import android.view.ViewGroup
import android.webkit.WebView
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.R
import com.example.core.browser.engine.WebViewPrototypeAdapter
import com.example.core.common.UrlUtils
import com.example.core.designsystem.DangerRed
import com.example.core.designsystem.MintAccent
import com.example.core.designsystem.PrivateAccent
import com.example.core.designsystem.PrivateSurface
import com.example.core.designsystem.SecureGreen
import com.example.core.designsystem.WarningAmber
import com.example.core.extensions.CompatibilityMatrix

private tailrec fun Context?.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

@Composable
fun MainBrowserScreen(
    uiState: BrowserScreenUiState,
    openTabCount: Int,
    activeAdapter: WebViewPrototypeAdapter?,
    onOmniboxChange: (String) -> Unit,
    onNavigateInput: (String) -> Unit,
    onBack: () -> Boolean,
    onForward: () -> Unit,
    onReload: () -> Unit,
    onStop: () -> Unit,
    onGoHome: () -> Unit,
    onOpenTabs: () -> Unit,
    onToggleDesktopMode: () -> Unit,
    onToggleReaderMode: () -> Unit,
    onToggleBookmark: () -> Unit,
    onToggleFindInPage: (Boolean) -> Unit,
    onFindQueryChange: (String) -> Unit,
    onFindNext: (Boolean) -> Unit,
    onCaptureScreenshot: () -> Unit,
    onSaveOfflinePage: () -> Unit,
    onPrintPage: () -> Unit,
    onOpenAiAssistant: () -> Unit,
    onOpenExtensions: () -> Unit,
    onOpenDownloads: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenNewTab: (String, Boolean) -> Unit,
    onStartImageDownload: (String) -> Unit,
    onDismissContextAction: () -> Unit,
    onResolveSitePermission: (Boolean) -> Unit,
    onResolveCredentialSave: (Boolean) -> Unit,
    onResolvePendingDownload: (Boolean) -> Unit,
    onProceedHttpFallback: (String) -> Unit,
    onDismissSecurityWarning: () -> Unit,
    onInstallCwsExtension: (String) -> Unit,
    onConfirmCwsInstall: (Set<String>) -> Unit,
    onDismissCwsInstall: () -> Unit,
    onShowMessage: (String) -> Unit,
    activeExtensionProxy: com.example.core.extensions.ActiveExtensionProxy? = null,
    onClearExtensionProxy: () -> Unit = {},
    textZoomPercent: Int = 100,
    onToggleNightPageMode: () -> Unit = {},
    onAdjustTextZoom: (Int) -> Unit = {},
    onResetTextZoom: () -> Unit = {},
    onOpenBookmarks: () -> Unit = {},
    onOpenHistory: () -> Unit = {}
) {
    val context = LocalContext.current
    val engineState = uiState.engineState
    val isPrivate = uiState.activeTab?.isPrivate == true
    var addressInput by remember(engineState.currentUrl) {
        mutableStateOf(
            if (engineState.currentUrl == UrlUtils.ABOUT_HOME || engineState.currentUrl == UrlUtils.ABOUT_BLANK) ""
            else engineState.currentUrl
        )
    }
    var showOverflowMenu by remember { mutableStateOf(false) }
    var showSecuritySheet by remember { mutableStateOf(false) }
    var showQrShareDialog by remember { mutableStateOf(false) }

    BackHandler {
        when {
            engineState.fullscreenView != null -> activeAdapter?.exitFullscreen()
            uiState.isReaderModeOpen -> onToggleReaderMode()
            uiState.isFindInPageVisible -> onToggleFindInPage(false)
            !onBack() -> onGoHome()
        }
    }

    DisposableEffect(activeAdapter) {
        activeAdapter?.onResume()
        onDispose { activeAdapter?.onPause() }
    }

    // Fullscreen HTML5 Video Host
    val fullscreenView = engineState.fullscreenView
    if (fullscreenView != null) {
        Box(modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.scrim)) {
            AndroidView(
                factory = {
                    (fullscreenView.parent as? ViewGroup)?.removeView(fullscreenView)
                    fullscreenView
                },
                modifier = Modifier.fillMaxSize()
            )
            IconButton(
                onClick = { activeAdapter?.exitFullscreen() },
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .statusBarsPadding()
                    .padding(16.dp)
            ) {
                Icon(Icons.Default.Close, contentDescription = "Exit fullscreen", tint = MaterialTheme.colorScheme.onPrimary)
            }
        }
        return
    }

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(if (isPrivate) PrivateSurface else MaterialTheme.colorScheme.surface)
                    .statusBarsPadding()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // Security / Private Shield Icon
                    IconButton(
                        onClick = { showSecuritySheet = true },
                        modifier = Modifier.testTag("browser_security_btn")
                    ) {
                        Icon(
                            imageVector = when {
                                isPrivate -> Icons.Outlined.VisibilityOff
                                engineState.isSecureHttps -> Icons.Default.Lock
                                else -> Icons.Default.Warning
                            },
                            contentDescription = "Connection security",
                            tint = when {
                                isPrivate -> PrivateAccent
                                engineState.isSecureHttps -> SecureGreen
                                else -> WarningAmber
                            }
                        )
                    }

                    // Omnibox
                    Surface(
                        shape = RoundedCornerShape(24.dp),
                        color = if (isPrivate) PrivateSurface.copy(alpha = 0.7f) else MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier
                            .weight(1f)
                            .height(44.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            BasicTextField(
                                value = addressInput,
                                onValueChange = {
                                    addressInput = it
                                    onOmniboxChange(it)
                                },
                                singleLine = true,
                                textStyle = MaterialTheme.typography.bodyMedium.copy(
                                    color = if (isPrivate) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
                                ),
                                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                                keyboardActions = KeyboardActions(
                                    onGo = {
                                        if (addressInput.isNotBlank()) onNavigateInput(addressInput)
                                    }
                                ),
                                decorationBox = { inner ->
                                    if (addressInput.isEmpty()) {
                                        Text(
                                            text = stringResource(R.string.search_or_enter_url),
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    inner()
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("browser_omnibox_input")
                            )
                            IconButton(
                                onClick = { if (engineState.isLoading) onStop() else onReload() },
                                modifier = Modifier.size(32.dp).testTag("browser_refresh_stop_btn")
                            ) {
                                Icon(
                                    imageVector = if (engineState.isLoading) Icons.Default.Close else Icons.Default.Refresh,
                                    contentDescription = if (engineState.isLoading) stringResource(R.string.stop_loading) else stringResource(R.string.refresh),
                                    modifier = Modifier.size(18.dp),
                                    tint = if (isPrivate) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    // N Assistant Quick Trigger
                    IconButton(
                        onClick = onOpenAiAssistant,
                        modifier = Modifier.testTag("browser_ai_btn")
                    ) {
                        Icon(
                            imageVector = Icons.Default.AutoAwesome,
                            contentDescription = stringResource(R.string.ai_assistant),
                            tint = MintAccent
                        )
                    }

                    // Control Center Sheet Trigger
                    IconButton(
                        onClick = { showOverflowMenu = true },
                        modifier = Modifier.testTag("browser_menu_btn")
                    ) {
                        Icon(
                            Icons.Default.MoreVert,
                            contentDescription = stringResource(R.string.menu),
                            tint = if (isPrivate) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
                        )
                    }
                }

                // Loading Progress Bar
                if (engineState.isLoading) {
                    LinearProgressIndicator(
                        progress = { (engineState.progress.coerceIn(5, 100)) / 100f },
                        modifier = Modifier.fillMaxWidth().height(2.5.dp),
                        color = MintAccent
                    )
                }

                // Find in Page Bar
                AnimatedVisibility(visible = uiState.isFindInPageVisible) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        OutlinedTextField(
                            value = uiState.findQuery,
                            onValueChange = onFindQueryChange,
                            placeholder = { Text("Find in page") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            text = "${engineState.findActiveMatchIndex}/${engineState.findTotalMatches}",
                            style = MaterialTheme.typography.labelMedium
                        )
                        IconButton(onClick = { onFindNext(false) }) {
                            Icon(Icons.Default.KeyboardArrowUp, contentDescription = "Previous match")
                        }
                        IconButton(onClick = { onFindNext(true) }) {
                            Icon(Icons.Default.KeyboardArrowDown, contentDescription = "Next match")
                        }
                        IconButton(onClick = { onToggleFindInPage(false) }) {
                            Icon(Icons.Default.Close, contentDescription = "Close find")
                        }
                    }
                }
            }
        },
        bottomBar = {
            Surface(
                color = if (isPrivate) PrivateSurface else MaterialTheme.colorScheme.surface,
                tonalElevation = 3.dp
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = { onBack() },
                        enabled = engineState.canGoBack,
                        modifier = Modifier.testTag("browser_back_btn")
                    ) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.back),
                            tint = if (engineState.canGoBack) {
                                if (isPrivate) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
                            } else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f)
                        )
                    }
                    IconButton(
                        onClick = onForward,
                        enabled = engineState.canGoForward,
                        modifier = Modifier.testTag("browser_forward_btn")
                    ) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowForward,
                            contentDescription = stringResource(R.string.forward),
                            tint = if (engineState.canGoForward) {
                                if (isPrivate) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
                            } else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f)
                        )
                    }
                    IconButton(
                        onClick = onGoHome,
                        modifier = Modifier.testTag("browser_home_btn")
                    ) {
                        Icon(
                            Icons.Default.Home,
                            contentDescription = "Home",
                            tint = if (isPrivate) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
                        )
                    }
                    Surface(
                        onClick = onOpenTabs,
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.primaryContainer,
                        modifier = Modifier.testTag("browser_tab_counter_btn")
                    ) {
                        Box(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = openTabCount.toString(),
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                    IconButton(
                        onClick = onToggleBookmark,
                        modifier = Modifier.testTag("browser_bookmark_btn")
                    ) {
                        Icon(
                            imageVector = if (uiState.isCurrentUrlBookmarked) Icons.Default.Bookmark else Icons.Default.BookmarkBorder,
                            contentDescription = "Bookmark",
                            tint = if (uiState.isCurrentUrlBookmarked) MaterialTheme.colorScheme.primary else {
                                if (isPrivate) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
                            }
                        )
                    }
                }
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            if (activeAdapter != null) {
                AndroidView(
                    factory = {
                        val wv: WebView = activeAdapter.webView
                        (wv.parent as? ViewGroup)?.removeView(wv)
                        wv
                    },
                    update = { wv ->
                        // Ensure attached view matches active tab adapter
                        if (wv != activeAdapter.webView) {
                            (activeAdapter.webView.parent as? ViewGroup)?.removeView(activeAdapter.webView)
                        }
                    },
                    modifier = Modifier.fillMaxSize()
                )
            }

            // Search Suggestions Dropdown
            if (uiState.searchSuggestions.isNotEmpty()) {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                    elevation = CardDefaults.cardElevation(defaultElevation = 4.dp)
                ) {
                    Column {
                        uiState.searchSuggestions.forEach { suggestion ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        addressInput = suggestion
                                        onNavigateInput(suggestion)
                                    }
                                    .padding(horizontal = 14.dp, vertical = 12.dp)
                            ) {
                                Text(suggestion, style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                    }
                }
            }

            // Enhanced Reader Mode Overlay with Light/Sepia/Dark Paper Themes & Font Sizing
            if (uiState.isReaderModeOpen && uiState.readerArticle != null) {
                ReaderModeOverlay(
                    article = uiState.readerArticle,
                    onExit = onToggleReaderMode
                )
            }

            // Safe Browsing or TLS Security Interstitial (NEVER allows bypassing TLS errors!)
            if (engineState.tlsErrorMessage != null || engineState.safeBrowsingWarningUrl != null) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(24.dp),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Icon(
                            imageVector = Icons.Default.Shield,
                            contentDescription = null,
                            tint = DangerRed,
                            modifier = Modifier.size(56.dp)
                        )
                        Spacer(modifier = Modifier.height(16.dp))
                        Text(
                            text = if (engineState.tlsErrorMessage != null) "Connection Not Private" else "Safe Browsing Warning",
                            style = MaterialTheme.typography.headlineMedium,
                            color = DangerRed
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(
                            text = engineState.tlsErrorMessage ?: engineState.safeBrowsingReason.orEmpty(),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(20.dp))
                        Button(
                            onClick = {
                                onDismissSecurityWarning()
                                onGoHome()
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
                        ) {
                            Text("Back to Safety")
                        }
                    }
                }
            }

            // Chrome Web Store Extension Detection Banner
            val cwsId = uiState.detectedChromeWebStoreId
            if (cwsId != null && engineState.tlsErrorMessage == null && engineState.safeBrowsingWarningUrl == null) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    elevation = CardDefaults.cardElevation(defaultElevation = 6.dp),
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .padding(12.dp)
                        .testTag("browser_cws_banner")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            Icons.Default.Extension,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Chrome Web Store Extension",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "Download CRX3 & check MV3 compatibility on mobile",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Button(
                            onClick = { onInstallCwsExtension(cwsId) },
                            enabled = !uiState.isInstallingCwsExtension,
                            modifier = Modifier.testTag("browser_cws_install_btn")
                        ) {
                            if (uiState.isInstallingCwsExtension) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    color = MaterialTheme.colorScheme.onPrimary,
                                    strokeWidth = 2.dp
                                )
                            } else {
                                Text("Add")
                            }
                        }
                    }
                }
            }
        }
    }

    // Browser Control Center Bottom Sheet
    if (showOverflowMenu) {
        BrowserControlCenterSheet(
            isBookmarked = uiState.isCurrentUrlBookmarked,
            isDesktopMode = uiState.activeTab?.isDesktopMode == true,
            isReaderMode = uiState.isReaderModeOpen,
            isNightPageMode = uiState.isNightPageMode,
            textZoomPercent = textZoomPercent,
            supportsPiP = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O,
            onDismiss = { showOverflowMenu = false },
            onToggleBookmark = onToggleBookmark,
            onToggleDesktopMode = onToggleDesktopMode,
            onToggleReaderMode = onToggleReaderMode,
            onToggleNightPageMode = onToggleNightPageMode,
            onNewPrivateTab = { onOpenNewTab(UrlUtils.ABOUT_HOME, true) },
            onAdjustZoom = onAdjustTextZoom,
            onResetZoom = onResetTextZoom,
            onFindInPage = { onToggleFindInPage(true) },
            onOpenAiAssistant = onOpenAiAssistant,
            onTranslatePage = onOpenAiAssistant,
            onShowQrCode = {
                if (engineState.currentUrl.startsWith("http")) {
                    showQrShareDialog = true
                } else {
                    onShowMessage("Open a webpage first to generate a QR code.")
                }
            },
            onSharePage = {
                val shareIntent = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_SUBJECT, engineState.title)
                    putExtra(Intent.EXTRA_TEXT, engineState.currentUrl)
                }
                context.startActivity(Intent.createChooser(shareIntent, "Share webpage"))
            },
            onCaptureScreenshot = onCaptureScreenshot,
            onSaveOfflinePage = onSaveOfflinePage,
            onPrintPage = onPrintPage,
            onEnterPiP = {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    val act = context.findActivity()
                    if (act != null) {
                        runCatching {
                            act.enterPictureInPictureMode(
                                PictureInPictureParams.Builder()
                                    .setAspectRatio(Rational(16, 9))
                                    .build()
                            )
                        }.onFailure { onShowMessage("Picture-in-Picture unavailable.") }
                    }
                }
            },
            onOpenExternalApp = {
                runCatching {
                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(engineState.currentUrl)))
                }.onFailure { onShowMessage("No external app found for URL.") }
            },
            onOpenExtensions = onOpenExtensions,
            onOpenDownloads = onOpenDownloads,
            onOpenBookmarks = onOpenBookmarks,
            onOpenHistory = onOpenHistory,
            onOpenSettings = onOpenSettings
        )
    }

    if (showQrShareDialog) {
        PageQrCodeDialog(
            url = engineState.currentUrl,
            title = engineState.title,
            onDismiss = { showQrShareDialog = false },
            onCopied = onShowMessage
        )
    }

    // Security Inspector Sheet / Dialog
    if (showSecuritySheet) {
        AlertDialog(
            onDismissRequest = { showSecuritySheet = false },
            title = { Text("Page Security & Privacy") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = engineState.securitySummary,
                        style = MaterialTheme.typography.titleMedium,
                        color = if (engineState.isSecureHttps) SecureGreen else WarningAmber
                    )
                    Text("URL: ${engineState.currentUrl}", style = MaterialTheme.typography.bodySmall)
                    Text("Trackers blocked: ${engineState.blockedTrackersCount}", style = MaterialTheme.typography.bodyMedium)
                    Text("Pop-ups blocked: ${engineState.blockedPopupsCount}", style = MaterialTheme.typography.bodyMedium)
                    Text(
                        text = "Engine: ${activeAdapter?.capabilities?.engineKind?.displayLabel ?: "WebView Prototype"}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (activeExtensionProxy != null) {
                        HorizontalDivider()
                        Text(
                            text = "Proxy Active: ${activeExtensionProxy.summary}",
                            style = MaterialTheme.typography.labelLarge,
                            color = SecureGreen
                        )
                        OutlinedButton(
                            onClick = {
                                showSecuritySheet = false
                                onClearExtensionProxy()
                            }
                        ) {
                            Text("Disconnect Extension Proxy")
                        }
                    }
                    if (engineState.httpUpgradeFallbackUrl != null) {
                        OutlinedButton(
                            onClick = {
                                val fallback = engineState.httpUpgradeFallbackUrl
                                showSecuritySheet = false
                                onProceedHttpFallback(fallback)
                            }
                        ) {
                            Text("Load unencrypted HTTP once")
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showSecuritySheet = false }) { Text("Close") }
            }
        )
    }

    // Long-Press Context Menu Dialog
    uiState.contextAction?.let { action ->
        AlertDialog(
            onDismissRequest = onDismissContextAction,
            title = { Text(if (action.isLink) "Link Actions" else "Image Actions") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = action.url,
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    if (action.isLink) {
                        TextButton(onClick = { onDismissContextAction(); onOpenNewTab(action.url, false) }) {
                            Text("Open in new tab")
                        }
                        TextButton(onClick = { onDismissContextAction(); onOpenNewTab(action.url, true) }) {
                            Text("Open in private tab")
                        }
                    }
                    if (action.isImage && action.imageUrl != null) {
                        TextButton(onClick = { onDismissContextAction(); onOpenNewTab(action.imageUrl, isPrivate) }) {
                            Text("View image in new tab")
                        }
                        TextButton(onClick = { onDismissContextAction(); onStartImageDownload(action.imageUrl) }) {
                            Text("Download image")
                        }
                    }
                    TextButton(onClick = {
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                        cm?.setPrimaryClip(ClipData.newPlainText("URL", action.url))
                        onDismissContextAction()
                        onShowMessage("Link copied")
                    }) {
                        Text("Copy link address")
                    }
                    TextButton(onClick = {
                        onDismissContextAction()
                        val shareIntent = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_TEXT, action.url)
                        }
                        context.startActivity(Intent.createChooser(shareIntent, "Share link"))
                    }) {
                        Text("Share link")
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = onDismissContextAction) { Text("Cancel") }
            }
        )
    }

    // Site Permission Prompt Dialog
    uiState.pendingSitePermission?.let { prompt ->
        AlertDialog(
            onDismissRequest = { onResolveSitePermission(false) },
            title = { Text("Site Permission Request") },
            text = {
                Text("${prompt.origin} requests access to your ${prompt.permissionType.lowercase()}.")
            },
            confirmButton = {
                Button(onClick = { onResolveSitePermission(true) }) { Text("Allow") }
            },
            dismissButton = {
                TextButton(onClick = { onResolveSitePermission(false) }) { Text("Block") }
            }
        )
    }

    // Save Password Prompt Dialog
    uiState.pendingCredentialSave?.let { prompt ->
        AlertDialog(
            onDismissRequest = { onResolveCredentialSave(false) },
            title = { Text("Save Password Locally?") },
            text = {
                Text("Encrypt and store login for ${UrlUtils.extractHost(prompt.originUrl)} (${prompt.username.ifBlank { "Account" }}) in N Browser's hardware-backed vault?")
            },
            confirmButton = {
                Button(onClick = { onResolveCredentialSave(true) }) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { onResolveCredentialSave(false) }) { Text("Never") }
            }
        )
    }

    // Download Confirmation Dialog
    uiState.pendingDownloadConfirm?.let { dl ->
        AlertDialog(
            onDismissRequest = { onResolvePendingDownload(false) },
            title = { Text("Download File?") },
            text = { Text("Download from ${UrlUtils.extractHost(dl.url)}?") },
            confirmButton = {
                Button(onClick = { onResolvePendingDownload(true) }) { Text("Download") }
            },
            dismissButton = {
                TextButton(onClick = { onResolvePendingDownload(false) }) { Text("Cancel") }
            }
        )
    }

    // Chrome Web Store CRX Permission & Compatibility Review Dialog
    val cwsPkg = uiState.pendingCwsPackage
    val cwsManifest = uiState.pendingCwsManifest
    val cwsReport = uiState.pendingCwsReport
    if (cwsPkg != null && cwsManifest != null && cwsReport != null) {
        var approvedPerms by remember(cwsPkg.extensionId) {
            mutableStateOf(
                cwsManifest.permissions.filter { CompatibilityMatrix.isPermissionSupported(it) }.toSet()
            )
        }
        AlertDialog(
            onDismissRequest = onDismissCwsInstall,
            title = { Text("Add ${cwsManifest.name}?") },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "${cwsPkg.packageFormat} • v${cwsManifest.version} • SHA-256 ${cwsPkg.sha256.take(16)}...",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (cwsPkg.hasCrxSignatureHeader) SecureGreen else WarningAmber
                    )
                    Text(
                        text = cwsReport.summary,
                        style = MaterialTheme.typography.labelMedium,
                        color = if (cwsReport.unsupportedApis.isEmpty()) SecureGreen else WarningAmber
                    )
                    if (cwsReport.unsupportedApis.isNotEmpty()) {
                        Text(
                            text = "Unsupported desktop APIs (disabled on Android): ${cwsReport.unsupportedApis.joinToString()}",
                            style = MaterialTheme.typography.bodySmall,
                            color = DangerRed
                        )
                    }
                    if (cwsManifest.background != null) {
                        Text(
                            text = "Note: Background service_worker runs in an isolated MV3 WebView worker with chrome.runtime messaging; chrome.proxy routes WebView traffic via ProxyController.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    HorizontalDivider()
                    Text("Review Requested Permissions:", style = MaterialTheme.typography.labelLarge)
                    if (cwsManifest.permissions.isEmpty()) {
                        Text("No special permissions requested.", style = MaterialTheme.typography.bodySmall)
                    } else {
                        cwsManifest.permissions.forEach { perm ->
                            val supported = CompatibilityMatrix.isPermissionSupported(perm)
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(
                                    checked = perm in approvedPerms,
                                    enabled = supported,
                                    onCheckedChange = { checked ->
                                        approvedPerms = if (checked) approvedPerms + perm else approvedPerms - perm
                                    }
                                )
                                Text(
                                    text = if (supported) perm else "$perm (Unsupported)",
                                    style = MaterialTheme.typography.bodyMedium
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(onClick = { onConfirmCwsInstall(approvedPerms) }) {
                    Text("Approve & Install")
                }
            },
            dismissButton = {
                TextButton(onClick = onDismissCwsInstall) { Text("Cancel") }
            }
        )
    }
}
