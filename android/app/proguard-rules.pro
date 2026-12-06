# kotlinx.serialization keeps its serializers on the companion; R8 needs telling.
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.**
-keepclassmembers class org.navgurukul.ragaclock.data.** {
    *** Companion;
}
-keepclasseswithmembers class org.navgurukul.ragaclock.data.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# The YouTube player bridges to JavaScript in a WebView.
-keep class com.pierfrancescosoffritti.androidyoutubeplayer.** { *; }
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}
