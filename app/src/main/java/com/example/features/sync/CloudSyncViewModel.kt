package com.example.features.sync

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.common.TimeUtils
import com.example.core.database.BrowserHistory
import com.example.core.database.SyncMetadata
import com.example.data.firebase.FirestoreSyncRepository
import com.example.data.firebase.UserSyncProfileDto
import com.example.data.repository.BookmarkRepository
import com.example.data.repository.HistoryRepository
import com.example.data.repository.SettingsRepository
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

sealed interface SyncProfileUiState {
    data object Loading : SyncProfileUiState
    data class Ready(val profile: UserSyncProfileDto?) : SyncProfileUiState
    data class Error(val message: String) : SyncProfileUiState
}

data class SyncActionStatus(
    val isSyncing: Boolean = false,
    val message: String? = null
)

/**
 * Auth-gated Cloud Sync ViewModel. Instantiated with viewModel(key = currentUserId) ONLY when signed in.
 */
class CloudSyncViewModel(
    private val currentUserId: String,
    private val displayName: String,
    private val email: String?,
    private val syncRepository: FirestoreSyncRepository,
    private val bookmarkRepository: BookmarkRepository,
    private val historyRepository: HistoryRepository,
    private val settingsRepository: SettingsRepository
) : ViewModel() {

    val localSyncMetadata: StateFlow<SyncMetadata> =
        settingsRepository.observeSyncMetadata(currentUserId)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), SyncMetadata(userId = currentUserId))

    val cloudProfileState: StateFlow<SyncProfileUiState> = syncRepository.observeSyncProfile()
        .map<UserSyncProfileDto?, SyncProfileUiState> { SyncProfileUiState.Ready(it) }
        .catch { error ->
            val firestoreError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (firestoreError == null && error is CancellationException) throw error
            val rootError = firestoreError ?: error
            Log.w(TAG, "Failed to observe cloud sync profile", rootError)
            emit(SyncProfileUiState.Error(rootError.message ?: "Failed to load sync profile"))
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), SyncProfileUiState.Loading)

    private val _actionStatus = MutableStateFlow(SyncActionStatus())
    val actionStatus: StateFlow<SyncActionStatus> = _actionStatus.asStateFlow()

    fun updateSyncToggles(
        syncBookmarks: Boolean,
        syncHistory: Boolean,
        syncSettings: Boolean
    ) {
        viewModelScope.launch {
            val current = localSyncMetadata.value
            val updated = current.copy(
                syncBookmarksEnabled = syncBookmarks,
                syncHistoryEnabled = syncHistory,
                syncSettingsEnabled = syncSettings
            )
            settingsRepository.saveSyncMetadata(updated)
            syncRepository.upsertSyncProfile(
                displayName = displayName,
                email = email,
                syncBookmarks = syncBookmarks,
                syncHistory = syncHistory,
                syncSettings = syncSettings
            )
        }
    }

    fun syncSelectedNow() {
        viewModelScope.launch {
            val meta = localSyncMetadata.value
            if (!meta.syncBookmarksEnabled && !meta.syncHistoryEnabled && !meta.syncSettingsEnabled) {
                _actionStatus.update {
                    it.copy(message = "Enable at least one sync category first (cloud sync is opt-in).")
                }
                return@launch
            }
            _actionStatus.update { it.copy(isSyncing = true, message = "Syncing selected data...") }
            try {
                val summaryParts = mutableListOf<String>()
                syncRepository.upsertSyncProfile(
                    displayName = displayName,
                    email = email,
                    syncBookmarks = meta.syncBookmarksEnabled,
                    syncHistory = meta.syncHistoryEnabled,
                    syncSettings = meta.syncSettingsEnabled
                ).getOrThrow()

                if (meta.syncBookmarksEnabled) {
                    val localBookmarks = bookmarkRepository.bookmarks.first()
                    val pushed = syncRepository.pushBookmarks(localBookmarks).getOrThrow()
                    val remoteBookmarks = syncRepository.pullBookmarks().getOrThrow()
                    remoteBookmarks.forEach { remote ->
                        bookmarkRepository.saveBookmark(
                            id = remote.id.ifBlank { null },
                            title = remote.title,
                            url = remote.url,
                            folderName = remote.folderName
                        )
                    }
                    summaryParts += "$pushed bookmarks synced"
                }

                if (meta.syncHistoryEnabled) {
                    val recent = historyRepository.getRecentSnapshot()
                    val pushed = syncRepository.pushHistory(recent).getOrThrow()
                    val remoteHistory = syncRepository.pullHistory().getOrThrow()
                    val existingUrls = recent.map { it.url }.toSet()
                    remoteHistory.forEach { remote ->
                        if (remote.url !in existingUrls) {
                            historyRepository.recordVisit(remote.url, remote.title, isPrivate = false)
                        }
                    }
                    summaryParts += "$pushed history entries synced"
                }

                if (meta.syncSettingsEnabled) {
                    syncRepository.pushSettings(settingsRepository.getSnapshot()).getOrThrow()
                    summaryParts += "settings synced"
                }

                val now = System.currentTimeMillis()
                val statusMsg = "Synced (${summaryParts.joinToString(", ")}) at ${TimeUtils.formatTime(now)}"
                settingsRepository.saveSyncMetadata(
                    meta.copy(lastSyncAtMillis = now, lastSyncStatus = statusMsg)
                )
                _actionStatus.update { it.copy(isSyncing = false, message = statusMsg) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Cloud sync failed", e)
                _actionStatus.update {
                    it.copy(isSyncing = false, message = e.localizedMessage ?: "Cloud sync failed.")
                }
            }
        }
    }

    fun restoreSettingsFromCloud() {
        viewModelScope.launch {
            _actionStatus.update { it.copy(isSyncing = true, message = "Restoring settings...") }
            try {
                val remote = syncRepository.pullSettings().getOrThrow()
                if (remote == null) {
                    _actionStatus.update { it.copy(isSyncing = false, message = "No cloud settings snapshot found.") }
                    return@launch
                }
                settingsRepository.updateSettings { current ->
                    current.copy(
                        searchEngineId = remote.searchEngineId,
                        homepageUrl = remote.homepageUrl.ifBlank { "nbrowser://home" },
                        themeMode = remote.themeMode,
                        textZoomPercent = remote.textZoomPercent.toInt().coerceIn(50, 250),
                        httpsFirst = remote.httpsFirst,
                        blockPopups = remote.blockPopups,
                        trackingProtection = remote.trackingProtection,
                        desktopModeDefault = remote.desktopModeDefault
                    )
                }
                _actionStatus.update { it.copy(isSyncing = false, message = "Settings restored from cloud.") }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _actionStatus.update {
                    it.copy(isSyncing = false, message = e.localizedMessage ?: "Restore failed.")
                }
            }
        }
    }

    private companion object {
        const val TAG = "CloudSyncVM"
    }
}
