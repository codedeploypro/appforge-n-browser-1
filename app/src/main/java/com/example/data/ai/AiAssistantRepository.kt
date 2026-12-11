package com.example.data.ai

import android.util.Log
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withTimeout

sealed interface AiStreamEvent {
    data object Loading : AiStreamEvent
    data class Streaming(val partialText: String) : AiStreamEvent
    data class Completed(val fullText: String) : AiStreamEvent
    data class Error(val message: String) : AiStreamEvent
}

/**
 * Opt-in AI Browsing Assistant backed by Firebase AI Logic (Gemini 4 Hydrogen + Gemini 3.5 Flash-Lite failover).
 * Never sends page content automatically; only runs on explicit user action.
 */
class AiAssistantRepository {

    private fun buildModel(modelName: String, level: ThinkingLevel): GenerativeModel =
        Firebase.ai.generativeModel(
            modelName = modelName,
            generationConfig = generationConfig {
                thinkingConfig = thinkingConfig {
                    thinkingLevel = level
                }
            },
            systemInstruction = content {
                text(
                    "You are N Assistant, a concise, accurate, privacy-respecting browsing assistant inside N Browser. " +
                        "Only analyze the webpage text or snippet explicitly provided by the user. " +
                        "Be factual, structured, and concise."
                )
            }
        )

    private val primaryModel by lazy {
        buildModel(modelName = "gemini-4-hydrogen", level = ThinkingLevel.LOW)
    }

    private val fallbackModel by lazy {
        buildModel(modelName = "gemini-3.5-flash-lite", level = ThinkingLevel.MINIMAL)
    }

    private fun isTransientAiFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) return true
        if (e is ServerException) {
            val msg = e.message.orEmpty().lowercase()
            if ("app check" in msg || NON_TRANSIENT_REGEX.containsMatchIn(msg)) return false
            return TRANSIENT_REGEX.containsMatchIn(msg) ||
                TRANSIENT_PHRASES.any { it in msg }
        }
        return false
    }

    private suspend fun <T> runWithFallback(block: suspend (GenerativeModel) -> T): T {
        try {
            return withTimeout(PRIMARY_TIMEOUT_MS) { block(primaryModel) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary Gemini model timed out; falling back to gemini-3.5-flash-lite", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientAiFailure(e)) throw e
            Log.w(TAG, "Primary Gemini model hit transient error; falling back", e)
        }
        return withTimeout(FALLBACK_TIMEOUT_MS) { block(fallbackModel) }
    }

    fun streamPrompt(promptText: String): Flow<AiStreamEvent> = flow {
        emit(AiStreamEvent.Loading)
        try {
            val fullText = runWithFallback { model ->
                val buffer = StringBuilder()
                model.generateContentStream(promptText).collect { chunk ->
                    val delta = chunk.text
                    if (!delta.isNullOrEmpty()) {
                        buffer.append(delta)
                        emit(AiStreamEvent.Streaming(buffer.toString()))
                    }
                }
                buffer.toString()
            }
            if (fullText.isNotBlank()) {
                emit(AiStreamEvent.Completed(fullText))
            } else {
                emit(AiStreamEvent.Error("Assistant returned an empty response."))
            }
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "AI assistant timed out after fallback attempt", e)
            emit(AiStreamEvent.Error("Request timed out. Please try again."))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "AI assistant inference failed", e)
            emit(AiStreamEvent.Error(e.localizedMessage ?: "AI request failed."))
        }
    }

    fun buildSummarizePrompt(url: String, title: String, pageText: String): String =
        "Summarize the following webpage in 4-6 crisp bullet points with key takeaways.\n" +
            "Title: $title\nURL: $url\n\nContent:\n${pageText.take(9000)}"

    fun buildExplainPrompt(selectedText: String): String =
        "Explain the following text clearly in plain language, highlighting key terms:\n\n${selectedText.take(4000)}"

    fun buildQuestionPrompt(url: String, pageText: String, question: String): String =
        "Answer the user's question based on the webpage content below. If the answer is not in the text, say so clearly.\n" +
            "URL: $url\nQuestion: $question\n\nContent:\n${pageText.take(9000)}"

    fun buildTranslatePrompt(text: String, targetLanguage: String): String =
        "Translate the following text accurately into $targetLanguage:\n\n${text.take(5000)}"

    fun buildStudyNotesPrompt(title: String, pageText: String): String =
        "Create concise, well-organized study/reference notes with headings and bullet points for:\n" +
            "Title: $title\n\n${pageText.take(9000)}"

    private companion object {
        const val TAG = "AiAssistantRepo"
        const val PRIMARY_TIMEOUT_MS = 25_000L
        const val FALLBACK_TIMEOUT_MS = 35_000L
        val TRANSIENT_REGEX = Regex("\\b(?:429|503|504)\\b")
        val NON_TRANSIENT_REGEX = Regex("\\b(?:400|401|403)\\b")
        val TRANSIENT_PHRASES = listOf(
            "unavailable", "overloaded", "high demand", "resource exhausted",
            "resource_exhausted", "quota", "rate limit", "too many requests", "deadline exceeded"
        )
    }
}
