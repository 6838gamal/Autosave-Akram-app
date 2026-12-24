package gamalsolutions.gamalprojects.autosavecontactscrm

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import gamalsolutions.gamalprojects.autosavecontactscrm.database.AppDatabase
import gamalsolutions.gamalprojects.autosavecontactscrm.database.Contact
import gamalsolutions.gamalprojects.autosavecontactscrm.database.LogEntry
import gamalsolutions.gamalprojects.autosavecontactscrm.database.PhoneEvent
import gamalsolutions.gamalprojects.autosavecontactscrm.database.SettingEntity
import gamalsolutions.gamalprojects.autosavecontactscrm.managers.AppPreferences
import gamalsolutions.gamalprojects.autosavecontactscrm.managers.NativeContactsGateway
import gamalsolutions.gamalprojects.autosavecontactscrm.managers.NativePhoneContact
import gamalsolutions.gamalprojects.autosavecontactscrm.managers.PhoneNumberUtils
import gamalsolutions.gamalprojects.autosavecontactscrm.presentation.ContactDateFilter
import gamalsolutions.gamalprojects.autosavecontactscrm.presentation.matchesDateFilter
import gamalsolutions.gamalprojects.autosavecontactscrm.repositories.ContactsRepository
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
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

private class FakePurgeContactsGateway : NativeContactsGateway {
    var permissionsGranted = true
    val nativeContacts = mutableListOf<NativePhoneContact>()
    val savedToNative = mutableListOf<Pair<String, String>>()
    val deletedRawIds = mutableListOf<Long>()

    override fun hasContactsPermissions(context: Context): Boolean = permissionsGranted

    override fun findNativeContactsByNumber(context: Context, phoneNumber: String): List<NativePhoneContact> {
        return nativeContacts.filter { PhoneNumberUtils.areNumbersEqual(it.phoneNumber, phoneNumber) }
    }

    override fun getAllNativePhoneContacts(context: Context): List<NativePhoneContact> = nativeContacts.toList()

    override fun saveToNativeContacts(context: Context, name: String, phoneNumber: String): Boolean {
        savedToNative.add(name to phoneNumber)
        nativeContacts.add(
            NativePhoneContact(
                rawContactId = (nativeContacts.size + 1).toLong(),
                contactId = (nativeContacts.size + 1).toLong(),
                displayName = name,
                phoneNumber = phoneNumber
            )
        )
        return true
    }

    override fun saveToGoogleContacts(context: Context, name: String, phoneNumber: String, gmailAccount: String): Boolean {
        return saveToNativeContacts(context, name, phoneNumber)
    }

    override fun renameNativeContact(context: Context, rawContactId: Long, newName: String): Boolean = true

    override fun deleteNativeContactsForPurge(
        context: Context,
        crmContacts: List<Contact>,
        prefix: String,
        groupTitle: String
    ): Pair<Int, Int> {
        if (!permissionsGranted) return 0 to crmContacts.size
        var deleted = 0
        val iterator = nativeContacts.iterator()
        while (iterator.hasNext()) {
            val native = iterator.next()
            val matchesCrm = crmContacts.any { crm ->
                (PhoneNumberUtils.areNumbersEqual(crm.originalPhone, native.phoneNumber) ||
                    PhoneNumberUtils.areNumbersEqual(crm.phone, native.phoneNumber)) &&
                    (native.displayName == crm.name || AppPreferences.matchesAppNamingFormat(native.displayName, prefix))
            }
            if (matchesCrm) {
                deletedRawIds.add(native.rawContactId)
                iterator.remove()
                deleted++
            }
        }
        return deleted to 0
    }

