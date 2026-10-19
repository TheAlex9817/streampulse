# Keep data entities so serializers can access their fields via reflection.
-keepclassmembers class com.iptvplayer.** {
    <fields>;
}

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

# Coil
-dontwarn coil.**

# OkHttp
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn org.conscrypt.**
