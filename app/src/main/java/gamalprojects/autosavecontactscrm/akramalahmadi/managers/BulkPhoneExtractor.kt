package gamalprojects.autosavecontactscrm.akramalahmadi.managers

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.nio.charset.Charset
import java.util.zip.ZipInputStream

data class ExtractedBulkContact(
    val phoneNumber: String,
    val normalizedPhone: String,
    val pushName: String? = null,
    val isAlreadySaved: Boolean = false,
    val isSelected: Boolean = !isAlreadySaved
)

data class BulkExtractionResult(
    val contacts: List<ExtractedBulkContact>,
    val detectedFormat: String,
    val fileName: String? = null
)

/**
 * Multi-format contacts database & message extractor supporting:
 * - vCard (.vcf v2.1 / v3.0 / v4.0) with line unfolding & QUOTED-PRINTABLE UTF-8 decoding
 * - CSV / TSV (.csv, .tsv) with RFC 4180 quote handling & Arabic/English header detection
 * - JSON (.json) arrays or wrapped objects ({ "contacts": [...] })
 * - ZIP archives (.zip) containing .vcf / .csv / .tsv / .json / .txt files
 * - Plain text / WhatsApp exported chats (.txt)
 */
object BulkPhoneExtractor {

    private const val MAX_FILE_BYTES = 20 * 1024 * 1024 // 20 MB safety cap
    private const val DEFAULT_MAX_RESULTS = 5000

    private val BIDI_REGEX = Regex("[\\u200E\\u200F\\u202A-\\u202E\\u2066-\\u2069\\uFEFF]")
    private val PHONE_CANDIDATE_REGEX = Regex(
        """(\+?[\d\u0660-\u0669\u06F0-\u06F9][\d\u0660-\u0669\u06F0-\u06F9\s\-().]{6,20}[\d\u0660-\u0669\u06F0-\u06F9])"""
    )
    private val DATE_LIKE_REGEX = Regex("""^\s*\d{1,4}[/\-.]\d{1,2}[/\-.]\d{1,4}\s*$""")
    private val TIME_LIKE_REGEX = Regex("""^\s*\d{1,2}:\d{2}(?::\d{2})?\s*([AaPp][Mm]|ص|م)?\s*$""")
    private val WHATSAPP_EXPORT_LINE_REGEX = Regex(
        """^(?:\[[^\]]+\]|\d{1,4}[/\-.]\d{1,2}[/\-.]\d{1,4},?\s+\d{1,2}:\d{2}(?::\d{2})?(?:\s*[AaPp][Mm]|\s*[صم])?\s*[-–])\s*([^:]{1,80}):\s*.*$"""
    )

    private val NAME_HEADERS = listOf(
        "fullname", "full_name", "displayname", "display_name", "name",
        "original_name", "originalname", "contactname", "contact_name",
        "firstname", "first_name", "givenname", "given_name",
        "الاسم", "اسم", "اسم العميل", "الاسم الكامل", "عميل"
    )
    private val FAMILY_HEADERS = listOf(
        "lastname", "last_name", "familyname", "family_name", "surname", "اللقب", "اسم العائلة"
    )
    private val PHONE_HEADERS = listOf(
        "phone", "mobile", "tel", "telephone", "cell", "whatsapp", "number",
        "originalphone", "original_phone", "phonenumber", "phone_number",
        "mobilenumber", "mobile_number", "digits",
        "رقم", "الجوال", "جوال", "الهاتف", "هاتف", "تلفون", "موبايل", "واتساب", "رقم الجوال", "رقم الهاتف"
    )
    private val JSON_WRAPPER_KEYS = listOf("contacts", "clients", "data", "items", "records", "users", "list")

    fun extractFromText(
        rawText: String,
        hintFileName: String? = null,
        maxResults: Int = DEFAULT_MAX_RESULTS
    ): List<ExtractedBulkContact> {
        return extractFromTextWithMeta(rawText, hintFileName, maxResults).contacts
    }

