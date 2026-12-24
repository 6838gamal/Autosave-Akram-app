package gamalsolutions.gamalprojects.autosavecontactscrm

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import gamalsolutions.gamalprojects.autosavecontactscrm.database.AppDatabase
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
import kotlinx.coroutines.test.runTest
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import retrofit2.Response

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class UserIdRegenerationTest {

    private lateinit var context: Context
    private lateinit var db: AppDatabase

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        UserIdentityManager.clearRecoveredUserId(context)
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() {
        UserIdentityManager.clearRecoveredUserId(context)
        db.close()
    }

    @Test
    fun regenerateUserId_createsDistinctPersistedUsrId_withoutChangingStableId() {
        val stableBefore = UserIdentityManager.getStableUserId(context)
        val initialActive = UserIdentityManager.getActiveUserId(context)
        assertEquals(stableBefore, initialActive)

        val generated = UserIdentityManager.regenerateUserId(context)
        assertTrue("Expected USR-XXXXXXXXXX format, got: $generated", Regex("^USR-[0-9A-F]{10}$").matches(generated))
        assertNotEquals(initialActive, generated)
        assertEquals(generated, UserIdentityManager.getActiveUserId(context))
        assertEquals(stableBefore, UserIdentityManager.getStableUserId(context))
    }

    @Test
    fun isUserIdExplicitlyDeletedOrMissing_distinguishesUserDeletedFromEmailLookupErrors() {
        assertTrue(SubscriptionApiResponse(status = "user_not_found").isUserIdExplicitlyDeletedOrMissing())
        assertTrue(SubscriptionApiResponse(status = "user_deleted").isUserIdExplicitlyDeletedOrMissing())
        assertTrue(SubscriptionApiResponse(accountExists = false).isUserIdExplicitlyDeletedOrMissing())
        assertTrue(SubscriptionApiResponse(error = "المعرف غير موجود في قاعدة البيانات").isUserIdExplicitlyDeletedOrMissing())

        assertFalse(SubscriptionApiResponse(status = "email_not_found").isUserIdExplicitlyDeletedOrMissing())
        assertFalse(SubscriptionApiResponse(status = "phone_not_found").isUserIdExplicitlyDeletedOrMissing())
        assertFalse(SubscriptionApiResponse(status = "invalid_code", message = "الكود غير موجود").isUserIdExplicitlyDeletedOrMissing())
    }

    @Test
    fun verifyCurrentSession_regeneratesAndRetriesOnce_whenServerReportsUserDeletedInDb() = runTest {
        val originalId = UserIdentityManager.getActiveUserId(context)
        val seenUserIds = mutableListOf<String>()

        val api = object : SubscriptionApiService {
            override suspend fun connectAndSyncUser(
                authorization: String?,
                apiKey: String?,
                request: SubscriptionConnectRequest
            ): Response<SubscriptionApiResponse> {
                seenUserIds.add(request.userId)
                return if (seenUserIds.size == 1) {
                    val body = """{"account_exists":false,"status":"user_not_found","message":"user not found"}"""
                        .toResponseBody("application/json".toMediaTypeOrNull())
                    Response.error(404, body)
                } else {
                    Response.success(
                        SubscriptionApiResponse(
                            success = true,
                            valid = true,
                            status = "free",
                            freeContactsLimit = 100,
                            freeContactsUsed = 0
                        )
                    )
                }
            }

            override suspend fun activateCode(authorization: String?, apiKey: String?, request: SubscriptionActivateRequest) =
                Response.success(SubscriptionApiResponse(valid = false))
            override suspend fun verifySession(authorization: String?, apiKey: String?, request: SubscriptionVerifyRequest) =
                Response.success(SubscriptionApiResponse(valid = false))
            override suspend fun reportUsage(authorization: String?, apiKey: String?, request: SubscriptionUsageRequest) =
                Response.success(SubscriptionApiResponse(valid = true))
            override suspend fun submitReviewRequest(authorization: String?, apiKey: String?, request: SubscriptionReviewRequest) =
                Response.success(SubscriptionApiResponse(valid = true))
            override suspend fun syncClients(authorization: String?, apiKey: String?, request: ClientSyncBatchRequest) =
                Response.success(SubscriptionApiResponse(valid = true))
            override suspend fun recoverIdentity(authorization: String?, apiKey: String?, request: RecoverIdentityRequest) =
                Response.success(RecoverIdentityResponse(found = false))
            override suspend fun confirmRecoverIdentity(authorization: String?, apiKey: String?, request: ConfirmRecoverIdentityRequest) =
                Response.success(ConfirmRecoverIdentityResponse(success = false))
        }

        val repo = SubscriptionRepository(db, apiServiceOverride = api)
        val outcome = repo.verifyCurrentSession(context)

        assertTrue(outcome.dbStatus is DbConnectionStatus.Connected)
        assertTrue(outcome.isAllowed)
        assertEquals(2, seenUserIds.size)
        assertEquals(originalId, seenUserIds[0])
        val newId = seenUserIds[1]
        assertNotEquals(originalId, newId)
        assertTrue(Regex("^USR-[0-9A-F]{10}$").matches(newId))
        assertEquals(newId, UserIdentityManager.getActiveUserId(context))

        val logs = db.subscriptionAuditLogDao().getRecentLogsSync()
        assertTrue(logs.any { it.eventType == "USER_ID_REGENERATED" && it.userId == newId })
    }

    @Test
    fun verifyCurrentSession_doesNotRegenerateUserId_onBareHttp404() = runTest {
        val originalId = UserIdentityManager.getActiveUserId(context)
        val seenUserIds = mutableListOf<String>()

        val api = object : SubscriptionApiService {
            override suspend fun connectAndSyncUser(
                authorization: String?,
                apiKey: String?,
                request: SubscriptionConnectRequest
            ): Response<SubscriptionApiResponse> {
                seenUserIds.add(request.userId)
                return Response.error(404, "".toResponseBody("application/json".toMediaTypeOrNull()))
            }

            override suspend fun activateCode(authorization: String?, apiKey: String?, request: SubscriptionActivateRequest) =
                Response.success(SubscriptionApiResponse(valid = false))
            override suspend fun verifySession(authorization: String?, apiKey: String?, request: SubscriptionVerifyRequest) =
                Response.success(SubscriptionApiResponse(valid = false))
            override suspend fun reportUsage(authorization: String?, apiKey: String?, request: SubscriptionUsageRequest) =
                Response.success(SubscriptionApiResponse(valid = true))
            override suspend fun submitReviewRequest(authorization: String?, apiKey: String?, request: SubscriptionReviewRequest) =
                Response.success(SubscriptionApiResponse(valid = true))
            override suspend fun syncClients(authorization: String?, apiKey: String?, request: ClientSyncBatchRequest) =
                Response.success(SubscriptionApiResponse(valid = true))
            override suspend fun recoverIdentity(authorization: String?, apiKey: String?, request: RecoverIdentityRequest) =
                Response.success(RecoverIdentityResponse(found = false))
            override suspend fun confirmRecoverIdentity(authorization: String?, apiKey: String?, request: ConfirmRecoverIdentityRequest) =
                Response.success(ConfirmRecoverIdentityResponse(success = false))
        }

        val repo = SubscriptionRepository(db, apiServiceOverride = api)
        val outcome = repo.verifyCurrentSession(context)

        assertTrue(outcome.dbStatus is DbConnectionStatus.Disconnected)
        assertEquals(1, seenUserIds.size)
        assertEquals(originalId, UserIdentityManager.getActiveUserId(context))
    }

    @Test
    fun verifyCurrentSession_keepsActiveSubscriptionAndUserId_whenConnectReturnsVerifiedFalseOrUserNotFound() = runTest {
        val now = System.currentTimeMillis()
        val expiresAt = now + 30L * 86_400_000L
        val originalId = UserIdentityManager.getActiveUserId(context)
        var connectMode = "VERIFIED_FALSE"

        val api = object : SubscriptionApiService {
            override suspend fun connectAndSyncUser(
                authorization: String?,
                apiKey: String?,
                request: SubscriptionConnectRequest
            ): Response<SubscriptionApiResponse> = when (connectMode) {
                "VERIFIED_FALSE" -> Response.success(
                    SubscriptionApiResponse(
                        success = true,
                        valid = true,
                        isSubscribed = true,
                        isActive = true,
                        code = "SUB-KEEP-1",
                        durationMonths = 1,
                        activatedAt = now - 60_000L,
                        expiresAt = expiresAt,
                        boundUserId = originalId,
                        verified = false,
                        isVerified = false
                    )
                )
                else -> {
                    val body = """{"account_exists":false,"status":"user_not_found","message":"user not found"}"""
                        .toResponseBody("application/json".toMediaTypeOrNull())
                    Response.error(404, body)
                }
            }

            override suspend fun activateCode(authorization: String?, apiKey: String?, request: SubscriptionActivateRequest) =
                Response.success(
                    SubscriptionApiResponse(
                        valid = true,
                        isSubscribed = true,
                        isActive = true,
                        code = request.code,
                        durationMonths = 1,
                        activatedAt = now,
                        expiresAt = expiresAt,
                        boundUserId = request.userId
                    )
                )

            override suspend fun verifySession(authorization: String?, apiKey: String?, request: SubscriptionVerifyRequest) =
                Response.success(
                    SubscriptionApiResponse(
                        valid = true,
                        isSubscribed = true,
                        isActive = true,
                        code = request.code,
                        durationMonths = 1,
                        activatedAt = now - 60_000L,
                        expiresAt = expiresAt,
                        boundUserId = originalId,
                        verified = false
                    )
                )

            override suspend fun reportUsage(authorization: String?, apiKey: String?, request: SubscriptionUsageRequest) =
                Response.success(SubscriptionApiResponse(valid = true))
            override suspend fun submitReviewRequest(authorization: String?, apiKey: String?, request: SubscriptionReviewRequest) =
                Response.success(SubscriptionApiResponse(valid = true))
            override suspend fun syncClients(authorization: String?, apiKey: String?, request: ClientSyncBatchRequest) =
                Response.success(SubscriptionApiResponse(valid = true))
            override suspend fun recoverIdentity(authorization: String?, apiKey: String?, request: RecoverIdentityRequest) =
                Response.success(RecoverIdentityResponse(found = false))
            override suspend fun confirmRecoverIdentity(authorization: String?, apiKey: String?, request: ConfirmRecoverIdentityRequest) =
                Response.success(ConfirmRecoverIdentityResponse(success = false))
        }

        val repo = SubscriptionRepository(db, apiServiceOverride = api)
        val activation = repo.activateSubscriptionCode(context, "SUB-KEEP-1", "keep@example.com", requireAccountBinding = true)
        assertTrue(activation is gamalsolutions.gamalprojects.autosavecontactscrm.repositories.ActivationResult.Success)

        // 1. Refresh when /connect & /verify return verified=false -> subscription & userId MUST stay intact
        connectMode = "VERIFIED_FALSE"
        val refresh1 = repo.verifyCurrentSession(context)
        assertTrue(refresh1.isAllowed)
        assertEquals("SUB-KEEP-1", refresh1.activeInfo?.code)
        assertEquals(originalId, UserIdentityManager.getActiveUserId(context))

        // 2. Refresh when /connect returns 404 user_not_found while /verify confirms active subscription -> MUST stay intact
        connectMode = "USER_NOT_FOUND"
        val refresh2 = repo.verifyCurrentSession(context)
        assertTrue(refresh2.isAllowed)
        assertEquals("SUB-KEEP-1", refresh2.activeInfo?.code)
        assertEquals(originalId, UserIdentityManager.getActiveUserId(context))
    }

    @Test
    fun activateSubscriptionCode_generatesRecoverySecretOnlyOnce_notOnSubsequentCodes() = runTest {
        val now = System.currentTimeMillis()
        val expiresAt = now + 30L * 86_400_000L

        val api = object : SubscriptionApiService {
            override suspend fun connectAndSyncUser(
                authorization: String?,
                apiKey: String?,
                request: SubscriptionConnectRequest
            ) = Response.success(
                SubscriptionApiResponse(
                    success = true,
                    valid = true,
                    email = request.email
                )
            )

            override suspend fun activateCode(authorization: String?, apiKey: String?, request: SubscriptionActivateRequest) =
                Response.success(
                    SubscriptionApiResponse(
                        valid = true,
                        isSubscribed = true,
                        isActive = true,
                        code = request.code,
                        durationMonths = 1,
                        activatedAt = now,
                        expiresAt = expiresAt,
                        boundUserId = request.userId,
                        email = request.email
                    )
                )

            override suspend fun verifySession(authorization: String?, apiKey: String?, request: SubscriptionVerifyRequest) =
                Response.success(SubscriptionApiResponse(valid = true, isSubscribed = true, isActive = true, code = request.code, expiresAt = expiresAt))
            override suspend fun reportUsage(authorization: String?, apiKey: String?, request: SubscriptionUsageRequest) =
                Response.success(SubscriptionApiResponse(valid = true))
            override suspend fun submitReviewRequest(authorization: String?, apiKey: String?, request: SubscriptionReviewRequest) =
                Response.success(SubscriptionApiResponse(valid = true))
            override suspend fun syncClients(authorization: String?, apiKey: String?, request: ClientSyncBatchRequest) =
                Response.success(SubscriptionApiResponse(valid = true))
            override suspend fun recoverIdentity(authorization: String?, apiKey: String?, request: RecoverIdentityRequest) =
                Response.success(RecoverIdentityResponse(found = false))
            override suspend fun confirmRecoverIdentity(authorization: String?, apiKey: String?, request: ConfirmRecoverIdentityRequest) =
                Response.success(ConfirmRecoverIdentityResponse(success = false))
        }

        val repo = SubscriptionRepository(db, apiServiceOverride = api)
        val first = repo.activateSubscriptionCode(context, "FIRST-CODE", "once@example.com", requireAccountBinding = true)
            as gamalsolutions.gamalprojects.autosavecontactscrm.repositories.ActivationResult.Success
        assertTrue(!first.generatedRecoverySecret.isNullOrBlank())
        val firstHash = db.userDeviceProfileDao().findByCurrentOrOriginalUserId(UserIdentityManager.getActiveUserId(context))?.recoverySecretHash
        assertTrue(!firstHash.isNullOrBlank())

        // Adding a second subscription code (with same email passed OR blank email) MUST NOT generate a new recovery secret
        val second = repo.activateSubscriptionCode(context, "SECOND-CODE", "once@example.com", requireAccountBinding = true)
            as gamalsolutions.gamalprojects.autosavecontactscrm.repositories.ActivationResult.Success
        assertEquals(null, second.generatedRecoverySecret)
        val secondHash = db.userDeviceProfileDao().findByCurrentOrOriginalUserId(UserIdentityManager.getActiveUserId(context))?.recoverySecretHash
        assertEquals(firstHash, secondHash)

        val third = repo.activateSubscriptionCode(context, "THIRD-CODE", "", requireAccountBinding = false)
            as gamalsolutions.gamalprojects.autosavecontactscrm.repositories.ActivationResult.Success
        assertEquals(null, third.generatedRecoverySecret)
        val thirdHash = db.userDeviceProfileDao().findByCurrentOrOriginalUserId(UserIdentityManager.getActiveUserId(context))?.recoverySecretHash
        assertEquals(firstHash, thirdHash)
    }

    @Test
    fun bindStartupRecoveryAccount_thenActivateCode_doesNotRegenerateRecoverySecret() = runTest {
        val now = System.currentTimeMillis()
        val expiresAt = now + 30L * 86_400_000L

        val api = object : SubscriptionApiService {
            override suspend fun connectAndSyncUser(
                authorization: String?,
                apiKey: String?,
                request: SubscriptionConnectRequest
            ) = Response.success(
                SubscriptionApiResponse(
                    success = true,
                    email = request.email
                )
            )

            override suspend fun activateCode(authorization: String?, apiKey: String?, request: SubscriptionActivateRequest) =
                Response.success(
                    SubscriptionApiResponse(
                        valid = true,
                        isSubscribed = true,
                        isActive = true,
                        code = request.code,
                        durationMonths = 1,
                        activatedAt = now,
                        expiresAt = expiresAt,
                        boundUserId = request.userId,
                        email = request.email
                    )
                )

            override suspend fun verifySession(authorization: String?, apiKey: String?, request: SubscriptionVerifyRequest) =
                Response.success(SubscriptionApiResponse(valid = true, isSubscribed = true, isActive = true, code = request.code, expiresAt = expiresAt))
            override suspend fun reportUsage(authorization: String?, apiKey: String?, request: SubscriptionUsageRequest) =
                Response.success(SubscriptionApiResponse(valid = true))
            override suspend fun submitReviewRequest(authorization: String?, apiKey: String?, request: SubscriptionReviewRequest) =
                Response.success(SubscriptionApiResponse(valid = true))
            override suspend fun syncClients(authorization: String?, apiKey: String?, request: ClientSyncBatchRequest) =
                Response.success(SubscriptionApiResponse(valid = true))
            override suspend fun recoverIdentity(authorization: String?, apiKey: String?, request: RecoverIdentityRequest) =
                Response.success(RecoverIdentityResponse(found = false))
            override suspend fun confirmRecoverIdentity(authorization: String?, apiKey: String?, request: ConfirmRecoverIdentityRequest) =
                Response.success(ConfirmRecoverIdentityResponse(success = false))
        }

        val repo = SubscriptionRepository(db, apiServiceOverride = api)
        val bound = repo.bindStartupRecoveryAccount(
            context = context,
            isEmailMode = true,
            emailInput = "first-email@example.com",
            countryCodeInput = "",
            phoneInput = ""
        ) as gamalsolutions.gamalprojects.autosavecontactscrm.repositories.StartupAccountBindingResult.Success
        assertTrue(!bound.generatedRecoverySecret.isNullOrBlank())
        val initialHash = db.userDeviceProfileDao().findByCurrentOrOriginalUserId(UserIdentityManager.getActiveUserId(context))?.recoverySecretHash
        assertTrue(!initialHash.isNullOrBlank())

        // Entering a subscription code afterwards MUST reuse the existing recovery hash and NOT generate a new secret
        val activated = repo.activateSubscriptionCode(context, "AFTER-EMAIL-CODE", "first-email@example.com", requireAccountBinding = true)
            as gamalsolutions.gamalprojects.autosavecontactscrm.repositories.ActivationResult.Success
        assertEquals(null, activated.generatedRecoverySecret)
        val afterHash = db.userDeviceProfileDao().findByCurrentOrOriginalUserId(UserIdentityManager.getActiveUserId(context))?.recoverySecretHash
        assertEquals(initialHash, afterHash)
    }
}
