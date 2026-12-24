package gamalprojects.autosavecontactscrm.akramalahmadi.presentation

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import gamalprojects.autosavecontactscrm.akramalahmadi.managers.AppPreferences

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
        fun fromCode(code: String?): AppLanguage = ARABIC

        fun systemDefault(context: Context? = null): AppLanguage = ARABIC
    }
}

val LocalAppLanguage = staticCompositionLocalOf { AppLanguage.ARABIC }

@Composable
@ReadOnlyComposable
fun tr(ar: String, en: String): String = ar

fun trText(language: AppLanguage, ar: String, en: String): String = ar

fun displaySourceLabel(sourceKey: String, language: AppLanguage): String = sourceKey
