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

# Prebuilt native bridges for local voice assistant (sherpa-onnx;
# net.ladenthin:llama-android ships its own consumer R8/ProGuard rules inside the AAR).
-keep class com.k2fsa.sherpa.onnx.** { *; }

# Entry point referenced by patched sherpa-onnx static initializers.
-keep class vad.dashing.tbox.assistant.AssistantNativeLoader {
    public static void loadSherpaLibrary(java.lang.String);
}
