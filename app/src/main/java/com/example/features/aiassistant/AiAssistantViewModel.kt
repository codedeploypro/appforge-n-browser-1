package com.example.features.aiassistant

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.ai.AiAssistantRepository
import com.example.data.ai.AiStreamEvent
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

sealed interface AssistantUiState {
    data object Idle : AssistantUiState
    data object Loading : AssistantUiState
    data class Streaming(val text: String) : AssistantUiState
    data class Success(val text: String) : AssistantUiState
    data class Error(val message: String) : AssistantUiState
}

class AiAssistantViewModel(
    private val repository: AiAssistantRepository
) : ViewModel() {

    private var activeJob: Job? = null

    private val _uiState = MutableStateFlow<AssistantUiState>(AssistantUiState.Idle)
    val uiState: StateFlow<AssistantUiState> = _uiState.asStateFlow()

    fun summarizePage(url: String, title: String, pageText: String) {
        if (pageText.isBlank()) {
            _uiState.value = AssistantUiState.Error("Open a webpage with readable text before summarizing.")
            return
        }
        runPrompt(repository.buildSummarizePrompt(url, title, pageText))
    }

    fun explainText(selectedText: String) {
        if (selectedText.isBlank()) {
            _uiState.value = AssistantUiState.Error("Enter or paste text to explain.")
            return
        }
        runPrompt(repository.buildExplainPrompt(selectedText))
    }

    fun askAboutPage(url: String, pageText: String, question: String) {
        if (question.isBlank()) {
            _uiState.value = AssistantUiState.Error("Enter a question about the page.")
            return
        }
        runPrompt(repository.buildQuestionPrompt(url, pageText, question))
    }

    fun translateText(text: String, targetLanguage: String) {
        if (text.isBlank()) {
            _uiState.value = AssistantUiState.Error("Provide text or open a page to translate.")
            return
        }
        runPrompt(repository.buildTranslatePrompt(text, targetLanguage))
    }

    fun generateNotes(title: String, pageText: String) {
        if (pageText.isBlank()) {
            _uiState.value = AssistantUiState.Error("Open a webpage with text before generating notes.")
            return
        }
        runPrompt(repository.buildStudyNotesPrompt(title, pageText))
    }

    private fun runPrompt(prompt: String) {
        activeJob?.cancel()
        activeJob = viewModelScope.launch {
            repository.streamPrompt(prompt).collect { event ->
                _uiState.value = when (event) {
                    is AiStreamEvent.Loading -> AssistantUiState.Loading
                    is AiStreamEvent.Streaming -> AssistantUiState.Streaming(event.partialText)
                    is AiStreamEvent.Completed -> AssistantUiState.Success(event.fullText)
                    is AiStreamEvent.Error -> AssistantUiState.Error(event.message)
                }
            }
        }
    }

    fun reset() {
        activeJob?.cancel()
        _uiState.value = AssistantUiState.Idle
    }
}
