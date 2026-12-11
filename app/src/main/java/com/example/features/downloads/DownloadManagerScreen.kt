package com.example.features.downloads

import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.common.TimeUtils
import com.example.core.database.DownloadItem
import com.example.core.database.DownloadStatus
import com.example.core.designsystem.DangerRed
import com.example.core.designsystem.EmptyStatePanel
import com.example.core.designsystem.MintAccent
import com.example.core.designsystem.SecureGreen
import com.example.core.designsystem.StatusPill
import com.example.core.designsystem.WarningAmber
import com.example.core.security.DownloadValidator
import com.example.data.repository.DownloadEngineManager

private enum class DownloadFilter(val label: String) {
    ALL("All"),
    ACTIVE("Active"),
    PAUSED("Paused"),
    COMPLETED("Completed"),
    FAILED("Failed")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DownloadManagerScreen(
    downloads: List<DownloadItem>,
    downloadManager: DownloadEngineManager,
    onNavigateBack: () -> Unit,
    onShowMessage: (String) -> Unit
) {
    val context = LocalContext.current
    var selectedFilter by remember { mutableStateOf(DownloadFilter.ALL) }
    var showNewDownloadDialog by remember { mutableStateOf(false) }
    var newDownloadUrl by remember { mutableStateOf("https://") }
    var newDownloadFilename by remember { mutableStateOf("") }

    val filtered = remember(downloads, selectedFilter) {
        when (selectedFilter) {
            DownloadFilter.ALL -> downloads
            DownloadFilter.ACTIVE -> downloads.filter {
                val st = DownloadStatus.fromRaw(it.status)
                st == DownloadStatus.QUEUED || st == DownloadStatus.RUNNING
            }
            DownloadFilter.PAUSED -> downloads.filter { DownloadStatus.fromRaw(it.status) == DownloadStatus.PAUSED }
            DownloadFilter.COMPLETED -> downloads.filter { DownloadStatus.fromRaw(it.status) == DownloadStatus.COMPLETED }
            DownloadFilter.FAILED -> downloads.filter {
                val st = DownloadStatus.fromRaw(it.status)
                st == DownloadStatus.FAILED || st == DownloadStatus.CANCELLED
            }
        }
    }

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            TopAppBar(
                title = { Text("Downloads (${downloads.size})") },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = { showNewDownloadDialog = true },
                modifier = Modifier
                    .navigationBarsPadding()
                    .testTag("downloads_add_btn")
            ) {
                Icon(Icons.Default.Add, contentDescription = "Download from URL")
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(DownloadFilter.entries) { filter ->
                    FilterChip(
                        selected = selectedFilter == filter,
                        onClick = { selectedFilter = filter },
                        label = { Text(filter.label) }
                    )
                }
            }

            if (filtered.isEmpty()) {
                EmptyStatePanel(
                    icon = Icons.Default.Download,
                    title = "No downloads in ${selectedFilter.label.lowercase()}",
                    subtitle = "Files downloaded from webpages or queued via HTTPS URL appear here with live speed and resume support.",
                    action = {
                        Button(onClick = { showNewDownloadDialog = true }) {
                            Text("Download by URL")
                        }
                    }
                )
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 92.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(filtered, key = { it.id }) { item ->
                        val status = DownloadStatus.fromRaw(item.status)
                        val isSuspicious = DownloadValidator.isPotentiallyDangerousFile(item.filename)
                        val progressFraction = if (item.totalBytes > 0L) {
                            (item.downloadedBytes.toFloat() / item.totalBytes.toFloat()).coerceIn(0f, 1f)
                        } else null

                        Card(
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            modifier = Modifier.testTag("download_card_${item.id}")
                        ) {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = item.filename,
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = item.url,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    Spacer(modifier = Modifier.width(8.dp))
                                    val (bg, fg, icon) = when (status) {
                                        DownloadStatus.COMPLETED -> Triple(SecureGreen.copy(alpha = 0.14f), SecureGreen, Icons.Default.CheckCircle)
                                        DownloadStatus.FAILED, DownloadStatus.CANCELLED -> Triple(DangerRed.copy(alpha = 0.14f), DangerRed, Icons.Default.ErrorOutline)
                                        DownloadStatus.PAUSED -> Triple(WarningAmber.copy(alpha = 0.14f), WarningAmber, Icons.Default.Pause)
                                        DownloadStatus.RUNNING, DownloadStatus.QUEUED -> Triple(MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.primary, Icons.Default.Download)
                                    }
                                    StatusPill(status.name, bg, fg, icon)
                                }

                                if (isSuspicious) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(
                                            Icons.Default.Warning,
                                            contentDescription = null,
                                            tint = WarningAmber,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            text = "Executable or archive file — verify source before opening.",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = WarningAmber
                                        )
                                    }
                                }

                                if (status == DownloadStatus.RUNNING || status == DownloadStatus.QUEUED || status == DownloadStatus.PAUSED) {
                                    if (progressFraction != null) {
                                        LinearProgressIndicator(
                                            progress = { progressFraction },
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(6.dp),
                                            color = if (status == DownloadStatus.PAUSED) WarningAmber else MintAccent
                                        )
                                    } else {
                                        LinearProgressIndicator(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(6.dp),
                                            color = MintAccent
                                        )
                                    }
                                }

                                val sizeSummary = buildString {
                                    append(TimeUtils.formatBytes(item.downloadedBytes))
                                    if (item.totalBytes > 0L) {
                                        append(" / ")
                                        append(TimeUtils.formatBytes(item.totalBytes))
                                    }
                                    if (status == DownloadStatus.RUNNING) {
                                        append(" • ")
                                        append(TimeUtils.formatSpeed(item.speedBytesPerSec))
                                        if (item.totalBytes > item.downloadedBytes && item.speedBytesPerSec > 0L) {
                                            append(" • ")
                                            append(TimeUtils.formatEta(item.totalBytes - item.downloadedBytes, item.speedBytesPerSec))
                                        }
                                    }
                                }
                                Text(
                                    text = sizeSummary,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )

                                if (!item.errorMessage.isNullOrBlank()) {
                                    Text(
                                        text = item.errorMessage,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = DangerRed
                                    )
                                }

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    when (status) {
                                        DownloadStatus.RUNNING, DownloadStatus.QUEUED -> {
                                            OutlinedButton(onClick = { downloadManager.pauseDownload(item.id) }) {
                                                Icon(Icons.Default.Pause, contentDescription = null, modifier = Modifier.size(16.dp))
                                                Spacer(modifier = Modifier.width(4.dp))
                                                Text("Pause")
                                            }
                                            OutlinedButton(onClick = { downloadManager.cancelDownload(item.id) }) {
                                                Icon(Icons.Default.Cancel, contentDescription = null, modifier = Modifier.size(16.dp))
                                                Spacer(modifier = Modifier.width(4.dp))
                                                Text("Cancel")
                                            }
                                        }
                                        DownloadStatus.PAUSED -> {
                                            Button(onClick = { downloadManager.resumeDownload(item.id) }) {
                                                Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                                                Spacer(modifier = Modifier.width(4.dp))
                                                Text("Resume")
                                            }
                                            OutlinedButton(onClick = { downloadManager.cancelDownload(item.id) }) {
                                                Text("Cancel")
                                            }
                                        }
                                        DownloadStatus.FAILED, DownloadStatus.CANCELLED -> {
                                            Button(onClick = { downloadManager.retryDownload(item.id) }) {
                                                Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                                Spacer(modifier = Modifier.width(4.dp))
                                                Text("Retry")
                                            }
                                        }
                                        DownloadStatus.COMPLETED -> {
                                            Button(onClick = {
                                                val intent = downloadManager.buildOpenIntent(item)
                                                if (intent != null) {
                                                    runCatching { context.startActivity(intent) }
                                                        .onFailure { onShowMessage("No app installed to open ${item.mimeType}") }
                                                } else {
                                                    onShowMessage("Downloaded file is no longer on disk.")
                                                }
                                            }) {
                                                Icon(Icons.Default.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                                                Spacer(modifier = Modifier.width(4.dp))
                                                Text("Open")
                                            }
                                            OutlinedButton(onClick = {
                                                val intent = downloadManager.buildShareIntent(item)
                                                if (intent != null) {
                                                    context.startActivity(Intent.createChooser(intent, "Share file"))
                                                } else {
                                                    onShowMessage("Downloaded file unavailable.")
                                                }
                                            }) {
                                                Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                                                Spacer(modifier = Modifier.width(4.dp))
                                                Text("Share")
                                            }
                                        }
                                    }
                                    Spacer(modifier = Modifier.weight(1f))
                                    IconButton(onClick = {
                                        downloadManager.deleteDownloadRecord(item.id, deleteFile = true)
                                        onShowMessage("Removed ${item.filename}")
                                    }) {
                                        Icon(Icons.Default.Delete, contentDescription = "Delete download", tint = DangerRed)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showNewDownloadDialog) {
        AlertDialog(
            onDismissRequest = { showNewDownloadDialog = false },
            title = { Text("Start New Download") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = newDownloadUrl,
                        onValueChange = { newDownloadUrl = it },
                        label = { Text("HTTPS or HTTP file URL") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = newDownloadFilename,
                        onValueChange = { newDownloadFilename = it },
                        label = { Text("Optional filename") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    val trimmed = newDownloadUrl.trim()
                    if (trimmed.startsWith("https://") || trimmed.startsWith("http://")) {
                        downloadManager.enqueueUrl(
                            url = trimmed,
                            filename = newDownloadFilename.trim().ifBlank { null }
                        )
                        showNewDownloadDialog = false
                        newDownloadUrl = "https://"
                        newDownloadFilename = ""
                        onShowMessage("Download queued")
                    } else {
                        onShowMessage("Enter a valid https:// or http:// URL.")
                    }
                }) { Text("Download") }
            },
            dismissButton = {
                TextButton(onClick = { showNewDownloadDialog = false }) { Text("Cancel") }
            }
        )
    }
}
