# Keep kotlinx.serialization generated serializers
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.opencodego.chat.**$$serializer { *; }
-keepclassmembers class com.opencodego.chat.** {
    *** Companion;
}
-keepclasseswithmembers class com.opencodego.chat.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# Keep app data models / enums intact for kotlinx.serialization and stored preference names
-keep class com.opencodego.chat.data.model.** { *; }
-keep enum com.opencodego.chat.data.prefs.ThemeMode { *; }

# OkHttp
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
-dontwarn javax.annotation.**

# PDFBox-Android
-dontwarn org.apache.pdfbox.**
-dontwarn org.apache.commons.logging.**
-dontwarn com.gemalto.jp2.**
-keep class org.apache.pdfbox.** { *; }
-keep class com.tom_roush.** { *; }
-keep class org.apache.commons.logging.** { *; }
