package com.example.features.home

import android.app.Activity
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.ContentPasteGo
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Tab
import androidx.compose.material.icons.filled.VpnKey
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.core.common.TimeUtils
import com.example.core.common.UrlUtils
import com.example.core.database.BrowserHistory
import com.example.core.database.SearchEngine
import com.example.core.designsystem.MintAccent
import com.example.core.designsystem.NBrowserLogoMark
import com.example.core.designsystem.PrivateAccent
import com.example.core.designsystem.SectionHeader
import com.example.core.designsystem.SecureGreen
import com.example.core.designsystem.StatusPill
import com.example.core.extensions.ActiveExtensionProxy
import com.example.data.repository.QuickShortcut
import com.example.data.repository.QuickShortcutsStore

private data class HomeHubTile(
    val label: String,
    val icon: ImageVector,
    val testTag: String,
    val accentTint: Color? = null,
    val onClick: () -> Unit
)

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun HomeScreen(
    selectedEngine: SearchEngine?,
    availableEngines: List<SearchEngine> = emptyList(),
    topSites: List<BrowserHistory>,
    recentHistory: List<BrowserHistory>,
    openTabCount: Int,
    suggestions: List<String>,
    shortcuts: List<QuickShortcut> = QuickShortcutsStore.DEFAULT_SHORTCUTS,
    activeExtensionCount: Int = 0,
    blockedTrackersCount: Int = 0,
    activeExtensionProxy: ActiveExtensionProxy? = null,
    onQueryChanged: (String) -> Unit,
    onNavigateUrl: (String) -> Unit,
    onSelectSearchEngine: (String) -> Unit = {},
    onAddShortcut: (title: String, url: String) -> Unit = { _, _ -> },
    onRemoveShortcut: (url: String) -> Unit = {},
    onOpenTabs: () -> Unit,
    onOpenBookmarks: () -> Unit,
    onOpenHistory: () -> Unit,
    onOpenDownloads: () -> Unit,
    onOpenExtensions: () -> Unit,
    onOpenPrivacy: () -> Unit,
    onOpenPasswords: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenAiAssistant: () -> Unit,
    onOpenQrScanner: () -> Unit,
    onNewPrivateTab: () -> Unit,
    onShowMessage: (String) -> Unit
) {
    val context = LocalContext.current
    var searchQuery by remember { mutableStateOf("") }
    var showEngineMenu by remember { mutableStateOf(false) }
    var showAddShortcutDialog by remember { mutableStateOf(false) }
    var shortcutToRemove by remember { mutableStateOf<QuickShortcut?>(null) }
    var newShortcutTitle by remember { mutableStateOf("") }
    var newShortcutUrl by remember { mutableStateOf("") }

    var clipboardCandidate by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) {
        clipboardCandidate = runCatching {
            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            cm?.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString()?.trim()
                ?.takeIf { it.isNotBlank() && it.length <= 240 }
        }.getOrNull()
    }

    val voiceLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val spoken = result.data
                ?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
                ?.firstOrNull()
            if (!spoken.isNullOrBlank()) {
                searchQuery = spoken
                onNavigateUrl(spoken)
            }
        }
    }

    val primaryColor = MaterialTheme.colorScheme.primary
    val hubTiles = remember(
        onOpenBookmarks, onOpenDownloads, onOpenExtensions, onOpenHistory,
        onOpenPrivacy, onOpenPasswords, onOpenSettings, onOpenAiAssistant, primaryColor
    ) {
        listOf(
            HomeHubTile("Bookmarks", Icons.Default.Bookmark, "home_bookmarks_btn", primaryColor, onOpenBookmarks),
            HomeHubTile("Downloads", Icons.Default.Download, "home_downloads_btn", primaryColor, onOpenDownloads),
            HomeHubTile("Extensions", Icons.Default.Extension, "home_extensions_btn", MintAccent, onOpenExtensions),
            HomeHubTile("History", Icons.Default.History, "home_history_btn", primaryColor, onOpenHistory),
            HomeHubTile("Passwords", Icons.Default.Key, "home_passwords_btn", primaryColor, onOpenPasswords),
            HomeHubTile("Privacy", Icons.Default.Shield, "home_privacy_btn", SecureGreen, onOpenPrivacy),
            HomeHubTile("N Assistant", Icons.Default.AutoAwesome, "home_ai_btn", MintAccent, onOpenAiAssistant),
            HomeHubTile("Settings", Icons.Default.Settings, "home_settings_btn", primaryColor, onOpenSettings)
        )
    }

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        containerColor = MaterialTheme.colorScheme.background
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .drawBehind {
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(primaryColor.copy(alpha = 0.14f), Color.Transparent),
                            center = Offset(size.width * 0.18f, size.height * 0.08f),
                            radius = size.width * 0.72f
                        ),
                        radius = size.width * 0.72f,
                        center = Offset(size.width * 0.18f, size.height * 0.08f)
                    )
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(MintAccent.copy(alpha = 0.12f), Color.Transparent),
                            center = Offset(size.width * 0.88f, size.height * 0.16f),
                            radius = size.width * 0.56f
                        ),
                        radius = size.width * 0.56f,
                        center = Offset(size.width * 0.88f, size.height * 0.16f)
                    )
                },
            contentAlignment = Alignment.TopCenter
        ) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 680.dp)
                    .navigationBarsPadding()
                    .testTag("home_lazy_column"),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 40.dp, bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp)
            ) {
                // Header Brand + Tab Pill + Private Tab Trigger
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            NBrowserLogoMark(size = 44.dp)
                            Spacer(modifier = Modifier.width(12.dp))
                            Column {
                                Text(
                                    text = stringResource(R.string.app_name),
                                    style = MaterialTheme.typography.titleLarge,
                                    color = MaterialTheme.colorScheme.onBackground
                                )
                                Text(
                                    text = selectedEngine?.let { "Search: ${it.name}" } ?: "Private & Extension-Ready",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Surface(
                                onClick = onNewPrivateTab,
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.surface,
                                border = BorderStroke(1.dp, PrivateAccent.copy(alpha = 0.35f)),
                                modifier = Modifier.testTag("home_private_tab_btn")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.VisibilityOff,
                                        contentDescription = stringResource(R.string.new_private_tab),
                                        tint = PrivateAccent,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Private", style = MaterialTheme.typography.labelMedium)
                                }
                            }
                            Surface(
                                onClick = onOpenTabs,
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.primaryContainer,
                                modifier = Modifier.testTag("home_tabs_btn")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Tab,
                                        contentDescription = stringResource(R.string.tabs),
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = openTabCount.toString(),
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                        }
                    }
                }

                // Visual Hero Banner + Live Privacy/Extension Telemetry Strip
                item {
                    Card(
                        shape = MaterialTheme.shapes.large,
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)),
                        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
                    ) {
                        Column {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(114.dp)
                            ) {
                                Image(
                                    painter = painterResource(id = R.drawable.img_home_hero),
                                    contentDescription = "N Browser abstract wave header",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .background(
                                            Brush.verticalGradient(
                                                colors = listOf(
                                                    Color.Transparent,
                                                    MaterialTheme.colorScheme.surface.copy(alpha = 0.90f)
                                                )
                                            )
                                        )
                                )
                                Column(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .padding(16.dp),
                                    verticalArrangement = Arrangement.SpaceBetween
                                ) {
                                    StatusPill(
                                        label = stringResource(R.string.engine_prototype_badge),
                                        containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
                                        contentColor = MaterialTheme.colorScheme.primary,
                                        icon = Icons.Default.Lock
                                    )
                                    Text(
                                        text = stringResource(R.string.tagline),
                                        style = MaterialTheme.typography.titleMedium,
                                        color = MaterialTheme.colorScheme.onBackground
                                    )
                                }
                            }

                            // Shield & Runtime Telemetry Pills
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                item {
                                    StatusPill(
                                        label = if (blockedTrackersCount > 0) "$blockedTrackersCount trackers blocked" else "Shield Active",
                                        containerColor = SecureGreen.copy(alpha = 0.12f),
                                        contentColor = SecureGreen,
                                        icon = Icons.Default.Shield,
                                        modifier = Modifier.clickable(onClick = onOpenPrivacy)
                                    )
                                }
                                item {
                                    StatusPill(
                                        label = if (activeExtensionCount > 0) "$activeExtensionCount MV3 Active" else "CRX3 Ready",
                                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                                        contentColor = MaterialTheme.colorScheme.primary,
                                        icon = Icons.Default.Extension,
                                        modifier = Modifier.clickable(onClick = onOpenExtensions)
                                    )
                                }
                                if (activeExtensionProxy != null) {
                                    item {
                                        StatusPill(
                                            label = "Proxy Connected",
                                            containerColor = MintAccent.copy(alpha = 0.16f),
                                            contentColor = MintAccent,
                                            icon = Icons.Default.VpnKey,
                                            modifier = Modifier.clickable(onClick = onOpenExtensions)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // Omnibox Search Bar + Search Engine Switcher + Paste & Go
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = searchQuery,
                            onValueChange = {
                                searchQuery = it
                                onQueryChanged(it)
                            },
                            placeholder = {
                                Text(stringResource(R.string.search_or_enter_url))
                            },
                            leadingIcon = {
                                Box {
                                    Row(
                                        modifier = Modifier
                                            .padding(start = 8.dp)
                                            .clip(CircleShape)
                                            .clickable(enabled = availableEngines.isNotEmpty()) {
                                                showEngineMenu = true
                                            }
                                            .padding(horizontal = 8.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(
                                            Icons.Default.Search,
                                            contentDescription = "Search engine",
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        if (availableEngines.isNotEmpty()) {
                                            Icon(
                                                Icons.Default.KeyboardArrowDown,
                                                contentDescription = "Switch search engine",
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.size(16.dp)
                                            )
                                        }
                                    }
                                    DropdownMenu(
                                        expanded = showEngineMenu,
                                        onDismissRequest = { showEngineMenu = false }
                                    ) {
                                        availableEngines.forEach { engine ->
                                            DropdownMenuItem(
                                                text = {
                                                    Text(
                                                        text = if (engine.isSelected) "${engine.name} (Active)" else engine.name,
                                                        fontWeight = if (engine.isSelected) FontWeight.SemiBold else FontWeight.Normal
                                                    )
                                                },
                                                onClick = {
                                                    showEngineMenu = false
                                                    onSelectSearchEngine(engine.id)
                                                }
                                            )
                                        }
                                    }
                                }
                            },
                            trailingIcon = {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    IconButton(
                                        onClick = {
                                            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                                                putExtra(
                                                    RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                                                    RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
                                                )
                                                putExtra(RecognizerIntent.EXTRA_PROMPT, "Speak to search in N Browser")
                                            }
                                            runCatching { voiceLauncher.launch(intent) }
                                                .onFailure {
                                                    onShowMessage("Voice search recognizer unavailable on this device.")
                                                }
                                        },
                                        modifier = Modifier.testTag("home_voice_search_btn")
                                    ) {
                                        Icon(
                                            Icons.Default.Mic,
                                            contentDescription = stringResource(R.string.voice_search)
                                        )
                                    }
                                    IconButton(
                                        onClick = onOpenQrScanner,
                                        modifier = Modifier.testTag("home_qr_scan_btn")
                                    ) {
                                        Icon(
                                            Icons.Default.QrCodeScanner,
                                            contentDescription = stringResource(R.string.scan_qr)
                                        )
                                    }
                                    if (searchQuery.isNotBlank()) {
                                        IconButton(
                                            onClick = { onNavigateUrl(searchQuery) },
                                            modifier = Modifier.testTag("home_search_go_btn")
                                        ) {
                                            Icon(
                                                Icons.AutoMirrored.Filled.ArrowForward,
                                                contentDescription = "Go",
                                                tint = MaterialTheme.colorScheme.primary
                                            )
                                        }
                                    }
                                }
                            },
                            singleLine = true,
                            shape = RoundedCornerShape(28.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedContainerColor = MaterialTheme.colorScheme.surface,
                                unfocusedContainerColor = MaterialTheme.colorScheme.surface,
                                focusedBorderColor = MaterialTheme.colorScheme.primary,
                                unfocusedBorderColor = MaterialTheme.colorScheme.outline
                            ),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                            keyboardActions = KeyboardActions(
                                onGo = {
                                    if (searchQuery.isNotBlank()) onNavigateUrl(searchQuery)
                                }
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("home_omnibox_input")
                        )

                        if (clipboardCandidate != null && searchQuery.isBlank()) {
                            AssistChip(
                                onClick = { onNavigateUrl(clipboardCandidate!!) },
                                leadingIcon = {
                                    Icon(
                                        Icons.Default.ContentPasteGo,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                },
                                label = {
                                    Text(
                                        text = "Paste & Go: ${clipboardCandidate!!}",
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                },
                                colors = AssistChipDefaults.assistChipColors(
                                    containerColor = MaterialTheme.colorScheme.surface
                                ),
                                modifier = Modifier.testTag("home_paste_go_chip")
                            )
                        }

                        if (suggestions.isNotEmpty() && searchQuery.isNotBlank()) {
                            Card(
                                shape = MaterialTheme.shapes.medium,
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                                elevation = CardDefaults.cardElevation(defaultElevation = 3.dp)
                            ) {
                                Column {
                                    suggestions.forEach { item ->
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clickable { onNavigateUrl(item) }
                                                .padding(horizontal = 16.dp, vertical = 12.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Icon(
                                                Icons.Default.Search,
                                                contentDescription = null,
                                                modifier = Modifier.size(16.dp),
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                            Spacer(modifier = Modifier.width(12.dp))
                                            Text(item, style = MaterialTheme.typography.bodyMedium)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // Customizable Speed Dial Shortcuts
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        SectionHeader(
                            title = "Speed Dial",
                            actionLabel = "Add",
                            onAction = {
                                newShortcutTitle = ""
                                newShortcutUrl = ""
                                showAddShortcutDialog = true
                            }
                        )
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            items(shortcuts, key = { it.url }) { shortcut ->
                                Surface(
                                    shape = MaterialTheme.shapes.medium,
                                    color = MaterialTheme.colorScheme.surface,
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)),
                                    tonalElevation = 1.dp,
                                    modifier = Modifier
                                        .width(88.dp)
                                        .clip(MaterialTheme.shapes.medium)
                                        .combinedClickable(
                                            onClick = { onNavigateUrl(shortcut.url) },
                                            onLongClick = { shortcutToRemove = shortcut }
                                        )
                                        .testTag("shortcut_${shortcut.badge}")
                                ) {
                                    Column(
                                        modifier = Modifier.padding(12.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally
                                    ) {
                                        Surface(
                                            shape = CircleShape,
                                            color = MaterialTheme.colorScheme.primaryContainer,
                                            modifier = Modifier.size(40.dp)
                                        ) {
                                            Box(contentAlignment = Alignment.Center) {
                                                Text(
                                                    text = shortcut.badge,
                                                    style = MaterialTheme.typography.labelLarge,
                                                    color = MaterialTheme.colorScheme.primary
                                                )
                                            }
                                        }
                                        Spacer(modifier = Modifier.height(8.dp))
                                        Text(
                                            text = shortcut.title,
                                            style = MaterialTheme.typography.labelMedium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                            item(key = "add_shortcut_tile") {
                                Surface(
                                    onClick = {
                                        newShortcutTitle = ""
                                        newShortcutUrl = ""
                                        showAddShortcutDialog = true
                                    },
                                    shape = MaterialTheme.shapes.medium,
                                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                                    modifier = Modifier
                                        .width(84.dp)
                                        .testTag("home_add_shortcut_btn")
                                ) {
                                    Column(
                                        modifier = Modifier.padding(12.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally
                                    ) {
                                        Surface(
                                            shape = CircleShape,
                                            color = MaterialTheme.colorScheme.surface,
                                            modifier = Modifier.size(40.dp)
                                        ) {
                                            Box(contentAlignment = Alignment.Center) {
                                                Icon(
                                                    Icons.Default.Add,
                                                    contentDescription = "Add shortcut",
                                                    tint = MaterialTheme.colorScheme.primary
                                                )
                                            }
                                        }
                                        Spacer(modifier = Modifier.height(8.dp))
                                        Text(
                                            text = "Add",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // Browser Tools & Destinations Grid
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        SectionHeader(title = "Browser Hub")
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            hubTiles.chunked(4).forEach { rowItems ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    rowItems.forEach { tile ->
                                        val tint = tile.accentTint ?: MaterialTheme.colorScheme.primary
                                        Surface(
                                            onClick = tile.onClick,
                                            shape = MaterialTheme.shapes.medium,
                                            color = MaterialTheme.colorScheme.surface,
                                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)),
                                            tonalElevation = 1.dp,
                                            modifier = Modifier
                                                .weight(1f)
                                                .testTag(tile.testTag)
                                        ) {
                                            Column(
                                                modifier = Modifier.padding(vertical = 12.dp, horizontal = 6.dp),
                                                horizontalAlignment = Alignment.CenterHorizontally
                                            ) {
                                                Surface(
                                                    shape = CircleShape,
                                                    color = tint.copy(alpha = 0.12f),
                                                    modifier = Modifier.size(38.dp)
                                                ) {
                                                    Box(contentAlignment = Alignment.Center) {
                                                        Icon(
                                                            imageVector = tile.icon,
                                                            contentDescription = tile.label,
                                                            tint = tint,
                                                            modifier = Modifier.size(20.dp)
                                                        )
                                                    }
                                                }
                                                Spacer(modifier = Modifier.height(7.dp))
                                                Text(
                                                    text = tile.label,
                                                    style = MaterialTheme.typography.labelMedium,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // Frequently Visited Websites
                if (topSites.isNotEmpty()) {
                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            SectionHeader(title = "Frequently Visited")
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                items(topSites, key = { it.url }) { site ->
                                    Surface(
                                        onClick = { onNavigateUrl(site.url) },
                                        shape = MaterialTheme.shapes.medium,
                                        color = MaterialTheme.colorScheme.surface,
                                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)),
                                        tonalElevation = 1.dp,
                                        modifier = Modifier.width(156.dp)
                                    ) {
                                        Column(modifier = Modifier.padding(12.dp)) {
                                            Icon(
                                                Icons.Default.Public,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.secondary,
                                                modifier = Modifier.size(18.dp)
                                            )
                                            Spacer(modifier = Modifier.height(6.dp))
                                            Text(
                                                text = site.title,
                                                style = MaterialTheme.typography.labelLarge,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Text(
                                                text = UrlUtils.extractHost(site.url),
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // Recent Browsing
                if (recentHistory.isNotEmpty()) {
                    item {
                        SectionHeader(
                            title = "Recent Browsing",
                            actionLabel = "All history",
                            onAction = onOpenHistory
                        )
                    }
                    items(recentHistory.take(5), key = { it.id }) { entry ->
                        Surface(
                            onClick = { onNavigateUrl(entry.url) },
                            shape = MaterialTheme.shapes.medium,
                            color = MaterialTheme.colorScheme.surface,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    Icons.Default.History,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = entry.title,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = UrlUtils.extractHost(entry.url),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Text(
                                    text = TimeUtils.formatTime(entry.visitedAtMillis),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showAddShortcutDialog) {
        AlertDialog(
            onDismissRequest = { showAddShortcutDialog = false },
            title = { Text("Add Speed Dial Shortcut") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = newShortcutTitle,
                        onValueChange = { newShortcutTitle = it },
                        label = { Text("Site name (e.g. YouTube)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = newShortcutUrl,
                        onValueChange = { newShortcutUrl = it },
                        label = { Text("Website URL (e.g. https://youtube.com)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onAddShortcut(newShortcutTitle, newShortcutUrl)
                        showAddShortcutDialog = false
                    },
                    enabled = newShortcutUrl.isNotBlank()
                ) { Text("Pin") }
            },
            dismissButton = {
                TextButton(onClick = { showAddShortcutDialog = false }) { Text("Cancel") }
            }
        )
    }

    shortcutToRemove?.let { target ->
        AlertDialog(
            onDismissRequest = { shortcutToRemove = null },
            title = { Text("Remove ${target.title}?") },
            text = { Text("Remove ${target.url} from your Home Speed Dial?") },
            confirmButton = {
                Button(onClick = {
                    onRemoveShortcut(target.url)
                    shortcutToRemove = null
                }) { Text("Remove") }
            },
            dismissButton = {
                TextButton(onClick = { shortcutToRemove = null }) { Text("Cancel") }
            }
        )
    }
}
