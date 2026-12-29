package gamalprojects.autosavecontactscrm.akramalahmadi.managers

import android.content.Context
import android.os.Build
import java.util.Locale

enum class ExistingContactsNamingMode(val key: String) {
    NEW_ONLY("new_only"),
    RENAME_MISMATCHED("rename_mismatched");

    companion object {
        fun fromKey(raw: String?): ExistingContactsNamingMode {
            return if (raw?.trim().equals(RENAME_MISMATCHED.key, ignoreCase = true)) {
                RENAME_MISMATCHED
            } else {
                NEW_ONLY
            }
        }
    }
}

enum class SavedContactsRenameScope(val key: String) {
    ALL_SAVED("all_saved"),
    INCOMING_ONLY("incoming_only");

    companion object {
        fun fromKey(raw: String?): SavedContactsRenameScope {
            return if (raw?.trim().equals(INCOMING_ONLY.key, ignoreCase = true)) {
                INCOMING_ONLY
            } else {
                ALL_SAVED
            }
        }
    }
}

object AppPreferences {
    private const val PREFS_NAME = "crm_app_preferences"
    private const val KEY_DARK_MODE = "app_theme_dark"
    private const val KEY_LANGUAGE = "app_language"
    private const val KEY_CONTACT_PREFIX = "contact_name_prefix"
    private const val KEY_EXISTING_CONTACTS_NAMING_MODE = "existing_contacts_naming_mode"
    private const val KEY_SAVED_CONTACTS_RENAME_SCOPE = "saved_contacts_rename_scope"
    private const val KEY_BOUND_RECOVERY_CONTACT = "bound_recovery_contact"
    private const val KEY_BOUND_RECOVERY_TYPE = "bound_recovery_type"
    private const val KEY_STARTUP_ACCOUNT_PROMPT_DISMISSED = "startup_account_prompt_dismissed"
    private const val KEY_CLOUD_CONTACTS_SYNC_ENABLED = "cloud_contacts_sync_enabled"
    private const val KEY_EXPORT_FOLDER_URI = "export_folder_uri"
    private const val KEY_EXPORT_FOLDER_LABEL = "export_folder_label"
    private const val KEY_LAST_SUBSCRIPTION_PLAN_REFRESH_AT = "last_subscription_plan_refresh_at"
    private const val KEY_INCLUDE_PUSH_NAME = "include_push_name_enabled"
    private const val KEY_SKIP_GROUP_NOTIFICATIONS = "skip_group_notifications_enabled"
    private const val KEY_CUSTOM_GROUP_ENABLED = "custom_contact_group_enabled"
    private const val KEY_CUSTOM_GROUP_NAME = "custom_contact_group_name"
    private const val KEY_BLOCKLIST_ENTRIES = "blocklist_numbers_list"

    const val SUBSCRIPTION_REFRESH_INTERVAL_MS = 60L * 60_000L // 1 hour

    const val DEFAULT_CONTACT_PREFIX = "عميل"
    const val DEFAULT_CONTACT_PREFIX_EN = "Client"
    const val DEFAULT_CUSTOM_GROUP_NAME = "AutoSave CRM"
    const val LANG_AR = "ar"
    const val LANG_EN = "en"

    val PRESET_CONTACT_PREFIXES = listOf(
        "عميل",
        "عميل جديد",
        "زبون"
    )

