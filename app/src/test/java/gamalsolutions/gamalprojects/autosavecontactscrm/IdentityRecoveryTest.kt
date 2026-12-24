package gamalsolutions.gamalprojects.autosavecontactscrm

import android.app.Application
import android.content.Context
import android.provider.Settings
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import gamalsolutions.gamalprojects.autosavecontactscrm.database.AppDatabase
import gamalsolutions.gamalprojects.autosavecontactscrm.database.Contact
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
import gamalsolutions.gamalprojects.autosavecontactscrm.repositories.DbConnectionStatus
import gamalsolutions.gamalprojects.autosavecontactscrm.repositories.IdentityRecoveryRepository
import gamalsolutions.gamalprojects.autosavecontactscrm.repositories.SubscriptionRepository
import gamalsolutions.gamalprojects.autosavecontactscrm.ui.recovery.IdentityRecoveryViewModel
import gamalsolutions.gamalprojects.autosavecontactscrm.ui.recovery.RecoveryState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import retrofit2.Response

private class FakeRecoveryApiService : SubscriptionApiService {
    companion object {
        const val VALID_RECOVERY_CODE = "RCV-AB12-CD34"
        val VALID_RECOVERY_HASH: String = SubscriptionConstants.hashRecoverySecret(VALID_RECOVERY_CODE)
    }

    var lastRecoverRequest: RecoverIdentityRequest? = null
    var lastConfirmRequest: ConfirmRecoverIdentityRequest? = null
    var lastConnectRequest: SubscriptionConnectRequest? = null
    var lastVerifyRequest: SubscriptionVerifyRequest? = null
    var lastSyncClientsRequest: ClientSyncBatchRequest? = null

    var recoverResponse: Response<RecoverIdentityResponse> = Response.success(
        RecoverIdentityResponse(
            found = true,
            message = "تم العثور على الحساب",
            oldUserId = "USR-OLD12345",
            accountId = "user@example.com",
            accountType = "email",
            accountStatus = "active",
            planLabel = "باقة 12 شهراً",
            subscriptionExpiresAt = 1_780_000_000_000L,
            remainingMinutes = 43_200L,
            deviceModel = "Pixel Old",
            userFullname = "Ahmed Ali",
            boundEmail = "user@example.com",
            boundPhone = "+967770000001",
            restoreCount = 1,
            confirmToken = "TOK-ABC-123",
            confirmExpiresAt = 1_750_000_600_000L,
            hasRecoveryCode = true,
            recoverySecretHash = VALID_RECOVERY_HASH
        )
    )

    var confirmResponse: Response<ConfirmRecoverIdentityResponse> = Response.success(
        ConfirmRecoverIdentityResponse(
            success = true,
            message = "تمت الاستعادة بنجاح",
            oldUserId = "USR-OLD12345",
            currentUserId = "USR-NEW999",
            accountId = "user@example.com",
            accountStatus = "active",
            subscriptionExpiresAt = 1_780_000_000_000L,
            remainingMinutes = 43_200L,
            planLabel = "باقة 12 شهراً",
            synced = true,
            recoveryVerified = true,
            recoverySecretHash = VALID_RECOVERY_HASH
        )
    )

    var connectResponse: Response<SubscriptionApiResponse> = Response.success(
        SubscriptionApiResponse(
            valid = true,
            isSubscribed = true,
            isActive = true,
            status = "active",
            activeCode = "CRM-PRO-12M",
            planLabel = "باقة 12 شهراً",
            boundUserId = "USR-OLD12345",
            accountId = "user@example.com",
            accountType = "email",
            email = "user@example.com",
            activatedAt = 1_749_000_000_000L,
            expiresAt = 1_780_000_000_000L
        )
    )

    override suspend fun connectAndSyncUser(
        authorization: String?,
        apiKey: String?,
        request: SubscriptionConnectRequest
    ): Response<SubscriptionApiResponse> {
        lastConnectRequest = request
        return connectResponse
    }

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
        lastVerifyRequest = request
        return connectResponse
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
        lastSyncClientsRequest = request
        return Response.success(SubscriptionApiResponse(valid = true, success = true))
    }

    override suspend fun recoverIdentity(
        authorization: String?,
        apiKey: String?,
        request: RecoverIdentityRequest
    ): Response<RecoverIdentityResponse> {
        lastRecoverRequest = request
        return recoverResponse
    }

    override suspend fun confirmRecoverIdentity(
        authorization: String?,
        apiKey: String?,
        request: ConfirmRecoverIdentityRequest
    ): Response<ConfirmRecoverIdentityResponse> {
        lastConfirmRequest = request
        return confirmResponse
    }
}

