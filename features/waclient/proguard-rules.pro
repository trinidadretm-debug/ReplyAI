/*
 * ProGuard rules for Wasmo (WhatsApp Web gomobile) library
 */
# Keep Wasmo classes
-keep class com.replyai.waclient.** { *; }
-keep class org.whatsmeow.** { *; }

# Keep Go-generated native methods
-keepclasseswithmembernames class * {
    native <methods>;
}

# Preserve annotations used by the Go runtime
-keepattributes *Annotation*,InnerClasses
