package gamalprojects.autosavecontactscrm.akramalahmadi.managers

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import java.security.MessageDigest
import java.security.SecureRandom
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class NormalizedAccountIdentity(
    val accountId: String,
    val accountType: String
)

data class CountryCallingCode(
    val dialCode: String,
    val nameAr: String,
    val nameEn: String
)

object SubscriptionConstants {
    // Support WhatsApp number in international digits format (no leading +)
    const val SUPPORT_WHATSAPP_PHONE = "967772920748"
    const val SUPPORT_WHATSAPP_DISPLAY = "+967 772 920 748"
    const val UPDATES_WHATSAPP_CHANNEL_NAME = "اندرويد الاحمدي"
    const val UPDATES_WHATSAPP_CHANNEL_URL = "https://whatsapp.com/channel/0029VaffVKAJJhzPYPfoE31g"

    const val ACCOUNT_TYPE_EMAIL = "email"
    const val ACCOUNT_TYPE_PHONE = "phone"
    const val ACCOUNT_TYPE_BOTH = "both"
    const val ACCOUNT_TYPE_PENDING = "pending"

    const val ACCOUNT_STATUS_ACTIVE = "active"
    const val ACCOUNT_STATUS_EXPIRED = "expired"
    const val ACCOUNT_STATUS_SUSPENDED = "suspended"

    const val NETWORK_EVENT_RATE_LIMIT_MS = 60L * 60_000L // Max once per hour
    const val CLOCK_TAMPER_TOLERANCE_MS = 5L * 60_000L // 5 minutes backward jump

    val COMMON_COUNTRY_CODES: List<CountryCallingCode> = listOf(
        CountryCallingCode("+967", "اليمن", "Yemen"),
        CountryCallingCode("+966", "السعودية", "Saudi Arabia"),
        CountryCallingCode("+971", "الإمارات", "UAE"),
        CountryCallingCode("+974", "قطر", "Qatar"),
        CountryCallingCode("+965", "الكويت", "Kuwait"),
        CountryCallingCode("+968", "عُمان", "Oman"),
        CountryCallingCode("+973", "البحرين", "Bahrain"),
        CountryCallingCode("+962", "الأردن", "Jordan"),
        CountryCallingCode("+20", "مصر", "Egypt"),
        CountryCallingCode("+964", "العراق", "Iraq"),
        CountryCallingCode("+970", "فلسطين", "Palestine"),
        CountryCallingCode("+961", "لبنان", "Lebanon"),
        CountryCallingCode("+963", "سوريا", "Syria"),
        CountryCallingCode("+249", "السودان", "Sudan"),
        CountryCallingCode("+218", "ليبيا", "Libya"),
        CountryCallingCode("+212", "المغرب", "Morocco"),
        CountryCallingCode("+213", "الجزائر", "Algeria"),
        CountryCallingCode("+216", "تونس", "Tunisia"),
        CountryCallingCode("+90", "تركيا", "Turkey"),
        CountryCallingCode("+1", "أمريكا / كندا", "USA / Canada"),
        CountryCallingCode("+44", "بريطانيا", "UK")
    )

    // Application salt combined with recovery secrets before SHA-256 hashing
    private const val RECOVERY_SECRET_SALT = "GamalCRM::AutoSave::RecoverySalt::v5#967"
    private const val SECRET_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
    private val EMAIL_REGEX = Regex("^[A-Za-z0-9+_.-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$")
    private val secureRandom = SecureRandom()

    fun generateRecoverySecret(): String {
        fun randomSegment(): String {
            val sb = StringBuilder(4)
            repeat(4) {
                sb.append(SECRET_ALPHABET[secureRandom.nextInt(SECRET_ALPHABET.length)])
            }
            return sb.toString()
        }
        return "RCV-${randomSegment()}-${randomSegment()}"
    }

    fun normalizeRecoverySecret(raw: String): String {
        val cleaned = raw.trim().uppercase(Locale.US)
            .replace(" ", "")
            .replace("_", "-")
        if (cleaned.isBlank()) return ""
        val alnum = cleaned.filter { it.isLetterOrDigit() }
        if (alnum.length == 11 && alnum.startsWith("RCV")) {
            return "RCV-${alnum.substring(3, 7)}-${alnum.substring(7, 11)}"
        }
        return cleaned
    }

