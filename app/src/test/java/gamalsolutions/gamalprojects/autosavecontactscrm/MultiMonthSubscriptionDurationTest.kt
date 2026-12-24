package gamalsolutions.gamalprojects.autosavecontactscrm

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import gamalsolutions.gamalprojects.autosavecontactscrm.database.AppDatabase
import gamalsolutions.gamalprojects.autosavecontactscrm.database.SettingEntity
import gamalsolutions.gamalprojects.autosavecontactscrm.database.SubscriptionCodeEntity
import gamalsolutions.gamalprojects.autosavecontactscrm.managers.SubscriptionConstants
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
import gamalsolutions.gamalprojects.autosavecontactscrm.repositories.SubscriptionPlanTier
import gamalsolutions.gamalprojects.autosavecontactscrm.repositories.SubscriptionRepository
import gamalsolutions.gamalprojects.autosavecontactscrm.managers.TimeProvider
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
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
class MultiMonthSubscriptionDurationTest {

    private lateinit var context: Context
    private lateinit var db: AppDatabase
    private val fixedNow = 1_770_000_000_000L
    private val dayMs = 86_400_000L

    private val fixedTime = object : TimeProvider {
        override fun wallClock(): Long = fixedNow
        override fun elapsedRealtime(): Long = 100_000L
    }

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() {
        db.close()
    }

