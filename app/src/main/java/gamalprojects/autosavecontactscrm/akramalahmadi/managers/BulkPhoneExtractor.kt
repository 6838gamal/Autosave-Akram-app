package gamalprojects.autosavecontactscrm.akramalahmadi.managers

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.util.zip.ZipInputStream

data class ExtractedBulkContact(
    val phoneNumber: String,
    val normalizedPhone: String,
    val pushName: String? = null,
    val isAlreadySaved: Boolean = false,
    val isSelected: Boolean = !isAlreadySaved
)

/**
 * Play-safe bulk phone number extractor for pasted WhatsApp messages,
 * shared text/files (ACTION_SEND), exported WhatsApp chat files (.txt / .zip),
 * CSV spreadsheets, and vCard (.vcf) files — requiring zero AccessibilityService
 * or broad storage permissions.
 */
object BulkPhoneExtractor {

    private const val MAX_FILE_BYTES = 5 * 1024 * 1024 // 5 MB safety cap
    private const val DEFAULT_MAX_RESULTS = 500

    private val BIDI_REGEX = Regex("[\\u200E\\u200F\\u202A-\\u202E\\u2066-\\u2069]")
    private val PHONE_CANDIDATE_REGEX = Regex(
        """(\+?[\d\u0660-\u0669\u06F0-\u06F9][\d\u0660-\u0669\u06F0-\u06F9\s\-().]{6,20}[\d\u0660-\u0669\u06F0-\u06F9])"""
    )
    private val DATE_LIKE_REGEX = Regex("""^\s*\d{1,4}[/\-.]\d{1,2}[/\-.]\d{1,4}\s*$""")
    private val TIME_LIKE_REGEX = Regex("""^\s*\d{1,2}:\d{2}(?::\d{2})?\s*([AaPp][Mm]|ص|م)?\s*$""")
    private val WHATSAPP_EXPORT_LINE_REGEX = Regex(
        """^(?:\[[^\]]+\]|\d{1,4}[/\-.]\d{1,2}[/\-.]\d{1,4},?\s+\d{1,2}:\d{2}(?::\d{2})?(?:\s*[AaPp][Mm]|\s*[صم])?\s*[-–])\s*([^:]{1,80}):\s*.*$"""
    )
    private val VCARD_TEL_REGEX = Regex("""^TEL[^:]*:\s*(.+)$""", RegexOption.IGNORE_CASE)
    private val VCARD_FN_REGEX = Regex("""^FN[^:]*:\s*(.+)$""", RegexOption.IGNORE_CASE)

    fun extractFromText(
        rawText: String,
        maxResults: Int = DEFAULT_MAX_RESULTS
    ): List<ExtractedBulkContact> {
        if (rawText.isBlank()) return emptyList()

        val seenNorms = HashSet<String>()
        val results = ArrayList<ExtractedBulkContact>()
        var currentVCardName: String? = null

        val lines = rawText.lineSequence()
        for (rawLine in lines) {
            if (results.size >= maxResults) break
            val cleanedLine = BIDI_REGEX.replace(rawLine, "").trim()
            if (cleanedLine.isEmpty()) continue

            // Handle vCard blocks cleanly
            if (cleanedLine.equals("BEGIN:VCARD", ignoreCase = true)) {
                currentVCardName = null
                continue
            }
            if (cleanedLine.equals("END:VCARD", ignoreCase = true)) {
                currentVCardName = null
                continue
            }
            VCARD_FN_REGEX.matchEntire(cleanedLine)?.let { match ->
                currentVCardName = AppPreferences.sanitizePushName(match.groupValues[1].trim())
                continue
            }
            VCARD_TEL_REGEX.matchEntire(cleanedLine)?.let { match ->
                addCandidateIfValid(
                    token = match.groupValues[1].trim(),
                    hintName = currentVCardName,
                    seenNorms = seenNorms,
                    results = results
                )
                continue
            }

            if (cleanedLine.length < 7) continue
            if (DATE_LIKE_REGEX.matches(cleanedLine) || TIME_LIKE_REGEX.matches(cleanedLine)) continue

            // Prioritize sender portion on WhatsApp exported chat lines:
            // e.g. "27/12/2026, 09:10 - +967 777 123 456: مرحباً"
            val exportMatch = WHATSAPP_EXPORT_LINE_REGEX.matchEntire(cleanedLine)
            if (exportMatch != null) {
                val sender = exportMatch.groupValues[1].trim()
                val senderHadPhone = extractTokensFromSegment(
                    segment = sender,
                    fallbackRemainder = null,
                    seenNorms = seenNorms,
                    results = results,
                    maxResults = maxResults
                )
                if (senderHadPhone && results.size >= maxResults) break
                // Also inspect the message body for shared customer numbers
                val bodyStart = cleanedLine.indexOf(':', startIndex = exportMatch.groups[1]!!.range.last + 1)
                if (bodyStart in 0 until cleanedLine.lastIndex) {
                    val body = cleanedLine.substring(bodyStart + 1).trim()
                    extractTokensFromSegment(
                        segment = body,
                        fallbackRemainder = null,
                        seenNorms = seenNorms,
                        results = results,
                        maxResults = maxResults
                    )
                }
                continue
            }

            extractTokensFromSegment(
                segment = cleanedLine,
                fallbackRemainder = cleanedLine,
                seenNorms = seenNorms,
                results = results,
                maxResults = maxResults
            )
        }

        return results
    }

