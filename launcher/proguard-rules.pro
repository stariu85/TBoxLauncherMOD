# mbCAN JNI glue resolves Java symbols by exact names/signatures.
# Without this, release minify crashes at System.loadLibrary (java_class == null).
-keep class com.mengbo.** { *; }

-keepclassmembers enum com.mengbo.** {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}

-keepclasseswithmembernames class * {
    native <methods>;
}

# SharedPreferencesImpl stores OnSharedPreferenceChangeListener in a WeakHashMap.
# Keep the strong-reference observer registry alive in release builds.
-keepclassmembers class vad.dashing.tbox.ui.launcher.LauncherProfileSettingsStore {
    private static final java.util.concurrent.CopyOnWriteArrayList registeredPrefsObservers;
}
