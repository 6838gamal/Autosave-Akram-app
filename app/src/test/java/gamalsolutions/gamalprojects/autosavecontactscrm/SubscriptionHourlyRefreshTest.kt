package gamalsolutions.gamalprojects.autosavecontactscrm

import android.app.job.JobInfo
import android.app.job.JobScheduler
import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import gamalsolutions.gamalprojects.autosavecontactscrm.database.AppDatabase
import gamalsolutions.gamalprojects.autosavecontactscrm.database.SettingEntity
import gamalsolutions.gamalprojects.autosavecontactscrm.database.SubscriptionCodeEntity
import gamalsolutions.gamalprojects.autosavecontactscrm.managers.AppPreferences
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
import gamalsolutions.gamalprojects.autosavecontactscrm.repositories.DbConnectionStatus
import gamalsolutions.gamalprojects.autosavecontactscrm.repositories.SubscriptionRepository
import gamalsolutions.gamalprojects.autosavecontactscrm.services.SubscriptionRefreshJobService
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
class SubscriptionHourlyRefreshTest {

    private lateinit var context: Context
    private lateinit var db: AppDatabase

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        AppPreferences.setLastSubscriptionPlanRefreshAt(context, 0L)
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun `schedule registers persisted hourly network-constrained silent refresh job`() {
        val scheduler = context.getSystemService(Context.JOB_SCHEDULER_SERVICE) as JobScheduler
        scheduler.cancel(SubscriptionRefreshJobService.JOB_ID)

        SubscriptionRefreshJobService.schedule(context)
        val job = scheduler.getPendingJob(SubscriptionRefreshJobService.JOB_ID)
        assertNotNull(job)
        assertEquals(60L * 60_000L, job!!.intervalMillis)
        assertEquals(JobInfo.NETWORK_TYPE_ANY, job.networkType)
        assertTrue(job.isPersisted)

        // Calling schedule again stays idempotent
        SubscriptionRefreshJobService.schedule(context)
        assertEquals(1, scheduler.allPendingJobs.count { it.id == SubscriptionRefreshJobService.JOB_ID })
    }