    fun hashRecoverySecret(rawSecret: String): String {
        val normalized = normalizeRecoverySecret(rawSecret)
        val input = "$normalized|$RECOVERY_SECRET_SALT"
        val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    private val SHA256_HEX_REGEX = Regex("^[a-fA-F0-9]{64}$")
    private val PLAINTEXT_SECRET_REGEX = Regex("^RCV[\\s_-]?[A-Z0-9]{4}[\\s_-]?[A-Z0-9]{4}$", RegexOption.IGNORE_CASE)

    fun isSha256HexHash(value: String?): Boolean {
        val trimmed = value?.trim().orEmpty()
        return trimmed.length == 64 && SHA256_HEX_REGEX.matches(trimmed)
    }

    fun isPlaintextRecoverySecret(value: String?): Boolean {
        val trimmed = value?.trim().orEmpty()
        if (trimmed.isBlank()) return false
        return PLAINTEXT_SECRET_REGEX.matches(trimmed) ||
            trimmed.startsWith("RCV-", ignoreCase = true)
    }

    /**
     * Guarantees no unhashed plaintext `RCV-XXXX-XXXX` secret is ever persisted or transmitted.
     * - Plaintext secrets are always converted via salted SHA-256.
     * - Existing 64-char SHA-256 hashes are preserved in canonical lowercase hex.
     */
    fun sanitizeRecoverySecretHash(rawOrHash: String?): String? {
        val trimmed = rawOrHash?.trim()?.takeIf { it.isNotBlank() } ?: return null
        return when {
            isPlaintextRecoverySecret(trimmed) -> hashRecoverySecret(trimmed)
            isSha256HexHash(trimmed) -> trimmed.lowercase(Locale.US)
            else -> trimmed
        }
    }

    fun isValidBoundAccountId(
        accountId: String?,
        accountType: String? = null
    ): Boolean {
        val trimmed = accountId?.trim()?.takeIf { it.isNotBlank() } ?: return false
        if (accountType.equals(ACCOUNT_TYPE_PENDING, ignoreCase = true)) return false
        if (trimmed.equals(ACCOUNT_TYPE_PENDING, ignoreCase = true)) return false
        if (trimmed.startsWith("USR-", ignoreCase = true)) return false
        return true
    }

    /**
     * Supports email, phone, or both (separated by ',' or '|').
     * Returns null if input is blank or malformed.
     */
    fun parseAndNormalizeAccount(
        rawInput: String,
        rawSecondaryPhone: String? = null
    ): NormalizedAccountIdentity? {
        val trimmedPrimary = rawInput.trim()
        val trimmedSecondary = rawSecondaryPhone?.trim().orEmpty()

        if (trimmedPrimary.isBlank() && trimmedSecondary.isBlank()) return null

        // Explicit dual input or delimited "email|phone"
        if (trimmedSecondary.isNotBlank()) {
            val email = normalizeEmailOrNull(trimmedPrimary)
            val phone = normalizePhoneOrNull(trimmedSecondary)
            if (email != null && phone != null) {
                return NormalizedAccountIdentity(
                    accountId = "$email|$phone",
                    accountType = ACCOUNT_TYPE_BOTH
                )
            }
            return null
        }

        val parts = trimmedPrimary.split('|', ',').map { it.trim() }.filter { it.isNotBlank() }
        if (parts.size == 2) {
            val e1 = normalizeEmailOrNull(parts[0])
            val p1 = normalizePhoneOrNull(parts[1])
            val e2 = normalizeEmailOrNull(parts[1])
            val p2 = normalizePhoneOrNull(parts[0])
            if (e1 != null && p1 != null) {
                return NormalizedAccountIdentity("$e1|$p1", ACCOUNT_TYPE_BOTH)
            }
            if (e2 != null && p2 != null) {
                return NormalizedAccountIdentity("$e2|$p2", ACCOUNT_TYPE_BOTH)
            }
        }

        if (trimmedPrimary.contains('@')) {
            val email = normalizeEmailOrNull(trimmedPrimary) ?: return null
            return NormalizedAccountIdentity(email, ACCOUNT_TYPE_EMAIL)
        }

        val phone = normalizePhoneOrNull(trimmedPrimary) ?: return null
        return NormalizedAccountIdentity(phone, ACCOUNT_TYPE_PHONE)
    }

    fun normalizeEmailOrNull(raw: String): String? {
        val cleaned = raw.trim().lowercase(Locale.US)
        return if (EMAIL_REGEX.matches(cleaned)) cleaned else null
    }

    fun normalizePhoneOrNull(raw: String): String? {
        val cleanedDigits = PhoneNumberUtils.cleanNumber(raw)
        if (cleanedDigits.length < 7 || cleanedDigits.length > 16) return null
        val normalized = PhoneNumberUtils.normalize(raw)
        return normalized.takeIf { it.length >= 7 } ?: cleanedDigits
    }

    fun normalizeCountryCodeOrNull(rawCountryCode: String): String? {
        var digits = PhoneNumberUtils.cleanNumber(rawCountryCode.trim())
        while (digits.startsWith("00") && digits.length > 2) {
            digits = digits.substring(2)
        }
        digits = digits.trimStart('0')
        if (digits.length !in 1..4) return null
        return "+$digits"
    }

    fun normalizePhoneWithCountryCodeOrNull(
        rawCountryCode: String,
        rawLocalPhone: String
    ): String? {
        val normalizedCode = normalizeCountryCodeOrNull(rawCountryCode) ?: return null
        val codeDigits = normalizedCode.removePrefix("+")
        val trimmedLocal = rawLocalPhone.trim()
        // Reject accidentally pasted full '+' international number in local field if it mismatches country code,
        // or if local field starts with '+' without matching country code structure
        var localDigits = PhoneNumberUtils.cleanNumber(trimmedLocal)
        if (trimmedLocal.startsWith("+") && localDigits.startsWith(codeDigits)) {
            localDigits = localDigits.removePrefix(codeDigits)
        } else if (localDigits.startsWith("00$codeDigits") && localDigits.length >= codeDigits.length + 8) {
            localDigits = localDigits.removePrefix("00$codeDigits")
        }
        while (localDigits.startsWith("0") && localDigits.length >= 8) {
            localDigits = localDigits.substring(1)
        }
        if (localDigits.length !in 6..12) return null
        val combinedDigits = "$codeDigits$localDigits"
        if (combinedDigits.length !in 8..15) return null
        return "+$combinedDigits"
    }

    fun parseRecoveryContactWithCountryCode(
        isEmailMode: Boolean,
        emailInput: String,
        countryCodeInput: String,
        phoneInput: String
    ): NormalizedAccountIdentity? {
        return if (isEmailMode) {
            val email = normalizeEmailOrNull(emailInput) ?: return null
            NormalizedAccountIdentity(email, ACCOUNT_TYPE_EMAIL)
        } else {
            val phoneWithCode = normalizePhoneWithCountryCodeOrNull(countryCodeInput, phoneInput) ?: return null
            NormalizedAccountIdentity(phoneWithCode, ACCOUNT_TYPE_PHONE)
        }
    }

    fun normalizeDigitsToAscii(raw: String): String {
        val sb = StringBuilder(raw.length)
        for (ch in raw) {
            when (ch) {
                in '\u0660'..'\u0669' -> sb.append(('0'.code + (ch.code - 0x0660)).toChar())
                in '\u06F0'..'\u06F9' -> sb.append(('0'.code + (ch.code - 0x06F0)).toChar())
                else -> sb.append(ch)
            }
        }
        return sb.toString()
    }

    /**
     * Extracts an explicit subscription duration in months (1..24) from Arabic or English text.
     * Checks multi-month phrases (e.g. "3 أشهر", "ربع سنوي", "نصف سنوي", "شهرين") before
     * bare single-month ("شهر") or annual ("سنة", "سنوي") tokens so shorter plans are never
     * misclassified as 12 months. Returns 0 if no month-based duration is explicitly stated.
     */
    fun extractExplicitMonthsFromText(raw: String?): Int {
        if (raw.isNullOrBlank()) return 0
        val normalized = normalizeDigitsToAscii(raw)
            .uppercase(Locale.ROOT)
            .replace(Regex("[\\u064B-\\u0652\\u0640]"), "") // strip Arabic diacritics/tatweel
            .trim()
        if (normalized.isBlank()) return 0

        // 1. Numeric + month unit anywhere in text (e.g., "باقة 3 أشهر", "3-month plan", "3M")
        MONTH_DIGIT_REGEX.find(normalized)?.let { match ->
            val n = match.groupValues[1].toIntOrNull()
            if (n != null && n in 1..24) return n
        }
        // Shorthand like "M3", "M6", "M12"
        MONTH_PREFIX_REGEX.find(normalized)?.let { match ->
            val n = match.groupValues[1].toIntOrNull()
            if (n != null && n in 1..24) return n
        }

        // 2. Named Arabic/English multi-month phrases (checked before "شهر" and "سنة"/"سنوي")
        for ((months, regex) in NAMED_MONTH_PATTERNS) {
            if (regex.containsMatchIn(normalized)) return months
        }

        return 0
    }

    private val MONTH_DIGIT_REGEX = Regex(
        "(?<![\\d.])(\\d{1,2})\\s*[\\-_]*\\s*(MONTHS?|M|شهر|أشهر|اشهر|شهور|شهرا)(?![A-Z\\d\\p{L}])"
    )
    private val MONTH_PREFIX_REGEX = Regex("(?<![A-Z\\d])M(\\d{1,2})(?![A-Z\\d\\p{L}])")

    private val NAMED_MONTH_PATTERNS: List<Pair<Int, Regex>> = listOf(
        11 to Regex("(أحد عشر|احد عشر|إحدى عشر|احدى عشر|ELEVEN[\\s_\\-]*MONTHS?)"),
        10 to Regex("(عشرة?\\s*(أشهر|اشهر|شهور|شهرا)|(?<![A-Z\\d])TEN[\\s_\\-]*MONTHS?(?![A-Z\\d]))"),
        9 to Regex("(تسعة?\\s*(أشهر|اشهر|شهور|شهرا)|(?<![A-Z\\d])NINE[\\s_\\-]*MONTHS?(?![A-Z\\d]))"),
        8 to Regex("(ثمان(ية?|ي)?\\s*(أشهر|اشهر|شهور|شهرا)|(?<![A-Z\\d])EIGHT[\\s_\\-]*MONTHS?(?![A-Z\\d]))"),
        7 to Regex("(سبعة?\\s*(أشهر|اشهر|شهور|شهرا)|(?<![A-Z\\d])SEVEN[\\s_\\-]*MONTHS?(?![A-Z\\d]))"),
        6 to Regex("(ستة?\\s*(أشهر|اشهر|شهور|شهرا)|نصف?\\s*(سنوي|سنة|سنه)|(?<![A-Z\\d])(SEMI[\\s_\\-]*ANNUAL(LY)?|HALF[\\s_\\-]*YEAR(LY)?|BI[\\s_\\-]*ANNUAL(LY)?|SIX[\\s_\\-]*MONTHS?)(?![A-Z\\d]))"),
        5 to Regex("(خمسة?\\s*(أشهر|اشهر|شهور|شهرا)|(?<![A-Z\\d])FIVE[\\s_\\-]*MONTHS?(?![A-Z\\d]))"),
        4 to Regex("([أا]ربعة?\\s*(أشهر|اشهر|شهور|شهرا)|(?<![A-Z\\d])FOUR[\\s_\\-]*MONTHS?(?![A-Z\\d]))"),
        3 to Regex("(ثلاثة?\\s*(أشهر|اشهر|شهور|شهرا)|ربع\\s*(سنوي|سنة|سنه)|(?<![A-Z\\d])(QUARTER(LY)?|THREE[\\s_\\-]*MONTHS?)(?![A-Z\\d]))"),
        2 to Regex("((ال)?شهرين|(ال)?شهران|(?<![A-Z\\d])(TWO[\\s_\\-]*MONTHS?|BI[\\s_\\-]*MONTHLY)(?![A-Z\\d]))"),
        12 to Regex("(اثن[اي]\\s*عشر|سنة\\s*واحدة|سنه\\s*واحده|عام\\s*واحد|(?<![\\d\\p{L}])(سنة|سنه|سنوي|سنوية|سنويا|عام)(?![\\d\\p{L}])|(?<![A-Z\\d])(TWELVE[\\s_\\-]*MONTHS?|ANNUAL(LY)?|YEAR(LY)?)(?![A-Z\\d]))"),
        1 to Regex("(شهر\\s*واحد|(?<![\\d\\p{L}])(ال)?شهر(ي|ية|يا)?(?![\\d\\p{L}])|(?<![A-Z\\d])(ONE[\\s_\\-]*MONTHS?|MONTHLY)(?![A-Z\\d]))")
    )

    fun formatTimestamp(millis: Long): String {
        return SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date(millis))
    }

