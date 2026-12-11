package com.example.core.database

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "browser_tabs")
data class BrowserTab(
    @PrimaryKey val id: String,
    val title: String,
    val url: String,
    val isPrivate: Boolean = false,
    val isDesktopMode: Boolean = false,
    val groupName: String = "Default",
    val isClosed: Boolean = false,
    val closedAtMillis: Long? = null,
    val lastActiveAtMillis: Long = System.currentTimeMillis(),
    val sortOrder: Int = 0
)

@Entity(tableName = "bookmark_folders")
data class BookmarkFolder(
    @PrimaryKey val id: String,
    val name: String,
    val createdAtMillis: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "bookmarks",
    indices = [Index("folderId"), Index("url")]
)
data class Bookmark(
    @PrimaryKey val id: String,
    val title: String,
    val url: String,
    val folderId: String = "folder_general",
    val folderName: String = "General",
    val createdAtMillis: Long = System.currentTimeMillis(),
    val updatedAtMillis: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "browser_history",
    indices = [Index("visitedAtMillis"), Index("url")]
)
data class BrowserHistory(
    @PrimaryKey val id: String,
    val title: String,
    val url: String,
    val visitCount: Int = 1,
    val visitedAtMillis: Long = System.currentTimeMillis()
)

enum class DownloadStatus {
    QUEUED, RUNNING, PAUSED, COMPLETED, FAILED, CANCELLED;

    companion object {
        fun fromRaw(raw: String?): DownloadStatus =
            entries.firstOrNull { it.name == raw } ?: QUEUED
    }
}

@Entity(tableName = "download_items")
data class DownloadItem(
    @PrimaryKey val id: String,
    val filename: String,
    val url: String,
    val mimeType: String,
    val localPath: String,
    val status: String = DownloadStatus.QUEUED.name,
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = -1L,
    val speedBytesPerSec: Long = 0L,
    val systemDownloadId: Long? = null,
    val errorMessage: String? = null,
    val createdAtMillis: Long = System.currentTimeMillis(),
    val updatedAtMillis: Long = System.currentTimeMillis()
)

@Entity(tableName = "search_engines")
data class SearchEngine(
    @PrimaryKey val id: String,
    val name: String,
    val queryUrlTemplate: String,
    val suggestionUrlTemplate: String? = null,
    val isCustom: Boolean = false,
    val isSelected: Boolean = false
)

@Entity(tableName = "browser_settings")
data class BrowserSettings(
    @PrimaryKey val id: Int = 1,
    val searchEngineId: String = "google",
    val homepageUrl: String = "nbrowser://home",
    val themeMode: String = "SYSTEM",
    val textZoomPercent: Int = 100,
    val httpsFirst: Boolean = true,
    val safeBrowsingEnabled: Boolean = true,
    val trackingProtection: Boolean = true,
    val blockPopups: Boolean = true,
    val thirdPartyCookiesEnabled: Boolean = false,
    val javascriptEnabled: Boolean = true,
    val desktopModeDefault: Boolean = false,
    val cameraSitePermission: String = "ASK",
    val microphoneSitePermission: String = "ASK",
    val locationSitePermission: String = "ASK",
    val notificationsSitePermission: String = "ASK",
    val languageTag: String = "en",
    val askBeforeDownload: Boolean = false,
    val wifiOnlyDownloads: Boolean = false
)

@Entity(tableName = "installed_extensions")
data class InstalledExtension(
    @PrimaryKey val id: String,
    val name: String,
    val version: String,
    val manifestVersion: Int,
    val description: String,
    val author: String,
    val sourceUrl: String,
    val packageSha256: String,
    val verifiedSignature: Boolean,
    val enabled: Boolean,
    val hasPopup: Boolean,
    val hasOptionsPage: Boolean,
    val compatibilitySummary: String,
    val unsupportedApisCsv: String,
    val manifestJson: String,
    val installedAtMillis: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "extension_permissions",
    foreignKeys = [
        ForeignKey(
            entity = InstalledExtension::class,
            parentColumns = ["id"],
            childColumns = ["extensionId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("extensionId")]
)
data class ExtensionPermission(
    @PrimaryKey val id: String,
    val extensionId: String,
    val permissionName: String,
    val granted: Boolean,
    val isSupported: Boolean,
    val updatedAtMillis: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "saved_credentials",
    indices = [Index("domain")]
)
data class SavedCredential(
    @PrimaryKey val id: String,
    val domain: String,
    val originUrl: String,
    val username: String,
    val encryptedPassword: String,
    val ivBase64: String,
    val createdAtMillis: Long = System.currentTimeMillis(),
    val updatedAtMillis: Long = System.currentTimeMillis()
)

@Entity(tableName = "sync_metadata")
data class SyncMetadata(
    @PrimaryKey val userId: String,
    val syncBookmarksEnabled: Boolean = false,
    val syncHistoryEnabled: Boolean = false,
    val syncSettingsEnabled: Boolean = false,
    val lastSyncAtMillis: Long = 0L,
    val lastSyncStatus: String = "Never synced"
)
