package gamalsolutions.gamalprojects.autosavecontactscrm

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.provider.Settings
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import gamalsolutions.gamalprojects.autosavecontactscrm.database.AppDatabase
import gamalsolutions.gamalprojects.autosavecontactscrm.database.DatabaseBackupHelper
import gamalsolutions.gamalprojects.autosavecontactscrm.database.SettingEntity
import gamalsolutions.gamalprojects.autosavecontactscrm.database.SubscriptionCodeEntity
import gamalsolutions.gamalprojects.autosavecontactscrm.managers.SubscriptionConstants
import gamalsolutions.gamalprojects.autosavecontactscrm.managers.TimeProvider
import gamalsolutions.gamalprojects.autosavecontactscrm.managers.UserIdentityManager
import gamalsolutions.gamalprojects.autosavecontactscrm.managers.UserNetworkSnapshot
import gamalsolutions.gamalprojects.autosavecontactscrm.network.ClientSyncBatchRequest
import gamalsolutions.gamalprojects.autosavecontactscrm.network.ConfirmRecoverIdentityRequest
import gamalsolutions.gamalprojects.autosavecontactscrm.network.ConfirmRecoverIdentityResponse
import gamalsolutions.gamalprojects.autosavecontactscrm.network.RecoverIdentityRequest
import gamalsolutions.gamalprojects.autosavecontactscrm.network.RecoverIdentityResponse
import gamalsolutions.gamalprojects.autosavecontactscrm.network.ResilientSubscriptionResponseAdapterFactory
import gamalsolutions.gamalprojects.autosavecontactscrm.network.SubscriptionActivateRequest
import gamalsolutions.gamalprojects.autosavecontactscrm.network.SubscriptionApiResponse
import gamalsolutions.gamalprojects.autosavecontactscrm.network.SubscriptionApiService
import gamalsolutions.gamalprojects.autosavecontactscrm.network.SubscriptionConnectRequest
import gamalsolutions.gamalprojects.autosavecontactscrm.network.SubscriptionReviewRequest
import gamalsolutions.gamalprojects.autosavecontactscrm.network.SubscriptionUsageRequest
import gamalsolutions.gamalprojects.autosavecontactscrm.network.SubscriptionVerifyRequest
import com.squareup.moshi.Moshi
import gamalsolutions.gamalprojects.autosavecontactscrm.network.FlexibleBooleanAdapterFactory
import gamalsolutions.gamalprojects.autosavecontactscrm.network.FlexibleIntAdapterFactory
import gamalsolutions.gamalprojects.autosavecontactscrm.network.FlexibleLongAdapterFactory
import gamalsolutions.gamalprojects.autosavecontactscrm.network.NullSafeStringAdapterFactory
import gamalsolutions.gamalprojects.autosavecontactscrm.repositories.ActivationResult
import gamalsolutions.gamalprojects.autosavecontactscrm.repositories.MigrationBindingResult
import gamalsolutions.gamalprojects.autosavecontactscrm.repositories.ReactivationResult
import gamalsolutions.gamalprojects.autosavecontactscrm.repositories.RestoreAccountResult
import gamalsolutions.gamalprojects.autosavecontactscrm.repositories.StorageCheckState
import gamalsolutions.gamalprojects.autosavecontactscrm.repositories.SubscriptionPlanTier
import gamalsolutions.gamalprojects.autosavecontactscrm.repositories.SubscriptionRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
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

