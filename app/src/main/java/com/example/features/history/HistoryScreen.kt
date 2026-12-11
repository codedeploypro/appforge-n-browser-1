package com.example.features.history

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.common.TimeUtils
import com.example.core.common.UrlUtils
import com.example.core.database.BrowserHistory
import com.example.core.designsystem.DangerRed
import com.example.core.designsystem.EmptyStatePanel
import com.example.data.repository.HistoryRepository
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HistoryScreen(
    history: List<BrowserHistory>,
    historyRepository: HistoryRepository,
    onNavigateBack: () -> Unit,
    onOpenUrl: (String) -> Unit,
    onShowMessage: (String) -> Unit
) {
    val scope = rememberCoroutineScope()
    var searchQuery by remember { mutableStateOf("") }
    var showClearDialog by remember { mutableStateOf(false) }

    val groupedHistory = remember(history, searchQuery) {
        val q = searchQuery.trim()
        val filtered = if (q.isEmpty()) history else history.filter {
            it.title.contains(q, ignoreCase = true) || it.url.contains(q, ignoreCase = true)
        }
        filtered.groupBy { TimeUtils.dateBucket(it.visitedAtMillis) }
    }

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            TopAppBar(
                title = { Text("History") },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(
                        onClick = { showClearDialog = true },
                        modifier = Modifier.testTag("history_clear_btn")
                    ) {
                        Icon(Icons.Default.DeleteSweep, contentDescription = "Clear browsing history")
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text("Search browsing history") },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
            )

            Text(
                text = "Pages opened in Private Tabs are never written to history.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
            )

            if (groupedHistory.isEmpty()) {
                EmptyStatePanel(
                    icon = Icons.Default.History,
                    title = "No browsing history",
                    subtitle = "Visited standard webpages appear here grouped by date."
                )
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    groupedHistory.forEach { (bucket, entries) ->
                        item(key = "header_$bucket") {
                            Text(
                                text = bucket,
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(top = 6.dp, bottom = 2.dp)
                            )
                        }
                        items(entries, key = { it.id }) { entry ->
                            Card(
                                onClick = { onOpenUrl(entry.url) },
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(14.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = entry.title,
                                            style = MaterialTheme.typography.bodyLarge,
                                            fontWeight = FontWeight.Medium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = "${UrlUtils.extractHost(entry.url)} • ${TimeUtils.formatTime(entry.visitedAtMillis)}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    Spacer(modifier = Modifier.width(8.dp))
                                    IconButton(onClick = {
                                        scope.launch { historyRepository.deleteItem(entry.id) }
                                    }) {
                                        Icon(
                                            Icons.Default.Delete,
                                            contentDescription = "Delete history entry",
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showClearDialog) {
        AlertDialog(
            onDismissRequest = { showClearDialog = false },
            title = { Text("Clear Browsing History") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Choose the time range to remove from local browsing history:")
                    OutlinedButton(
                        onClick = {
                            showClearDialog = false
                            scope.launch {
                                historyRepository.clearRange(hoursBack = 1)
                                onShowMessage("Cleared last hour")
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Last 1 hour") }
                    OutlinedButton(
                        onClick = {
                            showClearDialog = false
                            scope.launch {
                                historyRepository.clearRange(hoursBack = 24)
                                onShowMessage("Cleared last 24 hours")
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Last 24 hours") }
                    OutlinedButton(
                        onClick = {
                            showClearDialog = false
                            scope.launch {
                                historyRepository.clearRange(hoursBack = 24 * 7)
                                onShowMessage("Cleared last 7 days")
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Last 7 days") }
                    Button(
                        onClick = {
                            showClearDialog = false
                            scope.launch {
                                historyRepository.clearRange(hoursBack = null)
                                onShowMessage("All history cleared")
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("All time", color = DangerRed.copy(alpha = 0.9f).let { MaterialTheme.colorScheme.onPrimary }) }
                }
            },
            confirmButton = {
                TextButton(onClick = { showClearDialog = false }) { Text("Cancel") }
            }
        )
    }
}
