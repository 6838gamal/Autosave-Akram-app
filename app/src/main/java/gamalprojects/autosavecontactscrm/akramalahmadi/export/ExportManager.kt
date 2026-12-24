package gamalsolutions.gamalprojects.autosavecontactscrm.export

import android.app.Activity
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.DocumentsContract
import androidx.core.content.FileProvider
import gamalsolutions.gamalprojects.autosavecontactscrm.database.Contact
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

enum class ExportFormat(
    val extension: String,
    val mimeType: String,
    val labelAr: String,
    val labelEn: String,
    val subtitleAr: String,
    val subtitleEn: String
) {
    XLSX(
        extension = "xlsx",
        mimeType = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
        labelAr = "ملف إكسل (Excel)",
        labelEn = "Excel Workbook (.xlsx)",
        subtitleAr = "جدول منسق RTL مع أعمدة واضحة وأرقام سليمة (.xlsx)",
        subtitleEn = "Formatted spreadsheet with clear columns and intact numbers (.xlsx)"
    ),
    CSV(
        extension = "csv",
        mimeType = "text/csv",
        labelAr = "ملف جدول نصي (CSV)",
        labelEn = "CSV Table (.csv)",
        subtitleAr = "ملف خفيف متوافق مع الأنظمة وGoogle Sheets (.csv)",
        subtitleEn = "Lightweight table compatible with Google Sheets and Excel (.csv)"
    ),
    VCF(
        extension = "vcf",
        mimeType = "text/x-vcard",
        labelAr = "ملف جهات اتصال (vCard)",
        labelEn = "vCard Contacts (.vcf)",
        subtitleAr = "لاستيراد الأرقام مباشرة إلى هاتف أي مستلم (.vcf)",
        subtitleEn = "Import saved contacts directly into any phone address book (.vcf)"
    )
}

enum class ShareChannel(
    val labelAr: String,
    val labelEn: String,
    val packageNames: List<String>
) {
    WHATSAPP("واتساب", "WhatsApp", listOf("com.whatsapp")),
    WHATSAPP_BUSINESS("واتساب الأعمال", "WhatsApp Business", listOf("com.whatsapp.w4b")),
    TELEGRAM("تيليجرام", "Telegram", listOf("org.telegram.messenger", "org.thunderdog.challegram")),
    GMAIL("البريد / Gmail", "Email / Gmail", listOf("com.google.android.gm")),
    WHATSAPP_TEXT("رسالة نصية واتساب", "WhatsApp Text", listOf("com.whatsapp", "com.whatsapp.w4b")),
    SYSTEM_CHOOSER("تطبيقات أخرى", "Other Apps", emptyList())
}

sealed class ShareOutcome {
    data class Launched(val finalFileName: String) : ShareOutcome()
    data class TargetNotInstalled(val appName: String) : ShareOutcome()
    data object EmptyContacts : ShareOutcome()
    data class Failed(val message: String) : ShareOutcome()
}

object ExportManager {

    private val invalidFileNameChars = Regex("[\\\\/:*?\"<>|\\p{Cntrl}]+")

    fun defaultBaseFileName(sourceFilter: String = "الكل"): String {
        val dateStamp = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        val prefix = when (sourceFilter.trim()) {
            "واتساب" -> "عملاء_واتساب"
            "واتساب الأعمال" -> "عملاء_واتساب_الأعمال"
            "مكالمة" -> "عملاء_المكالمات"
            "رسالة SMS" -> "عملاء_الرسائل"
            "المحدد" -> "عملاء_محددون"
            else -> "جهات_الاتصال_المحفوظة"
        }
        return "${prefix}_$dateStamp"
    }

    fun sanitizeFileName(rawName: String, format: ExportFormat): String {
        var cleaned = rawName
            .replace(invalidFileNameChars, "_")
            .replace(Regex("_+"), "_")
            .trim()
            .trim('.', '_')
        if (cleaned.isBlank()) {
            cleaned = defaultBaseFileName()
        }
        // Strip known export extensions if the user typed them so we don't produce .xlsx.xlsx
        val knownExts = listOf(".xlsx", ".xls", ".csv", ".vcf")
        for (ext in knownExts) {
            if (cleaned.endsWith(ext, ignoreCase = true)) {
                cleaned = cleaned.dropLast(ext.length).trim().trim('.', '_')
                break
            }
        }
        if (cleaned.isBlank()) {
            cleaned = defaultBaseFileName()
        }
        return "$cleaned.${format.extension}"
    }

