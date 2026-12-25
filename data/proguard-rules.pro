# Data layer ProGuard rules
-keep class com.replyai.data.** { *; }
-keep class com.replyai.domain.** { *; }

# Keep Room entities
-keep @androidx.room.Entity class *
-keepclassmembers class * extends com.replyai.data.database.** {
    *;
}
