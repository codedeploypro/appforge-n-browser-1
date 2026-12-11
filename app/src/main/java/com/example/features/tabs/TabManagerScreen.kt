package com.example.features.tabs

import android.graphics.Bitmap
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.DesktopWindows
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.common.UrlUtils
import com.example.core.database.BrowserTab
import com.example.core.designsystem.EmptyStatePanel
import com.example.core.designsystem.PrivateAccent
import com.example.core.designsystem.PrivateSurface

private enum class TabFilter(val label: String) {
    ALL("All"),
    REGULAR("Standard"),
    PRIVATE("Private"),
    RECENTLY_CLOSED("Recently Closed")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TabManagerScreen(
    openTabs: List<BrowserTab>,
    recentlyClosedTabs: List<BrowserTab>,
    activeTabId: String,
    tabThumbnails: Map<String, Bitmap> = emptyMap(),
    onNavigateBack: () -> Unit,
    onSelectTab: (String) -> Unit,
    onNewTab: (Boolean) -> Unit,
    onCloseTab: (BrowserTab) -> Unit,
    onCloseAllRegularTabs: () -> Unit,
    onAssignGroup: (String, String) -> Unit,
    onRestoreClosedTab: (String) -> Unit
) {
    var selectedFilter by remember { mutableStateOf(TabFilter.ALL) }
    var searchQuery by remember { mutableStateOf("") }
    var groupEditTab by remember { mutableStateOf<BrowserTab?>(null) }
    var groupInput by remember { mutableStateOf("") }

    val visibleTabs = remember(openTabs, selectedFilter, searchQuery) {
        val byKind = when (selectedFilter) {
            TabFilter.ALL -> openTabs
            TabFilter.REGULAR -> openTabs.filter { !it.isPrivate }
            TabFilter.PRIVATE -> openTabs.filter { it.isPrivate }
            TabFilter.RECENTLY_CLOSED -> emptyList()
        }
        val q = searchQuery.trim()
        if (q.isEmpty()) byKind else {
            byKind.filter {
                it.title.contains(q, ignoreCase = true) ||
                    it.url.contains(q, ignoreCase = true) ||
                    it.groupName.contains(q, ignoreCase = true)
            }
        }
    }

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            TopAppBar(
                title = { Text("Tab Manager (${openTabs.size})") },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(
                        onClick = { onNewTab(true) },
                        modifier = Modifier.testTag("tabs_new_private_btn")
                    ) {
                        Icon(Icons.Outlined.VisibilityOff, contentDescription = "New private tab")
                    }
                    IconButton(
                        onClick = onCloseAllRegularTabs,
                        modifier = Modifier.testTag("tabs_close_all_btn")
                    ) {
                        Icon(Icons.Default.DeleteSweep, contentDescription = "Close all tabs")
                    }
                }
            )
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = { onNewTab(selectedFilter == TabFilter.PRIVATE) },
                modifier = Modifier.navigationBarsPadding().testTag("tabs_new_tab_fab")
            ) {
                Icon(Icons.Default.Add, contentDescription = "New tab")
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            // Instant Tab Search
            if (openTabs.size > 1 && selectedFilter != TabFilter.RECENTLY_CLOSED) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text("Search open tabs or groups") },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                    trailingIcon = {
                        if (searchQuery.isNotEmpty()) {
                            IconButton(onClick = { searchQuery = "" }) {
                                Icon(Icons.Default.Close, contentDescription = "Clear search")
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(24.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = MaterialTheme.colorScheme.surface,
                        unfocusedContainerColor = MaterialTheme.colorScheme.surface
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp)
                        .testTag("tabs_search_input")
                )
            }

            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(TabFilter.entries) { filter ->
                    FilterChip(
                        selected = selectedFilter == filter,
                        onClick = { selectedFilter = filter },
                        label = {
                            val count = when (filter) {
                                TabFilter.ALL -> openTabs.size
                                TabFilter.REGULAR -> openTabs.count { !it.isPrivate }
                                TabFilter.PRIVATE -> openTabs.count { it.isPrivate }
                                TabFilter.RECENTLY_CLOSED -> recentlyClosedTabs.size
                            }
                            Text("${filter.label} ($count)")
                        }
                    )
                }
            }

            if (selectedFilter == TabFilter.RECENTLY_CLOSED) {
                if (recentlyClosedTabs.isEmpty()) {
                    EmptyStatePanel(
                        icon = Icons.Default.History,
                        title = "No recently closed tabs",
                        subtitle = "Closed standard tabs can be restored here. Private tabs are never saved."
                    )
                } else {
                    LazyVerticalGrid(
                        columns = GridCells.Adaptive(minSize = 160.dp),
                        contentPadding = PaddingValues(16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        items(recentlyClosedTabs, key = { it.id }) { closed ->
                            Card(
                                onClick = { onRestoreClosedTab(closed.id) },
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                            ) {
                                Column(modifier = Modifier.padding(14.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(Icons.Default.Restore, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                        Text("Restore", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                                    }
                                    Spacer(modifier = Modifier.height(8.dp))
                                    Text(closed.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(UrlUtils.extractHost(closed.url), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                                }
                            }
                        }
                    }
                }
            } else if (visibleTabs.isEmpty()) {
                EmptyStatePanel(
                    icon = Icons.Default.Search,
                    title = "No matching tabs",
                    subtitle = "Try another keyword or clear your tab filter."
                )
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 164.dp),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 88.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(visibleTabs, key = { it.id }) { tab ->
                        val isActive = tab.id == activeTabId
                        val container = if (tab.isPrivate) PrivateSurface else MaterialTheme.colorScheme.surface
                        val contentColor = if (tab.isPrivate) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
                        val thumbnail = if (!tab.isPrivate) tabThumbnails[tab.id] else null

                        Card(
                            onClick = { onSelectTab(tab.id) },
                            colors = CardDefaults.cardColors(containerColor = container, contentColor = contentColor),
                            border = if (isActive) {
                                BorderStroke(2.dp, if (tab.isPrivate) PrivateAccent else MaterialTheme.colorScheme.primary)
                            } else {
                                BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f))
                            },
                            modifier = Modifier.testTag("tab_card_${tab.id}")
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                                        Icon(
                                            imageVector = if (tab.isPrivate) Icons.Outlined.VisibilityOff else Icons.Default.Public,
                                            contentDescription = null,
                                            tint = if (tab.isPrivate) PrivateAccent else MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            text = if (isActive) "${tab.groupName} • Active" else tab.groupName,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (isActive) {
                                                if (tab.isPrivate) PrivateAccent else MaterialTheme.colorScheme.primary
                                            } else contentColor.copy(alpha = 0.78f),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    IconButton(
                                        onClick = { onCloseTab(tab) },
                                        modifier = Modifier.size(32.dp).testTag("close_tab_${tab.id}")
                                    ) {
                                        Icon(Icons.Default.Close, contentDescription = "Close tab", modifier = Modifier.size(16.dp))
                                    }
                                }
                                Spacer(modifier = Modifier.height(8.dp))
                                Surface(
                                    shape = MaterialTheme.shapes.small,
                                    color = if (tab.isPrivate) PrivateAccent.copy(alpha = 0.14f) else MaterialTheme.colorScheme.surfaceVariant,
                                    modifier = Modifier.fillMaxWidth().height(92.dp)
                                ) {
                                    Box(modifier = Modifier.fillMaxSize()) {
                                        if (thumbnail != null) {
                                            Image(
                                                bitmap = thumbnail.asImageBitmap(),
                                                contentDescription = "${tab.title} preview",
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
                                                                Color.Black.copy(alpha = 0.72f)
                                                            )
                                                        )
                                                    )
                                            )
                                        }
                                        Column(
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .padding(10.dp),
                                            verticalArrangement = Arrangement.Bottom
                                        ) {
                                            val previewTextColor = if (thumbnail != null) Color.White else contentColor
                                            Text(
                                                text = tab.title.ifBlank { "New tab" },
                                                style = MaterialTheme.typography.bodyMedium,
                                                fontWeight = FontWeight.SemiBold,
                                                color = previewTextColor,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Text(
                                                text = UrlUtils.extractHost(tab.url),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = previewTextColor.copy(alpha = 0.8f),
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                }
                                Spacer(modifier = Modifier.height(8.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    if (!tab.isPrivate) {
                                        TextButton(
                                            onClick = {
                                                groupEditTab = tab
                                                groupInput = tab.groupName
                                            },
                                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp)
                                        ) {
                                            Icon(Icons.Default.FolderOpen, contentDescription = null, modifier = Modifier.size(14.dp))
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Text("Group", style = MaterialTheme.typography.labelSmall)
                                        }
                                    } else {
                                        Text("Incognito", style = MaterialTheme.typography.labelSmall, color = PrivateAccent)
                                    }
                                    if (tab.isDesktopMode) {
                                        Icon(Icons.Default.DesktopWindows, contentDescription = "Desktop mode", modifier = Modifier.size(14.dp))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    groupEditTab?.let { target ->
        AlertDialog(
            onDismissRequest = { groupEditTab = null },
            title = { Text("Assign Tab Group") },
            text = {
                OutlinedTextField(
                    value = groupInput,
                    onValueChange = { groupInput = it },
                    label = { Text("Group name") },
                    singleLine = true
                )
            },
            confirmButton = {
                Button(onClick = {
                    onAssignGroup(target.id, groupInput)
                    groupEditTab = null
                }) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { groupEditTab = null }) { Text("Cancel") }
            }
        )
    }
}
