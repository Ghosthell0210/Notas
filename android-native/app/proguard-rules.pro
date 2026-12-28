# Claridad Notes R8 / ProGuard rules
-keepattributes *Annotation*, Signature, InnerClasses, EnclosingMethod

# kotlinx.serialization (official rules)
-keepattributes RuntimeVisibleAnnotations, AnnotationDefault
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep class com.claridad.notes.data.model.** { *; }
-keep class com.claridad.notes.data.backup.** { *; }
-keepclassmembers class com.claridad.notes.data.model.** {
    *** Companion;
}
-keepclassmembers class com.claridad.notes.data.backup.** {
    *** Companion;
}
-keepclasseswithmembers class com.claridad.notes.data.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# Room entities and database
-keep class com.claridad.notes.data.local.** { *; }

# OkHttp optional platform classes (avoid harmless R8 warnings)
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn javax.annotation.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
