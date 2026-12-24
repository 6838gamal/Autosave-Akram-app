package gamalsolutions.gamalprojects.autosavecontactscrm.services

import android.app.Notification
import android.os.Build
import android.os.Bundle
import android.os.Parcelable
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import gamalsolutions.gamalprojects.autosavecontactscrm.database.AppDatabase
import gamalsolutions.gamalprojects.autosavecontactscrm.managers.AppPreferences
import gamalsolutions.gamalprojects.autosavecontactscrm.managers.ContactsManager
import gamalsolutions.gamalprojects.autosavecontactscrm.managers.ExistingContactsNamingMode
import gamalsolutions.gamalprojects.autosavecontactscrm.managers.PhoneNumberUtils
import gamalsolutions.gamalprojects.autosavecontactscrm.managers.WhatsAppMonitoringConfig
import gamalsolutions.gamalprojects.autosavecontactscrm.repositories.ContactsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

internal data class ExtractedNotificationContact(
    val phoneNumber: String,
    val pushName: String? = null
)

class NotificationListenerServiceImpl : NotificationListenerService() {

    private val scope = CoroutineScope(Dispatchers.IO)
    internal lateinit var repo: ContactsRepository
    private val recentlyProcessed = ConcurrentHashMap<String, Long>()

    override fun onCreate() {
        super.onCreate()
        val db = AppDatabase.getDatabase(this)
        repo = ContactsRepository(db)
        Log.d("NotificationListener", "Notification Listener Service Created")
        AutoSaveForegroundService.startIfEnabled(applicationContext)
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        Log.d("NotificationListener", "Notification Listener Connected")
        AutoSaveForegroundService.startIfEnabled(applicationContext)
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        val packageName = sbn.packageName ?: return
        val extras = sbn.notification.extras ?: return
        val isGroup = extras.getBoolean(Notification.EXTRA_IS_GROUP_CONVERSATION, false) ||
            !extras.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE).isNullOrBlank()
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString() ?: ""
        val text = (extras.getCharSequence(Notification.EXTRA_BIG_TEXT)
            ?: extras.getCharSequence(Notification.EXTRA_TEXT))?.toString() ?: ""
        val subText = extras.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString()
        val senderHint = extractSenderHintFromMessagingStyle(extras)
        processNotificationContent(
            packageName = packageName,
            title = title,
            text = text,
            subText = subText,
            senderHint = senderHint,
            isGroupConversation = isGroup
        )
    }

    @Suppress("DEPRECATION")
    private fun extractSenderHintFromMessagingStyle(extras: Bundle): String? {
        return try {
            val rawMessages: Array<out Parcelable>? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                extras.getParcelableArray(Notification.EXTRA_MESSAGES, Parcelable::class.java)
            } else {
                extras.getParcelableArray(Notification.EXTRA_MESSAGES)
            }
            val latestBundle = rawMessages?.lastOrNull() as? Bundle ?: return null
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val person = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    latestBundle.getParcelable("sender_person", android.app.Person::class.java)
                } else {
                    latestBundle.getParcelable("sender_person")
                }
                val personName = person?.name?.toString()?.trim()
                if (!personName.isNullOrBlank()) return personName
            }
            latestBundle.getCharSequence("sender")?.toString()?.trim()?.takeIf { it.isNotBlank() }
        } catch (_: Exception) {
            null
        }
    }

    private fun resolveTargetContact(
        title: String,
        text: String,
        subText: String?,
        senderHint: String?
    ): ExtractedNotificationContact? {
        val extracted = extractPhoneAndPushName(title, text, subText, senderHint)
        if (extracted != null) {
            return extracted
        }

        val mode = AppPreferences.getExistingContactsNamingMode(applicationContext)
        if (mode != ExistingContactsNamingMode.RENAME_MISMATCHED) {
            return null
        }

        val prefix = AppPreferences.getContactNamePrefix(applicationContext)
        if (AppPreferences.matchesAppNamingFormat(title, prefix)) {
            return null
        }

        val matchedPhone = ContactsManager.findUniquePhoneByDisplayName(applicationContext, title)
            ?: return null
        return ExtractedNotificationContact(phoneNumber = matchedPhone, pushName = null)
    }

    internal suspend fun processNotificationContentSync(
        packageName: String?,
        title: String,
        text: String,
        subText: String? = null,
        senderHint: String? = null,
        isGroupConversation: Boolean = false
    ): Boolean {
        val pkg = packageName ?: return false
        val sourceLabel = WhatsAppMonitoringConfig.resolveNotificationSourceIfEnabled(applicationContext, pkg)
        if (sourceLabel == null) {
            if (pkg == WhatsAppMonitoringConfig.PKG_WHATSAPP || pkg == WhatsAppMonitoringConfig.PKG_WHATSAPP_BUSINESS) {
                Log.d("NotificationListener", "Notification monitoring is disabled independently for $pkg; skipping.")
            }
            return false
        }

        if (isGroupConversation && AppPreferences.isSkipGroupNotificationsEnabled(applicationContext)) {
            Log.d("NotificationListener", "Skipping $sourceLabel group conversation notification: $title")
            return false
        }

        Log.i("NotificationListener", "$sourceLabel Notification Posted: Title: $title, Text: $text")

        val target = resolveTargetContact(title, text, subText, senderHint)
        if (target == null) {
            Log.d("NotificationListener", "$sourceLabel Notification Title contains letters or short, ignoring (probably saved contact): $title")
            return false
        }

        val normalized = PhoneNumberUtils.normalize(target.phoneNumber)
        val now = System.currentTimeMillis()
        val dedupKey = "$pkg:$normalized"
        val lastSeen = recentlyProcessed[dedupKey]
        if (normalized.length >= 7 && (lastSeen == null || (now - lastSeen) >= 60_000L)) {
            recentlyProcessed[dedupKey] = now
            if (recentlyProcessed.size > 500) {
                recentlyProcessed.entries.removeIf { (now - it.value) > 120_000L }
            }
            Log.d("NotificationListener", "Found $sourceLabel phone number to parse: ${target.phoneNumber}, pushName=${target.pushName}")
            return repo.processNewConnection(
                applicationContext,
                target.phoneNumber,
                sourceLabel,
                "رسالة $sourceLabel: ${text.take(60)}",
                pushName = target.pushName
            )
        }
        return false
    }

    internal fun processNotificationContent(
        packageName: String?,
        title: String,
        text: String,
        subText: String? = null,
        senderHint: String? = null,
        isGroupConversation: Boolean = false
    ) {
        val pkg = packageName ?: return
        val sourceLabel = WhatsAppMonitoringConfig.resolveNotificationSourceIfEnabled(applicationContext, pkg)
        if (sourceLabel == null) {
            if (pkg == WhatsAppMonitoringConfig.PKG_WHATSAPP || pkg == WhatsAppMonitoringConfig.PKG_WHATSAPP_BUSINESS) {
                Log.d("NotificationListener", "Notification monitoring is disabled independently for $pkg; skipping.")
            }
            return
        }

        if (isGroupConversation && AppPreferences.isSkipGroupNotificationsEnabled(applicationContext)) {
            Log.d("NotificationListener", "Skipping $sourceLabel group conversation notification: $title")
            return
        }

        Log.i("NotificationListener", "$sourceLabel Notification Posted: Title: $title, Text: $text")

        val target = resolveTargetContact(title, text, subText, senderHint)
        if (target != null) {
            val normalized = PhoneNumberUtils.normalize(target.phoneNumber)
            val now = System.currentTimeMillis()
            val dedupKey = "$pkg:$normalized"
            val lastSeen = recentlyProcessed[dedupKey]
            if (normalized.length >= 7 && (lastSeen == null || (now - lastSeen) >= 60_000L)) {
                recentlyProcessed[dedupKey] = now
                if (recentlyProcessed.size > 500) {
                    recentlyProcessed.entries.removeIf { (now - it.value) > 120_000L }
                }
                Log.d("NotificationListener", "Found $sourceLabel phone number to parse: ${target.phoneNumber}, pushName=${target.pushName}")
                scope.launch {
                    repo.processNewConnection(
                        applicationContext,
                        target.phoneNumber,
                        sourceLabel,
                        "رسالة $sourceLabel: ${text.take(60)}",
                        pushName = target.pushName
                    )
                }
            }
        } else {
            Log.d("NotificationListener", "$sourceLabel Notification Title contains letters or short, ignoring (probably saved contact): $title")
        }
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        // Not used
    }

    companion object {
        private val BIDI_AND_CONTROL_REGEX = Regex("[\\u200E\\u200F\\u202A-\\u202E\\u2066-\\u2069]")
        private val EMBEDDED_PHONE_REGEX = Regex("""(\+?[\d\u0660-\u0669\u06F0-\u06F9][\d\u0660-\u0669\u06F0-\u06F9\s\-().]{6,20}[\d\u0660-\u0669\u06F0-\u06F9])""")
        private val TILDE_PREFIX_NAME_REGEX = Regex("""^\s*~\s*([^:\n]{2,40}?)(?:\s*[:\-•(]|$)""")

        /**
         * Extracts an unsaved phone number AND an optional WhatsApp sender Push Name.
         * Supports formats like:
         * - "+967 777 123 456" with subText/senderHint "~ أحمد" or text "~ أحمد: مرحبا"
         * - "+967 777 123 456 (~ أحمد)"
         * - "~ محمد علي (+966 50 123 4567)"
         * - "+967 777 123 456 • Ali"
         */
        internal fun extractPhoneAndPushName(
            title: String,
            text: String = "",
            subText: String? = null,
            senderHint: String? = null
        ): ExtractedNotificationContact? {
            val cleanTitle = BIDI_AND_CONTROL_REGEX.replace(title, "").trim()
            if (cleanTitle.isEmpty()) return null

            val hasLetters = cleanTitle.any { c ->
                c.isLetter() || (c.code in 0x0600..0x06FF)
            }

            // Case 1: Pure unsaved phone number in notification title
            if (!hasLetters) {
                val cleanedPhone = PhoneNumberUtils.cleanNumber(cleanTitle)
                if (cleanedPhone.length < 7) return null

                val hintPush = extractPushNameCandidate(senderHint)
                    ?: extractPushNameCandidate(subText)
                    ?: extractTildePushName(text)
                return ExtractedNotificationContact(
                    phoneNumber = cleanedPhone,
                    pushName = hintPush
                )
            }

            // Case 2: Title embeds both an unsaved phone number and a sender Push Name
            val embeddedPhoneMatch = EMBEDDED_PHONE_REGEX.find(cleanTitle)
            if (embeddedPhoneMatch != null) {
                val rawPhonePart = embeddedPhoneMatch.value
                val digits = PhoneNumberUtils.cleanNumber(rawPhonePart)
                // Require at least 8 digits or explicit '+' prefix to avoid matching dates/order IDs inside saved names
                if (digits.length >= 8 || rawPhonePart.trim().startsWith("+")) {
                    val remainingName = cleanTitle
                        .replaceFirst(rawPhonePart, " ")
                        .replace(Regex("[()\\[\\]~•|]+"), " ")
                        .trim()
                    val pushCandidate = AppPreferences.sanitizePushName(remainingName)
                        ?: extractPushNameCandidate(senderHint)
                        ?: extractPushNameCandidate(subText)
                        ?: extractTildePushName(text)
                    return ExtractedNotificationContact(
                        phoneNumber = digits,
                        pushName = pushCandidate
                    )
                }
            }

            // Case 3: Title starts with "~ PushName" and the phone number is provided via senderHint/subText
            if (cleanTitle.startsWith("~")) {
                val fallbackPhoneSource = listOfNotNull(senderHint, subText).firstOrNull { candidate ->
                    val cleaned = PhoneNumberUtils.cleanNumber(candidate)
                    cleaned.length >= 8 && !candidate.any { it.isLetter() || it.code in 0x0600..0x06FF }
                }
                if (fallbackPhoneSource != null) {
                    return ExtractedNotificationContact(
                        phoneNumber = PhoneNumberUtils.cleanNumber(fallbackPhoneSource),
                        pushName = AppPreferences.sanitizePushName(cleanTitle)
                    )
                }
            }

            return null
        }

        private fun extractPushNameCandidate(raw: String?): String? {
            if (raw.isNullOrBlank()) return null
            val clean = BIDI_AND_CONTROL_REGEX.replace(raw, "").trim()
            // Do not treat generic WhatsApp account/summary lines as Push Names
            if (clean.contains("رسائل") || clean.contains("messages", ignoreCase = true) ||
                clean.contains("unread", ignoreCase = true) || clean.contains("غير مقروء")
            ) {
                return null
            }
            return AppPreferences.sanitizePushName(clean)
        }

        private fun extractTildePushName(text: String): String? {
            if (text.isBlank()) return null
            val clean = BIDI_AND_CONTROL_REGEX.replace(text, "").trim()
            val match = TILDE_PREFIX_NAME_REGEX.find(clean) ?: return null
            return AppPreferences.sanitizePushName(match.groupValues[1])
        }
    }
}
