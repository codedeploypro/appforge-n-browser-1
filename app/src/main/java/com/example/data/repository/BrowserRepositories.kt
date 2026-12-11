package com.example.data.repository

import com.example.core.common.UrlUtils
import com.example.core.database.Bookmark
import com.example.core.database.BookmarkDao
import com.example.core.database.BookmarkFolder
import com.example.core.database.BrowserHistory
import com.example.core.database.BrowserSettings
import com.example.core.database.BrowserTab
import com.example.core.database.BrowserTabDao
import com.example.core.database.CredentialDao
import com.example.core.database.HistoryDao
import com.example.core.database.SavedCredential
import com.example.core.database.SearchEngine
import com.example.core.database.SearchEngineDao
import com.example.core.database.SettingsDao
import com.example.core.database.SyncMetadata
import com.example.core.database.SyncMetadataDao
import com.example.core.security.EncryptedSecret
import com.example.core.security.VaultCryptoProvider
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

class TabRepository(private val tabDao: BrowserTabDao) {
    val openTabs: Flow<List<BrowserTab>> = tabDao.observeOpenTabs()
    val recentlyClosedTabs: Flow<List<BrowserTab>> = tabDao.observeRecentlyClosedTabs()

    suspend fun ensureInitialTab(): BrowserTab {
        val current = tabDao.getOpenTabsSnapshot()
        if (current.isNotEmpty()) return current.first()
        val tab = BrowserTab(
            id = "tab_${UUID.randomUUID().toString().take(8)}",
            title = "Home",
            url = UrlUtils.ABOUT_HOME,
            isPrivate = false,
            sortOrder = 0
        )
        tabDao.upsertTab(tab)
        return tab
    }

    suspend fun createTab(
        url: String = UrlUtils.ABOUT_HOME,
        title: String = "New tab",
        isPrivate: Boolean = false,
        groupName: String = "Default",
        isDesktopMode: Boolean = false
    ): BrowserTab {
        val tab = BrowserTab(
            id = "tab_${UUID.randomUUID().toString().take(8)}",
            title = title,
            url = url,
            isPrivate = isPrivate,
            isDesktopMode = isDesktopMode,
            groupName = if (isPrivate) "Private" else groupName,
            lastActiveAtMillis = System.currentTimeMillis()
        )
        tabDao.upsertTab(tab)
        return tab
    }

    suspend fun updateTabMetadata(tabId: String, title: String, url: String) {
        tabDao.updateTabMetadata(tabId, title, url, System.currentTimeMillis())
    }

    suspend fun setDesktopMode(tabId: String, enabled: Boolean) {
        tabDao.updateDesktopMode(tabId, enabled)
    }

    suspend fun assignTabGroup(tabId: String, groupName: String) {
        tabDao.updateTabGroup(tabId, groupName.ifBlank { "Default" })
    }

    suspend fun closeTab(tab: BrowserTab) {
        if (tab.isPrivate) {
            tabDao.deleteTabPermanently(tab.id)
        } else {
            tabDao.softCloseTab(tab.id, System.currentTimeMillis())
        }
    }

    suspend fun restoreClosedTab(tabId: String) {
        tabDao.restoreTab(tabId, System.currentTimeMillis())
    }

    suspend fun closeAllRegularTabs() {
        tabDao.closeAllRegularTabs(System.currentTimeMillis())
    }

    suspend fun purgeAllPrivateTabs() {
        tabDao.purgePrivateTabs()
    }
}

class BookmarkRepository(private val bookmarkDao: BookmarkDao) {
    val bookmarks: Flow<List<Bookmark>> = bookmarkDao.observeBookmarks()
    val folders: Flow<List<BookmarkFolder>> = bookmarkDao.observeFolders()

    suspend fun toggleBookmark(url: String, title: String, folderId: String = "folder_general", folderName: String = "General"): Boolean {
        val existing = bookmarkDao.findByUrl(url)
        return if (existing != null) {
            bookmarkDao.deleteBookmark(existing.id)
            false
        } else {
            saveBookmark(title = title, url = url, folderId = folderId, folderName = folderName)
            true
        }
    }