    fun formatRemainingTimeText(remainingMinutes: Long, arabic: Boolean = true): String {
        val mins = remainingMinutes.coerceAtLeast(0L)
        val days = mins / 1440L
        val hours = (mins % 1440L) / 60L
        val remMins = mins % 60L
        return if (arabic) {
            when {
                days > 0 -> "$days يوم و $hours ساعة ($mins دقيقة)"
                hours > 0 -> "$hours ساعة و $remMins دقيقة"
                else -> "$remMins دقيقة"
            }
        } else {
            when {
                days > 0 -> "${days}d ${hours}h (${mins}m)"
                hours > 0 -> "${hours}h ${remMins}m"
                else -> "${remMins}m"
            }
        }
    }

    fun buildWhatsAppMessage(
        accountId: String,
        accountType: String,
        oldUserId: String,
        newUserId: String,
        deviceModel: String,
        requestedAtMillis: Long,
        remainingMinutes: Long
    ): String {
        val typeLabel = when (accountType) {
            ACCOUNT_TYPE_PHONE -> "رقم الجوال"
            else -> "رقم الجوال"
        }
        val displayUserId = newUserId.ifBlank { oldUserId }.trim()
        return buildString {
            appendLine("مرحباً إدارة حفظ جهات الاتصال| الأحمدي، أرجو تأكيد استعادة وتفعيل اشتراكي:")
            if (displayUserId.isNotBlank()) {
                appendLine("• معرف الحساب: $displayUserId")
            }
            if (accountId.isNotBlank() && accountId != displayUserId) {
                appendLine("• $typeLabel: $accountId")
            }
            appendLine("• وقت الطلب: ${formatTimestamp(requestedAtMillis)}")
            appendLine("• الوقت المتبقي: ${formatRemainingTimeText(remainingMinutes, arabic = true)}")
        }.trim()
    }

