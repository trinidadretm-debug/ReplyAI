# Add project specific ProGuard rules here.
# You can control the set of applied configuration files using the
# proguardFiles setting in build.gradle.
# For more details, see
#   http://developer.android.com/guide/developing/tools/proguard.html

# Keep generated classes
-keep class com.replyai.** { *; }
-keep class androidx.** { *; }
-keep class dagger.** { *; }
-keep class javax.inject.** { *; }

# Retrofit
-keepattributes Signature, InnerClasses, Annotation
-keepclassmembers enum * {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}

# Kotlin
-keep class kotlinx.** { *; }
-keep class kotlin.** { *; }
-dontwarn kotlin.**

# Coroutines
-keepclassmembers class kotlinx.coroutines.internal.** {
    *;
}
-dontwarn kotlinx.coroutines.**

# Serialization
-keep class com.replyai.data.network.** { *; }
-keep class com.replyai.domain.model.** { *; }

# Room
-keep class com.replyai.data.database.** { *; }

# Hilt
-keep class com.replyai.** { *; }
-keep class dagger.** { *; }

# Security Crypto
-dontwarn androidx.security.**
-keep class androidx.security.** { *; }