private class FakeTimeProvider(
    initialWallClock: Long,
    initialElapsedRealtime: Long = 10_000L
) : TimeProvider {
    private var wall: Long = initialWallClock
    private var elapsed: Long = initialElapsedRealtime

    override fun wallClock(): Long = wall
    override fun elapsedRealtime(): Long = elapsed

    fun setWallClock(newWallMillis: Long) {
        wall = newWallMillis
    }

    fun advanceBy(deltaMillis: Long) {
        wall += deltaMillis
        elapsed += deltaMillis
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SubscriptionAccountRecoveryTest {

    private lateinit var context: Context
    private lateinit var db: AppDatabase
    private lateinit var clock: FakeTimeProvider

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("subscription_identity_prefs", Context.MODE_PRIVATE)
            .edit().clear().commit()
        context.getSharedPreferences("clock_guard_prefs", Context.MODE_PRIVATE)
            .edit().clear().commit()
        clock = FakeTimeProvider(initialWallClock = 1_750_000_000_000L, initialElapsedRealtime = 10_000L)
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun teardown() {
        db.close()
    }

    @Test
    fun `first activation binds normalized account generates one-time RCV secret stores hash and logs two events`() = runTest {
        Settings.Secure.putString(context.contentResolver, Settings.Secure.ANDROID_ID, "device_owner_1")
        val userId1 = UserIdentityManager.getStableUserId(context)
        val expiresAt = clock.wallClock() + 30L * 86_400_000L
        val repo = SubscriptionRepository(db, apiServiceOverride = stubApi("BIND-VIP-1", expiresAt), timeProvider = clock)

        val result = repo.activateSubscriptionCode(
            context = context,
            rawCode = "BIND-VIP-1",
            rawAccountInput = "  User.Name@Example.COM ",
            requireAccountBinding = true
        )
        assertTrue(result is ActivationResult.Success)
        val success = result as ActivationResult.Success
        val secret = success.generatedRecoverySecret
        assertNotNull(secret)
        assertTrue(secret!!.matches(Regex("^RCV-[23456789ABCDEFGHJKLMNPQRSTUVWXYZ]{4}-[23456789ABCDEFGHJKLMNPQRSTUVWXYZ]{4}$")))
        assertEquals("user.name@example.com", success.accountId)
        assertEquals(SubscriptionConstants.ACCOUNT_TYPE_EMAIL, success.accountType)

        val profile = db.userDeviceProfileDao().findByAccountId("user.name@example.com")
        assertNotNull(profile)
        assertEquals(userId1, profile!!.currentUserId)
        assertEquals(SubscriptionConstants.ACCOUNT_STATUS_ACTIVE, profile.accountStatus)
        assertEquals(SubscriptionConstants.hashRecoverySecret(secret), profile.recoverySecretHash)
        // Plaintext secret is NEVER persisted
        assertNotEquals(secret, profile.recoverySecretHash)

        val history = db.subscriptionAuditLogDao().getHistoryForAccountSync("user.name@example.com", 20)
        assertTrue(history.any { it.eventType == "CODE_ACTIVATED" })
        assertTrue(history.any { it.eventType == "ACCOUNT_CREATED" })
        assertTrue(repo.isSubscriptionActive(userId1, context, clock.wallClock()))

        // Second device attempting to register same email with a different code is rejected
        Settings.Secure.putString(context.contentResolver, Settings.Secure.ANDROID_ID, "device_intruder_2")
        val duplicateFail = repo.activateSubscriptionCode(
            context = context,
            rawCode = "OTHER-CODE-9",
            rawAccountInput = "USER.NAME@EXAMPLE.COM",
            requireAccountBinding = true
        )
        assertTrue(duplicateFail is ActivationResult.Failure)
        assertFalse((duplicateFail as ActivationResult.Failure).isConnectionError)
    }

    @Test
    fun `restore with wrong secret logs RESTORE_FAILED and returns failure`() = runTest {
        Settings.Secure.putString(context.contentResolver, Settings.Secure.ANDROID_ID, "device_wrong_secret")
        val expiresAt = clock.wallClock() + 30L * 86_400_000L
        val repo = SubscriptionRepository(db, apiServiceOverride = stubApi("CODE-A", expiresAt), timeProvider = clock)
        repo.activateSubscriptionCode(context, "CODE-A", "owner@mail.com", requireAccountBinding = true)

        val res = repo.restoreAccountBySecret(context, "RCV-DEAD-BEEF")
        assertTrue(res is RestoreAccountResult.Failed)
        assertEquals("رمز غير صحيح", (res as RestoreAccountResult.Failed).reason)

        val userId = UserIdentityManager.getStableUserId(context)
        val count = db.subscriptionAuditLogDao().countByEventType(userId, "RESTORE_FAILED")
        assertEquals(1, count)
    }

    @Test
    fun `restore on same device logs RESTORE_ALREADY_ACTIVE without suspending`() = runTest {
        Settings.Secure.putString(context.contentResolver, Settings.Secure.ANDROID_ID, "device_same_1")
        val expiresAt = clock.wallClock() + 30L * 86_400_000L
        val repo = SubscriptionRepository(db, apiServiceOverride = stubApi("CODE-SAME", expiresAt), timeProvider = clock)
        val activation = repo.activateSubscriptionCode(context, "CODE-SAME", "same@mail.com", requireAccountBinding = true) as ActivationResult.Success

        val res = repo.restoreAccountBySecret(context, activation.generatedRecoverySecret!!)
        assertTrue(res is RestoreAccountResult.AlreadyActive)
        val already = res as RestoreAccountResult.AlreadyActive
        assertFalse(already.isSuspended)
        assertTrue(already.message.contains("حسابك سليم"))

        assertEquals(1, db.subscriptionAuditLogDao().countByEventType("same@mail.com", "RESTORE_ALREADY_ACTIVE"))
        assertTrue(repo.isSubscriptionActive(UserIdentityManager.getStableUserId(context), context, clock.wallClock()))
    }

    @Test
    fun `restore on new device suspends old device prepares WhatsApp payload and admin reactivation restores only new device`() = runTest {
        // Device D1 activates
        Settings.Secure.putString(context.contentResolver, Settings.Secure.ANDROID_ID, "hw_device_d1")
        val d1Id = UserIdentityManager.getStableUserId(context)
        val expiresAt = clock.wallClock() + 10L * 86_400_000L
        val repo = SubscriptionRepository(db, apiServiceOverride = stubApi("TRANSFER-1", expiresAt), timeProvider = clock)
        val activation = repo.activateSubscriptionCode(context, "TRANSFER-1", "967774440982", requireAccountBinding = true) as ActivationResult.Success
        val secret = activation.generatedRecoverySecret!!
        assertEquals(SubscriptionConstants.ACCOUNT_TYPE_PHONE, activation.accountType)

        // Device D2 performs restore 5 minutes later
        clock.advanceBy(300_000L)
        Settings.Secure.putString(context.contentResolver, Settings.Secure.ANDROID_ID, "hw_device_d2")
        val d2Id = UserIdentityManager.getStableUserId(context)
        assertNotEquals(d1Id, d2Id)

        val restore = repo.restoreAccountBySecret(context, secret.lowercase())
        assertTrue(restore is RestoreAccountResult.SuspendedPendingVerification)
        val pending = restore as RestoreAccountResult.SuspendedPendingVerification
        assertEquals(d1Id, pending.oldUserId)
        assertEquals(d2Id, pending.newUserId)
        assertEquals(1, pending.restoreCount)
        assertFalse(pending.whatsappMessage.contains(d1Id))
        assertTrue(pending.whatsappMessage.contains(d2Id))
        assertTrue(pending.whatsappMessage.contains("الوقت المتبقي"))

        val profileAfterRestore = db.userDeviceProfileDao().findByAccountId(activation.accountId!!)!!
        assertEquals(d2Id, profileAfterRestore.currentUserId)
        assertEquals(SubscriptionConstants.ACCOUNT_STATUS_SUSPENDED, profileAfterRestore.accountStatus)
        assertEquals(1, profileAfterRestore.restoreCount)
        assertNotNull(profileAfterRestore.lastRestoredAt)
        assertNotNull(profileAfterRestore.suspendedAt)
        assertNotNull(profileAfterRestore.restoreRequestedAt)
        assertEquals(1, db.subscriptionAuditLogDao().countByEventType(activation.accountId!!, "RESTORE_SUCCESS"))
        assertEquals(1, db.subscriptionAuditLogDao().countByEventType(activation.accountId!!, "ACCOUNT_SUSPENDED"))

        // While suspended, BOTH D2 and D1 are blocked everywhere (including save & quick check & free tier bypass)
        assertFalse(repo.isSubscriptionActive(d2Id, context, clock.wallClock()))
        assertFalse(repo.isSubscriptionActive(d1Id, context, clock.wallClock()))
        assertFalse(repo.checkLocalAccessQuick(context).isAllowed)
        assertFalse(repo.canSaveNewContact(context))
        assertFalse(repo.verifyCurrentSession(context).isAllowed)

        // Admin reactivates account
        clock.advanceBy(60_000L)
        val reactivate = repo.reactivateAccount(context, activation.accountId, reactivatedBy = "ADMIN")
        assertTrue(reactivate is ReactivationResult.Success)
        val reactivatedProf = (reactivate as ReactivationResult.Success).profile
        assertEquals(SubscriptionConstants.ACCOUNT_STATUS_ACTIVE, reactivatedProf.accountStatus)
        assertNull(reactivatedProf.suspendedAt)
        assertEquals(1, db.subscriptionAuditLogDao().countByEventType(activation.accountId!!, "ACCOUNT_REACTIVATED"))

        // D2 regains active access; D1 stays permanently locked out!
        assertTrue(repo.isSubscriptionActive(d2Id, context, clock.wallClock()))
        assertTrue(repo.canSaveNewContact(context))
        assertFalse(repo.isSubscriptionActive(d1Id, context, clock.wallClock()))
    }

    @Test
    fun `clock tampering of -10 minutes blocks access and logs CLOCK_TAMPERING`() = runTest {
        Settings.Secure.putString(context.contentResolver, Settings.Secure.ANDROID_ID, "hw_clock_test")
        val userId = UserIdentityManager.getStableUserId(context)
        val expiresAt = clock.wallClock() + 30L * 86_400_000L
        val repo = SubscriptionRepository(db, apiServiceOverride = stubApi("CLOCK-1", expiresAt), timeProvider = clock)
        repo.activateSubscriptionCode(context, "CLOCK-1", "clock@mail.com", requireAccountBinding = true)

        assertTrue(repo.isSubscriptionActive(userId, context, clock.wallClock()))

        // Roll system wall clock backwards by 10 minutes while elapsedRealtime barely moved
        clock.setWallClock(clock.wallClock() - 10 * 60_000L)
        assertFalse(repo.isSubscriptionActive(userId, context, clock.wallClock()))
        assertFalse(repo.checkLocalAccessQuick(context).isAllowed)
        assertFalse(repo.canSaveNewContact(context))
        assertEquals(1, db.subscriptionAuditLogDao().countByEventType("clock@mail.com", "CLOCK_TAMPERING"))
    }

    @Test
    fun `subscription expiry marks expired and logs SUBSCRIPTION_EXPIRED strictly once`() = runTest {
        Settings.Secure.putString(context.contentResolver, Settings.Secure.ANDROID_ID, "hw_expiry_once")
        val userId = UserIdentityManager.getStableUserId(context)
        val expiresAt = clock.wallClock() + 3_600_000L // +1 hour
        val repo = SubscriptionRepository(db, apiServiceOverride = stubApi("EXP-ONCE", expiresAt), timeProvider = clock)
        repo.activateSubscriptionCode(context, "EXP-ONCE", "expire@mail.com", requireAccountBinding = true)

        assertTrue(repo.isSubscriptionActive(userId, context, clock.wallClock()))

        // Advance clock past expiration and check repeatedly
        clock.setWallClock(expiresAt + 5_000L)
        assertFalse(repo.isSubscriptionActive(userId, context, clock.wallClock()))
        assertFalse(repo.isSubscriptionActive(userId, context, clock.wallClock() + 10_000L))
        // Subscription activeInfo is cleared cleanly; once free quota is exhausted, quick check blocks access
        assertNull(repo.checkLocalAccessQuick(context).activeInfo)
        db.settingDao().insertSetting(
            gamalsolutions.gamalprojects.autosavecontactscrm.database.SettingEntity(
                "free_tier_exhausted",
                "1"
            )
        )
        assertFalse(repo.checkLocalAccessQuick(context).isAllowed)

        val profile = db.userDeviceProfileDao().findByAccountId("expire@mail.com")!!
        assertEquals(SubscriptionConstants.ACCOUNT_STATUS_EXPIRED, profile.accountStatus)
        assertEquals(1, db.subscriptionAuditLogDao().countByEventType("expire@mail.com", "SUBSCRIPTION_EXPIRED"))
    }

    @Test
    fun `direct migration v4 to v5 preserves data backfills existing subscribers and supports backup helper`() = runTest {
        val dbName = "migration_v4_to_v5_test.db"
        val dbFile = context.getDatabasePath(dbName)
        dbFile.parentFile?.mkdirs()
        if (dbFile.exists()) dbFile.delete()

        val sqlite = SQLiteDatabase.openOrCreateDatabase(dbFile, null)
        try {
            sqlite.execSQL(
                "CREATE TABLE `contacts_table` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `phone` TEXT NOT NULL, `originalPhone` TEXT NOT NULL, `source` TEXT NOT NULL, `timestamp` INTEGER NOT NULL, `lastActivity` INTEGER NOT NULL, `interactionCount` INTEGER NOT NULL, `isSyncedToPhone` INTEGER NOT NULL)"
            )
            sqlite.execSQL("CREATE UNIQUE INDEX `index_contacts_table_phone` ON `contacts_table` (`phone`)")
            sqlite.execSQL(
                "CREATE TABLE `logs_table` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `phone` TEXT NOT NULL, `source` TEXT NOT NULL, `status` TEXT NOT NULL, `timestamp` INTEGER NOT NULL, `details` TEXT NOT NULL)"
            )
            sqlite.execSQL(
                "CREATE TABLE `events_table` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `phone` TEXT NOT NULL, `type` TEXT NOT NULL, `timestamp` INTEGER NOT NULL, `content` TEXT NOT NULL)"
            )
            sqlite.execSQL("CREATE TABLE `settings_table` (`key` TEXT NOT NULL, `value` TEXT NOT NULL, PRIMARY KEY(`key`))")
            sqlite.execSQL(
                """
                CREATE TABLE `subscription_codes_table` (
                    `code` TEXT NOT NULL, `label` TEXT NOT NULL, `durationMinutes` INTEGER NOT NULL,
                    `isLifetime` INTEGER NOT NULL, `isSubscribed` INTEGER NOT NULL, `isActive` INTEGER NOT NULL,
                    `isTrial` INTEGER NOT NULL, `maxContacts` INTEGER, `usedContacts` INTEGER NOT NULL,
                    `enforceIpLock` INTEGER NOT NULL, `preventDuplicatePerDevice` INTEGER NOT NULL,
                    `boundUserId` TEXT, `boundAndroidId` TEXT, `boundIpAddress` TEXT, `boundDeviceModel` TEXT,
                    `activatedAt` INTEGER, `expiresAt` INTEGER, `createdAt` INTEGER NOT NULL, `sourceType` TEXT NOT NULL,
                    PRIMARY KEY(`code`)
                )
                """.trimIndent()
            )
            sqlite.execSQL(
                """
                CREATE TABLE `user_device_profiles_table` (
                    `userId` TEXT NOT NULL, `androidId` TEXT NOT NULL, `installUuid` TEXT NOT NULL,
                    `deviceModel` TEXT NOT NULL, `osVersion` TEXT NOT NULL,
                    `activeCode` TEXT, `redeemedCodesHistory` TEXT NOT NULL,
                    `firstSeenAt` INTEGER NOT NULL, `lastSeenAt` INTEGER NOT NULL,
                    PRIMARY KEY(`userId`)
                )
                """.trimIndent()
            )
            sqlite.execSQL(
                """
                CREATE TABLE `subscription_audit_logs_table` (
                    `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `codeEntered` TEXT NOT NULL,
                    `userId` TEXT NOT NULL, `ipAddress` TEXT NOT NULL, `deviceModel` TEXT NOT NULL,
                    `status` TEXT NOT NULL, `message` TEXT NOT NULL, `timestamp` INTEGER NOT NULL
                )
                """.trimIndent()
            )
            sqlite.execSQL(
                """
                CREATE TABLE `user_network_events` (
                    `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `userId` TEXT NOT NULL,
                    `publicIp` TEXT NOT NULL, `localIp` TEXT NOT NULL, `locationInfo` TEXT NOT NULL,
                    `networkType` TEXT NOT NULL, `recordedAt` INTEGER NOT NULL
                )
                """.trimIndent()
            )
            sqlite.execSQL("CREATE INDEX `index_user_network_events_userId` ON `user_network_events` (`userId`)")
            sqlite.execSQL("CREATE INDEX `index_user_network_events_userId_recordedAt` ON `user_network_events` (`userId`, `recordedAt`)")
            sqlite.execSQL(
                "INSERT INTO `subscription_codes_table` VALUES ('LEGACY-5M', 'باقة 5 أشهر', 216000, 0, 1, 1, 0, 500, 7, 0, 1, 'USR-OLD1', 'aid-old1', '1.2.3.4', 'Galaxy A55', 1700000000000, 1900000000000, 1700000000000, 'SERVER_API')"
            )
            sqlite.execSQL(
                "INSERT INTO `user_device_profiles_table` VALUES ('USR-OLD1', 'aid-old1', 'uuid-old1', 'Galaxy A55', 'Android 14', 'LEGACY-5M', 'LEGACY-5M', 1700000000000, 1700500000000)"
            )
            sqlite.version = 4
        } finally {
            sqlite.close()
        }

        val backup = DatabaseBackupHelper.backupDatabaseFiles(context, tag = "test_pre_upgrade", dbName = dbName)
        assertTrue(backup.copiedFiles.any { it.name.contains(dbName) })

        val migratedDb = Room.databaseBuilder(context, AppDatabase::class.java, dbName)
            .addMigrations(AppDatabase.MIGRATION_4_5)
            .allowMainThreadQueries()
            .build()
        try {
            val profile = migratedDb.userDeviceProfileDao().getProfile("USR-OLD1")!!
            assertEquals("USR-OLD1", profile.currentUserId)
            assertEquals("USR-OLD1", profile.accountId)
            assertEquals("pending", profile.accountType)
            assertEquals("active", profile.accountStatus)
            assertEquals(1700000000000L, profile.subscriptionStartedAt)
            assertEquals(1900000000000L, profile.subscriptionExpiresAt)
            assertTrue("Expected positive remainingMinutes after MIGRATION_4_5 backfill", profile.remainingMinutes > 0L)
            assertEquals("USR-OLD1", migratedDb.subscriptionCodeDao().getCode("LEGACY-5M")!!.boundAccountId)

            // Phase 9: Upgraded pending user binds email and receives recovery secret + ACCOUNT_CREATED event
            Settings.Secure.putString(context.contentResolver, Settings.Secure.ANDROID_ID, "aid-old1")
            val confirmingApi = object : SubscriptionApiService {
                override suspend fun activateCode(authorization: String?, apiKey: String?, request: SubscriptionActivateRequest) = error("unused")
                override suspend fun verifySession(authorization: String?, apiKey: String?, request: SubscriptionVerifyRequest) = error("unused")
                override suspend fun reportUsage(authorization: String?, apiKey: String?, request: SubscriptionUsageRequest) = error("unused")
                override suspend fun connectAndSyncUser(authorization: String?, apiKey: String?, request: SubscriptionConnectRequest) =
                    Response.success(SubscriptionApiResponse(valid = true, isSubscribed = true, isActive = true, success = true))
                override suspend fun submitReviewRequest(authorization: String?, apiKey: String?, request: SubscriptionReviewRequest) = error("unused")
                override suspend fun syncClients(authorization: String?, apiKey: String?, request: ClientSyncBatchRequest) = error("unused")
                override suspend fun recoverIdentity(authorization: String?, apiKey: String?, request: RecoverIdentityRequest) = error("unused")
                override suspend fun confirmRecoverIdentity(authorization: String?, apiKey: String?, request: ConfirmRecoverIdentityRequest) = error("unused")
            }
            val repo = SubscriptionRepository(migratedDb, timeProvider = clock, apiServiceOverride = confirmingApi)
            // Bind via explicit profile match for the upgraded user
            val migratedId = profile.userId
            val legacySnapshot = UserIdentityManager.getCachedSnapshot(context).copy(userId = migratedId, androidId = "aid-old1")
            UserIdentityManager.upsertIdentityProfileOnly(migratedDb, legacySnapshot)

            // Ensure completing migration for current user works cleanly
            Settings.Secure.putString(context.contentResolver, Settings.Secure.ANDROID_ID, "aid_upgrade_live")
            val liveUid = UserIdentityManager.getStableUserId(context)
            migratedDb.userDeviceProfileDao().upsertProfile(
                profile.copy(userId = liveUid, currentUserId = liveUid, accountId = liveUid)
            )
            val migrationResult = repo.completeExistingUserMigration(context, "upgraded@example.com")
            assertTrue(migrationResult is MigrationBindingResult.Success)
            val bound = migrationResult as MigrationBindingResult.Success
            assertEquals("upgraded@example.com", bound.accountId)
            assertEquals(SubscriptionConstants.ACCOUNT_TYPE_EMAIL, bound.accountType)
            assertNotNull(bound.generatedRecoverySecret)
            assertTrue(bound.generatedRecoverySecret!!.startsWith("RCV-"))

            val logs = migratedDb.subscriptionAuditLogDao().getHistoryForAccountSync("upgraded@example.com", 20)
            assertTrue(logs.any { it.eventType == "ACCOUNT_CREATED" })
        } finally {
            migratedDb.close()
            dbFile.delete()
            backup.copiedFiles.forEach { it.delete() }
        }
    }

    @Test
    fun `NETWORK_CHANGED audit logging is rate-limited to max once per hour`() = runTest {
        Settings.Secure.putString(context.contentResolver, Settings.Secure.ANDROID_ID, "hw_net_ratelimit")
        val uid = UserIdentityManager.getStableUserId(context)
        val t0 = clock.wallClock()
        val snap1 = UserNetworkSnapshot(uid, "hw_net_ratelimit", "u1", "10.0.0.1", "192.168.1.2", "Sanaa", "Pixel", "15", "Wi-Fi", t0)
        UserIdentityManager.upsertIdentityProfileOnly(db, snap1)
        assertTrue(UserIdentityManager.recordNetworkEventIfChanged(context, db, snap1, t0))

        // First network change -> inserts 1 NETWORK_CHANGED audit log
        val snap2 = snap1.copy(publicIp = "10.0.0.2", networkType = "بيانات الهاتف", capturedAt = t0 + 120_000L)
        assertTrue(UserIdentityManager.recordNetworkEventIfChanged(context, db, snap2, snap2.capturedAt))
        assertEquals(1, db.subscriptionAuditLogDao().countByEventType(uid, "NETWORK_CHANGED"))

        // Second change 10 minutes later (< 1 hour) -> event inserted in user_network_events, audit log rate-limited!
        val snap3 = snap2.copy(publicIp = "10.0.0.3", networkType = "VPN", capturedAt = t0 + 600_000L)
        assertTrue(UserIdentityManager.recordNetworkEventIfChanged(context, db, snap3, snap3.capturedAt))
        assertEquals(1, db.subscriptionAuditLogDao().countByEventType(uid, "NETWORK_CHANGED"))

        // Third change > 1 hour later -> second NETWORK_CHANGED audit log allowed
        val snap4 = snap3.copy(publicIp = "10.0.0.4", networkType = "Wi-Fi", capturedAt = t0 + 4_000_000L)
        assertTrue(UserIdentityManager.recordNetworkEventIfChanged(context, db, snap4, snap4.capturedAt))
        assertEquals(2, db.subscriptionAuditLogDao().countByEventType(uid, "NETWORK_CHANGED"))
    }

    @Test
    fun `reinstall with same ANDROID_ID recovers subscription via connect plus verify even when connect omits valid and expires_at`() = runTest {
        Settings.Secure.putString(context.contentResolver, Settings.Secure.ANDROID_ID, "hw_reinstall_same_id")
        val sameUserId = UserIdentityManager.getStableUserId(context)
        val activatedAt = clock.wallClock() - 2L * 86_400_000L
        val expectedExpiresAt = activatedAt + 30L * 86_400_000L
        var verifyCalls = 0

        val reinstallApi = object : SubscriptionApiService {
            override suspend fun connectAndSyncUser(
                authorization: String?,
                apiKey: String?,
                request: SubscriptionConnectRequest
            ): Response<SubscriptionApiResponse> = Response.success(
                // Simulate backend /connect returning active_code & subscribed flags WITHOUT valid=true or expires_at
                SubscriptionApiResponse(
                    valid = false,
                    isSubscribed = true,
                    isActive = true,
                    activeCode = "SUB-REINST-1M",
                    freeTierExhausted = true,
                    freeContactsUsed = 100,
                    boundUserId = request.userId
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
            ): Response<SubscriptionApiResponse> {
                verifyCalls++
                assertEquals("SUB-REINST-1M", request.code)
                assertEquals(sameUserId, request.userId)
                return Response.success(
                    SubscriptionApiResponse(
                        valid = true,
                        isSubscribed = true,
                        isActive = true,
                        code = request.code,
                        planType = "1_MONTH",
                        durationMonths = 1,
                        activatedAt = activatedAt,
                        expiresAt = expectedExpiresAt,
                        boundUserId = sameUserId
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

        // Local DB is completely wiped (simulating accidental uninstall + reinstall with same ANDROID_ID)
        val repo = SubscriptionRepository(db, apiServiceOverride = reinstallApi, timeProvider = clock)
        val outcome = repo.verifyCurrentSession(context)

        assertEquals(1, verifyCalls)
        assertTrue(outcome.isAllowed)
        assertNotNull(outcome.activeInfo)
        assertEquals("SUB-REINST-1M", outcome.activeInfo!!.code)
        assertEquals(SubscriptionPlanTier.ONE_MONTH, outcome.activeInfo!!.planTier)
        assertEquals(expectedExpiresAt, outcome.activeInfo!!.expiresAt)
        assertTrue(repo.canSaveNewContact(context))
        assertTrue(repo.isSubscriptionActive(sameUserId, context, clock.wallClock()))
    }

    @Test
    fun `reinstall manual code re-entry falls back to verifySession for same userId and rejects different userId`() = runTest {
        Settings.Secure.putString(context.contentResolver, Settings.Secure.ANDROID_ID, "hw_reenter_code")
        val sameUserId = UserIdentityManager.getStableUserId(context)
        val expectedExpiresAt = clock.wallClock() + 30L * 86_400_000L
        var verifyBoundOwner = sameUserId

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
                // Server rejects /activate with 409 because this code was already activated before uninstall
                val errBody = """{"message":"الكود مفعل مسبقاً"}"""
                    .toResponseBody("application/json".toMediaTypeOrNull())
                return Response.error(409, errBody)
            }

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
                    planType = "1_MONTH",
                    durationMonths = 1,
                    activatedAt = clock.wallClock(),
                    expiresAt = expectedExpiresAt,
                    boundUserId = verifyBoundOwner
                )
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

        val repo = SubscriptionRepository(db, apiServiceOverride = api, timeProvider = clock)

        // 1. Different userId in verifySession -> MUST stay strictly rejected
        verifyBoundOwner = "USR-OTHER-999"
        val rejected = repo.activateSubscriptionCode(
            context = context,
            rawCode = "CODE-REENTER-1M",
            rawAccountInput = "owner@example.com",
            requireAccountBinding = true
        )
        assertTrue(rejected is ActivationResult.Failure)

        // 2. Matching userId -> recovers active 1-month subscription seamlessly
        verifyBoundOwner = sameUserId
        val recovered = repo.activateSubscriptionCode(
            context = context,
            rawCode = "CODE-REENTER-1M",
            rawAccountInput = "owner@example.com",
            requireAccountBinding = true
        )
        assertTrue(recovered is ActivationResult.Success)
        val info = (recovered as ActivationResult.Success).info
        assertEquals(SubscriptionPlanTier.ONE_MONTH, info.planTier)
        assertEquals(expectedExpiresAt, info.expiresAt)
        assertTrue(repo.isSubscriptionActive(sameUserId, context, clock.wallClock()))
    }

    @Test
    fun `one-month code stays 1 month across navigation and minimal verify sync and never expands into 12 months`() = runTest {
        Settings.Secure.putString(context.contentResolver, Settings.Secure.ANDROID_ID, "hw_one_month_stable")
        val now = clock.wallClock()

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
            ): Response<SubscriptionApiResponse> = Response.success(
                SubscriptionApiResponse(
                    valid = true,
                    isSubscribed = true,
                    isActive = true,
                    code = request.code,
                    // Intentionally includes digits '1' and '2' ("1_MONTH" + "عرض 2") to ensure cleanNumber concatenation cannot misclassify as 12 months!
                    planType = "1_MONTH",
                    planLabel = "باقة 1 شهر - عرض 2",
                    durationMonths = 1,
                    activatedAt = now,
                    boundUserId = request.userId
                )
            )

            override suspend fun verifySession(
                authorization: String?,
                apiKey: String?,
                request: SubscriptionVerifyRequest
            ): Response<SubscriptionApiResponse> = Response.success(
                // Minimal /verify payload omitting expiresAt and durationMonths during background navigation sync
                SubscriptionApiResponse(
                    valid = true,
                    isSubscribed = true,
                    isActive = true,
                    code = request.code,
                    planType = "SUBSCRIBED",
                    planLabel = "",
                    durationMonths = 0,
                    boundUserId = request.userId
                )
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

        val repo = SubscriptionRepository(db, apiServiceOverride = api, timeProvider = clock)
        val act = repo.activateSubscriptionCode(
            context = context,
            rawCode = "ONE-MONTH-CODE",
            rawAccountInput = "967771234567",
            requireAccountBinding = true
        )
        assertTrue(act is ActivationResult.Success)
        val initialInfo = (act as ActivationResult.Success).info
        assertEquals(SubscriptionPlanTier.ONE_MONTH, initialInfo.planTier)
        val initialDays = (initialInfo.expiresAt!! - initialInfo.activatedAt) / 86_400_000L
        assertTrue("Expected ~30 days on activation, got $initialDays", initialDays in 28L..31L)

        // Simulate navigating in the app and returning while periodic verifyCurrentSession runs
        clock.advanceBy(60_000L)
        val afterSync = repo.verifyCurrentSession(context)
        assertTrue(afterSync.isAllowed)
        assertNotNull(afterSync.activeInfo)
        assertEquals(SubscriptionPlanTier.ONE_MONTH, afterSync.activeInfo!!.planTier)
        assertEquals(initialInfo.expiresAt, afterSync.activeInfo!!.expiresAt)
        val daysAfterSync = (afterSync.activeInfo!!.expiresAt!! - afterSync.activeInfo!!.activatedAt) / 86_400_000L
        assertTrue("Expected ~30 days after sync, got $daysAfterSync", daysAfterSync in 28L..31L)

        // Also check checkLocalAccessQuick & observeActiveSubscription stream
        val quick = repo.checkLocalAccessQuick(context)
        assertNotNull(quick.activeInfo)
        assertEquals(SubscriptionPlanTier.ONE_MONTH, quick.activeInfo!!.planTier)
        assertEquals(initialInfo.expiresAt, quick.activeInfo!!.expiresAt)

        val live = repo.observeActiveSubscription().first()
        assertNotNull(live)
        assertEquals(SubscriptionPlanTier.ONE_MONTH, live!!.planTier)
        assertEquals(initialInfo.expiresAt, live.expiresAt)

        // Verify Postgres timestamp formats parse cleanly via FlexibleLongAdapterFactory
        val moshi = com.squareup.moshi.Moshi.Builder().add(FlexibleLongAdapterFactory()).build()
        val adapter = moshi.adapter(SubscriptionApiResponse::class.java)
        val parsedPg = adapter.fromJson(
            """{"valid":true,"is_subscribed":true,"is_active":true,"active_code":"PG-1M","activated_at":"2026-05-01 10:00:00+00","expires_at":"2026-06-01 10:00:00.5+00"}"""
        )
        assertNotNull(parsedPg)
        assertEquals("PG-1M", parsedPg!!.resolvedCode())
        assertNotNull(parsedPg.activatedAt)
        assertNotNull(parsedPg.resolvedExpiresAt())
        val pgDays = (parsedPg.resolvedExpiresAt()!! - parsedPg.activatedAt!!) / 86_400_000L
        assertEquals(31L, pgDays)
    }

    @Test
    fun `stale 12-month local cache self-heals to 1-month and alternative backend keys parse cleanly`() = runTest {
        val baseNow = 1_780_000_000_000L
        val clock = FakeTimeProvider(initialWallClock = baseNow)
        val stableUid = UserIdentityManager.getStableUserId(context)
        val oneMonthExpiry = baseNow + 30L * 86_400_000L
        val staleOneYearExpiry = baseNow + 365L * 86_400_000L

        // Simulate stale pre-fix DB state (12 months cached locally)
        db.subscriptionCodeDao().upsertCode(
            SubscriptionCodeEntity(
                code = "STALE-1M",
                label = "باقة 12 شهراً",
                durationMinutes = 525_600L,
                isSubscribed = true,
                isActive = true,
                boundUserId = stableUid,
                activatedAt = baseNow,
                expiresAt = staleOneYearExpiry
            )
        )
        db.settingDao().insertSetting(SettingEntity("active_subscription_code", "STALE-1M"))
        UserIdentityManager.upsertIdentityProfileOnly(
            db = db,
            snapshot = UserIdentityManager.getCachedSnapshot(context, baseNow),
            activeCode = "STALE-1M"
        )

        // Server /connect returns duration="1_month" while /verify returns ONLY expires_at (no duration_months/plan_label)
        val healingApi = object : SubscriptionApiService {
            override suspend fun connectAndSyncUser(
                authorization: String?,
                apiKey: String?,
                request: SubscriptionConnectRequest
            ): Response<SubscriptionApiResponse> = Response.success(
                SubscriptionApiResponse(
                    valid = true,
                    isSubscribed = true,
                    isActive = true,
                    activeCode = "STALE-1M",
                    duration = "1_month"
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
            ): Response<SubscriptionApiResponse> = Response.success(
                SubscriptionApiResponse(
                    valid = true,
                    isSubscribed = true,
                    isActive = true,
                    code = "STALE-1M",
                    expiresAt = oneMonthExpiry,
                    boundUserId = stableUid
                )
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

        val repo = SubscriptionRepository(db, apiServiceOverride = healingApi, timeProvider = clock)
        val outcome = repo.verifyCurrentSession(context)
        assertTrue(outcome.isAllowed)
        assertNotNull(outcome.activeInfo)
        assertEquals(SubscriptionPlanTier.ONE_MONTH, outcome.activeInfo!!.planTier)
        assertEquals("باقة شهر واحد", outcome.activeInfo!!.label)
        assertEquals(oneMonthExpiry, outcome.activeInfo!!.expiresAt)

        // Verify persisted DB row was self-healed away from 12 months
        val healedEntity = db.subscriptionCodeDao().getCode("STALE-1M")
        assertNotNull(healedEntity)
        assertEquals("باقة شهر واحد", healedEntity!!.label)
        assertEquals(oneMonthExpiry, healedEntity.expiresAt)
        assertTrue(healedEntity.durationMinutes in 40_000L..45_000L)

        // Verify alternative JSON keys ("duration": 1 with "period": "monthly", "valid_until") parse properly
        val moshi = com.squareup.moshi.Moshi.Builder().add(FlexibleLongAdapterFactory()).build()
        val adapter = moshi.adapter(SubscriptionApiResponse::class.java)
        val altParsed = adapter.fromJson(
            """{"valid":true,"is_subscribed":true,"is_active":true,"subscriptionCode":"ALT-1M","duration":1,"period":"monthly","valid_until":"2026-06-01T10:00:00.123456Z"}"""
        )
        assertNotNull(altParsed)
        assertEquals("ALT-1M", altParsed!!.resolvedCode())
        assertEquals(1, altParsed.resolvedDurationMonths())
        assertNotNull(altParsed.resolvedExpiresAt())

        // Verify nested object duration {"value":1,"unit":"month"} parses as 1 month
        val nestedParsed = adapter.fromJson(
            """{"valid":true,"is_subscribed":true,"is_active":true,"code":"OBJ-1M","duration":{"value":1,"unit":"month"}}"""
        )
        assertNotNull(nestedParsed)
        assertEquals(1, nestedParsed!!.resolvedDurationMonths())
    }

    @Test
    fun `remainingMinutes stays synced in DB across time progression and stale activatedAt never inflates 1-month to 12-month`() = runTest {
        val baseNow = 1_780_000_000_000L
        val clock = FakeTimeProvider(initialWallClock = baseNow)
        val stableUid = UserIdentityManager.getStableUserId(context)
        val oneMonthExpiry = baseNow + 30L * 86_400_000L
        val staleActivatedAt = baseNow - 335L * 86_400_000L
        val staleOneYearExpiry = baseNow + 365L * 86_400_000L

        // Pre-seed stale 12-month cache where old activatedAt + new 30d expiry would have summed to 365 days!
        db.subscriptionCodeDao().upsertCode(
            SubscriptionCodeEntity(
                code = "HEAL-SPAN-1M",
                label = "باقة 12 شهراً",
                durationMinutes = 525_600L,
                isSubscribed = true,
                isActive = true,
                boundUserId = stableUid,
                activatedAt = staleActivatedAt,
                expiresAt = staleOneYearExpiry
            )
        )
        db.settingDao().insertSetting(SettingEntity("active_subscription_code", "HEAL-SPAN-1M"))
        UserIdentityManager.upsertIdentityProfileOnly(
            db = db,
            snapshot = UserIdentityManager.getCachedSnapshot(context, baseNow),
            activeCode = "HEAL-SPAN-1M"
        )

        // /connect only sends generic plan_type="SUBSCRIBED" + durationUnit/Value, while /verify only sends expiresAt + planType="SUBSCRIBED"
        val api = object : SubscriptionApiService {
            override suspend fun connectAndSyncUser(
                authorization: String?,
                apiKey: String?,
                request: SubscriptionConnectRequest
            ): Response<SubscriptionApiResponse> = Response.success(
                SubscriptionApiResponse(
                    valid = true,
                    isSubscribed = true,
                    isActive = true,
                    activeCode = "HEAL-SPAN-1M",
                    planType = "SUBSCRIBED",
                    durationUnit = "month",
                    durationValue = 1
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
            ): Response<SubscriptionApiResponse> = Response.success(
                SubscriptionApiResponse(
                    valid = true,
                    isSubscribed = true,
                    isActive = true,
                    code = "HEAL-SPAN-1M",
                    planType = "SUBSCRIBED",
                    expiresAt = oneMonthExpiry,
                    boundUserId = stableUid
                )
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

        val repo = SubscriptionRepository(db, apiServiceOverride = api, timeProvider = clock)
        val outcome = repo.verifyCurrentSession(context)
        assertTrue(outcome.isAllowed)
        assertEquals(SubscriptionPlanTier.ONE_MONTH, outcome.activeInfo!!.planTier)
        assertEquals("باقة شهر واحد", outcome.activeInfo!!.label)
        assertEquals(oneMonthExpiry, outcome.activeInfo!!.expiresAt)

        // Initial remainingMinutes persisted in user_device_profiles_table (~43,200 mins = 30 days)
        val initialProfile = db.userDeviceProfileDao().findByCurrentOrOriginalUserId(stableUid)!!
        assertEquals(oneMonthExpiry, initialProfile.subscriptionExpiresAt)
        assertEquals(43_200L, initialProfile.remainingMinutes)

        // Advance clock by 5 days -> offline/local checks and minute refresh must update remainingMinutes in DB!
        clock.setWallClock(baseNow + 5L * 86_400_000L)
        val quickAfter5Days = repo.checkLocalAccessQuick(context)
        assertTrue(quickAfter5Days.isAllowed)
        assertEquals(SubscriptionPlanTier.ONE_MONTH, quickAfter5Days.activeInfo!!.planTier)
        val profileAfter5Days = db.userDeviceProfileDao().findByCurrentOrOriginalUserId(stableUid)!!
        assertEquals(25L * 1440L, profileAfter5Days.remainingMinutes)

        // Advance clock by 2 more hours via refreshStoredRemainingMinutes
        clock.setWallClock(baseNow + 5L * 86_400_000L + 120L * 60_000L)
        repo.refreshStoredRemainingMinutes(stableUid, clock.wallClock())
        val profileAfter2Hours = db.userDeviceProfileDao().findByCurrentOrOriginalUserId(stableUid)!!
        assertEquals(25L * 1440L - 120L, profileAfter2Hours.remainingMinutes)
    }

    @Test
    fun `elapsed and remaining subscription durations are sent in connect, verify, and usage requests`() = runTest {
        val baseNow = 1_780_000_000_000L
        val clock = FakeTimeProvider(initialWallClock = baseNow)
        Settings.Secure.putString(context.contentResolver, Settings.Secure.ANDROID_ID, "hw_elapsed_sync")
        val stableUid = UserIdentityManager.getStableUserId(context)
        val oneMonthExpiry = baseNow + 30L * 86_400_000L

        val capturedConnect = mutableListOf<SubscriptionConnectRequest>()
        val capturedVerify = mutableListOf<SubscriptionVerifyRequest>()
        val capturedUsage = mutableListOf<SubscriptionUsageRequest>()

        val telemetryApi = object : SubscriptionApiService {
            override suspend fun connectAndSyncUser(
                authorization: String?,
                apiKey: String?,
                request: SubscriptionConnectRequest
            ): Response<SubscriptionApiResponse> {
                capturedConnect.add(request)
                return Response.success(SubscriptionApiResponse(valid = true, isSubscribed = true, isActive = true))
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
                    planType = "1_MONTH",
                    durationMonths = 1,
                    activatedAt = baseNow,
                    expiresAt = oneMonthExpiry,
                    boundUserId = stableUid,
                    accountId = request.accountId,
                    email = request.email
                )
            )

            override suspend fun verifySession(
                authorization: String?,
                apiKey: String?,
                request: SubscriptionVerifyRequest
            ): Response<SubscriptionApiResponse> {
                capturedVerify.add(request)
                return Response.success(
                    SubscriptionApiResponse(
                        valid = true,
                        isSubscribed = true,
                        isActive = true,
                        code = request.code,
                        planType = "1_MONTH",
                        durationMonths = 1,
                        activatedAt = baseNow,
                        expiresAt = oneMonthExpiry,
                        boundUserId = stableUid
                    )
                )
            }

            override suspend fun reportUsage(
                authorization: String?,
                apiKey: String?,
                request: SubscriptionUsageRequest
            ): Response<SubscriptionApiResponse> {
                capturedUsage.add(request)
                return Response.success(SubscriptionApiResponse(valid = true))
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

        val repo = SubscriptionRepository(db, apiServiceOverride = telemetryApi, timeProvider = clock)
        val act = repo.activateSubscriptionCode(
            context = context,
            rawCode = "ELAPSED-1M",
            rawAccountInput = "subscriber@example.com",
            requireAccountBinding = true
        )
        assertTrue(act is ActivationResult.Success)

        // Advance time by exactly 90 minutes and 30 seconds
        val elapsedMs = 90L * 60_000L + 30_000L
        clock.advanceBy(elapsedMs)

        val verifyOutcome = repo.verifyCurrentSession(context)
        assertTrue(verifyOutcome.isAllowed)

        assertTrue(repo.recordContactSaved(context))

        val lastConnect = capturedConnect.last()
        assertEquals(90L, lastConnect.elapsedMinutes)
        assertEquals(5430L, lastConnect.elapsedSeconds)
        assertEquals(baseNow, lastConnect.subscriptionStartedAt)
        assertEquals(oneMonthExpiry, lastConnect.subscriptionExpiresAt)
        assertEquals((oneMonthExpiry - (baseNow + elapsedMs)) / 60_000L, lastConnect.remainingMinutes)
        assertEquals("subscriber@example.com", lastConnect.email)

        val lastVerify = capturedVerify.last()
        assertEquals(90L, lastVerify.elapsedMinutes)
        assertEquals(5430L, lastVerify.elapsedSeconds)
        assertEquals("subscriber@example.com", lastVerify.accountId)

        val lastUsage = capturedUsage.last()
        assertEquals(90L, lastUsage.elapsedMinutes)
        assertEquals(5430L, lastUsage.elapsedSeconds)
        assertEquals(baseNow, lastUsage.subscriptionStartedAt)
        assertEquals(oneMonthExpiry, lastUsage.subscriptionExpiresAt)
        assertEquals("subscriber@example.com", lastUsage.email)
    }

    @Test
    fun `text-only monthly response heals stale 12-month cache and never becomes annual`() = runTest {
        val baseNow = 1_780_000_000_000L
        val clock = FakeTimeProvider(initialWallClock = baseNow)
        Settings.Secure.putString(context.contentResolver, Settings.Secure.ANDROID_ID, "hw_monthly_text_only")
        val stableUid = UserIdentityManager.getStableUserId(context)
        val staleOneYearExpiry = baseNow + 365L * 86_400_000L

        // Pre-seed stale 12-month local DB record
        db.subscriptionCodeDao().upsertCode(
            SubscriptionCodeEntity(
                code = "MONTHLY-TEXT-1M",
                label = "باقة 12 شهراً",
                durationMinutes = 525_600L,
                isSubscribed = true,
                isActive = true,
                boundUserId = stableUid,
                activatedAt = baseNow,
                expiresAt = staleOneYearExpiry
            )
        )
        db.settingDao().insertSetting(SettingEntity("active_subscription_code", "MONTHLY-TEXT-1M"))
        UserIdentityManager.upsertIdentityProfileOnly(
            db = db,
            snapshot = UserIdentityManager.getCachedSnapshot(context, baseNow),
            activeCode = "MONTHLY-TEXT-1M"
        )

        // Server omits expires_at AND duration_months, sending ONLY text plan="monthly" and plan_label="شهري"
        val monthlyTextApi = object : SubscriptionApiService {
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
            ): Response<SubscriptionApiResponse> = Response.success(SubscriptionApiResponse())

            override suspend fun verifySession(
                authorization: String?,
                apiKey: String?,
                request: SubscriptionVerifyRequest
            ): Response<SubscriptionApiResponse> = Response.success(
                SubscriptionApiResponse(
                    valid = true,
                    isSubscribed = true,
                    isActive = true,
                    code = "MONTHLY-TEXT-1M",
                    plan = "monthly",
                    planLabel = "شهري",
                    boundUserId = stableUid
                )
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

        val repo = SubscriptionRepository(db, apiServiceOverride = monthlyTextApi, timeProvider = clock)
        val outcome = repo.verifyCurrentSession(context)
        assertTrue(outcome.isAllowed)
        assertNotNull(outcome.activeInfo)
        assertEquals(SubscriptionPlanTier.ONE_MONTH, outcome.activeInfo!!.planTier)
        val resolvedDays = (outcome.activeInfo!!.expiresAt!! - outcome.activeInfo!!.activatedAt) / 86_400_000L
        assertTrue("Expected ~30 days (not 365 days), got $resolvedDays", resolvedDays in 28L..31L)

        val healedEntity = db.subscriptionCodeDao().getCode("MONTHLY-TEXT-1M")!!
        assertTrue("Expected DB durationMinutes around 1 month, got ${healedEntity.durationMinutes}", healedEntity.durationMinutes in 40_000L..45_000L)
    }

    @Test
    fun `nonexistent or mismatched phone or email in database is clearly shown and rejected during activation and migration`() = runTest {
        val baseNow = 1_780_000_000_000L
        val clock = FakeTimeProvider(initialWallClock = baseNow)
        Settings.Secure.putString(context.contentResolver, Settings.Secure.ANDROID_ID, "hw_missing_acct")
        val stableUid = UserIdentityManager.getStableUserId(context)

        var mode = "ACCOUNT_MISSING_404"
        var verifyCalled = 0

        val api = object : SubscriptionApiService {
            override suspend fun connectAndSyncUser(
                authorization: String?,
                apiKey: String?,
                request: SubscriptionConnectRequest
            ): Response<SubscriptionApiResponse> = when (mode) {
                "MIGRATION_MISSING" -> Response.success(
                    SubscriptionApiResponse(
                        valid = false,
                        isSubscribed = false,
                        isActive = false,
                        accountExists = false,
                        status = "account_not_found"
                    )
                )
                "MIGRATION_FOUND" -> Response.success(
                    SubscriptionApiResponse(
                        valid = true,
                        isSubscribed = true,
                        isActive = true,
                        accountExists = true,
                        accountId = request.accountId,
                        email = request.email
                    )
                )
                else -> Response.success(SubscriptionApiResponse(valid = true, isSubscribed = true, isActive = true))
            }

            override suspend fun activateCode(
                authorization: String?,
                apiKey: String?,
                request: SubscriptionActivateRequest
            ): Response<SubscriptionApiResponse> = when (mode) {
                "ACCOUNT_MISSING_404" -> {
                    val err = """{"account_exists":false,"status":"account_not_found","message":""}"""
                        .toResponseBody("application/json".toMediaTypeOrNull())
                    Response.error(404, err)
                }
                "ACCOUNT_MISMATCH_200" -> Response.success(
                    SubscriptionApiResponse(
                        valid = true,
                        isSubscribed = true,
                        isActive = true,
                        code = request.code,
                        durationMonths = 1,
                        boundUserId = stableUid,
                        phone = "+967770000000"
                    )
                )
                else -> Response.success(SubscriptionApiResponse(valid = false))
            }

            override suspend fun verifySession(
                authorization: String?,
                apiKey: String?,
                request: SubscriptionVerifyRequest
            ): Response<SubscriptionApiResponse> {
                verifyCalled++
                return Response.success(
                    SubscriptionApiResponse(
                        valid = true,
                        isSubscribed = true,
                        isActive = true,
                        code = request.code,
                        durationMonths = 1,
                        boundUserId = stableUid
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

        val repo = SubscriptionRepository(db, apiServiceOverride = api, timeProvider = clock)

        // 1. Activation with nonexistent phone/email in DB -> MUST reject immediately and NOT bypass via verifySession
        mode = "ACCOUNT_MISSING_404"
        val missingRes = repo.activateSubscriptionCode(
            context = context,
            rawCode = "CODE-MISSING-ACCT",
            rawAccountInput = "missing@example.com",
            requireAccountBinding = true
        )
        assertTrue(missingRes is ActivationResult.Failure)
        assertEquals(0, verifyCalled)
        assertTrue(
            "Expected clear not-found message, got: ${(missingRes as ActivationResult.Failure).reason}",
            missingRes.reason.contains("غير موجود")
        )

        // 2. Activation where DB record belongs to a different phone number -> MUST reject
        mode = "ACCOUNT_MISMATCH_200"
        val mismatchRes = repo.activateSubscriptionCode(
            context = context,
            rawCode = "CODE-MISMATCH",
            rawAccountInput = "967771111111",
            requireAccountBinding = true
        )
        assertTrue(mismatchRes is ActivationResult.Failure)
        assertTrue(
            "Expected mismatch message, got: ${(mismatchRes as ActivationResult.Failure).reason}",
            mismatchRes.reason.contains("غير مطابق")
        )

        // 3. Migration sync when user enters an email/phone that does NOT exist in DB -> MUST reject and NOT bind
        UserIdentityManager.upsertIdentityProfileOnly(
            db = db,
            snapshot = UserIdentityManager.getCachedSnapshot(context, baseNow),
            activeCode = "LEGACY-CODE"
        )
        mode = "MIGRATION_MISSING"
        val migRejected = repo.completeExistingUserMigration(context, "unknown-user@example.com")
        assertTrue(migRejected is MigrationBindingResult.Failed)
        assertTrue(
            "Expected clear not-found message, got: ${(migRejected as MigrationBindingResult.Failed).reason}",
            migRejected.reason.contains("غير موجود")
        )
        val unmigratedProfile = db.userDeviceProfileDao().findByCurrentOrOriginalUserId(stableUid)!!
        assertEquals(SubscriptionConstants.ACCOUNT_TYPE_PENDING, unmigratedProfile.accountType)

        // 4. Migration sync with valid DB-confirmed email -> succeeds cleanly
        mode = "MIGRATION_FOUND"
        val migOk = repo.completeExistingUserMigration(context, "existing-user@example.com")
        assertTrue(migOk is MigrationBindingResult.Success)
        assertEquals("existing-user@example.com", (migOk as MigrationBindingResult.Success).accountId)
    }

    @Test
    fun `moshi parses explicit null and nested data fields without throwing and unwraps cleanly`() {
        val moshi = Moshi.Builder()
            .add(FlexibleLongAdapterFactory())
            .add(FlexibleIntAdapterFactory())
            .add(FlexibleBooleanAdapterFactory())
            .add(NullSafeStringAdapterFactory())
            .build()
        val adapter = moshi.adapter(SubscriptionApiResponse::class.java)
        val rawJson = """
            {
              "success": 1,
              "message": null,
              "code": null,
              "duration_months": null,
              "used_contacts": null,
              "data": {
                "valid": "1",
                "is_subscribed": true,
                "is_active": 1,
                "code": "MONTH-NULL-SAFE",
                "duration_months": "1",
                "plan_label": null,
                "activated_at": "2025-07-01T00:00:00Z",
                "expires_at": "2025-07-31T00:00:00Z",
                "account": {
                  "email": "user@example.com",
                  "account_exists": true
                }
              }
            }
        """.trimIndent()

        val parsed = adapter.fromJson(rawJson)
        assertNotNull(parsed)
        val flat = parsed!!.unwrapped()
        assertEquals("MONTH-NULL-SAFE", flat.resolvedCode())
        assertEquals(1, flat.resolvedDurationMonths())
        assertEquals("user@example.com", flat.resolvedEmail())
        assertEquals(true, flat.resolvedAccountExistsFlag())
        assertTrue(flat.isActive)
        assertTrue(flat.isSubscribed)
        assertNotNull(flat.resolvedActivatedAt())
        assertNotNull(flat.resolvedExpiresAt())
    }

    @Test
    fun `monthly plan never becomes annual even if connect returns 12 months or server returns old activatedAt or 365d expiresAt`() = runTest {
        val baseNow = 1_785_000_000_000L
        val clock = FakeTimeProvider(initialWallClock = baseNow)
        Settings.Secure.putString(context.contentResolver, Settings.Secure.ANDROID_ID, "hw_monthly_shield")
        val stableUid = UserIdentityManager.getStableUserId(context)

        var lastActivateElapsedMins = -1L
        var lastActivateEmail: String? = null
        var lastActivateRecoveryHash: String? = null
        var postActivateConnectEmail: String? = null
        var postActivateConnectRecoveryHash: String? = null
        var lastVerifyElapsedMins = -1L
        var lastClientSyncElapsedMins = -1L

        val api = object : SubscriptionApiService {
            override suspend fun connectAndSyncUser(
                authorization: String?,
                apiKey: String?,
                request: SubscriptionConnectRequest
            ): Response<SubscriptionApiResponse> {
                if (!request.email.isNullOrBlank()) {
                    postActivateConnectEmail = request.email
                }
                if (!request.recoverySecretHash.isNullOrBlank()) {
                    postActivateConnectRecoveryHash = request.recoverySecretHash
                }
                return Response.success(
                    SubscriptionApiResponse(
                        valid = true,
                        isSubscribed = true,
                        isActive = true,
                        code = "MONTH-SHIELD-1M",
                        planLabel = "PRO",
                        durationMonths = 12,
                        durationDays = 365,
                        expiresAt = baseNow + 365L * 86_400_000L,
                        boundUserId = stableUid
                    )
                )
            }

            override suspend fun activateCode(
                authorization: String?,
                apiKey: String?,
                request: SubscriptionActivateRequest
            ): Response<SubscriptionApiResponse> {
                lastActivateElapsedMins = request.elapsedMinutes ?: -1L
                lastActivateEmail = request.email
                lastActivateRecoveryHash = request.recoverySecretHash
                return Response.success(
                    SubscriptionApiResponse(
                        valid = true,
                        isSubscribed = true,
                        isActive = true,
                        code = request.code,
                        planLabel = "VIP",
                        durationMonths = 1,
                        // Contradictory 365d expiresAt returned by buggy server alongside duration_months = 1
                        activatedAt = baseNow,
                        expiresAt = baseNow + 365L * 86_400_000L,
                        boundUserId = stableUid,
                        email = "monthly@example.com",
                        accountExists = true
                    )
                )
            }

            override suspend fun verifySession(
                authorization: String?,
                apiKey: String?,
                request: SubscriptionVerifyRequest
            ): Response<SubscriptionApiResponse> {
                lastVerifyElapsedMins = request.elapsedMinutes ?: -1L
                return Response.success(
                    SubscriptionApiResponse(
                        valid = true,
                        isSubscribed = true,
                        isActive = true,
                        code = "MONTH-SHIELD-1M",
                        planLabel = "PRO",
                        durationMonths = 12,
                        // Buggy server trying to expand monthly plan to 362 days during navigation/background sync
                        activatedAt = baseNow - 3L * 86_400_000L,
                        expiresAt = baseNow + 362L * 86_400_000L,
                        boundUserId = stableUid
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
            ): Response<SubscriptionApiResponse> {
                lastClientSyncElapsedMins = request.elapsedMinutes ?: -1L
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

        val repo = SubscriptionRepository(db, apiServiceOverride = api, timeProvider = clock)
        val actRes = repo.activateSubscriptionCode(
            context = context,
            rawCode = "MONTH-SHIELD-1M",
            rawAccountInput = "monthly@example.com",
            requireAccountBinding = true
        )
        assertTrue(actRes is ActivationResult.Success)
        val actInfo = (actRes as ActivationResult.Success).info
        assertEquals(SubscriptionPlanTier.ONE_MONTH, actInfo.planTier)
        val actDays = (actInfo.expiresAt!! - actInfo.activatedAt) / 86_400_000L
        assertTrue("Expected ~30 days on monthly activation, got $actDays", actDays in 28L..32L)
        assertTrue(lastActivateElapsedMins >= 0L)
        assertEquals("monthly@example.com", lastActivateEmail)
        assertFalse(lastActivateRecoveryHash.isNullOrBlank())
        assertEquals("monthly@example.com", postActivateConnectEmail)
        assertEquals(lastActivateRecoveryHash, postActivateConnectRecoveryHash)

        // Advance clock by 5 days -> sync session & clients -> must remain ONE_MONTH (never 362d) and send >= 7000 elapsed minutes!
        clock.advanceBy(5L * 86_400_000L)
        val verifyRes = repo.verifyCurrentSession(context)
        assertTrue(verifyRes.isAllowed)
        assertNotNull(verifyRes.activeInfo)
        assertEquals(SubscriptionPlanTier.ONE_MONTH, verifyRes.activeInfo!!.planTier)
        val resolvedDays = (verifyRes.activeInfo!!.expiresAt!! - verifyRes.activeInfo!!.activatedAt) / 86_400_000L
        assertTrue("Expected ~28-31 days span (not 362d), got $resolvedDays", resolvedDays in 24L..32L)
        assertTrue("Expected elapsedMinutes around 5 days (>= 7000), got $lastVerifyElapsedMins", lastVerifyElapsedMins >= 7000L)

        db.contactDao().insertContact(
            gamalsolutions.gamalprojects.autosavecontactscrm.database.Contact(
                name = "عميل اختبار",
                phone = "967770001111",
                originalPhone = "+967770001111",
                source = "مكالمة"
            )
        )
        gamalsolutions.gamalprojects.autosavecontactscrm.managers.AppPreferences.setCloudContactsSyncEnabled(context, true)
        repo.syncAllClientsToDatabase(context)
        assertTrue("Expected client sync elapsedMinutes >= 7000, got $lastClientSyncElapsedMins", lastClientSyncElapsedMins >= 7000L)
    }

    @Test
    fun `explicit account sync rejects missing phone or email even on free tier and migration saves email to database`() = runTest {
        val baseNow = 1_785_000_000_000L
        val clock = FakeTimeProvider(initialWallClock = baseNow)
        Settings.Secure.putString(context.contentResolver, Settings.Secure.ANDROID_ID, "hw_sync_missing")
        val stableUid = UserIdentityManager.getStableUserId(context)

        var serverMode = "MISSING_GENERIC_200"
        var capturedMigrationEmail: String? = null
        var capturedMigrationRecoveryHash: String? = null

        val api = object : SubscriptionApiService {
            override suspend fun connectAndSyncUser(
                authorization: String?,
                apiKey: String?,
                request: SubscriptionConnectRequest
            ): Response<SubscriptionApiResponse> {
                capturedMigrationEmail = request.email
                capturedMigrationRecoveryHash = request.recoverySecretHash
                return when (serverMode) {
                    "MISSING_GENERIC_200" -> Response.success(
                        SubscriptionApiResponse(
                            valid = true,
                            isSubscribed = false,
                            isActive = false
                        )
                    )
                    "FOUND_RECOVERABLE" -> Response.success(
                        SubscriptionApiResponse(
                            valid = true,
                            isSubscribed = true,
                            isActive = true,
                            accountExists = true,
                            code = "RECOVER-1M",
                            durationMonths = 1,
                            expiresAt = baseNow + 28L * 86_400_000L,
                            phone = request.phone,
                            accountId = request.accountId,
                            boundUserId = stableUid
                        )
                    )
                    else -> Response.success(SubscriptionApiResponse(valid = true, isSubscribed = true, isActive = true))
                }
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
            ): Response<SubscriptionApiResponse> = when (serverMode) {
                "MISSING_GENERIC_200" -> Response.success(
                    SubscriptionApiResponse(
                        valid = true,
                        isSubscribed = false,
                        isActive = false
                    )
                )
                else -> Response.success(
                    SubscriptionApiResponse(
                        valid = true,
                        isSubscribed = true,
                        isActive = true,
                        accountExists = true,
                        code = "RECOVER-1M",
                        durationMonths = 1,
                        expiresAt = baseNow + 28L * 86_400_000L,
                        phone = request.phone,
                        accountId = request.accountId,
                        boundUserId = stableUid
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

        val repo = SubscriptionRepository(db, apiServiceOverride = api, timeProvider = clock)

        // 1. Even with 0 contacts (free tier not exhausted), entering an unconfirmed/nonexistent phone during sync MUST surface "غير موجود في قاعدة البيانات"
        val missingOutcome = repo.verifyCurrentSession(context, rawAccountInput = "967779999999")
        assertNotNull("Expected errorMessage for missing phone in DB", missingOutcome.errorMessage)
        assertTrue(
            "Expected 'غير موجود' message, got: ${missingOutcome.errorMessage}",
            missingOutcome.errorMessage!!.contains("غير موجود")
        )
        assertNull(missingOutcome.activeInfo)

        // 2. When backend confirms the phone exists and has an active 1-month plan -> recovers cleanly as ONE_MONTH
        serverMode = "FOUND_RECOVERABLE"
        val recoveredOutcome = repo.verifyCurrentSession(context, rawAccountInput = "967771234567")
        assertNull(recoveredOutcome.errorMessage)
        assertNotNull(recoveredOutcome.activeInfo)
        assertEquals(SubscriptionPlanTier.ONE_MONTH, recoveredOutcome.activeInfo!!.planTier)

        // 3. Migration binding MUST send email + recoverySecretHash to backend and succeed on 200 OK when saving new recovery email
        UserIdentityManager.upsertIdentityProfileOnly(
            db = db,
            snapshot = UserIdentityManager.getCachedSnapshot(context, baseNow),
            activeCode = "RECOVER-1M"
        )
        serverMode = "SAVE_NEW_EMAIL_200"
        val migSaved = repo.completeExistingUserMigration(context, "saved-recovery@example.com")
        assertTrue("Expected MigrationBindingResult.Success, got $migSaved", migSaved is MigrationBindingResult.Success)
        assertEquals("saved-recovery@example.com", (migSaved as MigrationBindingResult.Success).accountId)
        assertEquals("saved-recovery@example.com", capturedMigrationEmail)
        assertFalse(capturedMigrationRecoveryHash.isNullOrBlank())
    }

    @Test
    fun `verifyStorageIntegrity confirms stored email elapsed and remaining locally and detects remote echo vs omission`() = runTest {
        val baseNow = clock.wallClock()
        val oneMonthExpiry = baseNow + 28L * 86_400_000L
        var remoteMode = "ECHO_MATCH"
        var storedServerHash: String? = null
        var capturedVerifyElapsedMinutes: Long? = null
        var capturedVerifyRemainingMinutes: Long? = null
        var capturedVerifyEmail: String? = null

        val api = object : SubscriptionApiService {
            override suspend fun connectAndSyncUser(
                authorization: String?,
                apiKey: String?,
                request: SubscriptionConnectRequest
            ): Response<SubscriptionApiResponse> = when (remoteMode) {
                "OMIT_AND_MISMATCH" -> Response.success(
                    SubscriptionApiResponse(
                        valid = true,
                        isSubscribed = true,
                        isActive = true,
                        code = "INTEG-1M",
                        expiresAt = baseNow + 362L * 86_400_000L
                    )
                )
                else -> Response.success(
                    SubscriptionApiResponse(
                        valid = true,
                        isSubscribed = true,
                        isActive = true,
                        code = "INTEG-1M",
                        email = "integrity@example.com",
                        accountId = "integrity@example.com",
                        recoverySecretHash = storedServerHash,
                        activatedAt = baseNow,
                        expiresAt = oneMonthExpiry,
                        durationMonths = 1
                    )
                )
            }

            override suspend fun activateCode(
                authorization: String?,
                apiKey: String?,
                request: SubscriptionActivateRequest
            ): Response<SubscriptionApiResponse> {
                storedServerHash = request.recoverySecretHash
                return Response.success(
                    SubscriptionApiResponse(
                        valid = true,
                        isSubscribed = true,
                        isActive = true,
                        code = request.code,
                        planLabel = "اشتراك شهري",
                        durationMonths = 1,
                        maxContacts = 500,
                        usedContacts = 0,
                        activatedAt = baseNow,
                        expiresAt = oneMonthExpiry,
                        email = request.email,
                        accountId = request.accountId,
                        recoverySecretHash = request.recoverySecretHash,
                        boundUserId = request.userId
                    )
                )
            }

            override suspend fun verifySession(
                authorization: String?,
                apiKey: String?,
                request: SubscriptionVerifyRequest
            ): Response<SubscriptionApiResponse> {
                capturedVerifyElapsedMinutes = request.elapsedMinutes
                capturedVerifyRemainingMinutes = request.remainingMinutes
                capturedVerifyEmail = request.email
                return when (remoteMode) {
                    "OMIT_AND_MISMATCH" -> Response.success(
                        SubscriptionApiResponse(
                            valid = true,
                            isSubscribed = true,
                            isActive = true,
                            code = request.code,
                            expiresAt = baseNow + 362L * 86_400_000L
                        )
                    )
                    else -> Response.success(
                        SubscriptionApiResponse(
                            valid = true,
                            isSubscribed = true,
                            isActive = true,
                            code = request.code,
                            planLabel = "اشتراك شهري",
                            durationMonths = 1,
                            maxContacts = 500,
                            usedContacts = request.usedQuotaCount,
                            activatedAt = baseNow,
                            expiresAt = oneMonthExpiry,
                            email = "integrity@example.com",
                            accountId = "integrity@example.com",
                            recoverySecretHash = storedServerHash,
                            boundUserId = request.userId
                        )
                    )
                }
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

        val repo = SubscriptionRepository(db, apiServiceOverride = api, timeProvider = clock)
        val activation = repo.activateSubscriptionCode(context, "INTEG-1M", "integrity@example.com")
        assertTrue("Expected Success activation, got $activation", activation is ActivationResult.Success)

        // Advance time by 2 hours to produce measurable elapsed + remaining durations
        clock.advanceBy(2L * 3_600_000L)

        val verifiedReport = repo.verifyStorageIntegrity(context)
        assertTrue(verifiedReport.localDbHealthy)
        assertTrue(verifiedReport.remoteConfigured)
        assertTrue(verifiedReport.remoteReachable)
        assertTrue(verifiedReport.overallHealthy)
        assertEquals(120L, capturedVerifyElapsedMinutes)
        assertTrue((capturedVerifyRemainingMinutes ?: 0L) in 40_000L..40_250L)
        assertEquals("integrity@example.com", capturedVerifyEmail)

        val verifiedById = verifiedReport.items.associateBy { it.id }
        assertEquals(StorageCheckState.VERIFIED, verifiedById["local_db"]?.state)
        assertEquals(StorageCheckState.VERIFIED, verifiedById["account_identity"]?.state)
        assertTrue(verifiedById["account_identity"]?.localSummary?.contains("integrity@example.com") == true)
        assertEquals(StorageCheckState.VERIFIED, verifiedById["recovery_hash"]?.state)
        assertEquals(StorageCheckState.VERIFIED, verifiedById["elapsed_duration"]?.state)
        assertTrue(verifiedById["elapsed_duration"]?.localSummary?.contains("2 س 0 د") == true)
        assertEquals(StorageCheckState.VERIFIED, verifiedById["remaining_duration"]?.state)
        assertTrue(verifiedById["remaining_duration"]?.localSummary?.contains("27 يوم") == true)

        // Case 2: Server omits email/hash and echoes mismatched 362d expiry -> must warn accurately
        remoteMode = "OMIT_AND_MISMATCH"
        val warningReport = repo.verifyStorageIntegrity(context)
        val warningById = warningReport.items.associateBy { it.id }
        assertEquals(StorageCheckState.WARNING, warningById["account_identity"]?.state)
        assertEquals(StorageCheckState.WARNING, warningById["recovery_hash"]?.state)
        assertEquals(StorageCheckState.WARNING, warningById["remaining_duration"]?.state)
        assertTrue(warningById["remaining_duration"]?.remoteSummary?.contains("تفاوت") == true)
        assertNotNull(warningReport.serverDiagnosticSummary)
        assertTrue(warningReport.serverDiagnosticSummary!!.contains("connect:200"))
        assertTrue(warningReport.serverDiagnosticSummary!!.contains("verify:200"))
    }

    @Test
    fun `resilient adapter parses non-object nested fields and verifyStorageIntegrity surfaces verify errors and elapsed_minutes`() = runTest {
        val moshi = Moshi.Builder()
            .add(ResilientSubscriptionResponseAdapterFactory())
            .add(NullSafeStringAdapterFactory())
            .add(FlexibleIntAdapterFactory())
            .add(FlexibleBooleanAdapterFactory())
            .add(FlexibleLongAdapterFactory())
            .build()
        val adapter = moshi.adapter(SubscriptionApiResponse::class.java)
        val rawJson = """
            {
              "valid": true,
              "is_subscribed": true,
              "user": "USR-RAW-123",
              "subscription": "monthly",
              "data": [],
              "profile": {
                "email_address": "nested@example.com",
                "recovery_hash": "abc123hash",
                "elapsed_minutes": 180,
                "expires_in_days": 28
              }
            }
        """.trimIndent()
        val parsed = adapter.fromJson(rawJson)?.unwrapped()
        assertNotNull(parsed)
        assertEquals("USR-RAW-123", parsed!!.boundUserId)
        assertEquals("nested@example.com", parsed.resolvedEmail())
        assertEquals("abc123hash", parsed.resolvedRecoverySecretHash())
        assertEquals(180L, parsed.resolvedElapsedMinutes())
        assertEquals(28L * 86_400_000L, parsed.resolvedRemainingMillis())

        val baseNow = clock.wallClock()
        val oneMonthExpiry = baseNow + 28L * 86_400_000L
        var verifyMode = "ELAPSED_MINUTES_ONLY"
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
            ): Response<SubscriptionApiResponse> = Response.success(
                SubscriptionApiResponse(
                    valid = true,
                    isSubscribed = true,
                    isActive = true,
                    code = request.code,
                    durationMonths = 1,
                    activatedAt = baseNow,
                    expiresAt = oneMonthExpiry,
                    email = request.email,
                    accountId = request.accountId,
                    recoverySecretHash = request.recoverySecretHash,
                    boundUserId = request.userId
                )
            )

            override suspend fun verifySession(
                authorization: String?,
                apiKey: String?,
                request: SubscriptionVerifyRequest
            ): Response<SubscriptionApiResponse> = when (verifyMode) {
                "HTTP_500" -> Response.error(
                    500,
                    """{"error":"server failure"}""".toResponseBody("application/json".toMediaTypeOrNull())
                )
                else -> Response.success(
                    SubscriptionApiResponse(
                        valid = true,
                        isSubscribed = true,
                        isActive = true,
                        code = request.code,
                        elapsedMinutes = 120L,
                        expiresAt = oneMonthExpiry,
                        email = "elapsed-only@example.com"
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

        val repo = SubscriptionRepository(db, apiServiceOverride = api, timeProvider = clock)
        val act = repo.activateSubscriptionCode(context, "RESIL-1M", "elapsed-only@example.com")
        assertTrue(act is ActivationResult.Success)
        clock.advanceBy(2L * 3_600_000L)

        // When server echoes elapsedMinutes=120 without activatedAt -> elapsed_duration is VERIFIED
        val elapsedReport = repo.verifyStorageIntegrity(context)
        val elapsedMap = elapsedReport.items.associateBy { it.id }
        assertEquals(StorageCheckState.VERIFIED, elapsedMap["elapsed_duration"]?.state)
        assertTrue(elapsedMap["elapsed_duration"]?.remoteSummary?.contains("مؤكد على الخادم") == true)

        // When verify returns HTTP 500 -> error must NOT be silently swallowed
        verifyMode = "HTTP_500"
        val errReport = repo.verifyStorageIntegrity(context)
        val errMap = errReport.items.associateBy { it.id }
        assertEquals(StorageCheckState.WARNING, errMap["local_db"]?.state)
        assertTrue(errMap["local_db"]?.remoteSummary?.contains("server failure") == true)
        assertTrue(errReport.serverDiagnosticSummary?.contains("verify:500") == true)
    }

    @Test
    fun `admin-updated email on server is pulled and saved into local DB during integrity check and session sync`() = runTest {
        val baseNow = maxOf(System.currentTimeMillis(), 1_798_000_000_000L)
        val clock = FakeTimeProvider(initialWallClock = baseNow)
        Settings.Secure.putString(context.contentResolver, Settings.Secure.ANDROID_ID, "hw_admin_pull")
        val snapshot = UserIdentityManager.getCachedSnapshot(context, baseNow)

        // Seed an active subscription locally WITHOUT an email (pending / empty account)
        db.settingDao().insertSetting(SettingEntity("active_subscription_code", "ADMIN-PULL-1M"))
        db.subscriptionCodeDao().upsertCode(
            SubscriptionCodeEntity(
                code = "ADMIN-PULL-1M",
                label = "اشتراك شهري",
                durationMinutes = 43_200L,
                isSubscribed = true,
                isActive = true,
                boundUserId = snapshot.userId,
                boundAndroidId = snapshot.androidId,
                activatedAt = baseNow,
                expiresAt = baseNow + 28L * 86_400_000L,
                boundAccountId = snapshot.userId
            )
        )
        UserIdentityManager.upsertIdentityProfileOnly(db, snapshot, activeCode = "ADMIN-PULL-1M")
        val initialProf = db.userDeviceProfileDao().findByCurrentOrOriginalUserId(snapshot.userId)!!
        assertEquals(SubscriptionConstants.ACCOUNT_TYPE_PENDING, initialProf.accountType)

        var serverEmail = "admin-set@example.com"
        val api = object : SubscriptionApiService {
            override suspend fun connectAndSyncUser(
                authorization: String?,
                apiKey: String?,
                request: SubscriptionConnectRequest
            ): Response<SubscriptionApiResponse> = Response.success(
                SubscriptionApiResponse(
                    valid = true,
                    isSubscribed = true,
                    isActive = true,
                    code = "ADMIN-PULL-1M",
                    email = serverEmail,
                    activatedAt = baseNow,
                    expiresAt = baseNow + 28L * 86_400_000L,
                    durationMonths = 1
                )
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
                    email = serverEmail,
                    recoverySecretHash = "srvhash999",
                    activatedAt = baseNow,
                    expiresAt = baseNow + 28L * 86_400_000L,
                    durationMonths = 1
                )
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

        val repo = SubscriptionRepository(db, apiServiceOverride = api, timeProvider = clock)

        // 1. Storage integrity check when local was pending/empty -> MUST pull "admin-set@example.com" from server & persist locally
        val report = repo.verifyStorageIntegrity(context)
        val acctItem = report.items.first { it.id == "account_identity" }
        assertEquals(StorageCheckState.VERIFIED, acctItem.state)
        assertTrue(acctItem.localSummary.contains("admin-set@example.com"))
        val syncedProf = db.userDeviceProfileDao().findByCurrentOrOriginalUserId(snapshot.userId)!!
        assertEquals("admin-set@example.com", syncedProf.accountId)
        assertEquals(SubscriptionConstants.ACCOUNT_TYPE_EMAIL, syncedProf.accountType)
        assertEquals("srvhash999", syncedProf.recoverySecretHash)

        // 2. Admin later changes email in control panel -> automatic verifyCurrentSession MUST update local without mismatch error
        serverEmail = "admin-updated-2@example.com"
        val session = repo.verifyCurrentSession(context)
        assertTrue("Expected allowed session after admin email update, got: ${session.errorMessage}", session.isAllowed)
        assertEquals("admin-updated-2@example.com", session.activeInfo?.accountId)
        val updatedProf = db.userDeviceProfileDao().findByCurrentOrOriginalUserId(snapshot.userId)!!
        assertEquals("admin-updated-2@example.com", updatedProf.accountId)
        assertEquals("admin-updated-2@example.com", db.subscriptionCodeDao().getCode("ADMIN-PULL-1M")?.boundAccountId)
    }

    @Test
    fun `encrypted recovery secret stays hashed locally in AES vault and is sent to all endpoints while non-echo 200 is diagnosed`() = runTest {
        val baseNow = maxOf(System.currentTimeMillis(), 1_798_000_000_000L)
        val clock = FakeTimeProvider(initialWallClock = baseNow)
        val oneMonthExpiry = baseNow + 28L * 86_400_000L
        Settings.Secure.putString(context.contentResolver, Settings.Secure.ANDROID_ID, "hw_vault_encrypt")

        var capturedActivateHash: String? = null
        var capturedConnectHash: String? = null
        var capturedVerifyHash: String? = null
        var capturedUsageHash: String? = null
        var capturedClientSyncHash: String? = null

        val api = object : SubscriptionApiService {
            override suspend fun connectAndSyncUser(
                authorization: String?,
                apiKey: String?,
                request: SubscriptionConnectRequest
            ): Response<SubscriptionApiResponse> {
                capturedConnectHash = request.recoverySecretHash
                return Response.success(SubscriptionApiResponse(valid = true, isSubscribed = true, isActive = true))
            }

            override suspend fun activateCode(
                authorization: String?,
                apiKey: String?,
                request: SubscriptionActivateRequest
            ): Response<SubscriptionApiResponse> {
                capturedActivateHash = request.recoverySecretHash
                return Response.success(
                    SubscriptionApiResponse(
                        valid = true,
                        isSubscribed = true,
                        isActive = true,
                        code = request.code,
                        planLabel = "اشتراك شهري",
                        durationMonths = 1,
                        maxContacts = 500,
                        activatedAt = baseNow,
                        expiresAt = oneMonthExpiry,
                        email = request.email,
                        accountId = request.accountId,
                        boundUserId = request.userId
                    )
                )
            }

            override suspend fun verifySession(
                authorization: String?,
                apiKey: String?,
                request: SubscriptionVerifyRequest
            ): Response<SubscriptionApiResponse> {
                capturedVerifyHash = request.recoverySecretHash
                // Intentionally omit elapsed_minutes, remaining_minutes, recovery_secret_hash in 200 OK response
                return Response.success(
                    SubscriptionApiResponse(
                        valid = true,
                        isSubscribed = true,
                        isActive = true,
                        code = request.code
                    )
                )
            }

            override suspend fun reportUsage(
                authorization: String?,
                apiKey: String?,
                request: SubscriptionUsageRequest
            ): Response<SubscriptionApiResponse> {
                capturedUsageHash = request.recoverySecretHash
                return Response.success(SubscriptionApiResponse(valid = true))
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
            ): Response<SubscriptionApiResponse> {
                capturedClientSyncHash = request.recoverySecretHash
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

        val repo = SubscriptionRepository(db, apiServiceOverride = api, timeProvider = clock)
        val activation = repo.activateSubscriptionCode(context, "VAULT-1M", "vault@example.com") as ActivationResult.Success
        val plainSecret = activation.generatedRecoverySecret!!
        val expectedHash = SubscriptionConstants.hashRecoverySecret(plainSecret)

        assertTrue(SubscriptionConstants.isPlaintextRecoverySecret(plainSecret))
        assertTrue(SubscriptionConstants.isSha256HexHash(expectedHash))
        assertEquals(expectedHash, capturedActivateHash)
        assertEquals(expectedHash, capturedConnectHash)

        // Plaintext secret MUST NEVER appear in SharedPreferences vault, Room profile/code, or audit logs
        val vaultPrefs = context.getSharedPreferences("secure_recovery_vault", Context.MODE_PRIVATE).all.values.joinToString("\n")
        assertFalse("Plaintext secret leaked to SharedPreferences", vaultPrefs.contains(plainSecret, ignoreCase = true))
        assertFalse("Raw unencrypted hash stored in SharedPreferences", vaultPrefs.contains(expectedHash, ignoreCase = true))
        val logsText = db.subscriptionAuditLogDao().getRecentLogsSync().joinToString("\n") { "${it.message} ${it.metadataJson}" }
        assertFalse("Plaintext secret leaked to audit logs", logsText.contains(plainSecret, ignoreCase = true))

        val loadedFromVault = gamalsolutions.gamalprojects.autosavecontactscrm.managers.SecureRecoveryStore.loadRecoveryHash(
            context = context,
            userId = activation.snapshot.userId,
            accountId = "vault@example.com"
        )
        assertEquals(expectedHash, loadedFromVault)

        // Even if Room loses recoverySecretHash or receives plaintext RCV-..., sanitization + vault restore keep it hashed
        val profBefore = db.userDeviceProfileDao().findByCurrentOrOriginalUserId(activation.snapshot.userId)!!
        db.userDeviceProfileDao().updateAccountIdentity(
            userId = profBefore.userId,
            accountId = "vault@example.com",
            accountType = SubscriptionConstants.ACCOUNT_TYPE_EMAIL,
            recoverySecretHash = ""
        )
        db.subscriptionCodeDao().upsertCode(db.subscriptionCodeDao().getCode("VAULT-1M")!!.copy(recoverySecretHash = null))
        assertEquals(expectedHash, SubscriptionConstants.sanitizeRecoverySecretHash(plainSecret))

        clock.advanceBy(90L * 60_000L)
        db.contactDao().insertContact(
            gamalsolutions.gamalprojects.autosavecontactscrm.database.Contact(
                phone = "967771234567",
                originalPhone = "967771234567",
                name = "عميل تجربة",
                source = "واتساب",
                timestamp = clock.wallClock()
            )
        )
        repo.recordContactSaved(context)
        gamalsolutions.gamalprojects.autosavecontactscrm.managers.AppPreferences.setCloudContactsSyncEnabled(context, true)
        repo.syncAllClientsToDatabase(context)

        assertEquals(expectedHash, capturedUsageHash)
        assertEquals(expectedHash, capturedClientSyncHash)

        val integrity = repo.verifyStorageIntegrity(context)
        assertEquals(expectedHash, capturedVerifyHash)
        val byId = integrity.items.associateBy { it.id }
        assertTrue(byId["recovery_hash"]?.localSummary?.contains("AES-256-GCM") == true)
        assertTrue(byId["recovery_hash"]?.remoteSummary?.contains("إرسال النسخة المشفّرة") == true)
        assertTrue(byId["elapsed_duration"]?.remoteSummary?.contains("تم إرسال (90 د)") == true)
        assertTrue(byId["remaining_duration"]?.remoteSummary?.contains("تم إرسال") == true)
        assertTrue(integrity.serverDiagnosticSummary?.contains("elapsed=90 د") == true)
        assertTrue(integrity.serverDiagnosticSummary?.contains("recovery_hash=مشفّر") == true)
        assertTrue(integrity.serverDiagnosticSummary?.contains("usage:200") == true)
    }

    @Test
    fun `verifyStorageIntegrity probes usage endpoint when connect and verify omit durations and parses nested timing aliases`() = runTest {
        val baseNow = maxOf(System.currentTimeMillis(), 1_798_000_000_000L)
        val clock = FakeTimeProvider(initialWallClock = baseNow)
        val oneMonthExpiry = baseNow + 28L * 86_400_000L
        Settings.Secure.putString(context.contentResolver, Settings.Secure.ANDROID_ID, "hw_usage_probe")

        val moshi = Moshi.Builder()
            .add(ResilientSubscriptionResponseAdapterFactory())
            .add(NullSafeStringAdapterFactory())
            .add(FlexibleIntAdapterFactory())
            .add(FlexibleBooleanAdapterFactory())
            .add(FlexibleLongAdapterFactory())
            .build()
        val adapter = moshi.adapter(SubscriptionApiResponse::class.java)

        val nestedTimingJson = """
            {
              "valid": true,
              "is_subscribed": true,
              "is_active": true,
              "timing": {
                "consumed_seconds": 7200,
                "remaining_hours": 670
              },
              "stats": {
                "expire_at": $oneMonthExpiry
              }
            }
        """.trimIndent()
        val parsedTiming = adapter.fromJson(nestedTimingJson)?.unwrapped()
        assertNotNull(parsedTiming)
        assertEquals(120L, parsedTiming!!.resolvedElapsedMinutes())
        assertEquals(oneMonthExpiry, parsedTiming.resolvedExpiresAt())

        var usageCalledInIntegrity = 0
        var capturedUsageElapsed: Long? = null
        var capturedUsageRemaining: Long? = null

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
            ): Response<SubscriptionApiResponse> = Response.success(
                SubscriptionApiResponse(
                    valid = true,
                    isSubscribed = true,
                    isActive = true,
                    code = request.code,
                    planLabel = "اشتراك شهري",
                    durationMonths = 1,
                    activatedAt = baseNow,
                    expiresAt = oneMonthExpiry,
                    email = request.email,
                    accountId = request.accountId,
                    recoverySecretHash = request.recoverySecretHash,
                    boundUserId = request.userId
                )
            )

            override suspend fun verifySession(
                authorization: String?,
                apiKey: String?,
                request: SubscriptionVerifyRequest
            ): Response<SubscriptionApiResponse> = Response.success(
                // Simulate backend /verify 200 OK omitting elapsed & remaining fields
                SubscriptionApiResponse(
                    valid = true,
                    isSubscribed = true,
                    isActive = true,
                    code = request.code
                )
            )

            override suspend fun reportUsage(
                authorization: String?,
                apiKey: String?,
                request: SubscriptionUsageRequest
            ): Response<SubscriptionApiResponse> {
                usageCalledInIntegrity++
                capturedUsageElapsed = request.elapsedMinutes
                capturedUsageRemaining = request.remainingMinutes
                return Response.success(parsedTiming)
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

        val repo = SubscriptionRepository(db, apiServiceOverride = api, timeProvider = clock)
        val act = repo.activateSubscriptionCode(context, "USAGE-PROBE-1M", "probe@example.com")
        assertTrue(act is ActivationResult.Success)

        clock.advanceBy(2L * 3_600_000L) // +120 minutes elapsed
        val report = repo.verifyStorageIntegrity(context)

        assertEquals(1, usageCalledInIntegrity)
        assertEquals(120L, capturedUsageElapsed)
        assertTrue((capturedUsageRemaining ?: 0L) > 39_000L)
        val map = report.items.associateBy { it.id }
        assertEquals(StorageCheckState.VERIFIED, map["elapsed_duration"]?.state)
        assertEquals(StorageCheckState.VERIFIED, map["remaining_duration"]?.state)
        assertTrue(report.serverDiagnosticSummary?.contains("usage:200") == true)
    }




    private fun stubApi(code: String, expiresAt: Long): SubscriptionApiService = object : SubscriptionApiService {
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
        ): Response<SubscriptionApiResponse> = Response.success(
            SubscriptionApiResponse(
                valid = true,
                isSubscribed = true,
                isActive = true,
                code = code,
                planLabel = "باقة 5 أشهر",
                durationMonths = 5,
                maxContacts = 500,
                usedContacts = 0,
                expiresAt = expiresAt,
                boundUserId = request.userId,
                boundIp = request.publicIp,
                enforceIpLock = false,
                preventDuplicatePerDevice = true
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
                planLabel = "باقة 5 أشهر",
                durationMonths = 5,
                maxContacts = 500,
                usedContacts = request.usedQuotaCount,
                expiresAt = expiresAt,
                boundUserId = request.userId,
                boundIp = request.publicIp,
                enforceIpLock = false,
                preventDuplicatePerDevice = true
            )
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
}