    override fun deleteSpecificNativeContacts(
        context: Context,
        targets: List<Contact>,
        prefix: String,
        groupTitle: String
    ): Pair<Int, Int> {
        return deleteNativeContactsForPurge(context, targets, prefix, groupTitle)
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class DataSafetyAndCrmEnhancementsTest {

    private lateinit var context: Context
    private lateinit var db: AppDatabase
    private lateinit var gateway: FakePurgeContactsGateway
    private lateinit var repo: ContactsRepository

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("crm_app_preferences", Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences("subscription_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        gateway = FakePurgeContactsGateway()
        repo = ContactsRepository(db, gateway)
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun phoneNormalization_preventsCrossCountryCollisionAndMatchesLocalVariants() {
        // Same Yemen number across all common formats
        assertTrue(PhoneNumberUtils.areNumbersEqual("+967 777 123 456", "00967777123456"))
        assertTrue(PhoneNumberUtils.areNumbersEqual("+967777123456", "0777123456"))
        assertTrue(PhoneNumberUtils.areNumbersEqual("967777123456", "777123456"))
        assertTrue(PhoneNumberUtils.areNumbersEqual("777123456", "٧٧٧١٢٣٤٥٦"))

        // Strict E.164 formatting
        assertEquals("+967777123456", PhoneNumberUtils.toE164("0777 123 456"))
        assertEquals("+966501234567", PhoneNumberUtils.toE164("00966 50 123 4567"))

        // Different countries sharing identical last 9 digits must NOT be equal
        assertFalse(PhoneNumberUtils.areNumbersEqual("+966501234567", "+971501234567"))
        assertFalse(PhoneNumberUtils.areNumbersEqual("+966501234567", "+20501234567"))
    }

    @Test
    fun repository_savesSameLastNineDigitsFromDifferentCountriesWithoutCollision() = runTest {
        val savedSaudi = repo.processNewConnection(context, "+966501234567", "واتساب", "مرحبا")
        val savedUae = repo.processNewConnection(context, "+971501234567", "واتساب", "هلا")
        val duplicateSaudi = repo.processNewConnection(context, "00966501234567", "واتساب", "تكرار")

        assertTrue(savedSaudi)
        assertTrue(savedUae)
        assertFalse(duplicateSaudi)
        assertEquals(2, db.contactDao().getAllContactsSync().size)
    }

    @Test
    fun pushName_extractsFromNotificationFormatsAndAppliesWhenEnabled() = runTest {
        val embedded = NotificationListenerServiceImpl.extractPhoneAndPushName(
            title = "+967 777 111 222 (~ أحمد علي)"
        )
        assertNotNull(embedded)
        assertEquals("967777111222", embedded?.phoneNumber)
        assertEquals("أحمد علي", embedded?.pushName)

        val reversed = NotificationListenerServiceImpl.extractPhoneAndPushName(
            title = "~ Mohamed (+966 50 987 6543)"
        )
        assertNotNull(reversed)
        assertEquals("966509876543", reversed?.phoneNumber)
        assertEquals("Mohamed", reversed?.pushName)

        val purePhoneWithHint = NotificationListenerServiceImpl.extractPhoneAndPushName(
            title = "+967 777 333 444",
            text = "السلام عليكم",
            senderHint = "~ متجر النور"
        )
        assertEquals("متجر النور", purePhoneWithHint?.pushName)

        val tildeInText = NotificationListenerServiceImpl.extractPhoneAndPushName(
            title = "+967 777 555 666",
            text = "~ خالد: كم السعر؟"
        )
        assertEquals("خالد", tildeInText?.pushName)

        val genericIgnored = NotificationListenerServiceImpl.extractPhoneAndPushName(
            title = "+967 777 888 999",
            text = "مرحبا",
            senderHint = "WhatsApp"
        )
        assertNull(genericIgnored?.pushName)

        // Saved contact name with no phone number is still ignored
        assertNull(NotificationListenerServiceImpl.extractPhoneAndPushName(title = "أخي العزيز"))

        // Repository formatting respects Include Push Name preference
        AppPreferences.setContactNamePrefix(context, "عميل")
        AppPreferences.setIncludePushNameEnabled(context, true)
        assertTrue(repo.processNewConnection(context, "+967777111222", "واتساب", "رسالة", pushName = "~ أحمد"))
        val first = db.contactDao().getAllContactsSync().first()
        assertEquals("عميل 1 - أحمد", first.name)
        assertTrue(AppPreferences.matchesAppNamingFormat(first.name, "عميل"))

        AppPreferences.setIncludePushNameEnabled(context, false)
        assertTrue(repo.processNewConnection(context, "+967777222333", "واتساب", "رسالة", pushName = "~ سالم"))
        val second = db.contactDao().getAllContactsSync().first { it.originalPhone == "+967777222333" }
        assertEquals("عميل 2", second.name)
    }

    @Test
    fun blocklist_blocksExactAndPrefixNumbersAndLogsIgnored() = runTest {
        assertTrue(AppPreferences.addBlocklistEntry(context, "+967770001234"))
        assertTrue(AppPreferences.addBlocklistEntry(context, "96770"))
        assertFalse(AppPreferences.addBlocklistEntry(context, "0770001234")) // duplicate normalized

        assertFalse(repo.processNewConnection(context, "00967770001234", "واتساب", "سبام"))
        assertFalse(repo.processNewConnection(context, "+967701234567", "رسالة SMS", "إعلان"))
        assertTrue(repo.processNewConnection(context, "+967777999888", "واتساب", "عميل حقيقي"))

        assertEquals(1, db.contactDao().getAllContactsSync().size)
        val blockedLogs = db.logEntryDao().getAllLogsSync().filter { it.status == "تم التجاهل (قائمة الحظر)" }
        assertEquals(2, blockedLogs.size)
    }

    @Test
    fun dateFilter_filtersContactsByActivityRange() {
        val now = System.currentTimeMillis()
        val dayMs = 24L * 60L * 60L * 1000L
        val today = Contact(name = "A", phone = "771000001", originalPhone = "+967771000001", source = "واتساب", timestamp = now - 60_000L, lastActivity = now)
        val fiveDaysAgo = Contact(name = "B", phone = "771000002", originalPhone = "+967771000002", source = "واتساب", timestamp = now - 5L * dayMs, lastActivity = now - 5L * dayMs)
        val twentyDaysAgo = Contact(name = "C", phone = "771000003", originalPhone = "+967771000003", source = "واتساب", timestamp = now - 20L * dayMs, lastActivity = now - 20L * dayMs)
        val sixtyDaysAgo = Contact(name = "D", phone = "771000004", originalPhone = "+967771000004", source = "واتساب", timestamp = now - 60L * dayMs, lastActivity = now - 60L * dayMs)

        assertTrue(matchesDateFilter(today, ContactDateFilter.TODAY, now))
        assertFalse(matchesDateFilter(fiveDaysAgo, ContactDateFilter.TODAY, now))

        assertTrue(matchesDateFilter(today, ContactDateFilter.LAST_7_DAYS, now))
        assertTrue(matchesDateFilter(fiveDaysAgo, ContactDateFilter.LAST_7_DAYS, now))
        assertFalse(matchesDateFilter(twentyDaysAgo, ContactDateFilter.LAST_7_DAYS, now))

        assertTrue(matchesDateFilter(twentyDaysAgo, ContactDateFilter.LAST_30_DAYS, now))
        assertFalse(matchesDateFilter(sixtyDaysAgo, ContactDateFilter.LAST_30_DAYS, now))
        assertTrue(matchesDateFilter(sixtyDaysAgo, ContactDateFilter.ALL, now))
    }

    @Test
    fun purgeAllSavedContacts_clearsAppAndOnlyAppPhonebookEntries() = runTest {
        // Seed an unrelated personal contact in phonebook
        gateway.nativeContacts.add(
            NativePhoneContact(rawContactId = 100L, contactId = 100L, displayName = "أمي", phoneNumber = "+967777000001")
        )
        assertTrue(repo.processNewConnection(context, "+967777111111", "واتساب", "رسالة"))
        assertTrue(repo.processNewConnection(context, "+967777222222", "مكالمة واردة", "اتصال"))
        assertEquals(2, db.contactDao().getAllContactsSync().size)
        assertEquals(3, gateway.nativeContacts.size)

        val result = repo.purgeAllSavedContacts(
            context = context,
            deleteFromPhonebook = true,
            clearLogsAndEvents = false,
            resetCounter = true
        )

        assertEquals(2, result.deletedFromApp)
        assertEquals(2, result.deletedFromPhonebook)
        assertEquals(0, db.contactDao().getAllContactsSync().size)
        assertEquals(1, gateway.nativeContacts.size)
        assertEquals("أمي", gateway.nativeContacts.single().displayName)
        assertEquals("1", db.settingDao().getSetting("next_customer_id")?.value)
        assertTrue(db.logEntryDao().getAllLogsSync().any { it.status == "تفريغ الجهات المحفوظة" })

        // Verify clearing logs & events also works
        db.phoneEventDao().insertEvent(PhoneEvent(phone = "777111111", type = "واتساب", content = "test"))
        db.logEntryDao().insertLog(LogEntry(phone = "777111111", source = "واتساب", status = "تم", details = "d"))
        db.settingDao().insertSetting(SettingEntity("next_customer_id", "9"))
        val secondPurge = repo.purgeAllSavedContacts(
            context = context,
            deleteFromPhonebook = false,
            clearLogsAndEvents = true,
            resetCounter = true
        )
        assertTrue(secondPurge.clearedLogs)
        assertEquals(0, db.logEntryDao().getAllLogsSync().size)
        assertEquals(0, db.phoneEventDao().getAllEventsSync().size)
        assertEquals("1", db.settingDao().getSetting("next_customer_id")?.value)
    }

    @Test
    fun deleteSelectedContacts_removesOnlySelectedFromAppAndPhonebook() = runTest {
        gateway.nativeContacts.add(
            NativePhoneContact(rawContactId = 200L, contactId = 200L, displayName = "أخي", phoneNumber = "+967777000002")
        )
        assertTrue(repo.processNewConnection(context, "+967777100001", "واتساب", "1"))
        assertTrue(repo.processNewConnection(context, "+967777100002", "واتساب", "2"))
        assertTrue(repo.processNewConnection(context, "+967777100003", "مكالمة واردة", "3"))

        val all = db.contactDao().getAllContactsSync()
        assertEquals(3, all.size)
        val selected = all.filter { it.originalPhone in setOf("+967777100001", "+967777100003") }
        assertEquals(2, selected.size)

        val result = repo.deleteSelectedContacts(
            context = context,
            targets = selected,
            deleteFromPhonebook = true
        )

        assertEquals(2, result.deletedFromApp)
        assertEquals(2, result.deletedFromPhonebook)
        val remainingApp = db.contactDao().getAllContactsSync()
        assertEquals(1, remainingApp.size)
        assertEquals("+967777100002", remainingApp.single().originalPhone)

        // Personal contact AND unselected app contact must still exist in phonebook
        val remainingPhonePhones = gateway.nativeContacts.map { it.phoneNumber }.toSet()
        assertEquals(setOf("+967777000002", "+967777100002"), remainingPhonePhones)
        assertTrue(db.logEntryDao().getAllLogsSync().any { it.status == "حذف الجهات المحددة" })
    }
}
