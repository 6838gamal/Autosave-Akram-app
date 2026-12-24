package gamalsolutions.gamalprojects.autosavecontactscrm.repositories

import androidx.room.withTransaction
import gamalsolutions.gamalprojects.autosavecontactscrm.database.AppDatabase
import gamalsolutions.gamalprojects.autosavecontactscrm.database.SubscriptionAuditLogEntity
import gamalsolutions.gamalprojects.autosavecontactscrm.database.UserDeviceProfileEntity
import gamalsolutions.gamalprojects.autosavecontactscrm.managers.SubscriptionConstants
import gamalsolutions.gamalprojects.autosavecontactscrm.managers.SystemTimeProvider
import gamalsolutions.gamalprojects.autosavecontactscrm.managers.TimeProvider
import kotlin.math.abs

class SubscriptionRecordManager(
    private val db: AppDatabase,
    private val timeProvider: TimeProvider = SystemTimeProvider
) {
    private val auditLogDao = db.subscriptionAuditLogDao()
    private val profileDao = db.userDeviceProfileDao()

    companion object {
        private const val CLOCK_TAMPER_LOG_COOLDOWN_MS = 15L * 60_000L
        private const val NETWORK_AUDIT_RETENTION_MS = 14L * 86_400_000L
    }

    /**
     * Atomically appends an audit event to `subscription_audit_logs_table` and applies any
     * summary state update to `user_device_profiles_table` inside a single Room transaction.
     */
    suspend fun recordEvent(
        event: SubscriptionEvent,
        nowMillis: Long = timeProvider.wallClock(),
        targetProfileUserId: String? = null,
        profileUpdater: ((UserDeviceProfileEntity) -> UserDeviceProfileEntity)? = null
    ): Boolean {
        if (event is SubscriptionEvent.NetworkChanged) {
            val latestNetworkEvent = auditLogDao.getLatestByEventTypeForUser(event.userId, SubscriptionEvent.NetworkChanged.TYPE)
            if (latestNetworkEvent != null && abs(nowMillis - latestNetworkEvent.timestamp) < SubscriptionConstants.NETWORK_EVENT_RATE_LIMIT_MS) {
                return false
            }
        }

        db.withTransaction {
            val resolvedAccountId = event.accountId?.takeIf { it.isNotBlank() }
                ?: profileDao.findByCurrentOrOriginalUserId(targetProfileUserId ?: event.userId)?.accountId
                ?: event.userId

            auditLogDao.insertLog(
                SubscriptionAuditLogEntity(
                    codeEntered = event.code,
                    userId = event.userId,
                    ipAddress = event.ipAddress,
                    deviceModel = event.deviceModel,
                    status = event.eventType,
                    message = event.message,
                    timestamp = nowMillis,
                    accountId = resolvedAccountId,
                    eventType = event.eventType,
                    metadataJson = event.toJson()
                )
            )

            if (profileUpdater != null) {
                val existingProfile = (targetProfileUserId?.let { profileDao.getProfile(it) })
                    ?: event.accountId?.takeIf { it.isNotBlank() }?.let { profileDao.findByAccountId(it) }
                    ?: profileDao.findByCurrentOrOriginalUserId(event.userId)
                if (existingProfile != null) {
                    val updated = profileUpdater(existingProfile)
                    profileDao.updateAfterEvent(
                        userId = updated.userId,
                        accountStatus = updated.accountStatus,
                        currentUserId = updated.currentUserId.ifBlank { updated.userId },
                        activeCode = updated.activeCode,
                        subscriptionStartedAt = updated.subscriptionStartedAt,
                        subscriptionExpiresAt = updated.subscriptionExpiresAt,
                        remainingMinutes = updated.remainingMinutes,
                        restoreCount = updated.restoreCount,
                        lastRestoredAt = updated.lastRestoredAt,
                        suspendedAt = updated.suspendedAt,
                        restoreRequestedAt = updated.restoreRequestedAt,
                        lastSeenAt = updated.lastSeenAt
                    )
                    if (updated.accountId != existingProfile.accountId ||
                        updated.accountType != existingProfile.accountType ||
                        updated.recoverySecretHash != existingProfile.recoverySecretHash
                    ) {
                        val safeAccountId = updated.accountId ?: updated.userId
                        val safeHash = updated.recoverySecretHash.orEmpty()
                        if (safeHash.isNotBlank()) {
                            profileDao.updateAccountIdentity(
                                userId = updated.userId,
                                accountId = safeAccountId,
                                accountType = updated.accountType,
                                recoverySecretHash = safeHash,
                                updatedAt = updated.lastSeenAt
                            )
                        }
                    }
                }
            }

            if (event is SubscriptionEvent.NetworkChanged) {
                auditLogDao.pruneNetworkChangedOlderThan(nowMillis - NETWORK_AUDIT_RETENTION_MS)
            }
        }
        return true
    }

    suspend fun recordClockTamperingIfNeeded(
        accountId: String?,
        userId: String,
        code: String,
        ipAddress: String,
        deviceModel: String,
        expectedMinMillis: Long,
        observedMillis: Long
    ): Boolean {
        val recent = auditLogDao.getLatestByEventTypeForUser(userId, SubscriptionEvent.ClockTampering.TYPE)
        if (recent != null && abs(observedMillis - recent.timestamp) < CLOCK_TAMPER_LOG_COOLDOWN_MS) {
            return false
        }
        return recordEvent(
            event = SubscriptionEvent.ClockTampering(
                accountId = accountId,
                userId = userId,
                code = code,
                ipAddress = ipAddress,
                deviceModel = deviceModel,
                expectedMinMillis = expectedMinMillis,
                observedMillis = observedMillis
            ),
            nowMillis = observedMillis
        )
    }

    suspend fun recordEventsInTransaction(
        events: List<SubscriptionEvent>,
        nowMillis: Long = timeProvider.wallClock(),
        targetProfileUserId: String? = null,
        profileUpdater: ((UserDeviceProfileEntity) -> UserDeviceProfileEntity)? = null
    ) {
        if (events.isEmpty()) return
        db.withTransaction {
            val lookupProfile = (targetProfileUserId?.let { profileDao.getProfile(it) })
                ?: events.firstNotNullOfOrNull { it.accountId?.takeIf { id -> id.isNotBlank() } }
                    ?.let { profileDao.findByAccountId(it) }
                ?: profileDao.findByCurrentOrOriginalUserId(events.first().userId)

            val resolvedAccountId = events.firstNotNullOfOrNull { it.accountId?.takeIf { id -> id.isNotBlank() } }
                ?: lookupProfile?.accountId
                ?: events.first().userId

            for (event in events) {
                auditLogDao.insertLog(
                    SubscriptionAuditLogEntity(
                        codeEntered = event.code,
                        userId = event.userId,
                        ipAddress = event.ipAddress,
                        deviceModel = event.deviceModel,
                        status = event.eventType,
                        message = event.message,
                        timestamp = nowMillis,
                        accountId = event.accountId?.takeIf { it.isNotBlank() } ?: resolvedAccountId,
                        eventType = event.eventType,
                        metadataJson = event.toJson()
                    )
                )
            }

            if (lookupProfile != null && profileUpdater != null) {
                val updated = profileUpdater(lookupProfile)
                profileDao.updateAfterEvent(
                    userId = updated.userId,
                    accountStatus = updated.accountStatus,
                    currentUserId = updated.currentUserId.ifBlank { updated.userId },
                    activeCode = updated.activeCode,
                    subscriptionStartedAt = updated.subscriptionStartedAt,
                    subscriptionExpiresAt = updated.subscriptionExpiresAt,
                    remainingMinutes = updated.remainingMinutes,
                    restoreCount = updated.restoreCount,
                    lastRestoredAt = updated.lastRestoredAt,
                    suspendedAt = updated.suspendedAt,
                    restoreRequestedAt = updated.restoreRequestedAt,
                    lastSeenAt = updated.lastSeenAt
                )
                if (updated.accountId != lookupProfile.accountId ||
                    updated.accountType != lookupProfile.accountType ||
                    updated.recoverySecretHash != lookupProfile.recoverySecretHash
                ) {
                    val safeAccountId = updated.accountId ?: updated.userId
                    val safeHash = updated.recoverySecretHash.orEmpty()
                    if (safeHash.isNotBlank()) {
                        profileDao.updateAccountIdentity(
                            userId = updated.userId,
                            accountId = safeAccountId,
                            accountType = updated.accountType,
                            recoverySecretHash = safeHash,
                            updatedAt = updated.lastSeenAt
                        )
                    }
                }
            }
        }
    }
}
