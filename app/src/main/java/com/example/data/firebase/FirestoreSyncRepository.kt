package com.example.data.firebase

import android.content.Context
import androidx.annotation.Keep
import com.example.R
import com.example.core.database.Bookmark
import com.example.core.database.BrowserHistory
import com.example.core.database.BrowserSettings
import com.example.core.designsystem.AppThemeMode
import com.google.firebase.Firebase
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await

@Keep
@IgnoreExtraProperties
data class UserSyncProfileDto(
    @DocumentId val id: String = "",
    val userId: String = "",
    val displayName: String = "",
    val email: String? = null,
    val syncBookmarksEnabled: Boolean = false,
    val syncHistoryEnabled: Boolean = false,
    val syncSettingsEnabled: Boolean = false,
    @ServerTimestamp val lastSyncAt: Timestamp? = null,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class SyncedBookmarkDto(
    @DocumentId val id: String = "",
    val userId: String = "",
    val title: String = "",
    val url: String = "",
    val folderName: String = "General",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class SyncedHistoryDto(
    @DocumentId val id: String = "",
    val userId: String = "",
    val title: String = "",
    val url: String = "",
    val visitedAtMillis: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class SyncedSettingsDto(
    @DocumentId val id: String = "",
    val userId: String = "",
    val searchEngineId: String = "duckduckgo",
    val homepageUrl: String = "nbrowser://home",
    val themeMode: String = "SYSTEM",
    val textZoomPercent: Long = 100L,
    val httpsFirst: Boolean = true,
    val blockPopups: Boolean = true,
    val trackingProtection: Boolean = true,
    val desktopModeDefault: Boolean = false,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

class FirestoreSyncRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth
) {
    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private fun requireUserId(): String {
        return auth.currentUser?.uid?.takeIf { it.isNotBlank() }
            ?: throw IllegalStateException("User must be signed in with Google before accessing cloud sync.")
    }

    private fun sanitizeDocId(rawId: String): String {
        val cleaned = rawId.replace(Regex("[^a-zA-Z0-9_\\-]"), "_").take(120)
        return cleaned.ifBlank { "item_${System.currentTimeMillis()}" }
    }

    fun observeSyncProfile(): Flow<UserSyncProfileDto?> = flow {
        val uid = requireUserId()
        emitAll(
            db.collection("users").document(uid)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObject(
                        UserSyncProfileDto::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
        )
    }

    suspend fun upsertSyncProfile(
        displayName: String,
        email: String?,
        syncBookmarks: Boolean,
        syncHistory: Boolean,
        syncSettings: Boolean
    ): Result<Unit> {
        val uid = auth.currentUser?.uid ?: return Result.failure(IllegalStateException("Not signed in"))
        val path = "users/$uid"
        return try {
            val docRef = db.collection("users").document(uid)
            val existing = docRef.get().await()
            val safeName = displayName.trim().ifBlank { "N Browser User" }.take(100)
            val safeEmail = email?.trim()?.takeIf { it.isNotBlank() }?.take(160)
            if (!existing.exists()) {
                val payload = buildMap<String, Any> {
                    put("userId", uid)
                    put("displayName", safeName)
                    if (safeEmail != null) put("email", safeEmail)
                    put("syncBookmarksEnabled", syncBookmarks)
                    put("syncHistoryEnabled", syncHistory)
                    put("syncSettingsEnabled", syncSettings)
                    put("lastSyncAt", FieldValue.serverTimestamp())
                    put("createdAt", FieldValue.serverTimestamp())
                    put("updatedAt", FieldValue.serverTimestamp())
                }
                docRef.set(payload).await()
            } else {
                val updates = buildMap<String, Any> {
                    put("displayName", safeName)
                    if (safeEmail != null) put("email", safeEmail)
                    put("syncBookmarksEnabled", syncBookmarks)
                    put("syncHistoryEnabled", syncHistory)
                    put("syncSettingsEnabled", syncSettings)
                    put("lastSyncAt", FieldValue.serverTimestamp())
                    put("updatedAt", FieldValue.serverTimestamp())
                }
                docRef.update(updates).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun pushBookmarks(bookmarks: List<Bookmark>): Result<Int> {
        val uid = auth.currentUser?.uid ?: return Result.failure(IllegalStateException("Not signed in"))
        val basePath = "users/$uid/bookmarks"
        return try {
            var count = 0
            for (bookmark in bookmarks.take(100)) {
                val docId = sanitizeDocId(bookmark.id)
                val docRef = db.collection("users").document(uid).collection("bookmarks").document(docId)
                val existing = docRef.get().await()
                val safeTitle = bookmark.title.trim().ifBlank { "Untitled" }.take(200)
                val safeUrl = bookmark.url.trim().take(2048)
                val safeFolder = bookmark.folderName.trim().ifBlank { "General" }.take(100)
                if (safeUrl.isEmpty()) continue
                if (!existing.exists()) {
                    docRef.set(
                        mapOf(
                            "userId" to uid,
                            "title" to safeTitle,
                            "url" to safeUrl,
                            "folderName" to safeFolder,
                            "createdAt" to FieldValue.serverTimestamp(),
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    ).await()
                } else {
                    docRef.update(
                        mapOf(
                            "title" to safeTitle,
                            "url" to safeUrl,
                            "folderName" to safeFolder,
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    ).await()
                }
                count++
            }
            Result.success(count)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, basePath)
            Result.failure(e)
        }
    }

    suspend fun pullBookmarks(): Result<List<SyncedBookmarkDto>> {
        val uid = auth.currentUser?.uid ?: return Result.failure(IllegalStateException("Not signed in"))
        val path = "users/$uid/bookmarks"
        return try {
            val snap = db.collection("users").document(uid).collection("bookmarks").get().await()
            val items = snap.toObjects(
                SyncedBookmarkDto::class.java,
                DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
            )
            Result.success(items)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.LIST, path)
            Result.failure(e)
        }
    }

    suspend fun pushHistory(history: List<BrowserHistory>): Result<Int> {
        val uid = auth.currentUser?.uid ?: return Result.failure(IllegalStateException("Not signed in"))
        val basePath = "users/$uid/history"
        return try {
            var count = 0
            for (item in history.take(50)) {
                val docId = sanitizeDocId(item.id)
                val docRef = db.collection("users").document(uid).collection("history").document(docId)
                val existing = docRef.get().await()
                val safeTitle = item.title.trim().take(200)
                val safeUrl = item.url.trim().take(2048)
                val visitedAt = item.visitedAtMillis.coerceAtLeast(1L)
                if (safeUrl.isEmpty()) continue
                if (!existing.exists()) {
                    docRef.set(
                        mapOf(
                            "userId" to uid,
                            "title" to safeTitle,
                            "url" to safeUrl,
                            "visitedAtMillis" to visitedAt,
                            "createdAt" to FieldValue.serverTimestamp(),
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    ).await()
                } else {
                    docRef.update(
                        mapOf(
                            "title" to safeTitle,
                            "url" to safeUrl,
                            "visitedAtMillis" to visitedAt,
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    ).await()
                }
                count++
            }
            Result.success(count)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, basePath)
            Result.failure(e)
        }
    }

    suspend fun pullHistory(): Result<List<SyncedHistoryDto>> {
        val uid = auth.currentUser?.uid ?: return Result.failure(IllegalStateException("Not signed in"))
        val path = "users/$uid/history"
        return try {
            val snap = db.collection("users").document(uid).collection("history").get().await()
            Result.success(
                snap.toObjects(
                    SyncedHistoryDto::class.java,
                    DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.LIST, path)
            Result.failure(e)
        }
    }

    suspend fun pushSettings(settings: BrowserSettings): Result<Unit> {
        val uid = auth.currentUser?.uid ?: return Result.failure(IllegalStateException("Not signed in"))
        val path = "users/$uid/settings/browser"
        return try {
            val docRef = db.collection("users").document(uid).collection("settings").document("browser")
            val existing = docRef.get().await()
            val safeEngine = settings.searchEngineId.trim().ifBlank { "duckduckgo" }.take(64)
            val safeHomepage = settings.homepageUrl.trim().take(1024)
            val safeTheme = AppThemeMode.fromRaw(settings.themeMode).name
            val safeZoom = settings.textZoomPercent.coerceIn(50, 250)
            if (!existing.exists()) {
                docRef.set(
                    mapOf(
                        "userId" to uid,
                        "searchEngineId" to safeEngine,
                        "homepageUrl" to safeHomepage,
                        "themeMode" to safeTheme,
                        "textZoomPercent" to safeZoom,
                        "httpsFirst" to settings.httpsFirst,
                        "blockPopups" to settings.blockPopups,
                        "trackingProtection" to settings.trackingProtection,
                        "desktopModeDefault" to settings.desktopModeDefault,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            } else {
                docRef.update(
                    mapOf(
                        "searchEngineId" to safeEngine,
                        "homepageUrl" to safeHomepage,
                        "themeMode" to safeTheme,
                        "textZoomPercent" to safeZoom,
                        "httpsFirst" to settings.httpsFirst,
                        "blockPopups" to settings.blockPopups,
                        "trackingProtection" to settings.trackingProtection,
                        "desktopModeDefault" to settings.desktopModeDefault,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun pullSettings(): Result<SyncedSettingsDto?> {
        val uid = auth.currentUser?.uid ?: return Result.failure(IllegalStateException("Not signed in"))
        val path = "users/$uid/settings/browser"
        return try {
            val snap = db.collection("users").document(uid).collection("settings").document("browser").get().await()
            Result.success(
                snap.toObject(
                    SyncedSettingsDto::class.java,
                    DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.GET, path)
            Result.failure(e)
        }
    }
}
