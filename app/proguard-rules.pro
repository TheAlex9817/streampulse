# Keep data entities so serializers can access their fields via reflection.
-keepclassmembers class com.iptvplayer.** {
    <fields>;
}

# Keep the application class (ImageLoaderFactory) so Coil keeps its configured
# client with the app's User-Agent in release builds.
-keep class com.iptvplayer.IptvApplication { *; }

# Room and Hilt generate code; their keep rules ship inside the libraries.
-keepattributes *Annotation*, Signature, InnerClasses, EnclosingMethod
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# Media3 / ExoPlayer
-dontwarn org.checkerframework.**
-dontwarn com.google.errorprone.annotations.**

# kotlinx.serialization: the generated serializer is looked up by reflection.
-keepattributes RuntimeVisibleAnnotations, AnnotationDefault
-if @kotlinx.serialization.Serializable class **
-keepclassmembers class <1> {
    static <1>$Companion Companion;
}
-keep,includedescriptorclasses class com.iptvplayer.**$$serializer { *; }
-keepclassmembers class com.iptvplayer.** {
    *** Companion;
}
-keepclasseswithmembers class com.iptvplayer.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# The enums are stored by name in the database and in the backup file, and read
# back with valueOf: R8 must not rename the constants, or every stored row
# falls back to the default (every movie would become a live channel).
-keepclassmembers enum com.iptvplayer.** {
    public static **[] values();
    public static ** valueOf(java.lang.String);
    public static ** <fields>;
}

# Room: the generated implementations are instantiated by name.
-keep class * extends androidx.room.RoomDatabase { <init>(); }
-keep @androidx.room.Entity class * { *; }

# Hilt / Dagger: the generated factories and members are referenced by name.
-keep class dagger.hilt.** { *; }
-keep class * extends dagger.hilt.android.internal.managers.ApplicationComponentManager { *; }
-keepclasseswithmembers,includedescriptorclasses class * {
    @dagger.hilt.* <methods>;
}

# Coil: keep the loader, decoders and fetchers so release builds actually
# download and decode images (R8 was dropping them and logos/covers vanished).
-keep class coil.** { *; }
-keep class coil.compose.** { *; }
-keep class * implements coil.ImageLoaderFactory { *; }
-keep class * implements coil.decode.Decoder { *; }
-keep class * implements coil.fetch.Fetcher { *; }
-dontwarn coil.**

# OkHttp / Okio: keep the client used by Coil and the app.
-keep class okhttp3.** { *; }
-keep class okio.** { *; }
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn org.conscrypt.**
