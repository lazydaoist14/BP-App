# kotlinx.serialization
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.**
-keepclassmembers class dev.bpsync.app.** {
    *** Companion;
}
-keepclasseswithmembers class dev.bpsync.app.** {
    kotlinx.serialization.KSerializer serializer(...);
}