private class MutableTestClock(var nowMillis: Long = 1_750_000_000_000L) : TimeProvider {
    override fun wallClock(): Long = nowMillis
    override fun elapsedRealtime(): Long = 20_000L
}

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class IdentityRecoveryTest {

    private lateinit var app: Application
    private lateinit var context: Context
    private lateinit var db: AppDatabase
    private val testDispatcher = StandardTestDispatcher()

    @Before
    fun setup() {
        Dispatchers.setMain(testDispatcher)
        app = ApplicationProvider.getApplicationContext()
        context = app
        context.getSharedPreferences("subscription_identity_prefs", Context.MODE_PRIVATE)
            .edit().clear().commit()
        context.getSharedPreferences("clock_guard_prefs", Context.MODE_PRIVATE)
            .edit().clear().commit()
        Settings.Secure.putString(context.contentResolver, Settings.Secure.ANDROID_ID, "formatted_device_android_id_01")
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun teardown() {
        Dispatchers.resetMain()
        db.close()
    }

    @Test
    fun getActiveUserId_fallsBackToStable_thenUsesRecoveredIdentity_andClearsCleanly() {
        val stableId = UserIdentityManager.getStableUserId(context)
        assertEquals(stableId, UserIdentityManager.getActiveUserId(context))
        assertEquals(stableId, UserIdentityManager.getCachedSnapshot(context).userId)

        UserIdentityManager.saveUserIdentity(context, "USR-OLD77788")
        assertNotEquals(stableId, UserIdentityManager.getActiveUserId(context))
        assertEquals("USR-OLD77788", UserIdentityManager.getActiveUserId(context))
        assertEquals("USR-OLD77788", UserIdentityManager.getCachedSnapshot(context).userId)

        UserIdentityManager.clearRecoveredUserId(context)
        assertEquals(stableId, UserIdentityManager.getActiveUserId(context))
    }

    @Test
    fun searchAndConfirmRecovery_requiresRecoveryCode_hashesWithSha256_andUpdatesLocalUserId() = runTest(testDispatcher) {
        val fakeApi = FakeRecoveryApiService()
        val repo = IdentityRecoveryRepository(apiServiceOverride = fakeApi, ioDispatcher = testDispatcher)
        val clock = MutableTestClock()
        val vm = IdentityRecoveryViewModel(app, repo, clock)

        val currentIdBefore = UserIdentityManager.getActiveUserId(context)
        vm.searchOldIdentity(email = "  USER@Example.COM ", phone = null)
        advanceUntilIdle()

        // Step 1 must transition to RequireRecoveryCode, NOT immediate confirmation
        val codeStepState = vm.state.value
        assertTrue(codeStepState is RecoveryState.RequireRecoveryCode)
        val foundData = (codeStepState as RecoveryState.RequireRecoveryCode).data
        assertEquals("user@example.com", fakeApi.lastRecoverRequest?.email)
        assertEquals(currentIdBefore, fakeApi.lastRecoverRequest?.currentUserId)
        assertEquals("USR-OLD12345", foundData.oldUserId)
        assertEquals(currentIdBefore, UserIdentityManager.getActiveUserId(context))
        assertNull(fakeApi.lastConfirmRequest)

        // Step 2: submit valid recovery code (mixed case + spaces -> normalized & hashed)
        vm.verifyCodeAndConfirmRecovery("  rcv-ab12-cd34 ")
        advanceUntilIdle()

        val successState = vm.state.value
        assertTrue(successState is RecoveryState.Success)
        assertEquals("TOK-ABC-123", fakeApi.lastConfirmRequest?.confirmToken)
        assertEquals(currentIdBefore, fakeApi.lastConfirmRequest?.currentUserId)
        assertEquals(FakeRecoveryApiService.VALID_RECOVERY_HASH, fakeApi.lastConfirmRequest?.recoverySecretHash)
        assertFalse(fakeApi.lastConfirmRequest?.recoverySecretHash?.contains("RCV-") == true)
        assertEquals("USR-OLD12345", UserIdentityManager.getActiveUserId(context))
    }

    @Test
    fun validation_invalidEmailOrShortPhone_rejectedBeforeApiCall() = runTest(testDispatcher) {
        val fakeApi = FakeRecoveryApiService()
        val repo = IdentityRecoveryRepository(apiServiceOverride = fakeApi, ioDispatcher = testDispatcher)
        val vm = IdentityRecoveryViewModel(app, repo, MutableTestClock())
        val originalId = UserIdentityManager.getActiveUserId(context)

        vm.searchOldIdentity(email = "not-an-email", phone = null)
        advanceUntilIdle()
        assertTrue(vm.state.value is RecoveryState.Error)
        assertNull(fakeApi.lastRecoverRequest)

        vm.searchOldIdentity(email = null, phone = "12345")
        advanceUntilIdle()
        assertTrue(vm.state.value is RecoveryState.Error)
        assertNull(fakeApi.lastRecoverRequest)
        assertEquals(originalId, UserIdentityManager.getActiveUserId(context))
    }

    @Test
    fun missingDataAndSecurityBlocks_failClosedAndPreserveIdentity() = runTest(testDispatcher) {
        val fakeApi = FakeRecoveryApiService()
        val repo = IdentityRecoveryRepository(apiServiceOverride = fakeApi, ioDispatcher = testDispatcher)
        val clock = MutableTestClock()
        val vm = IdentityRecoveryViewModel(app, repo, clock)
        val originalId = UserIdentityManager.getActiveUserId(context)

        // 1. Not found
        fakeApi.recoverResponse = Response.success(
            RecoverIdentityResponse(found = false, message = "لم يتم العثور على حساب")
        )
        vm.searchOldIdentity(email = "missing@example.com", phone = null)
        advanceUntilIdle()
        assertTrue(vm.state.value is RecoveryState.NotFound)
        assertEquals(originalId, UserIdentityManager.getActiveUserId(context))

        // 2. Account exists but missing old_user_id
        fakeApi.recoverResponse = Response.success(
            RecoverIdentityResponse(found = true, oldUserId = null, confirmToken = "TOK-1", message = "")
        )
        vm.searchOldIdentity(email = null, phone = "+967771234567")
        advanceUntilIdle()
        assertTrue(vm.state.value is RecoveryState.NotFound)
        assertEquals("الحساب موجود لكن لا يوجد معرف قديم", (vm.state.value as RecoveryState.NotFound).message)

        // 3. Account exists but missing confirm_token
        fakeApi.recoverResponse = Response.success(
            RecoverIdentityResponse(found = true, oldUserId = "USR-OLD1", confirmToken = null)
        )
        vm.searchOldIdentity(email = "user@example.com", phone = null)
        advanceUntilIdle()
        assertTrue(vm.state.value is RecoveryState.Error)

        // 4. Expired confirm_expires_at on lookup
        fakeApi.recoverResponse = Response.success(
            RecoverIdentityResponse(
                found = true,
                oldUserId = "USR-OLD1",
                confirmToken = "TOK-1",
                confirmExpiresAt = clock.nowMillis - 1_000L
            )
        )
        vm.searchOldIdentity(email = "user@example.com", phone = null)
        advanceUntilIdle()
        assertTrue(vm.state.value is RecoveryState.Error)

        // 5. Suspended / revoked account status
        fakeApi.recoverResponse = Response.success(
            RecoverIdentityResponse(
                found = true,
                oldUserId = "USR-OLD1",
                confirmToken = "TOK-1",
                accountStatus = "suspended"
            )
        )
        vm.searchOldIdentity(email = "user@example.com", phone = null)
        advanceUntilIdle()
        assertTrue(vm.state.value is RecoveryState.Error)

        // 6. has_recovery_code == false (no recovery secret stored in DB)
        fakeApi.recoverResponse = Response.success(
            RecoverIdentityResponse(
                found = true,
                oldUserId = "USR-OLD1",
                confirmToken = "TOK-1",
                hasRecoveryCode = false
            )
        )
        vm.searchOldIdentity(email = "user@example.com", phone = null)
        advanceUntilIdle()
        assertTrue(vm.state.value is RecoveryState.Error)

        // 7. Malformed non-SHA256 recovery_secret_hash returned by server
        fakeApi.recoverResponse = Response.success(
            RecoverIdentityResponse(
                found = true,
                oldUserId = "USR-OLD1",
                confirmToken = "TOK-1",
                hasRecoveryCode = true,
                recoverySecretHash = "not_a_valid_sha256"
            )
        )
        vm.searchOldIdentity(email = "user@example.com", phone = null)
        advanceUntilIdle()
        assertTrue(vm.state.value is RecoveryState.Error)
        assertEquals(originalId, UserIdentityManager.getActiveUserId(context))
    }

    @Test
    fun wrongCodeAndMaxAttempts_staysInRequireCodeThenLocksOut() = runTest(testDispatcher) {
        val fakeApi = FakeRecoveryApiService()
        val repo = IdentityRecoveryRepository(apiServiceOverride = fakeApi, ioDispatcher = testDispatcher)
        val vm = IdentityRecoveryViewModel(app, repo, MutableTestClock())
        val originalId = UserIdentityManager.getActiveUserId(context)

        vm.searchOldIdentity(email = "user@example.com", phone = null)
        advanceUntilIdle()
        assertTrue(vm.state.value is RecoveryState.RequireRecoveryCode)

        // Invalid format should keep attempts intact and show format error
        vm.verifyCodeAndConfirmRecovery("123")
        val formatErrorState = vm.state.value as RecoveryState.RequireRecoveryCode
        assertNotNull(formatErrorState.codeError)
        assertEquals(RecoveryState.MAX_RECOVERY_ATTEMPTS, formatErrorState.remainingAttempts)
        assertNull(fakeApi.lastConfirmRequest)

        // 4 wrong codes decrement remaining attempts 4 -> 1
        repeat(RecoveryState.MAX_RECOVERY_ATTEMPTS - 1) { idx ->
            vm.verifyCodeAndConfirmRecovery("RCV-WRNG-9999")
            val state = vm.state.value as RecoveryState.RequireRecoveryCode
            assertEquals(RecoveryState.MAX_RECOVERY_ATTEMPTS - 1 - idx, state.remainingAttempts)
            assertNotNull(state.codeError)
        }
        assertNull(fakeApi.lastConfirmRequest)

        // 5th wrong attempt triggers lockout Error state
        vm.verifyCodeAndConfirmRecovery("RCV-WRNG-9999")
        assertTrue(vm.state.value is RecoveryState.Error)
        assertEquals(originalId, UserIdentityManager.getActiveUserId(context))
    }

    @Test
    fun step2Verification_failClosedWhenEvidenceMissingOrMismatched_andSucceedsWhenServerVerifies() = runTest(testDispatcher) {
        val fakeApi = FakeRecoveryApiService()
        val repo = IdentityRecoveryRepository(apiServiceOverride = fakeApi, ioDispatcher = testDispatcher)
        val clock = MutableTestClock()
        val vm = IdentityRecoveryViewModel(app, repo, clock)
        val originalId = UserIdentityManager.getActiveUserId(context)

        // Case A: Step 1 omits hash (server verifies in Step 2), AND Step 2 omits both recoveryVerified & hash -> MUST FAIL CLOSED
        fakeApi.recoverResponse = Response.success(
            RecoverIdentityResponse(
                found = true,
                oldUserId = "USR-OLD12345",
                confirmToken = "TOK-SERVER-CHECK",
                confirmExpiresAt = clock.nowMillis + 60_000L,
                hasRecoveryCode = true,
                recoverySecretHash = null
            )
        )
        fakeApi.confirmResponse = Response.success(
            ConfirmRecoverIdentityResponse(
                success = true,
                oldUserId = "USR-OLD12345",
                recoveryVerified = null,
                recoverySecretHash = null
            )
        )
        vm.searchOldIdentity(email = "user@example.com", phone = null)
        advanceUntilIdle()
        assertTrue(vm.state.value is RecoveryState.RequireRecoveryCode)
        vm.verifyCodeAndConfirmRecovery(FakeRecoveryApiService.VALID_RECOVERY_CODE)
        advanceUntilIdle()
        assertTrue(vm.state.value is RecoveryState.Error)
        assertEquals(originalId, UserIdentityManager.getActiveUserId(context))

        // Case B: Step 2 returns mismatched oldUserId -> MUST FAIL CLOSED
        fakeApi.confirmResponse = Response.success(
            ConfirmRecoverIdentityResponse(
                success = true,
                oldUserId = "USR-OTHER999",
                recoveryVerified = true,
                recoverySecretHash = FakeRecoveryApiService.VALID_RECOVERY_HASH
            )
        )
        vm.searchOldIdentity(email = "user@example.com", phone = null)
        advanceUntilIdle()
        vm.verifyCodeAndConfirmRecovery(FakeRecoveryApiService.VALID_RECOVERY_CODE)
        advanceUntilIdle()
        assertTrue(vm.state.value is RecoveryState.Error)
        assertEquals(originalId, UserIdentityManager.getActiveUserId(context))

        // Case C: Confirm session expires before Step 2 submit -> MUST FAIL CLOSED without API call
        fakeApi.lastConfirmRequest = null
        vm.searchOldIdentity(email = "user@example.com", phone = null)
        advanceUntilIdle()
        clock.nowMillis += 120_000L
        vm.verifyCodeAndConfirmRecovery(FakeRecoveryApiService.VALID_RECOVERY_CODE)
        advanceUntilIdle()
        assertTrue(vm.state.value is RecoveryState.Error)
        assertNull(fakeApi.lastConfirmRequest)
        assertEquals(originalId, UserIdentityManager.getActiveUserId(context))

        // Case D: Step 1 hash omitted, Step 2 explicitly confirms recoveryVerified = true + matching hash -> SUCCEEDS
        fakeApi.recoverResponse = Response.success(
            RecoverIdentityResponse(
                found = true,
                oldUserId = "USR-OLD12345",
                confirmToken = "TOK-SERVER-CHECK",
                confirmExpiresAt = clock.nowMillis + 60_000L,
                hasRecoveryCode = true,
                recoverySecretHash = null
            )
        )
        fakeApi.confirmResponse = Response.success(
            ConfirmRecoverIdentityResponse(
                success = true,
                oldUserId = "USR-OLD12345",
                recoveryVerified = true,
                recoverySecretHash = FakeRecoveryApiService.VALID_RECOVERY_HASH
            )
        )
        vm.searchOldIdentity(email = "user@example.com", phone = null)
        advanceUntilIdle()
        vm.verifyCodeAndConfirmRecovery(FakeRecoveryApiService.VALID_RECOVERY_CODE)
        advanceUntilIdle()
        assertTrue(vm.state.value is RecoveryState.Success)
        assertEquals("USR-OLD12345", UserIdentityManager.getActiveUserId(context))

        // Case E: Expired confirm token HTTP 410 -> Error without changing identity
        UserIdentityManager.clearRecoveredUserId(context)
        val stableAfterClear = UserIdentityManager.getActiveUserId(context)
        fakeApi.confirmResponse = Response.error(
            410,
            """{"message":"انتهت صلاحية الرمز — أعد المحاولة"}"""
                .toResponseBody("application/json".toMediaTypeOrNull())
        )
        vm.searchOldIdentity(email = "user@example.com", phone = null)
        advanceUntilIdle()
        vm.verifyCodeAndConfirmRecovery(FakeRecoveryApiService.VALID_RECOVERY_CODE)
        advanceUntilIdle()
        assertTrue(vm.state.value is RecoveryState.Error)
        assertEquals("انتهت صلاحية الرمز — أعد المحاولة", (vm.state.value as RecoveryState.Error).message)
        assertEquals(stableAfterClear, UserIdentityManager.getActiveUserId(context))

        vm.reset()
        assertEquals(RecoveryState.Idle, vm.state.value)
    }

    @Test
    fun postRecoveryConnectAndSync_usesRecoveredOldUserId_andRestoresSubscription() = runTest {
        val fakeApi = FakeRecoveryApiService()
        val fixedClock = object : TimeProvider {
            override fun wallClock(): Long = 1_750_000_000_000L
            override fun elapsedRealtime(): Long = 20_000L
        }
        val subRepo = SubscriptionRepository(
            db = db,
            apiServiceOverride = fakeApi,
            timeProvider = fixedClock
        )

        db.contactDao().insertContactIfAbsent(
            Contact(
                name = "عميل مهم",
                phone = "967770001112",
                originalPhone = "+967770001112",
                source = "واتساب",
                isSyncedToPhone = true
            )
        )

        // Simulate completed identity confirmation saving old_user_id and user opting into cloud contacts sync
        UserIdentityManager.saveUserIdentity(context, "USR-OLD12345")
        gamalsolutions.gamalprojects.autosavecontactscrm.managers.AppPreferences.setCloudContactsSyncEnabled(context, true)

        val outcome = subRepo.verifyCurrentSession(context)

        assertTrue(outcome.isAllowed)
        assertTrue(outcome.dbStatus is DbConnectionStatus.Connected)
        assertNotNull(outcome.activeInfo)
        assertEquals("USR-OLD12345", fakeApi.lastConnectRequest?.userId)
        assertEquals("USR-OLD12345", fakeApi.lastSyncClientsRequest?.userId)
        assertEquals(1, fakeApi.lastSyncClientsRequest?.clients?.size)
        assertEquals("CRM-PRO-12M", outcome.activeInfo?.code)
    }
}
