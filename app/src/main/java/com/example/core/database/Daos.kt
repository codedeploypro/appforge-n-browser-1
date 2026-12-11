package com.example.core.database

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface BrowserTabDao {
    @Query("SELECT * FROM browser_tabs WHERE isClosed = 0 ORDER BY sortOrder ASC, lastActiveAtMillis DESC")
    fun observeOpenTabs(): Flow<List<BrowserTab>>

    @Query("SELECT * FROM browser_tabs WHERE isClosed = 1 ORDER BY closedAtMillis DESC LIMIT 20")
    fun observeRecentlyClosedTabs(): Flow<List<BrowserTab>>

    @Query("SELECT * FROM browser_tabs WHERE isClosed = 0")
    suspend fun getOpenTabsSnapshot(): List<BrowserTab>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTab(tab: BrowserTab)

    @Query("UPDATE browser_tabs SET title = :title, url = :url, lastActiveAtMillis = :timestamp WHERE id = :tabId")
    suspend fun updateTabMetadata(tabId: String, title: String, url: String, timestamp: Long)

    @Query("UPDATE browser_tabs SET isDesktopMode = :desktopMode WHERE id = :tabId")
    suspend fun updateDesktopMode(tabId: String, desktopMode: Boolean)

    @Query("UPDATE browser_tabs SET groupName = :groupName WHERE id = :tabId")
    suspend fun updateTabGroup(tabId: String, groupName: String)

    @Query("UPDATE browser_tabs SET isClosed = 1, closedAtMillis = :closedAt WHERE id = :tabId")
    suspend fun softCloseTab(tabId: String, closedAt: Long)

    @Query("UPDATE browser_tabs SET isClosed = 0, closedAtMillis = NULL, lastActiveAtMillis = :restoredAt WHERE id = :tabId")
    suspend fun restoreTab(tabId: String, restoredAt: Long)

    @Query("DELETE FROM browser_tabs WHERE id = :tabId")
    suspend fun deleteTabPermanently(tabId: String)

    @Query("DELETE FROM browser_tabs WHERE isPrivate = 1")
    suspend fun purgePrivateTabs()

    @Query("UPDATE browser_tabs SET isClosed = 1, closedAtMillis = :closedAt WHERE isClosed = 0 AND isPrivate = 0")
    suspend fun closeAllRegularTabs(closedAt: Long)
}

@Dao
interface BookmarkDao {
    @Query("SELECT * FROM bookmark_folders ORDER BY name ASC")
    fun observeFolders(): Flow<List<BookmarkFolder>>

    @Query("SELECT * FROM bookmarks ORDER BY updatedAtMillis DESC")
    fun observeBookmarks(): Flow<List<Bookmark>>

    @Query("SELECT * FROM bookmarks")
    suspend fun getAllBookmarksSnapshot(): List<Bookmark>

    @Query("SELECT * FROM bookmarks WHERE url = :url LIMIT 1")
    suspend fun findByUrl(url: String): Bookmark?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertFolder(folder: BookmarkFolder)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertBookmark(bookmark: Bookmark)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertBookmarks(bookmarks: List<Bookmark>)

    @Query("DELETE FROM bookmarks WHERE id = :id")
    suspend fun deleteBookmark(id: String)

    @Query("DELETE FROM bookmark_folders WHERE id = :id AND id != 'folder_general'")
    suspend fun deleteFolder(id: String)
}

@Dao
interface HistoryDao {
    @Query("SELECT * FROM browser_history ORDER BY visitedAtMillis DESC LIMIT 500")
    fun observeHistory(): Flow<List<BrowserHistory>>

    @Query("SELECT url, title, SUM(visitCount) AS visitCount, MAX(visitedAtMillis) AS visitedAtMillis, MAX(id) AS id FROM browser_history GROUP BY url ORDER BY visitCount DESC, visitedAtMillis DESC LIMIT 8")
    fun observeTopSites(): Flow<List<BrowserHistory>>

    @Query("SELECT * FROM browser_history ORDER BY visitedAtMillis DESC LIMIT 100")
    suspend fun getRecentHistorySnapshot(): List<BrowserHistory>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertHistory(item: BrowserHistory)

    @Query("DELETE FROM browser_history WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM browser_history WHERE visitedAtMillis >= :sinceMillis")
    suspend fun deleteSince(sinceMillis: Long)

    @Query("DELETE FROM browser_history")
    suspend fun clearAll()
}

@Dao
interface DownloadDao {
    @Query("SELECT * FROM download_items ORDER BY createdAtMillis DESC")
    fun observeDownloads(): Flow<List<DownloadItem>>

