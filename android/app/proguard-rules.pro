# kotlinx.serialization keeps its serializers on the companion; R8 needs telling.
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.**
-keepclassmembers class org.navgurukul.raga.data.** {
    *** Companion;
}
-keepclasseswithmembers class org.navgurukul.raga.data.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# The YouTube player bridges to JavaScript in a WebView.
-keep class com.pierfrancescosoffritti.androidyoutubeplayer.** { *; }
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}

# Google Analytics for Firebase looks for the advertising ID library, which is left out on purpose.
-dontwarn com.google.android.gms.ads.identifier.**
