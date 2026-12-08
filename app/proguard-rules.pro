# Maximize obfuscation and strip debug/log statements in release builds
-optimizationpasses 5
-allowaccessmodification
-repackageclasses 'com.silentcallrecorder.x'
-flattenpackagehierarchy

-assumenosideeffects class android.util.Log {
    public static boolean isLoggable(java.lang.String, int);
    public static int v(...);
    public static int d(...);
    public static int i(...);
    public static int w(...);
    public static int e(...);
}

-keepattributes *Annotation*
-keepclassmembers class * {
    @androidx.annotation.Keep *;
}

-keep class kotlin.Metadata { *; }
