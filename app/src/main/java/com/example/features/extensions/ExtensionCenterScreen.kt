package com.example.features.extensions

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.WebAsset
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.core.database.ExtensionDao
import com.example.core.database.ExtensionPermission
import com.example.core.database.InstalledExtension
import com.example.core.designsystem.DangerRed
import com.example.core.designsystem.EmptyStatePanel
import com.example.core.designsystem.MintAccent
import com.example.core.designsystem.SecureGreen
import com.example.core.designsystem.StatusPill
import com.example.core.designsystem.WarningAmber
import com.example.core.extensions.ActiveExtensionProxy
import com.example.core.extensions.ApiSupportLevel
import com.example.core.extensions.CatalogExtensionPackage
import com.example.core.extensions.CompatibilityMatrix
import com.example.core.extensions.CrxPackageExtractor
import com.example.core.extensions.ExtensionCompatibilityReport
import com.example.core.extensions.ExtensionInstaller
import com.example.core.extensions.ExtensionManifest
import com.example.core.extensions.ExtensionRuntime
import com.example.core.extensions.UnpackedCrxPackage
import com.example.core.extensions.VerifiedExtensionCatalog
import com.example.core.security.SafeBrowsingPolicy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import java.io.File

private data class PendingExtensionInstall(
    val id: String?,
    val sourceUrl: String,
    val verifiedSignature: Boolean,
    val manifestJson: String,
    val manifest: ExtensionManifest,
    val report: ExtensionCompatibilityReport,
    val unpackedPackage: UnpackedCrxPackage? = null
)

