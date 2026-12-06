# SpendTrack release rules
-keep class com.spendtrack.app.data.local.** { *; }
-dontwarn com.tom_roush.pdfbox.**

# Keep HyperIsland Kit kotlinx-serialization models and reflection helpers
-keepattributes *Annotation*, InnerClasses
-keep class io.github.d4viddf.hyperisland_kit.models.** { *; }
-keepclassmembers class io.github.d4viddf.hyperisland_kit.models.** {
    *** Companion;
}
-keepclassmembers class * {
    @kotlinx.serialization.Serializable <fields>;
}
-dontwarn android.os.SystemProperties

# Strip verbose, debug, and info Log calls from minified release builds
-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
    public static int i(...);
}
