package com.example.core.security

import android.net.Uri
import android.webkit.MimeTypeMap
import java.util.Locale

data class SafeBrowsingVerdict(
    val isSafe: Boolean,
    val reason: String? = null,
    val threatCategory: String? = null
)

object SafeBrowsingPolicy {
    // Known tracking / deceptive test patterns (complements WebView Safe Browsing API)
    private val KNOWN_TRACKER_DOMAINS = setOf(
        "doubleclick.net",
        "google-analytics.com",
        "googletagmanager.com",
        "facebook.net",
        "connect.facebook.net",
        "scorecardresearch.com",
        "adservice.google.com",
        "adsrvr.org",
        "criteo.com"
    )

    private val BLOCKED_TEST_PATTERNS = listOf(
        "testsafebrowsing.appspot.com",
        "malware.testing.google.test",
        "phishing.example.invalid"
    )

    fun evaluateUrl(url: String, safeBrowsingEnabled: Boolean): SafeBrowsingVerdict {
        if (!safeBrowsingEnabled) return SafeBrowsingVerdict(isSafe = true)
        val lower = url.lowercase(Locale.ROOT)
        val host = runCatching { Uri.parse(lower).host.orEmpty() }.getOrDefault("")
        if (BLOCKED_TEST_PATTERNS.any { host.contains(it) || lower.contains(it) }) {
            return SafeBrowsingVerdict(
                isSafe = false,
                reason = "This URL matches a known deceptive or malware test endpoint.",
                threatCategory = "MALWARE_OR_PHISHING"
            )
        }
        if (lower.startsWith("javascript:") || lower.startsWith("vbscript:")) {
            return SafeBrowsingVerdict(
                isSafe = false,
                reason = "Script URL execution from navigation is blocked for security.",
                threatCategory = "SCRIPT_INJECTION"
            )
        }
        return SafeBrowsingVerdict(isSafe = true)
    }

    fun isKnownTrackerUrl(url: String): Boolean {
        val host = runCatching { Uri.parse(url.lowercase(Locale.ROOT)).host.orEmpty() }.getOrDefault("")
        return KNOWN_TRACKER_DOMAINS.any { domain ->
            host == domain || host.endsWith(".$domain")
        }
    }
}

object DownloadValidator {
    private val EXECUTABLE_EXTENSIONS = setOf("apk", "dex", "jar", "so", "exe", "bat", "sh", "msi")

    fun sanitizeFilename(rawName: String, fallbackUrl: String): String {
        val candidate = rawName.ifBlank {
            Uri.parse(fallbackUrl).lastPathSegment?.takeIf { it.isNotBlank() } ?: "download_${System.currentTimeMillis()}"
        }
        return candidate
            .replace(Regex("[\\\\/:*?\"<>|]"), "_")
            .replace("..", "_")
            .take(120)
            .ifBlank { "download_${System.currentTimeMillis()}" }
    }

    fun isPotentiallyDangerousFile(filename: String): Boolean {
        val ext = filename.substringAfterLast('.', "").lowercase(Locale.ROOT)
        return ext in EXECUTABLE_EXTENSIONS
    }

    fun inferMimeType(filename: String, providedMimeType: String?): String {
        if (!providedMimeType.isNullOrBlank() && providedMimeType != "application/octet-stream") {
            return providedMimeType
        }
        val ext = filename.substringAfterLast('.', "").lowercase(Locale.ROOT)
        return MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "application/octet-stream"
    }
}
