# Chery Android SDK (also bundled in AAR consumer rules)
-keep class com.chery.sdk.** { *; }

# AppWidget providers, Glance widgets / ActionCallback, WorkManager workers & boot/alarm receivers
-keep class com.example.ruichekong.widget.** { *; }
-keep class * extends androidx.glance.appwidget.action.ActionCallback { <init>(); }
-keep class * extends androidx.work.CoroutineWorker { <init>(android.content.Context, androidx.work.WorkerParameters); }

# Optional TLS / platform runtime classes referenced by OkHttp
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