    private val GENERIC_PUSH_NAME_BLACKLIST = setOf(
        "whatsapp", "whatsapp business", "واتساب", "واتساب الأعمال", "واتساب للاعمال", "واتساب أعمال",
        "new message", "رسالة جديدة", "رسائل جديدة", "messages", "message", "رسالة", "رسائل",
        "you", "أنت", "انت", "me", "unknown", "غير معروف", "مجهول", "مستخدم", "بدون اسم",
        "group", "مجموعة", "مجتمع", "community", "channel", "قناة", "broadcast", "رسالة جماعية",
        // Media & attachment labels (Arabic)
        "صورة", "صوره", "صور", "الصورة", "ملف صورة", "لقطة", "صورة متحركة",
        "فيديو", "مقطع فيديو", "الفيديو", "مقطع", "ملف فيديو",
        "ملصق", "ملصقات", "صورة ملصق",
        "صوت", "صوتي", "رسالة صوتية", "مقطع صوتي", "تسجيل صوتي", "ملف صوتي", "بصمة", "بصمة صوت",
        "مستند", "ملف", "وثيقة", "ملف pdf", "pdf",
        "موقع", "الموقع", "موقع جغرافي", "موقع مباشر",
        "جهة اتصال", "جهات اتصال", "بطاقة اتصال", "بطاقة",
        "استطلاع", "استبيان", "تصويت", "حدث", "رابط", "مرفق", "مرفقات", "ألبوم", "البوم",
        "كتالوج", "الكتالوج", "سلة", "الطلب", "طلب", "متجر", "معرض", "كاميرا",
        "مشاهدة مرة واحدة", "للعرض مرة واحدة", "حالة", "حالة جديدة",
        // Status, time & call labels (Arabic)
        "اليوم", "أمس", "امس", "الآن", "الان", "متصل", "متصل الآن", "غير متصل",
        "يكتب", "يكتب الآن", "يسجل", "يسجل صوت", "يسجل مقطعاً صوتياً",
        "مكالمة", "مكالمة فائتة", "مكالمة واردة", "مكالمة صادرة", "مكالمة صوتية", "مكالمة فيديو",
        "مكالمات فائتة", "مكالمة لم يرد عليها", "مكالمة لم يُرد عليها", "اتصال", "اتصال صوتي",
        "غير مقروء", "غير مقروءة", "تمت القراءة", "تم الإرسال", "تم التسليم",
        "رسالة محذوفة", "محذوفة", "تم التعديل", "تعديل", "رد", "إعادة توجيه", "محولة", "مثبتة",
        "دردشة", "محادثة", "المحادثة", "مؤرشف", "مؤرشفة", "أرشيف", "مكتوم", "محظور",
        "إشعار", "تنبيه", "بحث", "خيارات", "مزيد", "رجوع", "إغلاق", "إلغاء", "موافق", "حفظ",
        "حذف", "نسخ", "مشاركة", "إرسال", "تحديد", "فتح", "عرض", "إضافة", "حساب تجاري", "نشاط تجاري",
        "الأعمال", "تجاري", "تحميل", "جاري التحميل", "انتظار", "قيد الإرسال", "تم", "مفتوح", "مغلق",
        // Media, status & call labels (English)
        "photo", "photos", "image", "images", "picture", "pic", "avatar",
        "profile photo", "profile picture", "video", "videos", "sticker", "stickers", "gif",
        "audio", "voice", "voice message", "voice note", "document", "doc", "file",
        "location", "live location", "contact", "contacts", "vcard", "poll", "event", "link",
        "attachment", "album", "catalog", "catalogue", "cart", "order", "gallery", "camera",
        "view once", "status", "today", "yesterday", "now", "online", "offline",
        "typing", "recording", "recording audio", "call", "missed call", "incoming call",
        "outgoing call", "voice call", "video call", "unread", "read", "sent", "delivered",
        "deleted", "edited", "reply", "forwarded", "pinned", "chat", "archived", "muted",
        "blocked", "notification", "search", "options", "more", "back", "close", "cancel",
        "save", "delete", "copy", "share", "send", "open", "view", "add", "business",
        "business account", "loading", "sending", "waiting", "pending", "info", "about"
    )

