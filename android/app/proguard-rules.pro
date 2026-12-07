# R8/ProGuard — «Свой тыл» v2

# --- kotlinx.serialization ---
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class ru.svoytil.v2.** {
    *** Companion;
}
-keepclasseswithmembers class ru.svoytil.v2.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class ru.svoytil.v2.**$$serializer { *; }
-keepclassmembers class ru.svoytil.v2.** {
    *** Companion;
}
-keepclasseswithmembers class ru.svoytil.v2.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# --- Retrofit ---
-keepattributes Signature, Exceptions
-keep,allowobfuscation,allowshrinking interface retrofit2.Call
-dontwarn retrofit2.KotlinExtensions
-dontwarn okhttp3.internal.platform.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**

# --- Room ---
-keep class * extends androidx.room.RoomDatabase
-dontwarn androidx.room.paging.**

# --- Vosk ---
-keep class org.vosk.** { *; }