    suspend fun saveBookmark(
        id: String? = null,
        title: String,
        url: String,
        folderId: String = "folder_general",
        folderName: String = "General"
    ) {
        val cleanUrl = url.trim()
        if (cleanUrl.isBlank()) return
        val folder = folderName.trim().ifBlank { "General" }
        val resolvedFolderId = folderId.ifBlank { "folder_${folder.lowercase().replace(Regex("[^a-z0-9]"), "_")}" }
        bookmarkDao.upsertFolder(BookmarkFolder(id = resolvedFolderId, name = folder))
        bookmarkDao.upsertBookmark(
            Bookmark(
                id = id ?: "bm_${UUID.randomUUID().toString().take(8)}",
                title = title.trim().ifBlank { UrlUtils.extractHost(cleanUrl) },
                url = cleanUrl,
                folderId = resolvedFolderId,
                folderName = folder,
                updatedAtMillis = System.currentTimeMillis()
            )
        )
    }

    suspend fun createFolder(name: String) {
        val clean = name.trim()
        if (clean.isBlank()) return
        val id = "folder_${clean.lowercase().replace(Regex("[^a-z0-9]"), "_")}_${UUID.randomUUID().toString().take(4)}"
        bookmarkDao.upsertFolder(BookmarkFolder(id = id, name = clean))
    }

    suspend fun deleteBookmark(id: String) = bookmarkDao.deleteBookmark(id)

    suspend fun exportBookmarksJson(): String {
        val list = bookmarkDao.getAllBookmarksSnapshot()
        val array = JSONArray()
        list.forEach { bm ->
            array.put(
                JSONObject().apply {
                    put("id", bm.id)
                    put("title", bm.title)
                    put("url", bm.url)
                    put("folderName", bm.folderName)
                    put("createdAtMillis", bm.createdAtMillis)
                }
            )
        }
        return JSONObject().apply {
            put("app", "N Browser")
            put("version", 1)
            put("bookmarks", array)
        }.toString(2)
    }

    suspend fun importBookmarksJson(rawJson: String): Result<Int> = runCatching {
        val root = JSONObject(rawJson)
        val array = root.getJSONArray("bookmarks")
        var imported = 0
        for (i in 0 until array.length()) {
            val obj = array.getJSONObject(i)
            val url = obj.optString("url").trim()
            val title = obj.optString("title").trim()
            val folder = obj.optString("folderName", "Imported").trim()
            if (url.startsWith("http://") || url.startsWith("https://")) {
                saveBookmark(title = title, url = url, folderId = "", folderName = folder)
                imported++
            }
        }
        imported
    }
}

class HistoryRepository(private val historyDao: HistoryDao) {
    val history: Flow<List<BrowserHistory>> = historyDao.observeHistory()
    val topSites: Flow<List<BrowserHistory>> = historyDao.observeTopSites()

    suspend fun recordVisit(url: String, title: String, isPrivate: Boolean) {
        if (isPrivate) return // Strict private browsing exclusion
        if (!url.startsWith("http://") && !url.startsWith("https://")) return
        historyDao.insertHistory(
            BrowserHistory(
                id = "hist_${UUID.randomUUID().toString().take(10)}",
                title = title.ifBlank { UrlUtils.extractHost(url) },
                url = url,
                visitCount = 1,
                visitedAtMillis = System.currentTimeMillis()
            )
        )
    }

    suspend fun deleteItem(id: String) = historyDao.deleteById(id)

    suspend fun clearRange(hoursBack: Int?) {
        if (hoursBack == null) {
            historyDao.clearAll()
        } else {
            val since = System.currentTimeMillis() - hoursBack * 3_600_000L
            historyDao.deleteSince(since)
        }
    }

    suspend fun getRecentSnapshot(): List<BrowserHistory> = historyDao.getRecentHistorySnapshot()
}

class SearchEngineRepository(private val dao: SearchEngineDao) {
    val engines: Flow<List<SearchEngine>> = dao.observeSearchEngines()

    suspend fun selectEngine(engineId: String) = dao.selectEngine(engineId)

