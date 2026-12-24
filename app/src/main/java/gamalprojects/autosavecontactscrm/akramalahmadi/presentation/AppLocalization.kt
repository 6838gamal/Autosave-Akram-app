package gamalsolutions.gamalprojects.autosavecontactscrm.presentation

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import gamalsolutions.gamalprojects.autosavecontactscrm.managers.AppPreferences

enum class AppLanguage(
    val code: String,
    val displayName: String,
    val shortCode: String,
    val isRtl: Boolean
) {
    ARABIC(
        code = AppPreferences.LANG_AR,
        displayName = "العربية",
        shortCode = "ع",
        isRtl = true
    ),
    ENGLISH(
        code = AppPreferences.LANG_EN,
        displayName = "English",
        shortCode = "EN",
        isRtl = false
    );

    companion object {
        fun fromCode(code: String?): AppLanguage =
            if (code == AppPreferences.LANG_EN) ENGLISH else ARABIC

        fun systemDefault(context: Context? = null): AppLanguage =
            fromCode(AppPreferences.getDeviceDefaultLanguageCode(context))
    }
}

val LocalAppLanguage = staticCompositionLocalOf { AppLanguage.systemDefault() }

@Composable
@ReadOnlyComposable
fun tr(ar: String, en: String): String {
    return if (LocalAppLanguage.current == AppLanguage.ARABIC) ar else en
}

fun trText(language: AppLanguage, ar: String, en: String): String {
    return if (language == AppLanguage.ARABIC) ar else en
}

fun displaySourceLabel(sourceKey: String, language: AppLanguage): String {
    if (language == AppLanguage.ARABIC) return sourceKey
    return when (sourceKey) {
        "الكل" -> "All"
        "واتساب" -> "WhatsApp"
        "واتساب الأعمال" -> "WhatsApp Business"
        "مكالمة" -> "Call"
        "مكالمة واردة" -> "Incoming Call"
        "مكالمة صادرة" -> "Outgoing Call"
        "رسالة SMS" -> "SMS"
        "تعديل يدوي" -> "Manual Edit"
        "حذف يدوي" -> "Manual Delete"
        "خدمة إمكانية الوصول" -> "Accessibility"
        else -> sourceKey
    }
}
