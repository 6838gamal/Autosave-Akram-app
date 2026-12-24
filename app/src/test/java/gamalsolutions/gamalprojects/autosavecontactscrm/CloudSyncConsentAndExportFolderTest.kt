package gamalsolutions.gamalprojects.autosavecontactscrm

import android.content.Context
import android.net.Uri
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import gamalsolutions.gamalprojects.autosavecontactscrm.database.AppDatabase
import gamalsolutions.gamalprojects.autosavecontactscrm.database.Contact
import gamalsolutions.gamalprojects.autosavecontactscrm.export.ExportManager
import gamalsolutions.gamalprojects.autosavecontactscrm.managers.AppPreferences
import gamalsolutions.gamalprojects.autosavecontactscrm.managers.TimeProvider
import gamalsolutions.gamalprojects.autosavecontactscrm.network.ClientSyncBatchRequest
import gamalsolutions.gamalprojects.autosavecontactscrm.network.ConfirmRecoverIdentityRequest
import gamalsolutions.gamalprojects.autosavecontactscrm.network.ConfirmRecoverIdentityResponse
import gamalsolutions.gamalprojects.autosavecontactscrm.network.RecoverIdentityRequest
import gamalsolutions.gamalprojects.autosavecontactscrm.network.RecoverIdentityResponse
import gamalsolutions.gamalprojects.autosavecontactscrm.network.SubscriptionActivateRequest
import gamalsolutions.gamalprojects.autosavecontactscrm.network.SubscriptionApiResponse
import gamalsolutions.gamalprojects.autosavecontactscrm.network.SubscriptionApiService
import gamalsolutions.gamalprojects.autosavecontactscrm.network.SubscriptionConnectRequest
import gamalsolutions.gamalprojects.autosavecontactscrm.network.SubscriptionReviewRequest
import gamalsolutions.gamalprojects.autosavecontactscrm.network.SubscriptionUsageRequest
import gamalsolutions.gamalprojects.autosavecontactscrm.network.SubscriptionVerifyRequest
import gamalsolutions.gamalprojects.autosavecontactscrm.repositories.SubscriptionRepository
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import retrofit2.Response

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class CloudSyncConsentAndExportFolderTest {

    private lateinit var context: Context
    private lateinit var db: AppDatabase
    private var clockMillis = 1_800_000_000_000L

    private val testClock = object : TimeProvider {
        override fun wallClock(): Long = clockMillis
        override fun elapsedRealtime(): Long = 50_000L
    }

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("crm_app_preferences", Context.MODE_PRIVATE).edit().clear().commit()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() {
        db.close()
    }

    private fun countingApi(onSync: () -> Unit) = object : SubscriptionApiService {
        override suspend fun connectAndSyncUser(
            authorization: String?,
            apiKey: String?,
            request: SubscriptionConnectRequest
        ): Response<SubscriptionApiResponse> = Response.success(SubscriptionApiResponse(valid = true))

        override suspend fun activateCode(
            authorization: String?,
            apiKey: String?,
            request: SubscriptionActivateRequest
        ): Response<SubscriptionApiResponse> = Response.success(SubscriptionApiResponse(valid = true))

        override suspend fun verifySession(
            authorization: String?,
            apiKey: String?,
            request: SubscriptionVerifyRequest
        ): Response<SubscriptionApiResponse> = Response.success(SubscriptionApiResponse(valid = true))

        override suspend fun reportUsage(
            authorization: String?,
            apiKey: String?,
            request: SubscriptionUsageRequest
        ): Response<SubscriptionApiResponse> = Response.success(SubscriptionApiResponse(valid = true))

        override suspend fun submitReviewRequest(
            authorization: String?,
            apiKey: String?,
            request: SubscriptionReviewRequest
        ): Response<SubscriptionApiResponse> = Response.success(SubscriptionApiResponse(valid = true))

        override suspend fun syncClients(
            authorization: String?,
            apiKey: String?,
            request: ClientSyncBatchRequest
        ): Response<SubscriptionApiResponse> {
            onSync()
            return Response.success(SubscriptionApiResponse(valid = true))
        }

        override suspend fun recoverIdentity(
            authorization: String?,
            apiKey: String?,
            request: RecoverIdentityRequest
        ): Response<RecoverIdentityResponse> = Response.success(RecoverIdentityResponse(found = false))

        override suspend fun confirmRecoverIdentity(
            authorization: String?,
            apiKey: String?,
            request: ConfirmRecoverIdentityRequest
        ): Response<ConfirmRecoverIdentityResponse> = Response.success(ConfirmRecoverIdentityResponse(success = false))
    }

    @Test
    fun `cloud sync is disabled by default and blocks automatic uploads without permission`() = runTest {
        assertFalse(AppPreferences.isCloudContactsSyncEnabled(context))

        val sampleContact = Contact(
            name = "عميل 1",
            phone = "501234567",
            originalPhone = "+966501234567",
            source = "واتساب",
            isSyncedToPhone = false
        )
        db.contactDao().insertContactIfAbsent(sampleContact)

        var syncCalls = 0
        val repo = SubscriptionRepository(
            db = db,
            timeProvider = testClock,
            apiServiceOverride = countingApi { syncCalls++ }
        )

        // Automatic calls must perform zero network requests while permission is OFF
        assertFalse(repo.syncSingleClientToDatabase(context, sampleContact, isDeleted = false))
        assertFalse(repo.syncAllClientsToDatabase(context))
        assertEquals(0, syncCalls)

        // One-time user-authorized manual sync is allowed even while auto-sync remains OFF
        assertTrue(repo.syncAllClientsToDatabase(context, forceUserAuthorized = true))
        assertEquals(1, syncCalls)
        assertFalse(AppPreferences.isCloudContactsSyncEnabled(context))

        // Enabling permission allows automatic full sync, throttled to once per 15 minutes
        AppPreferences.setCloudContactsSyncEnabled(context, true)
        assertTrue(repo.syncAllClientsToDatabase(context)) // within 15m -> throttled
        assertEquals(1, syncCalls)

        clockMillis += 16L * 60_000L
        assertTrue(repo.syncAllClientsToDatabase(context)) // after 15m -> uploads once
        assertEquals(2, syncCalls)
    }

    @Test
    fun `export folder preference persists clears and formats SAF display paths cleanly`() {
        assertNull(AppPreferences.getExportFolderUri(context))
        assertNull(AppPreferences.getExportFolderLabel(context))

        val uriStr = "content://com.android.externalstorage.documents/tree/primary%3ADownload%2FCRM"
        val label = ExportManager.formatTreeUriDisplayName(Uri.parse(uriStr))
        assertEquals("Download/CRM", label)

        AppPreferences.setExportFolder(context, uriStr, label)
        assertEquals(uriStr, AppPreferences.getExportFolderUri(context))
        assertEquals("Download/CRM", AppPreferences.getExportFolderLabel(context))

        val sdUri = Uri.parse("content://com.android.externalstorage.documents/tree/ABCD-1234%3ABackups%2FContacts")
        assertEquals("ABCD-1234 / Backups/Contacts", ExportManager.formatTreeUriDisplayName(sdUri))

        val rootUri = Uri.parse("content://com.android.externalstorage.documents/tree/primary%3A")
        assertEquals("التخزين الداخلي", ExportManager.formatTreeUriDisplayName(rootUri))

        AppPreferences.clearExportFolder(context)
        assertNull(AppPreferences.getExportFolderUri(context))
        assertNull(AppPreferences.getExportFolderLabel(context))
    }
}
