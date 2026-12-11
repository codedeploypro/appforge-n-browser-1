package com.example.core.browser.engine

import android.content.Context
import android.util.Log

/**
 * Native Chromium integration contract for the out-of-container Chromium ContentShell/WebLayer
 * native build (see docs/chromium-build/CHROMIUM_INTEGRATION.md and chromium-integration/).
 *
 * When libnbrowser_chromium.so is bundled in jniLibs/, BrowserEngineFactory routes rendering
 * through the native Chromium engine. When absent (such as standard JVM/APK builds without
 * the 40GB Chromium checkout), it transparently reports the prototype Android WebView adapter.
 */
object ChromiumEngineContract {
    const val TARGET_CHROMIUM_MILESTONE = "134.0.6998.135"
    const val NATIVE_LIBRARY_NAME = "nbrowser_chromium"
    const val LICENSE_SPDX = "BSD-3-Clause (Chromium Project)"

    private const val TAG = "ChromiumContract"

    @Volatile
    private var nativeChecked = false
    @Volatile
    private var nativeAvailable = false

    fun isNativeChromiumAvailable(): Boolean {
        if (!nativeChecked) {
            nativeAvailable = try {
                System.loadLibrary(NATIVE_LIBRARY_NAME)
                true
            } catch (t: UnsatisfiedLinkError) {
                Log.i(TAG, "Native Chromium binary not bundled; using labeled WebView prototype adapter.")
                false
            }
            nativeChecked = true
        }
        return nativeAvailable
    }

    fun buildRuntimeDiagnostic(context: Context): String {
        val webViewVersion = runCatching {
            androidx.webkit.WebViewCompat.getCurrentWebViewPackage(context)?.versionName ?: "System WebView"
        }.getOrDefault("System WebView")
        return if (isNativeChromiumAvailable()) {
            "Native Chromium $TARGET_CHROMIUM_MILESTONE ($NATIVE_LIBRARY_NAME)"
        } else {
            "Prototype WebView Adapter ($webViewVersion) • Target: Chromium $TARGET_CHROMIUM_MILESTONE"
        }
    }
}