    private val GENERIC_PUSH_NAME_SUBSTRINGS = listOf(
        "صورة الملف الشخصي", "الصورة الشخصية", "صوره الملف الشخصي", "صورة شخصية",
        "profile photo", "profile picture", "profile image",
        "آخر ظهور", "اخر ظهور", "last seen",
        "مكالمة فائتة", "مكالمة واردة", "مكالمة صوتية", "مكالمة فيديو", "مكالمة لم يرد",
        "missed call", "incoming call", "voice call", "video call",
        "رسالة من", "إشعار من", "message from",
        "تم حذف هذه الرسالة", "رسالة محذوفة", "this message was deleted",
        "رسالة صوتية", "مقطع صوتي", "تسجيل صوتي", "voice message", "voice note",
        "مشاهدة مرة واحدة", "للعرض مرة واحدة", "view once",
        "غير مقروء", "unread",
        "حساب تجاري", "نشاط تجاري", "business account",
        "يكتب...", "يسجل صوت", "typing...", "recording audio",
        "إعادة توجيه", "forwarded",
        "أنت تفاعلت", "تفاعل بـ", "reacted "
    )

    private val GENERIC_PUSH_NAME_MEDIA_PREFIX_REGEX = Regex(
        """^(صورة|صوره|فيديو|ملصق|مستند|ملف|موقع|رسالة صوتية|تسجيل صوتي|مكالمة|مقطع|photo|image|video|sticker|audio|voice|document|gif|file|location|call)\b""",
        RegexOption.IGNORE_CASE
    )

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun hasThemePreference(context: Context): Boolean =
        prefs(context).contains(KEY_DARK_MODE)

    fun isDarkMode(context: Context): Boolean =
        prefs(context).getBoolean(KEY_DARK_MODE, true)

    fun setDarkMode(context: Context, isDark: Boolean) {
        prefs(context).edit().putBoolean(KEY_DARK_MODE, isDark).apply()
    }

    fun getDeviceDefaultLanguageCode(context: Context? = null): String = LANG_AR

    fun hasLanguagePreference(context: Context): Boolean = true

    fun getLanguageCode(context: Context): String = LANG_AR

    fun setLanguageCode(context: Context, code: String): String {
        prefs(context).edit().putString(KEY_LANGUAGE, LANG_AR).apply()
        return LANG_AR
    }

    fun clearLanguagePreference(context: Context): String {
        prefs(context).edit().putString(KEY_LANGUAGE, LANG_AR).apply()
        return LANG_AR
    }

    fun hasContactPrefixPreference(context: Context): Boolean =
        prefs(context).contains(KEY_CONTACT_PREFIX)

    fun getContactNamePrefix(context: Context): String {
        val fallbackPrefix = if (getLanguageCode(context) == LANG_EN) {
            DEFAULT_CONTACT_PREFIX_EN
        } else {
            DEFAULT_CONTACT_PREFIX
        }
        val saved = prefs(context).getString(KEY_CONTACT_PREFIX, null)
        return saved?.trim()?.takeIf { it.isNotBlank() } ?: fallbackPrefix
    }

    fun setContactNamePrefix(context: Context, rawPrefix: String): String {
        val cleaned = rawPrefix.trim().takeIf { it.isNotBlank() } ?: DEFAULT_CONTACT_PREFIX
        prefs(context).edit().putString(KEY_CONTACT_PREFIX, cleaned).apply()
        return cleaned
    }

    fun sanitizePushName(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        val cleaned = raw
            .replace(Regex("[\\u200E\\u200F\\u202A-\\u202E\\u2066-\\u2069\\u0000-\\u001F]"), "")
            .trim()
            .removePrefix("~")
            .removePrefix("•")
            .removePrefix("-")
            .removePrefix(":")
            .replace(Regex("\\s+"), " ")
            .trim()
            .trimEnd('-', ':', '•', '(', ')', '،', ',')
            .trim()

        if (cleaned.length < 2) return null
        val lowered = cleaned.lowercase(Locale.ROOT)
        if (lowered in GENERIC_PUSH_NAME_BLACKLIST) return null
        if (GENERIC_PUSH_NAME_SUBSTRINGS.any { lowered.contains(it) }) return null
        // Reject exact media/UI prefixes with punctuation or short trailing fragments (e.g., "صورة 1", "صورة لـ")
        val wordCount = cleaned.split(' ').count { it.isNotBlank() }
        if (wordCount <= 2 && GENERIC_PUSH_NAME_MEDIA_PREFIX_REGEX.containsMatchIn(cleaned)) return null
        // Reject strings that are just phone numbers or symbols without real letters
        val hasLetters = cleaned.any { it.isLetter() || (it.code in 0x0600..0x06FF) }
        if (!hasLetters) return null
        return if (cleaned.length > 40) cleaned.take(40).trimEnd() else cleaned
    }

