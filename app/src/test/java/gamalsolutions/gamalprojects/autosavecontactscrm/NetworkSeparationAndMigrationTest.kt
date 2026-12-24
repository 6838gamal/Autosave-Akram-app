package gamalsolutions.gamalprojects.autosavecontactscrm

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.provider.Settings
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import gamalsolutions.gamalprojects.autosavecontactscrm.database.AppDatabase
import gamalsolutions.gamalprojects.autosavecontactscrm.database.SettingEntity
import gamalsolutions.gamalprojects.autosavecontactscrm.database.SubscriptionCodeEntity
import gamalsolutions.gamalprojects.autosavecontactscrm.managers.TimeProvider
import gamalsolutions.gamalprojects.autosavecontactscrm.managers.UserIdentityManager
import gamalsolutions.gamalprojects.autosavecontactscrm.managers.UserNetworkSnapshot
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
import gamalsolutions.gamalprojects.autosavecontactscrm.repositories.CodeBindingDecision
import gamalsolutions.gamalprojects.autosavecontactscrm.repositories.SubscriptionRepository
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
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
class NetworkSeparationAndMigrationTest {

    private lateinit var context: Context
    private lateinit var db: AppDatabase

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("subscription_identity_prefs", Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()
        context.getSharedPreferences("clock_guard_prefs", Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun teardown() {
        db.close()
    }

    @Test
    fun `switching wifi to mobile data to vpn keeps same userId active code and single device profile row with 1-min debounce`() = runTest {
        Settings.Secure.putString(context.contentResolver, Settings.Secure.ANDROID_ID, "hw_roaming_001")
        val userId = UserIdentityManager.getStableUserId(context)
        var simNow = System.currentTimeMillis()
        var simElapsed = 10_000L
        val simClock = object : TimeProvider {
            override fun wallClock(): Long = simNow
            override fun elapsedRealtime(): Long = simElapsed
        }
        val futureExpiry = simNow + 30L * 86_400_000L

        val api = stubSuccessApi(code = "ROAM-VIP-30", expiresAt = futureExpiry)
        val repo = SubscriptionRepository(db, apiServiceOverride = api, timeProvider = simClock)

        val activation = repo.activateSubscriptionCode(context, "ROAM-VIP-30")
        assertTrue(activation is ActivationResult.Success)
        val initialEventCount = db.userNetworkEventDao().getHistorySync(userId).size
        assertEquals(1, initialEventCount)

        // Advance past the initial 1-minute debounce window chronologically
        simNow += 120_000L
        simElapsed += 120_000L
        val t0 = simNow
        val wifiSnapshot = UserNetworkSnapshot(
            userId = userId,
            androidId = "hw_roaming_001",
            installUuid = "uuid-1",
            publicIp = "203.0.113.10",
            localIp = "192.168.1.15",
            locationInfo = "Sana'a • YemenNet",
            deviceModel = "Pixel 8",
            osVersion = "Android 15",
            networkType = "Wi-Fi",
            capturedAt = t0
        )
        UserIdentityManager.upsertIdentityProfileOnly(db, wifiSnapshot, activeCode = "ROAM-VIP-30")
        assertTrue(UserIdentityManager.recordNetworkEventIfChanged(context, db, wifiSnapshot, nowMillis = t0))

        // Within 1 minute (< 60s), churn must be debounced (no duplicate insert in same minute)
        val churnSnapshot = wifiSnapshot.copy(publicIp = "203.0.113.11", networkType = "بيانات الهاتف", capturedAt = t0 + 15_000L)
        assertFalse(UserIdentityManager.recordNetworkEventIfChanged(context, db, churnSnapshot, nowMillis = t0 + 15_000L))

        // Switch to Mobile Data after 61s -> new network event recorded, single profile row, code still active
        simNow = t0 + 61_000L
        simElapsed += 61_000L
        val mobileSnapshot = wifiSnapshot.copy(
            publicIp = "105.12.34.56",
            localIp = "10.10.2.4",
            networkType = "بيانات الهاتف",
            capturedAt = simNow
        )
        UserIdentityManager.upsertIdentityProfileOnly(db, mobileSnapshot)
        assertTrue(UserIdentityManager.recordNetworkEventIfChanged(context, db, mobileSnapshot, nowMillis = simNow))
        // Repeating identical network snapshot after >60s must not insert
        assertFalse(UserIdentityManager.recordNetworkEventIfChanged(context, db, mobileSnapshot, nowMillis = t0 + 125_000L))

        val quickMobile = repo.checkLocalAccessQuick(context)
        assertTrue(quickMobile.isAllowed)
        assertNotNull(quickMobile.activeInfo)
        assertEquals("ROAM-VIP-30", quickMobile.activeInfo!!.code)
        assertEquals(userId, quickMobile.activeInfo!!.boundUserId)

        // Switch to VPN after another 65s -> new network event recorded, still single profile row & active code
        simNow = t0 + 190_000L
        simElapsed += 129_000L
        val vpnSnapshot = mobileSnapshot.copy(
            publicIp = "198.51.100.77",
            localIp = "10.8.0.2",
            networkType = "VPN",
            capturedAt = simNow
        )
        UserIdentityManager.upsertIdentityProfileOnly(db, vpnSnapshot)
        assertTrue(UserIdentityManager.recordNetworkEventIfChanged(context, db, vpnSnapshot, nowMillis = simNow))

        val verifyVpn = repo.verifyCurrentSession(context)
        assertTrue(verifyVpn.isAllowed)
        assertNotNull(verifyVpn.activeInfo)
        assertEquals("ROAM-VIP-30", verifyVpn.activeInfo!!.code)
        assertEquals(userId, verifyVpn.activeInfo!!.boundUserId)

        val profiles = db.userDeviceProfileDao().getAllProfilesSync()
        assertEquals("Device must maintain strictly one profile row across network switches", 1, profiles.size)
        assertEquals(userId, profiles.single().userId)
        assertEquals("ROAM-VIP-30", profiles.single().activeCode)

        val events = db.userNetworkEventDao().getHistorySync(userId)
        assertTrue(events.any { it.networkType == "Wi-Fi" && it.publicIp == "203.0.113.10" })
        assertTrue(events.any { it.networkType == "بيانات الهاتف" && it.publicIp == "105.12.34.56" })
        assertTrue(events.any { it.networkType == "VPN" && it.publicIp == "198.51.100.77" })
        assertFalse("Churn within 1 minute must be debounced", events.any { it.publicIp == "203.0.113.11" })
        assertEquals("Unchanged snapshot must not duplicate", 1, events.count { it.publicIp == "105.12.34.56" })
    }

    @Test
    fun `same code on two devices behind exact same WiFi IP rejects second device because of userId not IP`() = runTest {
        val sharedWifiIp = "198.51.100.88"
        val futureExpiry = System.currentTimeMillis() + 30L * 86_400_000L

        // Device A claims the code on shared Wi-Fi
        Settings.Secure.putString(context.contentResolver, Settings.Secure.ANDROID_ID, "hw_device_alpha")
        val userIdA = UserIdentityManager.getStableUserId(context)
        db.subscriptionCodeDao().upsertCode(
            SubscriptionCodeEntity(
                code = "SHARED-WIFI-CODE",
                label = "باقة 5 أشهر",
                durationMinutes = 216_000L,
                isSubscribed = true,
                isActive = true,
                enforceIpLock = false,
                preventDuplicatePerDevice = true,
                boundUserId = userIdA,
                boundAndroidId = "hw_device_alpha",
                boundIpAddress = sharedWifiIp, // Same IP as Device B!
                boundDeviceModel = "Device A",
                activatedAt = System.currentTimeMillis(),
                expiresAt = futureExpiry
            )
        )

        // Device B is behind the EXACT SAME Wi-Fi public IP
        Settings.Secure.putString(context.contentResolver, Settings.Secure.ANDROID_ID, "hw_device_beta")
        val userIdB = UserIdentityManager.getStableUserId(context)
        assertNotEquals(userIdA, userIdB)

        context.getSharedPreferences("subscription_identity_prefs", Context.MODE_PRIVATE)
            .edit()
            .putString("last_public_ip", sharedWifiIp)
            .putLong("last_public_ip_fetch_at", System.currentTimeMillis())
            .putString("last_network_type", UserIdentityManager.getNetworkType(context))
            .putString("last_local_ip", UserIdentityManager.getLocalIpAddress())
            .commit()

        val apiIgnoringIp = stubSuccessApi(code = "SHARED-WIFI-CODE", expiresAt = futureExpiry)
        val repo = SubscriptionRepository(db, apiServiceOverride = apiIgnoringIp)

        // Device B MUST be rejected even though sharedWifiIp matches boundIpAddress!
        val resultB = repo.activateSubscriptionCode(context, "SHARED-WIFI-CODE")
        assertTrue(resultB is ActivationResult.Failure)
        assertFalse((resultB as ActivationResult.Failure).isConnectionError)

        val auditLogs = db.subscriptionAuditLogDao().getRecentLogsSync()
        assertTrue(
            auditLogs.any {
                it.codeEntered == "SHARED-WIFI-CODE" &&
                    it.userId == userIdB &&
                    it.status == SubscriptionRepository.AUDIT_STATUS_REJECTED_BOUND_OTHER_USER
            }
        )
    }

    @Test
    fun `enforceIpLock true with network IP change accepts subscription and logs warning in audit table`() = runTest {
        Settings.Secure.putString(context.contentResolver, Settings.Secure.ANDROID_ID, "hw_iplock_device")
        val userId = UserIdentityManager.getStableUserId(context)
        val futureExpiry = System.currentTimeMillis() + 30L * 86_400_000L

        db.subscriptionCodeDao().upsertCode(
            SubscriptionCodeEntity(
                code = "LOCK-AUDIT-30",
                label = "باقة 5 أشهر",
                durationMinutes = 216_000L,
                isSubscribed = true,
                isActive = true,
                enforceIpLock = true,
                preventDuplicatePerDevice = true,
                boundUserId = userId,
                boundAndroidId = "hw_iplock_device",
                boundIpAddress = "203.0.113.1", // Original IP
                boundDeviceModel = "Pixel",
                activatedAt = System.currentTimeMillis(),
                expiresAt = futureExpiry
            )
        )
        db.settingDao().insertSetting(SettingEntity("active_subscription_code", "LOCK-AUDIT-30"))

        // Switch device to a completely different IP (e.g., mobile data or VPN)
        context.getSharedPreferences("subscription_identity_prefs", Context.MODE_PRIVATE)
            .edit()
            .putString("last_public_ip", "198.51.100.99")
            .putLong("last_public_ip_fetch_at", System.currentTimeMillis())
            .putString("last_network_type", UserIdentityManager.getNetworkType(context))
            .putString("last_local_ip", UserIdentityManager.getLocalIpAddress())
            .commit()

        val repo = SubscriptionRepository(
            db,
            apiServiceOverride = stubSuccessApi(code = "LOCK-AUDIT-30", expiresAt = futureExpiry, enforceIpLock = true)
        )

        val quick = repo.checkLocalAccessQuick(context)
        assertTrue("enforceIpLock must NEVER reject matching userId", quick.isAllowed)
        assertNotNull(quick.activeInfo)

        val session = repo.verifyCurrentSession(context)
        assertTrue("verifyCurrentSession must accept matching userId despite IP change", session.isAllowed)
        assertNotNull(session.activeInfo)

        val decision = repo.evaluateCodeBinding(
            db.subscriptionCodeDao().getCode("LOCK-AUDIT-30")!!,
            UserIdentityManager.getCachedSnapshot(context)
        )
        assertTrue(decision is CodeBindingDecision.Allowed)
        assertNotNull((decision as CodeBindingDecision.Allowed).ipMismatchWarning)

        val logs = db.subscriptionAuditLogDao().getRecentLogsSync()
        assertTrue(
            logs.any {
                it.codeEntered == "LOCK-AUDIT-30" &&
                    it.userId == userId &&
                    it.ipAddress == "198.51.100.99" &&
                    it.status == SubscriptionRepository.AUDIT_STATUS_IP_CHANGE_WARNING
            }
        )
    }

    @Test
    fun `migration from db version 3 to 5 preserves all data migrates network IP and backfills account identity`() = runTest {
        val dbName = "migration_v3_to_v5_test.db"
        val dbFile = context.getDatabasePath(dbName)
        dbFile.parentFile?.mkdirs()
        if (dbFile.exists()) dbFile.delete()

        // Build an authentic Room v3 database schema and populate sample rows
        val sqlite = SQLiteDatabase.openOrCreateDatabase(dbFile, null)
        try {
            sqlite.execSQL(
                """
                CREATE TABLE `contacts_table` (
                    `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                    `name` TEXT NOT NULL,
                    `phone` TEXT NOT NULL,
                    `originalPhone` TEXT NOT NULL,
                    `source` TEXT NOT NULL,
                    `timestamp` INTEGER NOT NULL,
                    `lastActivity` INTEGER NOT NULL,
                    `interactionCount` INTEGER NOT NULL,
                    `isSyncedToPhone` INTEGER NOT NULL
                )
                """.trimIndent()
            )
            sqlite.execSQL("CREATE UNIQUE INDEX `index_contacts_table_phone` ON `contacts_table` (`phone`)")
            sqlite.execSQL(
                """
                CREATE TABLE `logs_table` (
                    `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                    `phone` TEXT NOT NULL,
                    `source` TEXT NOT NULL,
                    `status` TEXT NOT NULL,
                    `timestamp` INTEGER NOT NULL,
                    `details` TEXT NOT NULL
                )
                """.trimIndent()
            )
            sqlite.execSQL(
                """
                CREATE TABLE `events_table` (
                    `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                    `phone` TEXT NOT NULL,
                    `type` TEXT NOT NULL,
                    `timestamp` INTEGER NOT NULL,
                    `content` TEXT NOT NULL
                )
                """.trimIndent()
            )
            sqlite.execSQL("CREATE TABLE `settings_table` (`key` TEXT NOT NULL, `value` TEXT NOT NULL, PRIMARY KEY(`key`))")
            sqlite.execSQL(
                """
                CREATE TABLE `subscription_codes_table` (
                    `code` TEXT NOT NULL,
                    `label` TEXT NOT NULL,
                    `durationMinutes` INTEGER NOT NULL,
                    `isLifetime` INTEGER NOT NULL,
                    `isSubscribed` INTEGER NOT NULL,
                    `isActive` INTEGER NOT NULL,
                    `isTrial` INTEGER NOT NULL,
                    `maxContacts` INTEGER,
                    `usedContacts` INTEGER NOT NULL,
                    `enforceIpLock` INTEGER NOT NULL,
                    `preventDuplicatePerDevice` INTEGER NOT NULL,
                    `boundUserId` TEXT,
                    `boundAndroidId` TEXT,
                    `boundIpAddress` TEXT,
                    `boundDeviceModel` TEXT,
                    `activatedAt` INTEGER,
                    `expiresAt` INTEGER,
                    `createdAt` INTEGER NOT NULL,
                    `sourceType` TEXT NOT NULL,
                    PRIMARY KEY(`code`)
                )
                """.trimIndent()
            )
            sqlite.execSQL(
                """
                CREATE TABLE `user_device_profiles_table` (
                    `userId` TEXT NOT NULL,
                    `androidId` TEXT NOT NULL,
                    `installUuid` TEXT NOT NULL,
                    `publicIp` TEXT NOT NULL,
                    `localIp` TEXT NOT NULL,
                    `locationInfo` TEXT NOT NULL,
                    `deviceModel` TEXT NOT NULL,
                    `osVersion` TEXT NOT NULL,
                    `networkType` TEXT NOT NULL,
                    `activeCode` TEXT,
                    `redeemedCodesHistory` TEXT NOT NULL,
                    `firstSeenAt` INTEGER NOT NULL,
                    `lastSeenAt` INTEGER NOT NULL,
                    PRIMARY KEY(`userId`)
                )
                """.trimIndent()
            )
            sqlite.execSQL(
                """
                CREATE TABLE `subscription_audit_logs_table` (
                    `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                    `codeEntered` TEXT NOT NULL,
                    `userId` TEXT NOT NULL,
                    `ipAddress` TEXT NOT NULL,
                    `deviceModel` TEXT NOT NULL,
                    `status` TEXT NOT NULL,
                    `message` TEXT NOT NULL,
                    `timestamp` INTEGER NOT NULL
                )
                """.trimIndent()
            )

            sqlite.execSQL(
                "INSERT INTO `contacts_table` (`name`, `phone`, `originalPhone`, `source`, `timestamp`, `lastActivity`, `interactionCount`, `isSyncedToPhone`) VALUES ('عميل مهم', '774440982', '+967774440982', 'واتساب', 1000, 2000, 3, 1)"
            )
            sqlite.execSQL(
                "INSERT INTO `subscription_codes_table` (`code`, `label`, `durationMinutes`, `isLifetime`, `isSubscribed`, `isActive`, `isTrial`, `maxContacts`, `usedContacts`, `enforceIpLock`, `preventDuplicatePerDevice`, `boundUserId`, `boundAndroidId`, `boundIpAddress`, `boundDeviceModel`, `activatedAt`, `expiresAt`, `createdAt`, `sourceType`) VALUES ('MIG-CODE-1', 'باقة 5 أشهر', 216000, 0, 1, 1, 0, 500, 12, 1, 1, 'USR-111', 'aid-111', '41.33.10.20', 'Pixel', 1000, 9999999999999, 1000, 'SERVER_API')"
            )
            sqlite.execSQL(
                "INSERT INTO `user_device_profiles_table` (`userId`, `androidId`, `installUuid`, `publicIp`, `localIp`, `locationInfo`, `deviceModel`, `osVersion`, `networkType`, `activeCode`, `redeemedCodesHistory`, `firstSeenAt`, `lastSeenAt`) VALUES ('USR-111', 'aid-111', 'uuid-111', '41.33.10.20', '192.168.1.10', 'Sanaa', 'Pixel 8', 'Android 15', 'Wi-Fi', 'MIG-CODE-1', 'MIG-CODE-1', 1000, 5000)"
            )
            sqlite.execSQL(
                "INSERT INTO `user_device_profiles_table` (`userId`, `androidId`, `installUuid`, `publicIp`, `localIp`, `locationInfo`, `deviceModel`, `osVersion`, `networkType`, `activeCode`, `redeemedCodesHistory`, `firstSeenAt`, `lastSeenAt`) VALUES ('USR-222', 'aid-222', 'uuid-222', '102.45.88.12', '10.0.0.2', 'Aden', 'Galaxy S24', 'Android 15', 'بيانات الهاتف', NULL, '', 2000, 6000)"
            )
            sqlite.execSQL(
                "INSERT INTO `subscription_audit_logs_table` (`codeEntered`, `userId`, `ipAddress`, `deviceModel`, `status`, `message`, `timestamp`) VALUES ('MIG-CODE-1', 'USR-111', '41.33.10.20', 'Pixel 8', 'ACTIVATED', 'Old log preserved', 4500)"
            )
            sqlite.version = 3
        } finally {
            sqlite.close()
        }

        // Open with Room v5 + full migration chain (Room validates complete v5 schema integrity)
        val migratedDb = Room.databaseBuilder(context, AppDatabase::class.java, dbName)
            .addMigrations(
                AppDatabase.MIGRATION_1_2,
                AppDatabase.MIGRATION_2_3,
                AppDatabase.MIGRATION_3_4,
                AppDatabase.MIGRATION_4_5
            )
            .allowMainThreadQueries()
            .build()
        try {
            val contacts = migratedDb.contactDao().getAllContactsSync()
            assertEquals(1, contacts.size)
            assertEquals("عميل مهم", contacts.single().name)

            val code = migratedDb.subscriptionCodeDao().getCode("MIG-CODE-1")
            assertNotNull(code)
            assertEquals("USR-111", code!!.boundUserId)
            assertEquals("USR-111", code.boundAccountId)
            assertEquals(12, code.usedContacts)

            val profiles = migratedDb.userDeviceProfileDao().getAllProfilesSync()
            assertEquals(2, profiles.size)
            val p1 = migratedDb.userDeviceProfileDao().getProfile("USR-111")
            assertNotNull(p1)
            assertEquals("MIG-CODE-1", p1!!.activeCode)
            assertEquals("USR-111", p1.currentUserId)
            assertEquals("USR-111", p1.accountId)
            assertEquals("pending", p1.accountType)
            assertEquals("active", p1.accountStatus)

            val event1 = migratedDb.userNetworkEventDao().getLatest("USR-111")
            assertNotNull(event1)
            assertEquals("41.33.10.20", event1!!.publicIp)
            assertEquals("Wi-Fi", event1.networkType)
            assertEquals(5000L, event1.recordedAt)

            val event2 = migratedDb.userNetworkEventDao().getLatest("USR-222")
            assertNotNull(event2)
            assertEquals("102.45.88.12", event2!!.publicIp)
            assertEquals("بيانات الهاتف", event2.networkType)
            assertEquals(6000L, event2.recordedAt)

            val auditLogs = migratedDb.subscriptionAuditLogDao().getRecentLogsSync()
            assertTrue(auditLogs.any { it.message == "Old log preserved" })
            assertTrue(auditLogs.any { it.eventType == "CODE_ACTIVATED" && it.codeEntered == "MIG-CODE-1" })
        } finally {
            migratedDb.close()
            dbFile.delete()
        }
    }

    @Test
    fun `reinstall simulation keeps userId stable across cleared prefs via ANDROID_ID`() {
        Settings.Secure.putString(context.contentResolver, Settings.Secure.ANDROID_ID, "reinstall_persist_id_777")
        val beforeReinstallId = UserIdentityManager.getStableUserId(context)

        // Simulate app uninstall/reinstall clearing SharedPreferences
        context.getSharedPreferences("subscription_identity_prefs", Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()

        val afterReinstallId = UserIdentityManager.getStableUserId(context)
        assertEquals(beforeReinstallId, afterReinstallId)
    }

    private fun stubSuccessApi(
        code: String,
        expiresAt: Long,
        enforceIpLock: Boolean = false
    ): SubscriptionApiService = object : SubscriptionApiService {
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
                enforceIpLock = enforceIpLock,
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
                enforceIpLock = enforceIpLock,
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