    fun extractFromTextWithMeta(
        rawText: String,
        hintFileName: String? = null,
        maxResults: Int = DEFAULT_MAX_RESULTS
    ): BulkExtractionResult {
        val cleaned = rawText.removePrefix("\uFEFF")
        if (cleaned.isBlank()) {
            return BulkExtractionResult(emptyList(), "TXT", hintFileName)
        }

        val lowerName = hintFileName?.lowercase().orEmpty()
        val trimmedStart = cleaned.trimStart()

        return when {
            lowerName.endsWith(".vcf") || lowerName.endsWith(".vcard") ||
                trimmedStart.startsWith("BEGIN:VCARD", ignoreCase = true) ||
                cleaned.contains("\nBEGIN:VCARD", ignoreCase = true) -> {
                BulkExtractionResult(
                    contacts = parseVCard(cleaned, maxResults),
                    detectedFormat = "VCF",
                    fileName = hintFileName
                )
            }
            lowerName.endsWith(".json") ||
                (trimmedStart.startsWith("[") && trimmedStart.contains(":")) ||
                (trimmedStart.startsWith("{") && JSON_WRAPPER_KEYS.any { trimmedStart.contains("\"$it\"", ignoreCase = true) }) -> {
                val jsonContacts = parseJson(cleaned, maxResults)
                if (jsonContacts.isNotEmpty()) {
                    BulkExtractionResult(jsonContacts, "JSON", hintFileName)
                } else {
                    BulkExtractionResult(parsePlainOrChatText(cleaned, maxResults), "TXT", hintFileName)
                }
            }
            lowerName.endsWith(".csv") || lowerName.endsWith(".tsv") || looksLikeDelimitedTable(cleaned) -> {
                val sep = if (lowerName.endsWith(".tsv")) '\t' else detectDelimiter(cleaned)
                val csvContacts = parseDelimited(cleaned, sep, maxResults)
                if (csvContacts.isNotEmpty()) {
                    BulkExtractionResult(csvContacts, if (sep == '\t') "TSV" else "CSV", hintFileName)
                } else {
                    BulkExtractionResult(parsePlainOrChatText(cleaned, maxResults), "TXT", hintFileName)
                }
            }
            else -> {
                BulkExtractionResult(parsePlainOrChatText(cleaned, maxResults), "TXT", hintFileName)
            }
        }
    }

    suspend fun extractTextFromUri(context: Context, uri: Uri): String = withContext(Dispatchers.IO) {
        extractFromUriWithMeta(context, uri).contacts.joinToString("\n") {
            if (!it.pushName.isNullOrBlank()) "${it.pushName}: ${it.phoneNumber}" else it.phoneNumber
        }
    }

