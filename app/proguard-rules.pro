# Samsung Health Data SDK 1.1.0 (reflective/Gson models & AIDL parcelables)
-keep class com.samsung.android.sdk.health.data.** { *; }
-dontwarn com.samsung.android.sdk.health.data.**

# Gson runtime serialization used by Samsung Health Data SDK
-keepattributes Signature, *Annotation*, EnclosingMethod, InnerClasses
-keep class com.google.gson.** { *; }

# WorkManager CoroutineWorker instantiated by reflection
-keep class com.personal.healthbridge.BridgeWorker { public <init>(android.content.Context, androidx.work.WorkerParameters); }
