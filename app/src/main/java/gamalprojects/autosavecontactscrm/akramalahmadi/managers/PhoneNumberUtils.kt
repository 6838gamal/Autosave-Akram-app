package gamalsolutions.gamalprojects.autosavecontactscrm.managers

object PhoneNumberUtils {

    /**
     * Common ITU-T country calling codes sorted longest-first (3 -> 2 -> 1 digits)
     * so prefix detection always prefers the most specific code (e.g. 967 before 96).
     */
    private val KNOWN_COUNTRY_CODES = listOf(
        // 3-digit (MENA, GCC, Africa, Europe, Asia)
        "967", "966", "971", "965", "974", "973", "968", "962", "963", "964", "961", "970", "972",
        "249", "212", "213", "216", "218", "222", "252", "253", "251", "254", "255", "256", "234",
        "233", "237", "221", "225", "243", "244", "260", "263", "265", "267", "268", "994", "995",
        "996", "998", "992", "993", "976", "977", "880", "886", "852", "853", "855", "856", "351",
        "352", "353", "354", "355", "356", "357", "358", "359", "370", "371", "372", "373", "374",
        "375", "380", "381", "382", "385", "386", "387", "389", "420", "421", "960",
        // 2-digit
        "20", "27", "30", "31", "32", "33", "34", "36", "39", "40", "41", "43", "44", "45", "46",
        "47", "48", "49", "51", "52", "53", "54", "55", "56", "57", "58", "60", "61", "62", "63",
        "64", "65", "66", "81", "82", "84", "86", "90", "91", "92", "93", "94", "95", "98",
        // 1-digit
        "1", "7"
    )

    /**
     * Converts Arabic-Indic / Eastern Arabic numerals to ASCII digits,
     * then strips any non-digit character.
     */
    fun cleanNumber(phone: String): String {
        val sb = StringBuilder(phone.length)
        for (ch in phone) {
            when (ch) {
                in '0'..'9' -> sb.append(ch)
                in '\u0660'..'\u0669' -> sb.append(('0'.code + (ch.code - 0x0660)).toChar())
                in '\u06F0'..'\u06F9' -> sb.append(('0'.code + (ch.code - 0x06F0)).toChar())
            }
        }
        return sb.toString()
    }

    /**
     * Extracts an explicit country code (if present via '+', '00', or full international digit length)
     * paired with the remaining national significant digits (without leading trunk '0').
     */
    fun extractCountryCodeAndNational(phone: String): Pair<String?, String> {
        val trimmed = phone.trim()
        val hasPlusPrefix = trimmed.startsWith("+") || trimmed.startsWith("\u200E+") || trimmed.startsWith("\u200F+") || trimmed.startsWith("\u202A+")
        var digits = cleanNumber(trimmed)
        if (digits.isEmpty()) return null to ""

        val hadDoubleZero = digits.startsWith("00") && digits.length > 4
        while (digits.startsWith("00") && digits.length > 2) {
            digits = digits.substring(2)
        }

        val explicitlyInternational = hasPlusPrefix || hadDoubleZero

        // Always detect Yemen (967) when length >= 10 (e.g. 967777123456 or 9671234567)
        if (digits.startsWith("967") && digits.length >= 10) {
            var national = digits.substring(3)
            while (national.startsWith("0") && national.length >= 8) {
                national = national.substring(1)
            }
            return "967" to national
        }

        // For explicit international (+ / 00) OR full-length international numbers (>= 11 digits)
        if (explicitlyInternational || digits.length >= 11) {
            val matchedCc = KNOWN_COUNTRY_CODES.firstOrNull { cc ->
                digits.startsWith(cc) && (digits.length - cc.length) in 6..11 &&
                    (explicitlyInternational || (cc.length >= 2 && digits.length >= cc.length + 8))
            }
            if (matchedCc != null) {
                var national = digits.substring(matchedCc.length)
                while (national.startsWith("0") && national.length >= 7) {
                    national = national.substring(1)
                }
                return matchedCc to national
            }
        }

        // Otherwise strip local trunk zeros (e.g. 0777123456 -> 777123456, 0501234567 -> 501234567)
        while (digits.startsWith("0") && digits.length >= 8) {
            digits = digits.substring(1)
        }
        return null to digits
    }

    /**
     * Converts a phone number into strict E.164 format (+<cc><national>) when a country code
     * is detected or supplied via [defaultCountryCode].
     */
    fun toE164(phone: String, defaultCountryCode: String = "967"): String {
        val (cc, national) = extractCountryCodeAndNational(phone)
        if (national.isEmpty()) return ""
        val resolvedCc = cc ?: cleanNumber(defaultCountryCode).takeIf { it.isNotEmpty() } ?: return national
        return "+$resolvedCc$national"
    }

    /**
     * Standardizes a phone number to its national core digits for backward-compatible
     * database indexing and matching.
     * In Yemen, a mobile number like 777777777 can appear as:
     * +967777777777, 00967777777777, 967777777777, 0777777777, 777777777.
     */
    fun normalize(phone: String): String {
        val (_, national) = extractCountryCodeAndNational(phone)
        if (national.isEmpty()) return ""

        // Consistent matching on core last 9 digits for national numbers
        if (national.length >= 9) {
            return national.substring(national.length - 9)
        }

        return national
    }

    /**
     * Compares two phone numbers for equality after country-code-aware normalization.
     * Prevents cross-country collisions (e.g. +966501234567 vs +971501234567) while
     * matching local/international variants of the same number (+96777..., 0096777..., 077..., 77...).
     */
    fun areNumbersEqual(p1: String, p2: String): Boolean {
        val (cc1, _) = extractCountryCodeAndNational(p1)
        val (cc2, _) = extractCountryCodeAndNational(p2)
        if (cc1 != null && cc2 != null && cc1 != cc2) {
            return false
        }
        val n1 = normalize(p1)
        val n2 = normalize(p2)
        if (n1.isEmpty() || n2.isEmpty()) return false
        return n1 == n2
    }
}
