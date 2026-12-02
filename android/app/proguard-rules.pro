# ==============================================================================
# MyVal Release R8 / ProGuard Configuration
# Obfuscates com.myval.app.** while keeping JNA / UniFFI native FFI intact.
# ==============================================================================

-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod

# JNA + UniFFI native bridge (Rust <-> Kotlin FFI)
-keep class com.sun.jna.** { *; }
-keep class * implements com.sun.jna.** { *; }
-keep class * extends com.sun.jna.** { *; }
-keepclassmembers class * extends com.sun.jna.Structure {
    public <fields>;
    public <init>(...);
}
-keep class uniffi.myval_ffi.** { *; }
-dontwarn com.sun.jna.**
-dontwarn java.awt.**

# AndroidX ViewModel constructor reflection
-keepclassmembers class * extends androidx.lifecycle.AndroidViewModel {
    public <init>(android.app.Application);
}
-keepclassmembers class * extends androidx.lifecycle.ViewModel {
    public <init>(...);
}

# AndroidX Startup, Room, and WorkManager reflection (required under R8 Full Mode:
# room-runtime's bundled rule keeps classes extending RoomDatabase without <init>(),
# which causes R8 Full Mode to strip WorkDatabase_Impl.<init>() and crash on cold start).
-keep class * extends androidx.room.RoomDatabase {
    <init>();
    <init>(...);
}
-keep class androidx.work.impl.WorkDatabase_Impl {
    <init>(...);
}
-keep class * implements androidx.startup.Initializer {
    <init>();
}
-keep class * extends androidx.startup.Initializer {
    <init>();
}
-keepclassmembers class * extends androidx.work.ListenableWorker {
    public <init>(android.content.Context, androidx.work.WorkerParameters);
}
-keep class * extends androidx.work.InputMerger {
    <init>();
}

# Strip verbose debug logging in release builds
-assumenosideeffects class android.util.Log {
    public static boolean isLoggable(java.lang.String, int);
    public static int v(...);
    public static int d(...);
    public static int i(...);
}