    fun isChannelInstalled(context: Context, channel: ShareChannel): Boolean {
        if (channel == ShareChannel.SYSTEM_CHOOSER) return true
        return findInstalledPackage(context, channel.packageNames) != null
    }

    private fun findInstalledPackage(context: Context, candidates: List<String>): String? {
        val pm = context.packageManager
        for (pkg in candidates) {
            val installed = try {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(pkg, PackageManager.GET_ACTIVITIES)
                true
            } catch (_: Exception) {
                try {
                    pm.getLaunchIntentForPackage(pkg) != null
                } catch (_: Exception) {
                    false
                }
            }
            if (installed) return pkg
        }
        return null
    }

    fun buildExportBytes(contacts: List<Contact>, format: ExportFormat): ByteArray {
        return when (format) {
            ExportFormat.XLSX -> buildXlsxBytes(contacts)
            ExportFormat.CSV -> buildCsvBytes(contacts)
            ExportFormat.VCF -> buildVcfBytes(contacts)
        }
    }

    fun writeExportToCache(
        context: Context,
        contacts: List<Contact>,
        rawFileName: String,
        format: ExportFormat
    ): File? {
        if (contacts.isEmpty()) return null
        return try {
            val finalName = sanitizeFileName(rawFileName, format)
            val cachePath = File(context.cacheDir, "exports").apply { mkdirs() }
            // Keep clean file with exact user-requested name so share targets show the chosen name
            val file = File(cachePath, finalName)
            val bytes = buildExportBytes(contacts, format)
            FileOutputStream(file).use { out ->
                out.write(bytes)
                out.flush()
            }
            file
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }

    fun formatTreeUriDisplayName(treeUri: Uri): String {
        return try {
            val docId = DocumentsContract.getTreeDocumentId(treeUri).orEmpty()
            when {
                docId.startsWith("primary:", ignoreCase = true) -> {
                    val path = docId.substringAfter(':').trim('/')
                    if (path.isBlank()) "التخزين الداخلي" else path
                }
                docId.contains(':') -> {
                    val volume = docId.substringBefore(':').trim()
                    val path = docId.substringAfter(':').trim('/')
                    if (path.isBlank()) volume else "$volume / $path"
                }
                docId.isNotBlank() -> docId
                else -> treeUri.lastPathSegment?.takeIf { it.isNotBlank() } ?: treeUri.toString()
            }
        } catch (_: Exception) {
            treeUri.lastPathSegment?.takeIf { it.isNotBlank() } ?: treeUri.toString()
        }
    }

    /**
     * Writes an export directly into a user-selected SAF folder tree URI (zero storage permissions required).
     * Returns the final created filename on success, or null if permission was revoked or writing failed.
     */
    fun writeExportToTreeUri(
        context: Context,
        treeUri: Uri,
        contacts: List<Contact>,
        rawFileName: String,
        format: ExportFormat
    ): String? {
        if (contacts.isEmpty()) return null
        return try {
            val finalName = sanitizeFileName(rawFileName, format)
            val treeDocId = DocumentsContract.getTreeDocumentId(treeUri)
            val parentDocUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, treeDocId)
            val createdUri = DocumentsContract.createDocument(
                context.contentResolver,
                parentDocUri,
                format.mimeType,
                finalName
            ) ?: return null
            val bytes = buildExportBytes(contacts, format)
            val wrote = context.contentResolver.openOutputStream(createdUri)?.use { out ->
                out.write(bytes)
                out.flush()
                true
            } ?: false
            if (wrote) finalName else null
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }

    fun writeExportToUri(
        context: Context,
        uri: Uri,
        contacts: List<Contact>,
        format: ExportFormat
    ): Boolean {
        if (contacts.isEmpty()) return false
        return try {
            val bytes = buildExportBytes(contacts, format)
            context.contentResolver.openOutputStream(uri)?.use { out ->
                out.write(bytes)
                out.flush()
            } ?: return false
            true
        } catch (e: Exception) {
            e.printStackTrace()
            false
        }
    }

    fun shareExport(
        context: Context,
        contacts: List<Contact>,
        rawFileName: String,
        format: ExportFormat,
        channel: ShareChannel
    ): ShareOutcome {
        if (contacts.isEmpty()) return ShareOutcome.EmptyContacts

        if (channel == ShareChannel.WHATSAPP_TEXT) {
            return shareFormattedTextSummary(context, contacts, rawFileName)
        }

        val targetPackage = if (channel == ShareChannel.SYSTEM_CHOOSER) {
            null
        } else {
            findInstalledPackage(context, channel.packageNames)
                ?: return ShareOutcome.TargetNotInstalled(channel.labelAr)
        }

        val file = writeExportToCache(context, contacts, rawFileName, format)
            ?: return ShareOutcome.Failed("تعذر إنشاء ملف التصدير")

        return try {
            val fileUri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                file
            )

            val summaryText = "تصدير جهات الاتصال المحفوظة (${contacts.size} جهة اتصال) - ${file.name}"
            val sendIntent = Intent(Intent.ACTION_SEND).apply {
                type = format.mimeType
                putExtra(Intent.EXTRA_SUBJECT, "تصدير جهات اتصال CRM - ${file.name}")
                putExtra(Intent.EXTRA_TEXT, summaryText)
                putExtra(Intent.EXTRA_STREAM, fileUri)
                clipData = ClipData.newRawUri(file.name, fileUri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                if (targetPackage != null) {
                    setPackage(targetPackage)
                }
                if (context !is Activity) {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            }

            if (targetPackage != null) {
                try {
                    context.startActivity(sendIntent)
                } catch (_: Exception) {
                    // Fallback to system chooser if the specific app rejects the MIME filter
                    val fallback = Intent(sendIntent).apply { setPackage(null) }
                    val chooser = Intent.createChooser(fallback, "مشاركة ${file.name} عبر:").apply {
                        if (context !is Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    context.startActivity(chooser)
                }
            } else {
                val chooser = Intent.createChooser(sendIntent, "مشاركة ${file.name} عبر:").apply {
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    if (context !is Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(chooser)
            }
            ShareOutcome.Launched(file.name)
        } catch (e: Exception) {
            e.printStackTrace()
            ShareOutcome.Failed(e.localizedMessage ?: "حدث خطأ أثناء المشاركة")
        }
    }

    fun shareSingleContact(
        context: Context,
        contact: Contact,
        channel: ShareChannel = ShareChannel.SYSTEM_CHOOSER
    ): ShareOutcome {
        return shareExport(
            context = context,
            contacts = listOf(contact),
            rawFileName = contact.name.ifBlank { contact.phone },
            format = ExportFormat.VCF,
            channel = channel
        )
    }

    private fun shareFormattedTextSummary(
        context: Context,
        contacts: List<Contact>,
        rawFileName: String
    ): ShareOutcome {
        val targetPackage = findInstalledPackage(context, ShareChannel.WHATSAPP_TEXT.packageNames)
        val maxItems = 40
        val shown = contacts.take(maxItems)
        val text = buildString {
            append("📋 *قائمة جهات الاتصال المحفوظة*\n")
            if (rawFileName.isNotBlank()) {
                append("📁 المرجع: ${rawFileName.trim()}\n")
            }
            append("👥 الإجمالي: ${contacts.size} جهة اتصال\n")
            append("━━━━━━━━━━━━━━\n")
            shown.forEachIndexed { idx, c ->
                append("${idx + 1}. ${c.name} — ${c.originalPhone} (${c.source})\n")
            }
            if (contacts.size > maxItems) {
                append("━━━━━━━━━━━━━━\n")
                append("... وعدد ${contacts.size - maxItems} جهة أخرى. يُنصح بمشاركة ملف Excel (.xlsx) للقائمة الكاملة.")
            }
        }

        return try {
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, text)
                if (targetPackage != null) {
                    setPackage(targetPackage)
                }
                if (context !is Activity) {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            }
            if (targetPackage != null) {
                context.startActivity(intent)
            } else {
                val chooser = Intent.createChooser(intent, "مشاركة القائمة عبر:").apply {
                    if (context !is Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(chooser)
            }
            ShareOutcome.Launched(rawFileName)
        } catch (e: Exception) {
            e.printStackTrace()
            ShareOutcome.Failed(e.localizedMessage ?: "تعذر إرسال الرسالة النصية")
        }
    }

    /**
     * Legacy CSV helper kept for compatibility with existing callers.
     */
    fun exportContactsToCsv(context: Context, contacts: List<Contact>): Boolean {
        return shareExport(
            context = context,
            contacts = contacts,
            rawFileName = defaultBaseFileName(),
            format = ExportFormat.CSV,
            channel = ShareChannel.SYSTEM_CHOOSER
        ) is ShareOutcome.Launched
    }

    private fun buildCsvBytes(contacts: List<Contact>): ByteArray {
        val dateFormatter = SimpleDateFormat("yyyy/MM/dd HH:mm", Locale.US)
        val csvHeader = "م,الاسم,رقم الهاتف,الرقم القياسي,المصدر,تاريخ الحفظ,آخر نشاط,عدد التواصل,حالة المزامنة\n"
        val csvContent = StringBuilder().apply {
            append("\uFEFF") // UTF-8 BOM for Arabic compatibility in Excel
            append(csvHeader)
            contacts.forEachIndexed { index, c ->
                val contactDate = dateFormatter.format(Date(c.timestamp))
                val activityDate = dateFormatter.format(Date(c.lastActivity))
                val syncStatus = if (c.isSyncedToPhone) "متزامن مع الهاتف" else "محلي"
                append(
                    listOf(
                        (index + 1).toString(),
                        escapeCsv(c.name),
                        escapeCsv(c.originalPhone),
                        escapeCsv(c.phone),
                        escapeCsv(c.source),
                        escapeCsv(contactDate),
                        escapeCsv(activityDate),
                        c.interactionCount.toString(),
                        escapeCsv(syncStatus)
                    ).joinToString(",")
                )
                append("\n")
            }
        }.toString()
        return csvContent.toByteArray(Charsets.UTF_8)
    }

    private fun buildVcfBytes(contacts: List<Contact>): ByteArray {
        val vcf = StringBuilder().apply {
            for (c in contacts) {
                val cleanName = c.name.replace("\n", " ").replace("\r", " ").trim().ifBlank { c.originalPhone }
                val cleanPhone = c.originalPhone.replace("\n", "").replace("\r", "").trim()
                val cleanSource = c.source.replace("\n", " ").replace("\r", " ").trim()
                append("BEGIN:VCARD\r\n")
                append("VERSION:3.0\r\n")
                append("FN;CHARSET=UTF-8:$cleanName\r\n")
                append("N;CHARSET=UTF-8:;$cleanName;;;\r\n")
                append("TEL;TYPE=CELL:$cleanPhone\r\n")
                append("NOTE;CHARSET=UTF-8:المصدر: $cleanSource | عدد التواصل: ${c.interactionCount}\r\n")
                append("END:VCARD\r\n")
            }
        }.toString()
        return vcf.toByteArray(Charsets.UTF_8)
    }

    /**
     * Builds a real, valid Office Open XML (.xlsx) workbook with RTL sheet view,
     * styled header row, auto-sized columns, frozen top row, and string-typed cells
     * so Arabic text and phone numbers (+967...) remain crisp without scientific notation.
     */
    private fun buildXlsxBytes(contacts: List<Contact>): ByteArray {
        val dateFormatter = SimpleDateFormat("yyyy/MM/dd HH:mm", Locale.US)

        val contentTypesXml = """
            <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
                <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
                <Default Extension="xml" ContentType="application/xml"/>
                <Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/>
                <Override PartName="/xl/worksheets/sheet1.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>
                <Override PartName="/xl/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml"/>
            </Types>
        """.trimIndent()

        val rootRelsXml = """
            <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
                <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/>
            </Relationships>
        """.trimIndent()

        val workbookRelsXml = """
            <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
                <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet1.xml"/>
                <Relationship Id="rId2" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/>
            </Relationships>
        """.trimIndent()

        val workbookXml = """
            <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"
                      xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
                <sheets>
                    <sheet name="جهات الاتصال" sheetId="1" r:id="rId1"/>
                </sheets>
            </workbook>
        """.trimIndent()

        val stylesXml = """
            <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <styleSheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
                <fonts count="2">
                    <font>
                        <sz val="11"/>
                        <color rgb="FF0F172A"/>
                        <name val="Calibri"/>
                    </font>
                    <font>
                        <b/>
                        <sz val="11"/>
                        <color rgb="FFFFFFFF"/>
                        <name val="Calibri"/>
                    </font>
                </fonts>
                <fills count="4">
                    <fill><patternFill patternType="none"/></fill>
                    <fill><patternFill patternType="gray125"/></fill>
                    <fill>
                        <patternFill patternType="solid">
                            <fgColor rgb="FF0F766E"/>
                        </patternFill>
                    </fill>
                    <fill>
                        <patternFill patternType="solid">
                            <fgColor rgb="FFF1F5F9"/>
                        </patternFill>
                    </fill>
                </fills>
                <borders count="2">
                    <border>
                        <left/><right/><top/><bottom/><diagonal/>
                    </border>
                    <border>
                        <left style="thin"><color rgb="FFCBD5E1"/></left>
                        <right style="thin"><color rgb="FFCBD5E1"/></right>
                        <top style="thin"><color rgb="FFCBD5E1"/></top>
                        <bottom style="thin"><color rgb="FFCBD5E1"/></bottom>
                        <diagonal/>
                    </border>
                </borders>
                <cellStyleXfs count="1">
                    <xf numFmtId="0" fontId="0" fillId="0" borderId="0"/>
                </cellStyleXfs>
                <cellXfs count="4">
                    <xf numFmtId="0" fontId="0" fillId="0" borderId="0" xfId="0"/>
                    <xf numFmtId="0" fontId="1" fillId="2" borderId="1" xfId="0" applyFont="1" applyFill="1" applyBorder="1" applyAlignment="1">
                        <alignment horizontal="center" vertical="center" readingOrder="2"/>
                    </xf>
                    <xf numFmtId="0" fontId="0" fillId="0" borderId="1" xfId="0" applyBorder="1" applyAlignment="1">
                        <alignment horizontal="right" vertical="center" readingOrder="2"/>
                    </xf>
                    <xf numFmtId="0" fontId="0" fillId="3" borderId="1" xfId="0" applyFill="1" applyBorder="1" applyAlignment="1">
                        <alignment horizontal="right" vertical="center" readingOrder="2"/>
                    </xf>
                </cellXfs>
            </styleSheet>
        """.trimIndent()

        val headers = listOf(
            "م",
            "الاسم",
            "رقم الهاتف",
            "الرقم القياسي",
            "المصدر",
            "تاريخ الحفظ",
            "آخر نشاط",
            "عدد التواصل",
            "حالة المزامنة"
        )

        val colWidths = listOf(7, 26, 20, 18, 18, 20, 20, 14, 18)

        val sheetBuilder = StringBuilder()
        sheetBuilder.append("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n")
        sheetBuilder.append("<worksheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\">\n")
        sheetBuilder.append("  <sheetViews>\n")
        sheetBuilder.append("    <sheetView workbookViewId=\"0\" rightToLeft=\"1\">\n")
        sheetBuilder.append("      <pane ySplit=\"1\" topLeftCell=\"A2\" activePane=\"bottomLeft\" state=\"frozen\"/>\n")
        sheetBuilder.append("    </sheetView>\n")
        sheetBuilder.append("  </sheetViews>\n")
        sheetBuilder.append("  <sheetFormatPr defaultRowHeight=\"22\"/>\n")
        sheetBuilder.append("  <cols>\n")
        colWidths.forEachIndexed { idx, w ->
            val colIndex = idx + 1
            sheetBuilder.append("    <col min=\"$colIndex\" max=\"$colIndex\" width=\"$w\" customWidth=\"1\"/>\n")
        }
        sheetBuilder.append("  </cols>\n")
        sheetBuilder.append("  <sheetData>\n")

        // Header row (Row 1, style s="1")
        sheetBuilder.append("    <row r=\"1\" ht=\"26\" customHeight=\"1\">\n")
        headers.forEachIndexed { colIdx, title ->
            val ref = "${columnLetter(colIdx)}1"
            sheetBuilder.append("      <c r=\"$ref\" s=\"1\" t=\"inlineStr\"><is><t>${escapeXml(title)}</t></is></c>\n")
        }
        sheetBuilder.append("    </row>\n")

        // Data rows
        contacts.forEachIndexed { index, c ->
            val rowNum = index + 2
            val styleId = if (index % 2 == 1) 3 else 2
            val contactDate = dateFormatter.format(Date(c.timestamp))
            val activityDate = dateFormatter.format(Date(c.lastActivity))
            val syncStatus = if (c.isSyncedToPhone) "متزامن مع الهاتف" else "محلي"

            val values = listOf(
                (index + 1).toString(),
                c.name,
                c.originalPhone,
                c.phone,
                c.source,
                contactDate,
                activityDate,
                c.interactionCount.toString(),
                syncStatus
            )

            sheetBuilder.append("    <row r=\"$rowNum\" ht=\"21\" customHeight=\"1\">\n")
            values.forEachIndexed { colIdx, cellValue ->
                val ref = "${columnLetter(colIdx)}$rowNum"
                val escaped = escapeXml(cellValue)
                if (colIdx == 0 || colIdx == 7) {
                    // Numeric columns (Row # and Interaction count)
                    val numeric = cellValue.toIntOrNull()
                    if (numeric != null) {
                        sheetBuilder.append("      <c r=\"$ref\" s=\"$styleId\"><v>$numeric</v></c>\n")
                    } else {
                        sheetBuilder.append("      <c r=\"$ref\" s=\"$styleId\" t=\"inlineStr\"><is><t xml:space=\"preserve\">$escaped</t></is></c>\n")
                    }
                } else {
                    sheetBuilder.append("      <c r=\"$ref\" s=\"$styleId\" t=\"inlineStr\"><is><t xml:space=\"preserve\">$escaped</t></is></c>\n")
                }
            }
            sheetBuilder.append("    </row>\n")
        }

        sheetBuilder.append("  </sheetData>\n")
        sheetBuilder.append("</worksheet>")

        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { zip ->
            writeZipEntry(zip, "[Content_Types].xml", contentTypesXml)
            writeZipEntry(zip, "_rels/.rels", rootRelsXml)
            writeZipEntry(zip, "xl/workbook.xml", workbookXml)
            writeZipEntry(zip, "xl/_rels/workbook.xml.rels", workbookRelsXml)
            writeZipEntry(zip, "xl/styles.xml", stylesXml)
            writeZipEntry(zip, "xl/worksheets/sheet1.xml", sheetBuilder.toString())
        }
        return baos.toByteArray()
    }

    private fun writeZipEntry(zip: ZipOutputStream, entryName: String, content: String) {
        zip.putNextEntry(ZipEntry(entryName))
        zip.write(content.toByteArray(Charsets.UTF_8))
        zip.closeEntry()
    }

    private fun columnLetter(zeroBasedIndex: Int): String {
        var index = zeroBasedIndex
        val sb = StringBuilder()
        while (index >= 0) {
            sb.insert(0, ('A' + (index % 26)))
            index = (index / 26) - 1
        }
        return sb.toString()
    }

    private fun escapeXml(value: String): String {
        val sb = StringBuilder(value.length)
        for (ch in value) {
            val code = ch.code
            // Strip illegal XML 1.0 control characters except tab, newline, carriage return
            if (code < 0x20 && code != 0x09 && code != 0x0A && code != 0x0D) continue
            when (ch) {
                '&' -> sb.append("&amp;")
                '<' -> sb.append("&lt;")
                '>' -> sb.append("&gt;")
                '"' -> sb.append("&quot;")
                '\'' -> sb.append("&apos;")
                else -> sb.append(ch)
            }
        }
        return sb.toString()
    }

    private fun escapeCsv(value: String): String {
        var clean = value.replace("\n", " ").replace("\r", " ").trim()
        if (clean.contains(",") || clean.contains("\"")) {
            clean = clean.replace("\"", "\"\"")
            clean = "\"$clean\""
        }
        return clean
    }
}
