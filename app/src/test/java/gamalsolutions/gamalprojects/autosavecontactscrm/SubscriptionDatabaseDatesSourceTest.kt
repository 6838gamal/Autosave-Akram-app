package gamalsolutions.gamalprojects.autosavecontactscrm

import android.content.Context
import android.provider.Settings
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import gamalsolutions.gamalprojects.autosavecontactscrm.database.AppDatabase
import gamalsolutions.gamalprojects.autosavecontactscrm.managers.SubscriptionConstants
import gamalsolutions.gamalprojects.autosavecontactscrm.managers.TimeProvider
import gamalsolutions.gamalprojects.autosavecontactscrm.managers.UserIdentityManager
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
import gamalsolutions.gamalprojects.autosavecontactscrm.repositories.ActivationResult
import gamalsolutions.gamalprojects.autosavecontactscrm.repositories.RestoreAccountResult
import gamalsolutions.gamalprojects.autosavecontactscrm.repositories.SubscriptionRepository
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import retrofit2.Response

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SubscriptionDatabaseDatesSourceTest {

    private lateinit var context: Context
    private lateinit var db: AppDatabase
    private val fixedNow = 1_760_000_000_000L

    private val fixedTime = object : TimeProvider {
        override fun wallClock(): Long = fixedNow
        override fun elapsedRealtime(): Long = 5_000L
    }

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("crm_app_preferences", Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences("subscription_identity_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences("secure_recovery_vault", Context.MODE_PRIVATE).edit().clear().commit()
        Settings.Secure.putString(context.contentResolver, Settings.Secure.ANDROID_ID, "db_dates_device_01")
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun teardown() {
        db.close()
    }

    @Test
    fun activateSubscriptionCode_adoptsAuthoritativeDatesReturnedByConnectDatabaseSync() = runTest {
        val dayMs = 86_400_000L
        val dbStart = fixedNow - 10L * dayMs
        val dbEnd = fixedNow + 20L * dayMs
        var capturedConnectStart: Long? = null
        var capturedConnectEnd: Long? = null

        val api = stubApi(
            onActivate = {
                Response.success(
                    SubscriptionApiResponse(
                        valid = true,
                        isSubscribed = true,
                        isActive = true,
                        success = true,
                        code = "SUB-DB-DATES",
                        durationDays = 30
                    )
                )
            },
            onConnect = { req ->
                capturedConnectStart = req.subscriptionStartedAt
                capturedConnectEnd = req.subscriptionExpiresAt
                Response.success(
                    SubscriptionApiResponse(
                        valid = true,
                        isSubscribed = true,
                        isActive = true,
                        success = true,
                        code = "SUB-DB-DATES",
                        activatedAt = dbStart,
                        expiresAt = dbEnd,
                        durationDays = 30
                    )
                )
            }
        )

        val repo = SubscriptionRepository(db, timeProvider = fixedTime, apiServiceOverride = api)
        val result = repo.activateSubscriptionCode(context, "SUB-DB-DATES")

        assertTrue(result is ActivationResult.Success)
        val success = result as ActivationResult.Success
        assertNotNull(capturedConnectStart)
        assertNotNull(capturedConnectEnd)
        assertEquals(dbStart, success.info.activatedAt)
        assertEquals(dbEnd, success.info.expiresAt)

        val cachedCode = db.subscriptionCodeDao().getCode("SUB-DB-DATES")
        assertEquals(dbStart, cachedCode?.activatedAt)
        assertEquals(dbEnd, cachedCode?.expiresAt)

        val userId = UserIdentityManager.getStableUserId(context)
        val profile = db.userDeviceProfileDao().findByCurrentOrOriginalUserId(userId)
        assertEquals(dbStart, profile?.subscriptionStartedAt)
        assertEquals(dbEnd, profile?.subscriptionExpiresAt)
    }

    @Test
    fun restoreAccountBySecret_reconstructsStartDateFromDatabaseExpiryAndDuration_insteadOfNow() = runTest {
        val dayMs = 86_400_000L
        val secret = "ABCD-EFGH-IJKL-MNOP"
        val secretHash = SubscriptionConstants.hashRecoverySecret(secret)
        val expectedStart = fixedNow - 12L * dayMs
        val dbExpiry = fixedNow + 18L * dayMs

        val api = stubApi(
            onConnect = {
                Response.success(
                    SubscriptionApiResponse(
                        valid = true,
                        isSubscribed = true,
                        isActive = true,
                        success = true,
                        code = "SUB-RESTORED",
                        boundUserId = "USR-OLD-OWNER",
                        accountId = "owner@example.com",
                        accountType = SubscriptionConstants.ACCOUNT_TYPE_EMAIL,
                        recoverySecretHash = secretHash,
                        expiresAt = dbExpiry,
                        durationDays = 30,
                        accountExists = true
                    )
                )
            }
        )

        val repo = SubscriptionRepository(db, timeProvider = fixedTime, apiServiceOverride = api)
        val res = repo.restoreAccountBySecret(context, secret)
        assertTrue(res is RestoreAccountResult.SuspendedPendingVerification)

        val restoredProfile = db.userDeviceProfileDao().findByAccountId("owner@example.com")
        assertNotNull(restoredProfile)
        assertEquals(expectedStart, restoredProfile?.subscriptionStartedAt)
        assertEquals(dbExpiry, restoredProfile?.subscriptionExpiresAt)
    }

    @Test
    fun verifyActiveSubscription_reconstructsStartDateFromDatabaseElapsed_whenDeviceWasFormatted() = runTest {
        val dayMs = 86_400_000L
        val dbStart = fixedNow - 15L * dayMs
        val dbEnd = fixedNow + 15L * dayMs

        val api = stubApi(
            onActivate = {
                Response.success(
                    SubscriptionApiResponse(
                        valid = true,
                        isSubscribed = true,
                        isActive = true,
                        success = true,
                        code = "SUB-REINSTALL",
                        expiresAt = dbEnd,
                        durationDays = 30,
                        elapsedSeconds = (15L * dayMs) / 1000L
                    )
                )
            },
            onConnect = {
                Response.success(SubscriptionApiResponse(success = true, valid = true, isSubscribed = true, isActive = true))
            }
        )

        val repo = SubscriptionRepository(db, timeProvider = fixedTime, apiServiceOverride = api)
        val result = repo.activateSubscriptionCode(context, "SUB-REINSTALL")
        assertTrue(result is ActivationResult.Success)
        val info = (result as ActivationResult.Success).info
        assertEquals(dbStart, info.activatedAt)
        assertEquals(dbEnd, info.expiresAt)
    }

    private fun stubApi(
        onActivate: suspend (SubscriptionActivateRequest) -> Response<SubscriptionApiResponse> = {
            Response.success(SubscriptionApiResponse(success = true))
        },
        onConnect: suspend (SubscriptionConnectRequest) -> Response<SubscriptionApiResponse> = {
            Response.success(SubscriptionApiResponse(success = true))
        },
        onUsage: suspend (SubscriptionUsageRequest) -> Response<SubscriptionApiResponse> = {
            Response.success(SubscriptionApiResponse(success = true))
        }
    ): SubscriptionApiService = object : SubscriptionApiService {
        override suspend fun activateCode(
            authorization: String?,
            apiKey: String?,
            request: SubscriptionActivateRequest
        ): Response<SubscriptionApiResponse> = onActivate(request)

        override suspend fun verifySession(
            authorization: String?,
            apiKey: String?,
            request: SubscriptionVerifyRequest
        ): Response<SubscriptionApiResponse> = error("unused")

        override suspend fun reportUsage(
            authorization: String?,
            apiKey: String?,
            request: SubscriptionUsageRequest
        ): Response<SubscriptionApiResponse> = onUsage(request)

        override suspend fun connectAndSyncUser(
            authorization: String?,
            apiKey: String?,
            request: SubscriptionConnectRequest
        ): Response<SubscriptionApiResponse> = onConnect(request)

        override suspend fun submitReviewRequest(
            authorization: String?,
            apiKey: String?,
            request: SubscriptionReviewRequest
        ): Response<SubscriptionApiResponse> = error("unused")

        override suspend fun syncClients(
            authorization: String?,
            apiKey: String?,
            request: ClientSyncBatchRequest
        ): Response<SubscriptionApiResponse> = Response.success(SubscriptionApiResponse(success = true))

        override suspend fun recoverIdentity(
            authorization: String?,
            apiKey: String?,
            request: RecoverIdentityRequest
        ): Response<RecoverIdentityResponse> = error("unused")

        override suspend fun confirmRecoverIdentity(
            authorization: String?,
            apiKey: String?,
            request: ConfirmRecoverIdentityRequest
        ): Response<ConfirmRecoverIdentityResponse> = error("unused")
    }
}
