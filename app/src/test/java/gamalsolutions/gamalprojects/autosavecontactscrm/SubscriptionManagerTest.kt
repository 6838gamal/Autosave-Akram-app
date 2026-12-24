package gamalsolutions.gamalprojects.autosavecontactscrm

import android.content.Context
import android.provider.Settings
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import gamalsolutions.gamalprojects.autosavecontactscrm.database.AppDatabase
import gamalsolutions.gamalprojects.autosavecontactscrm.database.Contact
import gamalsolutions.gamalprojects.autosavecontactscrm.database.SettingEntity
import gamalsolutions.gamalprojects.autosavecontactscrm.database.SubscriptionCodeEntity
import gamalsolutions.gamalprojects.autosavecontactscrm.managers.UserIdentityManager
import gamalsolutions.gamalprojects.autosavecontactscrm.managers.UserNetworkSnapshot
import gamalsolutions.gamalprojects.autosavecontactscrm.network.ClientSyncBatchRequest
import gamalsolutions.gamalprojects.autosavecontactscrm.network.ClientSyncItem
import gamalsolutions.gamalprojects.autosavecontactscrm.network.ConfirmRecoverIdentityRequest
import gamalsolutions.gamalprojects.autosavecontactscrm.network.ConfirmRecoverIdentityResponse
import gamalsolutions.gamalprojects.autosavecontactscrm.network.RecoverIdentityRequest
import gamalsolutions.gamalprojects.autosavecontactscrm.network.RecoverIdentityResponse
import gamalsolutions.gamalprojects.autosavecontactscrm.network.ServerEndpointConfig
import gamalsolutions.gamalprojects.autosavecontactscrm.network.SubscriptionActivateRequest
import gamalsolutions.gamalprojects.autosavecontactscrm.network.SubscriptionApiResponse
import gamalsolutions.gamalprojects.autosavecontactscrm.network.SubscriptionApiService
import gamalsolutions.gamalprojects.autosavecontactscrm.network.SubscriptionConnectRequest
import gamalsolutions.gamalprojects.autosavecontactscrm.network.SubscriptionReviewRequest
import gamalsolutions.gamalprojects.autosavecontactscrm.network.SubscriptionUsageRequest
import gamalsolutions.gamalprojects.autosavecontactscrm.network.SubscriptionVerifyRequest
import gamalsolutions.gamalprojects.autosavecontactscrm.repositories.ActivationResult
import gamalsolutions.gamalprojects.autosavecontactscrm.repositories.ContactsRepository
import gamalsolutions.gamalprojects.autosavecontactscrm.repositories.DbConnectionStatus
import gamalsolutions.gamalprojects.autosavecontactscrm.repositories.FreeAccessState
import gamalsolutions.gamalprojects.autosavecontactscrm.repositories.ReviewRequestResult
import gamalsolutions.gamalprojects.autosavecontactscrm.repositories.SubscriptionRepository
import kotlinx.coroutines.test.runTest
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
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
import retrofit2.Response
import java.io.IOException

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SubscriptionManagerTest {

    private lateinit var context: Context
    private lateinit var db: AppDatabase

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun teardown() {
        db.close()
    }

    @Test
    fun `DATABASE_URL parser handles server URL with mobile_api path or query and rejects postgres or placeholder`() {
        assertNull(ServerEndpointConfig.parse("MY_SERVER_URL"))
        assertNull(ServerEndpointConfig.parse("MY_POSTGRES_DATABASE_URL"))
        assertNull(ServerEndpointConfig.parse("https://api.example.com/"))
        assertNull(ServerEndpointConfig.parse("postgresql://crm_admin:pass@db.neon.tech:5432/crm"))
        assertNull(ServerEndpointConfig.parse(""))

        // Trailing key=value path format (e.g. Render dashboard URL)
        val pathAuth = ServerEndpointConfig.parse(
            "https://autosave-crm-gamal-tech-solutions.onrender.com/mobile_api=vale"
        )
        assertNotNull(pathAuth)
        assertEquals("https://autosave-crm-gamal-tech-solutions.onrender.com/", pathAuth!!.baseUrl)
        assertEquals("mobile_api", pathAuth.authParamName)
        assertEquals("vale", pathAuth.authToken)
        assertEquals(
            "vale",
            SubscriptionApiService.extractApiKey("https://autosave-crm-gamal-tech-solutions.onrender.com/mobile_api=vale")
        )

        // Query param format with optional prefix path
        val queryAuth = ServerEndpointConfig.parse(
            "https://autosave-crm-gamal-tech-solutions.onrender.com/v1?api_key=sec123"
        )
        assertNotNull(queryAuth)
        assertEquals("https://autosave-crm-gamal-tech-solutions.onrender.com/v1/", queryAuth!!.baseUrl)
        assertEquals("api_key", queryAuth.authParamName)
        assertEquals("sec123", queryAuth.authToken)

        // Root query param format
        val rootQuery = ServerEndpointConfig.parse(
            "https://autosave-crm-gamal-tech-solutions.onrender.com/?mobile_api=vale"
        )
        assertNotNull(rootQuery)
        assertEquals("https://autosave-crm-gamal-tech-solutions.onrender.com/", rootQuery!!.baseUrl)
        assertEquals("mobile_api", rootQuery.authParamName)
        assertEquals("vale", rootQuery.authToken)
    }

    @Test
    fun `offline or unconfigured server backend does not crash and prompts to contact owner`() = runTest {
        val offlineApi = object : SubscriptionApiService {
            override suspend fun connectAndSyncUser(
                authorization: String?,
                apiKey: String?,
                request: SubscriptionConnectRequest
            ): Response<SubscriptionApiResponse> {
                throw IOException("Connection refused - Server backend offline")
            }

            override suspend fun activateCode(
                authorization: String?,
                apiKey: String?,
                request: SubscriptionActivateRequest
            ): Response<SubscriptionApiResponse> {
                throw IOException("Connection refused - Server backend offline")
            }

            override suspend fun verifySession(
                authorization: String?,
                apiKey: String?,
                request: SubscriptionVerifyRequest
            ): Response<SubscriptionApiResponse> {
                throw IOException("Connection refused")
            }

            override suspend fun reportUsage(
                authorization: String?,
                apiKey: String?,
                request: SubscriptionUsageRequest
            ): Response<SubscriptionApiResponse> {
                throw IOException("Connection refused")
            }

            override suspend fun submitReviewRequest(
                authorization: String?,
                apiKey: String?,
                request: SubscriptionReviewRequest
            ): Response<SubscriptionApiResponse> {
                throw IOException("Connection refused")
            }

            override suspend fun syncClients(
                authorization: String?,
                apiKey: String?,
                request: ClientSyncBatchRequest
            ): Response<SubscriptionApiResponse> {
                throw IOException("Connection refused")
            }

            override suspend fun recoverIdentity(
                authorization: String?,
                apiKey: String?,
                request: RecoverIdentityRequest
            ): Response<RecoverIdentityResponse> {
                throw IOException("Connection refused")
            }

            override suspend fun confirmRecoverIdentity(
                authorization: String?,
                apiKey: String?,
                request: ConfirmRecoverIdentityRequest
            ): Response<ConfirmRecoverIdentityResponse> {
                throw IOException("Connection refused")
            }
        }

        val repo = SubscriptionRepository(db, apiServiceOverride = offlineApi)
        val result = repo.activateSubscriptionCode(context, "ANY-CODE")
        assertTrue(result is ActivationResult.Failure)
        val failure = result as ActivationResult.Failure
        assertTrue(failure.isConnectionError)
        assertTrue(failure.reason.contains("التواصل مع الإدارة"))
        assertFalse(failure.reason.contains("DATABASE_URL"))

        // App continues working when DB is offline (under 100 contacts)
        val verifyWhenOffline = repo.verifyCurrentSession(context)
        assertTrue(verifyWhenOffline.isAllowed)
        assertTrue(verifyWhenOffline.dbStatus is DbConnectionStatus.Disconnected)

        // Review request when offline also never crashes
        val reviewRes = repo.submitReviewRequest(context, "ANY-CODE")
        assertTrue(reviewRes is ReviewRequestResult.Failure)
        assertTrue((reviewRes as ReviewRequestResult.Failure).isConnectionError)
    }

    @Test
    fun `on app launch verifies postgres connection and sends user identity data`() = runTest {
        var receivedConnect: SubscriptionConnectRequest? = null
        var receivedReview: SubscriptionReviewRequest? = null

        val liveApi = object : SubscriptionApiService {
            override suspend fun connectAndSyncUser(
                authorization: String?,
                apiKey: String?,
                request: SubscriptionConnectRequest
            ): Response<SubscriptionApiResponse> {
                receivedConnect = request
                return Response.success(
                    SubscriptionApiResponse(valid = true, isSubscribed = false, isActive = true, status = "connected")
                )
            }

            override suspend fun activateCode(
                authorization: String?,
                apiKey: String?,
                request: SubscriptionActivateRequest
            ): Response<SubscriptionApiResponse> {
                return Response.success(SubscriptionApiResponse(valid = false, isSubscribed = false, isActive = false))
            }

            override suspend fun verifySession(
                authorization: String?,
                apiKey: String?,
                request: SubscriptionVerifyRequest
            ): Response<SubscriptionApiResponse> {
                return Response.success(SubscriptionApiResponse(valid = false))
            }

            override suspend fun reportUsage(
                authorization: String?,
                apiKey: String?,
                request: SubscriptionUsageRequest
            ): Response<SubscriptionApiResponse> {
                return Response.success(SubscriptionApiResponse(valid = true))
            }

            override suspend fun submitReviewRequest(
                authorization: String?,
                apiKey: String?,
                request: SubscriptionReviewRequest
            ): Response<SubscriptionApiResponse> {
                receivedReview = request
                return Response.success(
                    SubscriptionApiResponse(
                        valid = true,
                        status = "pending_review",
                        message = "تم إرسال طلب المراجعة بنجاح"
                    )
                )
            }

            override suspend fun syncClients(
                authorization: String?,
                apiKey: String?,
                request: ClientSyncBatchRequest
            ): Response<SubscriptionApiResponse> {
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

        val repo = SubscriptionRepository(db, apiServiceOverride = liveApi)
        val outcome = repo.verifyCurrentSession(context)

        assertTrue(outcome.isAllowed)
        assertTrue(outcome.dbStatus is DbConnectionStatus.Connected)
        assertNotNull(receivedConnect)
        assertEquals(UserIdentityManager.getStableUserId(context), receivedConnect!!.userId)
        assertTrue(receivedConnect!!.publicIp.isNotBlank())

        val reviewOutcome = repo.submitReviewRequest(context, "REQ-999")
        assertTrue(reviewOutcome is ReviewRequestResult.Success)
        assertNotNull(receivedReview)
        assertEquals("REQ-999", receivedReview!!.requestedCode)
    }

    @Test
    fun `unsubscribed or inactive status from postgres API keeps user locked`() = runTest {
        val inactiveApi = object : SubscriptionApiService {
            override suspend fun connectAndSyncUser(
                authorization: String?,
                apiKey: String?,
                request: SubscriptionConnectRequest
            ): Response<SubscriptionApiResponse> {
                return Response.success(SubscriptionApiResponse(valid = false, isSubscribed = false, isActive = false))
            }

            override suspend fun activateCode(
                authorization: String?,
                apiKey: String?,
                request: SubscriptionActivateRequest
            ): Response<SubscriptionApiResponse> {
                return Response.success(
                    SubscriptionApiResponse(
                        valid = true,
                        isSubscribed = true,
                        isActive = false,
                        message = "الاشتراك موقوف من لوحة التحكم"
                    )
                )
            }

            override suspend fun verifySession(
                authorization: String?,
                apiKey: String?,
                request: SubscriptionVerifyRequest
            ): Response<SubscriptionApiResponse> {
                return Response.success(
                    SubscriptionApiResponse(valid = false, isSubscribed = false, isActive = false)
                )
            }

            override suspend fun reportUsage(
                authorization: String?,
                apiKey: String?,
                request: SubscriptionUsageRequest
            ): Response<SubscriptionApiResponse> {
                return Response.success(SubscriptionApiResponse(valid = false))
            }

            override suspend fun submitReviewRequest(
                authorization: String?,
                apiKey: String?,
                request: SubscriptionReviewRequest
            ): Response<SubscriptionApiResponse> {
                return Response.success(SubscriptionApiResponse(valid = true))
            }

            override suspend fun syncClients(
                authorization: String?,
                apiKey: String?,
                request: ClientSyncBatchRequest
            ): Response<SubscriptionApiResponse> {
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

        val repo = SubscriptionRepository(db, apiServiceOverride = inactiveApi)
        val result = repo.activateSubscriptionCode(context, "PAUSED-CODE")
        assertTrue(result is ActivationResult.Failure)
        assertEquals("الاشتراك موقوف من لوحة التحكم", (result as ActivationResult.Failure).reason)
    }

    @Test
    fun `invalid or duplicate code rejected by postgres backend keeps user locked`() = runTest {
        val rejectingApi = object : SubscriptionApiService {
            override suspend fun connectAndSyncUser(
                authorization: String?,
                apiKey: String?,
                request: SubscriptionConnectRequest
            ): Response<SubscriptionApiResponse> {
                return Response.success(SubscriptionApiResponse(valid = false, isSubscribed = false, isActive = true))
            }

            override suspend fun activateCode(
                authorization: String?,
                apiKey: String?,
                request: SubscriptionActivateRequest
            ): Response<SubscriptionApiResponse> {
                val json = """{"valid":false,"status":"duplicate_device","message":"هذا الكود مستخدم مسبقاً على جهاز آخر"}"""
                return Response.error(403, json.toResponseBody("application/json".toMediaType()))
            }

            override suspend fun verifySession(
                authorization: String?,
                apiKey: String?,
                request: SubscriptionVerifyRequest
            ): Response<SubscriptionApiResponse> {
                return Response.success(SubscriptionApiResponse(valid = false, message = "غير صالح"))
            }

            override suspend fun reportUsage(
                authorization: String?,
                apiKey: String?,
                request: SubscriptionUsageRequest
            ): Response<SubscriptionApiResponse> {
                return Response.success(SubscriptionApiResponse(valid = false))
            }

            override suspend fun submitReviewRequest(
                authorization: String?,
                apiKey: String?,
                request: SubscriptionReviewRequest
            ): Response<SubscriptionApiResponse> {
                return Response.success(SubscriptionApiResponse(valid = true))
            }

            override suspend fun syncClients(
                authorization: String?,
                apiKey: String?,
                request: ClientSyncBatchRequest
            ): Response<SubscriptionApiResponse> {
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

        val repo = SubscriptionRepository(db, apiServiceOverride = rejectingApi)
        val result = repo.activateSubscriptionCode(context, "DUP-CODE")
        assertTrue(result is ActivationResult.Failure)
        val failure = result as ActivationResult.Failure
        assertFalse(failure.isConnectionError)
        assertEquals("هذا الكود مستخدم مسبقاً على جهاز آخر", failure.reason)

        val verify = repo.verifyCurrentSession(context)
        assertNull(verify.activeInfo)
    }

    @Test
    fun `valid code from postgres backend sends userId and IP and enforces maxContacts`() = runTest {
        var capturedRequest: SubscriptionActivateRequest? = null
        val futureExpiry = System.currentTimeMillis() + 30L * 24L * 60L * 60L * 1000L

        val workingApi = object : SubscriptionApiService {
            override suspend fun connectAndSyncUser(
                authorization: String?,
                apiKey: String?,
                request: SubscriptionConnectRequest
            ): Response<SubscriptionApiResponse> {
                return Response.success(SubscriptionApiResponse(valid = true, isSubscribed = true, isActive = true))
            }

            override suspend fun activateCode(
                authorization: String?,
                apiKey: String?,
                request: SubscriptionActivateRequest
            ): Response<SubscriptionApiResponse> {
                capturedRequest = request
                return Response.success(
                    SubscriptionApiResponse(
                        valid = true,
                        isSubscribed = true,
                        isActive = true,
                        isTrial = false,
                        status = "active",
                        message = "تم التفعيل",
                        code = request.code,
                        planLabel = "باقة مدفوعة",
                        durationMinutes = 43200L,
                        isLifetime = false,
                        maxContacts = 500,
                        usedContacts = 0,
                        expiresAt = futureExpiry,
                        boundUserId = request.userId,
                        boundIp = request.publicIp
                    )
                )
            }

            override suspend fun verifySession(
                authorization: String?,
                apiKey: String?,
                request: SubscriptionVerifyRequest
            ): Response<SubscriptionApiResponse> {
                return Response.success(
                    SubscriptionApiResponse(
                        valid = true,
                        isSubscribed = true,
                        isActive = true,
                        code = request.code,
                        planLabel = "باقة مدفوعة",
                        maxContacts = 500,
                        usedContacts = request.usedQuotaCount,
                        expiresAt = futureExpiry,
                        boundUserId = request.userId,
                        boundIp = request.publicIp
                    )
                )
            }

            override suspend fun reportUsage(
                authorization: String?,
                apiKey: String?,
                request: SubscriptionUsageRequest
            ): Response<SubscriptionApiResponse> {
                return Response.success(SubscriptionApiResponse(valid = true, isSubscribed = true, isActive = true))
            }

            override suspend fun submitReviewRequest(
                authorization: String?,
                apiKey: String?,
                request: SubscriptionReviewRequest
            ): Response<SubscriptionApiResponse> {
                return Response.success(SubscriptionApiResponse(valid = true))
            }

            override suspend fun syncClients(
                authorization: String?,
                apiKey: String?,
                request: ClientSyncBatchRequest
            ): Response<SubscriptionApiResponse> {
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

        val repo = SubscriptionRepository(db, apiServiceOverride = workingApi)
        val result = repo.activateSubscriptionCode(context, "GAMAL-VIP-30")
        assertTrue(result is ActivationResult.Success)
        assertNotNull(capturedRequest)
        assertEquals(UserIdentityManager.getStableUserId(context), capturedRequest!!.userId)
        assertTrue(capturedRequest!!.publicIp.isNotBlank())

        val verify = repo.verifyCurrentSession(context)
        assertNotNull(verify.activeInfo)
        assertEquals("GAMAL-VIP-30", verify.activeInfo!!.code)
        assertEquals(500, verify.activeInfo!!.maxContacts)
    }

    @Test
    fun `free access strictly allows up to 100 contacts with no demo trial bypass and unlocks with postgres code`() = runTest {
        val futureExpiry = System.currentTimeMillis() + 30L * 24L * 60L * 60L * 1000L
        var activeOnServer = false
        val mockApi = object : SubscriptionApiService {
            override suspend fun connectAndSyncUser(
                authorization: String?,
                apiKey: String?,
                request: SubscriptionConnectRequest
            ): Response<SubscriptionApiResponse> {
                return Response.success(
                    SubscriptionApiResponse(
                        valid = activeOnServer,
                        isSubscribed = activeOnServer,
                        isActive = activeOnServer
                    )
                )
            }

            override suspend fun activateCode(
                authorization: String?,
                apiKey: String?,
                request: SubscriptionActivateRequest
            ): Response<SubscriptionApiResponse> {
                if (request.code == "PAID-PRO-2026") {
                    activeOnServer = true
                    return Response.success(
                        SubscriptionApiResponse(
                            valid = true,
                            isSubscribed = true,
                            isActive = true,
                            status = "active",
                            code = request.code,
                            planLabel = "اشتراك مدفوع",
                            durationMinutes = 43200L,
                            maxContacts = 1000,
                            usedContacts = 0,
                            expiresAt = futureExpiry,
                            boundUserId = request.userId,
                            boundIp = request.publicIp
                        )
                    )
                }
                return Response.success(
                    SubscriptionApiResponse(valid = false, isSubscribed = false, isActive = false, message = "كود غير صالح")
                )
            }

            override suspend fun verifySession(
                authorization: String?,
                apiKey: String?,
                request: SubscriptionVerifyRequest
            ): Response<SubscriptionApiResponse> {
                return Response.success(
                    SubscriptionApiResponse(
                        valid = activeOnServer,
                        isSubscribed = activeOnServer,
                        isActive = activeOnServer,
                        code = request.code,
                        maxContacts = 1000,
                        usedContacts = request.usedQuotaCount,
                        expiresAt = futureExpiry,
                        boundUserId = request.userId,
                        boundIp = request.publicIp
                    )
                )
            }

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

        // Offline / unconfigured check: TRIAL-2026 has zero special demo bypass anymore
        val offlineRepo = SubscriptionRepository(db, apiServiceOverride = mockApi)
        val noDemoBypass = offlineRepo.activateSubscriptionCode(context, "TRIAL-2026")
        assertTrue(noDemoBypass is ActivationResult.Failure)

        val repo = SubscriptionRepository(db, apiServiceOverride = mockApi)

        // Fresh install: user is allowed directly into the app up to 100 contacts
        val initialVerify = repo.verifyCurrentSession(context)
        assertTrue(initialVerify.isAllowed)
        assertNull(initialVerify.activeInfo)
        assertFalse(initialVerify.freeAccessState.isExhausted)
        assertEquals(0, initialVerify.freeAccessState.usedContacts)

        // Save 99 contacts -> still allowed
        repeat(99) {
            assertTrue(repo.canSaveNewContact())
            assertTrue(repo.recordContactSaved(context))
        }
        assertTrue(repo.canSaveNewContact())
        assertTrue(repo.verifyCurrentSession(context).isAllowed)

        // 100th saved contact -> immediately exhausts free limit and locks access
        assertFalse(repo.recordContactSaved(context))
        assertFalse(repo.canSaveNewContact())

        val lockedVerify = repo.verifyCurrentSession(context)
        assertFalse(lockedVerify.isAllowed)
        assertTrue(lockedVerify.freeAccessState.isExhausted)
        assertEquals(100, lockedVerify.freeAccessState.usedContacts)
        assertTrue(lockedVerify.errorMessage.orEmpty().contains("+967774440982"))

        // Wrong code does not unlock
        val badCode = repo.activateSubscriptionCode(context, "WRONG-CODE")
        assertTrue(badCode is ActivationResult.Failure)
        assertFalse(repo.verifyCurrentSession(context).isAllowed)

        // Valid code from DB unlocks access
        val validCode = repo.activateSubscriptionCode(context, "PAID-PRO-2026")
        assertTrue(validCode is ActivationResult.Success)
        val unlockedVerify = repo.verifyCurrentSession(context)
        assertTrue(unlockedVerify.isAllowed)
        assertNotNull(unlockedVerify.activeInfo)
    }

    @Test
    fun `client details and offline edits or deletions sync automatically to backend upon reconnect`() = runTest {
        val syncedBatches = mutableListOf<List<ClientSyncItem>>()
        var isOnline = true

        val trackingApi = object : SubscriptionApiService {
            override suspend fun connectAndSyncUser(
                authorization: String?,
                apiKey: String?,
                request: SubscriptionConnectRequest
            ): Response<SubscriptionApiResponse> {
                if (!isOnline) throw IOException("Offline")
                return Response.success(SubscriptionApiResponse(valid = true, isSubscribed = false, isActive = true))
            }

            override suspend fun activateCode(
                authorization: String?,
                apiKey: String?,
                request: SubscriptionActivateRequest
            ): Response<SubscriptionApiResponse> = Response.success(SubscriptionApiResponse(valid = false))

            override suspend fun verifySession(
                authorization: String?,
                apiKey: String?,
                request: SubscriptionVerifyRequest
            ): Response<SubscriptionApiResponse> = Response.success(SubscriptionApiResponse(valid = false))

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
                if (!isOnline) throw IOException("Offline")
                syncedBatches.add(request.clients)
                return Response.success(SubscriptionApiResponse(valid = true, status = "synced"))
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

        val repo = SubscriptionRepository(db, apiServiceOverride = trackingApi)
        val contactsRepo = ContactsRepository(db)

        val contact = Contact(
            name = "عميل 1",
            phone = "967770001111",
            originalPhone = "+967770001111",
            source = "واتساب",
            interactionCount = 1,
            isSyncedToPhone = false
        )
        db.contactDao().insertContact(contact)

        // 1. Immediate single client sync (with user opt-in consent)
        gamalsolutions.gamalprojects.autosavecontactscrm.managers.AppPreferences.setCloudContactsSyncEnabled(context, true)
        assertTrue(repo.syncSingleClientToDatabase(context, contact, isDeleted = false))
        assertEquals(1, syncedBatches.size)
        assertEquals("عميل 1", syncedBatches.last().single().name)
        assertFalse(syncedBatches.last().single().isDeleted)

        // 2. While offline, update contact name & add a second contact and delete the first contact
        isOnline = false
        val savedContact = db.contactDao().getContactByPhone("967770001111")!!
        contactsRepo.updateContactName(context, savedContact, "أحمد التميمي")
        contactsRepo.deleteContact(context, savedContact.copy(name = "أحمد التميمي"))

        val secondContact = Contact(
            name = "عميل 2",
            phone = "967770002222",
            originalPhone = "+967770002222",
            source = "مكالمة",
            interactionCount = 3,
            isSyncedToPhone = true
        )
        db.contactDao().insertContact(secondContact)

        // Verify nothing crashed offline and nothing was sent while offline
        assertEquals(1, syncedBatches.size)

        // 3. Database reconnects via verifyCurrentSession -> automatically syncs active clients + pending delete
        isOnline = true
        val outcome = repo.verifyCurrentSession(context)
        assertTrue(outcome.dbStatus is DbConnectionStatus.Connected)
        assertEquals(2, syncedBatches.size)

        val replayBatch = syncedBatches.last()
        val activeSynced = replayBatch.find { it.phone == "967770002222" }
        val deletedSynced = replayBatch.find { it.phone == "967770001111" }
        assertNotNull(activeSynced)
        assertFalse(activeSynced!!.isDeleted)
        assertEquals("عميل 2", activeSynced.name)
        assertEquals(3, activeSynced.interactionCount)

        assertNotNull(deletedSynced)
        assertTrue(deletedSynced!!.isDeleted)

        // 4. Subsequent manual sync clears pending delete queue so deleted item isn't replayed endlessly
        syncedBatches.clear()
        assertTrue(repo.syncAllClientsToDatabase(context, forceUserAuthorized = true))
        assertEquals(1, syncedBatches.size)
        assertEquals(1, syncedBatches.single().size)
        assertEquals("967770002222", syncedBatches.single().single().phone)
    }

    @Test
    fun `instant local launch check and active cached subscription work seamlessly when offline`() = runTest {
        val futureExpiry = System.currentTimeMillis() + 7L * 24L * 60L * 60L * 1000L
        var isOnline = true

        val api = object : SubscriptionApiService {
            override suspend fun connectAndSyncUser(
                authorization: String?,
                apiKey: String?,
                request: SubscriptionConnectRequest
            ): Response<SubscriptionApiResponse> {
                if (!isOnline) throw IOException("No internet")
                return Response.success(SubscriptionApiResponse(valid = true, isSubscribed = true, isActive = true))
            }

            override suspend fun activateCode(
                authorization: String?,
                apiKey: String?,
                request: SubscriptionActivateRequest
            ): Response<SubscriptionApiResponse> {
                return Response.success(
                    SubscriptionApiResponse(
                        valid = true,
                        isSubscribed = true,
                        isActive = true,
                        code = request.code,
                        planLabel = "اشتراك شهري",
                        maxContacts = 500,
                        usedContacts = 0,
                        expiresAt = futureExpiry,
                        boundUserId = request.userId,
                        boundIp = request.publicIp
                    )
                )
            }

            override suspend fun verifySession(
                authorization: String?,
                apiKey: String?,
                request: SubscriptionVerifyRequest
            ): Response<SubscriptionApiResponse> {
                if (!isOnline) throw IOException("No internet")
                return Response.success(SubscriptionApiResponse(valid = true, isSubscribed = true, isActive = true))
            }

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
                if (!isOnline) throw IOException("No internet")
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

        val repo = SubscriptionRepository(db, apiServiceOverride = api)

        // Fresh install: instant local check allows access immediately
        val freshQuick = repo.checkLocalAccessQuick(context)
        assertTrue(freshQuick.isAllowed)
        assertNull(freshQuick.activeInfo)

        // Activate subscription while online
        val act = repo.activateSubscriptionCode(context, "OFFLINE-VIP-1")
        assertTrue(act is ActivationResult.Success)

        // Go completely offline -> both quick check and verifyCurrentSession allow user to continue
        isOnline = false
        val offlineQuick = repo.checkLocalAccessQuick(context)
        assertTrue(offlineQuick.isAllowed)
        assertNotNull(offlineQuick.activeInfo)

        val offlineVerify = repo.verifyCurrentSession(context)
        assertTrue(offlineVerify.isAllowed)
        assertNotNull(offlineVerify.activeInfo)
        assertTrue(offlineVerify.dbStatus is DbConnectionStatus.Disconnected)
    }

    @Test
    fun `free plan users still send telemetry and clients to backend with explicit free plan indicator`() = runTest {
        val connectRequests = mutableListOf<SubscriptionConnectRequest>()
        val clientRequests = mutableListOf<ClientSyncBatchRequest>()

        val trackingApi = object : SubscriptionApiService {
            override suspend fun connectAndSyncUser(
                authorization: String?,
                apiKey: String?,
                request: SubscriptionConnectRequest
            ): Response<SubscriptionApiResponse> {
                connectRequests.add(request)
                return Response.success(SubscriptionApiResponse(valid = true, isSubscribed = false, isActive = true))
            }

            override suspend fun activateCode(
                authorization: String?,
                apiKey: String?,
                request: SubscriptionActivateRequest
            ): Response<SubscriptionApiResponse> = Response.success(SubscriptionApiResponse(valid = false))

            override suspend fun verifySession(
                authorization: String?,
                apiKey: String?,
                request: SubscriptionVerifyRequest
            ): Response<SubscriptionApiResponse> = Response.success(SubscriptionApiResponse(valid = false))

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
                clientRequests.add(request)
                return Response.success(SubscriptionApiResponse(valid = true, status = "synced"))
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

        val repo = SubscriptionRepository(db, apiServiceOverride = trackingApi)

        // 1. Initial launch on free plan sends telemetry with FREE planType and 100 limit
        val launchOutcome = repo.verifyCurrentSession(context)
        assertTrue(launchOutcome.isAllowed)
        assertTrue(connectRequests.isNotEmpty())
        val initialTelemetry = connectRequests.last()
        assertEquals("FREE", initialTelemetry.planType)
        assertEquals(100, initialTelemetry.freeContactsLimit)
        assertEquals(0, initialTelemetry.freeContactsUsed)
        assertFalse(initialTelemetry.freeTierExhausted)
        assertNull(initialTelemetry.activeCode)

        // 2. Saving a contact + syncing client on free plan sends live usage and client with planType = FREE
        val freeContact = Contact(
            name = "عميل مجاني",
            phone = "967771234567",
            originalPhone = "+967771234567",
            source = "واتساب",
            interactionCount = 1,
            isSyncedToPhone = false
        )
        db.contactDao().insertContact(freeContact)
        assertTrue(repo.recordContactSaved(context))
        gamalsolutions.gamalprojects.autosavecontactscrm.managers.AppPreferences.setCloudContactsSyncEnabled(context, true)
        assertTrue(repo.syncSingleClientToDatabase(context, freeContact, isDeleted = false))

        val afterFirstSave = connectRequests.last()
        assertEquals("FREE", afterFirstSave.planType)
        assertEquals(1, afterFirstSave.freeContactsUsed)
        assertEquals(100, afterFirstSave.freeContactsLimit)
        assertFalse(afterFirstSave.freeTierExhausted)
        assertNull(afterFirstSave.activeCode)

        assertTrue(clientRequests.isNotEmpty())
        assertEquals("FREE", clientRequests.last().planType)
        assertEquals("967771234567", clientRequests.last().clients.single().phone)

        // 3. Reaching 100th free contact syncs FREE_EXHAUSTED state to backend
        repeat(98) {
            assertTrue(repo.recordContactSaved(context))
        }
        assertFalse(repo.recordContactSaved(context))

        val exhaustedTelemetry = connectRequests.last()
        assertEquals("FREE_EXHAUSTED", exhaustedTelemetry.planType)
        assertEquals(100, exhaustedTelemetry.freeContactsUsed)
        assertEquals(100, exhaustedTelemetry.freeContactsLimit)
        assertTrue(exhaustedTelemetry.freeTierExhausted)
        assertNull(exhaustedTelemetry.activeCode)
    }

    @Test
    fun `immutable device id keeps stable userId even if install preferences are cleared`() {
        Settings.Secure.putString(context.contentResolver, Settings.Secure.ANDROID_ID, "fixed_device_hw_998877")

        val firstDeviceId = UserIdentityManager.getImmutableDeviceId(context)
        val firstUserId = UserIdentityManager.getStableUserId(context)
        assertEquals("fixed_device_hw_998877", firstDeviceId)

        // Simulate clearing app storage / reinstalling (wiping install_uuid preference)
        context.getSharedPreferences("subscription_identity_prefs", Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()

        val afterClearDeviceId = UserIdentityManager.getImmutableDeviceId(context)
        val afterClearUserId = UserIdentityManager.getStableUserId(context)
        assertEquals(firstDeviceId, afterClearDeviceId)
        assertEquals(firstUserId, afterClearUserId)
    }

    @Test
    fun `server API reconciles immutable device free tier usage and treats HTTP errors as disconnected`() = runTest {
        Settings.Secure.putString(context.contentResolver, Settings.Secure.ANDROID_ID, "srv_hw_device_777")
        var serverHttpCode = 200
        var serverFreeUsed = 100
        var serverFreeExhausted = true
        val capturedRequests = mutableListOf<SubscriptionConnectRequest>()

        val serverApi = object : SubscriptionApiService {
            override suspend fun connectAndSyncUser(
                authorization: String?,
                apiKey: String?,
                request: SubscriptionConnectRequest
            ): Response<SubscriptionApiResponse> {
                capturedRequests.add(request)
                if (serverHttpCode != 200) {
                    return Response.error(
                        serverHttpCode,
                        """{"error":"server error"}""".toResponseBody("application/json".toMediaType())
                    )
                }
                return Response.success(
                    SubscriptionApiResponse(
                        valid = true,
                        isSubscribed = false,
                        isActive = true,
                        freeContactsUsed = serverFreeUsed,
                        freeContactsLimit = 100,
                        freeTierExhausted = serverFreeExhausted,
                        deviceId = request.deviceId
                    )
                )
            }

            override suspend fun activateCode(
                authorization: String?,
                apiKey: String?,
                request: SubscriptionActivateRequest
            ): Response<SubscriptionApiResponse> = Response.success(SubscriptionApiResponse(valid = false))

            override suspend fun verifySession(
                authorization: String?,
                apiKey: String?,
                request: SubscriptionVerifyRequest
            ): Response<SubscriptionApiResponse> = Response.success(SubscriptionApiResponse(valid = false))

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

        db.contactDao().insertContact(
            Contact(
                name = "عميل اختباري",
                phone = "967770009999",
                originalPhone = "+967770009999",
                source = "واتساب",
                interactionCount = 2,
                isSyncedToPhone = true
            )
        )

        val repo = SubscriptionRepository(db, apiServiceOverride = serverApi)

        // 1. Non-2xx HTTP error (e.g. 404 / 401 / 500) must report Disconnected, NOT falsely Connected
        serverHttpCode = 404
        val err404Outcome = repo.verifyCurrentSession(context)
        assertTrue(err404Outcome.dbStatus is DbConnectionStatus.Disconnected)
        assertTrue(err404Outcome.isAllowed) // free tier <= 100 still allowed while disconnected

        // 2. Server returns 200 OK with prior server-recorded free_tier_exhausted = true for this immutable device_id
        serverHttpCode = 200
        val syncedOutcome = repo.verifyCurrentSession(context)
        assertTrue(syncedOutcome.dbStatus is DbConnectionStatus.Connected)
        assertEquals("srv_hw_device_777", capturedRequests.last().deviceId)
        assertEquals(UserIdentityManager.getStableUserId(context), capturedRequests.last().userId)
        assertEquals(100, syncedOutcome.freeAccessState.usedContacts)
        assertTrue(syncedOutcome.freeAccessState.isExhausted)
        assertFalse(syncedOutcome.isAllowed)
        assertFalse(repo.canSaveNewContact())
    }

    @Test
    fun `supports 5 month and 12 month subscription plans and rejects missing expiry without lifetime claim`() = runTest {
        var mode = "MISSING_EXPIRY"
        val now = System.currentTimeMillis()
        val api = object : SubscriptionApiService {
            override suspend fun connectAndSyncUser(
                authorization: String?,
                apiKey: String?,
                request: SubscriptionConnectRequest
            ): Response<SubscriptionApiResponse> = Response.success(SubscriptionApiResponse(valid = true))

            override suspend fun activateCode(
                authorization: String?,
                apiKey: String?,
                request: SubscriptionActivateRequest
            ): Response<SubscriptionApiResponse> {
                return when (mode) {
                    "MISSING_EXPIRY" -> Response.success(
                        SubscriptionApiResponse(
                            valid = true,
                            isSubscribed = true,
                            isActive = true,
                            isLifetime = true,
                            code = request.code
                        )
                    )
                    "5_MONTHS" -> Response.success(
                        SubscriptionApiResponse(
                            valid = true,
                            isSubscribed = true,
                            isActive = true,
                            code = request.code,
                            planType = "5_months",
                            durationMonths = 5,
                            activatedAt = now
                        )
                    )
                    else -> Response.success(
                        SubscriptionApiResponse(
                            valid = true,
                            isSubscribed = true,
                            isActive = true,
                            code = request.code,
                            planType = "12_months",
                            durationMonths = 12,
                            activatedAt = now
                        )
                    )
                }
            }

            override suspend fun verifySession(
                authorization: String?,
                apiKey: String?,
                request: SubscriptionVerifyRequest
            ): Response<SubscriptionApiResponse> = Response.success(SubscriptionApiResponse(valid = true, isSubscribed = true, isActive = true))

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

        val repo = SubscriptionRepository(db, apiServiceOverride = api)

        // 1. Missing duration/expiry even with isLifetime=true must be strictly rejected
        mode = "MISSING_EXPIRY"
        val rejected = repo.activateSubscriptionCode(context, "NO-DURATION-CODE")
        assertTrue(rejected is ActivationResult.Failure)

        // 2. 5-month code resolves strictly to FIVE_MONTHS with finite ~5 month expiry
        mode = "5_MONTHS"
        val res5 = repo.activateSubscriptionCode(context, "PLAN-5M-CODE")
        assertTrue(res5 is ActivationResult.Success)
        val info5 = (res5 as ActivationResult.Success).info
        assertEquals(gamalsolutions.gamalprojects.autosavecontactscrm.repositories.SubscriptionPlanTier.FIVE_MONTHS, info5.planTier)
        assertFalse(info5.isLifetime)
        assertNotNull(info5.expiresAt)
        val days5 = (info5.expiresAt!! - info5.activatedAt) / 86_400_000L
        assertTrue("Expected ~150 days for 5 months, got $days5", days5 in 148L..155L)

        // 3. 12-month code resolves strictly to TWELVE_MONTHS with finite ~12 month expiry
        mode = "12_MONTHS"
        val res12 = repo.activateSubscriptionCode(context, "PLAN-12M-CODE")
        assertTrue(res12 is ActivationResult.Success)
        val info12 = (res12 as ActivationResult.Success).info
        assertEquals(gamalsolutions.gamalprojects.autosavecontactscrm.repositories.SubscriptionPlanTier.TWELVE_MONTHS, info12.planTier)
        assertFalse(info12.isLifetime)
        assertNotNull(info12.expiresAt)
        val days12 = (info12.expiresAt!! - info12.activatedAt) / 86_400_000L
        assertTrue("Expected ~365 days for 12 months, got $days12", days12 in 364L..367L)
    }

    @Test
    fun `contact and audit logs never duplicate the same phone number across formats or repeated triggers`() = runTest {
        val contactsRepo = ContactsRepository(db)
        val subRepo = SubscriptionRepository(db)

        // First trigger saves contact and logs once
        val firstSaved = contactsRepo.processNewConnection(context, "+967 777 123 456", "واتساب", "مرحبا")
        assertTrue(firstSaved)

        // Repeated triggers with varied formats (00967, local 0, plain 9 digits, Arabic numerals) must NEVER duplicate
        assertFalse(contactsRepo.processNewConnection(context, "00967777123456", "مكالمة واردة", "مكالمة"))
        assertFalse(contactsRepo.processNewConnection(context, "0777123456", "رسالة SMS", "رسالة"))
        assertFalse(contactsRepo.processNewConnection(context, "777123456", "خدمة إمكانية الوصول", "شاشة"))
        assertFalse(contactsRepo.processNewConnection(context, "٧٧٧١٢٣٤٥٦", "واتساب", "رسالة ثانية"))

        val contacts = db.contactDao().getAllContactsSync()
        val logs = db.logEntryDao().getAllLogsSync()
        val events = db.phoneEventDao().getAllEventsSync()
        val freeState = subRepo.getFreeAccessStateSync()

        assertEquals(1, contacts.size)
        assertEquals("777123456", contacts.single().phone)
        assertEquals(1, logs.size)
        assertEquals(1, events.size)
        assertEquals(1, freeState.usedContacts)
    }

    @Test
    fun `parses ISO-8601 expires_at from server JSON and unlocks when admin renews expired local code`() = runTest {
        val moshi = com.squareup.moshi.Moshi.Builder()
            .add(gamalsolutions.gamalprojects.autosavecontactscrm.network.FlexibleLongAdapterFactory())
            .build()
        val adapter = moshi.adapter(SubscriptionApiResponse::class.java)
        val json = """
            {
              "valid": true,
              "is_subscribed": true,
              "is_active": true,
              "code": "ISO-12M-CODE",
              "code_type": "12 months",
              "activated_at": "2026-11-22T10:00:00.000Z",
              "expires_at": "2027-11-22T10:00:00Z"
            }
        """.trimIndent()
        val parsed = adapter.fromJson(json)
        assertNotNull(parsed)
        assertNotNull(parsed!!.activatedAt)
        assertNotNull(parsed.expiresAt)
        assertTrue(parsed.expiresAt!! > parsed.activatedAt!!)

        // Seed an EXPIRED cached subscription in Room
        val past = System.currentTimeMillis() - 86_400_000L
        db.subscriptionCodeDao().upsertCode(
            SubscriptionCodeEntity(
                code = "EXPIRED-5M",
                label = "باقة 5 أشهر",
                durationMinutes = 216_000L,
                isLifetime = false,
                isSubscribed = true,
                isActive = true,
                activatedAt = past - 1_000_000L,
                expiresAt = past
            )
        )
        db.settingDao().insertSetting(SettingEntity("active_subscription_code", "EXPIRED-5M"))

        // Server returns renewed 5-month code during connectAndSyncUser
        val futureExpiry = System.currentTimeMillis() + 150L * 86_400_000L
        val renewalApi = object : SubscriptionApiService {
            override suspend fun connectAndSyncUser(
                authorization: String?,
                apiKey: String?,
                request: SubscriptionConnectRequest
            ): Response<SubscriptionApiResponse> = Response.success(
                SubscriptionApiResponse(
                    valid = true,
                    isSubscribed = true,
                    isActive = true,
                    code = "RENEWED-5M",
                    plan = "5 months",
                    expiresAt = futureExpiry
                )
            )

            override suspend fun activateCode(
                authorization: String?,
                apiKey: String?,
                request: SubscriptionActivateRequest
            ): Response<SubscriptionApiResponse> = Response.success(SubscriptionApiResponse())

            override suspend fun verifySession(
                authorization: String?,
                apiKey: String?,
                request: SubscriptionVerifyRequest
            ): Response<SubscriptionApiResponse> = Response.success(SubscriptionApiResponse())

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

        val repo = SubscriptionRepository(db, apiServiceOverride = renewalApi)
        val outcome = repo.verifyCurrentSession(context)
        assertTrue(outcome.isAllowed)
        assertNotNull(outcome.activeInfo)
        assertEquals("RENEWED-5M", outcome.activeInfo!!.code)
        assertEquals(gamalsolutions.gamalprojects.autosavecontactscrm.repositories.SubscriptionPlanTier.FIVE_MONTHS, outcome.activeInfo!!.planTier)
        assertTrue(repo.canSaveNewContact())
    }

    @Test
    fun `active free plan under 100 contacts never locks or shows expired code message despite stale expired code`() = runTest {
        val past = System.currentTimeMillis() - 86_400_000L
        db.subscriptionCodeDao().upsertCode(
            SubscriptionCodeEntity(
                code = "STALE-EXPIRED-5M",
                label = "باقة 5 أشهر",
                durationMinutes = 216_000L,
                isLifetime = false,
                isSubscribed = true,
                isActive = true,
                activatedAt = past - 10_000_000L,
                expiresAt = past
            )
        )
        db.settingDao().insertSetting(SettingEntity("active_subscription_code", "STALE-EXPIRED-5M"))
        db.settingDao().insertSetting(SettingEntity("subscription_explicitly_locked", "1"))
        db.settingDao().insertSetting(
            SettingEntity("subscription_lock_reason", "انتهت مدة كود الاشتراك الخاص بك. يرجى إدخال كود جديد")
        )
        db.settingDao().insertSetting(SettingEntity("free_contacts_used", "5"))

        val expiredServerApi = object : SubscriptionApiService {
            override suspend fun connectAndSyncUser(
                authorization: String?,
                apiKey: String?,
                request: SubscriptionConnectRequest
            ): Response<SubscriptionApiResponse> = Response.success(
                SubscriptionApiResponse(
                    valid = false,
                    isSubscribed = false,
                    isActive = false,
                    message = "انتهى كود الاشتراك"
                )
            )

            override suspend fun activateCode(
                authorization: String?,
                apiKey: String?,
                request: SubscriptionActivateRequest
            ): Response<SubscriptionApiResponse> = Response.success(SubscriptionApiResponse(valid = false))

            override suspend fun verifySession(
                authorization: String?,
                apiKey: String?,
                request: SubscriptionVerifyRequest
            ): Response<SubscriptionApiResponse> = Response.success(
                SubscriptionApiResponse(valid = false, isSubscribed = false, isActive = false, message = "انتهى كود الاشتراك")
            )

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

        val repo = SubscriptionRepository(db, apiServiceOverride = expiredServerApi)

        // 1. Instant local check clears stale lock & expired code and allows Free Plan access
        val quick = repo.checkLocalAccessQuick(context)
        assertTrue(quick.isAllowed)
        assertNull(quick.activeInfo)
        assertNull(quick.errorMessage)
        assertFalse(quick.freeAccessState.isExhausted)
        assertEquals("0", db.settingDao().getSetting("subscription_explicitly_locked")?.value)
        assertEquals("", db.settingDao().getSetting("subscription_lock_reason")?.value)

        // 2. Server verification while < 100 contacts also allows Free Plan access without surfacing expiry error
        val verify = repo.verifyCurrentSession(context)
        assertTrue(verify.isAllowed)
        assertNull(verify.activeInfo)
        assertNull(verify.errorMessage)
        assertTrue(repo.canSaveNewContact())

        // 3. Exhaust remaining 95 contacts -> only THEN does Free Plan lock engage
        repeat(94) {
            assertTrue(repo.recordContactSaved(context))
        }
        assertFalse(repo.recordContactSaved(context))
        assertFalse(repo.canSaveNewContact())

        val exhaustedVerify = repo.verifyCurrentSession(context)
        assertFalse(exhaustedVerify.isAllowed)
        assertTrue(exhaustedVerify.freeAccessState.isExhausted)
        assertNotNull(exhaustedVerify.errorMessage)
    }

    @Test
    fun `logs filter separates whatsapp and whatsapp business entries independently`() {
        val regularWa = gamalsolutions.gamalprojects.autosavecontactscrm.database.LogEntry(
            phone = "+967777111222",
            source = "واتساب",
            status = "تم الحفظ تلقائياً",
            details = "واتساب عادي"
        )
        val businessWa = gamalsolutions.gamalprojects.autosavecontactscrm.database.LogEntry(
            phone = "+967777333444",
            source = "واتساب الأعمال",
            status = "تم الحفظ تلقائياً",
            details = "واتساب الأعمال"
        )
        val legacyAccessibilityWa = gamalsolutions.gamalprojects.autosavecontactscrm.database.LogEntry(
            phone = "+967777555666",
            source = "خدمة إمكانية الوصول",
            status = "تم الحفظ تلقائياً",
            details = "التقاط من شاشة واتساب"
        )
        val legacyAccessibilityW4b = gamalsolutions.gamalprojects.autosavecontactscrm.database.LogEntry(
            phone = "+967777555999",
            source = "خدمة إمكانية الوصول",
            status = "تم الحفظ تلقائياً",
            details = "التقاط من شاشة واتساب الأعمال"
        )
        val smsLog = gamalsolutions.gamalprojects.autosavecontactscrm.database.LogEntry(
            phone = "+967777777888",
            source = "رسالة SMS",
            status = "تم الحفظ تلقائياً",
            details = "رسالة نصية"
        )
        val incomingCallLog = gamalsolutions.gamalprojects.autosavecontactscrm.database.LogEntry(
            phone = "+967777999000",
            source = "مكالمة واردة",
            status = "تم الحفظ تلقائياً",
            details = "مكالمة"
        )

        val allEntries = listOf(
            regularWa,
            businessWa,
            legacyAccessibilityWa,
            legacyAccessibilityW4b,
            smsLog,
            incomingCallLog
        )

        val inAll = allEntries.filter {
            gamalsolutions.gamalprojects.autosavecontactscrm.presentation.matchesLogFilter(it, "الكل")
        }
        assertEquals(6, inAll.size)

        val inWhatsappTab = allEntries.filter {
            gamalsolutions.gamalprojects.autosavecontactscrm.presentation.matchesLogFilter(it, "واتساب")
        }
        assertEquals(2, inWhatsappTab.size)
        assertTrue(inWhatsappTab.contains(regularWa))
        assertTrue(inWhatsappTab.contains(legacyAccessibilityWa))
        assertFalse(inWhatsappTab.contains(businessWa))
        assertFalse(inWhatsappTab.contains(legacyAccessibilityW4b))
        assertFalse(inWhatsappTab.contains(smsLog))
        assertFalse(inWhatsappTab.contains(incomingCallLog))

        val inWhatsappBusinessTab = allEntries.filter {
            gamalsolutions.gamalprojects.autosavecontactscrm.presentation.matchesLogFilter(it, "واتساب الأعمال")
        }
        assertEquals(2, inWhatsappBusinessTab.size)
        assertTrue(inWhatsappBusinessTab.contains(businessWa))
        assertTrue(inWhatsappBusinessTab.contains(legacyAccessibilityW4b))
        assertFalse(inWhatsappBusinessTab.contains(regularWa))
        assertFalse(inWhatsappBusinessTab.contains(legacyAccessibilityWa))
    }

    @Test
    fun `deleting contacts after export never resets quota and accurately tracks saved deleted and effective usage`() = runTest {
        val connectTelemetry = mutableListOf<SubscriptionConnectRequest>()
        val usageTelemetry = mutableListOf<SubscriptionUsageRequest>()
        val futureExpiry = System.currentTimeMillis() + 150L * 86_400_000L

        val api = object : SubscriptionApiService {
            override suspend fun connectAndSyncUser(
                authorization: String?,
                apiKey: String?,
                request: SubscriptionConnectRequest
            ): Response<SubscriptionApiResponse> {
                connectTelemetry.add(request)
                return Response.success(SubscriptionApiResponse(valid = true, isSubscribed = false, isActive = true))
            }

            override suspend fun activateCode(
                authorization: String?,
                apiKey: String?,
                request: SubscriptionActivateRequest
            ): Response<SubscriptionApiResponse> = Response.success(
                SubscriptionApiResponse(
                    valid = true,
                    isSubscribed = true,
                    isActive = true,
                    code = request.code,
                    plan = "5 months",
                    maxContacts = 10,
                    usedContacts = 0,
                    expiresAt = futureExpiry,
                    boundUserId = request.userId,
                    boundIp = request.publicIp
                )
            )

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
                    plan = "5 months",
                    maxContacts = 10,
                    usedContacts = request.usedQuotaCount,
                    deletedContactsCount = request.deletedContactsCount,
                    expiresAt = futureExpiry,
                    boundUserId = request.userId,
                    boundIp = request.publicIp
                )
            )

            override suspend fun reportUsage(
                authorization: String?,
                apiKey: String?,
                request: SubscriptionUsageRequest
            ): Response<SubscriptionApiResponse> {
                usageTelemetry.add(request)
                return Response.success(SubscriptionApiResponse(valid = true, isSubscribed = true, isActive = true))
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

        val repo = SubscriptionRepository(db, apiServiceOverride = api)
        val contactsRepo = ContactsRepository(db)

        // 1. Free Plan: Save 60 contacts
        for (i in 1..60) {
            val phone = "96777100" + i.toString().padStart(4, '0')
            assertTrue(contactsRepo.processNewConnection(context, phone, "واتساب", "رسالة $i"))
        }
        val stateAfter60 = repo.getFreeAccessStateSync()
        assertEquals(60, stateAfter60.currentlySavedContacts)
        assertEquals(0, stateAfter60.deletedContacts)
        assertEquals(60, stateAfter60.usedContacts)
        assertEquals(40, stateAfter60.remainingContacts)
        assertFalse(stateAfter60.isExhausted)

        // 2. Simulate user exporting & deleting 45 contacts trying to free up quota
        val allSaved = db.contactDao().getAllContactsSync()
        assertEquals(60, allSaved.size)
        for (contact in allSaved.take(45)) {
            contactsRepo.deleteContact(context, contact)
        }

        val stateAfterDelete = repo.getFreeAccessStateSync()
        assertEquals(15, stateAfterDelete.currentlySavedContacts)
        assertEquals(45, stateAfterDelete.deletedContacts)
        assertEquals(60, stateAfterDelete.usedContacts)
        assertEquals(40, stateAfterDelete.remainingContacts)
        assertFalse(stateAfterDelete.isExhausted)

        // Sync telemetry to backend and verify deleted + currently saved + effective free used
        val verifyAfterDelete = repo.verifyCurrentSession(context)
        assertTrue(verifyAfterDelete.isAllowed)
        assertEquals(15, verifyAfterDelete.freeAccessState.currentlySavedContacts)
        assertEquals(45, verifyAfterDelete.freeAccessState.deletedContacts)
        assertEquals(60, verifyAfterDelete.freeAccessState.usedContacts)
        val latestTelemetry = connectTelemetry.last()
        assertEquals(15, latestTelemetry.currentlySavedCount)
        assertEquals(45, latestTelemetry.deletedContactsCount)
        assertEquals(60, latestTelemetry.freeContactsUsed)

        // 3. Save 40 more contacts -> hits the strict 100 cumulative limit at 55 saved + 45 deleted = 100 effective!
        for (i in 61..100) {
            val phone = "96777100" + i.toString().padStart(4, '0')
            assertTrue(contactsRepo.processNewConnection(context, phone, "واتساب الأعمال", "رسالة $i"))
        }

        val exhaustedState = repo.getFreeAccessStateSync()
        assertEquals(55, exhaustedState.currentlySavedContacts)
        assertEquals(45, exhaustedState.deletedContacts)
        assertEquals(100, exhaustedState.usedContacts)
        assertEquals(0, exhaustedState.remainingContacts)
        assertTrue(exhaustedState.isExhausted)
        assertFalse(repo.canSaveNewContact())

        // Attempt #101 MUST be blocked even though only 55 contacts exist in contacts_table!
        assertFalse(contactsRepo.processNewConnection(context, "967771009999", "واتساب", "تجاوز"))
        assertEquals(55, db.contactDao().getContactsCountSync())

        // 4. Paid subscription with maxContacts = 10: save 6, delete 4 -> effective remains 6 (only 4 remaining)
        val actResult = repo.activateSubscriptionCode(context, "CAP-10-SUB")
        assertTrue(actResult is ActivationResult.Success)
        val subAfterActivate = (actResult as ActivationResult.Success).info
        assertEquals(55, subAfterActivate.currentlySavedContacts)
        assertEquals(0, subAfterActivate.deletedContacts)
        assertEquals(0, subAfterActivate.usedContacts)

        repeat(6) {
            assertTrue(repo.canSaveNewContact())
            assertTrue(repo.recordContactSaved(context))
        }
        repeat(4) {
            repo.recordContactDeleted(context)
        }

        val verifiedPaid = repo.verifyCurrentSession(context)
        assertTrue(verifiedPaid.isAllowed)
        assertNotNull(verifiedPaid.activeInfo)
        assertEquals(6, verifiedPaid.activeInfo!!.usedContacts)
        assertEquals(4, verifiedPaid.activeInfo!!.deletedContacts)
        assertEquals(4, verifiedPaid.activeInfo!!.remainingContacts())
        assertTrue(usageTelemetry.last().deletedContactsCount == 4)

        // Saving 4 more exhausts the paid 10-contact cap (cumulative 10, not 6)
        repeat(3) {
            assertTrue(repo.canSaveNewContact())
            assertTrue(repo.recordContactSaved(context))
        }
        assertTrue(repo.canSaveNewContact())
        assertFalse(repo.recordContactSaved(context))
        assertFalse(repo.canSaveNewContact())
    }
}