    suspend fun extractFromUriWithMeta(
        context: Context,
        uri: Uri,
        maxResults: Int = DEFAULT_MAX_RESULTS
    ): BulkExtractionResult = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val fileName = resolveDisplayName(context, uri)
        val mime = resolver.getType(uri)?.lowercase().orEmpty()
        val lowerName = fileName?.lowercase().orEmpty()
        val looksLikeZip = mime.contains("zip") || lowerName.endsWith(".zip") || uri.toString().lowercase().endsWith(".zip")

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
        } ?: return@withContext BulkExtractionResult(emptyList(), "EMPTY", fileName)

        if (looksLikeZip || (bytes.size >= 4 && bytes[0] == 'P'.code.toByte() && bytes[1] == 'K'.code.toByte())) {
            val seenNorms = HashSet<String>()
            val aggregated = ArrayList<ExtractedBulkContact>()
            var lastFormat = "ZIP"
            ZipInputStream(bytes.inputStream()).use { zis ->
                var entry = zis.nextEntry
                while (entry != null && aggregated.size < maxResults) {
                    val entryName = entry.name
                    val entryLower = entryName.lowercase()
                    if (!entry.isDirectory && (
                            entryLower.endsWith(".vcf") ||
                                entryLower.endsWith(".vcard") ||
                                entryLower.endsWith(".csv") ||
                                entryLower.endsWith(".tsv") ||
                                entryLower.endsWith(".json") ||
                                entryLower.endsWith(".txt")
                            )
                    ) {
                        val entryBytes = readBoundedBytes(zis, MAX_FILE_BYTES / 2)
                        val entryText = decodeSmartCharset(entryBytes)
                        val parsed = extractFromTextWithMeta(entryText, entryName, maxResults - aggregated.size)
                        lastFormat = "ZIP (${parsed.detectedFormat})"
                        for (c in parsed.contacts) {
                            if (seenNorms.add(c.normalizedPhone)) {
                                aggregated.add(c)
                            }
                        }
                    }
                    zis.closeEntry()
                    entry = zis.nextEntry
                }
            }
            return@withContext BulkExtractionResult(aggregated, lastFormat, fileName)
        }

        val text = decodeSmartCharset(bytes)
        extractFromTextWithMeta(text, fileName, maxResults)
    }

    // -------------------------------------------------------------------------
    // vCard (.vcf v2.1 / v3.0 / v4.0) parser with unfolding & QUOTED-PRINTABLE
    // -------------------------------------------------------------------------

    internal fun parseVCard(raw: String, maxResults: Int): List<ExtractedBulkContact> {
        val seenNorms = HashSet<String>()
        val results = ArrayList<ExtractedBulkContact>()

        // Unfold RFC 2426 / 6350 folded lines AND vCard 2.1 quoted-printable soft breaks ("=\r\n")
        val rawLines = raw.replace("\r\n", "\n").replace('\r', '\n').split('\n')
        val unfolded = ArrayList<String>(rawLines.size)
        for (line in rawLines) {
            if (unfolded.isNotEmpty() && (line.startsWith(" ") || line.startsWith("\t"))) {
                val lastIdx = unfolded.lastIndex
                unfolded[lastIdx] = unfolded[lastIdx] + line.substring(1)
            } else if (unfolded.isNotEmpty() &&
                unfolded.last().endsWith("=") &&
                unfolded.last().contains("QUOTED-PRINTABLE", ignoreCase = true)
            ) {
                val lastIdx = unfolded.lastIndex
                unfolded[lastIdx] = unfolded[lastIdx].dropLast(1) + line
            } else if (unfolded.isNotEmpty() &&
                unfolded.last().endsWith("=") &&
                unfolded.last().contains(":") &&
                isLikelyQpContinuation(unfolded.last())
            ) {
                val lastIdx = unfolded.lastIndex
                unfolded[lastIdx] = unfolded[lastIdx].dropLast(1) + line
            } else {
                unfolded.add(line)
            }
        }

        var currentFn: String? = null
        var currentStructuredN: String? = null
        var currentPhones = ArrayList<String>()

        fun flushCard() {
            val bestName = currentFn?.takeIf { it.isNotBlank() } ?: currentStructuredN?.takeIf { it.isNotBlank() }
            val cleanName = bestName?.let { sanitizeContactName(it) }
            for (phone in currentPhones) {
                if (results.size >= maxResults) break
                addCandidateIfValid(phone, cleanName, seenNorms, results)
            }
            currentFn = null
            currentStructuredN = null
            currentPhones = ArrayList()
        }

        for (line in unfolded) {
            if (results.size >= maxResults) break
            val trimmed = line.trim()
            if (trimmed.isEmpty()) continue
            if (trimmed.equals("BEGIN:VCARD", ignoreCase = true)) {
                flushCard()
                continue
            }
            if (trimmed.equals("END:VCARD", ignoreCase = true)) {
                flushCard()
                continue
            }

            val colonIdx = line.indexOf(':')
            if (colonIdx <= 0) continue
            val header = line.substring(0, colonIdx).trim()
            val valuePart = line.substring(colonIdx + 1)
            // Strip optional vCard group prefix (e.g. "item1.TEL;TYPE=CELL")
            val propName = header.substringBefore(';').substringAfterLast('.').uppercase()
            val isQuotedPrintable = header.contains("QUOTED-PRINTABLE", ignoreCase = true)
            val charsetName = extractVCardCharset(header)

            when (propName) {
                "FN" -> {
                    val decoded = decodeVCardValue(valuePart, isQuotedPrintable, charsetName)
                    if (decoded.isNotBlank()) currentFn = decoded
                }
                "N" -> {
                    val decoded = decodeVCardValue(valuePart, isQuotedPrintable, charsetName)
                    val parts = decoded.split(';').map { it.trim() }
                    val family = parts.getOrNull(0).orEmpty()
                    val given = parts.getOrNull(1).orEmpty()
                    val middle = parts.getOrNull(2).orEmpty()
                    val assembled = listOf(given, middle, family)
                        .filter { it.isNotBlank() }
                        .joinToString(" ")
                    if (assembled.isNotBlank()) currentStructuredN = assembled
                }
                "TEL" -> {
                    val rawTel = decodeVCardValue(valuePart, isQuotedPrintable, charsetName)
                        .removePrefix("tel:")
                        .removePrefix("TEL:")
                        .trim()
                    if (rawTel.isNotBlank()) currentPhones.add(rawTel)
                }
            }
        }
        flushCard()

        return results
    }

    private fun isLikelyQpContinuation(line: String): Boolean {
        val afterColon = line.substringAfter(':', "")
        return Regex("""=[0-9A-Fa-f]{2}""").containsMatchIn(afterColon)
    }

    private fun extractVCardCharset(header: String): String {
        val match = Regex("""CHARSET=([^;:\s]+)""", RegexOption.IGNORE_CASE).find(header)
        return match?.groupValues?.getOrNull(1)?.trim().orEmpty().ifBlank { "UTF-8" }
    }

    private fun decodeVCardValue(value: String, isQp: Boolean, charsetName: String): String {
        val decoded = if (isQp) {
            decodeQuotedPrintable(value, charsetName)
        } else {
            value
        }
        return decoded
            .replace("\\,", ",")
            .replace("\\;", ";")
            .replace("\\n", " ")
            .replace("\\N", " ")
            .replace("\\\\", "\\")
            .trim()
    }

    private fun decodeQuotedPrintable(input: String, charsetName: String): String {
        val cleaned = input.replace("=\r\n", "").replace("=\n", "")
        val out = ByteArrayOutputStream(cleaned.length)
        var i = 0
        while (i < cleaned.length) {
            val ch = cleaned[i]
            if (ch == '=' && i + 2 < cleaned.length) {
                val hi = cleaned[i + 1].digitToIntOrNull(16)
                val lo = cleaned[i + 2].digitToIntOrNull(16)
                if (hi != null && lo != null) {
                    out.write((hi shl 4) or lo)
                    i += 3
                    continue
                }
            }
            out.write(ch.code and 0xFF)
            i++
        }
        val charset = try {
            Charset.forName(charsetName)
        } catch (_: Exception) {
            Charsets.UTF_8
        }
        return out.toString(charset.name())
    }

    // -------------------------------------------------------------------------
    // CSV / TSV parser (Google Contacts, Outlook, Excel Arabic & English)
    // -------------------------------------------------------------------------

    private fun looksLikeDelimitedTable(text: String): Boolean {
        val firstLines = text.lineSequence().take(5).filter { it.isNotBlank() }.toList()
        if (firstLines.size < 2) return false
        val first = firstLines.first()
        val commaCount = first.count { it == ',' }
        val semiCount = first.count { it == ';' }
        val tabCount = first.count { it == '\t' }
        val maxDelim = maxOf(commaCount, semiCount, tabCount)
        if (maxDelim < 1) return false
        val lowerHeader = first.lowercase()
        return PHONE_HEADERS.any { lowerHeader.contains(it) } ||
            NAME_HEADERS.any { lowerHeader.contains(it) }
    }

    private fun detectDelimiter(text: String): Char {
        val firstLine = text.lineSequence().firstOrNull { it.isNotBlank() }.orEmpty()
        val tab = firstLine.count { it == '\t' }
        val semi = firstLine.count { it == ';' }
        val comma = firstLine.count { it == ',' }
        return when {
            tab >= semi && tab >= comma && tab > 0 -> '\t'
            semi > comma -> ';'
            else -> ','
        }
    }

    internal fun parseDelimited(raw: String, delimiter: Char, maxResults: Int): List<ExtractedBulkContact> {
        val seenNorms = HashSet<String>()
        val results = ArrayList<ExtractedBulkContact>()
        val lines = raw.replace("\r\n", "\n").replace('\r', '\n').lineSequence()
            .filter { it.isNotBlank() }
            .toList()
        if (lines.isEmpty()) return emptyList()

        val firstRow = splitCsvLine(lines.first(), delimiter)
        val normalizedHeaders = firstRow.map {
            BIDI_REGEX.replace(it, "").trim().lowercase().replace(Regex("[_\\-]+"), " ")
        }
        val phoneColIndices = normalizedHeaders.mapIndexedNotNull { idx, h ->
            if (PHONE_HEADERS.any { key -> h == key || h.contains(key) }) idx else null
        }
        val nameColIndices = normalizedHeaders.mapIndexedNotNull { idx, h ->
            if (NAME_HEADERS.any { key -> h == key || h.contains(key) }) idx else null
        }
        val familyColIndices = normalizedHeaders.mapIndexedNotNull { idx, h ->
            if (FAMILY_HEADERS.any { key -> h == key || h.contains(key) }) idx else null
        }

        val hasHeaderRow = phoneColIndices.isNotEmpty() || nameColIndices.isNotEmpty()
        val startIndex = if (hasHeaderRow) 1 else 0

        for (i in startIndex until lines.size) {
            if (results.size >= maxResults) break
            val cols = splitCsvLine(lines[i], delimiter)
            if (cols.isEmpty()) continue

            val nameParts = ArrayList<String>()
            if (nameColIndices.isNotEmpty()) {
                val primary = nameColIndices.firstNotNullOfOrNull { idx ->
                    cols.getOrNull(idx)?.trim()?.takeIf { it.isNotBlank() }
                }
                if (primary != null) nameParts.add(primary)
                val family = familyColIndices.firstNotNullOfOrNull { idx ->
                    cols.getOrNull(idx)?.trim()?.takeIf { it.isNotBlank() }
                }
                if (family != null && primary != null && !primary.contains(family)) {
                    nameParts.add(family)
                }
            }
            val rowName = nameParts.joinToString(" ").trim().takeIf { it.isNotBlank() }
                ?.let { sanitizeContactName(it) }

            if (phoneColIndices.isNotEmpty()) {
                var addedFromTargetCols = false
                for (colIdx in phoneColIndices) {
                    val cell = cols.getOrNull(colIdx)?.trim().orEmpty()
                    if (cell.isBlank()) continue
                    // Some Google Contacts CSV cells join multiple numbers with ":::"
                    for (sub in cell.split(":::", ";", "|", "/")) {
                        if (results.size >= maxResults) break
                        if (addCandidateIfValid(sub.trim(), rowName, seenNorms, results)) {
                            addedFromTargetCols = true
                        }
                    }
                }
                if (!addedFromTargetCols) {
                    for (cell in cols) {
                        if (results.size >= maxResults) break
                        extractTokensFromSegment(cell, null, seenNorms, results, maxResults, rowName)
                    }
                }
            } else {
                // Headerless CSV: infer name from first non-phone alphabetic column
                val guessedName = rowName ?: cols.firstOrNull { cell ->
                    val t = cell.trim()
                    t.length in 2..50 &&
                        t.any { it.isLetter() || it.code in 0x0600..0x06FF } &&
                        PhoneNumberUtils.cleanNumber(t).length < 7
                }?.let { sanitizeContactName(it) }
                for (cell in cols) {
                    if (results.size >= maxResults) break
                    extractTokensFromSegment(cell, null, seenNorms, results, maxResults, guessedName)
                }
            }
        }
        return results
    }

    private fun splitCsvLine(line: String, delimiter: Char): List<String> {
        val result = ArrayList<String>()
        val sb = StringBuilder()
        var inQuotes = false
        var i = 0
        while (i < line.length) {
            val ch = line[i]
            when {
                ch == '"' -> {
                    if (inQuotes && i + 1 < line.length && line[i + 1] == '"') {
                        sb.append('"')
                        i++
                    } else {
                        inQuotes = !inQuotes
                    }
                }
                ch == delimiter && !inQuotes -> {
                    result.add(sb.toString())
                    sb.setLength(0)
                }
                else -> sb.append(ch)
            }
            i++
        }
        result.add(sb.toString())
        return result
    }

    // -------------------------------------------------------------------------
    // JSON parser (arrays or wrapped objects)
    // -------------------------------------------------------------------------

    internal fun parseJson(raw: String, maxResults: Int): List<ExtractedBulkContact> {
        val seenNorms = HashSet<String>()
        val results = ArrayList<ExtractedBulkContact>()
        val trimmed = raw.trim()
        val array = try {
            when {
                trimmed.startsWith("[") -> JSONArray(trimmed)
                trimmed.startsWith("{") -> {
                    val obj = JSONObject(trimmed)
                    val foundKey = JSON_WRAPPER_KEYS.firstOrNull { obj.optJSONArray(it) != null }
                    if (foundKey != null) obj.getJSONArray(foundKey) else JSONArray().put(obj)
                }
                else -> return emptyList()
            }
        } catch (_: Exception) {
            return emptyList()
        }

        for (i in 0 until array.length()) {
            if (results.size >= maxResults) break
            val item = array.opt(i)
            when (item) {
                is String -> extractTokensFromSegment(item, item, seenNorms, results, maxResults)
                is JSONObject -> {
                    val name = findJsonString(item, NAME_HEADERS)
                        ?.let { sanitizeContactName(it) }
                    var foundPhone = false
                    val keysIter = item.keys()
                    while (keysIter.hasNext() && results.size < maxResults) {
                        val k = keysIter.next()
                        val kl = k.lowercase().replace(Regex("[_\\-]+"), " ")
                        if (PHONE_HEADERS.any { kl == it || kl.contains(it) }) {
                            val rawVal = item.opt(k)
                            if (rawVal is JSONArray) {
                                for (j in 0 until rawVal.length()) {
                                    if (addCandidateIfValid(rawVal.optString(j), name, seenNorms, results)) {
                                        foundPhone = true
                                    }
                                }
                            } else {
                                val strVal = rawVal?.toString().orEmpty()
                                if (addCandidateIfValid(strVal, name, seenNorms, results)) {
                                    foundPhone = true
                                }
                            }
                        }
                    }
                    if (!foundPhone) {
                        val allValues = item.toString()
                        extractTokensFromSegment(allValues, null, seenNorms, results, maxResults, name)
                    }
                }
            }
        }
        return results
    }

    private fun findJsonString(obj: JSONObject, candidateKeys: List<String>): String? {
        val keysIter = obj.keys()
        while (keysIter.hasNext()) {
            val k = keysIter.next()
            val kl = k.lowercase().replace(Regex("[_\\-]+"), " ")
            if (candidateKeys.any { kl == it || kl.contains(it) }) {
                val value = obj.optString(k).trim()
                if (value.isNotBlank() && value != "null") return value
            }
        }
        return null
    }

    // -------------------------------------------------------------------------
    // Plain text / WhatsApp exported chat parser
    // -------------------------------------------------------------------------

    private fun parsePlainOrChatText(rawText: String, maxResults: Int): List<ExtractedBulkContact> {
        val seenNorms = HashSet<String>()
        val results = ArrayList<ExtractedBulkContact>()

        for (rawLine in rawText.lineSequence()) {
            if (results.size >= maxResults) break
            val cleanedLine = BIDI_REGEX.replace(rawLine, "").trim()
            if (cleanedLine.length < 7) continue
            if (DATE_LIKE_REGEX.matches(cleanedLine) || TIME_LIKE_REGEX.matches(cleanedLine)) continue

            val exportMatch = WHATSAPP_EXPORT_LINE_REGEX.matchEntire(cleanedLine)
            if (exportMatch != null) {
                val sender = exportMatch.groupValues[1].trim()
                extractTokensFromSegment(sender, null, seenNorms, results, maxResults)
                val bodyStart = cleanedLine.indexOf(':', startIndex = exportMatch.groups[1]!!.range.last + 1)
                if (bodyStart in 0 until cleanedLine.lastIndex) {
                    val body = cleanedLine.substring(bodyStart + 1).trim()
                    extractTokensFromSegment(body, null, seenNorms, results, maxResults)
                }
                continue
            }

            extractTokensFromSegment(cleanedLine, cleanedLine, seenNorms, results, maxResults)
        }
        return results
    }

    private fun extractTokensFromSegment(
        segment: String,
        fallbackRemainder: String?,
        seenNorms: HashSet<String>,
        results: ArrayList<ExtractedBulkContact>,
        maxResults: Int,
        explicitName: String? = null
    ): Boolean {
        var foundAny = false
        for (match in PHONE_CANDIDATE_REGEX.findAll(segment)) {
            if (results.size >= maxResults) break
            val token = match.value.trim()
            val hintName = explicitName ?: fallbackRemainder?.let { fullLine ->
                val remainder = fullLine
                    .replaceFirst(match.value, " ")
                    .replace(Regex("[()\\[\\]~•|,;:]+"), " ")
                    .trim()
                if (remainder.length in 2..40 &&
                    remainder.any { it.isLetter() || it.code in 0x0600..0x06FF } &&
                    !remainder.contains("واتساب") &&
                    !remainder.contains("whatsapp", ignoreCase = true)
                ) {
                    sanitizeContactName(remainder)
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
                pushName = hintName?.takeIf { it.isNotBlank() }
            )
        )
        return true
    }

    private fun sanitizeContactName(raw: String): String? {
        val cleaned = BIDI_REGEX.replace(raw, "").trim().replace(Regex("\\s+"), " ")
        if (cleaned.length < 2) return null
        return cleaned.take(60)
    }

    private fun readBoundedBytes(stream: java.io.InputStream, maxBytes: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(4096)
        var total = 0
        while (total < maxBytes) {
            val n = stream.read(buf, 0, minOf(buf.size, maxBytes - total))
            if (n <= 0) break
            out.write(buf, 0, n)
            total += n
        }
        return out.toByteArray()
    }

    private fun decodeSmartCharset(bytes: ByteArray): String {
        if (bytes.size >= 2) {
            if (bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte()) {
                return String(bytes, 2, bytes.size - 2, Charsets.UTF_16LE)
            }
            if (bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte()) {
                return String(bytes, 2, bytes.size - 2, Charsets.UTF_16BE)
            }
        }
        val text = if (bytes.size >= 3 &&
            bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()
        ) {
            String(bytes, 3, bytes.size - 3, Charsets.UTF_8)
        } else {
            String(bytes, Charsets.UTF_8)
        }
        return text
    }

    private fun resolveDisplayName(context: Context, uri: Uri): String? {
        return try {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        if (idx >= 0) cursor.getString(idx) else null
                    } else null
                } ?: uri.lastPathSegment
        } catch (_: Exception) {
            uri.lastPathSegment
        }
    }
}