    private fun extractTokensFromSegment(
        segment: String,
        fallbackRemainder: String?,
        seenNorms: HashSet<String>,
        results: ArrayList<ExtractedBulkContact>,
        maxResults: Int
    ): Boolean {
        var foundAny = false
        for (match in PHONE_CANDIDATE_REGEX.findAll(segment)) {
            if (results.size >= maxResults) break
            val token = match.value.trim()
            val hintName = fallbackRemainder?.let { fullLine ->
                val remainder = fullLine
                    .replaceFirst(match.value, " ")
                    .replace(Regex("[()\\[\\]~•|,;:]+"), " ")
                    .trim()
                if (remainder.length in 2..40 &&
                    remainder.any { it.isLetter() || it.code in 0x0600..0x06FF } &&
                    !remainder.contains("واتساب") &&
                    !remainder.contains("whatsapp", ignoreCase = true)
                ) {
                    AppPreferences.sanitizePushName(remainder)
                } else {
                    null
                }
            }
            if (addCandidateIfValid(token, hintName, seenNorms, results)) {
                foundAny = true
            }
        }
        return foundAny
    }

    private fun addCandidateIfValid(
        token: String,
        hintName: String?,
        seenNorms: HashSet<String>,
        results: ArrayList<ExtractedBulkContact>
    ): Boolean {
        val cleaned = BIDI_REGEX.replace(token, "").trim()
        val digits = PhoneNumberUtils.cleanNumber(cleaned)
        if (digits.length !in 7..15) return false

        val hasIntlPrefix = cleaned.startsWith("+") || digits.startsWith("00")
        if (!hasIntlPrefix && digits.length < 8) return false
        if (cleaned.count { it == '-' } == 2 && cleaned.length <= 10 && !hasIntlPrefix) return false
        if (digits.toSet().size <= 1) return false

        val norm = PhoneNumberUtils.normalize(digits)
        if (norm.length < 7 || !seenNorms.add(norm)) return false

        val displayPhone = if (cleaned.startsWith("+")) "+$digits" else digits
        results.add(
            ExtractedBulkContact(
                phoneNumber = displayPhone,
                normalizedPhone = norm,
                pushName = hintName
            )
        )
        return true
    }

    suspend fun extractTextFromUri(context: Context, uri: Uri): String = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val mime = resolver.getType(uri)?.lowercase().orEmpty()
        val uriString = uri.toString().lowercase()
        val looksLikeZip = mime.contains("zip") || uriString.endsWith(".zip")

        val bytes = resolver.openInputStream(uri)?.use { input ->
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            var total = 0
            while (total < MAX_FILE_BYTES) {
                val read = input.read(buffer, 0, minOf(buffer.size, MAX_FILE_BYTES - total))
                if (read <= 0) break
                out.write(buffer, 0, read)
                total += read
            }
            out.toByteArray()
        } ?: return@withContext ""

        if (looksLikeZip || (bytes.size >= 4 && bytes[0] == 'P'.code.toByte() && bytes[1] == 'K'.code.toByte())) {
            val sb = StringBuilder()
            ZipInputStream(bytes.inputStream()).use { zis ->
                var entry = zis.nextEntry
                while (entry != null && sb.length < MAX_FILE_BYTES) {
                    val name = entry.name.lowercase()
                    if (!entry.isDirectory && (name.endsWith(".txt") || name.endsWith(".csv") || name.endsWith(".vcf"))) {
                        val entryOut = ByteArrayOutputStream()
                        val buf = ByteArray(4096)
                        var remaining = MAX_FILE_BYTES - sb.length
                        while (remaining > 0) {
                            val n = zis.read(buf, 0, minOf(buf.size, remaining))
                            if (n <= 0) break
                            entryOut.write(buf, 0, n)
                            remaining -= n
                        }
                        sb.append(entryOut.toString(Charsets.UTF_8.name())).append('\n')
                    }
                    zis.closeEntry()
                    entry = zis.nextEntry
                }
            }
            sb.toString()
        } else {
            bytes.toString(Charsets.UTF_8)
        }
    }
}
