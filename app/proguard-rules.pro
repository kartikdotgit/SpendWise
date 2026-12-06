# SpendTrack release rules
-keep class com.spendtrack.app.data.local.** { *; }
-dontwarn com.tom_roush.pdfbox.**

# Keep HyperIsland Kit kotlinx-serialization models and reflection helpers
-keepattributes *Annotation*, InnerClasses, Signature, EnclosingMethod
-keep class io.github.d4viddf.hyperisland_kit.models.** { *; }
-keepclassmembers class io.github.d4viddf.hyperisland_kit.models.** {
    *** Companion;
}
-keepclassmembers class * {
    @kotlinx.serialization.Serializable <fields>;
}
-keep,includedescriptorclasses class *$$serializer { *; }
-if @kotlinx.serialization.Serializable class **
-keepclassmembers class <1> {
    static <1>$Companion Companion;
    kotlinx.serialization.KSerializer serializer(...);
}
-dontwarn android.os.SystemProperties

# Keep Cloud Sync DTOs, Supabase SDK, Ktor OkHttp engine, and WorkManager worker
-keep class com.spendtrack.app.sync.remote.** { *; }
-keepclassmembers class com.spendtrack.app.sync.remote.** {
    *** Companion;
    kotlinx.serialization.KSerializer serializer(...);
}
-keep class com.spendtrack.app.sync.worker.SyncWorker { *; }
-keep class io.github.jan.supabase.** { *; }
-keep class io.ktor.client.HttpClientEngineContainer { *; }
-keep class * implements io.ktor.client.HttpClientEngineContainer { *; }
-keep class io.ktor.client.engine.okhttp.** { *; }
-keep class io.ktor.serialization.** { *; }
-dontwarn io.github.jan.supabase.**
-dontwarn io.ktor.**
-dontwarn kotlinx.atomicfu.**
-dontwarn org.slf4j.**
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**

# Strip verbose, debug, and info Log calls from minified release builds
-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
    public static int i(...);
}
