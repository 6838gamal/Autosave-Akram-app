package gamalsolutions.gamalprojects.autosavecontactscrm

import gamalsolutions.gamalprojects.autosavecontactscrm.database.Contact
import gamalsolutions.gamalprojects.autosavecontactscrm.export.ExportFormat
import gamalsolutions.gamalprojects.autosavecontactscrm.export.ExportManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.util.zip.ZipInputStream

class ExportManagerTest {

    @Test
    fun `sanitizeFileName enforces clean characters and avoids duplicate extensions`() {
        assertEquals(
            "عملاء_الواتساب.xlsx",
            ExportManager.sanitizeFileName("عملاء_الواتساب", ExportFormat.XLSX)
        )
        assertEquals(
            "عملاء_يناير.xlsx",
            ExportManager.sanitizeFileName("عملاء_يناير.xlsx", ExportFormat.XLSX)
        )
        assertEquals(
            "تقرير_2026.csv",
            ExportManager.sanitizeFileName("تقرير/2026:*.xlsx", ExportFormat.CSV)
        )
        val defaultName = ExportManager.sanitizeFileName("   ", ExportFormat.VCF)
        assertTrue(defaultName.endsWith(".vcf"))
        assertTrue(defaultName.length > 4)
    }

    @Test
    fun `buildExportBytes generates valid RTL OOXML xlsx workbook with XML escaping`() {
        val sampleContacts = listOf(
            Contact(
                id = 1,
                name = "عميل 1 & <شركة الأمل>",
                phone = "967772920748",
                originalPhone = "+967 772 920 748",
                source = "واتساب",
                interactionCount = 4,
                isSyncedToPhone = true
            ),
            Contact(
                id = 2,
                name = "عميل 2 \"المبيعات\"",
                phone = "967770001122",
                originalPhone = "+967770001122",
                source = "واتساب الأعمال",
                interactionCount = 2,
                isSyncedToPhone = false
            )
        )

        val xlsxBytes = ExportManager.buildExportBytes(sampleContacts, ExportFormat.XLSX)
        assertTrue(xlsxBytes.isNotEmpty())

        val entries = mutableMapOf<String, String>()
        ZipInputStream(ByteArrayInputStream(xlsxBytes)).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                entries[entry.name] = zis.readBytes().toString(Charsets.UTF_8)
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }

        assertTrue(entries.containsKey("[Content_Types].xml"))
        assertTrue(entries.containsKey("_rels/.rels"))
        assertTrue(entries.containsKey("xl/workbook.xml"))
        assertTrue(entries.containsKey("xl/_rels/workbook.xml.rels"))
        assertTrue(entries.containsKey("xl/styles.xml"))
        assertTrue(entries.containsKey("xl/worksheets/sheet1.xml"))

        val sheetXml = entries.getValue("xl/worksheets/sheet1.xml")
        assertTrue(sheetXml.contains("rightToLeft=\"1\""))
        assertTrue(sheetXml.contains("عميل 1 &amp; &lt;شركة الأمل&gt;"))
        assertTrue(sheetXml.contains("+967 772 920 748"))
        assertTrue(sheetXml.contains("واتساب الأعمال"))
        assertFalse(sheetXml.contains("<شركة الأمل>"))
    }

    @Test
    fun `buildExportBytes generates BOM CSV and valid vCard 3_0`() {
        val sampleContacts = listOf(
            Contact(
                id = 1,
                name = "عميل \"مميز\", 1",
                phone = "967772920748",
                originalPhone = "+967772920748",
                source = "مكالمة واردة",
                interactionCount = 3,
                isSyncedToPhone = true
            )
        )

        val csv = ExportManager.buildExportBytes(sampleContacts, ExportFormat.CSV).toString(Charsets.UTF_8)
        assertTrue(csv.startsWith("\uFEFF"))
        assertTrue(csv.contains("\"عميل \"\"مميز\"\", 1\""))
        assertTrue(csv.contains("+967772920748"))

        val vcf = ExportManager.buildExportBytes(sampleContacts, ExportFormat.VCF).toString(Charsets.UTF_8)
        assertTrue(vcf.contains("BEGIN:VCARD"))
        assertTrue(vcf.contains("VERSION:3.0"))
        assertTrue(vcf.contains("TEL;TYPE=CELL:+967772920748"))
        assertTrue(vcf.contains("END:VCARD"))
    }
}
