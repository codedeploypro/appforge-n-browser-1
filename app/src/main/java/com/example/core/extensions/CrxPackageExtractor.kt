package com.example.core.extensions

import com.example.core.browser.engine.ChromiumEngineContract
import com.example.core.network.NetworkClientProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.Locale
import java.util.UUID
import java.util.zip.ZipInputStream

data class UnpackedCrxPackage(
    val extensionId: String,
    val sourceUrl: String,
    val sha256: String,
    val packageFormat: String,
    val hasCrxSignatureHeader: Boolean,
    val manifestJson: String,
    val unpackedDir: File,
    val staticBlockedDomains: List<String> = emptyList()
)

object CrxUrlUtils {
    private val DIRECT_ID_REGEX = Regex("^[a-p]{32}$")
    private val DETAIL_URL_REGEX = Regex(
        """https?://(?:chromewebstore\.google\.com|chrome\.google\.com/webstore)/detail/(?:[^/?#]+/)?([a-p]{32})(?:[/?#]|$)""",
        RegexOption.IGNORE_CASE
    )

    fun extractChromeWebStoreId(input: String): String? {
        val trimmed = input.trim()
        if (trimmed.isEmpty()) return null
        val lower = trimmed.lowercase(Locale.ROOT)
        if (DIRECT_ID_REGEX.matches(lower)) return lower
        return DETAIL_URL_REGEX.find(trimmed)?.groupValues?.getOrNull(1)?.lowercase(Locale.ROOT)
    }

    fun isChromeWebStoreDetailUrl(url: String): Boolean =
        DETAIL_URL_REGEX.containsMatchIn(url.trim())

    fun buildCrxDownloadUrl(
        extensionId: String,
        prodVersion: String = ChromiumEngineContract.TARGET_CHROMIUM_MILESTONE
    ): String {
        val cleanId = extensionId.trim().lowercase(Locale.ROOT)
        return "https://clients2.google.com/service/update2/crx" +
            "?response=redirect" +
            "&prodversion=$prodVersion" +
            "&acceptformat=crx2,crx3" +
            "&x=id%3D$cleanId%26installsource%3Dondemand%26uc"
    }
}