    fun formatContactName(prefix: String, sequenceId: Int, pushName: String? = null): String {
        val safePrefix = prefix.trim().takeIf { it.isNotBlank() } ?: DEFAULT_CONTACT_PREFIX
        val cleanPush = sanitizePushName(pushName)
        return if (cleanPush != null) {
            "$safePrefix $sequenceId - $cleanPush"
        } else {
            "$safePrefix $sequenceId"
        }
    }

    fun matchesAppNamingFormat(displayName: String?, prefix: String): Boolean {
        val trimmedName = displayName?.trim()?.takeIf { it.isNotBlank() } ?: return false
        val safePrefix = prefix.trim().takeIf { it.isNotBlank() } ?: DEFAULT_CONTACT_PREFIX
        val regex = Regex("^${Regex.escape(safePrefix)}\\s+\\d+(?:\\s+-\\s+.+)?$")
        return regex.matches(trimmedName)
    }

    fun hasExistingContactsNamingModePreference(context: Context): Boolean =
        prefs(context).contains(KEY_EXISTING_CONTACTS_NAMING_MODE)

    fun getExistingContactsNamingMode(context: Context): ExistingContactsNamingMode {
        val raw = prefs(context).getString(KEY_EXISTING_CONTACTS_NAMING_MODE, null)
        return ExistingContactsNamingMode.fromKey(raw)
    }

    fun setExistingContactsNamingMode(
        context: Context,
        mode: ExistingContactsNamingMode
    ): ExistingContactsNamingMode {
        prefs(context).edit().putString(KEY_EXISTING_CONTACTS_NAMING_MODE, mode.key).apply()
        return mode
    }

    fun hasSavedContactsRenameScopePreference(context: Context): Boolean =
        prefs(context).contains(KEY_SAVED_CONTACTS_RENAME_SCOPE)

    fun getSavedContactsRenameScope(context: Context): SavedContactsRenameScope {
        val raw = prefs(context).getString(KEY_SAVED_CONTACTS_RENAME_SCOPE, null)
        return SavedContactsRenameScope.fromKey(raw)
    }

    fun setSavedContactsRenameScope(
        context: Context,
        scope: SavedContactsRenameScope
    ): SavedContactsRenameScope {
        prefs(context).edit().putString(KEY_SAVED_CONTACTS_RENAME_SCOPE, scope.key).apply()
        return scope
    }

    fun getBoundRecoveryContact(context: Context): String? {
        val raw = prefs(context).getString(KEY_BOUND_RECOVERY_CONTACT, null)?.trim()
        val type = prefs(context).getString(KEY_BOUND_RECOVERY_TYPE, null)?.trim()
        return raw?.takeIf { SubscriptionConstants.isValidBoundAccountId(it, type) }
    }

    fun getBoundRecoveryContactType(context: Context): String? {
        if (getBoundRecoveryContact(context) == null) return null
        return prefs(context).getString(KEY_BOUND_RECOVERY_TYPE, null)?.trim()
            ?.takeIf { it.isNotBlank() && !it.equals(SubscriptionConstants.ACCOUNT_TYPE_PENDING, ignoreCase = true) }
    }

    fun hasBoundRecoveryContact(context: Context): Boolean = getBoundRecoveryContact(context) != null

