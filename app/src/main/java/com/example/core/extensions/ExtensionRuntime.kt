package com.example.core.extensions

import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import android.webkit.MimeTypeMap
import android.webkit.WebResourceResponse
import com.example.core.database.ExtensionDao
import com.example.core.database.ExtensionPermission
import com.example.core.database.InstalledExtension
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileInputStream
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.Locale
import java.util.UUID

data class CatalogExtensionPackage(
    val id: String,
    val manifestJson: String,
    val sourceUrl: String,
    val expectedSha256: String,
    val verifiedSignature: Boolean
)

/**
 * Isolated per-extension key-value storage (implements scoped chrome.storage.local).
 */
class ExtensionStorage(context: Context) {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences("nbrowser_ext_storage", Context.MODE_PRIVATE)

    fun get(extensionId: String, key: String): String? =
        prefs.getString("${extensionId}::$key", null)

    fun set(extensionId: String, key: String, value: String) {
        prefs.edit().putString("${extensionId}::$key", value).apply()
    }

    fun remove(extensionId: String, key: String) {
        prefs.edit().remove("${extensionId}::$key").apply()
    }

    fun getAllForExtension(extensionId: String): Map<String, String> {
        val prefix = "${extensionId}::"
        val out = linkedMapOf<String, String>()
        prefs.all.forEach { (k, v) ->
            if (k.startsWith(prefix) && v is String) {
                out[k.removePrefix(prefix)] = v
            }
        }
        return out
    }

    fun clearForExtension(extensionId: String) {
        val editor = prefs.edit()
        prefs.all.keys.filter { it.startsWith("${extensionId}::") }.forEach { editor.remove(it) }
        editor.apply()
    }
}

/**
 * Validates package integrity (SHA-256), trusted origin, and Manifest V3 schema.
 * Never silently grants permissions.
 */
