# Tam Tinh Native — ProGuard / R8 release rules

# Preserve ML Kit Text Recognition & GMS Vision reflective components
-keep class com.google.mlkit.** { *; }
-keep class com.google.android.gms.vision.** { *; }
-keep class com.google.android.gms.internal.mlkit_** { *; }
-keep class com.google.android.gms.internal.vision.** { *; }
-keep class com.google.android.libraries.vision.** { *; }
-keep class com.google.android.gms.tasks.** { *; }
-keep class com.google.android.odml.** { *; }
-dontwarn com.google.mlkit.**
-dontwarn com.google.android.gms.internal.mlkit_**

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

# Preserve Jsoup HTML5 DOM parser
-dontwarn org.jsoup.**
-dontwarn org.jspecify.**
