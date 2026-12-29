# kotlinx.serialization: keep generated serializers for persisted session snapshots and params.
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class com.justreps.** {
    *** Companion;
}
-keepclasseswithmembers class com.justreps.** {
    kotlinx.serialization.KSerializer serializer(...);
}
