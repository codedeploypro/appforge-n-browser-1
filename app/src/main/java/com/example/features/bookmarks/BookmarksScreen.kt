package com.example.features.bookmarks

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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Search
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.common.UrlUtils
import com.example.core.database.Bookmark
import com.example.core.database.BookmarkFolder
import com.example.core.designsystem.DangerRed
import com.example.core.designsystem.EmptyStatePanel
import com.example.data.repository.BookmarkRepository
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BookmarksScreen(
    bookmarks: List<Bookmark>,
    folders: List<BookmarkFolder>,
    bookmarkRepository: BookmarkRepository,
    onNavigateBack: () -> Unit,
    onOpenUrl: (String) -> Unit,
    onShowMessage: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var searchQuery by remember { mutableStateOf("") }
    var selectedFolder by remember { mutableStateOf<String?>(null) }
    var editingBookmark by remember { mutableStateOf<Bookmark?>(null) }
    var showAddBookmark by remember { mutableStateOf(false) }
    var showCreateFolder by remember { mutableStateOf(false) }
    var titleInput by remember { mutableStateOf("") }
    var urlInput by remember { mutableStateOf("https://") }
    var folderInput by remember { mutableStateOf("General") }
    var newFolderName by remember { mutableStateOf("") }

    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) {
            scope.launch {
                runCatching {
                    val json = bookmarkRepository.exportBookmarksJson()
                    context.contentResolver.openOutputStream(uri)?.use { it.write(json.toByteArray()) }
                }.onSuccess {
                    onShowMessage("Bookmarks exported")
                }.onFailure {
                    onShowMessage("Export failed: ${it.localizedMessage}")
                }
            }
        }
    }

    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                runCatching {
                    context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }.orEmpty()
                }.onSuccess { raw ->
                    bookmarkRepository.importBookmarksJson(raw)
                        .onSuccess { count -> onShowMessage("Imported $count bookmarks") }
                        .onFailure { onShowMessage("Invalid bookmarks JSON: ${it.localizedMessage}") }
                }.onFailure {
                    onShowMessage("Unable to read file")
                }
            }
        }
    }

    val folderNames = remember(bookmarks, folders) {
        (listOf("General") + folders.map { it.name } + bookmarks.map { it.folderName }).distinct().sorted()
    }

    val visibleBookmarks = remember(bookmarks, searchQuery, selectedFolder) {
        bookmarks.filter { bm ->
            val matchesFolder = selectedFolder == null || bm.folderName == selectedFolder
            val q = searchQuery.trim()
            val matchesQuery = q.isEmpty() ||
                bm.title.contains(q, ignoreCase = true) ||
                bm.url.contains(q, ignoreCase = true)
            matchesFolder && matchesQuery
        }
    }

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            TopAppBar(
                title = { Text("Bookmarks (${bookmarks.size})") },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(onClick = { showCreateFolder = true }) {
                        Icon(Icons.Default.CreateNewFolder, contentDescription = "New folder")
                    }
                    IconButton(onClick = { importLauncher.launch(arrayOf("application/json", "text/plain")) }) {
                        Icon(Icons.Default.FileUpload, contentDescription = "Import bookmarks JSON")
                    }
                    IconButton(onClick = { exportLauncher.launch("nbrowser_bookmarks.json") }) {
                        Icon(Icons.Default.FileDownload, contentDescription = "Export bookmarks JSON")
                    }
                }
            )
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = {
                    titleInput = ""
                    urlInput = "https://"
                    folderInput = selectedFolder ?: "General"
                    showAddBookmark = true
                },
                modifier = Modifier
                    .navigationBarsPadding()
                    .testTag("bookmarks_add_btn")
            ) {
                Icon(Icons.Default.Add, contentDescription = "Add bookmark")
            }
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
                placeholder = { Text("Search bookmarks") },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
            )

            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                item {
                    FilterChip(
                        selected = selectedFolder == null,
                        onClick = { selectedFolder = null },
                        label = { Text("All (${bookmarks.size})") }
                    )
                }
                items(folderNames) { name ->
                    FilterChip(
                        selected = selectedFolder == name,
                        onClick = { selectedFolder = if (selectedFolder == name) null else name },
                        label = { Text(name) }
                    )
                }
            }

            if (visibleBookmarks.isEmpty()) {
                EmptyStatePanel(
                    icon = Icons.Default.Bookmark,
                    title = "No bookmarks found",
                    subtitle = "Save favorite websites from the browser menu or import an existing JSON bookmark backup."
                )
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 92.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(visibleBookmarks, key = { it.id }) { bm ->
                        Card(
                            onClick = { onOpenUrl(bm.url) },
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            modifier = Modifier.testTag("bookmark_card_${bm.id}")
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    Icons.Default.Public,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(22.dp)
                                )
                                Spacer(modifier = Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = bm.title,
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "${UrlUtils.extractHost(bm.url)} • ${bm.folderName}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                IconButton(onClick = {
                                    editingBookmark = bm
                                    titleInput = bm.title
                                    urlInput = bm.url
                                    folderInput = bm.folderName
                                }) {
                                    Icon(Icons.Default.Edit, contentDescription = "Edit bookmark")
                                }
                                IconButton(onClick = {
                                    scope.launch {
                                        bookmarkRepository.deleteBookmark(bm.id)
                                        onShowMessage("Bookmark deleted")
                                    }
                                }) {
                                    Icon(Icons.Default.Delete, contentDescription = "Delete bookmark", tint = DangerRed)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showAddBookmark || editingBookmark != null) {
        val editing = editingBookmark
        AlertDialog(
            onDismissRequest = {
                showAddBookmark = false
                editingBookmark = null
            },
            title = { Text(if (editing == null) "Add Bookmark" else "Edit Bookmark") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = titleInput,
                        onValueChange = { titleInput = it },
                        label = { Text("Title") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = urlInput,
                        onValueChange = { urlInput = it },
                        label = { Text("URL") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = folderInput,
                        onValueChange = { folderInput = it },
                        label = { Text("Folder") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    val cleanUrl = urlInput.trim()
                    if (!cleanUrl.startsWith("http://") && !cleanUrl.startsWith("https://")) {
                        onShowMessage("Enter an https:// or http:// URL.")
                        return@Button
                    }
                    scope.launch {
                        bookmarkRepository.saveBookmark(
                            id = editing?.id,
                            title = titleInput,
                            url = cleanUrl,
                            folderId = "",
                            folderName = folderInput.ifBlank { "General" }
                        )
                        showAddBookmark = false
                        editingBookmark = null
                        onShowMessage("Bookmark saved")
                    }
                }) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = {
                    showAddBookmark = false
                    editingBookmark = null
                }) { Text("Cancel") }
            }
        )
    }

    if (showCreateFolder) {
        AlertDialog(
            onDismissRequest = { showCreateFolder = false },
            title = { Text("Create Bookmark Folder") },
            text = {
                OutlinedTextField(
                    value = newFolderName,
                    onValueChange = { newFolderName = it },
                    label = { Text("Folder name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(onClick = {
                    val clean = newFolderName.trim()
                    if (clean.isNotBlank()) {
                        scope.launch {
                            bookmarkRepository.createFolder(clean)
                            selectedFolder = clean
                            newFolderName = ""
                            showCreateFolder = false
                        }
                    }
                }) { Text("Create") }
            },
            dismissButton = {
                TextButton(onClick = { showCreateFolder = false }) { Text("Cancel") }
            }
        )
    }
}
