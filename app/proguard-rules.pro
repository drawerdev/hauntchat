# Keep API-level isolation wrappers from being inlined into API 9 entry classes
-keep class com.aichat.universal.compat.** { *; }
-keepclassmembers class com.aichat.universal.compat.** { *; }

# Keep AndroidManifest-referenced components
-keep public class com.aichat.universal.MainActivity
-keep public class com.aichat.universal.storage.ShareFileProvider
