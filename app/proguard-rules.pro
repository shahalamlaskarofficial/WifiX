# Preserve WiFiX domain models, Room entities, and WorkManager workers under R8 minification
-keep class com.wifix.app.core.network.** { *; }
-keep class com.wifix.app.core.download.** { *; }
-keep class com.wifix.app.core.bonding.** { *; }
-keep class com.wifix.app.core.security.** { *; }
-keep class com.wifix.app.core.browser.** { *; }
-keep class com.wifix.app.core.wifi.** { *; }
-keep class com.wifix.app.core.dns.** { *; }
-keep class com.wifix.app.core.router.** { *; }
-keep class com.wifix.app.core.doctor.** { *; }
-keep class com.wifix.app.core.automation.** { *; }
-keep class com.wifix.app.data.db.** { *; }

# Keep OkHttp / Okio reflection internals
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn javax.annotation.**
