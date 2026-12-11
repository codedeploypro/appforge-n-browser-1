package com.example.features.settings

import android.app.role.RoleManager
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.BuildConfig
import com.example.R
import com.example.core.browser.engine.ChromiumEngineContract
import com.example.core.common.NBrowserAppContainer
import com.example.core.database.BrowserSettings
import com.example.core.database.SearchEngine
import com.example.core.designsystem.AppThemeMode
import com.example.core.designsystem.DangerRed
import com.example.core.designsystem.SecureGreen
import com.example.data.firebase.GoogleSignInButton
import com.example.data.firebase.authStateFlow
import com.example.data.firebase.signOutGoogleAccount
import com.example.features.sync.CloudSyncViewModel
import com.example.features.sync.SyncProfileUiState
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    settings: BrowserSettings,
    searchEngines: List<SearchEngine>,
    appContainer: NBrowserAppContainer,
    onNavigateBack: () -> Unit,
    onOpenPrivacy: () -> Unit,
    onShowMessage: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }
    val currentUser by remember { Firebase.auth.authStateFlow() }
        .collectAsStateWithLifecycle(initialValue = Firebase.auth.currentUser)

    var showCustomEngineDialog by remember { mutableStateOf(false) }
    var customEngineName by remember { mutableStateOf("") }
    var customEngineTemplate by remember { mutableStateOf("https://example.com/search?q={query}") }
    var showHomepageDialog by remember { mutableStateOf(false) }
    var homepageInput by remember(settings.homepageUrl) { mutableStateOf(settings.homepageUrl) }

    val roleLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { }

    val engineDiagnostic = remember(context) { ChromiumEngineContract.buildRuntimeDiagnostic(context) }

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            TopAppBar(
                title = { Text("Settings") },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .navigationBarsPadding(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Optional User-Controlled Firebase Account & Cloud Sync
            item {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = if (currentUser != null) Icons.Default.CloudDone else Icons.Default.CloudOff,
                                contentDescription = null,
                                tint = if (currentUser != null) SecureGreen else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Optional Cloud Sync", style = MaterialTheme.typography.titleMedium)
                        }
                        Text(
                            text = stringResource(R.string.cloud_sync_opt_in_notice),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        val user = currentUser
                        if (user == null) {
                            GoogleSignInButton(
                                onAuthSuccess = { onShowMessage("Signed in to optional cloud sync") },
                                onAuthError = { msg -> onShowMessage(msg) },
                                modifier = Modifier.fillMaxWidth()
                            )
                        } else {
                            key(user.uid) {
                                AuthenticatedCloudSyncPanel(
                                    currentUserId = user.uid,
                                    displayName = user.displayName ?: "N Browser User",
                                    email = user.email,
                                    appContainer = appContainer,
                                    onSignOut = {
                                        signOutGoogleAccount(credentialManager, scope) {
                                            onShowMessage("Signed out")
                                        }
                                    },
                                    onShowMessage = onShowMessage
                                )
                            }
                        }
                    }
                }
            }

            // Search Engine
            item {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Default Search Engine", style = MaterialTheme.typography.titleMedium)
                            TextButton(
                                onClick = { showCustomEngineDialog = true },
                                modifier = Modifier.testTag("settings_add_search_engine_btn")
                            ) {
                                Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Custom")
                            }
                        }
                        searchEngines.forEach { engine ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                RadioButton(
                                    selected = engine.isSelected,
                                    onClick = {
                                        scope.launch { appContainer.searchEngineRepository.selectEngine(engine.id) }
                                    }
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(engine.name, style = MaterialTheme.typography.bodyLarge)
                                    Text(
                                        text = engine.queryUrlTemplate,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                if (engine.isCustom) {
                                    IconButton(onClick = {
                                        scope.launch { appContainer.searchEngineRepository.deleteCustomEngine(engine.id) }
                                    }) {
                                        Icon(Icons.Default.Delete, contentDescription = "Delete custom engine", tint = DangerRed)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Appearance & Accessibility
            item {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text("Appearance & Accessibility", style = MaterialTheme.typography.titleMedium)
                        Text("Theme", style = MaterialTheme.typography.labelLarge)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            AppThemeMode.entries.forEach { mode ->
                                FilterChip(
                                    selected = AppThemeMode.fromRaw(settings.themeMode) == mode,
                                    onClick = {
                                        scope.launch {
                                            appContainer.settingsRepository.updateSettings { it.copy(themeMode = mode.name) }
                                        }
                                    },
                                    label = { Text(mode.name.lowercase().replaceFirstChar { it.uppercase() }) },
                                    modifier = Modifier.testTag("settings_theme_${mode.name.lowercase()}")
                                )
                            }
                        }
                        Text("Web Text Scaling: ${settings.textZoomPercent}%", style = MaterialTheme.typography.labelLarge)
                        Slider(
                            value = settings.textZoomPercent.toFloat(),
                            onValueChange = { value ->
                                val stepped = ((value / 10f).roundToInt() * 10).coerceIn(50, 200)
                                scope.launch {
                                    appContainer.settingsRepository.updateSettings { it.copy(textZoomPercent = stepped) }
                                }
                            },
                            valueRange = 50f..200f
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Desktop Mode by Default", style = MaterialTheme.typography.bodyLarge)
                                Text("Request desktop layout on new tabs", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Switch(
                                checked = settings.desktopModeDefault,
                                onCheckedChange = { checked ->
                                    scope.launch {
                                        appContainer.settingsRepository.updateSettings { it.copy(desktopModeDefault = checked) }
                                    }
                                }
                            )
                        }
                    }
                }
            }

            // Browsing, Homepage & Downloads
            item {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("General & Downloads", style = MaterialTheme.typography.titleMedium)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Homepage", style = MaterialTheme.typography.bodyLarge)
                                Text(settings.homepageUrl, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            TextButton(onClick = { showHomepageDialog = true }) { Text("Edit") }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Ask Before Downloading", style = MaterialTheme.typography.bodyLarge)
                                Text("Confirm destination before saving files", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Switch(
                                checked = settings.askBeforeDownload,
                                onCheckedChange = { checked ->
                                    scope.launch {
                                        appContainer.settingsRepository.updateSettings { it.copy(askBeforeDownload = checked) }
                                    }
                                }
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Wi-Fi Only Downloads", style = MaterialTheme.typography.bodyLarge)
                                Text("Prefer unmetered networks for large files", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Switch(
                                checked = settings.wifiOnlyDownloads,
                                onCheckedChange = { checked ->
                                    scope.launch {
                                        appContainer.settingsRepository.updateSettings { it.copy(wifiOnlyDownloads = checked) }
                                    }
                                }
                            )
                        }

                        HorizontalDivider()
                        OutlinedButton(
                            onClick = onOpenPrivacy,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Privacy, Security & Site Permissions")
                        }
                        OutlinedButton(
                            onClick = {
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                                    val rm = context.getSystemService(RoleManager::class.java)
                                    if (rm != null && rm.isRoleAvailable(RoleManager.ROLE_BROWSER) && !rm.isRoleHeld(RoleManager.ROLE_BROWSER)) {
                                        roleLauncher.launch(rm.createRequestRoleIntent(RoleManager.ROLE_BROWSER))
                                        return@OutlinedButton
                                    }
                                }
                                runCatching {
                                    context.startActivity(Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS))
                                }.onFailure {
                                    onShowMessage("Open Android Settings -> Default apps to set N Browser.")
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Default.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Set N Browser as Default Browser")
                        }
                    }
                }
            }

            // About N Browser & Engine Transparency
            item {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Info, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("About N Browser", style = MaterialTheme.typography.titleMedium)
                        }
                        Text("Version ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})", style = MaterialTheme.typography.bodyMedium)
                        Text("Application ID: ${BuildConfig.APPLICATION_ID}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text("Active Engine: $engineDiagnostic", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
                        Text(
                            text = "License: ${ChromiumEngineContract.LICENSE_SPDX}. WebView adapter is transparently labeled as a prototype adapter alongside the Chromium native C++/JNI integration layer.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }

    if (showCustomEngineDialog) {
        AlertDialog(
            onDismissRequest = { showCustomEngineDialog = false },
            title = { Text("Add Custom Search Engine") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = customEngineName,
                        onValueChange = { customEngineName = it },
                        label = { Text("Engine name") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = customEngineTemplate,
                        onValueChange = { customEngineTemplate = it },
                        label = { Text("HTTPS template with {query}") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    scope.launch {
                        appContainer.searchEngineRepository.addCustomEngine(customEngineName, customEngineTemplate)
                            .onSuccess {
                                showCustomEngineDialog = false
                                customEngineName = ""
                                onShowMessage("Custom search engine saved")
                            }
                            .onFailure { onShowMessage(it.localizedMessage ?: "Invalid template") }
                    }
                }) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { showCustomEngineDialog = false }) { Text("Cancel") }
            }
        )
    }

    if (showHomepageDialog) {
        AlertDialog(
            onDismissRequest = { showHomepageDialog = false },
            title = { Text("Set Homepage") },
            text = {
                OutlinedTextField(
                    value = homepageInput,
                    onValueChange = { homepageInput = it },
                    label = { Text("Homepage URL or nbrowser://home") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(onClick = {
                    val target = homepageInput.trim().ifBlank { "nbrowser://home" }
                    scope.launch {
                        appContainer.settingsRepository.updateSettings { it.copy(homepageUrl = target) }
                        showHomepageDialog = false
                    }
                }) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { showHomepageDialog = false }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun AuthenticatedCloudSyncPanel(
    currentUserId: String,
    displayName: String,
    email: String?,
    appContainer: NBrowserAppContainer,
    onSignOut: () -> Unit,
    onShowMessage: (String) -> Unit
) {
    val syncViewModel: CloudSyncViewModel = viewModel(
        key = currentUserId,
        factory = viewModelFactory {
            initializer {
                CloudSyncViewModel(
                    currentUserId = currentUserId,
                    displayName = displayName,
                    email = email,
                    syncRepository = appContainer.firestoreSyncRepository,
                    bookmarkRepository = appContainer.bookmarkRepository,
                    historyRepository = appContainer.historyRepository,
                    settingsRepository = appContainer.settingsRepository
                )
            }
        }
    )

    val metadata by syncViewModel.localSyncMetadata.collectAsStateWithLifecycle()
    val cloudState by syncViewModel.cloudProfileState.collectAsStateWithLifecycle()
    val actionStatus by syncViewModel.actionStatus.collectAsStateWithLifecycle()

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = "Signed in as $displayName ${email?.let { "($it)" }.orEmpty()}",
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium
        )
        when (val s = cloudState) {
            is SyncProfileUiState.Error -> Text(s.message, style = MaterialTheme.typography.bodySmall, color = DangerRed)
            is SyncProfileUiState.Ready -> Text(metadata.lastSyncStatus, style = MaterialTheme.typography.bodySmall, color = SecureGreen)
            is SyncProfileUiState.Loading -> Text("Connecting to cloud sync...", style = MaterialTheme.typography.bodySmall)
        }

        SyncToggleRow("Sync Bookmarks", metadata.syncBookmarksEnabled) { enabled ->
            syncViewModel.updateSyncToggles(enabled, metadata.syncHistoryEnabled, metadata.syncSettingsEnabled)
        }
        SyncToggleRow("Sync Standard History", metadata.syncHistoryEnabled) { enabled ->
            syncViewModel.updateSyncToggles(metadata.syncBookmarksEnabled, enabled, metadata.syncSettingsEnabled)
        }
        SyncToggleRow("Sync Browser Preferences", metadata.syncSettingsEnabled) { enabled ->
            syncViewModel.updateSyncToggles(metadata.syncBookmarksEnabled, metadata.syncHistoryEnabled, enabled)
        }

        actionStatus.message?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            Button(
                onClick = { syncViewModel.syncSelectedNow() },
                enabled = !actionStatus.isSyncing,
                modifier = Modifier.weight(1f).testTag("sync_now_btn")
            ) {
                Icon(Icons.Default.Sync, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text(if (actionStatus.isSyncing) "Syncing..." else "Sync Now")
            }
            OutlinedButton(
                onClick = { syncViewModel.restoreSettingsFromCloud() },
                enabled = !actionStatus.isSyncing
            ) { Text("Restore") }
        }
        TextButton(
            onClick = {
                onSignOut()
                onShowMessage("Signed out of Cloud Sync")
            },
            modifier = Modifier.testTag("sign_out_btn")
        ) {
            Icon(Icons.AutoMirrored.Filled.Logout, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(modifier = Modifier.width(6.dp))
            Text("Sign out")
        }
    }
}

@Composable
private fun SyncToggleRow(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium)
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
