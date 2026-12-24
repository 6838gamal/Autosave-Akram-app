package gamalsolutions.gamalprojects.autosavecontactscrm

import android.app.Application
import android.content.Context
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import gamalsolutions.gamalprojects.autosavecontactscrm.database.AppDatabase
import gamalsolutions.gamalprojects.autosavecontactscrm.database.Contact
import gamalsolutions.gamalprojects.autosavecontactscrm.managers.AppPreferences
import gamalsolutions.gamalprojects.autosavecontactscrm.managers.ExistingContactsNamingMode
import gamalsolutions.gamalprojects.autosavecontactscrm.managers.NativeContactsGateway
import gamalsolutions.gamalprojects.autosavecontactscrm.managers.NativePhoneContact
import gamalsolutions.gamalprojects.autosavecontactscrm.managers.PhoneNumberUtils
import gamalsolutions.gamalprojects.autosavecontactscrm.managers.SavedContactsRenameScope
import gamalsolutions.gamalprojects.autosavecontactscrm.presentation.AppLanguage
import gamalsolutions.gamalprojects.autosavecontactscrm.presentation.CrmViewModel
import gamalsolutions.gamalprojects.autosavecontactscrm.presentation.LocalAppLanguage
import gamalsolutions.gamalprojects.autosavecontactscrm.presentation.PrefixChangedNamingPolicyDialog
import gamalsolutions.gamalprojects.autosavecontactscrm.presentation.SavedContactsRenameScopeSection
import gamalsolutions.gamalprojects.autosavecontactscrm.repositories.ContactsRepository
import gamalsolutions.gamalprojects.autosavecontactscrm.repositories.RenameMismatchedStatus
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper

private class FakeNativeContactsGateway : NativeContactsGateway {
    var permissionsGranted: Boolean = true
    val contacts = mutableListOf<NativePhoneContact>()
    val renamedEvents = mutableListOf<Pair<Long, String>>()
    val insertedContacts = mutableListOf<Pair<String, String>>()

    override fun hasContactsPermissions(context: Context): Boolean = permissionsGranted

    override fun findNativeContactsByNumber(context: Context, phoneNumber: String): List<NativePhoneContact> {
        return contacts.filter { PhoneNumberUtils.areNumbersEqual(it.phoneNumber, phoneNumber) }
    }

    override fun getAllNativePhoneContacts(context: Context): List<NativePhoneContact> = contacts.toList()

    override fun saveToNativeContacts(context: Context, name: String, phoneNumber: String): Boolean {
        insertedContacts.add(name to phoneNumber)
        return true
    }

    override fun saveToGoogleContacts(context: Context, name: String, phoneNumber: String, gmailAccount: String): Boolean {
        insertedContacts.add(name to phoneNumber)
        return true
    }