    fun setBoundRecoveryContact(
        context: Context,
        contact: String?,
        accountType: String? = null
    ): String? {
        val clean = contact?.trim()?.takeIf {
            SubscriptionConstants.isValidBoundAccountId(it, accountType)
        } ?: return null
        val resolvedType = accountType?.trim()?.takeIf {
            it.isNotBlank() && !it.equals(SubscriptionConstants.ACCOUNT_TYPE_PENDING, ignoreCase = true)
        } ?: if (clean.contains('@')) {
            SubscriptionConstants.ACCOUNT_TYPE_EMAIL
        } else {
            SubscriptionConstants.ACCOUNT_TYPE_PHONE
        }
        prefs(context).edit()
            .putString(KEY_BOUND_RECOVERY_CONTACT, clean)
            .putString(KEY_BOUND_RECOVERY_TYPE, resolvedType)
            .apply()
        return clean
    }

    fun clearBoundRecoveryContact(context: Context) {
        prefs(context).edit()
            .remove(KEY_BOUND_RECOVERY_CONTACT)
            .remove(KEY_BOUND_RECOVERY_TYPE)
            .apply()
    }

    fun isStartupAccountPromptDismissed(context: Context): Boolean =
        prefs(context).getBoolean(KEY_STARTUP_ACCOUNT_PROMPT_DISMISSED, false)

    fun setStartupAccountPromptDismissed(context: Context, dismissed: Boolean) {
        prefs(context).edit().putBoolean(KEY_STARTUP_ACCOUNT_PROMPT_DISMISSED, dismissed).apply()
    }

