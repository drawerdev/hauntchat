# Keep API-level isolation wrappers from being inlined into API 9 entry classes
-keep class io.github.drawerdev.aichat.compat.** { *; }
-keepclassmembers class io.github.drawerdev.aichat.compat.** { *; }

# Keep AndroidManifest-referenced components
-keep public class io.github.drawerdev.aichat.MainActivity
-keep public class io.github.drawerdev.aichat.storage.ShareFileProvider
