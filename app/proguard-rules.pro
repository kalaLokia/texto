# Texto R8 Proguard Rules

# Preserve JNI bridge and NativeLib entrypoints
-keep class com.texto.core.NativeLib { *; }
-keep class com.texto.core.DocumentWrapper { *; }
-keep class com.texto.core.DocumentWrapper$* { *; }
-keepclassmembers class * {
    native <methods>;
}

# Preserve model data classes if needed
-keep class com.texto.data.** { *; }
-keep class com.texto.theme.** { *; }
