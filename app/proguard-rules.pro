# Keep WebView JavaScript bridge methods in release builds
-keepclassmembers class com.example.core.browser.engine.WebViewPrototypeAdapter$CredentialBridge {
    @android.webkit.JavascriptInterface <methods>;
}

# Preserve Firebase Firestore DTOs with @Keep and @DocumentId
-keepattributes Signature,InnerClasses,EnclosingMethod
-keepclassmembers class * {
    @androidx.annotation.Keep *;
}
-keep @androidx.annotation.Keep class * {
    <init>();
    *;
}