    suspend fun addCustomEngine(name: String, queryTemplate: String): Result<Unit> = runCatching {
        val cleanName = name.trim()
        val cleanTemplate = queryTemplate.trim()
        require(cleanName.isNotBlank()) { "Search engine name is required" }
        require(cleanTemplate.startsWith("https://") && cleanTemplate.contains("{query}")) {
            "Custom URL must use https:// and include {query}"
        }
        val engine = SearchEngine(
            id = "custom_${UUID.randomUUID().toString().take(6)}",
            name = cleanName,
            queryUrlTemplate = cleanTemplate,
            isCustom = true,
            isSelected = true
        )
        dao.selectEngineAndSaveCustom(engine)
    }

    suspend fun deleteCustomEngine(engineId: String) = dao.deleteCustomEngine(engineId)
}

class SettingsRepository(
    private val settingsDao: SettingsDao,
    private val syncMetadataDao: SyncMetadataDao
) {
    val settings: Flow<BrowserSettings> = settingsDao.observeSettings().map { it ?: BrowserSettings() }

    suspend fun getSnapshot(): BrowserSettings = settingsDao.getSettingsSnapshot() ?: BrowserSettings()

    suspend fun updateSettings(transform: (BrowserSettings) -> BrowserSettings) {
        val current = getSnapshot()
        settingsDao.upsertSettings(transform(current))
    }

    fun observeSyncMetadata(userId: String): Flow<SyncMetadata> =
        syncMetadataDao.observeMetadata(userId).map { it ?: SyncMetadata(userId = userId) }

    suspend fun saveSyncMetadata(metadata: SyncMetadata) = syncMetadataDao.upsertMetadata(metadata)
}

data class DecryptedCredential(
    val id: String,
    val domain: String,
    val originUrl: String,
    val username: String,
    val password: String,
    val updatedAtMillis: Long
)

class PasswordRepository(
    private val credentialDao: CredentialDao,
    private val cryptoProvider: VaultCryptoProvider
) {
    val credentials: Flow<List<SavedCredential>> = credentialDao.observeCredentials()

    suspend fun saveCredential(
        id: String? = null,
        originUrl: String,
        username: String,
        plaintextPassword: String
    ): Result<Unit> = runCatching {
        require(originUrl.isNotBlank()) { "Website URL is required" }
        require(username.isNotBlank()) { "Username is required" }
        require(plaintextPassword.isNotBlank()) { "Password is required" }
        val domain = UrlUtils.extractHost(originUrl)
        val encrypted: EncryptedSecret = cryptoProvider.encrypt(plaintextPassword)
        credentialDao.upsertCredential(
            SavedCredential(
                id = id ?: "cred_${UUID.randomUUID().toString().take(8)}",
                domain = domain,
                originUrl = originUrl.trim(),
                username = username.trim(),
                encryptedPassword = encrypted.ciphertextBase64,
                ivBase64 = encrypted.ivBase64,
                updatedAtMillis = System.currentTimeMillis()
            )
        )
    }

    fun decryptCredential(item: SavedCredential): Result<DecryptedCredential> = runCatching {
        val plaintext = cryptoProvider.decrypt(
            EncryptedSecret(
                ciphertextBase64 = item.encryptedPassword,
                ivBase64 = item.ivBase64
            )
        )
        DecryptedCredential(
            id = item.id,
            domain = item.domain,
            originUrl = item.originUrl,
            username = item.username,
            password = plaintext,
            updatedAtMillis = item.updatedAtMillis
        )
    }

    suspend fun findMatchingForOrigin(url: String): List<SavedCredential> {
        val domain = UrlUtils.extractHost(url)
        return credentialDao.getForDomain(domain)
    }

    suspend fun deleteCredential(id: String) = credentialDao.deleteCredential(id)

    suspend fun exportEncryptedReportJson(includePlaintextAfterBiometric: Boolean): String {
        val all = credentialDao.getAllSnapshot()
        val array = JSONArray()
        all.forEach { cred ->
            val obj = JSONObject().apply {
                put("domain", cred.domain)
                put("originUrl", cred.originUrl)
                put("username", cred.username)
                if (includePlaintextAfterBiometric) {
                    val plain = decryptCredential(cred).getOrNull()?.password ?: "<decryption_error>"
                    put("password", plain)
                } else {
                    put("encryptedPassword", cred.encryptedPassword)
                }
            }
            array.put(obj)
        }
        return JSONObject().apply {
            put("app", "N Browser Password Vault")
            put("exportedAtMillis", System.currentTimeMillis())
            put("credentials", array)
        }.toString(2)
    }
}