    /**
     * Cloud contacts upload is strictly opt-in (OFF by default) so the app never
     * consumes mobile data or uploads contacts without explicit user permission.
     */
    fun isCloudContactsSyncEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_CLOUD_CONTACTS_SYNC_ENABLED, false)

    fun setCloudContactsSyncEnabled(context: Context, enabled: Boolean): Boolean {
        prefs(context).edit().putBoolean(KEY_CLOUD_CONTACTS_SYNC_ENABLED, enabled).apply()
        return enabled
    }

    fun getExportFolderUri(context: Context): String? =
        prefs(context).getString(KEY_EXPORT_FOLDER_URI, null)?.trim()?.takeIf { it.isNotBlank() }

    fun getExportFolderLabel(context: Context): String? =
        prefs(context).getString(KEY_EXPORT_FOLDER_LABEL, null)?.trim()?.takeIf { it.isNotBlank() }

    fun setExportFolder(context: Context, uriString: String, label: String) {
        prefs(context).edit()
            .putString(KEY_EXPORT_FOLDER_URI, uriString.trim())
            .putString(KEY_EXPORT_FOLDER_LABEL, label.trim())
            .apply()
    }

    fun clearExportFolder(context: Context) {
        prefs(context).edit()
            .remove(KEY_EXPORT_FOLDER_URI)
            .remove(KEY_EXPORT_FOLDER_LABEL)
            .apply()
    }

    fun getLastSubscriptionPlanRefreshAt(context: Context): Long =
        prefs(context).getLong(KEY_LAST_SUBSCRIPTION_PLAN_REFRESH_AT, 0L)

    fun setLastSubscriptionPlanRefreshAt(context: Context, timestampMillis: Long) {
        prefs(context).edit()
            .putLong(KEY_LAST_SUBSCRIPTION_PLAN_REFRESH_AT, timestampMillis)
            .apply()
    }

    // --- Push Name Extraction ---
    fun isIncludePushNameEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_INCLUDE_PUSH_NAME, true)

    fun setIncludePushNameEnabled(context: Context, enabled: Boolean): Boolean {
        prefs(context).edit().putBoolean(KEY_INCLUDE_PUSH_NAME, enabled).apply()
        return enabled
    }

    // --- Skip WhatsApp Group Notifications ---
    fun isSkipGroupNotificationsEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_SKIP_GROUP_NOTIFICATIONS, true)

    fun setSkipGroupNotificationsEnabled(context: Context, enabled: Boolean): Boolean {
        prefs(context).edit().putBoolean(KEY_SKIP_GROUP_NOTIFICATIONS, enabled).apply()
        return enabled
    }

    // --- Custom Contacts Group Isolation ---
    fun isCustomGroupEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_CUSTOM_GROUP_ENABLED, true)

    fun setCustomGroupEnabled(context: Context, enabled: Boolean): Boolean {
        prefs(context).edit().putBoolean(KEY_CUSTOM_GROUP_ENABLED, enabled).apply()
        return enabled
    }

    fun getCustomGroupName(context: Context): String {
        val raw = prefs(context).getString(KEY_CUSTOM_GROUP_NAME, null)?.trim()
        return raw?.takeIf { it.isNotBlank() } ?: DEFAULT_CUSTOM_GROUP_NAME
    }

    fun setCustomGroupName(context: Context, rawName: String): String {
        val cleaned = rawName.trim().takeIf { it.isNotBlank() } ?: DEFAULT_CUSTOM_GROUP_NAME
        prefs(context).edit().putString(KEY_CUSTOM_GROUP_NAME, cleaned).apply()
        return cleaned
    }

    // --- Blocklist / Exclusions ---
    fun getBlocklistEntries(context: Context): List<String> {
        val raw = prefs(context).getString(KEY_BLOCKLIST_ENTRIES, "") ?: ""
        if (raw.isBlank()) return emptyList()
        return raw.split('\n').map { it.trim() }.filter { it.isNotBlank() }.distinct()
    }

    fun addBlocklistEntry(context: Context, rawEntry: String): Boolean {
        val cleanedDigits = PhoneNumberUtils.cleanNumber(rawEntry)
        val storedEntry = if (cleanedDigits.length >= 3) {
            val trimmed = rawEntry.trim()
            if (trimmed.startsWith("+")) "+$cleanedDigits" else cleanedDigits
        } else {
            return false
        }
        val current = getBlocklistEntries(context).toMutableList()
        val alreadyExists = current.any { existing ->
            val existingDigits = PhoneNumberUtils.cleanNumber(existing)
            existingDigits == cleanedDigits ||
                (existingDigits.length >= 7 && cleanedDigits.length >= 7 && PhoneNumberUtils.areNumbersEqual(existing, storedEntry))
        }
        if (alreadyExists) return false
        current.add(0, storedEntry)
        prefs(context).edit().putString(KEY_BLOCKLIST_ENTRIES, current.joinToString("\n")).apply()
        return true
    }

    fun removeBlocklistEntry(context: Context, entry: String): List<String> {
        val current = getBlocklistEntries(context).filterNot { it == entry }
        prefs(context).edit().putString(KEY_BLOCKLIST_ENTRIES, current.joinToString("\n")).apply()
        return current
    }

    fun clearBlocklist(context: Context) {
        prefs(context).edit().remove(KEY_BLOCKLIST_ENTRIES).apply()
    }

    fun isNumberBlocked(context: Context, rawNumber: String): Boolean {
        val entries = getBlocklistEntries(context)
        if (entries.isEmpty()) return false
        val candidateDigits = PhoneNumberUtils.cleanNumber(rawNumber)
        if (candidateDigits.isEmpty()) return false
        val candidateNorm = PhoneNumberUtils.normalize(rawNumber)

        return entries.any { rule ->
            val ruleDigits = PhoneNumberUtils.cleanNumber(rule)
            if (ruleDigits.isEmpty()) {
                false
            } else if (ruleDigits.length >= 7) {
                PhoneNumberUtils.areNumbersEqual(rule, rawNumber) ||
                    (candidateNorm.isNotEmpty() && ruleDigits == candidateNorm)
            } else {
                // Short prefix rule (e.g. "96770" or "070" blocks matching prefixes)
                candidateDigits.startsWith(ruleDigits) ||
                    (candidateNorm.isNotEmpty() && candidateNorm.startsWith(ruleDigits))
            }
        }
    }
}
