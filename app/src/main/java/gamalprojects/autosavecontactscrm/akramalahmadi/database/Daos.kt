package gamalsolutions.gamalprojects.autosavecontactscrm.database

import androidx.room.*
import kotlinx.coroutines.flow.Flow

@Dao
interface ContactDao {
    @Query("SELECT * FROM contacts_table ORDER BY timestamp DESC")
    fun getAllContacts(): Flow<List<Contact>>

    @Query("SELECT * FROM contacts_table ORDER BY timestamp DESC")
    suspend fun getAllContactsSync(): List<Contact>

    @Query("SELECT * FROM contacts_table WHERE phone = :phone LIMIT 1")
    suspend fun getContactByPhone(phone: String): Contact?

    @Query("SELECT COUNT(*) FROM contacts_table")
    fun getContactsCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM contacts_table")
    suspend fun getContactsCountSync(): Int

    @Query("SELECT * FROM contacts_table ORDER BY timestamp DESC LIMIT 1")
    fun getLatestContact(): Flow<Contact?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertContact(contact: Contact): Long

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertContactIfAbsent(contact: Contact): Long

    @Update
    suspend fun updateContact(contact: Contact)

    @Delete
    suspend fun deleteContact(contact: Contact): Int

    @Query("DELETE FROM contacts_table")
    suspend fun deleteAllContacts()
}

@Dao
interface LogEntryDao {
    @Query("SELECT * FROM logs_table ORDER BY timestamp DESC")
    fun getAllLogs(): Flow<List<LogEntry>>

    @Query("SELECT * FROM logs_table ORDER BY timestamp DESC")
    suspend fun getAllLogsSync(): List<LogEntry>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertLog(log: LogEntry)

    @Query("DELETE FROM logs_table")
    suspend fun deleteAllLogs()
}

@Dao
interface PhoneEventDao {
    @Query("SELECT * FROM events_table ORDER BY timestamp DESC")
    fun getAllEvents(): Flow<List<PhoneEvent>>

    @Query("SELECT * FROM events_table ORDER BY timestamp DESC")
    suspend fun getAllEventsSync(): List<PhoneEvent>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertEvent(event: PhoneEvent)

    @Query("DELETE FROM events_table")
    suspend fun deleteAllEvents()
}

@Dao
interface SettingDao {
    @Query("SELECT * FROM settings_table WHERE `key` = :key LIMIT 1")
    suspend fun getSetting(key: String): SettingEntity?

    @Query("SELECT * FROM settings_table WHERE `key` = :key LIMIT 1")
    fun getSettingFlow(key: String): Flow<SettingEntity?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSetting(setting: SettingEntity)
}

@Dao
interface SubscriptionCodeDao {
    @Query("SELECT * FROM subscription_codes_table ORDER BY createdAt DESC")
    fun getAllCodes(): Flow<List<SubscriptionCodeEntity>>

    @Query("SELECT * FROM subscription_codes_table WHERE code = :code LIMIT 1")
    suspend fun getCode(code: String): SubscriptionCodeEntity?

    @Query("SELECT * FROM subscription_codes_table WHERE code = :code LIMIT 1")
    fun observeCode(code: String): Flow<SubscriptionCodeEntity?>

    @Query("SELECT * FROM subscription_codes_table WHERE boundAccountId = :accountId ORDER BY createdAt DESC")
    suspend fun findByBoundAccountId(accountId: String): List<SubscriptionCodeEntity>

    @Query("SELECT * FROM subscription_codes_table WHERE recoverySecretHash = :hash LIMIT 1")
    suspend fun findByRecoveryHash(hash: String): SubscriptionCodeEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertCode(item: SubscriptionCodeEntity)

    @Delete
    suspend fun deleteCode(item: SubscriptionCodeEntity)

    @Query("DELETE FROM subscription_codes_table WHERE UPPER(code) = UPPER(:code)")
    suspend fun deleteCodeByValue(code: String)
}

@Dao
interface UserDeviceProfileDao {
    @Query("SELECT * FROM user_device_profiles_table WHERE userId = :userId LIMIT 1")
    suspend fun getProfile(userId: String): UserDeviceProfileEntity?

    @Query("SELECT * FROM user_device_profiles_table WHERE accountId = :accountId LIMIT 1")
    suspend fun findByAccountId(accountId: String): UserDeviceProfileEntity?

    @Query("SELECT * FROM user_device_profiles_table WHERE accountId = :accountId LIMIT 1")
    fun observeByAccountId(accountId: String): Flow<UserDeviceProfileEntity?>

    @Query("SELECT * FROM user_device_profiles_table WHERE recoverySecretHash = :hash LIMIT 1")
    suspend fun findByRecoveryHash(hash: String): UserDeviceProfileEntity?

    @Query("SELECT * FROM user_device_profiles_table WHERE currentUserId = :currentUserId LIMIT 1")
    suspend fun findByCurrentUserId(currentUserId: String): UserDeviceProfileEntity?

    @Query("SELECT * FROM user_device_profiles_table WHERE currentUserId = :currentUserId OR userId = :currentUserId ORDER BY lastSeenAt DESC LIMIT 1")
    fun observeByCurrentOrOriginalUserId(currentUserId: String): Flow<UserDeviceProfileEntity?>