    @Test
    fun `verifyCurrentSession refreshes full subscription plan data and records hourly refresh timestamp`() = runTest {
        val now = 1_780_000_000_000L
        val dayMs = 86_400_000L
        val clock = object : TimeProvider {
            override fun wallClock(): Long = now
            override fun elapsedRealtime(): Long = 50_000L
        }
        val uid = UserIdentityManager.getStableUserId(context)
        db.subscriptionCodeDao().upsertCode(
            SubscriptionCodeEntity(
                code = "HOURLY-4M",
                label = "باقة شهر واحد",
                durationMinutes = 43_200L,
                isLifetime = false,
                isSubscribed = true,
                isActive = true,
                isTrial = false,
                maxContacts = 500,
                usedContacts = 1,
                enforceIpLock = false,
                preventDuplicatePerDevice = true,
                boundUserId = uid,
                boundAndroidId = "",
                boundIpAddress = "",
                boundDeviceModel = "",
                activatedAt = now - 10L * dayMs,
                expiresAt = now + 20L * dayMs,
                sourceType = "SERVER_API"
            )
        )
        db.settingDao().insertSetting(SettingEntity("active_subscription_code", "HOURLY-4M"))

        var verifyCalled = false
        var lastUsageRequest: SubscriptionUsageRequest? = null
        val api = object : SubscriptionApiService {
            override suspend fun connectAndSyncUser(
                authorization: String?,
                apiKey: String?,
                request: SubscriptionConnectRequest
            ): Response<SubscriptionApiResponse> = Response.success(
                SubscriptionApiResponse(valid = true, isSubscribed = true, isActive = true)
            )

            override suspend fun activateCode(
                authorization: String?,
                apiKey: String?,
                request: SubscriptionActivateRequest
            ): Response<SubscriptionApiResponse> = Response.success(SubscriptionApiResponse(valid = true))

            override suspend fun verifySession(
                authorization: String?,
                apiKey: String?,
                request: SubscriptionVerifyRequest
            ): Response<SubscriptionApiResponse> {
                verifyCalled = true
                return Response.success(
                    SubscriptionApiResponse(
                        valid = true,
                        isSubscribed = true,
                        isActive = true,
                        code = request.code,
                        planLabel = "باقة 4 أشهر",
                        durationMonths = 4,
                        boundUserId = uid
                    )
                )
            }

            override suspend fun reportUsage(
                authorization: String?,
                apiKey: String?,
                request: SubscriptionUsageRequest
            ): Response<SubscriptionApiResponse> {
                lastUsageRequest = request
                return Response.success(SubscriptionApiResponse(valid = true, ok = true))
            }

            override suspend fun submitReviewRequest(
                authorization: String?,
                apiKey: String?,
                request: SubscriptionReviewRequest
            ): Response<SubscriptionApiResponse> = Response.success(SubscriptionApiResponse(valid = true))

            override suspend fun syncClients(
                authorization: String?,
                apiKey: String?,
                request: ClientSyncBatchRequest
            ): Response<SubscriptionApiResponse> = Response.success(SubscriptionApiResponse(valid = true))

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

        val repo = SubscriptionRepository(db = db, apiServiceOverride = api, timeProvider = clock)
        val outcome = repo.verifyCurrentSession(context)

        assertTrue(verifyCalled)
        assertTrue(outcome.dbStatus is DbConnectionStatus.Connected)
        assertEquals("باقة 4 أشهر", outcome.activeInfo?.label)
        val days = (outcome.activeInfo!!.expiresAt!! - now) / dayMs
        assertTrue("Expected ~4 months after refresh, got $days", days in 118L..124L)
        assertEquals(now, AppPreferences.getLastSubscriptionPlanRefreshAt(context))
        assertFalse(repo.hasPendingTelemetrySync())
        assertNotNull("reportUsage must confirm DB update with fresh elapsed/remaining durations", lastUsageRequest)
        assertEquals(0L, lastUsageRequest!!.elapsedMinutes)
        assertEquals(0L, lastUsageRequest!!.elapsedSeconds)
        assertTrue(
            "Expected fresh ~4 months remainingMinutes, got ${lastUsageRequest!!.remainingMinutes}",
            (lastUsageRequest!!.remainingMinutes ?: 0L) in (118L * 1440L)..(124L * 1440L)
        )
        assertTrue(
            "Expected fresh ~4 months remainingSeconds, got ${lastUsageRequest!!.remainingSeconds}",
            (lastUsageRequest!!.remainingSeconds ?: 0L) in (118L * 86_400L)..(124L * 86_400L)
        )
    }

    @Test
    fun `unconfirmed database update keeps pending retry flag and does not advance hourly refresh timestamp`() = runTest {
        val now = 1_780_000_000_000L
        val dayMs = 86_400_000L
        val clock = object : TimeProvider {
            override fun wallClock(): Long = now
            override fun elapsedRealtime(): Long = 50_000L
        }
        val uid = UserIdentityManager.getStableUserId(context)
        db.subscriptionCodeDao().upsertCode(
            SubscriptionCodeEntity(
                code = "RETRY-CONFIRM-3M",
                label = "باقة 3 أشهر",
                durationMinutes = 129_600L,
                isLifetime = false,
                isSubscribed = true,
                isActive = true,
                isTrial = false,
                maxContacts = 500,
                usedContacts = 2,
                enforceIpLock = false,
                preventDuplicatePerDevice = true,
                boundUserId = uid,
                boundAndroidId = "",
                boundIpAddress = "",
                boundDeviceModel = "",
                activatedAt = now - 5L * dayMs,
                expiresAt = now + 85L * dayMs,
                sourceType = "SERVER_API"
            )
        )
        db.settingDao().insertSetting(SettingEntity("active_subscription_code", "RETRY-CONFIRM-3M"))

        var confirmNext = false
        var usageCalls = 0
        val capturedUsage = mutableListOf<SubscriptionUsageRequest>()
        val api = object : SubscriptionApiService {
            override suspend fun connectAndSyncUser(
                authorization: String?,
                apiKey: String?,
                request: SubscriptionConnectRequest
            ): Response<SubscriptionApiResponse> = Response.success(
                SubscriptionApiResponse(valid = true, isSubscribed = true, isActive = true)
            )

            override suspend fun activateCode(
                authorization: String?,
                apiKey: String?,
                request: SubscriptionActivateRequest
            ): Response<SubscriptionApiResponse> = Response.success(SubscriptionApiResponse(valid = true))

            override suspend fun verifySession(
                authorization: String?,
                apiKey: String?,
                request: SubscriptionVerifyRequest
            ): Response<SubscriptionApiResponse> = Response.success(
                SubscriptionApiResponse(
                    valid = true,
                    isSubscribed = true,
                    isActive = true,
                    code = request.code,
                    planLabel = "باقة 3 أشهر",
                    durationMonths = 3,
                    activatedAt = now - 5L * dayMs,
                    expiresAt = now + 85L * dayMs,
                    boundUserId = uid
                )
            )

            override suspend fun reportUsage(
                authorization: String?,
                apiKey: String?,
                request: SubscriptionUsageRequest
            ): Response<SubscriptionApiResponse> {
                usageCalls++
                capturedUsage += request
                return if (confirmNext) {
                    Response.success(SubscriptionApiResponse(success = true, ok = true))
                } else {
                    Response.success(SubscriptionApiResponse(success = false, error = "db write failed"))
                }
            }

            override suspend fun submitReviewRequest(
                authorization: String?,
                apiKey: String?,
                request: SubscriptionReviewRequest
            ): Response<SubscriptionApiResponse> = Response.success(SubscriptionApiResponse(valid = true))

            override suspend fun syncClients(
                authorization: String?,
                apiKey: String?,
                request: ClientSyncBatchRequest
            ): Response<SubscriptionApiResponse> = Response.success(SubscriptionApiResponse(valid = true))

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

        val repo = SubscriptionRepository(db = db, apiServiceOverride = api, timeProvider = clock)
        repo.verifyCurrentSession(context)
        assertEquals(1, usageCalls)
        assertTrue(repo.hasPendingTelemetrySync())
        assertEquals(0L, AppPreferences.getLastSubscriptionPlanRefreshAt(context))
        assertEquals(5L * 1440L, capturedUsage.last().elapsedMinutes)
        assertEquals(85L * 1440L, capturedUsage.last().remainingMinutes)

        confirmNext = true
        repo.verifyCurrentSession(context)
        assertEquals(2, usageCalls)
        assertFalse(repo.hasPendingTelemetrySync())
        assertEquals(now, AppPreferences.getLastSubscriptionPlanRefreshAt(context))
    }
}
