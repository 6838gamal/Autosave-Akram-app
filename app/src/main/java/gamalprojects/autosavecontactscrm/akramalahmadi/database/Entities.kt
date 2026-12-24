package gamalsolutions.gamalprojects.autosavecontactscrm.database

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "contacts_table",
    indices = [Index(value = ["phone"], unique = true)]
)
data class Contact(
    @PrimaryKey(autoGenerate = true) val id: Int = 0,
    val name: String,
    val phone: String, // Normalized phone number
    val originalPhone: String,
    val source: String, // "مكالمة", "رسالة SMS", "واتساب"
    val timestamp: Long = System.currentTimeMillis(),
    val lastActivity: Long = System.currentTimeMillis(),
    val interactionCount: Int = 1,
    val isSyncedToPhone: Boolean = false
)

@Entity(tableName = "logs_table")
data class LogEntry(
    @PrimaryKey(autoGenerate = true) val id: Int = 0,
    val phone: String,
    val source: String,
    val status: String, // "تم الحفظ تلقائياً", "تم التجاهل (محفوظ مسبقاً)", "تحديث النشاط", "خطأ في الحفظ"
    val timestamp: Long = System.currentTimeMillis(),
    val details: String
)

@Entity(tableName = "events_table")
data class PhoneEvent(
    @PrimaryKey(autoGenerate = true) val id: Int = 0,
    val phone: String,
    val type: String, // "مكالمة واردة", "مكالمة صادرة", "رسالة SMS", "إشعار واتساب"
    val timestamp: Long = System.currentTimeMillis(),
    val content: String
)

@Entity(tableName = "settings_table")
data class SettingEntity(
    @PrimaryKey val key: String,
    val value: String
)

@Entity(
    tableName = "subscription_codes_table",
    indices = [
        Index(value = ["boundAccountId"])
    ]
)
data class SubscriptionCodeEntity(
    @PrimaryKey val code: String,
    val label: String = "",
    val durationMinutes: Long = 43200L, // Default 30 days
    val isLifetime: Boolean = false,
    val isSubscribed: Boolean = true,
    val isActive: Boolean = true,
    val isTrial: Boolean = false,
    val maxContacts: Int? = null, // null or <= 0 means unlimited
    val usedContacts: Int = 0,
    val enforceIpLock: Boolean = false,
    val preventDuplicatePerDevice: Boolean = true,
    val boundUserId: String? = null,
    val boundAndroidId: String? = null,
    /**
     * Audit & diagnostic metadata only (records public IP observed at activation/sync).
     * MUST NEVER be used to accept or reject a subscription code.
     */
    val boundIpAddress: String? = null,
    val boundDeviceModel: String? = null,
    val activatedAt: Long? = null,
    val expiresAt: Long? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val sourceType: String = "POSTGRES_API",
    val boundAccountId: String? = null,
    val recoverySecretHash: String? = null
)

@Entity(
    tableName = "user_device_profiles_table",
    indices = [
        Index(value = ["accountId"]),
        Index(value = ["currentUserId"]),
        Index(value = ["recoverySecretHash"])
    ]
)
data class UserDeviceProfileEntity(
    @PrimaryKey val userId: String,
    val androidId: String,
    val installUuid: String,
    val deviceModel: String,
    val osVersion: String,
    val activeCode: String? = null,
    val redeemedCodesHistory: String = "",
    val firstSeenAt: Long = System.currentTimeMillis(),
    val lastSeenAt: Long = System.currentTimeMillis(),
    val accountId: String? = null,
    @ColumnInfo(defaultValue = "'pending'") val accountType: String = "pending",
    val recoverySecretHash: String? = null,
    @ColumnInfo(defaultValue = "'active'") val accountStatus: String = "active",
    @ColumnInfo(defaultValue = "''") val currentUserId: String = "",
    val subscriptionStartedAt: Long? = null,
    val subscriptionExpiresAt: Long? = null,
    @ColumnInfo(defaultValue = "0") val remainingMinutes: Long = 0L,
    @ColumnInfo(defaultValue = "0") val restoreCount: Int = 0,
    val lastRestoredAt: Long? = null,
    val suspendedAt: Long? = null,
    val restoreRequestedAt: Long? = null
)

@Entity(
    tableName = "user_network_events",
    indices = [
        Index(value = ["userId", "recordedAt"]),
        Index(value = ["userId"])
    ]
)
data class UserNetworkEventEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val userId: String,
    val publicIp: String,
    val localIp: String,
    val locationInfo: String = "",
    val networkType: String,
    val recordedAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "subscription_audit_logs_table",
    indices = [
        Index(value = ["accountId"]),
        Index(value = ["eventType"])
    ]
)
data class SubscriptionAuditLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Int = 0,
    val codeEntered: String,
    val userId: String,
    val ipAddress: String,
    val deviceModel: String,
    val status: String,
    val message: String,
    val timestamp: Long = System.currentTimeMillis(),
    val accountId: String? = null,
    @ColumnInfo(defaultValue = "''") val eventType: String = "",
    val metadataJson: String? = null
)
