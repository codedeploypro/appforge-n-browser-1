package com.example.core.common

import android.content.Context
import com.example.R
import com.example.core.browser.performance.PerformanceMonitor
import com.example.core.database.NBrowserDatabase
import com.example.core.extensions.CrxPackageExtractor
import com.example.core.extensions.ExtensionBackgroundHost
import com.example.core.extensions.ExtensionInstaller
import com.example.core.extensions.ExtensionProxyManager
import com.example.core.extensions.ExtensionRuntime
import com.example.core.extensions.ExtensionStorage
import com.example.core.network.SearchSuggestionService
import com.example.core.security.KeystoreCryptoManager
import com.example.core.security.VaultCryptoProvider
import com.example.data.ai.AiAssistantRepository
import com.example.data.firebase.FirestoreSyncRepository
import com.example.data.repository.BookmarkRepository
import com.example.data.repository.DownloadEngineManager
import com.example.data.repository.HistoryRepository
import com.example.data.repository.PasswordRepository
import com.example.data.repository.QuickShortcutsStore
import com.example.data.repository.SearchEngineRepository
import com.example.data.repository.SettingsRepository
import com.example.data.repository.TabRepository
import com.google.firebase.firestore.FirebaseFirestore
import java.io.File

class NBrowserAppContainer(context: Context) {
    private val appContext = context.applicationContext

    val performanceMonitor = PerformanceMonitor()
    val database: NBrowserDatabase by lazy { NBrowserDatabase.getInstance(appContext) }
    val cryptoProvider: VaultCryptoProvider by lazy { KeystoreCryptoManager() }

    val extensionsRootDir: File by lazy {
        File(appContext.filesDir, "extensions").apply { mkdirs() }
    }
    val crxExtractor: CrxPackageExtractor by lazy { CrxPackageExtractor() }
    val extensionStorage: ExtensionStorage by lazy { ExtensionStorage(appContext) }
    val extensionProxyManager: ExtensionProxyManager by lazy { ExtensionProxyManager(appContext) }
    val extensionBackgroundHost: ExtensionBackgroundHost by lazy {
        ExtensionBackgroundHost(appContext, extensionStorage, extensionProxyManager)
    }
    val extensionInstaller: ExtensionInstaller by lazy { ExtensionInstaller(database.extensionDao()) }
    val extensionRuntime: ExtensionRuntime by lazy {
        ExtensionRuntime(
            extensionDao = database.extensionDao(),
            extensionStorage = extensionStorage,
            extensionsRootDir = extensionsRootDir,
            backgroundHost = extensionBackgroundHost
        )
    }

    val tabRepository: TabRepository by lazy { TabRepository(database.browserTabDao()) }
    val bookmarkRepository: BookmarkRepository by lazy { BookmarkRepository(database.bookmarkDao()) }
    val historyRepository: HistoryRepository by lazy { HistoryRepository(database.historyDao()) }
    val searchEngineRepository: SearchEngineRepository by lazy {
        SearchEngineRepository(database.searchEngineDao())
    }
    val settingsRepository: SettingsRepository by lazy {
        SettingsRepository(database.settingsDao(), database.syncMetadataDao())
    }
    val passwordRepository: PasswordRepository by lazy {
        PasswordRepository(database.credentialDao(), cryptoProvider)
    }
    val downloadManager: DownloadEngineManager by lazy {
        DownloadEngineManager(appContext, database.downloadDao(), performanceMonitor)
    }
    val suggestionService: SearchSuggestionService by lazy { SearchSuggestionService() }
    val aiAssistantRepository: AiAssistantRepository by lazy { AiAssistantRepository() }
    val quickShortcutsStore: QuickShortcutsStore by lazy { QuickShortcutsStore(appContext) }

    val firestoreDatabaseId: String by lazy {
        appContext.getString(R.string.firestore_database_id)
    }

    val firestoreSyncRepository: FirestoreSyncRepository by lazy {
        val db = FirebaseFirestore.getInstance(firestoreDatabaseId)
        FirestoreSyncRepository(db)
    }

    companion object {
        @Volatile
        private var INSTANCE: NBrowserAppContainer? = null

        fun get(context: Context): NBrowserAppContainer {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: NBrowserAppContainer(context).also { INSTANCE = it }
            }
        }
    }
}