    private fun fakeApi(
        activateHandler: (SubscriptionActivateRequest) -> SubscriptionApiResponse,
        verifyHandler: (SubscriptionVerifyRequest) -> SubscriptionApiResponse = {
            SubscriptionApiResponse(valid = true, isSubscribed = true, isActive = true)
        },
        connectHandler: (SubscriptionConnectRequest) -> SubscriptionApiResponse = {
            SubscriptionApiResponse(valid = true)
        }
    ) = object : SubscriptionApiService {
        override suspend fun connectAndSyncUser(
            authorization: String?,
            apiKey: String?,
            request: SubscriptionConnectRequest
        ): Response<SubscriptionApiResponse> = Response.success(connectHandler(request))

        override suspend fun activateCode(
            authorization: String?,
            apiKey: String?,
            request: SubscriptionActivateRequest
        ): Response<SubscriptionApiResponse> = Response.success(activateHandler(request))

        override suspend fun verifySession(
            authorization: String?,
            apiKey: String?,
            request: SubscriptionVerifyRequest
        ): Response<SubscriptionApiResponse> = Response.success(verifyHandler(request))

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

    @Test
    fun `extractExplicitMonthsFromText handles Arabic English digits words and avoids false matches`() {
        assertEquals(3, SubscriptionConstants.extractExplicitMonthsFromText("باقة 3 أشهر"))
        assertEquals(3, SubscriptionConstants.extractExplicitMonthsFromText("اشتراك 3 شهور"))
        assertEquals(3, SubscriptionConstants.extractExplicitMonthsFromText("باقة 3 أشهر الذهبية"))
        assertEquals(3, SubscriptionConstants.extractExplicitMonthsFromText("٣ أشْهُر"))
        assertEquals(3, SubscriptionConstants.extractExplicitMonthsFromText("ثلاثة أشهر"))
        assertEquals(3, SubscriptionConstants.extractExplicitMonthsFromText("ثلاث شهور"))
        assertEquals(3, SubscriptionConstants.extractExplicitMonthsFromText("ربع سنوي"))
        assertEquals(3, SubscriptionConstants.extractExplicitMonthsFromText("quarterly"))
        assertEquals(3, SubscriptionConstants.extractExplicitMonthsFromText("3-month plan"))
        assertEquals(3, SubscriptionConstants.extractExplicitMonthsFromText("3M"))
        assertEquals(2, SubscriptionConstants.extractExplicitMonthsFromText("شهرين"))
        assertEquals(4, SubscriptionConstants.extractExplicitMonthsFromText("أربعة أشهر"))
        assertEquals(5, SubscriptionConstants.extractExplicitMonthsFromText("باقة 5 أشهر"))
        assertEquals(6, SubscriptionConstants.extractExplicitMonthsFromText("نصف سنوي"))
        assertEquals(6, SubscriptionConstants.extractExplicitMonthsFromText("semi-annual"))
        assertEquals(6, SubscriptionConstants.extractExplicitMonthsFromText("ستة أشهر"))
        assertEquals(9, SubscriptionConstants.extractExplicitMonthsFromText("9 months"))
        assertEquals(12, SubscriptionConstants.extractExplicitMonthsFromText("باقة 12 شهراً"))
        assertEquals(12, SubscriptionConstants.extractExplicitMonthsFromText("اشتراك سنوي"))
        assertEquals(1, SubscriptionConstants.extractExplicitMonthsFromText("اشتراك شهري"))
        assertEquals(0, SubscriptionConstants.extractExplicitMonthsFromText("باقة 90 يوماً"))
        assertEquals(0, SubscriptionConstants.extractExplicitMonthsFromText("30 days"))
        assertEquals(0, SubscriptionConstants.extractExplicitMonthsFromText("30 minutes"))
    }

    @Test
    fun `three month plan with stale one year expiresAt resolves countdown to ~90 days`() = runTest {
        val repo = SubscriptionRepository(
            db = db,
            timeProvider = fixedTime,
            apiServiceOverride = fakeApi(
                activateHandler = { req ->
                    SubscriptionApiResponse(
                        valid = true,
                        isSubscribed = true,
                        isActive = true,
                        code = req.code,
                        planLabel = "باقة 3 أشهر",
                        durationMonths = 3,
                        activatedAt = fixedNow,
                        expiresAt = fixedNow + 365L * dayMs, // stale 1-year expiry from backend
                        remainingSeconds = 365L * 86_400L,
                        durationMinutes = 525_600L
                    )
                }
            )
        )

        val result = repo.activateSubscriptionCode(context, "PLAN-3M-STALE-YR")
        assertTrue(result is ActivationResult.Success)
        val info = (result as ActivationResult.Success).info
        val remainingDays = (info.expiresAt!! - fixedNow) / dayMs
        assertTrue("Expected ~90 days for 3-month plan, got $remainingDays", remainingDays in 88L..93L)
        assertEquals("باقة 3 أشهر", info.label)
        val stored = db.subscriptionCodeDao().getCode("PLAN-3M-STALE-YR")
        assertNotNull(stored)
        assertTrue("Expected stored durationMinutes near 3 months, got ${stored!!.durationMinutes}", stored.durationMinutes in 120_000L..140_000L)
    }

    @Test
    fun `three month plan detected from Arabic label without durationMonths beats stale annual flag and expiry`() = runTest {
        val repo = SubscriptionRepository(
            db = db,
            timeProvider = fixedTime,
            apiServiceOverride = fakeApi(
                activateHandler = { req ->
                    SubscriptionApiResponse(
                        valid = true,
                        isSubscribed = true,
                        isActive = true,
                        code = req.code,
                        planLabel = "باقة 3 أشهر الذهبية",
                        isAnnual = true, // buggy default flag
                        activatedAt = fixedNow,
                        expiresAt = fixedNow + 365L * dayMs
                    )
                }
            )
        )

        val result = repo.activateSubscriptionCode(context, "PLAN-3M-LABEL-ONLY")
        assertTrue(result is ActivationResult.Success)
        val info = (result as ActivationResult.Success).info
        val remainingDays = (info.expiresAt!! - fixedNow) / dayMs
        assertTrue("Expected ~90 days from label 'باقة 3 أشهر الذهبية', got $remainingDays", remainingDays in 88L..93L)
        assertEquals("باقة 3 أشهر الذهبية", info.label)
    }

    @Test
    fun `switching cached twelve month subscription to three months resets countdown to ~90 days`() = runTest {
        db.subscriptionCodeDao().upsertCode(
            SubscriptionCodeEntity(
                code = "SWITCH-12-TO-3",
                label = "باقة 12 شهراً",
                durationMinutes = 525_600L,
                isLifetime = false,
                isSubscribed = true,
                isActive = true,
                isTrial = false,
                maxContacts = 1000,
                usedContacts = 5,
                enforceIpLock = false,
                preventDuplicatePerDevice = true,
                boundUserId = UserIdentityManager.getStableUserId(context),
                boundAndroidId = "",
                boundIpAddress = "",
                boundDeviceModel = "",
                activatedAt = fixedNow - 10L * dayMs,
                expiresAt = fixedNow + 355L * dayMs,
                sourceType = "SERVER_API"
            )
        )
        db.settingDao().insertSetting(SettingEntity("active_subscription_code", "SWITCH-12-TO-3"))

        val repo = SubscriptionRepository(
            db = db,
            timeProvider = fixedTime,
            apiServiceOverride = fakeApi(
                activateHandler = { req ->
                    SubscriptionApiResponse(
                        valid = true,
                        isSubscribed = true,
                        isActive = true,
                        code = req.code,
                        durationMonths = 3
                    )
                }
            )
        )

        val result = repo.activateSubscriptionCode(context, "SWITCH-12-TO-3")
        assertTrue(result is ActivationResult.Success)
        val info = (result as ActivationResult.Success).info
        val remainingDays = (info.expiresAt!! - fixedNow) / dayMs
        assertTrue("Expected ~90 days after switching from 12m to 3m, got $remainingDays", remainingDays in 88L..93L)
        assertEquals("باقة 3 أشهر", info.label)
    }

    @Test
    fun `cached room row labeled three months with stale one year expiry displays ~90 day countdown`() = runTest {
        db.subscriptionCodeDao().upsertCode(
            SubscriptionCodeEntity(
                code = "CACHED-3M-BAD",
                label = "باقة 3 أشهر",
                durationMinutes = 525_600L,
                isLifetime = false,
                isSubscribed = true,
                isActive = true,
                isTrial = false,
                maxContacts = 500,
                usedContacts = 2,
                enforceIpLock = false,
                preventDuplicatePerDevice = true,
                boundUserId = UserIdentityManager.getStableUserId(context),
                boundAndroidId = "",
                boundIpAddress = "",
                boundDeviceModel = "",
                activatedAt = fixedNow,
                expiresAt = fixedNow + 365L * dayMs,
                sourceType = "SERVER_API"
            )
        )
        db.settingDao().insertSetting(SettingEntity("active_subscription_code", "CACHED-3M-BAD"))

        val repo = SubscriptionRepository(db = db, timeProvider = fixedTime)
        val info = repo.checkLocalAccessQuick(context).activeInfo
        assertNotNull(info)
        val remainingDays = (info!!.expiresAt!! - fixedNow) / dayMs
        assertTrue("Expected ~90 days for cached 3-month row, got $remainingDays", remainingDays in 88L..93L)
        assertEquals("باقة 3 أشهر", info.label)
    }

    @Test
    fun `semi annual and twelve month plans compute accurate durations`() = runTest {
        var currentCode = "SEMI"
        val repo = SubscriptionRepository(
            db = db,
            timeProvider = fixedTime,
            apiServiceOverride = fakeApi(
                activateHandler = { req ->
                    if (currentCode == "SEMI") {
                        SubscriptionApiResponse(
                            valid = true,
                            isSubscribed = true,
                            isActive = true,
                            code = req.code,
                            planLabel = "اشتراك نصف سنوي",
                            activatedAt = fixedNow,
                            expiresAt = fixedNow + 365L * dayMs
                        )
                    } else {
                        SubscriptionApiResponse(
                            valid = true,
                            isSubscribed = true,
                            isActive = true,
                            code = req.code,
                            planLabel = "اشتراك سنوي",
                            durationMonths = 12,
                            activatedAt = fixedNow,
                            expiresAt = fixedNow + 365L * dayMs
                        )
                    }
                }
            )
        )

        val semiRes = repo.activateSubscriptionCode(context, "PLAN-6M")
        assertTrue(semiRes is ActivationResult.Success)
        val semiDays = ((semiRes as ActivationResult.Success).info.expiresAt!! - fixedNow) / dayMs
        assertTrue("Expected ~181-184 days for 6 months, got $semiDays", semiDays in 178L..186L)

        currentCode = "ANNUAL"
        val annualRes = repo.activateSubscriptionCode(context, "PLAN-12M")
        assertTrue(annualRes is ActivationResult.Success)
        val annualInfo = (annualRes as ActivationResult.Success).info
        assertEquals(SubscriptionPlanTier.TWELVE_MONTHS, annualInfo.planTier)
        val annualDays = (annualInfo.expiresAt!! - fixedNow) / dayMs
        assertTrue("Expected ~365 days for 12 months, got $annualDays", annualDays in 364L..367L)
    }

    private suspend fun seedCachedPlan(
        code: String,
        label: String,
        durationMinutes: Long,
        activatedAt: Long,
        expiresAt: Long
    ) {
        db.subscriptionCodeDao().upsertCode(
            SubscriptionCodeEntity(
                code = code,
                label = label,
                durationMinutes = durationMinutes,
                isLifetime = false,
                isSubscribed = true,
                isActive = true,
                isTrial = false,
                maxContacts = 1000,
                usedContacts = 5,
                enforceIpLock = false,
                preventDuplicatePerDevice = true,
                boundUserId = UserIdentityManager.getStableUserId(context),
                boundAndroidId = "",
                boundIpAddress = "",
                boundDeviceModel = "",
                activatedAt = activatedAt,
                expiresAt = expiresAt,
                sourceType = "SERVER_API"
            )
        )
        db.settingDao().insertSetting(SettingEntity("active_subscription_code", code))
    }

    @Test
    fun `upgrading cached one month plan to three months updates countdown to ~90 days`() = runTest {
        val oldStart = fixedNow - 20L * dayMs
        val oldEnd = fixedNow + 10L * dayMs
        seedCachedPlan(
            code = "UPGRADE-1-TO-3",
            label = "باقة شهر واحد",
            durationMinutes = 43_200L,
            activatedAt = oldStart,
            expiresAt = oldEnd
        )
        val stableUid = UserIdentityManager.getStableUserId(context)
        val repo = SubscriptionRepository(
            db = db,
            timeProvider = fixedTime,
            apiServiceOverride = fakeApi(
                activateHandler = { req ->
                    SubscriptionApiResponse(
                        valid = true,
                        isSubscribed = true,
                        isActive = true,
                        code = req.code,
                        durationMonths = 3,
                        boundUserId = stableUid
                    )
                },
                verifyHandler = { req ->
                    SubscriptionApiResponse(
                        valid = true,
                        isSubscribed = true,
                        isActive = true,
                        code = req.code,
                        planLabel = "باقة 3 أشهر",
                        durationMonths = 3,
                        durationDays = 30,
                        durationMinutes = 43_200L,
                        activatedAt = oldStart,
                        expiresAt = oldEnd,
                        boundUserId = stableUid
                    )
                }
            )
        )

        // 1. Upgrade via activate without dates
        val actRes = repo.activateSubscriptionCode(context, "UPGRADE-1-TO-3")
        assertTrue(actRes is ActivationResult.Success)
        val info = (actRes as ActivationResult.Success).info
        val remainingDays = (info.expiresAt!! - fixedNow) / dayMs
        assertTrue("Expected ~90 days after 1m->3m upgrade, got $remainingDays", remainingDays in 88L..93L)
        assertEquals("باقة 3 أشهر", info.label)

        // 2. Subsequent verify still returning stale old 30d dates MUST NOT shrink countdown back down
        val verifyRes = repo.verifyCurrentSession(context)
        assertTrue(verifyRes.isAllowed)
        val afterVerifyDays = (verifyRes.activeInfo!!.expiresAt!! - fixedNow) / dayMs
        assertTrue("Expected ~90 days kept after stale verify, got $afterVerifyDays", afterVerifyDays in 88L..93L)
    }

    @Test
    fun `upgrading cached one month plan to three months with stale 30d dates resets countdown to ~90 days`() = runTest {
        val oldStart = fixedNow - 25L * dayMs
        val oldEnd = fixedNow + 5L * dayMs
        seedCachedPlan(
            code = "UPGRADE-1-TO-3-STALE",
            label = "باقة شهر واحد",
            durationMinutes = 43_200L,
            activatedAt = oldStart,
            expiresAt = oldEnd
        )
        val stableUid = UserIdentityManager.getStableUserId(context)
        val repo = SubscriptionRepository(
            db = db,
            timeProvider = fixedTime,
            apiServiceOverride = fakeApi(
                activateHandler = { SubscriptionApiResponse(valid = true) },
                verifyHandler = { req ->
                    SubscriptionApiResponse(
                        valid = true,
                        isSubscribed = true,
                        isActive = true,
                        code = req.code,
                        planLabel = "باقة 3 أشهر",
                        durationMonths = 3,
                        activatedAt = oldStart,
                        expiresAt = oldEnd,
                        boundUserId = stableUid
                    )
                }
            )
        )

        val verifyRes = repo.verifyCurrentSession(context)
        assertTrue(verifyRes.isAllowed)
        val info = verifyRes.activeInfo!!
        val remainingDays = (info.expiresAt!! - fixedNow) / dayMs
        assertTrue("Expected ~90 days when stale old dates match previous 1m plan, got $remainingDays", remainingDays in 88L..93L)
        assertEquals("باقة 3 أشهر", info.label)
        val profile = db.userDeviceProfileDao().findByCurrentOrOriginalUserId(stableUid)
        if (profile != null) {
            assertEquals(info.expiresAt, profile.subscriptionExpiresAt)
        }
    }

    @Test
    fun `upgrading cached one month plan to six and twelve months updates countdown accurately`() = runTest {
        val oldStart = fixedNow - 10L * dayMs
        val oldEnd = fixedNow + 20L * dayMs
        val stableUid = UserIdentityManager.getStableUserId(context)

        seedCachedPlan(
            code = "UPGRADE-1-TO-6",
            label = "باقة شهر واحد",
            durationMinutes = 43_200L,
            activatedAt = oldStart,
            expiresAt = oldEnd
        )
        val repo6 = SubscriptionRepository(
            db = db,
            timeProvider = fixedTime,
            apiServiceOverride = fakeApi(
                activateHandler = { req ->
                    SubscriptionApiResponse(
                        valid = true,
                        isSubscribed = true,
                        isActive = true,
                        code = req.code,
                        planLabel = "نصف سنوي",
                        activatedAt = oldStart,
                        expiresAt = oldEnd,
                        boundUserId = stableUid
                    )
                }
            )
        )
        val res6 = repo6.activateSubscriptionCode(context, "UPGRADE-1-TO-6")
        assertTrue(res6 is ActivationResult.Success)
        val days6 = ((res6 as ActivationResult.Success).info.expiresAt!! - fixedNow) / dayMs
        assertTrue("Expected ~181-184 days for 1m->6m upgrade, got $days6", days6 in 178L..186L)

        seedCachedPlan(
            code = "UPGRADE-1-TO-12",
            label = "باقة شهر واحد",
            durationMinutes = 43_200L,
            activatedAt = oldStart,
            expiresAt = oldEnd
        )
        val repo12 = SubscriptionRepository(
            db = db,
            timeProvider = fixedTime,
            apiServiceOverride = fakeApi(
                activateHandler = { req ->
                    SubscriptionApiResponse(
                        valid = true,
                        isSubscribed = true,
                        isActive = true,
                        code = req.code,
                        planLabel = "باقة 12 شهر",
                        durationMonths = 12,
                        activatedAt = oldStart,
                        expiresAt = oldEnd,
                        boundUserId = stableUid
                    )
                }
            )
        )
        val res12 = repo12.activateSubscriptionCode(context, "UPGRADE-1-TO-12")
        assertTrue(res12 is ActivationResult.Success)
        val info12 = (res12 as ActivationResult.Success).info
        assertEquals(SubscriptionPlanTier.TWELVE_MONTHS, info12.planTier)
        val days12 = (info12.expiresAt!! - fixedNow) / dayMs
        assertTrue("Expected ~365 days for 1m->12m upgrade with 'باقة 12 شهر', got $days12", days12 in 364L..367L)
    }

    @Test
    fun `upgrading cached three month plan to six months and downgrading to one month updates countdown`() = runTest {
        val oldStart = fixedNow - 15L * dayMs
        val oldEnd = fixedNow + 75L * dayMs
        val stableUid = UserIdentityManager.getStableUserId(context)

        seedCachedPlan(
            code = "PLAN-3-TO-6-TO-1",
            label = "باقة 3 أشهر",
            durationMinutes = 129_600L,
            activatedAt = oldStart,
            expiresAt = oldEnd
        )
        var targetMonths = 6
        var targetLabel = "نصف سنوي"
        val repo = SubscriptionRepository(
            db = db,
            timeProvider = fixedTime,
            apiServiceOverride = fakeApi(
                activateHandler = { req ->
                    SubscriptionApiResponse(
                        valid = true,
                        isSubscribed = true,
                        isActive = true,
                        code = req.code,
                        planLabel = targetLabel,
                        durationMonths = targetMonths,
                        boundUserId = stableUid
                    )
                }
            )
        )

        val res6 = repo.activateSubscriptionCode(context, "PLAN-3-TO-6-TO-1")
        assertTrue(res6 is ActivationResult.Success)
        val days6 = ((res6 as ActivationResult.Success).info.expiresAt!! - fixedNow) / dayMs
        assertTrue("Expected ~181-184 days after 3m->6m upgrade, got $days6", days6 in 178L..186L)

        targetMonths = 1
        targetLabel = "باقة شهر واحد"
        val res1 = repo.activateSubscriptionCode(context, "PLAN-3-TO-6-TO-1")
        assertTrue(res1 is ActivationResult.Success)
        val days1 = ((res1 as ActivationResult.Success).info.expiresAt!! - fixedNow) / dayMs
        assertTrue("Expected ~28-31 days after 6m->1m downgrade, got $days1", days1 in 28L..32L)
    }

    @Test
    fun `partially elapsed valid three month plan keeps real remaining days`() = runTest {
        val start60Ago = fixedNow - 60L * dayMs
        val end30Left = fixedNow + 30L * dayMs
        val stableUid = UserIdentityManager.getStableUserId(context)
        seedCachedPlan(
            code = "VALID-3M-ELAPSED",
            label = "باقة 3 أشهر",
            durationMinutes = 129_600L,
            activatedAt = start60Ago,
            expiresAt = end30Left
        )
        val repo = SubscriptionRepository(
            db = db,
            timeProvider = fixedTime,
            apiServiceOverride = fakeApi(
                activateHandler = { SubscriptionApiResponse(valid = true) },
                verifyHandler = { req ->
                    SubscriptionApiResponse(
                        valid = true,
                        isSubscribed = true,
                        isActive = true,
                        code = req.code,
                        planLabel = "باقة 3 أشهر",
                        durationMonths = 3,
                        activatedAt = start60Ago,
                        expiresAt = end30Left,
                        boundUserId = stableUid
                    )
                }
            )
        )

        val verifyRes = repo.verifyCurrentSession(context)
        assertTrue(verifyRes.isAllowed)
        val remainingDays = (verifyRes.activeInfo!!.expiresAt!! - fixedNow) / dayMs
        assertEquals(30L, remainingDays)
    }

    @Test
    fun `four month plan with stale isMonthly flag durationMonths 1 and missing activatedAt updates countdown to ~120 days`() = runTest {
        val oldStart = fixedNow - 12L * dayMs
        val oldEnd = fixedNow + 18L * dayMs
        val stableUid = UserIdentityManager.getStableUserId(context)
        seedCachedPlan(
            code = "STUCK-4M-FROM-1M",
            label = "باقة 4 أشهر",
            durationMinutes = 43_200L, // old 1-month duration still stuck
            activatedAt = oldStart,
            expiresAt = oldEnd // old 1-month expiry still stuck
        )

        val repo = SubscriptionRepository(
            db = db,
            timeProvider = fixedTime,
            apiServiceOverride = fakeApi(
                activateHandler = { SubscriptionApiResponse(valid = true) },
                verifyHandler = { req ->
                    SubscriptionApiResponse(
                        valid = true,
                        isSubscribed = true,
                        isActive = true,
                        code = req.code,
                        planLabel = "باقة 4 أشهر",
                        durationMonths = 1, // stale numeric 1
                        isMonthly = true,   // stale monthly flag
                        expiresAt = oldEnd, // stale old 1-month end with no activatedAt
                        boundUserId = stableUid
                    )
                }
            )
        )

        // 1. Even BEFORE online verify, quick local read heals the stuck 4-month row
        val quick = repo.checkLocalAccessQuick(context).activeInfo
        assertNotNull(quick)
        val quickDays = (quick!!.expiresAt!! - fixedNow) / dayMs
        assertTrue("Expected quick local 4-month countdown ~108-124 days (not 18), got $quickDays", quickDays in 105L..124L)

        // 2. Online verify with stale isMonthly=true, durationMonths=1, missing activatedAt, oldEnd -> updates to full ~4 months!
        val verifyRes = repo.verifyCurrentSession(context)
        assertTrue(verifyRes.isAllowed)
        val info = verifyRes.activeInfo!!
        val remainingDays = (info.expiresAt!! - fixedNow) / dayMs
        assertTrue("Expected ~118-124 days for 4-month plan, got $remainingDays", remainingDays in 118L..124L)
        assertEquals("باقة 4 أشهر", info.label)
        val stored = db.subscriptionCodeDao().getCode("STUCK-4M-FROM-1M")!!
        assertTrue("Expected stored durationMinutes near 4 months, got ${stored.durationMinutes}", stored.durationMinutes in 165_000L..185_000L)
    }

    @Test
    fun `four month upgrade with stale remainingSeconds and old activatedAt rejects stale remaining time`() = runTest {
        val oldStart = fixedNow - 15L * dayMs
        val oldEnd = fixedNow + 15L * dayMs
        val stableUid = UserIdentityManager.getStableUserId(context)
        seedCachedPlan(
            code = "UPGRADE-1-TO-4-REM",
            label = "باقة شهر واحد",
            durationMinutes = 43_200L,
            activatedAt = oldStart,
            expiresAt = oldEnd
        )

        val repo = SubscriptionRepository(
            db = db,
            timeProvider = fixedTime,
            apiServiceOverride = fakeApi(
                activateHandler = { SubscriptionApiResponse(valid = true) },
                verifyHandler = { req ->
                    SubscriptionApiResponse(
                        valid = true,
                        isSubscribed = true,
                        isActive = true,
                        code = req.code,
                        planLabel = "أربعة أشهر",
                        durationMonths = 4,
                        activatedAt = oldStart,
                        remainingSeconds = 15L * 86_400L, // stale 1-month remaining time
                        boundUserId = stableUid
                    )
                }
            )
        )

        val verifyRes = repo.verifyCurrentSession(context)
        assertTrue(verifyRes.isAllowed)
        val remainingDays = (verifyRes.activeInfo!!.expiresAt!! - fixedNow) / dayMs
        assertTrue("Expected ~105-124 days (not stale 15 days), got $remainingDays", remainingDays in 105L..124L)
    }

    @Test
    fun `manual refresh updates 1m plan to 4m even when server leaves stale monthly label and 30d dates`() = runTest {
        val oldStart = fixedNow - 12L * dayMs
        val oldEnd = fixedNow + 18L * dayMs
        val stableUid = UserIdentityManager.getStableUserId(context)
        seedCachedPlan(
            code = "MANUAL-STALE-LABEL-4M",
            label = "باقة شهر واحد",
            durationMinutes = 43_200L,
            activatedAt = oldStart,
            expiresAt = oldEnd
        )

        val repo = SubscriptionRepository(
            db = db,
            timeProvider = fixedTime,
            apiServiceOverride = fakeApi(
                activateHandler = { SubscriptionApiResponse(valid = true) },
                verifyHandler = { req ->
                    SubscriptionApiResponse(
                        valid = true,
                        isSubscribed = true,
                        isActive = true,
                        code = req.code,
                        planLabel = "اشتراك شهري", // stale monthly label left by dashboard
                        durationMonths = 4, // updated numeric duration
                        activatedAt = oldStart,
                        expiresAt = oldEnd, // stale 30d dates
                        boundUserId = stableUid
                    )
                }
            )
        )

        val verifyRes = repo.verifyCurrentSession(context)
        assertTrue(verifyRes.isAllowed)
        val info = verifyRes.activeInfo!!
        assertEquals("باقة 4 أشهر", info.label)
        val remainingDays = (info.expiresAt!! - fixedNow) / dayMs
        assertTrue("Expected ~118-124 days (not stale 18 days), got $remainingDays", remainingDays in 118L..124L)
        val stored = db.subscriptionCodeDao().getCode("MANUAL-STALE-LABEL-4M")!!
        assertEquals("باقة 4 أشهر", stored.label)
    }

    @Test
    fun `manual refresh switches to new active 4m code returned by connect endpoint`() = runTest {
        val oldStart = fixedNow - 20L * dayMs
        val oldEnd = fixedNow + 10L * dayMs
        val stableUid = UserIdentityManager.getStableUserId(context)
        seedCachedPlan(
            code = "OLD-CODE-1M",
            label = "باقة شهر واحد",
            durationMinutes = 43_200L,
            activatedAt = oldStart,
            expiresAt = oldEnd
        )

        val verifiedCodes = mutableListOf<String>()
        val repo = SubscriptionRepository(
            db = db,
            timeProvider = fixedTime,
            apiServiceOverride = fakeApi(
                connectHandler = {
                    SubscriptionApiResponse(
                        valid = true,
                        isSubscribed = true,
                        isActive = true,
                        code = "NEW-CODE-4M",
                        planLabel = "باقة 4 أشهر",
                        durationMonths = 4,
                        activatedAt = fixedNow,
                        expiresAt = fixedNow + 120L * dayMs,
                        boundUserId = stableUid
                    )
                },
                activateHandler = { SubscriptionApiResponse(valid = true) },
                verifyHandler = { req ->
                    verifiedCodes += req.code
                    SubscriptionApiResponse(
                        valid = true,
                        isSubscribed = true,
                        isActive = true,
                        code = req.code,
                        planLabel = if (req.code == "NEW-CODE-4M") "باقة 4 أشهر" else "باقة شهر واحد",
                        durationMonths = if (req.code == "NEW-CODE-4M") 4 else 1,
                        activatedAt = if (req.code == "NEW-CODE-4M") fixedNow else oldStart,
                        expiresAt = if (req.code == "NEW-CODE-4M") fixedNow + 120L * dayMs else oldEnd,
                        boundUserId = stableUid
                    )
                }
            )
        )

        val verifyRes = repo.verifyCurrentSession(context)
        assertTrue(verifyRes.isAllowed)
        assertEquals(listOf("NEW-CODE-4M"), verifiedCodes)
        val info = verifyRes.activeInfo!!
        assertEquals("NEW-CODE-4M", info.code)
        assertEquals("باقة 4 أشهر", info.label)
        val remainingDays = (info.expiresAt!! - fixedNow) / dayMs
        assertTrue("Expected ~118-124 days for new code, got $remainingDays", remainingDays in 118L..124L)
        assertNull("Old subscription code should be deleted", db.subscriptionCodeDao().getCode("OLD-CODE-1M"))
        assertNotNull("New subscription code should be stored", db.subscriptionCodeDao().getCode("NEW-CODE-4M"))
        assertEquals("NEW-CODE-4M", db.userDeviceProfileDao().findByCurrentOrOriginalUserId(stableUid)?.activeCode)
    }

    @Test
    fun `manual refresh applies updated 4m plan from connect when verify still returns stale 1m payload`() = runTest {
        val oldStart = fixedNow - 15L * dayMs
        val oldEnd = fixedNow + 15L * dayMs
        val stableUid = UserIdentityManager.getStableUserId(context)
        seedCachedPlan(
            code = "CONNECT-FRESH-4M",
            label = "باقة شهر واحد",
            durationMinutes = 43_200L,
            activatedAt = oldStart,
            expiresAt = oldEnd
        )

        val repo = SubscriptionRepository(
            db = db,
            timeProvider = fixedTime,
            apiServiceOverride = fakeApi(
                connectHandler = {
                    SubscriptionApiResponse(
                        valid = true,
                        isSubscribed = true,
                        isActive = true,
                        code = "CONNECT-FRESH-4M",
                        planLabel = "باقة 4 أشهر",
                        durationMonths = 4,
                        activatedAt = fixedNow,
                        expiresAt = fixedNow + 122L * dayMs,
                        boundUserId = stableUid
                    )
                },
                activateHandler = { SubscriptionApiResponse(valid = true) },
                verifyHandler = { req ->
                    SubscriptionApiResponse(
                        valid = true,
                        isSubscribed = true,
                        isActive = true,
                        code = req.code,
                        planLabel = "باقة شهر واحد",
                        durationMonths = 1,
                        activatedAt = oldStart,
                        expiresAt = oldEnd,
                        boundUserId = stableUid
                    )
                }
            )
        )

        val verifyRes = repo.verifyCurrentSession(context)
        assertTrue(verifyRes.isAllowed)
        val info = verifyRes.activeInfo!!
        assertEquals("باقة 4 أشهر", info.label)
        val remainingDays = (info.expiresAt!! - fixedNow) / dayMs
        assertTrue("Expected ~120-124 days from fresh /connect payload, got $remainingDays", remainingDays in 120L..124L)
    }

    @Test
    fun `verify returning new_code deletes old code and relies strictly on new code duration`() = runTest {
        val oldStart = fixedNow - 18L * dayMs
        val oldEnd = fixedNow + 12L * dayMs
        val stableUid = UserIdentityManager.getStableUserId(context)
        seedCachedPlan(
            code = "OLD-ECHO-1M",
            label = "باقة شهر واحد",
            durationMinutes = 43_200L,
            activatedAt = oldStart,
            expiresAt = oldEnd
        )

        val repo = SubscriptionRepository(
            db = db,
            timeProvider = fixedTime,
            apiServiceOverride = fakeApi(
                activateHandler = { SubscriptionApiResponse(valid = true) },
                verifyHandler = { req ->
                    SubscriptionApiResponse(
                        valid = true,
                        isSubscribed = true,
                        isActive = true,
                        code = req.code, // echoed old code
                        activeCode = "NEW-PLAN-4M", // replacement code from server (active_code / mapped new_code)
                        planLabel = "باقة 4 أشهر",
                        durationMonths = 4,
                        boundUserId = stableUid
                    )
                }
            )
        )

        val verifyRes = repo.verifyCurrentSession(context)
        assertTrue(verifyRes.isAllowed)
        val info = verifyRes.activeInfo!!
        assertEquals("NEW-PLAN-4M", info.code)
        assertEquals("باقة 4 أشهر", info.label)
        val remainingDays = (info.expiresAt!! - fixedNow) / dayMs
        assertTrue("Expected ~118-124 days from new code, got $remainingDays", remainingDays in 118L..124L)
        assertNull("Old echoed code must be deleted", db.subscriptionCodeDao().getCode("OLD-ECHO-1M"))
        assertNotNull("New replacement code must exist", db.subscriptionCodeDao().getCode("NEW-PLAN-4M"))
        assertEquals("NEW-PLAN-4M", db.userDeviceProfileDao().findByCurrentOrOriginalUserId(stableUid)?.activeCode)

        // Verify raw JSON key "new_code" / "replacement_code" / "updated_code" maps ahead of echoed "code"
        val parsedNewCode = SubscriptionApiResponse.parseErrorPayload("""{"code":"OLD-ECHO-1M","new_code":"JSON-NEW-4M","duration_months":4}""")
        assertEquals("JSON-NEW-4M", parsedNewCode?.resolvedCode())
        val parsedNested = SubscriptionApiResponse.parseErrorPayload("""{"code":"OLD-ECHO-1M","data":{"replacement_code":"NESTED-NEW-6M"}}""")?.unwrapped()
        assertEquals("NESTED-NEW-6M", parsedNested?.resolvedCode())
    }

    @Test
    fun `activating new code for new plan deletes old code and ignores old expiry`() = runTest {
        val oldStart = fixedNow - 10L * dayMs
        val oldEnd = fixedNow + 20L * dayMs
        val stableUid = UserIdentityManager.getStableUserId(context)
        seedCachedPlan(
            code = "ACT-OLD-1M",
            label = "باقة شهر واحد",
            durationMinutes = 43_200L,
            activatedAt = oldStart,
            expiresAt = oldEnd
        )

        val repo = SubscriptionRepository(
            db = db,
            timeProvider = fixedTime,
            apiServiceOverride = fakeApi(
                activateHandler = { req ->
                    SubscriptionApiResponse(
                        valid = true,
                        isSubscribed = true,
                        isActive = true,
                        code = req.code,
                        planLabel = "باقة 3 أشهر",
                        durationMonths = 3,
                        boundUserId = stableUid
                    )
                }
            )
        )

        val res = repo.activateSubscriptionCode(context, "ACT-NEW-3M")
        assertTrue(res is ActivationResult.Success)
        val info = (res as ActivationResult.Success).info
        assertEquals("ACT-NEW-3M", info.code)
        assertEquals("باقة 3 أشهر", info.label)
        val remainingDays = (info.expiresAt!! - fixedNow) / dayMs
        assertTrue("Expected ~88-93 days for new 3m code, got $remainingDays", remainingDays in 88L..93L)
        assertNull("Old code must be deleted on new code activation", db.subscriptionCodeDao().getCode("ACT-OLD-1M"))
        assertNotNull("New activated code must exist", db.subscriptionCodeDao().getCode("ACT-NEW-3M"))
        assertEquals("ACT-NEW-3M", db.userDeviceProfileDao().findByCurrentOrOriginalUserId(stableUid)?.activeCode)
    }
}
