# Texto R8 Proguard Rules

# Preserve JNI bridge and NativeLib entrypoints
-keep class xyz.kalalokia.texto.core.NativeLib { *; }
-keep class xyz.kalalokia.texto.core.DocumentWrapper { *; }
-keep class xyz.kalalokia.texto.core.DocumentWrapper$* { *; }
-keepclassmembers class * {
    native <methods>;
}

# Preserve model data classes if needed
-keep class xyz.kalalokia.texto.data.** { *; }
-keep class xyz.kalalokia.texto.theme.** { *; }
