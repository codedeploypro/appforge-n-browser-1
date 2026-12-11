package com.example.core.database

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

@Database(
    entities = [
        BrowserTab::class,
        BookmarkFolder::class,
        Bookmark::class,
        BrowserHistory::class,
        DownloadItem::class,
        SearchEngine::class,
        BrowserSettings::class,
        InstalledExtension::class,
        ExtensionPermission::class,
        SavedCredential::class,
        SyncMetadata::class
    ],
    version = 1,
    exportSchema = false
)
abstract class NBrowserDatabase : RoomDatabase() {
    abstract fun browserTabDao(): BrowserTabDao
    abstract fun bookmarkDao(): BookmarkDao
    abstract fun historyDao(): HistoryDao
    abstract fun downloadDao(): DownloadDao
    abstract fun searchEngineDao(): SearchEngineDao
    abstract fun settingsDao(): SettingsDao
    abstract fun extensionDao(): ExtensionDao
    abstract fun credentialDao(): CredentialDao
    abstract fun syncMetadataDao(): SyncMetadataDao

    companion object {
        @Volatile
        private var INSTANCE: NBrowserDatabase? = null

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                // Reserved for future schema evolution without destructive fallback.
            }
        }

        fun getInstance(context: Context): NBrowserDatabase {
            return INSTANCE ?: synchronized(this) {
                val db = Room.databaseBuilder(
                    context.applicationContext,
                    NBrowserDatabase::class.java,
                    "nbrowser.db"
                )
                    .addCallback(SeedCallback())
                    .addMigrations(MIGRATION_1_2)
                    .build()
                INSTANCE = db
                db
            }
        }

        private class SeedCallback : Callback() {
            override fun onCreate(db: SupportSQLiteDatabase) {
                super.onCreate(db)
                CoroutineScope(Dispatchers.IO).launch {
                    INSTANCE?.let { seedDefaults(it) }
                }
            }
        }

        suspend fun seedDefaults(db: NBrowserDatabase) {
            val defaultEngines = listOf(
                SearchEngine(
                    id = "google",
                    name = "Google",
                    queryUrlTemplate = "https://www.google.com/search?q={query}",
                    suggestionUrlTemplate = "https://suggestqueries.google.com/complete/search?client=firefox&q={query}",
                    isCustom = false,
                    isSelected = false
                ),
                SearchEngine(
                    id = "duckduckgo",
                    name = "DuckDuckGo",
                    queryUrlTemplate = "https://duckduckgo.com/?q={query}",
                    suggestionUrlTemplate = "https://duckduckgo.com/ac/?q={query}&type=list",
                    isCustom = false,
                    isSelected = true
                ),
                SearchEngine(
                    id = "bing",
                    name = "Bing",
                    queryUrlTemplate = "https://www.bing.com/search?q={query}",
                    suggestionUrlTemplate = null,
                    isCustom = false,
                    isSelected = false
                ),
                SearchEngine(
                    id = "yahoo",
                    name = "Yahoo",
                    queryUrlTemplate = "https://search.yahoo.com/search?p={query}",
                    suggestionUrlTemplate = null,
                    isCustom = false,
                    isSelected = false
                ),
                SearchEngine(
                    id = "brave",
                    name = "Brave Search",
                    queryUrlTemplate = "https://search.brave.com/search?q={query}",
                    suggestionUrlTemplate = null,
                    isCustom = false,
                    isSelected = false
                )
            )
            db.searchEngineDao().upsertEngines(defaultEngines)
            db.bookmarkDao().upsertFolder(BookmarkFolder(id = "folder_general", name = "General"))
            db.bookmarkDao().upsertFolder(BookmarkFolder(id = "folder_dev", name = "Developer"))
            db.bookmarkDao().upsertBookmarks(
                listOf(
                    Bookmark(
                        id = "bm_chromium",
                        title = "The Chromium Projects",
                        url = "https://www.chromium.org",
                        folderId = "folder_dev",
                        folderName = "Developer"
                    ),
                    Bookmark(
                        id = "bm_android",
                        title = "Android Developers",
                        url = "https://developer.android.com",
                        folderId = "folder_dev",
                        folderName = "Developer"
                    ),
                    Bookmark(
                        id = "bm_mdn",
                        title = "MDN Web Docs",
                        url = "https://developer.mozilla.org",
                        folderId = "folder_dev",
                        folderName = "Developer"
                    ),
                    Bookmark(
                        id = "bm_wiki",
                        title = "Wikipedia",
                        url = "https://en.wikipedia.org",
                        folderId = "folder_general",
                        folderName = "General"
                    )
                )
            )
            db.settingsDao().upsertSettings(BrowserSettings(searchEngineId = "duckduckgo"))
        }
    }
}