private data class HostedExtensionModal(
    val title: String,
    val extension: InstalledExtension,
    val virtualPageUrl: String?,
    val fallbackHtml: String?
)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ExtensionCenterScreen(
    installedExtensions: List<InstalledExtension>,
    allPermissions: List<ExtensionPermission>,
    extensionInstaller: ExtensionInstaller,
    extensionRuntime: ExtensionRuntime,
    extensionDao: ExtensionDao,
    crxExtractor: CrxPackageExtractor,
    extensionsRootDir: File,
    onOpenBrowserUrl: (String) -> Unit,
    onNavigateBack: () -> Unit,
    onShowMessage: (String) -> Unit,
    activeExtensionProxy: ActiveExtensionProxy? = null,
    onClearExtensionProxy: () -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var selectedTab by remember { mutableIntStateOf(0) }
    var pendingInstall by remember { mutableStateOf<PendingExtensionInstall?>(null) }
    var showCustomDialog by remember { mutableStateOf(false) }
    var customSourceUrl by remember { mutableStateOf("https://extensions.nbrowser.dev/custom/manifest.json") }
    var customManifestText by remember { mutableStateOf("") }
    var inspectedExtension by remember { mutableStateOf<InstalledExtension?>(null) }
    var hostedHtmlModal by remember { mutableStateOf<HostedExtensionModal?>(null) }
    var cwsInput by remember { mutableStateOf("") }
    var isFetchingCws by remember { mutableStateOf(false) }

    val notificationPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { _ -> }

    fun ensureNotificationPermissionIfNeeded(perms: Set<String>) {
        if ("notifications" in perms && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notificationPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    val crxDocumentPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        isFetchingCws = true
        scope.launch {
            val readResult = withContext(Dispatchers.IO) {
                runCatching {
                    val resolver = context.contentResolver
                    val maxBytes = 25 * 1024 * 1024
                    val bytes = resolver.openInputStream(uri)?.use { stream ->
                        val buffer = stream.readBytes()
                        if (buffer.size > maxBytes) {
                            throw SecurityException("Selected file exceeds 25 MB extension limit.")
                        }
                        buffer
                    } ?: throw IllegalStateException("Could not open selected extension file.")
                    bytes
                }
            }
            readResult.onSuccess { bytes ->
                val cleanName = uri.lastPathSegment?.substringAfterLast('/')?.ifBlank { "local_pkg" } ?: "local_pkg"
                crxExtractor.unpackBytes(
                    bytes = bytes,
                    sourceUrl = "nbrowser://local-crx/$cleanName",
                    extensionsRootDir = extensionsRootDir
                ).onSuccess { pkg ->
                    extensionInstaller.prepareCrxInstallPreview(pkg)
                        .onSuccess { (m, r) ->
                            pendingInstall = PendingExtensionInstall(
                                id = pkg.extensionId,
                                sourceUrl = pkg.sourceUrl,
                                verifiedSignature = pkg.hasCrxSignatureHeader,
                                manifestJson = pkg.manifestJson,
                                manifest = m,
                                report = r,
                                unpackedPackage = pkg
                            )
                        }
                        .onFailure {
                            pkg.unpackedDir.deleteRecursively()
                            onShowMessage(it.localizedMessage ?: "Unsupported extension package")
                        }
                }.onFailure {
                    onShowMessage(it.localizedMessage ?: "Failed to unpack .crx/.zip package")
                }
            }.onFailure {
                onShowMessage(it.localizedMessage ?: "Failed to read file")
            }
            isFetchingCws = false
        }
    }

    fun launchCwsFetch() {
        val target = cwsInput.trim()
        if (target.isEmpty() || isFetchingCws) return
        isFetchingCws = true
        scope.launch {
            crxExtractor.downloadFromChromeWebStore(
                rawUrlOrId = target,
                extensionsRootDir = extensionsRootDir
            ).onSuccess { pkg ->
                extensionInstaller.prepareCrxInstallPreview(pkg)
                    .onSuccess { (m, r) ->
                        pendingInstall = PendingExtensionInstall(
                            id = pkg.extensionId,
                            sourceUrl = pkg.sourceUrl,
                            verifiedSignature = pkg.hasCrxSignatureHeader,
                            manifestJson = pkg.manifestJson,
                            manifest = m,
                            report = r,
                            unpackedPackage = pkg
                        )
                    }
                    .onFailure {
                        pkg.unpackedDir.deleteRecursively()
                        onShowMessage(it.localizedMessage ?: "Unsupported Chrome Web Store package")
                    }
            }.onFailure {
                onShowMessage(it.localizedMessage ?: "Could not download Chrome Web Store package")
            }
            isFetchingCws = false
        }
    }

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            TopAppBar(
                title = { Text("Extension Center (MV3)") },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        },
        floatingActionButton = {
            if (selectedTab == 0 || selectedTab == 1) {
                FloatingActionButton(
                    onClick = { showCustomDialog = true },
                    modifier = Modifier.navigationBarsPadding().testTag("extensions_add_custom_btn")
                ) {
                    Icon(Icons.Default.Add, contentDescription = "Add MV3 extension")
                }
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            PrimaryTabRow(selectedTabIndex = selectedTab) {
                Tab(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    text = { Text("Installed (${installedExtensions.size})") }
                )
                Tab(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    text = { Text("Marketplace") }
                )
                Tab(
                    selected = selectedTab == 2,
                    onClick = { selectedTab = 2 },
                    text = { Text("API Matrix") }
                )
            }

            when (selectedTab) {
                0 -> {
                    if (installedExtensions.isEmpty()) {
                        EmptyStatePanel(
                            icon = Icons.Default.Extension,
                            title = "No extensions installed",
                            subtitle = "Install Manifest V3 extensions directly from Chrome Web Store, import a .crx/.zip file, or choose a verified add-on.",
                            action = {
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Button(onClick = { selectedTab = 1 }) { Text("Chrome Web Store & Catalog") }
                                    OutlinedButton(onClick = { onOpenBrowserUrl("https://chromewebstore.google.com/") }) {
                                        Text("Browse Web Store")
                                    }
                                }
                            }
                        )
                    } else {
                        LazyColumn(
                            contentPadding = PaddingValues(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            if (activeExtensionProxy != null) {
                                item {
                                    Card(
                                        colors = CardDefaults.cardColors(
                                            containerColor = SecureGreen.copy(alpha = 0.12f)
                                        )
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(14.dp),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = "Extension Proxy Active",
                                                    style = MaterialTheme.typography.titleSmall,
                                                    color = SecureGreen
                                                )
                                                Text(
                                                    text = activeExtensionProxy.summary,
                                                    style = MaterialTheme.typography.bodySmall
                                                )
                                            }
                                            OutlinedButton(onClick = onClearExtensionProxy) {
                                                Text("Disconnect")
                                            }
                                        }
                                    }
                                }
                            }
                            items(installedExtensions, key = { it.id }) { ext ->
                                val perms = allPermissions.filter { it.extensionId == ext.id }
                                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Row(verticalAlignment = Alignment.CenterVertically) {
                                                    Text(ext.name, style = MaterialTheme.typography.titleMedium)
                                                    if (ext.verifiedSignature) {
                                                        Spacer(modifier = Modifier.width(6.dp))
                                                        Icon(Icons.Default.Verified, contentDescription = "Verified", tint = MintAccent, modifier = Modifier.size(16.dp))
                                                    }
                                                }
                                                Text(
                                                    text = "v${ext.version} • MV${ext.manifestVersion} • ${ext.author}",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                            Switch(
                                                checked = ext.enabled,
                                                onCheckedChange = { enabled ->
                                                    scope.launch {
                                                        extensionDao.setExtensionEnabled(ext.id, enabled)
                                                        extensionRuntime.refreshCache()
                                                    }
                                                },
                                                modifier = Modifier.testTag("toggle_ext_${ext.id}")
                                            )
                                        }
                                        Text(ext.description, style = MaterialTheme.typography.bodyMedium)
                                        Text(
                                            text = ext.compatibilitySummary,
                                            style = MaterialTheme.typography.labelMedium,
                                            color = if (ext.unsupportedApisCsv.isBlank()) SecureGreen else WarningAmber
                                        )
                                        if (ext.unsupportedApisCsv.isNotBlank()) {
                                            Text(
                                                text = "Disabled unsupported APIs: ${ext.unsupportedApisCsv}",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = DangerRed
                                            )
                                        }
                                        FlowRow(
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            verticalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            if (ext.hasPopup) {
                                                OutlinedButton(onClick = {
                                                    val virtualUrl = extensionRuntime.buildExtensionPageUrl(ext, isOptions = false)
                                                    hostedHtmlModal = HostedExtensionModal(
                                                        title = "${ext.name} Popup",
                                                        extension = ext,
                                                        virtualPageUrl = virtualUrl,
                                                        fallbackHtml = if (virtualUrl == null) extensionRuntime.buildSandboxedPopupHtml(ext) else null
                                                    )
                                                }) {
                                                    Icon(Icons.Default.WebAsset, contentDescription = null, modifier = Modifier.size(16.dp))
                                                    Spacer(modifier = Modifier.width(4.dp))
                                                    Text("Popup")
                                                }
                                            }
                                            if (ext.hasOptionsPage) {
                                                OutlinedButton(onClick = {
                                                    val virtualUrl = extensionRuntime.buildExtensionPageUrl(ext, isOptions = true)
                                                    hostedHtmlModal = HostedExtensionModal(
                                                        title = "${ext.name} Options",
                                                        extension = ext,
                                                        virtualPageUrl = virtualUrl,
                                                        fallbackHtml = if (virtualUrl == null) extensionRuntime.buildSandboxedOptionsHtml(ext) else null
                                                    )
                                                }) {
                                                    Icon(Icons.Default.Settings, contentDescription = null, modifier = Modifier.size(16.dp))
                                                    Spacer(modifier = Modifier.width(4.dp))
                                                    Text("Options")
                                                }
                                            }
                                            OutlinedButton(onClick = { inspectedExtension = ext }) {
                                                Icon(Icons.Default.Security, contentDescription = null, modifier = Modifier.size(16.dp))
                                                Spacer(modifier = Modifier.width(4.dp))
                                                Text("Permissions (${perms.size})")
                                            }
                                            IconButton(onClick = {
                                                scope.launch {
                                                    extensionDao.deleteExtension(ext.id)
                                                    extensionRuntime.cleanupExtensionFiles(ext.id)
                                                    extensionRuntime.refreshCache()
                                                    onShowMessage("Removed ${ext.name}")
                                                }
                                            }) {
                                                Icon(Icons.Default.Delete, contentDescription = "Remove extension", tint = DangerRed)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                1 -> {
                    LazyColumn(
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        item {
                            Card(
                                colors = CardDefaults.cardColors(
                                    containerColor = MaterialTheme.colorScheme.surface
                                ),
                                modifier = Modifier.testTag("extensions_cws_card")
                            ) {
                                Column(
                                    modifier = Modifier.padding(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Text(
                                        text = "Chrome Web Store & .CRX / .ZIP Installer",
                                        style = MaterialTheme.typography.titleMedium
                                    )
                                    Text(
                                        text = "Paste a Chrome Web Store link or 32-character extension ID, browse the Web Store directly to tap Add, or import a local .crx/.zip file. Content scripts (.js/.css), static DNR rules, and popup/options pages are unpacked and sandboxed locally.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    OutlinedTextField(
                                        value = cwsInput,
                                        onValueChange = { cwsInput = it },
                                        label = { Text("Chrome Web Store URL or Extension ID") },
                                        placeholder = { Text("https://chromewebstore.google.com/detail/... or 32-char ID") },
                                        singleLine = true,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("extensions_cws_input")
                                    )
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Button(
                                            enabled = cwsInput.isNotBlank() && !isFetchingCws,
                                            onClick = { launchCwsFetch() },
                                            modifier = Modifier.testTag("extensions_cws_fetch_btn")
                                        ) {
                                            if (isFetchingCws) {
                                                CircularProgressIndicator(
                                                    modifier = Modifier.size(16.dp),
                                                    strokeWidth = 2.dp
                                                )
                                                Spacer(modifier = Modifier.width(6.dp))
                                                Text("Unpacking...")
                                            } else {
                                                Icon(Icons.Default.CloudDownload, contentDescription = null, modifier = Modifier.size(18.dp))
                                                Spacer(modifier = Modifier.width(6.dp))
                                                Text("Fetch & Review")
                                            }
                                        }
                                        OutlinedButton(
                                            enabled = !isFetchingCws,
                                            onClick = { onOpenBrowserUrl("https://chromewebstore.google.com/") },
                                            modifier = Modifier.testTag("extensions_open_cws_btn")
                                        ) {
                                            Icon(Icons.Default.Public, contentDescription = null, modifier = Modifier.size(18.dp))
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text("Browse Web Store")
                                        }
                                        OutlinedButton(
                                            enabled = !isFetchingCws,
                                            onClick = {
                                                crxDocumentPicker.launch(
                                                    arrayOf(
                                                        "application/x-chrome-extension",
                                                        "application/zip",
                                                        "application/octet-stream",
                                                        "*/*"
                                                    )
                                                )
                                            },
                                            modifier = Modifier.testTag("extensions_import_crx_btn")
                                        ) {
                                            Icon(Icons.Default.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text("Import .CRX / .ZIP")
                                        }
                                    }
                                }
                            }
                        }

                        item {
                            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f))) {
                                Text(
                                    text = "Verified Manifest V3 packages only. Package integrity (SHA-256), Zip Slip path checks, MV3 schema validation, and explicit user permission consent are enforced prior to installation.",
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.padding(14.dp)
                                )
                            }
                        }
                        items(VerifiedExtensionCatalog.catalog, key = { it.id }) { pkg: CatalogExtensionPackage ->
                            val alreadyInstalled = installedExtensions.any { it.id == pkg.id }
                            val preview = remember(pkg) {
                                com.example.core.extensions.ManifestV3Parser.parse(pkg.manifestJson).getOrNull()
                            }
                            if (preview != null) {
                                val report = remember(preview) { CompatibilityMatrix.evaluateManifest(preview) }
                                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Row(verticalAlignment = Alignment.CenterVertically) {
                                                    Text(preview.name, style = MaterialTheme.typography.titleMedium)
                                                    Spacer(modifier = Modifier.width(6.dp))
                                                    Icon(Icons.Default.Verified, contentDescription = null, tint = MintAccent, modifier = Modifier.size(16.dp))
                                                }
                                                Text("v${preview.version} • ${preview.author}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                            }
                                            Button(
                                                enabled = !alreadyInstalled,
                                                onClick = {
                                                    scope.launch {
                                                        extensionInstaller.prepareInstallPreview(
                                                            manifestJson = pkg.manifestJson,
                                                            sourceUrl = pkg.sourceUrl,
                                                            verifiedSignature = pkg.verifiedSignature
                                                        ).onSuccess { (m, r) ->
                                                            pendingInstall = PendingExtensionInstall(
                                                                id = pkg.id,
                                                                sourceUrl = pkg.sourceUrl,
                                                                verifiedSignature = pkg.verifiedSignature,
                                                                manifestJson = pkg.manifestJson,
                                                                manifest = m,
                                                                report = r
                                                            )
                                                        }.onFailure {
                                                            onShowMessage(it.localizedMessage ?: "Validation failed")
                                                        }
                                                    }
                                                },
                                                modifier = Modifier.testTag("install_catalog_${pkg.id}")
                                            ) {
                                                Text(if (alreadyInstalled) "Installed" else "Review & Install")
                                            }
                                        }
                                        Text(preview.description, style = MaterialTheme.typography.bodyMedium)
                                        Text(
                                            text = report.summary,
                                            style = MaterialTheme.typography.labelMedium,
                                            color = if (report.unsupportedApis.isEmpty()) SecureGreen else WarningAmber
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                2 -> {
                    LazyColumn(
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        item {
                            Text(
                                text = "N Browser implements a scoped Manifest V3 runtime. Chrome Web Store packages using unsupported APIs are transparently reported and cannot execute persistent desktop service workers or unverified native binaries.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        items(CompatibilityMatrix.fullMatrix) { item ->
                            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(item.apiName, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                                        val (bg, fg, icon) = when (item.supportLevel) {
                                            ApiSupportLevel.SUPPORTED -> Triple(SecureGreen.copy(alpha = 0.14f), SecureGreen, Icons.Default.CheckCircle)
                                            ApiSupportLevel.PARTIAL -> Triple(WarningAmber.copy(alpha = 0.14f), WarningAmber, Icons.Default.Warning)
                                            ApiSupportLevel.UNSUPPORTED -> Triple(DangerRed.copy(alpha = 0.14f), DangerRed, Icons.Default.Warning)
                                        }
                                        StatusPill(item.supportLevel.name, bg, fg, icon)
                                    }
                                    Text(item.notes, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // Explicit Permission Review Dialog before installation
    pendingInstall?.let { pending ->
        var selectedPerms by remember(pending) {
            mutableStateOf(
                pending.manifest.permissions
                    .filter { CompatibilityMatrix.isPermissionSupported(it) }
                    .toSet()
            )
        }
        AlertDialog(
            onDismissRequest = {
                pending.unpackedPackage?.unpackedDir?.deleteRecursively()
                pendingInstall = null
            },
            title = { Text("Install ${pending.manifest.name}?") },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val formatTag = pending.unpackedPackage?.packageFormat ?: "JSON"
                    Text(
                        text = if (pending.verifiedSignature) {
                            "Signed $formatTag package • MV3"
                        } else {
                            "Unverified $formatTag package • MV3"
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = if (pending.verifiedSignature) SecureGreen else WarningAmber
                    )
                    pending.unpackedPackage?.let { pkg ->
                        Text(
                            text = "SHA-256: ${pkg.sha256.take(20)}...",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Text(pending.report.summary, style = MaterialTheme.typography.bodySmall)
                    if (pending.report.unsupportedApis.isNotEmpty()) {
                        Text(
                            text = "Unsupported APIs disabled: ${pending.report.unsupportedApis.joinToString()}",
                            style = MaterialTheme.typography.bodySmall,
                            color = DangerRed
                        )
                    }
                    if (pending.manifest.background != null) {
                        Text(
                            text = "Note: Background service_worker runs in an isolated MV3 WebView worker with chrome.runtime messaging; chrome.proxy routes WebView traffic via ProxyController.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    HorizontalDivider()
                    Text("Requested Permissions (review before granting):", style = MaterialTheme.typography.labelLarge)
                    if (pending.manifest.permissions.isEmpty()) {
                        Text("No special permissions requested.", style = MaterialTheme.typography.bodySmall)
                    } else {
                        pending.manifest.permissions.forEach { perm ->
                            val supported = CompatibilityMatrix.isPermissionSupported(perm)
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(
                                    checked = perm in selectedPerms,
                                    enabled = supported,
                                    onCheckedChange = { checked ->
                                        selectedPerms = if (checked) selectedPerms + perm else selectedPerms - perm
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
                Button(onClick = {
                    val target = pending
                    pendingInstall = null
                    ensureNotificationPermissionIfNeeded(selectedPerms)
                    scope.launch {
                        val installResult = if (target.unpackedPackage != null) {
                            extensionInstaller.installUnpackedPackage(
                                pkg = target.unpackedPackage,
                                grantedPermissions = selectedPerms
                            )
                        } else {
                            extensionInstaller.installApproved(
                                extensionId = target.id ?: "ext_custom_${System.currentTimeMillis()}",
                                manifestJson = target.manifestJson,
                                sourceUrl = target.sourceUrl,
                                verifiedSignature = target.verifiedSignature,
                                grantedPermissions = selectedPerms
                            )
                        }
                        installResult.onSuccess {
                            extensionRuntime.refreshCache()
                            onShowMessage("Installed ${it.name}")
                            cwsInput = ""
                            selectedTab = 0
                        }.onFailure {
                            target.unpackedPackage?.unpackedDir?.deleteRecursively()
                            onShowMessage(it.localizedMessage ?: "Installation failed")
                        }
                    }
                }) { Text("Approve & Install") }
            },
            dismissButton = {
                TextButton(onClick = {
                    pending.unpackedPackage?.unpackedDir?.deleteRecursively()
                    pendingInstall = null
                }) { Text("Cancel") }
            }
        )
    }

    // Custom Manifest V3 Sideload Dialog
    if (showCustomDialog) {
        AlertDialog(
            onDismissRequest = { showCustomDialog = false },
            title = { Text("Load Manifest V3 Extension") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = customSourceUrl,
                        onValueChange = { customSourceUrl = it },
                        label = { Text("Trusted HTTPS source URL") },
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = customManifestText,
                        onValueChange = { customManifestText = it },
                        label = { Text("manifest.json (Manifest V3)") },
                        minLines = 5,
                        maxLines = 8
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    scope.launch {
                        extensionInstaller.prepareInstallPreview(
                            manifestJson = customManifestText,
                            sourceUrl = customSourceUrl,
                            verifiedSignature = false
                        ).onSuccess { (m, r) ->
                            showCustomDialog = false
                            pendingInstall = PendingExtensionInstall(
                                id = null,
                                sourceUrl = customSourceUrl,
                                verifiedSignature = false,
                                manifestJson = customManifestText,
                                manifest = m,
                                report = r
                            )
                        }.onFailure {
                            onShowMessage(it.localizedMessage ?: "Invalid MV3 manifest")
                        }
                    }
                }) { Text("Validate") }
            },
            dismissButton = {
                TextButton(onClick = { showCustomDialog = false }) { Text("Cancel") }
            }
        )
    }

    // Extension Details & Permission Auditing Dialog
    inspectedExtension?.let { ext ->
        val perms = allPermissions.filter { it.extensionId == ext.id }
        AlertDialog(
            onDismissRequest = { inspectedExtension = null },
            title = { Text(ext.name) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("SHA-256: ${ext.packageSha256.take(24)}...", style = MaterialTheme.typography.labelSmall)
                    Text("Source: ${ext.sourceUrl}", style = MaterialTheme.typography.bodySmall)
                    HorizontalDivider()
                    if (perms.isEmpty()) {
                        Text("No permissions requested.", style = MaterialTheme.typography.bodyMedium)
                    } else {
                        perms.forEach { perm ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = if (perm.isSupported) perm.permissionName else "${perm.permissionName} (Unsupported)",
                                    style = MaterialTheme.typography.bodyMedium
                                )
                                Switch(
                                    checked = perm.granted,
                                    enabled = perm.isSupported,
                                    onCheckedChange = { granted ->
                                        if (granted) ensureNotificationPermissionIfNeeded(setOf(perm.permissionName))
                                        scope.launch {
                                            extensionDao.setPermissionGranted(
                                                permissionId = perm.id,
                                                granted = granted,
                                                updatedAt = System.currentTimeMillis()
                                            )
                                            extensionRuntime.refreshCache()
                                        }
                                    }
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { inspectedExtension = null }) { Text("Done") }
            }
        )
    }

    // Sandboxed Popup / Options Host (serves unpacked CWS HTML/CSS/JS over isolated virtual origin)
    hostedHtmlModal?.let { modal ->
        AlertDialog(
            onDismissRequest = { hostedHtmlModal = null },
            title = { Text(modal.title) },
            text = {
                AndroidView(
                    factory = { ctx ->
                        WebView(ctx).apply {
                            settings.allowFileAccess = false
                            settings.allowContentAccess = false
                            settings.useWideViewPort = true
                            settings.loadWithOverviewMode = true
                            val virtualUrl = modal.virtualPageUrl
                            if (virtualUrl != null) {
                                settings.javaScriptEnabled = true
                                settings.domStorageEnabled = true
                                extensionRuntime.backgroundHost?.attachBridgeToUiWebView(this, modal.extension)
                                webViewClient = object : WebViewClient() {
                                    override fun shouldInterceptRequest(
                                        view: WebView?,
                                        request: WebResourceRequest?
                                    ): WebResourceResponse? {
                                        val reqUrl = request?.url?.toString() ?: return null
                                        val host = request.url?.host
                                        if (host.equals(ExtensionRuntime.EXTENSION_VIRTUAL_HOST, ignoreCase = true)) {
                                            return extensionRuntime.interceptExtensionAssetRequest(modal.extension, reqUrl)
                                        }
                                        val scheme = request.url?.scheme?.lowercase().orEmpty()
                                        if (scheme == "https" && SafeBrowsingPolicy.evaluateUrl(reqUrl, true).isSafe) {
                                            return null
                                        }
                                        return WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))
                                    }

                                    override fun shouldOverrideUrlLoading(
                                        view: WebView?,
                                        request: WebResourceRequest?
                                    ): Boolean {
                                        val reqUrl = request?.url?.toString().orEmpty()
                                        val host = request?.url?.host
                                        if (host.equals(ExtensionRuntime.EXTENSION_VIRTUAL_HOST, ignoreCase = true)) {
                                            return false
                                        }
                                        if (reqUrl.startsWith("https://", ignoreCase = true)) {
                                            hostedHtmlModal = null
                                            onOpenBrowserUrl(reqUrl)
                                        }
                                        return true
                                    }
                                }
                                loadUrl(virtualUrl)
                            } else {
                                settings.javaScriptEnabled = false
                                loadDataWithBaseURL(null, modal.fallbackHtml.orEmpty(), "text/html", "utf-8", null)
                            }
                        }
                    },
                    onRelease = { wv ->
                        extensionRuntime.backgroundHost?.detachUiWebView(modal.extension.id, wv)
                        wv.stopLoading()
                        wv.destroy()
                    },
                    modifier = Modifier.fillMaxWidth().height(380.dp)
                )
            },
            confirmButton = {
                TextButton(onClick = { hostedHtmlModal = null }) { Text("Close") }
            }
        )
    }
}
