# Keep Kotlin Serialization classes & descriptors
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.aether.agent.**$$serializer { *; }
-keepclassmembers class com.aether.agent.** {
    *** Companion;
}
-keepclasseswithmembers class com.aether.agent.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# Keep Room entities & DAOs
-keep class * extends androidx.room.RoomDatabase
-keep @androidx.room.Entity class *
# Keep DataStore / Tink / ErrorProne compile-time annotations
-dontwarn com.google.errorprone.annotations.**
-dontwarn javax.annotation.**

