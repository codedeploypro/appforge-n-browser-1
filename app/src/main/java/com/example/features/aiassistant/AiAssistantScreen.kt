package com.example.features.aiassistant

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
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Notes
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.core.designsystem.DangerRed
import com.example.core.designsystem.MintAccent

private val TARGET_LANGUAGES = listOf("Bengali", "Spanish", "French", "German", "Japanese", "Arabic", "Hindi")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AiAssistantScreen(
    currentPageUrl: String,
    currentPageTitle: String,
    uiState: AssistantUiState,
    onLoadPageText: suspend () -> String,
    onSummarize: (String, String, String) -> Unit,
    onExplain: (String) -> Unit,
    onAskQuestion: (String, String, String) -> Unit,
    onTranslate: (String, String) -> Unit,
    onGenerateNotes: (String, String) -> Unit,
    onReset: () -> Unit,
    onNavigateBack: () -> Unit
) {
    var extractedText by remember { mutableStateOf("") }
    var questionInput by remember { mutableStateOf("") }
    var selectedLanguage by remember { mutableStateOf(TARGET_LANGUAGES.first()) }
    var snippetInput by remember { mutableStateOf("") }

    LaunchedEffect(currentPageUrl) {
        if (currentPageUrl.startsWith("http")) {
            extractedText = onLoadPageText()
        }
    }

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            TopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.AutoAwesome, contentDescription = null, tint = MintAccent, modifier = Modifier.size(20.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("N Assistant")
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(onClick = onReset) {
                        Icon(Icons.Default.Refresh, contentDescription = "Reset conversation")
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
            item {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f))) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("User-Controlled AI Browsing", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        Text(
                            text = stringResource(R.string.ai_consent_notice),
                            style = MaterialTheme.typography.bodySmall
                        )
                        if (currentPageUrl.startsWith("http")) {
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = "Active page: ${currentPageTitle.ifBlank { currentPageUrl }}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            item {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Page Actions", style = MaterialTheme.typography.titleMedium)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            Button(
                                onClick = { onSummarize(currentPageUrl, currentPageTitle, extractedText) },
                                modifier = Modifier.weight(1f).testTag("ai_summarize_btn")
                            ) {
                                Icon(Icons.Default.Description, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Summarize")
                            }
                            OutlinedButton(
                                onClick = { onGenerateNotes(currentPageTitle, extractedText) },
                                modifier = Modifier.weight(1f).testTag("ai_notes_btn")
                            ) {
                                Icon(Icons.Default.Notes, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Study Notes")
                            }
                        }

                        Text("Translate Page / Snippet", style = MaterialTheme.typography.labelLarge)
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(TARGET_LANGUAGES) { lang ->
                                FilterChip(
                                    selected = selectedLanguage == lang,
                                    onClick = { selectedLanguage = lang },
                                    label = { Text(lang) }
                                )
                            }
                        }
                        OutlinedButton(
                            onClick = {
                                val source = snippetInput.ifBlank { extractedText }
                                onTranslate(source, selectedLanguage)
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Default.Translate, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Translate to $selectedLanguage")
                        }
                    }
                }
            }

            item {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Ask About Page or Explain Text", style = MaterialTheme.typography.titleMedium)
                        OutlinedTextField(
                            value = snippetInput,
                            onValueChange = { snippetInput = it },
                            label = { Text("Paste text or paragraph to explain (optional)") },
                            minLines = 2,
                            maxLines = 4,
                            modifier = Modifier.fillMaxWidth()
                        )
                        if (snippetInput.isNotBlank()) {
                            OutlinedButton(
                                onClick = { onExplain(snippetInput) },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("Explain Highlighted Text")
                            }
                        }
                        OutlinedTextField(
                            value = questionInput,
                            onValueChange = { questionInput = it },
                            label = { Text("Ask a question about this webpage") },
                            trailingIcon = {
                                IconButton(
                                    onClick = { onAskQuestion(currentPageUrl, extractedText.ifBlank { snippetInput }, questionInput) },
                                    modifier = Modifier.testTag("ai_ask_send_btn")
                                ) {
                                    Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Send question")
                                }
                            },
                            modifier = Modifier.fillMaxWidth().testTag("ai_question_input")
                        )
                    }
                }
            }

            item {
                when (uiState) {
                    is AssistantUiState.Idle -> Unit
                    is AssistantUiState.Loading -> {
                        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(20.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center
                            ) {
                                CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.5.dp)
                                Spacer(modifier = Modifier.width(12.dp))
                                Text("Analyzing content with Firebase AI Logic...", style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                    }
                    is AssistantUiState.Streaming -> {
                        ResponseCard(title = "N Assistant (Generating...)", body = uiState.text)
                    }
                    is AssistantUiState.Success -> {
                        ResponseCard(title = "N Assistant", body = uiState.text)
                    }
                    is AssistantUiState.Error -> {
                        Card(colors = CardDefaults.cardColors(containerColor = DangerRed.copy(alpha = 0.1f))) {
                            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text("Unable to complete AI request", style = MaterialTheme.typography.titleSmall, color = DangerRed)
                                Text(uiState.message, style = MaterialTheme.typography.bodySmall, color = DangerRed)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ResponseCard(title: String, body: String) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
            Text(body, style = MaterialTheme.typography.bodyMedium)
        }
    }
}