    @Query("SELECT * FROM download_items WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): DownloadItem?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertDownload(item: DownloadItem)

    @Update
    suspend fun updateDownload(item: DownloadItem)

    @Query("DELETE FROM download_items WHERE id = :id")
    suspend fun deleteById(id: String)
}

@Dao
interface SearchEngineDao {
    @Query("SELECT * FROM search_engines ORDER BY isCustom ASC, name ASC")
    fun observeSearchEngines(): Flow<List<SearchEngine>>

    @Query("SELECT * FROM search_engines WHERE isSelected = 1 LIMIT 1")
    suspend fun getSelectedSearchEngine(): SearchEngine?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertEngines(engines: List<SearchEngine>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertEngine(engine: SearchEngine)

    @Query("UPDATE search_engines SET isSelected = (id = :engineId)")
    suspend fun selectEngine(engineId: String)

    @Transaction
    suspend fun selectEngineAndSaveCustom(engine: SearchEngine) {
        upsertEngine(engine)
        selectEngine(engine.id)
    }

    @Query("DELETE FROM search_engines WHERE id = :engineId AND isCustom = 1")
    suspend fun deleteCustomEngine(engineId: String)
}

@Dao
interface SettingsDao {
    @Query("SELECT * FROM browser_settings WHERE id = 1")
    fun observeSettings(): Flow<BrowserSettings?>

    @Query("SELECT * FROM browser_settings WHERE id = 1")
    suspend fun getSettingsSnapshot(): BrowserSettings?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSettings(settings: BrowserSettings)
}

@Dao
interface ExtensionDao {
    @Query("SELECT * FROM installed_extensions ORDER BY installedAtMillis DESC")
    fun observeExtensions(): Flow<List<InstalledExtension>>

    @Query("SELECT * FROM installed_extensions WHERE enabled = 1")
    fun observeEnabledExtensions(): Flow<List<InstalledExtension>>

    @Query("SELECT * FROM extension_permissions WHERE extensionId = :extensionId")
    fun observePermissionsForExtension(extensionId: String): Flow<List<ExtensionPermission>>

    @Query("SELECT * FROM extension_permissions")
    fun observeAllPermissions(): Flow<List<ExtensionPermission>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertExtension(extension: InstalledExtension)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPermissions(permissions: List<ExtensionPermission>)

    @Transaction
    suspend fun installExtensionWithPermissions(
        extension: InstalledExtension,
        permissions: List<ExtensionPermission>
    ) {
        upsertExtension(extension)
        upsertPermissions(permissions)
    }

    @Query("UPDATE installed_extensions SET enabled = :enabled WHERE id = :extensionId")
    suspend fun setExtensionEnabled(extensionId: String, enabled: Boolean)

    @Query("UPDATE extension_permissions SET granted = :granted, updatedAtMillis = :updatedAt WHERE id = :permissionId")
    suspend fun setPermissionGranted(permissionId: String, granted: Boolean, updatedAt: Long)

    @Query("UPDATE extension_permissions SET isSupported = :isSupported WHERE id = :permissionId")
    suspend fun setPermissionSupported(permissionId: String, isSupported: Boolean)

    @Query("UPDATE installed_extensions SET compatibilitySummary = :summary, unsupportedApisCsv = :unsupportedCsv WHERE id = :extensionId")
    suspend fun updateCompatibilityInfo(extensionId: String, summary: String, unsupportedCsv: String)

    @Query("DELETE FROM installed_extensions WHERE id = :extensionId")
    suspend fun deleteExtension(extensionId: String)
}

@Dao
interface CredentialDao {
    @Query("SELECT * FROM saved_credentials ORDER BY domain ASC, username ASC")
    fun observeCredentials(): Flow<List<SavedCredential>>

    @Query("SELECT * FROM saved_credentials WHERE domain = :domain")
    suspend fun getForDomain(domain: String): List<SavedCredential>

    @Query("SELECT * FROM saved_credentials")
    suspend fun getAllSnapshot(): List<SavedCredential>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertCredential(credential: SavedCredential)

    @Query("DELETE FROM saved_credentials WHERE id = :id")
    suspend fun deleteCredential(id: String)
}

@Dao
interface SyncMetadataDao {
    @Query("SELECT * FROM sync_metadata WHERE userId = :userId LIMIT 1")
    fun observeMetadata(userId: String): Flow<SyncMetadata?>

    @Query("SELECT * FROM sync_metadata WHERE userId = :userId LIMIT 1")
    suspend fun getMetadataSnapshot(userId: String): SyncMetadata?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMetadata(metadata: SyncMetadata)
}
