package gamalprojects.autosavecontactscrm.akramalahmadi.services

import android.app.Notification
import android.os.Build
import android.os.Bundle
import android.os.Parcelable
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import androidx.annotation.Keep
import gamalprojects.autosavecontactscrm.akramalahmadi.database.AppDatabase
import gamalprojects.autosavecontactscrm.akramalahmadi.managers.AppPreferences
import gamalprojects.autosavecontactscrm.akramalahmadi.managers.ContactsManager
import gamalprojects.autosavecontactscrm.akramalahmadi.managers.ExistingContactsNamingMode
import gamalprojects.autosavecontactscrm.akramalahmadi.managers.PhoneNumberUtils
import gamalprojects.autosavecontactscrm.akramalahmadi.managers.WhatsAppMonitoringConfig
import gamalprojects.autosavecontactscrm.akramalahmadi.repositories.ContactsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

internal data class ExtractedNotificationContact(
    val phoneNumber: String,
    val pushName: String? = null
)

@Keep
class NotificationListenerServiceImpl : NotificationListenerService() {

    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    internal lateinit var repo: ContactsRepository
    private val recentlyProcessed = ConcurrentHashMap<String, Long>()

    override fun onCreate() {
        super.onCreate()
        try {
            val db = AppDatabase.getDatabase(applicationContext)
            repo = ContactsRepository(db)
            Log.d("NotificationListener", "Notification Listener Service Created")
            AutoSaveForegroundService.startIfEnabled(applicationContext)
        } catch (t: Throwable) {
            Log.e("NotificationListener", "Error initializing NotificationListenerServiceImpl: ${t.message}", t)
        }
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        try {
            Log.d("NotificationListener", "Notification Listener Connected")
            AutoSaveForegroundService.startIfEnabled(applicationContext)
        } catch (t: Throwable) {
            Log.e("NotificationListener", "Error on listener connected: ${t.message}", t)
        }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        try {
            val packageName = sbn.packageName ?: return
            val notification = sbn.notification ?: return
            val extras = notification.extras ?: return
            val isGroup = extras.getBoolean(Notification.EXTRA_IS_GROUP_CONVERSATION, false) ||
                !extras.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE).isNullOrBlank()
            val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString() ?: ""
            val text = (extras.getCharSequence(Notification.EXTRA_BIG_TEXT)
                ?: extras.getCharSequence(Notification.EXTRA_TEXT))?.toString() ?: ""
            val subText = extras.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString()
            val conversationTitle = extras.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE)?.toString()
            val textLines = extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)
                ?.mapNotNull { it?.toString()?.trim()?.takeIf { s -> s.isNotEmpty() } }
                ?: emptyList()
            val messagePairs = extractSenderAndTextPairsFromMessagingStyle(extras)
            val senderHint = messagePairs.lastOrNull()?.first

            scope.launch {
                try {
                    if (!::repo.isInitialized) {
                        repo = ContactsRepository(AppDatabase.getDatabase(applicationContext))
                    }
                    processNotificationBatch(
                        packageName = packageName,
                        title = title,
                        text = text,
                        subText = subText,
                        senderHint = senderHint,
                        conversationTitle = conversationTitle,
                        textLines = textLines,
                        messagePairs = messagePairs,
                        isGroupConversation = isGroup
                    )
                } catch (t: Throwable) {
                    Log.e("NotificationListener", "Error handling notification in background: ${t.message}", t)
                }
            }
        } catch (t: Throwable) {
            Log.e("NotificationListener", "Error processing posted notification: ${t.message}", t)
        }
    }

    @Suppress("DEPRECATION")
    private fun extractSenderAndTextPairsFromMessagingStyle(extras: Bundle): List<Pair<String?, String>> {
        return try {
            val rawMessages: Array<out Parcelable>? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                extras.getParcelableArray(Notification.EXTRA_MESSAGES, Parcelable::class.java)
            } else {
                extras.getParcelableArray(Notification.EXTRA_MESSAGES)
            }
            if (rawMessages.isNullOrEmpty()) return emptyList()
            rawMessages.mapNotNull { item ->
                val bundle = item as? Bundle ?: return@mapNotNull null
                val senderName = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    val person = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        bundle.getParcelable("sender_person", android.app.Person::class.java)
                    } else {
                        bundle.getParcelable("sender_person")
                    }
                    person?.name?.toString()?.trim()?.takeIf { it.isNotBlank() }
                        ?: bundle.getCharSequence("sender")?.toString()?.trim()?.takeIf { it.isNotBlank() }
                } else {
                    bundle.getCharSequence("sender")?.toString()?.trim()?.takeIf { it.isNotBlank() }
                }
                val msgText = bundle.getCharSequence("text")?.toString()?.trim().orEmpty()
                if (senderName != null || msgText.isNotEmpty()) {
                    senderName to msgText
                } else {
                    null
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun resolveTargetContact(
        title: String,
        text: String,
        subText: String?,
        senderHint: String?,
        allowTextFallback: Boolean = false
    ): ExtractedNotificationContact? {
        val extracted = extractPhoneAndPushName(
            title = title,
            text = text,
            subText = subText,
            senderHint = senderHint,
            allowTextFallback = allowTextFallback
        )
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

    internal suspend fun processNotificationBatch(
        packageName: String?,
        title: String,
        text: String,
        subText: String? = null,
        senderHint: String? = null,
        conversationTitle: String? = null,
        textLines: List<String> = emptyList(),
        messagePairs: List<Pair<String?, String>> = emptyList(),
        isGroupConversation: Boolean = false
    ): Boolean {
        val pkg = packageName ?: return false
        val baseSource = WhatsAppMonitoringConfig.resolveNotificationSourceIfEnabled(applicationContext, pkg)
            ?: return false

        if (isGroupConversation && AppPreferences.isSkipGroupNotificationsEnabled(applicationContext)) {
            Log.d("NotificationListener", "Skipping $baseSource group conversation notification: $title")
            return false
        }

        val allowTextFallback = baseSource == WhatsAppMonitoringConfig.SOURCE_CALL_NOTIFICATION ||
            isGenericNotificationHeader(title)

        var anySaved = false

        // 1. Primary notification title / text / subText
        val primary = resolveTargetContact(
            title = title,
            text = text,
            subText = subText,
            senderHint = senderHint,
            allowTextFallback = allowTextFallback
        )
        if (primary != null) {
            val snippet = buildSnippet(baseSource, title, text)
            if (persistExtractedContact(pkg, baseSource, primary, snippet)) {
                anySaved = true
            }
        }

        // 2. Conversation title fallback (when not skipped as group)
        if (!conversationTitle.isNullOrBlank() && conversationTitle != title) {
            val convTarget = extractPhoneAndPushName(
                title = conversationTitle,
                text = text,
                subText = subText,
                senderHint = senderHint,
                allowTextFallback = false
            )
            if (convTarget != null) {
                val snippet = buildSnippet(baseSource, conversationTitle, text)
                if (persistExtractedContact(pkg, baseSource, convTarget, snippet)) {
                    anySaved = true
                }
            }
        }

        // 3. MessagingStyle entries (all recent senders, not just the last one)
        for ((sender, msgText) in messagePairs) {
            if (!sender.isNullOrBlank()) {
                val msgTarget = extractPhoneAndPushName(
                    title = sender,
                    text = msgText,
                    subText = subText,
                    senderHint = null,
                    allowTextFallback = baseSource == WhatsAppMonitoringConfig.SOURCE_CALL_NOTIFICATION
                )
                if (msgTarget != null) {
                    val snippet = buildSnippet(baseSource, sender, msgText)
                    if (persistExtractedContact(pkg, baseSource, msgTarget, snippet)) {
                        anySaved = true
                    }
                }
            }
        }

        // 4. InboxStyle / stacked summary lines (e.g. "+967 777 123 456: مرحبا")
        for (line in textLines) {
            val senderPart = line.substringBefore(':').trim()
            val bodyPart = if (line.contains(':')) line.substringAfter(':').trim() else ""
            val lineTarget = extractPhoneAndPushName(
                title = senderPart,
                text = bodyPart,
                subText = subText,
                senderHint = null,
                allowTextFallback = baseSource == WhatsAppMonitoringConfig.SOURCE_CALL_NOTIFICATION
            ) ?: if (isGenericNotificationHeader(title) || baseSource == WhatsAppMonitoringConfig.SOURCE_CALL_NOTIFICATION) {
                extractPhoneFromText(line)
            } else {
                null
            }
            if (lineTarget != null) {
                val snippet = buildSnippet(baseSource, senderPart, bodyPart.ifBlank { line })
                if (persistExtractedContact(pkg, baseSource, lineTarget, snippet)) {
                    anySaved = true
                }
            }
        }

        return anySaved
    }

    private fun buildSnippet(sourceLabel: String, title: String, text: String): String {
        val cleanText = text.ifBlank { title }.take(60)
        return when (sourceLabel) {
            WhatsAppMonitoringConfig.SOURCE_CALL_NOTIFICATION -> "مكالمة/إشعار هاتف: $cleanText"
            WhatsAppMonitoringConfig.SOURCE_SMS_NOTIFICATION -> "رسالة SMS: $cleanText"
            else -> "رسالة $sourceLabel: $cleanText"
        }
    }

    private suspend fun persistExtractedContact(
        pkg: String,
        sourceLabel: String,
        target: ExtractedNotificationContact,
        snippet: String
    ): Boolean {
        val normalized = PhoneNumberUtils.normalize(target.phoneNumber)
        if (normalized.length < 7) return false
        val now = System.currentTimeMillis()
        val dedupKey = "$pkg:$normalized"
        val lastSeen = recentlyProcessed[dedupKey]
        if (lastSeen != null && (now - lastSeen) < 60_000L) {
            return false
        }
        recentlyProcessed[dedupKey] = now
        if (recentlyProcessed.size > 500) {
            recentlyProcessed.entries.removeIf { (now - it.value) > 120_000L }
        }
        Log.d("NotificationListener", "Found $sourceLabel phone number to parse: ${target.phoneNumber}, pushName=${target.pushName}")
        return repo.processNewConnection(
            applicationContext,
            target.phoneNumber,
            sourceLabel,
            snippet,
            pushName = target.pushName
        )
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

        val allowTextFallback = sourceLabel == WhatsAppMonitoringConfig.SOURCE_CALL_NOTIFICATION ||
            isGenericNotificationHeader(title)
        val target = resolveTargetContact(title, text, subText, senderHint, allowTextFallback = allowTextFallback)
        if (target == null) {
            Log.d("NotificationListener", "$sourceLabel Notification Title contains letters or short, ignoring (probably saved contact): $title")
            return false
        }

        return persistExtractedContact(
            pkg = pkg,
            sourceLabel = sourceLabel,
            target = target,
            snippet = buildSnippet(sourceLabel, title, text)
        )
    }

    internal fun processNotificationContent(
        packageName: String?,
        title: String,
        text: String,
        subText: String? = null,
        senderHint: String? = null,
        isGroupConversation: Boolean = false
    ) {
        scope.launch {
            try {
                if (!::repo.isInitialized) {
                    repo = ContactsRepository(AppDatabase.getDatabase(applicationContext))
                }
                processNotificationContentSync(
                    packageName = packageName,
                    title = title,
                    text = text,
                    subText = subText,
                    senderHint = senderHint,
                    isGroupConversation = isGroupConversation
                )
            } catch (t: Throwable) {
                Log.e("NotificationListener", "Failed to persist contact from notification: ${t.message}", t)
            }
        }
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        // Not used
    }

    override fun onDestroy() {
        try {
            scope.cancel()
        } catch (t: Throwable) {
            Log.e("NotificationListener", "Error cancelling scope on destroy: ${t.message}", t)
        }
        Log.d("NotificationListener", "Notification Listener Service Destroyed")
        super.onDestroy()
    }

    companion object {
        private val BIDI_AND_CONTROL_REGEX = Regex("[\\u200E\\u200F\\u202A-\\u202E\\u2066-\\u2069]")
        private val EMBEDDED_PHONE_REGEX = Regex("""(\+?[\d\u0660-\u0669\u06F0-\u06F9][\d\u0660-\u0669\u06F0-\u06F9\s\-().]{6,20}[\d\u0660-\u0669\u06F0-\u06F9])""")
        private val TILDE_PREFIX_NAME_REGEX = Regex("""^\s*~\s*([^:\n]{2,40}?)(?:\s*[:\-•(]|$)""")
        private val GENERIC_HEADER_KEYWORDS = listOf(
            "whatsapp", "واتساب", "واتساب الأعمال",
            "missed call", "incoming call", "ongoing call", "voice call", "video call",
            "مكالمة فائتة", "مكالمة واردة", "مكالمة جارية", "مكالمة صوتية", "مكالمة فيديو",
            "مكالمات فائتة", "مكالمة لم يُرد عليها", "مكالمة لم يرد عليها",
            "phone", "dialer", "الهاتف", "المكالمات",
            "messages", "new message", "رسائل", "رسالة جديدة", "الرسائل"
        )

        internal fun isGenericNotificationHeader(rawTitle: String?): Boolean {
            val clean = BIDI_AND_CONTROL_REGEX.replace(rawTitle.orEmpty(), "").trim().lowercase()
            if (clean.isEmpty()) return true
            return GENERIC_HEADER_KEYWORDS.any { kw -> clean.contains(kw) }
        }

        internal fun extractPhoneFromText(rawText: String?): ExtractedNotificationContact? {
            if (rawText.isNullOrBlank()) return null
            val cleanText = BIDI_AND_CONTROL_REGEX.replace(rawText, "").trim()
            val match = EMBEDDED_PHONE_REGEX.find(cleanText) ?: return null
            val rawPhonePart = match.value
            val digits = PhoneNumberUtils.cleanNumber(rawPhonePart)
            if (digits.length < 7) return null
            if (digits.length >= 8 || rawPhonePart.trim().startsWith("+")) {
                return ExtractedNotificationContact(
                    phoneNumber = digits,
                    pushName = extractTildePushName(cleanText)
                )
            }
            return null
        }

        /**
         * Extracts an unsaved phone number AND an optional WhatsApp sender Push Name.
         * Supports formats like:
         * - "+967 777 123 456" with subText/senderHint "~ أحمد" or text "~ أحمد: مرحبا"
         * - "+967 777 123 456 (~ أحمد)"
         * - "~ محمد علي (+966 50 123 4567)"
         * - "+967 777 123 456 • Ali"
         * - Generic/call/summary headers where the number appears in [text] (when [allowTextFallback] is true)
         */
        internal fun extractPhoneAndPushName(
            title: String,
            text: String = "",
            subText: String? = null,
            senderHint: String? = null,
            allowTextFallback: Boolean = false
        ): ExtractedNotificationContact? {
            val cleanTitle = BIDI_AND_CONTROL_REGEX.replace(title, "").trim()
            if (cleanTitle.isEmpty()) {
                return if (allowTextFallback) extractPhoneFromText(text) else null
            }

            val hasLetters = cleanTitle.any { c ->
                c.isLetter() || (c.code in 0x0600..0x06FF)
            }

            // Case 1: Pure unsaved phone number in notification title
            if (!hasLetters) {
                val cleanedPhone = PhoneNumberUtils.cleanNumber(cleanTitle)
                if (cleanedPhone.length < 7) {
                    return if (allowTextFallback) extractPhoneFromText(text) else null
                }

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

            // Case 4: Generic/call/summary notification where the phone number is inside the body text
            if (allowTextFallback || isGenericNotificationHeader(cleanTitle)) {
                return extractPhoneFromText(text)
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
