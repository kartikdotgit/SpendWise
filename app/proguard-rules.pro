# SpendTrack release rules
-keep class com.spendtrack.app.data.local.** { *; }
-dontwarn com.tom_roush.pdfbox.**

# Strip verbose, debug, and info Log calls from minified release builds
-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
    public static int i(...);
}
