# N Browser

**N Browser** (`com.nbrowser.android`) is a modular, security-first Android web browser built with **Kotlin**, **Jetpack Compose**, **Material 3**, **Room**, **Android Keystore**, **CameraX**, **Firebase AI Logic**, and optional user-controlled **Firebase Cloud Sync**.

## Implemented Features
- **Browser Home & Main Browser**: Custom geometric branding, voice & QR omnibox input, search suggestions, quick shortcuts, top sites, HTTPS-first enforcement, Safe Browsing, tracking protection, pop-up blocking, desktop site toggle, reader mode, find-in-page, fullscreen video, Picture-in-Picture, screenshot, offline web archive (`.mht`), and printing.
- **Engine Abstraction (`BrowserEngine`)**: Isolated browser engine interface with a clearly labeled prototype Android WebView adapter (`WebViewPrototypeAdapter`) and a C++/JNI native Chromium integration bridge (`chromium-integration/`, targeting Chromium `134.0.6998.135`).
- **Tab Manager**: Grid previews, tab groups, private (incognito) tabs excluded from history, close individual/all tabs, and recently closed tab restoration.
- **Extension Center (Manifest V3)**: Strict MV3 parser/validator, SHA-256 verification, verified catalog + custom manifest sideloading, explicit per-permission approval, sandboxed popup/options containers, and a transparent API compatibility matrix.
- **Download Manager**: HTTP/HTTPS streaming downloads with progress, live speed, ETA, pause/resume (Range), retry, cancel, dangerous-extension warnings, and `FileProvider` open/share intents.
- **Bookmarks, History & Password Vault**: Foldered bookmarks with JSON import/export, date-bucketed history with time-range clearing, and hardware-backed AES-256-GCM Password Manager protected by `BiometricPrompt`.
- **Optional Cloud Sync & N Assistant**: Opt-in Google Sign-In (`CredentialManager`) syncing bookmarks, standard history, and preferences to user-scoped Firestore; user-triggered page summarization, explanation, Q&A, translation, and study notes via Firebase AI Logic.

## Documentation
- [Architecture](docs/architecture/ARCHITECTURE.md)
- [Chromium Integration Guide](docs/chromium-build/CHROMIUM_INTEGRATION.md)
- [Compatibility Report](docs/COMPATIBILITY_REPORT.md)
- [Security Checklist](docs/security/SECURITY_CHECKLIST.md)
- [Production Checklist](docs/PRODUCTION_CHECKLIST.md)

## Build & Test
```bash
./scripts/build-apk-aab.sh
```
