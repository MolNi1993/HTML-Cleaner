# WebView print callbacks live in android.print (package-private SDK constructors)
-keep class android.print.PdfPrintCallbacks { *; }
-keep class android.print.PdfPrintCallbacks$* { *; }

# JavaScript bridge interfaces (only used by WebMessageListener, kept defensively)
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}

# OkHttp / Jsoup
-dontwarn okhttp3.internal.platform.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
-dontwarn org.jspecify.annotations.**
-dontwarn javax.annotation.**
-dontwarn com.google.re2j.**