class ExtensionInstaller(
    private val extensionDao: ExtensionDao
) {
    fun computeSha256(content: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(content.toByteArray(StandardCharsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    fun isTrustedSourceUrl(sourceUrl: String): Boolean {
        val uri = runCatching { Uri.parse(sourceUrl) }.getOrNull() ?: return false
        return uri.scheme.equals("https", ignoreCase = true) ||
            sourceUrl.startsWith("nbrowser://verified-catalog/") ||
            sourceUrl.startsWith("nbrowser://local-crx/")
    }

    suspend fun prepareInstallPreview(
        manifestJson: String,
        sourceUrl: String,
        expectedSha256: String? = null,
        verifiedSignature: Boolean = false
    ): Result<Pair<ExtensionManifest, ExtensionCompatibilityReport>> {
        if (!isTrustedSourceUrl(sourceUrl)) {
            return Result.failure(SecurityException("Extension rejected: untrusted non-HTTPS source."))
        }
        val actualHash = computeSha256(manifestJson)
        if (!expectedSha256.isNullOrBlank() && !expectedSha256.equals(actualHash, ignoreCase = true)) {
            return Result.failure(SecurityException("Package integrity check failed (SHA-256 mismatch)."))
        }
        val parsed = ManifestV3Parser.parse(manifestJson)
            .getOrElse { return Result.failure(it) }
        val report = CompatibilityMatrix.evaluateManifest(parsed)
        if (!report.isInstallable) {
            return Result.failure(IllegalArgumentException(report.summary))
        }
        return Result.success(parsed to report)
    }

    fun prepareCrxInstallPreview(
        pkg: UnpackedCrxPackage
    ): Result<Pair<ExtensionManifest, ExtensionCompatibilityReport>> {
        if (!isTrustedSourceUrl(pkg.sourceUrl)) {
            return Result.failure(SecurityException("Extension rejected: untrusted non-HTTPS source."))
        }
        val parsed = ManifestV3Parser.parse(pkg.manifestJson)
            .getOrElse { return Result.failure(it) }
        val report = CompatibilityMatrix.evaluateManifest(parsed)
        if (!report.isInstallable) {
            return Result.failure(IllegalArgumentException(report.summary))
        }
        return Result.success(parsed to report)
    }

    suspend fun installUnpackedPackage(
        pkg: UnpackedCrxPackage,
        grantedPermissions: Set<String>
    ): Result<InstalledExtension> {
        val preview = prepareCrxInstallPreview(pkg).getOrElse { return Result.failure(it) }
        val (manifest, report) = preview
        val entity = InstalledExtension(
            id = pkg.extensionId,
            name = manifest.name,
            version = manifest.version,
            manifestVersion = manifest.manifestVersion,
            description = manifest.description,
            author = manifest.author,
            sourceUrl = pkg.sourceUrl,
            packageSha256 = pkg.sha256,
            verifiedSignature = pkg.hasCrxSignatureHeader,
            enabled = true,
            hasPopup = manifest.action != null,
            hasOptionsPage = manifest.optionsUi != null,
            compatibilitySummary = report.summary,
            unsupportedApisCsv = report.unsupportedApis.joinToString(", "),
            manifestJson = pkg.manifestJson
        )
        val permissionEntities = manifest.permissions.map { perm ->
            val supported = CompatibilityMatrix.isPermissionSupported(perm)
            ExtensionPermission(
                id = "${pkg.extensionId}_$perm",
                extensionId = pkg.extensionId,
                permissionName = perm,
                granted = supported && (perm in grantedPermissions),
                isSupported = supported
            )
        }
        extensionDao.installExtensionWithPermissions(entity, permissionEntities)
        return Result.success(entity)
    }

    suspend fun installApproved(
        extensionId: String = "ext_${UUID.randomUUID().toString().take(8)}",
        manifestJson: String,
        sourceUrl: String,
        verifiedSignature: Boolean,
        grantedPermissions: Set<String>
    ): Result<InstalledExtension> {
        val preview = prepareInstallPreview(
            manifestJson = manifestJson,
            sourceUrl = sourceUrl,
            verifiedSignature = verifiedSignature
        ).getOrElse { return Result.failure(it) }

        val (manifest, report) = preview
        val sha = computeSha256(manifestJson)
        val entity = InstalledExtension(
            id = extensionId,
            name = manifest.name,
            version = manifest.version,
            manifestVersion = manifest.manifestVersion,
            description = manifest.description,
            author = manifest.author,
            sourceUrl = sourceUrl,
            packageSha256 = sha,
            verifiedSignature = verifiedSignature,
            enabled = true,
            hasPopup = manifest.action != null,
            hasOptionsPage = manifest.optionsUi != null,
            compatibilitySummary = report.summary,
            unsupportedApisCsv = report.unsupportedApis.joinToString(", "),
            manifestJson = manifestJson
        )
        val permissionEntities = manifest.permissions.map { perm ->
            val supported = CompatibilityMatrix.isPermissionSupported(perm)
            ExtensionPermission(
                id = "${extensionId}_$perm",
                extensionId = extensionId,
                permissionName = perm,
                granted = supported && (perm in grantedPermissions),
                isSupported = supported
            )
        }
        extensionDao.installExtensionWithPermissions(entity, permissionEntities)
        return Result.success(entity)
    }
}

class ExtensionRuntime(
    private val extensionDao: ExtensionDao,
    private val extensionStorage: ExtensionStorage,
    private val extensionsRootDir: File? = null,
    val backgroundHost: ExtensionBackgroundHost? = null
) {
    val installedExtensions: Flow<List<InstalledExtension>> = extensionDao.observeExtensions()
    val allPermissions: Flow<List<ExtensionPermission>> = extensionDao.observeAllPermissions()

    private var cachedEnabled: List<Pair<InstalledExtension, ExtensionManifest>> = emptyList()
    private var cachedPermissions: Map<String, Set<String>> = emptyMap()
    private var cachedDnrDomains: Map<String, Set<String>> = emptyMap()

    private var configuredTabSupplier: () -> Pair<String, String> = { "nbrowser://home" to "N Browser" }
    private var configuredOpenTabHandler: (String) -> Unit = {}

    suspend fun refreshCache(
        currentTabSupplier: (() -> Pair<String, String>)? = null,
        onOpenTabUrl: ((String) -> Unit)? = null
    ) {
        if (currentTabSupplier != null) configuredTabSupplier = currentTabSupplier
        if (onOpenTabUrl != null) configuredOpenTabHandler = onOpenTabUrl

        backgroundHost?.configureCallbacks(
            currentTabSupplier = configuredTabSupplier,
            onOpenTabUrl = configuredOpenTabHandler,
            assetInterceptor = { ext, url -> interceptExtensionAssetRequest(ext, url) },
            i18nMessagesLoader = { ext -> loadI18nMessages(ext) },
            extensionsDirResolver = { extId -> extensionDir(extId) }
        )

        val allInstalled = extensionDao.observeExtensions().first()
        var perms = extensionDao.observeAllPermissions().first()

        // Re-evaluate existing installed extensions against latest CompatibilityMatrix without silently granting new permissions
        allInstalled.forEach { ext ->
            val parsed = ManifestV3Parser.parse(ext.manifestJson).getOrNull() ?: return@forEach
            val report = CompatibilityMatrix.evaluateManifest(parsed)
            val newUnsupportedCsv = report.unsupportedApis.joinToString(", ")
            if (ext.compatibilitySummary != report.summary || ext.unsupportedApisCsv != newUnsupportedCsv) {
                extensionDao.updateCompatibilityInfo(ext.id, report.summary, newUnsupportedCsv)
            }
        }
        perms.forEach { perm ->
            val nowSupported = CompatibilityMatrix.isPermissionSupported(perm.permissionName)
            if (perm.isSupported != nowSupported) {
                extensionDao.setPermissionSupported(perm.id, nowSupported)
            }
        }

        val enabled = extensionDao.observeEnabledExtensions().first()
        perms = extensionDao.observeAllPermissions().first()
        val parsedPairs = enabled.mapNotNull { ext ->
            ManifestV3Parser.parse(ext.manifestJson).getOrNull()?.let { ext to it }
        }
        cachedEnabled = parsedPairs
        cachedPermissions = perms
            .filter { it.granted && it.isSupported }
            .groupBy { it.extensionId }
            .mapValues { (_, list) -> list.map { it.permissionName }.toSet() }

        cachedDnrDomains = parsedPairs.associate { (ext, manifest) ->
            val domains = linkedSetOf<String>()
            domains += manifest.declarativeNetRequest?.blockedDomains.orEmpty()
                .map { it.trim().lowercase(Locale.ROOT) }
            val extDir = extensionDir(ext.id)
            if (extDir != null) {
                domains += loadRuleResourceDomains(manifest, extDir)
            }
            ext.id to domains
        }

        backgroundHost?.syncActiveWorkers(
            allExtensions = extensionDao.observeExtensions().first(),
            enabledPairs = parsedPairs,
            grantedPermissionsByExt = cachedPermissions
        )
    }

    fun extensionDir(extensionId: String): File? {
        val root = extensionsRootDir ?: return null
        val dir = File(root, extensionId)
        return dir.takeIf { it.isDirectory }
    }

    fun cleanupExtensionFiles(extensionId: String) {
        backgroundHost?.stopWorker(extensionId)
        extensionStorage.clearForExtension(extensionId)
        extensionDir(extensionId)?.deleteRecursively()
    }

    fun getMatchingContentScripts(url: String): List<Pair<String, String>> {
        if (!url.startsWith("http")) return emptyList()
        val scripts = mutableListOf<Pair<String, String>>()
        cachedEnabled.forEach { (ext, manifest) ->
            val stateFlag = extensionStorage.get(ext.id, "active") ?: "true"
            if (stateFlag != "true") return@forEach

            val extDir = extensionDir(ext.id)
            manifest.contentScripts.forEach { entry ->
                if (!entry.matches.any { patternMatchesUrl(it, url) }) return@forEach

                if (entry.inlineCode.isNotBlank()) {
                    scripts += ext.id to entry.inlineCode
                }

                if (extDir != null) {
                    val cssPayload = buildCssInjectionScript(ext.id, entry.css, extDir)
                    if (cssPayload != null) {
                        scripts += ext.id to cssPayload
                    }
                    val jsPayload = buildFileJsInjectionScript(ext, manifest, entry.js, extDir)
                    if (jsPayload != null) {
                        scripts += ext.id to jsPayload
                    }
                }
            }
        }
        return scripts
    }

    fun shouldBlockUrlByDeclarativeNetRequest(url: String): Boolean {
        val host = runCatching { Uri.parse(url.lowercase(Locale.ROOT)).host.orEmpty() }.getOrDefault("")
        if (host.isEmpty()) return false
        return cachedEnabled.any { (ext, _) ->
            val grantedPerms = cachedPermissions[ext.id].orEmpty()
            val hasDnrPerm = "declarativeNetRequest" in grantedPerms ||
                "declarativeNetRequestWithHostAccess" in grantedPerms
            if (!hasDnrPerm) return@any false
            val blocked = cachedDnrDomains[ext.id].orEmpty()
            blocked.any { domain -> host == domain || host.endsWith(".$domain") }
        }
    }

    fun hasFileBackedPage(ext: InstalledExtension, isOptions: Boolean): Boolean {
        val extDir = extensionDir(ext.id) ?: return false
        val manifest = ManifestV3Parser.parse(ext.manifestJson).getOrNull() ?: return false
        val relative = if (isOptions) manifest.optionsUi?.page else manifest.action?.defaultPopup
        if (relative.isNullOrBlank()) return false
        val target = resolveConfinedFile(extDir, relative) ?: return false
        return target.isFile
    }

    fun buildExtensionPageUrl(ext: InstalledExtension, isOptions: Boolean): String? {
        val extDir = extensionDir(ext.id) ?: return null
        val manifest = ManifestV3Parser.parse(ext.manifestJson).getOrNull() ?: return null
        val relative = (if (isOptions) manifest.optionsUi?.page else manifest.action?.defaultPopup)
            ?.trimStart('/')
            ?: return null
        val target = resolveConfinedFile(extDir, relative) ?: return null
        if (!target.isFile) return null
        return "https://$EXTENSION_VIRTUAL_HOST/${ext.id}/$relative"
    }

    fun interceptExtensionAssetRequest(ext: InstalledExtension, requestUrl: String): WebResourceResponse? {
        val uri = runCatching { Uri.parse(requestUrl) }.getOrNull() ?: return null
        if (!uri.host.equals(EXTENSION_VIRTUAL_HOST, ignoreCase = true)) return null
        val extDir = extensionDir(ext.id) ?: return null
        val path = uri.path?.trimStart('/').orEmpty()
        val prefix = "${ext.id}/"
        if (!path.startsWith(prefix)) return null
        val relativePath = path.removePrefix(prefix).ifBlank { "index.html" }
        val file = resolveConfinedFile(extDir, relativePath) ?: return null
        if (!file.isFile) return null

        val mime = guessMimeType(file.name)
        if (mime == "text/html") {
            val manifest = ManifestV3Parser.parse(ext.manifestJson).getOrNull()
            val html = file.readText(StandardCharsets.UTF_8)
            val shimScript = if (manifest != null) {
                val runtimeBody = backgroundHost?.buildExtensionRuntimeHeaderScript(
                    extension = ext,
                    manifest = manifest,
                    isBackgroundContext = false
                ) ?: "${buildScopedChromeShimJs(ext, manifest)};window.chrome=__shimChrome;"
                "<script>$runtimeBody</script>"
            } else {
                ""
            }
            val injectedHtml = when {
                shimScript.isEmpty() -> html
                html.contains("<head>", ignoreCase = true) -> {
                    Regex("<head>", RegexOption.IGNORE_CASE).replaceFirst(html, "<head>\n$shimScript")
                }
                else -> "$shimScript\n$html"
            }
            return WebResourceResponse("text/html", "utf-8", ByteArrayInputStream(injectedHtml.toByteArray(StandardCharsets.UTF_8)))
        }
        return runCatching {
            WebResourceResponse(mime, "utf-8", FileInputStream(file))
        }.getOrNull()
    }

    fun loadI18nMessages(ext: InstalledExtension): Map<String, String> {
        val extDir = extensionDir(ext.id) ?: return emptyMap()
        val defaultLocale = ManifestV3Parser.parse(ext.manifestJson).getOrNull()?.defaultLocale
            ?.takeIf { it.isNotBlank() } ?: "en"
        val file = listOf(
            File(extDir, "_locales/$defaultLocale/messages.json"),
            File(extDir, "_locales/en/messages.json"),
            File(extDir, "_locales/en_US/messages.json")
        ).firstOrNull { it.isFile } ?: return emptyMap()

        return runCatching {
            val json = JSONObject(file.readText(StandardCharsets.UTF_8))
            buildMap {
                val keys = json.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    val msg = json.optJSONObject(k)?.optString("message").orEmpty()
                    if (msg.isNotBlank()) put(k.lowercase(Locale.ROOT), msg)
                }
            }
        }.getOrDefault(emptyMap())
    }

    fun buildSandboxedPopupHtml(ext: InstalledExtension): String {
        val manifest = ManifestV3Parser.parse(ext.manifestJson).getOrNull()
        val bodyHtml = manifest?.action?.popupHtml?.takeIf { it.isNotBlank() }
            ?: "<h3>${ext.name}</h3><p>${ext.description}</p><p>Version ${ext.version}</p>"
        return """
            <!DOCTYPE html>
            <html>
            <head>
              <meta charset="utf-8" />
              <meta name="viewport" content="width=device-width, initial-scale=1.0" />
              <meta http-equiv="Content-Security-Policy" content="default-src 'self' 'unsafe-inline'; script-src 'unsafe-inline'; object-src 'none';" />
              <style>
                body { font-family: system-ui, sans-serif; padding: 16px; margin: 0; background: #F7F9FC; color: #0F172A; }
                .card { background: #fff; border-radius: 14px; padding: 14px; border: 1px solid #DCE3EE; }
                button { background: #246BFD; color: #fff; border: 0; border-radius: 10px; padding: 10px 14px; font-weight: 600; }
              </style>
            </head>
            <body>
              <div class="card">$bodyHtml</div>
            </body>
            </html>
        """.trimIndent()
    }

    fun buildSandboxedOptionsHtml(ext: InstalledExtension): String {
        val manifest = ManifestV3Parser.parse(ext.manifestJson).getOrNull()
        val bodyHtml = manifest?.optionsUi?.optionsHtml?.takeIf { it.isNotBlank() }
            ?: "<h3>${ext.name} Options</h3><p>Manage extension permissions and toggle status in Extension Center.</p>"
        return """
            <!DOCTYPE html>
            <html>
            <head>
              <meta charset="utf-8" />
              <meta name="viewport" content="width=device-width, initial-scale=1.0" />
              <meta http-equiv="Content-Security-Policy" content="default-src 'self' 'unsafe-inline'; object-src 'none';" />
              <style>
                body { font-family: system-ui, sans-serif; padding: 16px; background: #F7F9FC; color: #0F172A; }
                .card { background: #fff; border-radius: 14px; padding: 16px; border: 1px solid #DCE3EE; }
              </style>
            </head>
            <body><div class="card">$bodyHtml</div></body>
            </html>
        """.trimIndent()
    }

    private fun buildCssInjectionScript(
        extensionId: String,
        cssPaths: List<String>,
        extDir: File
    ): String? {
        if (cssPaths.isEmpty()) return null
        val cssBuilder = StringBuilder()
        cssPaths.forEach { rel ->
            val file = resolveConfinedFile(extDir, rel) ?: return@forEach
            if (file.isFile && file.length() <= MAX_INJECTED_FILE_BYTES) {
                cssBuilder.append(file.readText(StandardCharsets.UTF_8)).append('\n')
            }
        }
        val cssText = cssBuilder.toString()
        if (cssText.isBlank()) return null
        val quoted = JSONObject.quote(cssText)
        return """
            (function(){
              var id = 'nbrowser-ext-css-$extensionId';
              if (document.getElementById(id)) return;
              var st = document.createElement('style');
              st.id = id;
              st.textContent = $quoted;
              (document.head || document.documentElement).appendChild(st);
            })();
        """.trimIndent()
    }

    private fun buildFileJsInjectionScript(
        ext: InstalledExtension,
        manifest: ExtensionManifest,
        jsPaths: List<String>,
        extDir: File
    ): String? {
        if (jsPaths.isEmpty()) return null
        val combined = StringBuilder()
        jsPaths.forEach { rel ->
            val file = resolveConfinedFile(extDir, rel) ?: return@forEach
            if (file.isFile && file.length() <= MAX_INJECTED_FILE_BYTES) {
                combined.append("\n/* ").append(file.name).append(" */\n")
                combined.append(file.readText(StandardCharsets.UTF_8)).append('\n')
            }
        }
        val code = combined.toString()
        if (code.isBlank()) return null

        val shimJs = buildScopedChromeShimJs(ext, manifest)
        return """
            (function() {
              $shimJs
              var chrome = __shimChrome;
              $code
            })();
        """.trimIndent()
    }

    private fun buildScopedChromeShimJs(ext: InstalledExtension, manifest: ExtensionManifest): String {
        val manifestQuoted = JSONObject.quote(ext.manifestJson)
        val extIdQuoted = JSONObject.quote(ext.id)
        val nameQuoted = JSONObject.quote(manifest.name)
        val versionQuoted = JSONObject.quote(manifest.version)

        return """
            var __extId = $extIdQuoted;
            var __prefix = '__nb_ext_' + __extId + '_';
            var __shimChrome = window.chrome || {};
            if (!__shimChrome.runtime) {
              __shimChrome.runtime = {
                id: __extId,
                getManifest: function() { try { return JSON.parse($manifestQuoted); } catch(e) { return { name: $nameQuoted, version: $versionQuoted, manifest_version: 3 }; } },
                getURL: function(p) { return 'https://$EXTENSION_VIRTUAL_HOST/' + __extId + '/' + String(p || '').replace(/^\/+/, ''); },
                sendMessage: function(msg, cb) { if (typeof cb === 'function') cb({ ok: false, note: 'Scoped Android runtime' }); return Promise.resolve({ ok: false }); },
                onMessage: { addListener: function(){}, removeListener: function(){} }
              };
            }
            if (!__shimChrome.storage) {
              __shimChrome.storage = {
                local: {
                  get: function(keys, cb) {
                    var res = {};
                    var list = Array.isArray(keys) ? keys : (typeof keys === 'string' ? [keys] : (keys && typeof keys === 'object' ? Object.keys(keys) : []));
                    list.forEach(function(k) {
                      var raw = localStorage.getItem(__prefix + k);
                      if (raw !== null) { try { res[k] = JSON.parse(raw); } catch(e) { res[k] = raw; } }
                      else if (keys && typeof keys === 'object' && !Array.isArray(keys) && k in keys) { res[k] = keys[k]; }
                    });
                    if (typeof cb === 'function') cb(res);
                    return Promise.resolve(res);
                  },
                  set: function(items, cb) {
                    if (items && typeof items === 'object') {
                      Object.keys(items).forEach(function(k) {
                        localStorage.setItem(__prefix + k, JSON.stringify(items[k]));
                      });
                    }
                    if (typeof cb === 'function') cb();
                    return Promise.resolve();
                  },
                  remove: function(keys, cb) {
                    var list = Array.isArray(keys) ? keys : [keys];
                    list.forEach(function(k) { localStorage.removeItem(__prefix + k); });
                    if (typeof cb === 'function') cb();
                    return Promise.resolve();
                  },
                  clear: function(cb) {
                    Object.keys(localStorage).forEach(function(k) { if (k.indexOf(__prefix) === 0) localStorage.removeItem(k); });
                    if (typeof cb === 'function') cb();
                    return Promise.resolve();
                  }
                }
              };
            }
            if (!__shimChrome.i18n) {
              __shimChrome.i18n = { getMessage: function(k) { return k || ''; } };
            }
        """.trimIndent()
    }

    private fun loadRuleResourceDomains(manifest: ExtensionManifest, extDir: File): Set<String> {
        val dnr = manifest.declarativeNetRequest ?: return emptySet()
        val domains = linkedSetOf<String>()
        dnr.ruleResources.filter { it.enabled && it.path.isNotBlank() }.forEach { res ->
            val file = resolveConfinedFile(extDir, res.path) ?: return@forEach
            if (!file.isFile) return@forEach
            runCatching {
                val rules = JSONArray(file.readText(StandardCharsets.UTF_8))
                for (i in 0 until rules.length()) {
                    val rule = rules.optJSONObject(i) ?: continue
                    if (rule.optJSONObject("action")?.optString("type") != "block") continue
                    val cond = rule.optJSONObject("condition") ?: continue
                    val reqDomains = cond.optJSONArray("requestDomains")
                    if (reqDomains != null) {
                        for (j in 0 until reqDomains.length()) {
                            val d = reqDomains.optString(j).trim().lowercase(Locale.ROOT)
                            if (d.isNotBlank()) domains += d
                        }
                    }
                    val filter = cond.optString("urlFilter").trim()
                    if (filter.startsWith("||")) {
                        val host = filter.removePrefix("||")
                            .substringBefore("/")
                            .substringBefore("^")
                            .substringBefore("*")
                            .trim()
                            .lowercase(Locale.ROOT)
                        if (host.contains('.')) domains += host
                    }
                }
            }
        }
        return domains
    }

    private fun resolveConfinedFile(root: File, relativePath: String): File? {
        val clean = relativePath.trimStart('/')
        if (clean.isEmpty()) return null
        val target = File(root, clean)
        val canonicalRoot = runCatching { root.canonicalPath }.getOrNull() ?: return null
        val canonicalTarget = runCatching { target.canonicalPath }.getOrNull() ?: return null
        return if (canonicalTarget.startsWith(canonicalRoot + File.separator)) target else null
    }

    private fun guessMimeType(fileName: String): String {
        val ext = fileName.substringAfterLast('.', "").lowercase(Locale.ROOT)
        return when (ext) {
            "html", "htm" -> "text/html"
            "js", "mjs" -> "application/javascript"
            "css" -> "text/css"
            "json" -> "application/json"
            "svg" -> "image/svg+xml"
            "png" -> "image/png"
            "jpg", "jpeg" -> "image/jpeg"
            "webp" -> "image/webp"
            else -> MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "application/octet-stream"
        }
    }

    internal fun patternMatchesUrl(pattern: String, url: String): Boolean {
        if (pattern == "<all_urls>" || pattern == "*://*/*") return true
        val regexStr = pattern
            .replace(".", "\\.")
            .replace("*", ".*")
        return runCatching { Regex("^$regexStr$").matches(url) }.getOrDefault(false)
    }

    companion object {
        const val EXTENSION_VIRTUAL_HOST = "nbrowser-ext.local"
        private const val MAX_INJECTED_FILE_BYTES = 1024 * 1024L
    }
}

object VerifiedExtensionCatalog {
    val catalog: List<CatalogExtensionPackage> = listOf(
        CatalogExtensionPackage(
            id = "ext_dark_reader_lite",
            sourceUrl = "nbrowser://verified-catalog/dark-reader-lite",
            expectedSha256 = "",
            verifiedSignature = true,
            manifestJson = """
                {
                  "manifest_version": 3,
                  "name": "Night Veil Reader",
                  "version": "1.4.2",
                  "description": "Applies a gentle dark CSS filter to bright web pages for comfortable night reading.",
                  "author": "N Browser Verified Labs",
                  "permissions": ["scripting", "storage"],
                  "host_permissions": ["*://*/*"],
                  "content_scripts": [
                    {
                      "matches": ["*://*/*"],
                      "run_at": "document_idle",
                      "inlineCode": "if(!document.getElementById('nb-night-veil')){var s=document.createElement('style');s.id='nb-night-veil';s.textContent='html{filter:invert(0.92) hue-rotate(180deg);background:#111!important;}img,video{filter:invert(1) hue-rotate(180deg);}';document.head.appendChild(s);}"
                    }
                  ],
                  "action": {
                    "default_title": "Night Veil Reader",
                    "default_popup": "popup.html",
                    "popupHtml": "<h3>Night Veil Reader</h3><p>Active on matching pages. Darkens bright backgrounds while preserving images and video colors.</p>"
                  },
                  "options_ui": {
                    "page": "options.html",
                    "optionsHtml": "<h3>Night Veil Preferences</h3><p>Contrast profile: Balanced OLED Dark (92% inversion).</p>"
                  }
                }
            """.trimIndent()
        ),
        CatalogExtensionPackage(
            id = "ext_privacy_shield",
            sourceUrl = "nbrowser://verified-catalog/privacy-shield",
            expectedSha256 = "",
            verifiedSignature = true,
            manifestJson = """
                {
                  "manifest_version": 3,
                  "name": "Tracker Shield DNR",
                  "version": "2.1.0",
                  "description": "Blocks common telemetry and ad-beacon hosts via scoped Declarative Net Request rules.",
                  "author": "N Browser Verified Labs",
                  "permissions": ["declarativeNetRequest", "storage"],
                  "declarative_net_request": {
                    "blockedDomains": ["doubleclick.net", "googletagmanager.com", "scorecardresearch.com", "taboola.com", "outbrain.com"]
                  },
                  "action": {
                    "default_title": "Tracker Shield DNR",
                    "default_popup": "popup.html",
                    "popupHtml": "<h3>Tracker Shield DNR</h3><p>Blocking 5 high-volume telemetry domains at the request interceptor layer.</p>"
                  }
                }
            """.trimIndent()
        ),
        CatalogExtensionPackage(
            id = "ext_focus_a11y",
            sourceUrl = "nbrowser://verified-catalog/focus-a11y",
            expectedSha256 = "",
            verifiedSignature = true,
            manifestJson = """
                {
                  "manifest_version": 3,
                  "name": "Focus Outline & Typography",
                  "version": "1.0.5",
                  "description": "Enhances keyboard focus indicators and improves paragraph line-height for readability.",
                  "author": "Open Accessibility Guild",
                  "permissions": ["scripting", "activeTab"],
                  "content_scripts": [
                    {
                      "matches": ["*://*/*"],
                      "run_at": "document_idle",
                      "inlineCode": "if(!document.getElementById('nb-a11y-focus')){var s=document.createElement('style');s.id='nb-a11y-focus';s.textContent='*:focus{outline:3px solid #246BFD !important;outline-offset:2px !important;}p{line-height:1.65 !important;}';document.head.appendChild(s);}"
                    }
                  ],
                  "action": {
                    "default_title": "Focus Outline",
                    "default_popup": "popup.html",
                    "popupHtml": "<h3>Focus Outline &amp; Typography</h3><p>High-contrast focus rings and 1.65x paragraph spacing active.</p>"
                  }
                }
            """.trimIndent()
        ),
        CatalogExtensionPackage(
            id = "ext_dev_inspector",
            sourceUrl = "nbrowser://verified-catalog/dev-inspector",
            expectedSha256 = "",
            verifiedSignature = true,
            manifestJson = """
                {
                  "manifest_version": 3,
                  "name": "Page Meta & Link Inspector",
                  "version": "1.3.0",
                  "description": "Annotates page canonical URL and link count in a subtle corner badge for web developers.",
                  "author": "N Browser DevTools",
                  "permissions": ["scripting", "tabs", "storage"],
                  "content_scripts": [
                    {
                      "matches": ["*://*/*"],
                      "run_at": "document_idle",
                      "inlineCode": "if(!document.getElementById('nb-dev-badge')){var d=document.createElement('div');d.id='nb-dev-badge';d.style.cssText='position:fixed;bottom:10px;right:10px;z-index:99999;background:#10141C;color:#35B7A4;padding:6px 10px;border-radius:8px;font:12px monospace;opacity:0.9;';d.textContent='Links: '+document.links.length+' | Scripts: '+document.scripts.length;document.body.appendChild(d);}"
                    }
                  ],
                  "action": {
                    "default_title": "Meta Inspector",
                    "default_popup": "popup.html",
                    "popupHtml": "<h3>Page Meta Inspector</h3><p>Displays DOM link &amp; script counts on visited pages.</p>"
                  }
                }
            """.trimIndent()
        ),
        CatalogExtensionPackage(
            id = "ext_media_capture_audit",
            sourceUrl = "nbrowser://verified-catalog/media-capture-audit",
            expectedSha256 = "",
            verifiedSignature = true,
            manifestJson = """
                {
                  "manifest_version": 3,
                  "name": "Audio & Tab Capture Helper",
                  "version": "1.1.0",
                  "description": "Demonstrates honest MV3 compatibility reporting when an extension requests desktop/tabCapture APIs unavailable on Android.",
                  "author": "WebExtensions Compatibility Lab",
                  "permissions": ["storage", "tabCapture"],
                  "action": {
                    "default_title": "Audio Helper",
                    "default_popup": "popup.html",
                    "popupHtml": "<h3>Compatibility Notice</h3><p>chrome.tabCapture is unsupported on Android and safely disabled.</p>"
                  }
                }
            """.trimIndent()
        )
    )
}