class CrxPackageExtractor(
    private val httpClient: OkHttpClient = NetworkClientProvider.secureHttpClient
) {
    suspend fun downloadFromChromeWebStore(
        rawUrlOrId: String,
        extensionsRootDir: File
    ): Result<UnpackedCrxPackage> = withContext(Dispatchers.IO) {
        runCatching {
            val extId = CrxUrlUtils.extractChromeWebStoreId(rawUrlOrId)
                ?: throw IllegalArgumentException(
                    "Enter a valid Chrome Web Store extension URL or 32-character extension ID."
                )
            val downloadUrl = CrxUrlUtils.buildCrxDownloadUrl(extId)
            val bytes = fetchCrxBytes(downloadUrl, extId)
            unpackBytesInternal(
                bytes = bytes,
                sourceUrl = "https://chromewebstore.google.com/detail/$extId",
                extensionId = extId,
                extensionsRootDir = extensionsRootDir
            )
        }
    }

    suspend fun downloadFromCrxUrl(
        crxUrl: String,
        extensionsRootDir: File
    ): Result<UnpackedCrxPackage> = withContext(Dispatchers.IO) {
        runCatching {
            if (!crxUrl.startsWith("https://", ignoreCase = true)) {
                throw SecurityException("Only HTTPS .crx extension packages are permitted.")
            }
            val extractedId = Regex("(?:%3D|[?&]id=)([a-p]{32})", RegexOption.IGNORE_CASE)
                .find(crxUrl)?.groupValues?.getOrNull(1)?.lowercase(Locale.ROOT)
                ?: "cws_${UUID.randomUUID().toString().replace("-", "").take(12)}"
            val bytes = fetchCrxBytes(crxUrl, extractedId)
            unpackBytesInternal(
                bytes = bytes,
                sourceUrl = crxUrl,
                extensionId = extractedId,
                extensionsRootDir = extensionsRootDir
            )
        }
    }

    private fun fetchCrxBytes(downloadUrl: String, extId: String): ByteArray {
        val request = Request.Builder()
            .url(downloadUrl)
            .header(
                "User-Agent",
                "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/${ChromiumEngineContract.TARGET_CHROMIUM_MILESTONE} Mobile Safari/537.36"
            )
            .build()

        return httpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw IllegalStateException(
                    "Chrome Web Store returned HTTP ${response.code} for extension $extId."
                )
            }
            val body = response.body ?: throw IllegalStateException("Empty CRX package response.")
            val len = body.contentLength()
            if (len > MAX_PACKAGE_BYTES) {
                throw SecurityException("Extension package exceeds 25 MB mobile safety limit.")
            }
            val raw = body.bytes()
            if (raw.size > MAX_PACKAGE_BYTES) {
                throw SecurityException("Extension package exceeds 25 MB mobile safety limit.")
            }
            raw
        }
    }

    suspend fun unpackBytes(
        bytes: ByteArray,
        sourceUrl: String,
        extensionId: String = "cws_${UUID.randomUUID().toString().replace("-", "").take(12)}",
        extensionsRootDir: File
    ): Result<UnpackedCrxPackage> = withContext(Dispatchers.IO) {
        runCatching {
            unpackBytesInternal(
                bytes = bytes,
                sourceUrl = sourceUrl,
                extensionId = extensionId,
                extensionsRootDir = extensionsRootDir
            )
        }
    }

    private fun unpackBytesInternal(
        bytes: ByteArray,
        sourceUrl: String,
        extensionId: String,
        extensionsRootDir: File
    ): UnpackedCrxPackage {
        if (bytes.size < 12) {
            throw IllegalArgumentException("File is too small to be a valid CRX or ZIP extension package.")
        }
        if (bytes.size > MAX_PACKAGE_BYTES) {
            throw SecurityException("Extension package exceeds 25 MB limit.")
        }

        val sha256 = computeSha256(bytes)
        val (zipOffset, format, hasCrxHeader) = locateZipPayload(bytes)

        extensionsRootDir.mkdirs()
        val stagingDir = File(extensionsRootDir, ".staging_${extensionId}_${System.currentTimeMillis()}")
        val finalDir = File(extensionsRootDir, extensionId)
        if (stagingDir.exists()) stagingDir.deleteRecursively()
        stagingDir.mkdirs()

        try {
            extractZipSafely(
                zipBytes = bytes,
                offset = zipOffset,
                destDir = stagingDir
            )

            val manifestFile = File(stagingDir, "manifest.json")
            if (!manifestFile.isFile) {
                throw IllegalArgumentException("Extension package is missing manifest.json.")
            }

            val rawManifest = manifestFile.readText(StandardCharsets.UTF_8)
            val resolvedManifest = resolveI18nPlaceholders(rawManifest, stagingDir)
            if (resolvedManifest != rawManifest) {
                manifestFile.writeText(resolvedManifest, StandardCharsets.UTF_8)
            }

            val parsed = ManifestV3Parser.parse(resolvedManifest).getOrThrow()
            val dnrDomains = parseDeclarativeNetRequestFiles(parsed, stagingDir)

            if (finalDir.exists()) finalDir.deleteRecursively()
            if (!stagingDir.renameTo(finalDir)) {
                stagingDir.copyRecursively(finalDir, overwrite = true)
                stagingDir.deleteRecursively()
            }

            return UnpackedCrxPackage(
                extensionId = extensionId,
                sourceUrl = sourceUrl,
                sha256 = sha256,
                packageFormat = format,
                hasCrxSignatureHeader = hasCrxHeader,
                manifestJson = resolvedManifest,
                unpackedDir = finalDir,
                staticBlockedDomains = dnrDomains
            )
        } catch (t: Throwable) {
            stagingDir.deleteRecursively()
            throw t
        }
    }

    private data class CrxHeaderInfo(
        val zipOffset: Int,
        val format: String,
        val hasCrxSignatureHeader: Boolean
    )

    private fun locateZipPayload(bytes: ByteArray): CrxHeaderInfo {
        // Check ZIP local file header ("PK\x03\x04")
        if (bytes[0] == 0x50.toByte() && bytes[1] == 0x4B.toByte() &&
            bytes[2] == 0x03.toByte() && bytes[3] == 0x04.toByte()
        ) {
            return CrxHeaderInfo(zipOffset = 0, format = "ZIP", hasCrxSignatureHeader = false)
        }

        // Check CRX magic ("Cr24")
        if (bytes[0] == 0x43.toByte() && bytes[1] == 0x72.toByte() &&
            bytes[2] == 0x32.toByte() && bytes[3] == 0x34.toByte()
        ) {
            val version = readLittleEndianUInt32(bytes, 4)
            return when (version) {
                3L -> {
                    val headerLen = readLittleEndianUInt32(bytes, 8).toInt()
                    val offset = 12 + headerLen
                    if (headerLen <= 0 || offset < 12 || offset >= bytes.size - 4) {
                        throw IllegalArgumentException("Corrupt CRX3 header length.")
                    }
                    verifyZipMagicAt(bytes, offset)
                    CrxHeaderInfo(
                        zipOffset = offset,
                        format = "CRX3",
                        hasCrxSignatureHeader = true
                    )
                }
                2L -> {
                    if (bytes.size < 16) throw IllegalArgumentException("Truncated CRX2 header.")
                    val pubKeyLen = readLittleEndianUInt32(bytes, 8).toInt()
                    val sigLen = readLittleEndianUInt32(bytes, 12).toInt()
                    val offset = 16 + pubKeyLen + sigLen
                    if (pubKeyLen < 0 || sigLen < 0 || offset < 16 || offset >= bytes.size - 4) {
                        throw IllegalArgumentException("Corrupt CRX2 header lengths.")
                    }
                    verifyZipMagicAt(bytes, offset)
                    CrxHeaderInfo(
                        zipOffset = offset,
                        format = "CRX2",
                        hasCrxSignatureHeader = pubKeyLen > 0 && sigLen > 0
                    )
                }
                else -> throw IllegalArgumentException("Unsupported CRX version: $version")
            }
        }

        throw IllegalArgumentException("Unsupported package format. Expected a .crx or .zip extension.")
    }

    private fun verifyZipMagicAt(bytes: ByteArray, offset: Int) {
        if (bytes[offset] != 0x50.toByte() || bytes[offset + 1] != 0x4B.toByte()) {
            throw IllegalArgumentException("Invalid ZIP archive payload inside CRX container.")
        }
    }

    private fun readLittleEndianUInt32(bytes: ByteArray, offset: Int): Long {
        return ByteBuffer.wrap(bytes, offset, 4)
            .order(ByteOrder.LITTLE_ENDIAN)
            .int
            .toLong() and 0xFFFFFFFFL
    }

    private fun extractZipSafely(zipBytes: ByteArray, offset: Int, destDir: File) {
        val canonicalRoot = destDir.canonicalPath
        var entryCount = 0
        var totalUncompressed = 0L
        val buffer = ByteArray(8192)

        ZipInputStream(ByteArrayInputStream(zipBytes, offset, zipBytes.size - offset)).use { zis ->
            while (true) {
                val entry = zis.nextEntry ?: break
                entryCount++
                if (entryCount > MAX_ZIP_ENTRIES) {
                    throw SecurityException("Extension archive exceeds maximum entry limit ($MAX_ZIP_ENTRIES).")
                }
                val targetFile = File(destDir, entry.name)
                val canonicalTarget = targetFile.canonicalPath
                if (canonicalTarget != canonicalRoot &&
                    !canonicalTarget.startsWith(canonicalRoot + File.separator)
                ) {
                    throw SecurityException("Blocked unsafe path traversal entry: ${entry.name}")
                }
                if (entry.isDirectory) {
                    targetFile.mkdirs()
                } else {
                    targetFile.parentFile?.mkdirs()
                    FileOutputStream(targetFile).use { fos ->
                        while (true) {
                            val read = zis.read(buffer)
                            if (read == -1) break
                            totalUncompressed += read
                            if (totalUncompressed > MAX_UNCOMPRESSED_BYTES) {
                                throw SecurityException("Unpacked extension exceeds 50 MB safety limit.")
                            }
                            fos.write(buffer, 0, read)
                        }
                    }
                }
                zis.closeEntry()
            }
        }
    }

    private fun resolveI18nPlaceholders(rawManifest: String, unpackedDir: File): String {
        if (!rawManifest.contains("__MSG_")) return rawManifest
        val defaultLocale = runCatching {
            JSONObject(rawManifest).optString("default_locale", "en")
        }.getOrDefault("en").ifBlank { "en" }

        val candidates = listOf(
            File(unpackedDir, "_locales/$defaultLocale/messages.json"),
            File(unpackedDir, "_locales/en/messages.json"),
            File(unpackedDir, "_locales/en_US/messages.json")
        )
        val messagesFile = candidates.firstOrNull { it.isFile } ?: return rawManifest
        val messagesMap = runCatching {
            val json = JSONObject(messagesFile.readText(StandardCharsets.UTF_8))
            buildMap<String, String> {
                val keys = json.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    val msg = json.optJSONObject(k)?.optString("message").orEmpty()
                    if (msg.isNotBlank()) put(k.lowercase(Locale.ROOT), msg)
                }
            }
        }.getOrDefault(emptyMap())

        if (messagesMap.isEmpty()) return rawManifest
        val pattern = Regex("__MSG_([A-Za-z0-9_@]+)__")
        return pattern.replace(rawManifest) { match ->
            val key = match.groupValues[1].lowercase(Locale.ROOT)
            val resolved = messagesMap[key] ?: return@replace match.value
            val quoted = JSONObject.quote(resolved)
            quoted.substring(1, quoted.length - 1)
        }
    }

    private fun parseDeclarativeNetRequestFiles(
        manifest: ExtensionManifest,
        unpackedDir: File
    ): List<String> {
        val dnr = manifest.declarativeNetRequest ?: return emptyList()
        val domains = linkedSetOf<String>()
        domains += dnr.blockedDomains

        val canonicalRoot = unpackedDir.canonicalPath
        dnr.ruleResources.filter { it.enabled && it.path.isNotBlank() }.forEach { res ->
            val ruleFile = File(unpackedDir, res.path)
            if (!ruleFile.canonicalPath.startsWith(canonicalRoot + File.separator) || !ruleFile.isFile) {
                return@forEach
            }
            runCatching {
                val rules = JSONArray(ruleFile.readText(StandardCharsets.UTF_8))
                for (i in 0 until rules.length()) {
                    val rule = rules.optJSONObject(i) ?: continue
                    val actionType = rule.optJSONObject("action")?.optString("type")
                    if (actionType != "block") continue
                    val condition = rule.optJSONObject("condition") ?: continue

                    val reqDomains = condition.optJSONArray("requestDomains")
                    if (reqDomains != null) {
                        for (j in 0 until reqDomains.length()) {
                            val d = reqDomains.optString(j).trim().lowercase(Locale.ROOT)
                            if (d.isNotBlank()) domains += d
                        }
                    }

                    val urlFilter = condition.optString("urlFilter").trim()
                    extractDomainFromUrlFilter(urlFilter)?.let { domains += it }
                }
            }
        }
        return domains.toList()
    }

    private fun extractDomainFromUrlFilter(filter: String): String? {
        if (filter.isBlank()) return null
        val normalized = filter
            .removePrefix("||")
            .removePrefix("*://")
            .removePrefix("https://")
            .removePrefix("http://")
            .removePrefix("*.")
            .substringBefore("/")
            .substringBefore("^")
            .substringBefore("*")
            .trim()
            .lowercase(Locale.ROOT)
        return normalized.takeIf { it.contains('.') && !it.contains(' ') }
    }

    private fun computeSha256(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return digest.joinToString("") { "%02x".format(it) }
    }

    private companion object {
        const val MAX_PACKAGE_BYTES = 25 * 1024 * 1024
        const val MAX_UNCOMPRESSED_BYTES = 50L * 1024 * 1024
        const val MAX_ZIP_ENTRIES = 2500
    }
}
