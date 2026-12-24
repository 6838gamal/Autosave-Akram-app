package gamalsolutions.gamalprojects.autosavecontactscrm

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import gamalsolutions.gamalprojects.autosavecontactscrm.database.AppDatabase
import gamalsolutions.gamalprojects.autosavecontactscrm.database.Contact
import gamalsolutions.gamalprojects.autosavecontactscrm.managers.WhatsAppMonitoringConfig
import gamalsolutions.gamalprojects.autosavecontactscrm.presentation.matchesContactFilter
import gamalsolutions.gamalprojects.autosavecontactscrm.repositories.ContactsRepository
import gamalsolutions.gamalprojects.autosavecontactscrm.services.ContactAccessibilityService
import gamalsolutions.gamalprojects.autosavecontactscrm.services.NotificationListenerServiceImpl
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class WhatsAppSeparationTest {

    private lateinit var context: Context
    private lateinit var db: AppDatabase

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("whatsapp_monitoring_prefs", Context.MODE_PRIVATE).edit().clear().apply()
        context.getSharedPreferences("free_quota_prefs", Context.MODE_PRIVATE).edit().clear().apply()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun `notification monitoring toggles operate independently for whatsapp and whatsapp business`() = runTest {
        val repo = ContactsRepository(db)
        val listener = Robolectric.buildService(NotificationListenerServiceImpl::class.java).get()
        listener.repo = repo

        // Disable regular WhatsApp notification monitoring; keep WhatsApp Business enabled
        WhatsAppMonitoringConfig.setWhatsAppNotificationMonitoringEnabled(context, false)
        WhatsAppMonitoringConfig.setWhatsAppBusinessNotificationMonitoringEnabled(context, true)

        val savedFromWa = listener.processNotificationContentSync(
            packageName = WhatsAppMonitoringConfig.PKG_WHATSAPP,
            title = "+967 777 111 222",
            text = "مرحبا من واتساب"
        )
        assertFalse(savedFromWa)

        val savedFromW4b = listener.processNotificationContentSync(
            packageName = WhatsAppMonitoringConfig.PKG_WHATSAPP_BUSINESS,
            title = "+967 777 333 444",
            text = "مرحبا من واتساب الأعمال"
        )
        assertTrue(savedFromW4b)

        val contacts = db.contactDao().getAllContactsSync()
        assertEquals(1, contacts.size)
        assertEquals(WhatsAppMonitoringConfig.SOURCE_WHATSAPP_BUSINESS, contacts[0].source)

        // Now reverse: enable regular WhatsApp and disable WhatsApp Business
        WhatsAppMonitoringConfig.setWhatsAppNotificationMonitoringEnabled(context, true)
        WhatsAppMonitoringConfig.setWhatsAppBusinessNotificationMonitoringEnabled(context, false)

        val blockedW4b = listener.processNotificationContentSync(
            packageName = WhatsAppMonitoringConfig.PKG_WHATSAPP_BUSINESS,
            title = "+967 777 555 666",
            text = "رسالة أعمال جديدة"
        )
        assertFalse(blockedW4b)

        val allowedWa = listener.processNotificationContentSync(
            packageName = WhatsAppMonitoringConfig.PKG_WHATSAPP,
            title = "+967 777 111 222",
            text = "مرحبا مجدداً"
        )
        assertTrue(allowedWa)

        val allContacts = db.contactDao().getAllContactsSync()
        assertEquals(2, allContacts.size)
        assertNotNull(allContacts.find { it.source == WhatsAppMonitoringConfig.SOURCE_WHATSAPP })
        assertNotNull(allContacts.find { it.source == WhatsAppMonitoringConfig.SOURCE_WHATSAPP_BUSINESS })
    }

    @Test
    fun `accessibility capture respects independent app toggles while preserving dialer`() = runTest {
        val repo = ContactsRepository(db)
        val accessService = Robolectric.buildService(ContactAccessibilityService::class.java).get()
        accessService.repo = repo

        WhatsAppMonitoringConfig.setWhatsAppAccessibilityMonitoringEnabled(context, true)
        WhatsAppMonitoringConfig.setWhatsAppBusinessAccessibilityMonitoringEnabled(context, false)

        val w4bSkipped = accessService.processAccessibilityTextsSync(
            packageName = WhatsAppMonitoringConfig.PKG_WHATSAPP_BUSINESS,
            texts = listOf("+967777888111")
        )
        assertEquals(0, w4bSkipped)

        val waCaptured = accessService.processAccessibilityTextsSync(
            packageName = WhatsAppMonitoringConfig.PKG_WHATSAPP,
            texts = listOf("+967777888222")
        )
        assertEquals(1, waCaptured)

        // Dialer monitoring remains unaffected when both WhatsApp accessibility flags are toggled off
        WhatsAppMonitoringConfig.setWhatsAppAccessibilityMonitoringEnabled(context, false)
        assertEquals(
            "مكالمة / الهاتف",
            WhatsAppMonitoringConfig.resolveAccessibilitySourceIfEnabled(context, "com.android.dialer")
        )
        assertNull(
            WhatsAppMonitoringConfig.resolveAccessibilitySourceIfEnabled(
                context,
                WhatsAppMonitoringConfig.PKG_WHATSAPP
            )
        )
        assertNull(
            WhatsAppMonitoringConfig.resolveAccessibilitySourceIfEnabled(
                context,
                WhatsAppMonitoringConfig.PKG_WHATSAPP_BUSINESS
            )
        )
    }

    @Test
    fun `contacts source filter separates whatsapp and whatsapp business contacts cleanly`() {
        val waContact = Contact(
            name = "عميل 1",
            phone = "967777100100",
            originalPhone = "+967777100100",
            source = WhatsAppMonitoringConfig.SOURCE_WHATSAPP,
            isSyncedToPhone = true
        )
        val w4bContact = Contact(
            name = "عميل 2",
            phone = "967777200200",
            originalPhone = "+967777200200",
            source = WhatsAppMonitoringConfig.SOURCE_WHATSAPP_BUSINESS,
            isSyncedToPhone = true
        )
        val smsContact = Contact(
            name = "عميل 3",
            phone = "967777300300",
            originalPhone = "+967777300300",
            source = "رسالة SMS",
            isSyncedToPhone = true
        )

        val list = listOf(waContact, w4bContact, smsContact)
        assertEquals(3, list.filter { matchesContactFilter(it, "الكل") }.size)
        assertEquals(listOf(waContact), list.filter { matchesContactFilter(it, "واتساب") })
        assertEquals(listOf(w4bContact), list.filter { matchesContactFilter(it, "واتساب الأعمال") })
        assertEquals(listOf(smsContact), list.filter { matchesContactFilter(it, "رسالة SMS") })
    }

    @Test
    fun `accessibility capture saves Saudi and international numbers including BiDi marks and Arabic digits`() = runTest {
        val repo = ContactsRepository(db)
        val accessService = Robolectric.buildService(ContactAccessibilityService::class.java).get()
        accessService.repo = repo

        WhatsAppMonitoringConfig.setWhatsAppAccessibilityMonitoringEnabled(context, true)

        assertEquals("+966501234567", accessService.extractRawNumberIfValid("+966 50 123 4567"))
        assertEquals("+966552345678", accessService.extractRawNumberIfValid("\u200E+966 55 234 5678\u200E"))
        assertEquals("+966541234567", accessService.extractRawNumberIfValid("966541234567"))
        assertEquals("+966561234567", accessService.extractRawNumberIfValid("00966 56 123 4567"))
        assertEquals("0571234567", accessService.extractRawNumberIfValid("057 123 4567"))
        assertEquals("581234567", accessService.extractRawNumberIfValid("581234567"))
        assertEquals("+966591234567", accessService.extractRawNumberIfValid("+٩٦٦ ٥٩ ١٢٣ ٤٥٦٧"))
        assertEquals("+971501234567", accessService.extractRawNumberIfValid("+971 50 123 4567"))
        assertEquals("+201012345678", accessService.extractRawNumberIfValid("+20 10 1234 5678"))
        assertEquals("+967777123456", accessService.extractRawNumberIfValid("+967 777 123 456"))
        assertNull(accessService.extractRawNumberIfValid("أحمد محمد"))
        assertNull(accessService.extractRawNumberIfValid("12:30"))
        assertNull(accessService.extractRawNumberIfValid("2026"))

        val savedCount = accessService.processAccessibilityTextsSync(
            packageName = WhatsAppMonitoringConfig.PKG_WHATSAPP,
            texts = listOf(
                "\u200E+966 50 111 2222\u200E",
                "0553334444",
                "00966565556666",
                "+٩٦٦ ٥٩ ٧٧٧ ٨٨٨٨",
                "مرحبا بكم"
            )
        )
        assertEquals(4, savedCount)
        val savedContacts = db.contactDao().getAllContactsSync()
        assertEquals(4, savedContacts.size)
        assertNotNull(savedContacts.find { it.originalPhone == "+966501112222" })
        assertNotNull(savedContacts.find { it.originalPhone == "0553334444" })
        assertNotNull(savedContacts.find { it.originalPhone == "+966565556666" })
        assertNotNull(savedContacts.find { it.originalPhone == "+966597778888" })
    }
}
