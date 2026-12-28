# ============================================================
# إعدادات عامة
# ============================================================

# إبقاء معلومات التتبع (مفيد لتحليل الأعطال في الإصدار النهائي)
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# ============================================================
# OkHttp - تجاهل مزوّدي TLS الاختياريين (سبب فشل البناء)
# ============================================================
-dontwarn org.bouncycastle.**
-dontwarn org.conscrypt.**
-dontwarn org.openjsse.**

# ============================================================
# OkHttp / Retrofit
# ============================================================
-dontwarn okhttp3.**
-dontwarn okio.**
-keep class okhttp3.** { *; }
-keep interface okhttp3.** { *; }
-keep class okio.** { *; }

# Retrofit
-keepattributes Signature, InnerClasses, EnclosingMethod
-keepattributes RuntimeVisibleAnnotations, RuntimeVisibleParameterAnnotations
-keepclassmembers,allowshrinking,allowobfuscation interface * {
    @retrofit2.http.* <methods>;
}
-dontwarn retrofit2.**
-dontwarn javax.annotation.**
-keep,allowobfuscation,allowshrinking class retrofit2.Response
-keep,allowobfuscation,allowshrinking class kotlin.coroutines.Continuation

# ============================================================
# Kotlin Coroutines
# ============================================================
-keepclassmembers class kotlinx.coroutines.** {
    volatile <fields>;
}
-dontwarn kotlinx.coroutines.**

# ============================================================
# Room Database
# ============================================================
-keep class * extends androidx.room.RoomDatabase
-keep @androidx.room.Entity class *
-dontwarn androidx.room.paging.**

# ============================================================
# Jetpack Compose
# ============================================================
-dontwarn androidx.compose.**
-keep class androidx.compose.runtime.** { *; }

# ============================================================
# Gson (إن كنت تستخدمه)
# ============================================================
-keepattributes Signature
-keepattributes *Annotation*
-keep class com.google.gson.** { *; }
-keep class * implements com.google.gson.TypeAdapterFactory
-keep class * implements com.google.gson.JsonSerializer
-keep class * implements com.google.gson.JsonDeserializer

# ============================================================
# حماية الكلاسات الموسومة بـ @Keep
# ============================================================
-keep class androidx.annotation.Keep
-keep @androidx.annotation.Keep class * { *; }
-keepclasseswithmembers class * {
    @androidx.annotation.Keep <methods>;
}
-keepclasseswithmembers class * {
    @androidx.annotation.Keep <fields>;
}
-keepclasseswithmembers class * {
    @androidx.annotation.Keep <init>(...);
}

# ============================================================
# حماية الخدمات ومكونات النظام (Android Services)
# ============================================================
-keep class * extends android.app.Service { *; }
-keep class * extends android.service.notification.NotificationListenerService { *; }
-keep class * extends android.telecom.CallScreeningService { *; }
-keep class * extends android.accessibilityservice.AccessibilityService { *; }
-keep class * extends android.app.job.JobService { *; }

# ============================================================
# أبقِ نماذج البيانات والخدمات والمستودعات والإعدادات
# ============================================================
-keep class gamalprojects.autosavecontactscrm.akramalahmadi.network.** { *; }
-keep class gamalprojects.autosavecontactscrm.akramalahmadi.database.** { *; }
-keep class gamalprojects.autosavecontactscrm.akramalahmadi.services.** { *; }
-keep class gamalprojects.autosavecontactscrm.akramalahmadi.repositories.** { *; }
-keep class gamalprojects.autosavecontactscrm.akramalahmadi.managers.** { *; }
-keep class gamalprojects.autosavecontactscrm.akramalahmadi.notifications.** { *; }
-keep class gamalprojects.autosavecontactscrm.akramalahmadi.presentation.** { *; }
