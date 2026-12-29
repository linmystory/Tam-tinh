# Tam Tinh Native — ProGuard / R8 release rules

# Preserve ML Kit Text Recognition & GMS Vision classes
-keep class com.google.mlkit.** { *; }
-keep class com.google.android.gms.vision.** { *; }
-dontwarn com.google.mlkit.**

# Preserve Cronet API & Play Services Cronet provider
-keep class org.chromium.net.** { *; }
-keep class com.google.android.gms.net.** { *; }
-dontwarn org.chromium.net.**

# Preserve juniversalchardet encoding detectors
-keep class org.mozilla.universalchardet.** { *; }
-dontwarn org.mozilla.universalchardet.**

# Preserve Kotlin metadata & coroutines safely
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod
-keep class kotlinx.coroutines.** { *; }
-dontwarn kotlinx.coroutines.**

# Preserve app data models & reflection-free asset loaders
-keep class com.docdoc.app.** { <fields>; <init>(...); }
