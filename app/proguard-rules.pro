# Keep data entities so serializers can access their fields via reflection.
-keepclassmembers class com.iptvplayer.** {
    <fields>;
}

# Room and Hilt generate code; their keep rules ship inside the libraries.
-keepattributes *Annotation*, Signature, InnerClasses, EnclosingMethod

# Media3 / ExoPlayer
-dontwarn org.checkerframework.**
-dontwarn com.google.errorprone.annotations.**

# kotlinx.serialization
-keepattributes RuntimeVisibleAnnotations, AnnotationDefault
-if @kotlinx.serialization.Serializable class **
-keepclassmembers class <1> {
    static <1>$Companion Companion;
}