    fun openWhatsApp(
        context: Context,
        phone: String = SUPPORT_WHATSAPP_PHONE,
        message: String
    ): Boolean {
        val digits = phone.filter { it.isDigit() }.ifBlank { SUPPORT_WHATSAPP_PHONE }
        val encoded = Uri.encode(message)
        val directUri = Uri.parse("https://wa.me/$digits?text=$encoded")

        // Try native WhatsApp / WhatsApp Business packages first, then generic web browser fallback
        val waIntent = Intent(Intent.ACTION_VIEW, directUri).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return try {
            context.startActivity(waIntent)
            true
        } catch (_: Exception) {
            try {
                val webFallback = Intent(
                    Intent.ACTION_VIEW,
                    Uri.parse("https://api.whatsapp.com/send?phone=$digits&text=$encoded")
                ).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(webFallback)
                true
            } catch (_: Exception) {
                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                cm?.setPrimaryClip(ClipData.newPlainText("WhatsApp Recovery", "$SUPPORT_WHATSAPP_DISPLAY\n$message"))
                false
            }
        }
    }

    fun openUpdatesChannel(context: Context): Boolean {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(UPDATES_WHATSAPP_CHANNEL_URL)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return try {
            context.startActivity(intent)
            true
        } catch (_: Exception) {
            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            cm?.setPrimaryClip(ClipData.newPlainText(UPDATES_WHATSAPP_CHANNEL_NAME, UPDATES_WHATSAPP_CHANNEL_URL))
            false
        }
    }
}