    @Query("SELECT * FROM user_device_profiles_table WHERE currentUserId = :userId OR userId = :userId ORDER BY lastSeenAt DESC LIMIT 1")
    suspend fun findByCurrentOrOriginalUserId(userId: String): UserDeviceProfileEntity?

    @Query(
        """
        UPDATE user_device_profiles_table SET
            accountStatus = :accountStatus,
            currentUserId = :currentUserId,
            activeCode = :activeCode,
            subscriptionStartedAt = :subscriptionStartedAt,
            subscriptionExpiresAt = :subscriptionExpiresAt,
            remainingMinutes = :remainingMinutes,
            restoreCount = :restoreCount,
            lastRestoredAt = :lastRestoredAt,
            suspendedAt = :suspendedAt,
            restoreRequestedAt = :restoreRequestedAt,
            lastSeenAt = :lastSeenAt
        WHERE userId = :userId
        """
    )
    suspend fun updateAfterEvent(
        userId: String,
        accountStatus: String,
        currentUserId: String,
        activeCode: String?,
        subscriptionStartedAt: Long?,
        subscriptionExpiresAt: Long?,
        remainingMinutes: Long,
        restoreCount: Int,
        lastRestoredAt: Long?,
        suspendedAt: Long?,
        restoreRequestedAt: Long?,
        lastSeenAt: Long
    )

    @Query(
        """
        UPDATE user_device_profiles_table SET
            accountId = :accountId,
            accountType = :accountType,
            recoverySecretHash = :recoverySecretHash,
            lastSeenAt = :updatedAt
        WHERE userId = :userId
        """
    )
    suspend fun updateAccountIdentity(
        userId: String,
        accountId: String,
        accountType: String,
        recoverySecretHash: String,
        updatedAt: Long = System.currentTimeMillis()
    )

    @Query("SELECT * FROM user_device_profiles_table ORDER BY lastSeenAt DESC")
    fun getAllProfiles(): Flow<List<UserDeviceProfileEntity>>

    @Query("SELECT * FROM user_device_profiles_table ORDER BY lastSeenAt DESC")
    suspend fun getAllProfilesSync(): List<UserDeviceProfileEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertProfile(profile: UserDeviceProfileEntity)
}

@Dao
interface UserNetworkEventDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(event: UserNetworkEventEntity): Long

    @Query("SELECT * FROM user_network_events WHERE userId = :userId ORDER BY recordedAt DESC, id DESC LIMIT 1")
    suspend fun getLatest(userId: String): UserNetworkEventEntity?

    @Query("SELECT * FROM user_network_events WHERE userId = :userId ORDER BY recordedAt DESC, id DESC")
    fun getHistory(userId: String): Flow<List<UserNetworkEventEntity>>

    @Query("SELECT * FROM user_network_events WHERE userId = :userId ORDER BY recordedAt DESC, id DESC")
    suspend fun getHistorySync(userId: String): List<UserNetworkEventEntity>
}

@Dao
interface SubscriptionAuditLogDao {
    @Query("SELECT * FROM subscription_audit_logs_table ORDER BY timestamp DESC, id DESC LIMIT 100")
    fun getRecentLogs(): Flow<List<SubscriptionAuditLogEntity>>

    @Query("SELECT * FROM subscription_audit_logs_table ORDER BY timestamp DESC, id DESC LIMIT 100")
    suspend fun getRecentLogsSync(): List<SubscriptionAuditLogEntity>

    @Query("SELECT * FROM subscription_audit_logs_table WHERE accountId = :accountId ORDER BY timestamp DESC, id DESC LIMIT :limit")
    fun getHistoryForAccount(accountId: String, limit: Int = 20): Flow<List<SubscriptionAuditLogEntity>>

    @Query("SELECT * FROM subscription_audit_logs_table WHERE accountId = :accountId ORDER BY timestamp DESC, id DESC LIMIT :limit")
    suspend fun getHistoryForAccountSync(accountId: String, limit: Int = 20): List<SubscriptionAuditLogEntity>

    @Query("SELECT * FROM subscription_audit_logs_table WHERE accountId = :accountId OR userId = :userId ORDER BY timestamp DESC, id DESC LIMIT :limit")
    fun getHistoryForAccountOrUser(accountId: String, userId: String, limit: Int = 20): Flow<List<SubscriptionAuditLogEntity>>

    @Query("SELECT COUNT(*) FROM subscription_audit_logs_table WHERE accountId = :accountId AND eventType = :type")
    suspend fun countByEventType(accountId: String, type: String): Int

    @Query("SELECT * FROM subscription_audit_logs_table WHERE accountId = :accountId AND eventType = :type ORDER BY timestamp DESC, id DESC LIMIT 1")
    suspend fun getLatestByEventType(accountId: String, type: String): SubscriptionAuditLogEntity?

    @Query("SELECT * FROM subscription_audit_logs_table WHERE userId = :userId AND eventType = :type ORDER BY timestamp DESC, id DESC LIMIT 1")
    suspend fun getLatestByEventTypeForUser(userId: String, type: String): SubscriptionAuditLogEntity?

    @Query("DELETE FROM subscription_audit_logs_table WHERE eventType = 'NETWORK_CHANGED' AND timestamp < :cutoffMillis")
    suspend fun pruneNetworkChangedOlderThan(cutoffMillis: Long): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertLog(log: SubscriptionAuditLogEntity)

    @Query("DELETE FROM subscription_audit_logs_table")
    suspend fun clearAllLogs()
}