    override fun renameNativeContact(context: Context, rawContactId: Long, newName: String): Boolean {
        if (!permissionsGranted) return false
        val idx = contacts.indexOfFirst { it.rawContactId == rawContactId }
        if (idx == -1) return false
        contacts[idx] = contacts[idx].copy(displayName = newName)
        renamedEvents.add(rawContactId to newName)
        return true
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExistingContactsNamingPolicyTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var context: Context
    private lateinit var db: AppDatabase

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("crm_app_preferences", Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences("free_quota_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        AppPreferences.setLanguageCode(context, AppPreferences.LANG_AR)
        AppPreferences.setContactNamePrefix(context, "عميل")
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun newOnlyMode_ignoresAlreadySavedNativeContacts() = runTest {
        val gateway = FakeNativeContactsGateway()
        gateway.contacts.add(
            NativePhoneContact(
                rawContactId = 101L,
                contactId = 11L,
                displayName = "أحمد التاجر",
                phoneNumber = "+967771112233"
            )
        )
        AppPreferences.setExistingContactsNamingMode(context, ExistingContactsNamingMode.NEW_ONLY)
        val repo = ContactsRepository(db, gateway)

        val processed = repo.processNewConnection(context, "+967771112233", "واتساب")

        assertFalse(processed)
        assertEquals("أحمد التاجر", gateway.contacts.first().displayName)
        assertTrue(gateway.renamedEvents.isEmpty())
        assertTrue(db.contactDao().getAllContactsSync().isEmpty())
    }

    @Test
    fun renameMismatchedMode_renamesNonCompliantSavedContact_andSkipsCompliantOnes() = runTest {
        val gateway = FakeNativeContactsGateway()
        gateway.contacts.add(
            NativePhoneContact(
                rawContactId = 101L,
                contactId = 11L,
                displayName = "أحمد التاجر",
                phoneNumber = "+967771112233"
            )
        )
        gateway.contacts.add(
            NativePhoneContact(
                rawContactId = 102L,
                contactId = 12L,
                displayName = "عميل 8",
                phoneNumber = "+967774445566"
            )
        )
        AppPreferences.setExistingContactsNamingMode(context, ExistingContactsNamingMode.RENAME_MISMATCHED)
        val repo = ContactsRepository(db, gateway)

        // Mismatched contact gets renamed to "عميل 1" and saved to CRM
        val renamedMismatched = repo.processNewConnection(context, "+967771112233", "واتساب")
        assertTrue(renamedMismatched)
        assertEquals("عميل 1", gateway.contacts.first { it.rawContactId == 101L }.displayName)
        assertEquals(1, gateway.renamedEvents.size)
        val crmContacts = db.contactDao().getAllContactsSync()
        assertEquals(1, crmContacts.size)
        assertEquals("عميل 1", crmContacts[0].name)

        // Already-compliant native contact ("عميل 8") is NOT renamed or duplicated
        val skippedCompliant = repo.processNewConnection(context, "+967774445566", "واتساب")
        assertFalse(skippedCompliant)
        assertEquals("عميل 8", gateway.contacts.first { it.rawContactId == 102L }.displayName)
        assertEquals(1, gateway.renamedEvents.size)
    }

    @Test
    fun renameMismatchedSavedContacts_checksPermissions_andBatchRenamesOnlyMismatched() = runTest {
        val gateway = FakeNativeContactsGateway().apply {
            permissionsGranted = false
            contacts.add(NativePhoneContact(1L, 10L, "عميل 5", "+967770001111"))
            contacts.add(NativePhoneContact(2L, 20L, "محمد العتيبي", "+967770002222"))
            contacts.add(NativePhoneContact(3L, 30L, "Client 4", "+967770003333"))
        }
        val repo = ContactsRepository(db, gateway)

        val missingPermsResult = repo.renameMismatchedSavedContacts(context)
        assertEquals(RenameMismatchedStatus.MISSING_PERMISSIONS, missingPermsResult.status)
        assertEquals(0, missingPermsResult.renamedCount)

        gateway.permissionsGranted = true
        val batchResult = repo.renameMismatchedSavedContacts(context)
        assertEquals(RenameMismatchedStatus.SUCCESS, batchResult.status)
        assertEquals(2, batchResult.renamedCount)
        assertEquals(1, batchResult.skippedMatchingCount)
        assertEquals(0, batchResult.failedCount)

        assertEquals("عميل 5", gateway.contacts.first { it.rawContactId == 1L }.displayName)
        assertEquals("عميل 1", gateway.contacts.first { it.rawContactId == 2L }.displayName)
        assertEquals("عميل 2", gateway.contacts.first { it.rawContactId == 3L }.displayName)
        assertEquals(2, db.contactDao().getAllContactsSync().size)
    }

    @Test
    fun updateContactName_updatesExistingNativeContactWithoutCreatingDuplicate() = runTest {
        val gateway = FakeNativeContactsGateway()
        gateway.contacts.add(
            NativePhoneContact(
                rawContactId = 201L,
                contactId = 21L,
                displayName = "عميل 1",
                phoneNumber = "+967779998877"
            )
        )
        val repo = ContactsRepository(db, gateway)
        val insertedId = db.contactDao().insertContactIfAbsent(
            Contact(
                name = "عميل 1",
                phone = "967779998877",
                originalPhone = "+967779998877",
                source = "واتساب",
                isSyncedToPhone = true
            )
        )
        val saved = db.contactDao().getAllContactsSync().first { it.id == insertedId.toInt() }

        val updated = repo.updateContactName(context, saved, "عميل مميز 1")

        assertTrue(updated)
        assertTrue(gateway.insertedContacts.isEmpty())
        assertEquals(listOf(201L to "عميل مميز 1"), gateway.renamedEvents)
        assertEquals("عميل مميز 1", gateway.contacts.first().displayName)
    }

    @Test
    fun savedContactsRenameScope_defaultsToAllSaved_andPersistsIncomingOnly() {
        assertEquals(SavedContactsRenameScope.ALL_SAVED, SavedContactsRenameScope.fromKey(null))
        assertEquals(SavedContactsRenameScope.ALL_SAVED, SavedContactsRenameScope.fromKey("unknown"))
        assertEquals(SavedContactsRenameScope.INCOMING_ONLY, SavedContactsRenameScope.fromKey("incoming_only"))

        assertFalse(AppPreferences.hasSavedContactsRenameScopePreference(context))
        assertEquals(SavedContactsRenameScope.ALL_SAVED, AppPreferences.getSavedContactsRenameScope(context))

        AppPreferences.setSavedContactsRenameScope(context, SavedContactsRenameScope.INCOMING_ONLY)
        assertTrue(AppPreferences.hasSavedContactsRenameScopePreference(context))
        assertEquals(SavedContactsRenameScope.INCOMING_ONLY, AppPreferences.getSavedContactsRenameScope(context))
    }

    @Test
    fun crmViewModel_applyPrefixNamingChoice_setsModeAndScopeCleanly() = runTest {
        val app = context as Application
        val realDb = AppDatabase.getDatabase(app)
        realDb.settingDao().insertSetting(
            gamalsolutions.gamalprojects.autosavecontactscrm.database.SettingEntity("next_customer_id", "33")
        )
        val viewModel = CrmViewModel(app)
        // Wait for CrmViewModel.init coroutine on Room's background executor to post back to main looper
        val initDeadline = System.currentTimeMillis() + 5_000L
        while (viewModel.nextCustomerId.value != 33 && System.currentTimeMillis() < initDeadline) {
            ShadowLooper.idleMainLooper()
            Thread.sleep(20)
        }
        ShadowLooper.idleMainLooper()

        var batchTriggered = false
        viewModel.applyPrefixNamingChoice(
            mode = ExistingContactsNamingMode.RENAME_MISMATCHED,
            scope = SavedContactsRenameScope.INCOMING_ONLY,
            runBatchNow = true,
            resetCounter = false,
            onBatchResult = { batchTriggered = true }
        )
        ShadowLooper.idleMainLooper()

        assertEquals(ExistingContactsNamingMode.RENAME_MISMATCHED, viewModel.existingContactsNamingMode.value)
        assertEquals(SavedContactsRenameScope.INCOMING_ONLY, viewModel.savedContactsRenameScope.value)
        assertEquals(SavedContactsRenameScope.INCOMING_ONLY, AppPreferences.getSavedContactsRenameScope(context))
        assertEquals(33, viewModel.nextCustomerId.value)
        assertEquals("33", realDb.settingDao().getSetting("next_customer_id")?.value)
        assertFalse(batchTriggered)

        viewModel.updateContactNamePrefix("زبون")
        viewModel.applyPrefixNamingChoice(
            mode = ExistingContactsNamingMode.NEW_ONLY,
            scope = SavedContactsRenameScope.INCOMING_ONLY,
            runBatchNow = false,
            resetCounter = true
        )
        val resetDeadline = System.currentTimeMillis() + 5_000L
        while (
            (realDb.settingDao().getSetting("next_customer_id")?.value != "1" ||
                realDb.settingDao().getSetting("contact_name_prefix")?.value != "زبون") &&
            System.currentTimeMillis() < resetDeadline
        ) {
            ShadowLooper.idleMainLooper()
            Thread.sleep(20)
        }
        ShadowLooper.idleMainLooper()
        assertEquals(ExistingContactsNamingMode.NEW_ONLY, viewModel.existingContactsNamingMode.value)
        assertEquals(1, viewModel.nextCustomerId.value)
        assertEquals("1", realDb.settingDao().getSetting("next_customer_id")?.value)

        // Confirm next new saved contact starts from "زبون 1" (not "زبون 33")
        val gateway = FakeNativeContactsGateway()
        val repo = ContactsRepository(realDb, gateway)
        val saved = repo.processNewConnection(context, "+967775551234", "واتساب")
        assertTrue(saved)
        assertEquals("زبون 1", gateway.insertedContacts.first().first)
        ShadowLooper.idleMainLooper()
    }

    @Test
    fun prefixChangedNamingPolicyDialog_displaysChoicesAndInvokesCallbacks() {
        var allSavedClicks = 0
        var incomingOnlyClicks = 0
        var newOnlyClicks = 0

        composeRule.setContent {
            CompositionLocalProvider(LocalAppLanguage provides AppLanguage.ARABIC) {
                MaterialTheme {
                    PrefixChangedNamingPolicyDialog(
                        newPrefix = "عميل VIP",
                        onRenameAllSaved = { allSavedClicks++ },
                        onRenameIncomingOnly = { incomingOnlyClicks++ },
                        onKeepNewOnly = { newOnlyClicks++ },
                        onDismiss = {}
                    )
                }
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("prefix_changed_policy_dialog").assertIsDisplayed()
        composeRule.onNodeWithTag("prefix_dialog_rename_all_saved")
            .assertIsDisplayed()
            .assertTextContains("تغيير الأسماء المحفوظة", substring = true)
            .performClick()
        assertEquals(1, allSavedClicks)

        composeRule.onNodeWithTag("prefix_dialog_rename_incoming_only")
            .assertIsDisplayed()
            .assertTextContains("فقط التي تراسلني من جديد", substring = true)
            .performClick()
        assertEquals(1, incomingOnlyClicks)

        composeRule.onNodeWithTag("prefix_dialog_new_only")
            .assertIsDisplayed()
            .assertTextContains("عميل VIP 1", substring = true)
            .performClick()
        assertEquals(1, newOnlyClicks)
    }

    @Test
    fun savedContactsRenameScopeSection_switchesBetweenAllSavedButtonAndIncomingOnlyBadge() {
        val selectedScope = mutableStateOf(SavedContactsRenameScope.ALL_SAVED)

        composeRule.setContent {
            CompositionLocalProvider(LocalAppLanguage provides AppLanguage.ARABIC) {
                MaterialTheme {
                    SavedContactsRenameScopeSection(
                        contactPrefix = "عميل",
                        selectedScope = selectedScope.value,
                        isRenamingMismatched = false,
                        onSelectScope = { selectedScope.value = it },
                        onRenameNowClick = {}
                    )
                }
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("rename_scope_all_saved").assertIsDisplayed()
        composeRule.onNodeWithTag("rename_scope_incoming_only").assertIsDisplayed()
        composeRule.onNodeWithTag("rename_mismatched_contacts_now_button").assertIsDisplayed()
        composeRule.onNodeWithTag("rename_scope_incoming_only_badge").assertDoesNotExist()

        composeRule.onNodeWithTag("rename_scope_incoming_only").performClick()
        composeRule.waitForIdle()

        assertEquals(SavedContactsRenameScope.INCOMING_ONLY, selectedScope.value)
        composeRule.onNodeWithTag("rename_scope_incoming_only_badge").assertIsDisplayed()
        composeRule.onNodeWithTag("rename_mismatched_contacts_now_button").assertDoesNotExist()
    }
}
