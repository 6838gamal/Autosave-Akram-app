package gamalprojects.autosavecontactscrm.akramalahmadi.repositories

import android.content.Context
import gamalprojects.autosavecontactscrm.akramalahmadi.BuildConfig
import gamalprojects.autosavecontactscrm.akramalahmadi.database.AppDatabase
import gamalprojects.autosavecontactscrm.akramalahmadi.database.Contact
import gamalprojects.autosavecontactscrm.akramalahmadi.database.SettingEntity
import gamalprojects.autosavecontactscrm.akramalahmadi.database.SubscriptionAuditLogEntity
import gamalprojects.autosavecontactscrm.akramalahmadi.database.SubscriptionCodeEntity
import gamalprojects.autosavecontactscrm.akramalahmadi.database.UserDeviceProfileEntity
import gamalprojects.autosavecontactscrm.akramalahmadi.managers.AppPreferences
import gamalprojects.autosavecontactscrm.akramalahmadi.managers.ClockTamperingGuard
import gamalprojects.autosavecontactscrm.akramalahmadi.managers.SecureRecoveryStore
import gamalprojects.autosavecontactscrm.akramalahmadi.managers.SubscriptionConstants
import gamalprojects.autosavecontactscrm.akramalahmadi.managers.SystemTimeProvider
import gamalprojects.autosavecontactscrm.akramalahmadi.managers.TimeProvider
import gamalprojects.autosavecontactscrm.akramalahmadi.managers.UserIdentityManager
import gamalprojects.autosavecontactscrm.akramalahmadi.managers.UserNetworkSnapshot
import gamalprojects.autosavecontactscrm.akramalahmadi.network.ClientSyncBatchRequest
import gamalprojects.autosavecontactscrm.akramalahmadi.network.ClientSyncItem
import gamalprojects.autosavecontactscrm.akramalahmadi.network.FlexibleLongAdapterFactory
import gamalprojects.autosavecontactscrm.akramalahmadi.network.RecoverIdentityRequest
import gamalprojects.autosavecontactscrm.akramalahmadi.network.RecoverIdentityResponse
import gamalprojects.autosavecontactscrm.akramalahmadi.network.SubscriptionActivateRequest
import gamalprojects.autosavecontactscrm.akramalahmadi.network.SubscriptionApiResponse
import gamalprojects.autosavecontactscrm.akramalahmadi.network.SubscriptionApiService
import gamalprojects.autosavecontactscrm.akramalahmadi.network.SubscriptionConnectRequest
import gamalprojects.autosavecontactscrm.akramalahmadi.network.SubscriptionReviewRequest
import gamalprojects.autosavecontactscrm.akramalahmadi.network.SubscriptionUsageRequest
import gamalprojects.autosavecontactscrm.akramalahmadi.network.SubscriptionVerifyRequest
import gamalprojects.autosavecontactscrm.akramalahmadi.notifications.NotificationHelper
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar

sealed class DbConnectionStatus {
    data object Checking : DbConnectionStatus()
    data class Connected(val message: String, val syncedAt: Long = System.currentTimeMillis()) : DbConnectionStatus()
    data class Disconnected(val reason: String) : DbConnectionStatus()
    data class NotConfigured(val message: String) : DbConnectionStatus()
}

sealed class ActivationResult {
    data class Success(
        val info: ActiveSubscriptionInfo,
        val snapshot: UserNetworkSnapshot,
        val message: String,
        val generatedRecoverySecret: String? = null,
        val accountId: String? = null,
        val accountType: String? = null
    ) : ActivationResult()

    data class Failure(
        val reason: String,
        val isConnectionError: Boolean = false
    ) : ActivationResult()
}

sealed class ReviewRequestResult {
    data class Success(val message: String, val requestId: String? = null) : ReviewRequestResult()
    data class Failure(val reason: String, val isConnectionError: Boolean = false) : ReviewRequestResult()
}

sealed class RestoreAccountResult {
    data class SuspendedPendingVerification(
        val accountId: String,
        val accountType: String,
        val oldUserId: String,
        val newUserId: String,
        val deviceModel: String,
        val remainingMinutes: Long,
        val requestedAt: Long,
        val whatsappMessage: String,
        val restoreCount: Int
    ) : RestoreAccountResult()

    data class AlreadyActive(
        val message: String,
        val isSuspended: Boolean = false,
        val whatsappMessage: String? = null
    ) : RestoreAccountResult()

    data class Failed(val reason: String) : RestoreAccountResult()
}

sealed class ReactivationResult {
    data class Success(
        val profile: UserDeviceProfileEntity,
        val message: String
    ) : ReactivationResult()

    data class Failed(val reason: String) : ReactivationResult()
}

sealed class MigrationBindingResult {
    data class Success(
        val accountId: String,
        val accountType: String,
        val generatedRecoverySecret: String?
    ) : MigrationBindingResult()

    data class AccountAlreadyExists(
        val reason: String,
        val accountId: String,
        val recoveryData: RecoverIdentityResponse? = null
    ) : MigrationBindingResult()

    data class Failed(val reason: String) : MigrationBindingResult()
}

sealed class StartupAccountBindingResult {
    data class Success(
        val accountId: String,
        val accountType: String,
        val generatedRecoverySecret: String?,
        val syncedToServer: Boolean
    ) : StartupAccountBindingResult()

    data class AccountAlreadyExists(
        val reason: String,
        val accountId: String,
        val recoveryData: RecoverIdentityResponse? = null
    ) : StartupAccountBindingResult()

    data class DeferredOffline(
        val reason: String,
        val accountId: String
    ) : StartupAccountBindingResult()

    data class Failed(val reason: String) : StartupAccountBindingResult()
}

enum class SubscriptionPlanTier(
    val displayTitle: String,
    val expectedMonths: Int,
    val fallbackDays: Long
) {
    ONE_MONTH("باقة شهر واحد", 1, 30L),
    FIVE_MONTHS("باقة 5 أشهر", 5, 150L),
    TWELVE_MONTHS("باقة 12 شهراً", 12, 365L),
    TIMED("اشتراك محدد المدة", 0, 0L)
}

data class ActiveSubscriptionInfo(
    val code: String,
    val label: String,
    val planTier: SubscriptionPlanTier,
    val isLifetime: Boolean,
    val isSubscribed: Boolean,
    val isActive: Boolean,
    val isTrial: Boolean,
    val maxContacts: Int?,
    val usedContacts: Int,
    val currentlySavedContacts: Int = 0,
    val deletedContacts: Int = 0,
    val activatedAt: Long,
    val expiresAt: Long?,
    val boundUserId: String,
    val boundIpAddress: String,
    val deviceModel: String,
    val accountId: String? = null,
    val accountType: String = SubscriptionConstants.ACCOUNT_TYPE_PENDING,
    val accountStatus: String = SubscriptionConstants.ACCOUNT_STATUS_ACTIVE,
    val restoreCount: Int = 0
) {
    fun isExpired(now: Long = System.currentTimeMillis()): Boolean {
        if (isLifetime) return false
        val exp = expiresAt ?: return true
        return now >= exp
    }

    fun isQuotaReached(): Boolean {
        val max = maxContacts ?: return false
        if (max <= 0) return false
        return usedContacts >= max
    }

    fun remainingContacts(): Int? {
        val max = maxContacts ?: return null
        if (max <= 0) return null
        return (max - usedContacts).coerceAtLeast(0)
    }

    fun remainingProgress(now: Long = System.currentTimeMillis()): Float {
        val exp = expiresAt ?: return 0f
        val total = (exp - activatedAt).coerceAtLeast(1L)
        val remaining = (exp - now).coerceAtLeast(0L)
        return (remaining.toFloat() / total.toFloat()).coerceIn(0f, 1f)
    }
}

data class FreeAccessState(
    val usedContacts: Int = 0,
    val currentlySavedContacts: Int = 0,
    val deletedContacts: Int = 0,
    val limit: Int = SubscriptionRepository.FREE_CONTACTS_LIMIT,
    val isExhausted: Boolean = false
) {
    val remainingContacts: Int get() = (limit - usedContacts).coerceAtLeast(0)
}

data class SessionVerifyOutcome(
    val activeInfo: ActiveSubscriptionInfo?,
    val freeAccessState: FreeAccessState,
    val isAllowed: Boolean,
    val dbStatus: DbConnectionStatus,
    val errorMessage: String?,
    val isConnectionError: Boolean
)

data class LocalAccessDecision(
    val activeInfo: ActiveSubscriptionInfo?,
    val freeAccessState: FreeAccessState,
    val isAllowed: Boolean,
    val errorMessage: String?
)

sealed class CodeBindingDecision {
    data class Allowed(val ipMismatchWarning: String? = null) : CodeBindingDecision()
    data class Rejected(val reason: String, val auditStatus: String) : CodeBindingDecision()
}

enum class StorageCheckState {
    VERIFIED,
    WARNING,
    FAILED,
    UNAVAILABLE
}

data class StorageIntegrityItem(
    val id: String,
    val title: String,
    val localSummary: String,
    val remoteSummary: String,
    val state: StorageCheckState
)

data class StorageIntegrityReport(
    val checkedAtMillis: Long,
    val localDbHealthy: Boolean,
    val localDbIntegrityMessage: String,
    val remoteConfigured: Boolean,
    val remoteReachable: Boolean,
    val overallHealthy: Boolean,
    val items: List<StorageIntegrityItem>,
    val serverDiagnosticSummary: String? = null
)

class SubscriptionRepository(
    private val db: AppDatabase,
    private val apiServiceOverride: SubscriptionApiService? = null,
    private val timeProvider: TimeProvider = SystemTimeProvider
) {

    companion object {
        private const val KEY_ACTIVE_CODE = "active_subscription_code"
        private const val AUTO_FULL_SYNC_MIN_INTERVAL_MS = 15L * 60_000L
        @Volatile
        private var lastAutoFullSyncAtMillis: Long = 0L
        private const val KEY_LOCK_REASON = "subscription_lock_reason"
        private const val KEY_SUBSCRIPTION_LOCKED = "subscription_explicitly_locked"
        private const val KEY_FREE_USED = "free_contacts_used"
        private const val KEY_FREE_LIMIT = "free_contacts_limit"
        private const val KEY_FREE_DELETED = "free_contacts_deleted"
        private const val KEY_SUB_DELETED = "sub_contacts_deleted"
        private const val KEY_TOTAL_DELETED = "total_contacts_deleted"
        private const val KEY_FREE_EXHAUSTED = "free_tier_exhausted"
        private const val KEY_FREE_WARNING_TIER = "free_tier_warning_milestone"
        private const val KEY_PENDING_DELETED_CLIENTS = "pending_deleted_clients_json"
        private const val KEY_PENDING_TELEMETRY_SYNC = "pending_telemetry_sync"

        const val FREE_CONTACTS_LIMIT = 100
        const val ADMIN_PHONE_DISPLAY = SubscriptionConstants.SUPPORT_WHATSAPP_DISPLAY
        const val ADMIN_PHONE_DIGITS = SubscriptionConstants.SUPPORT_WHATSAPP_PHONE

        const val AUDIT_STATUS_REJECTED_BOUND_OTHER_USER = "REJECTED_BOUND_OTHER_USER"
        const val AUDIT_STATUS_REJECTED_DUPLICATE_DEVICE = "REJECTED_DUPLICATE_DEVICE"
        const val AUDIT_STATUS_IP_CHANGE_WARNING = "IP_CHANGE_WARNING"

        const val MSG_CONTACT_OWNER_OFFLINE =
            "يرجى التواصل مع الإدارة لمراجعة الأمر والتحقق من الاتصال على الرقم $ADMIN_PHONE_DISPLAY"
        const val MSG_FREE_LIMIT_REACHED =
            "لقد وصلت إلى الحد المجاني المسموح ($FREE_CONTACTS_LIMIT جهة اتصال). يرجى إدخال كود اشتراك صحيح للمتابعة أو التواصل مع الإدارة على الرقم $ADMIN_PHONE_DISPLAY"
        const val MSG_DB_NOT_CONFIGURED =
            "يرجى التواصل مع الإدارة لمراجعة الأمر وتفعيل الاشتراك على الرقم $ADMIN_PHONE_DISPLAY"
        const val MSG_CODE_BOUND_OTHER_DEVICE =
            "هذا الكود مستخدم مسبقاً على جهاز آخر ولا يمكن استخدامه على هذا الجهاز."
        const val MSG_ACCOUNT_SUSPENDED =
            "حسابك موقوف مؤقتاً بانتظار تأكيد الاستعادة من الإدارة عبر واتساب على الرقم $ADMIN_PHONE_DISPLAY"
        const val MSG_CLOCK_TAMPERED =
            "تم رصد تعديل غير طبيعي في ساعة الجهاز. يرجى ضبط التاريخ والوقت تلقائياً للمتابعة."
        const val MSG_ACCOUNT_NOT_IN_DATABASE =
            "رقم الجوال المدخل غير موجود في قاعدة البيانات."
        const val MSG_ACCOUNT_MISMATCH_DATABASE =
            "رقم الجوال المدخل غير مطابق للمسجل في قاعدة البيانات."
        const val MSG_ACCOUNT_ALREADY_EXISTS =
            "رقم الجوال هذا مستخدم مسبقاً لحساب آخر في قاعدة البيانات. أدخل الرمز السري (رمز الاستعادة) لاستعادة حسابك."
        const val MSG_REQUIRE_ONLINE_TO_VERIFY_ACCOUNT =
            "يتعذر التحقق من رقم الجوال حالياً. يرجى الاتصال بالإنترنت والمحاولة مجدداً للتأكد من عدم ارتباطه بحساب آخر."
        const val MSG_OFFLINE_DEFERRED_ENTRY =
            "لا يوجد اتصال بالإنترنت حالياً. تم السماح بالدخول إلى التطبيق، ولن يُحفظ رقم الجوال محلياً حتى يتم التحقق والمزامنة عند توفر الإنترنت."
    }

    private data class SubscriptionTimingTelemetry(
        val startedAt: Long? = null,
        val expiresAt: Long? = null,
        val elapsedMinutes: Long? = null,
        val elapsedSeconds: Long? = null,
        val remainingMinutes: Long? = null,
        val remainingSeconds: Long? = null
    )

    private data class AccountRequestFields(
        val accountId: String? = null,
        val accountType: String? = null,
        val email: String? = null,
        val phone: String? = null,
        val recoverySecretHash: String? = null,
        val accountStatus: String? = null,
        val restoreCount: Int? = null
    )

    private val codeDao = db.subscriptionCodeDao()
    private val auditLogDao = db.subscriptionAuditLogDao()
    private val settingDao = db.settingDao()
    private val contactDao = db.contactDao()
    private val profileDao = db.userDeviceProfileDao()
    private val recordManager = SubscriptionRecordManager(db, timeProvider)
    private val clockGuard = ClockTamperingGuard(timeProvider)

    fun isDatabaseConfigured(): Boolean = resolveApiService() != null

    private fun resolveApiService(): SubscriptionApiService? {
        return apiServiceOverride ?: SubscriptionApiService.create(BuildConfig.DATABASE_URL)
    }

    private fun resolveAuthHeaders(): Pair<String?, String?> {
        val key = SubscriptionApiService.extractApiKey(BuildConfig.DATABASE_URL) ?: return null to null
        return "Bearer $key" to key
    }

    private suspend fun computeSubscriptionTimingTelemetry(
        userId: String,
        activeCode: String?,
        nowMillis: Long = timeProvider.wallClock(),
        cachedCodeOverride: SubscriptionCodeEntity? = null,
        fallbackStartedAt: Long? = null,
        fallbackExpiresAt: Long? = null,
        defaultZeroElapsedOnInit: Boolean = false
    ): SubscriptionTimingTelemetry {
        val cleanCode = activeCode?.trim()?.uppercase()?.takeIf { it.isNotBlank() }
            ?: return SubscriptionTimingTelemetry()
        val profile = profileDao.findByCurrentOrOriginalUserId(userId)
        val codeEntity = cachedCodeOverride ?: codeDao.getCode(cleanCode)
        val profileMatchesCode = profile?.activeCode.equals(cleanCode, ignoreCase = true)
        val expiresAt = normalizeEpochMillis(
            (if (profileMatchesCode) profile?.subscriptionExpiresAt else null)
                ?: codeEntity?.expiresAt
                ?: fallbackExpiresAt
        )
        val rawStartedAt = normalizeEpochMillis(
            (if (profileMatchesCode) profile?.subscriptionStartedAt else null)
                ?: codeEntity?.activatedAt
                ?: fallbackStartedAt
        )
        val startedAt = rawStartedAt ?: if (expiresAt != null && (codeEntity?.durationMinutes ?: 0L) > 0L) {
            (expiresAt - codeEntity!!.durationMinutes * 60_000L).takeIf { it > 0L }
        } else {
            null
        }
        val elapsedMillis = startedAt?.let { start ->
            val effectiveNow = if (expiresAt != null && nowMillis > expiresAt) expiresAt else nowMillis
            (effectiveNow - start).coerceAtLeast(0L)
        } ?: if (defaultZeroElapsedOnInit) 0L else null
        val remainingMillis = expiresAt?.let { exp -> (exp - nowMillis).coerceAtLeast(0L) }
        return SubscriptionTimingTelemetry(
            startedAt = startedAt ?: if (defaultZeroElapsedOnInit) nowMillis else null,
            expiresAt = expiresAt,
            elapsedMinutes = elapsedMillis?.let { it / 60_000L },
            elapsedSeconds = elapsedMillis?.let { it / 1_000L },
            remainingMinutes = remainingMillis?.let { it / 60_000L },
            remainingSeconds = remainingMillis?.let { it / 1_000L }
        )
    }

    suspend fun hasPendingTelemetrySync(): Boolean =
        settingDao.getSetting(KEY_PENDING_TELEMETRY_SYNC)?.value == "1"

    private fun isResponseConfirmingUpdate(resp: retrofit2.Response<SubscriptionApiResponse>): Boolean {
        if (!resp.isSuccessful) return false
        val body = resp.body()?.unwrapped()
        return body?.success != false && body?.ok != false && body?.error.isNullOrBlank()
    }

    private suspend fun confirmDatabaseUpdateWithTiming(
        context: Context,
        api: SubscriptionApiService,
        snapshot: UserNetworkSnapshot,
        activeInfo: ActiveSubscriptionInfo,
        totalContacts: Int
    ): Boolean {
        val now = timeProvider.wallClock()
        val subDeleted = settingDao.getSetting(KEY_SUB_DELETED)?.value?.toIntOrNull() ?: 0
        val (authHeader, apiKeyHeader) = resolveAuthHeaders()
        val freshTiming = computeSubscriptionTimingTelemetry(
            userId = snapshot.userId,
            activeCode = activeInfo.code,
            nowMillis = now,
            fallbackStartedAt = activeInfo.activatedAt,
            fallbackExpiresAt = activeInfo.expiresAt,
            defaultZeroElapsedOnInit = true
        )
        val acctFields = resolveBoundAccountRequestFields(snapshot.userId, context = context)
        return try {
            val resp = api.reportUsage(
                authorization = authHeader,
                apiKey = apiKeyHeader,
                request = SubscriptionUsageRequest(
                    code = activeInfo.code,
                    userId = snapshot.userId,
                    deviceId = UserIdentityManager.getImmutableDeviceId(snapshot),
                    publicIp = snapshot.publicIp,
                    usedContacts = activeInfo.usedContacts,
                    totalContacts = totalContacts,
                    deletedContactsCount = subDeleted,
                    planType = "SUBSCRIBED",
                    elapsedMinutes = freshTiming.elapsedMinutes,
                    elapsedSeconds = freshTiming.elapsedSeconds,
                    remainingMinutes = freshTiming.remainingMinutes,
                    remainingSeconds = freshTiming.remainingSeconds,
                    subscriptionStartedAt = freshTiming.startedAt,
                    subscriptionExpiresAt = freshTiming.expiresAt,
                    accountId = acctFields.accountId ?: activeInfo.accountId,
                    accountType = acctFields.accountType ?: activeInfo.accountType,
                    email = acctFields.email,
                    phone = acctFields.phone,
                    recoverySecretHash = acctFields.recoverySecretHash
                )
            )
            val confirmed = isResponseConfirmingUpdate(resp)
            if (confirmed) {
                applyAuthoritativeServerDatesIfPresent(
                    userId = snapshot.userId,
                    activeCode = activeInfo.code,
                    body = resp.body()?.unwrapped(),
                    nowMillis = now
                )
            }
            confirmed
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            false
        }
    }

    private fun deriveServerStartedAt(
        body: SubscriptionApiResponse,
        serverExpiresAt: Long?,
        nowMillis: Long
    ): Long? {
        normalizeEpochMillis(body.resolvedActivatedAt())?.let { return it }
        body.resolvedElapsedMillis()?.takeIf { it >= 0L }?.let { elapsed ->
            val candidate = nowMillis - elapsed
            if (candidate > 0L) return candidate
        }
        if (serverExpiresAt != null && serverExpiresAt > 0L) {
            val mins = body.resolvedDurationMinutes()
            val days = body.resolvedDurationDays()
            val months = extractMonthsFromBody(body)
            val derived = when {
                mins > 0L -> serverExpiresAt - mins * 60_000L
                days > 0 -> serverExpiresAt - days * 86_400_000L
                months > 0 -> subtractCalendarMonths(serverExpiresAt, months)
                else -> null
            }
            if (derived != null && derived > 0L && derived <= serverExpiresAt) {
                return derived
            }
        }
        return null
    }

    private suspend fun applyAuthoritativeServerDatesIfPresent(
        userId: String,
        activeCode: String,
        body: SubscriptionApiResponse?,
        nowMillis: Long
    ): Pair<Long?, Long?> {
        if (body == null) return null to null
        val cleanCode = activeCode.trim().uppercase()
        if (cleanCode.isBlank()) return null to null
        val respCode = body.resolvedCode().trim().uppercase()
        if (respCode.isNotBlank() && respCode != cleanCode) return null to null

        val explicitServerStart = normalizeEpochMillis(body.resolvedActivatedAt())
        val explicitServerExp = normalizeEpochMillis(body.resolvedExpiresAt())
        if (explicitServerStart == null && explicitServerExp == null) return null to null

        val codeEntity = codeDao.getCode(cleanCode)
        val lockToMonthly = codeEntity?.isLockedOneMonthBaseline() == true &&
            !body.isUnambiguousPlanChangeFromOneMonth(nowMillis)
        if (lockToMonthly && explicitServerExp != null) {
            val baseStart = explicitServerStart ?: codeEntity?.activatedAt ?: nowMillis
            if ((explicitServerExp - baseStart) > 45L * 86_400_000L ||
                (explicitServerExp - nowMillis) > 45L * 86_400_000L
            ) {
                return null to null
            }
        }

        val effectiveStart = explicitServerStart
            ?: codeEntity?.activatedAt
            ?: deriveServerStartedAt(body, explicitServerExp, nowMillis)
        val effectiveExp = explicitServerExp ?: codeEntity?.expiresAt
        if (effectiveStart != null && effectiveExp != null && effectiveExp <= effectiveStart) {
            return null to null
        }

        if (codeEntity != null &&
            ((effectiveStart != null && effectiveStart != codeEntity.activatedAt) ||
                (effectiveExp != null && effectiveExp != codeEntity.expiresAt))
        ) {
            codeDao.upsertCode(
                codeEntity.copy(
                    activatedAt = effectiveStart ?: codeEntity.activatedAt,
                    expiresAt = effectiveExp ?: codeEntity.expiresAt
                )
            )
        }

        val profile = profileDao.findByCurrentOrOriginalUserId(userId)
        if (profile != null &&
            (profile.activeCode.isNullOrBlank() || profile.activeCode.equals(cleanCode, ignoreCase = true)) &&
            ((effectiveStart != null && effectiveStart != profile.subscriptionStartedAt) ||
                (effectiveExp != null && effectiveExp != profile.subscriptionExpiresAt))
        ) {
            val finalExp = effectiveExp ?: profile.subscriptionExpiresAt
            val remMins = finalExp?.let { ((it - nowMillis) / 60_000L).coerceAtLeast(0L) } ?: profile.remainingMinutes
            profileDao.updateAfterEvent(
                userId = profile.userId,
                accountStatus = profile.accountStatus,
                currentUserId = profile.currentUserId.ifBlank { profile.userId },
                activeCode = profile.activeCode ?: cleanCode,
                subscriptionStartedAt = effectiveStart ?: profile.subscriptionStartedAt,
                subscriptionExpiresAt = finalExp,
                remainingMinutes = remMins,
                restoreCount = profile.restoreCount,
                lastRestoredAt = profile.lastRestoredAt,
                suspendedAt = profile.suspendedAt,
                restoreRequestedAt = profile.restoreRequestedAt,
                lastSeenAt = maxOf(profile.lastSeenAt, nowMillis)
            )
        }

        return effectiveStart to effectiveExp
    }

    private fun extractAccountRequestFields(
        rawAccountId: String?,
        rawAccountType: String?,
        recoverySecretHash: String? = null,
        accountStatus: String? = null,
        restoreCount: Int? = null
    ): AccountRequestFields {
        val cleanId = rawAccountId?.trim()?.takeIf {
            it.isNotBlank() &&
                !it.equals(SubscriptionConstants.ACCOUNT_TYPE_PENDING, ignoreCase = true) &&
                !it.startsWith("USR-", ignoreCase = true)
        } ?: return AccountRequestFields(
            recoverySecretHash = recoverySecretHash?.takeIf { it.isNotBlank() },
            accountStatus = accountStatus?.takeIf { it.isNotBlank() },
            restoreCount = restoreCount
        )
        val cleanType = rawAccountType?.trim()?.takeIf {
            it.isNotBlank() && !it.equals(SubscriptionConstants.ACCOUNT_TYPE_PENDING, ignoreCase = true)
        } ?: SubscriptionConstants.parseAndNormalizeAccount(cleanId)?.accountType
        val parts = cleanId.split('|', ',').map { it.trim() }.filter { it.isNotBlank() }
        val email = parts.firstOrNull { it.contains('@') }?.lowercase()
        val phone = parts.firstOrNull { !it.contains('@') && it.count(Char::isDigit) >= 7 }
        return AccountRequestFields(
            accountId = cleanId,
            accountType = cleanType,
            email = email,
            phone = phone,
            recoverySecretHash = SubscriptionConstants.sanitizeRecoverySecretHash(recoverySecretHash),
            accountStatus = accountStatus?.takeIf { it.isNotBlank() },
            restoreCount = restoreCount
        )
    }

    private fun mergeRecoverySecretHash(
        localHash: String?,
        remoteHash: String?
    ): String? {
        val safeLocal = SubscriptionConstants.sanitizeRecoverySecretHash(localHash)
        val safeRemote = SubscriptionConstants.sanitizeRecoverySecretHash(remoteHash)
        if (safeRemote == null) return safeLocal
        if (safeLocal == null) return safeRemote
        if (SubscriptionConstants.isSha256HexHash(safeLocal) && !SubscriptionConstants.isSha256HexHash(safeRemote)) {
            return safeLocal
        }
        return safeRemote
    }

    private suspend fun resolveEffectiveRecoveryHash(
        context: Context?,
        userId: String,
        profile: UserDeviceProfileEntity? = null,
        codeEntity: SubscriptionCodeEntity? = null
    ): String? {
        val prof = profile ?: profileDao.findByCurrentOrOriginalUserId(userId)
        val activeCodeKey = prof?.activeCode?.takeIf { it.isNotBlank() }
            ?: settingDao.getSetting(KEY_ACTIVE_CODE)?.value?.trim()?.uppercase()
        val codeEnt = codeEntity ?: activeCodeKey?.takeIf { it.isNotBlank() }?.let { codeDao.getCode(it) }
        val accountId = prof?.accountId ?: codeEnt?.boundAccountId

        val rawRoomHash = prof?.recoverySecretHash?.takeIf { it.isNotBlank() }
            ?: codeEnt?.recoverySecretHash?.takeIf { it.isNotBlank() }
        val sanitizedRoomHash = SubscriptionConstants.sanitizeRecoverySecretHash(rawRoomHash)
        val vaultHash = context?.let { SecureRecoveryStore.loadRecoveryHash(it, userId, accountId) }
        val finalHash = sanitizedRoomHash ?: vaultHash ?: return null

        if (context != null && !SecureRecoveryStore.hasEncryptedVaultEntry(context, userId, accountId)) {
            SecureRecoveryStore.saveRecoveryHash(context, userId, accountId, finalHash)
        }
        if (prof != null && prof.recoverySecretHash != finalHash) {
            profileDao.updateAccountIdentity(
                userId = prof.userId,
                accountId = prof.accountId ?: prof.userId,
                accountType = prof.accountType,
                recoverySecretHash = finalHash,
                updatedAt = maxOf(prof.lastSeenAt, timeProvider.wallClock())
            )
        }
        if (codeEnt != null && codeEnt.recoverySecretHash != finalHash) {
            codeDao.upsertCode(codeEnt.copy(recoverySecretHash = finalHash))
        }
        return finalHash
    }

    private suspend fun resolveBoundAccountRequestFields(
        userId: String,
        context: Context? = null
    ): AccountRequestFields {
        val prof = profileDao.findByCurrentOrOriginalUserId(userId)
        val localPrefContact = context?.let { AppPreferences.getBoundRecoveryContact(it) }
        val localPrefType = context?.let { AppPreferences.getBoundRecoveryContactType(it) }
        if (prof == null) {
            val vaultHash = context?.let { SecureRecoveryStore.loadRecoveryHash(it, userId, localPrefContact) }
            return if (localPrefContact != null) {
                extractAccountRequestFields(
                    rawAccountId = localPrefContact,
                    rawAccountType = localPrefType,
                    recoverySecretHash = vaultHash
                )
            } else {
                AccountRequestFields(recoverySecretHash = vaultHash)
            }
        }
        val safeHash = resolveEffectiveRecoveryHash(context, userId, profile = prof)
        if (prof.accountType == SubscriptionConstants.ACCOUNT_TYPE_PENDING) {
            if (localPrefContact != null) {
                return extractAccountRequestFields(
                    rawAccountId = localPrefContact,
                    rawAccountType = localPrefType,
                    recoverySecretHash = safeHash,
                    accountStatus = prof.accountStatus.takeIf { it.isNotBlank() },
                    restoreCount = prof.restoreCount
                )
            }
            return AccountRequestFields(
                recoverySecretHash = safeHash,
                accountStatus = prof.accountStatus.takeIf { it.isNotBlank() },
                restoreCount = prof.restoreCount
            )
        }
        return extractAccountRequestFields(
            rawAccountId = prof.accountId,
            rawAccountType = prof.accountType,
            recoverySecretHash = safeHash,
            accountStatus = prof.accountStatus,
            restoreCount = prof.restoreCount
        )
    }

    private fun validateServerAccountPresence(
        body: SubscriptionApiResponse?,
        rawErrorBody: String?,
        httpCode: Int?,
        enteredAccount: gamalprojects.autosavecontactscrm.akramalahmadi.managers.NormalizedAccountIdentity?
    ): String? {
        val parsedError = SubscriptionApiResponse.parseErrorPayload(rawErrorBody)
        val combinedBody = body ?: parsedError

        if (combinedBody?.isAccountExplicitlyMissingInDb() == true) {
            return combinedBody.resolvedErrorMessage().ifBlank { MSG_ACCOUNT_NOT_IN_DATABASE }
        }

        if (enteredAccount != null) {
            if (httpCode == 404) {
                return extractErrorMessage(rawErrorBody) ?: MSG_ACCOUNT_NOT_IN_DATABASE
            }
            if (combinedBody?.doesEnteredAccountMismatchServer(enteredAccount.accountId, enteredAccount.accountType) == true) {
                return combinedBody.resolvedErrorMessage().ifBlank { MSG_ACCOUNT_MISMATCH_DATABASE }
            }
        }
        return null
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    fun observeActiveSubscription(): Flow<ActiveSubscriptionInfo?> {
        return settingDao.getSettingFlow(KEY_ACTIVE_CODE).flatMapLatest { setting ->
            val activeCode = setting?.value?.trim()?.uppercase().orEmpty()
            if (activeCode.isBlank()) {
                flowOf(null)
            } else {
                combine(
                    codeDao.observeCode(activeCode),
                    contactDao.getContactsCount(),
                    settingDao.getSettingFlow(KEY_SUB_DELETED),
                    profileDao.getAllProfiles()
                ) { entity, dbCount, subDeletedSetting, profiles ->
                    val now = timeProvider.wallClock()
                    val matchedProfile = entity?.boundAccountId?.let { acct ->
                        profiles.firstOrNull { it.accountId == acct }
                    } ?: entity?.boundUserId?.let { uid ->
                        profiles.firstOrNull { it.currentUserId == uid || it.userId == uid }
                    }
                    val isSuspended = matchedProfile?.accountStatus == SubscriptionConstants.ACCOUNT_STATUS_SUSPENDED
                    val isExpiredStatus = matchedProfile?.accountStatus == SubscriptionConstants.ACCOUNT_STATUS_EXPIRED
                    val isClockTampered = matchedProfile != null &&
                        now < (matchedProfile.lastSeenAt - SubscriptionConstants.CLOCK_TAMPER_TOLERANCE_MS)
                    val transferredAway = entity?.boundUserId != null &&
                        matchedProfile != null &&
                        matchedProfile.currentUserId.isNotBlank() &&
                        matchedProfile.currentUserId != entity.boundUserId
                    val effectiveExpiresAt = matchedProfile?.subscriptionExpiresAt ?: entity?.expiresAt

                    if (entity == null || !entity.isSubscribed || !entity.isActive || isSuspended || isExpiredStatus || isClockTampered || transferredAway) {
                        null
                    } else if (!entity.isLifetime && (effectiveExpiresAt == null || now >= effectiveExpiresAt)) {
                        null
                    } else if (entity.maxContacts != null && entity.maxContacts > 0 && entity.usedContacts >= entity.maxContacts) {
                        null
                    } else {
                        val storedSubDeleted = subDeletedSetting?.value?.toIntOrNull() ?: 0
                        entity.toActiveInfo(
                            currentlySaved = dbCount,
                            storedSubDeleted = storedSubDeleted,
                            profile = matchedProfile
                        )
                    }
                }
            }
        }
    }

    fun observeFreeAccessState(): Flow<FreeAccessState> {
        return combine(
            settingDao.getSettingFlow(KEY_FREE_USED),
            settingDao.getSettingFlow(KEY_FREE_EXHAUSTED),
            settingDao.getSettingFlow(KEY_FREE_DELETED),
            settingDao.getSettingFlow(KEY_FREE_LIMIT),
            contactDao.getContactsCount()
        ) { usedSetting, exhaustedSetting, deletedSetting, limitSetting, dbCount ->
            val effectiveLimit = limitSetting?.value?.toIntOrNull()?.takeIf { it > 0 } ?: FREE_CONTACTS_LIMIT
            val storedUsed = usedSetting?.value?.toIntOrNull() ?: 0
            val storedDeleted = deletedSetting?.value?.toIntOrNull() ?: 0
            val effectiveUsed = maxOf(storedUsed, dbCount + storedDeleted)
            val effectiveDeleted = maxOf(storedDeleted, (effectiveUsed - dbCount).coerceAtLeast(0))
            val exhausted = (exhaustedSetting?.value == "1") || (effectiveUsed >= effectiveLimit)
            FreeAccessState(
                usedContacts = effectiveUsed,
                currentlySavedContacts = dbCount,
                deletedContacts = effectiveDeleted,
                limit = effectiveLimit,
                isExhausted = exhausted
            )
        }
    }

    fun observeSubscriptionLockedFlag(): Flow<Boolean> {
        return settingDao.getSettingFlow(KEY_SUBSCRIPTION_LOCKED).map { it?.value == "1" }
    }

    private suspend fun getEffectiveFreeLimitSync(): Int {
        return settingDao.getSetting(KEY_FREE_LIMIT)?.value?.toIntOrNull()?.takeIf { it > 0 }
            ?: FREE_CONTACTS_LIMIT
    }

    suspend fun getFreeAccessStateSync(): FreeAccessState = withContext(Dispatchers.IO) {
        val effectiveLimit = getEffectiveFreeLimitSync()
        val activeCode = settingDao.getSetting(KEY_ACTIVE_CODE)?.value?.trim().orEmpty()
        val storedUsed = settingDao.getSetting(KEY_FREE_USED)?.value?.toIntOrNull() ?: 0
        val storedDeleted = settingDao.getSetting(KEY_FREE_DELETED)?.value?.toIntOrNull() ?: 0
        val dbCount = contactDao.getContactsCountSync()
        val effectiveUsed = if (activeCode.isBlank()) {
            maxOf(storedUsed, dbCount + storedDeleted)
        } else {
            storedUsed
        }
        val effectiveDeleted = if (activeCode.isBlank()) {
            maxOf(storedDeleted, (effectiveUsed - dbCount).coerceAtLeast(0))
        } else {
            storedDeleted
        }
        val exhaustedFlag = settingDao.getSetting(KEY_FREE_EXHAUSTED)?.value == "1"
        val exhausted = exhaustedFlag || effectiveUsed >= effectiveLimit
        if (activeCode.isBlank() && effectiveUsed > storedUsed) {
            settingDao.insertSetting(SettingEntity(KEY_FREE_USED, effectiveUsed.toString()))
        }
        if (exhausted && !exhaustedFlag) {
            settingDao.insertSetting(SettingEntity(KEY_FREE_EXHAUSTED, "1"))
        }
        FreeAccessState(
            usedContacts = effectiveUsed,
            currentlySavedContacts = dbCount,
            deletedContacts = effectiveDeleted,
            limit = effectiveLimit,
            isExhausted = exhausted
        )
    }

    fun observeLockReason(): Flow<String?> {
        return combine(
            settingDao.getSettingFlow(KEY_LOCK_REASON),
            observeFreeAccessState(),
            observeActiveSubscription()
        ) { setting, freeState, activeSub ->
            if (activeSub != null || !freeState.isExhausted) {
                null
            } else {
                setting?.value?.takeIf { it.isNotBlank() }
            }
        }
    }

    suspend fun clearLockReason() = withContext(Dispatchers.IO) {
        settingDao.insertSetting(SettingEntity(KEY_LOCK_REASON, ""))
    }

    /**
     * Evaluates device binding and IP lock audit rules for a cached subscription code:
     * - NEVER checks or rejects based on `boundIpAddress == currentIp`.
     * - Rejects code reuse strictly when `boundUserId != currentUserId` or when
     *   `preventDuplicatePerDevice` detects a different immutable `androidId`.
     * - When `enforceIpLock == true` and current IP differs from recorded `boundIpAddress`,
     *   logs a warning entry to `subscription_audit_logs_table` and STILL ACCEPTS.
     */
    suspend fun evaluateCodeBinding(
        codeEntity: SubscriptionCodeEntity,
        snapshot: UserNetworkSnapshot,
        recordAuditLog: Boolean = true,
        deduplicateRepeatedWarning: Boolean = false
    ): CodeBindingDecision = withContext(Dispatchers.IO) {
        val boundUid = codeEntity.boundUserId?.trim()?.takeIf { it.isNotBlank() }
        if (boundUid != null && boundUid != snapshot.userId) {
            if (recordAuditLog) {
                auditLogDao.insertLog(
                    SubscriptionAuditLogEntity(
                        codeEntered = codeEntity.code,
                        userId = snapshot.userId,
                        ipAddress = snapshot.publicIp,
                        deviceModel = snapshot.deviceModel,
                        status = AUDIT_STATUS_REJECTED_BOUND_OTHER_USER,
                        message = "رفض استخدام الكود لأنه مرتبط بحساب آخر"
                    )
                )
            }
            return@withContext CodeBindingDecision.Rejected(
                reason = MSG_CODE_BOUND_OTHER_DEVICE,
                auditStatus = AUDIT_STATUS_REJECTED_BOUND_OTHER_USER
            )
        }

        if (codeEntity.preventDuplicatePerDevice) {
            val boundAid = codeEntity.boundAndroidId?.trim()
            if (UserIdentityManager.hasImmutableAndroidId(boundAid) &&
                UserIdentityManager.hasImmutableAndroidId(snapshot.androidId) &&
                boundAid != snapshot.androidId
            ) {
                if (recordAuditLog) {
                    auditLogDao.insertLog(
                        SubscriptionAuditLogEntity(
                            codeEntered = codeEntity.code,
                            userId = snapshot.userId,
                            ipAddress = snapshot.publicIp,
                            deviceModel = snapshot.deviceModel,
                            status = AUDIT_STATUS_REJECTED_DUPLICATE_DEVICE,
                            message = "رفض استخدام الكود لعدم تطابق ملكية الاشتراك مع تفعيل منع التكرار"
                        )
                    )
                }
                return@withContext CodeBindingDecision.Rejected(
                    reason = MSG_CODE_BOUND_OTHER_DEVICE,
                    auditStatus = AUDIT_STATUS_REJECTED_DUPLICATE_DEVICE
                )
            }
        }

        var warningMessage: String? = null
        if (codeEntity.enforceIpLock) {
            val metadataIp = codeEntity.boundIpAddress?.trim()?.takeIf { it.isNotBlank() }
            if (metadataIp != null && snapshot.publicIp.isNotBlank() && metadataIp != snapshot.publicIp) {
                warningMessage =
                    "تحذير تغيّر IP مع enforceIpLock=true (المسجل للتدقيق: $metadataIp، الحالي: ${snapshot.publicIp})؛ تم قبول التفعيل بالاعتماد على معرف الجهاز فقط."
                if (recordAuditLog) {
                    val latestWarning = if (deduplicateRepeatedWarning) {
                        auditLogDao.getRecentLogsSync().firstOrNull {
                            it.codeEntered == codeEntity.code &&
                                it.userId == snapshot.userId &&
                                it.status == AUDIT_STATUS_IP_CHANGE_WARNING
                        }
                    } else null
                    if (latestWarning == null || latestWarning.ipAddress != snapshot.publicIp) {
                        auditLogDao.insertLog(
                            SubscriptionAuditLogEntity(
                                codeEntered = codeEntity.code,
                                userId = snapshot.userId,
                                ipAddress = snapshot.publicIp,
                                deviceModel = snapshot.deviceModel,
                                status = AUDIT_STATUS_IP_CHANGE_WARNING,
                                message = warningMessage
                            )
                        )
                    }
                }
            }
        }

        CodeBindingDecision.Allowed(ipMismatchWarning = warningMessage)
    }

    suspend fun captureIdentity(context: Context): UserNetworkSnapshot = withContext(Dispatchers.IO) {
        UserIdentityManager.fetchPublicNetworkInfo(context, db, nowMillis = timeProvider.wallClock())
    }

    /**
     * Unified single source of truth for subscription entitlement:
     * `accountStatus == "active" && subscriptionExpiresAt > now` (with clock-tampering,
     * device ownership transfer, and code validity checks).
     * Automatically logs `SUBSCRIPTION_EXPIRED` once upon expiration and updates `accountStatus = "expired"`.
     */
    suspend fun isSubscriptionActive(
        currentUserId: String,
        context: Context? = null,
        nowMillis: Long = timeProvider.wallClock()
    ): Boolean = withContext(Dispatchers.IO) {
        val ownedProfile = profileDao.findByCurrentUserId(currentUserId)
        val legacyProfile = profileDao.getProfile(currentUserId)

        // If this original userId's account was restored/transferred to a different currentUserId, deny access
        if (ownedProfile == null && legacyProfile != null &&
            legacyProfile.currentUserId.isNotBlank() &&
            legacyProfile.currentUserId != currentUserId
        ) {
            return@withContext false
        }

        val profile = ownedProfile ?: legacyProfile
        val eval = context?.let { clockGuard.evaluate(it, profile?.lastSeenAt) }
        val backwardJump = profile != null &&
            nowMillis < (profile.lastSeenAt - SubscriptionConstants.CLOCK_TAMPER_TOLERANCE_MS)
        if ((eval?.isClockTampered == true) || backwardJump) {
            recordManager.recordClockTamperingIfNeeded(
                accountId = profile?.accountId ?: currentUserId,
                userId = currentUserId,
                code = profile?.activeCode.orEmpty(),
                ipAddress = "",
                deviceModel = profile?.deviceModel.orEmpty(),
                expectedMinMillis = maxOf(eval?.expectedMinWallClockMillis ?: 0L, profile?.lastSeenAt ?: 0L),
                observedMillis = nowMillis
            )
            return@withContext false
        }

        val activeCodeKey = profile?.activeCode?.takeIf { it.isNotBlank() }
            ?: settingDao.getSetting(KEY_ACTIVE_CODE)?.value?.trim()?.uppercase()
        val cachedCode = activeCodeKey?.takeIf { it.isNotBlank() }?.let { codeDao.getCode(it) }

        if (profile != null) {
            if (profile.accountStatus == SubscriptionConstants.ACCOUNT_STATUS_SUSPENDED) {
                return@withContext false
            }
            if (profile.accountStatus == SubscriptionConstants.ACCOUNT_STATUS_EXPIRED) {
                return@withContext false
            }
            if (profile.accountStatus != SubscriptionConstants.ACCOUNT_STATUS_ACTIVE) {
                return@withContext false
            }
        }

        val effectiveExpiresAt = profile?.subscriptionExpiresAt ?: cachedCode?.expiresAt
        if (effectiveExpiresAt == null) {
            return@withContext false
        }
        if (nowMillis >= effectiveExpiresAt) {
            handleExpirationOnce(
                profile = profile,
                codeEntity = cachedCode,
                userId = currentUserId,
                ipAddress = "",
                deviceModel = profile?.deviceModel.orEmpty(),
                expiredAt = effectiveExpiresAt,
                nowMillis = nowMillis
            )
            return@withContext false
        }

        if (cachedCode != null) {
            if (!cachedCode.isSubscribed || !cachedCode.isActive) return@withContext false
            if (cachedCode.maxContacts != null && cachedCode.maxContacts > 0 && cachedCode.usedContacts >= cachedCode.maxContacts) {
                return@withContext false
            }
            val codeBoundUid = cachedCode.boundUserId?.trim()?.takeIf { it.isNotBlank() }
            if (codeBoundUid != null && codeBoundUid != currentUserId) {
                return@withContext false
            }
            syncProfileRemainingMinutes(profile, effectiveExpiresAt, nowMillis)
            return@withContext true
        }

        val profileActive = profile?.activeCode?.isNotBlank() == true &&
            profile.subscriptionExpiresAt != null &&
            nowMillis < profile.subscriptionExpiresAt
        if (profileActive) {
            syncProfileRemainingMinutes(profile, effectiveExpiresAt, nowMillis)
        }
        profileActive
    }

    private suspend fun syncProfileRemainingMinutes(
        profile: UserDeviceProfileEntity?,
        effectiveExpiresAt: Long?,
        nowMillis: Long
    ) {
        if (profile == null || effectiveExpiresAt == null) return
        val latestRemaining = ((effectiveExpiresAt - nowMillis) / 60_000L).coerceAtLeast(0L)
        if (profile.remainingMinutes != latestRemaining || profile.subscriptionExpiresAt != effectiveExpiresAt) {
            profileDao.updateAfterEvent(
                userId = profile.userId,
                accountStatus = profile.accountStatus,
                currentUserId = profile.currentUserId.ifBlank { profile.userId },
                activeCode = profile.activeCode,
                subscriptionStartedAt = profile.subscriptionStartedAt,
                subscriptionExpiresAt = effectiveExpiresAt,
                remainingMinutes = latestRemaining,
                restoreCount = profile.restoreCount,
                lastRestoredAt = profile.lastRestoredAt,
                suspendedAt = profile.suspendedAt,
                restoreRequestedAt = profile.restoreRequestedAt,
                lastSeenAt = maxOf(profile.lastSeenAt, nowMillis)
            )
        }
    }

    suspend fun refreshStoredRemainingMinutes(
        userId: String,
        nowMillis: Long = timeProvider.wallClock()
    ) = withContext(Dispatchers.IO) {
        val profile = profileDao.findByCurrentOrOriginalUserId(userId) ?: return@withContext
        if (profile.accountStatus != SubscriptionConstants.ACCOUNT_STATUS_ACTIVE) return@withContext
        val activeCodeKey = profile.activeCode?.takeIf { it.isNotBlank() }
            ?: settingDao.getSetting(KEY_ACTIVE_CODE)?.value?.trim()?.uppercase()
        val cachedCode = activeCodeKey?.takeIf { it.isNotBlank() }?.let { codeDao.getCode(it) }
        val effectiveExpires = profile.subscriptionExpiresAt ?: cachedCode?.expiresAt ?: return@withContext
        syncProfileRemainingMinutes(profile, effectiveExpires, nowMillis)
    }

    private suspend fun handleExpirationOnce(
        profile: UserDeviceProfileEntity?,
        codeEntity: SubscriptionCodeEntity?,
        userId: String,
        ipAddress: String,
        deviceModel: String,
        expiredAt: Long,
        nowMillis: Long
    ) {
        settingDao.insertSetting(SettingEntity(KEY_ACTIVE_CODE, ""))
        val resolvedAccountId = profile?.accountId ?: codeEntity?.boundAccountId ?: userId
        val resolvedCode = profile?.activeCode ?: codeEntity?.code.orEmpty()
        val alreadyExpiredStatus = profile?.accountStatus == SubscriptionConstants.ACCOUNT_STATUS_EXPIRED
        if (!alreadyExpiredStatus && (profile != null || codeEntity != null)) {
            val latestExpired = auditLogDao.getLatestByEventType(resolvedAccountId, SubscriptionEvent.SubscriptionExpired.TYPE)
            val latestActivation = auditLogDao.getLatestByEventType(resolvedAccountId, SubscriptionEvent.CodeActivated.TYPE)
            val shouldInsertEvent = latestExpired == null ||
                (latestActivation != null && latestActivation.timestamp > latestExpired.timestamp)
            if (shouldInsertEvent) {
                recordManager.recordEvent(
                    event = SubscriptionEvent.SubscriptionExpired(
                        accountId = resolvedAccountId,
                        userId = userId,
                        code = resolvedCode,
                        ipAddress = ipAddress,
                        deviceModel = deviceModel,
                        expiredAt = expiredAt
                    ),
                    nowMillis = nowMillis,
                    targetProfileUserId = profile?.userId
                ) { existing ->
                    existing.copy(
                        accountStatus = SubscriptionConstants.ACCOUNT_STATUS_EXPIRED,
                        activeCode = null,
                        remainingMinutes = 0L
                    )
                }
            } else if (profile != null) {
                profileDao.upsertProfile(
                    profile.copy(
                        accountStatus = SubscriptionConstants.ACCOUNT_STATUS_EXPIRED,
                        activeCode = null,
                        remainingMinutes = 0L
                    )
                )
            }
        }
    }

    private suspend fun checkHardBlockReason(
        context: Context?,
        snapshot: UserNetworkSnapshot,
        nowMillis: Long
    ): String? {
        val profile = profileDao.findByCurrentUserId(snapshot.userId)
            ?: profileDao.getProfile(snapshot.userId)?.takeIf {
                it.currentUserId.isBlank() || it.currentUserId == snapshot.userId
            }

        if (profile?.accountStatus == SubscriptionConstants.ACCOUNT_STATUS_SUSPENDED) {
            return MSG_ACCOUNT_SUSPENDED
        }

        val eval = context?.let { clockGuard.evaluate(it, profile?.lastSeenAt) }
        val backwardJump = profile != null &&
            nowMillis < (profile.lastSeenAt - SubscriptionConstants.CLOCK_TAMPER_TOLERANCE_MS)
        if ((eval?.isClockTampered == true) || backwardJump) {
            recordManager.recordClockTamperingIfNeeded(
                accountId = profile?.accountId ?: snapshot.userId,
                userId = snapshot.userId,
                code = profile?.activeCode.orEmpty(),
                ipAddress = snapshot.publicIp,
                deviceModel = snapshot.deviceModel,
                expectedMinMillis = maxOf(eval?.expectedMinWallClockMillis ?: 0L, profile?.lastSeenAt ?: 0L),
                observedMillis = nowMillis
            )
            return MSG_CLOCK_TAMPERED
        }
        return null
    }

    /**
     * Instant local Room check (< 10ms, zero network) used so the splash screen
     * never hangs when offline or when the remote server is waking up from cold start.
     */
    suspend fun checkLocalAccessQuick(context: Context): LocalAccessDecision = withContext(Dispatchers.IO) {
        val now = timeProvider.wallClock()
        val snapshot = UserIdentityManager.getCachedSnapshot(context, nowMillis = now)
        val freeState = getFreeAccessStateSync()

        val hardBlock = checkHardBlockReason(context, snapshot, now)
        if (hardBlock != null) {
            settingDao.insertSetting(SettingEntity(KEY_SUBSCRIPTION_LOCKED, "1"))
            settingDao.insertSetting(SettingEntity(KEY_LOCK_REASON, hardBlock))
            return@withContext LocalAccessDecision(null, freeState, isAllowed = false, errorMessage = hardBlock)
        }

        val profile = profileDao.findByCurrentOrOriginalUserId(snapshot.userId)
        val activeCodeKey = profile?.takeIf {
            it.currentUserId.isBlank() || it.currentUserId == snapshot.userId
        }?.activeCode?.takeIf { it.isNotBlank() }
            ?: settingDao.getSetting(KEY_ACTIVE_CODE)?.value?.trim()?.uppercase()

        val cached = activeCodeKey?.takeIf { it.isNotBlank() }?.let { codeDao.getCode(it) }
        if (cached != null) {
            val effectiveExpires = profile?.takeIf {
                it.currentUserId.isBlank() || it.currentUserId == snapshot.userId
            }?.subscriptionExpiresAt ?: cached.expiresAt

            if (effectiveExpires == null || now >= effectiveExpires) {
                handleExpirationOnce(
                    profile = profile?.takeIf { it.currentUserId.isBlank() || it.currentUserId == snapshot.userId },
                    codeEntity = cached,
                    userId = snapshot.userId,
                    ipAddress = snapshot.publicIp,
                    deviceModel = snapshot.deviceModel,
                    expiredAt = effectiveExpires ?: now,
                    nowMillis = now
                )
                if (!freeState.isExhausted) {
                    settingDao.insertSetting(SettingEntity(KEY_SUBSCRIPTION_LOCKED, "0"))
                    settingDao.insertSetting(SettingEntity(KEY_LOCK_REASON, ""))
                    return@withContext LocalAccessDecision(null, freeState, isAllowed = true, errorMessage = null)
                }
                val msg = "انتهت مدة كود الاشتراك الخاص بك. يرجى إدخال كود جديد أو التواصل مع الإدارة على الرقم $ADMIN_PHONE_DISPLAY"
                settingDao.insertSetting(SettingEntity(KEY_SUBSCRIPTION_LOCKED, "1"))
                settingDao.insertSetting(SettingEntity(KEY_LOCK_REASON, msg))
                return@withContext LocalAccessDecision(null, freeState, isAllowed = false, errorMessage = msg)
            }
            if (cached.maxContacts != null && cached.maxContacts > 0 && cached.usedContacts >= cached.maxContacts) {
                settingDao.insertSetting(SettingEntity(KEY_ACTIVE_CODE, ""))
                if (!freeState.isExhausted) {
                    settingDao.insertSetting(SettingEntity(KEY_SUBSCRIPTION_LOCKED, "0"))
                    settingDao.insertSetting(SettingEntity(KEY_LOCK_REASON, ""))
                    return@withContext LocalAccessDecision(null, freeState, isAllowed = true, errorMessage = null)
                }
                val msg = "تم استهلاك الحد الأقصى لجهات الاتصال (${cached.maxContacts} جهة اتصال). يرجى تجديد أو ترقية الاشتراك."
                settingDao.insertSetting(SettingEntity(KEY_SUBSCRIPTION_LOCKED, "1"))
                settingDao.insertSetting(SettingEntity(KEY_LOCK_REASON, msg))
                return@withContext LocalAccessDecision(null, freeState, isAllowed = false, errorMessage = msg)
            }
            if (cached.isActive && cached.isSubscribed) {
                when (val binding = evaluateCodeBinding(cached, snapshot, recordAuditLog = true, deduplicateRepeatedWarning = true)) {
                    is CodeBindingDecision.Allowed -> {
                        if (isSubscriptionActive(snapshot.userId, context, now)) {
                            val subDeleted = settingDao.getSetting(KEY_SUB_DELETED)?.value?.toIntOrNull() ?: 0
                            val dbCount = contactDao.getContactsCountSync()
                            val refreshedProfile = profileDao.findByCurrentOrOriginalUserId(snapshot.userId) ?: profile
                            return@withContext LocalAccessDecision(
                                activeInfo = cached.toActiveInfo(snapshot, currentlySaved = dbCount, storedSubDeleted = subDeleted, profile = refreshedProfile),
                                freeAccessState = freeState,
                                isAllowed = true,
                                errorMessage = null
                            )
                        }
                    }
                    is CodeBindingDecision.Rejected -> {
                        settingDao.insertSetting(SettingEntity(KEY_ACTIVE_CODE, ""))
                        upsertUserProfile(snapshot, activeCode = null, clearActiveCode = true)
                        if (freeState.isExhausted) {
                            settingDao.insertSetting(SettingEntity(KEY_SUBSCRIPTION_LOCKED, "1"))
                            settingDao.insertSetting(SettingEntity(KEY_LOCK_REASON, binding.reason))
                            return@withContext LocalAccessDecision(null, freeState, isAllowed = false, errorMessage = binding.reason)
                        }
                    }
                }
            }
        }

        // As long as Free Plan (< 100 contacts) is still active (and not suspended/tampered), never lock out
        if (!freeState.isExhausted) {
            if (settingDao.getSetting(KEY_SUBSCRIPTION_LOCKED)?.value == "1") {
                settingDao.insertSetting(SettingEntity(KEY_SUBSCRIPTION_LOCKED, "0"))
            }
            if (!settingDao.getSetting(KEY_LOCK_REASON)?.value.isNullOrBlank()) {
                settingDao.insertSetting(SettingEntity(KEY_LOCK_REASON, ""))
            }
            return@withContext LocalAccessDecision(
                activeInfo = null,
                freeAccessState = freeState,
                isAllowed = true,
                errorMessage = null
            )
        }

        val reason = settingDao.getSetting(KEY_LOCK_REASON)?.value?.takeIf { it.isNotBlank() }
            ?: MSG_FREE_LIMIT_REACHED
        LocalAccessDecision(
            activeInfo = null,
            freeAccessState = freeState,
            isAllowed = false,
            errorMessage = reason
        )
    }

    /**
     * Connects to the remote Server API (via DATABASE_URL) using the immutable device ID:
     * 1. Captures stable device identity & debounced network event.
     * 2. Sends device check/registration + free-plan or subscription telemetry immediately.
     * 3. Validates active subscription strictly via boundUserId/androidId (never IP) & unified status.
     * 4. Replays pending client updates/deletions whenever the server responds 2xx.
     */
    suspend fun verifyCurrentSession(
        context: Context,
        rawAccountInput: String? = null
    ): SessionVerifyOutcome = withContext(Dispatchers.IO) {
        val now = timeProvider.wallClock()
        val snapshot = UserIdentityManager.fetchPublicNetworkInfo(context, db, nowMillis = now)
        val freeState = getFreeAccessStateSync()
        val totalContacts = contactDao.getContactsCountSync()
        val explicitAccount = if (!rawAccountInput.isNullOrBlank()) {
            SubscriptionConstants.parseAndNormalizeAccount(rawAccountInput)
                ?: return@withContext SessionVerifyOutcome(
                    activeInfo = null,
                    freeAccessState = freeState,
                    isAllowed = false,
                    dbStatus = if (resolveApiService() == null) DbConnectionStatus.NotConfigured(MSG_DB_NOT_CONFIGURED) else DbConnectionStatus.Connected("متصل"),
                    errorMessage = "يرجى إدخال بريد إلكتروني أو رقم هاتف صحيح.",
                    isConnectionError = false
                )
        } else {
            null
        }

        val hardBlock = checkHardBlockReason(context, snapshot, now)
        if (hardBlock != null) {
            val api = resolveApiService()
            val currentProf = profileDao.findByCurrentUserId(snapshot.userId)
                ?: profileDao.getProfile(snapshot.userId)
            val reactivatedFromServer = if (
                api != null &&
                hardBlock == MSG_ACCOUNT_SUSPENDED &&
                currentProf?.accountStatus == SubscriptionConstants.ACCOUNT_STATUS_SUSPENDED
            ) {
                try {
                    val (authH, keyH) = resolveAuthHeaders()
                    val timing = computeSubscriptionTimingTelemetry(snapshot.userId, currentProf.activeCode, nowMillis = now)
                    val acctFields = extractAccountRequestFields(
                        rawAccountId = currentProf.accountId,
                        rawAccountType = currentProf.accountType,
                        recoverySecretHash = currentProf.recoverySecretHash,
                        accountStatus = currentProf.accountStatus,
                        restoreCount = currentProf.restoreCount
                    )
                    val resp = api.connectAndSyncUser(
                        authorization = authH,
                        apiKey = keyH,
                        request = SubscriptionConnectRequest(
                            userId = snapshot.userId,
                            deviceId = UserIdentityManager.getImmutableDeviceId(snapshot),
                            androidId = snapshot.androidId,
                            installUuid = snapshot.installUuid,
                            publicIp = snapshot.publicIp,
                            localIp = snapshot.localIp,
                            locationInfo = snapshot.locationInfo,
                            deviceModel = snapshot.deviceModel,
                            osVersion = snapshot.osVersion,
                            networkType = snapshot.networkType,
                            savedContactsCount = totalContacts,
                            currentlySavedCount = totalContacts,
                            deletedContactsCount = freeState.deletedContacts,
                            freeContactsUsed = freeState.usedContacts,
                            freeContactsLimit = freeState.limit,
                            freeTierExhausted = freeState.isExhausted,
                            planType = "SUSPENDED",
                            activeCode = currentProf.activeCode,
                            elapsedMinutes = timing.elapsedMinutes,
                            elapsedSeconds = timing.elapsedSeconds,
                            remainingMinutes = timing.remainingMinutes,
                            remainingSeconds = timing.remainingSeconds,
                            subscriptionStartedAt = timing.startedAt,
                            subscriptionExpiresAt = timing.expiresAt,
                            accountId = acctFields.accountId,
                            boundAccountId = acctFields.accountId,
                            accountType = acctFields.accountType,
                            email = acctFields.email,
                            phone = acctFields.phone,
                            recoverySecretHash = acctFields.recoverySecretHash,
                            accountStatus = acctFields.accountStatus,
                            restoreCount = acctFields.restoreCount
                        )
                    )
                    if (resp.isSuccessful && resp.body()?.status.equals("reactivated", ignoreCase = true)) {
                        reactivateAccount(context, currentProf.accountId ?: snapshot.userId, reactivatedBy = "SERVER_ADMIN")
                        true
                    } else {
                        false
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) {
                    false
                }
            } else {
                false
            }
            if (!reactivatedFromServer) {
                val dbStatus = if (api == null) DbConnectionStatus.NotConfigured(MSG_DB_NOT_CONFIGURED)
                else DbConnectionStatus.Connected("متصل")
                settingDao.insertSetting(SettingEntity(KEY_SUBSCRIPTION_LOCKED, "1"))
                settingDao.insertSetting(SettingEntity(KEY_LOCK_REASON, hardBlock))
                return@withContext SessionVerifyOutcome(
                    activeInfo = null,
                    freeAccessState = freeState,
                    isAllowed = false,
                    dbStatus = dbStatus,
                    errorMessage = hardBlock,
                    isConnectionError = false
                )
            }
        }

        val currentProfile = profileDao.findByCurrentOrOriginalUserId(snapshot.userId)
        val activeCodeKey = currentProfile?.takeIf {
            it.currentUserId.isBlank() || it.currentUserId == snapshot.userId
        }?.activeCode?.takeIf { it.isNotBlank() }
            ?: settingDao.getSetting(KEY_ACTIVE_CODE)?.value?.trim()?.uppercase()
        val explicitlyLocked = freeState.isExhausted && (settingDao.getSetting(KEY_SUBSCRIPTION_LOCKED)?.value == "1")

        upsertUserProfile(snapshot, activeCode = activeCodeKey?.takeIf { it.isNotBlank() })

        val cached = activeCodeKey?.takeIf { it.isNotBlank() }?.let { codeDao.getCode(it) }
        var effectiveActiveCodeKey = activeCodeKey
        var effectiveCached = cached
        var effectiveExplicitlyLocked = explicitlyLocked

        // Local expiration guard (still queries server afterwards in case admin renewed a subscription for this device)
        val effectiveExpires = currentProfile?.takeIf {
            it.currentUserId.isBlank() || it.currentUserId == snapshot.userId
        }?.subscriptionExpiresAt ?: cached?.expiresAt

        if (cached != null && (effectiveExpires == null || now >= effectiveExpires)) {
            handleExpirationOnce(
                profile = currentProfile,
                codeEntity = cached,
                userId = snapshot.userId,
                ipAddress = snapshot.publicIp,
                deviceModel = snapshot.deviceModel,
                expiredAt = effectiveExpires ?: now,
                nowMillis = now
            )
            effectiveActiveCodeKey = null
            effectiveCached = null
            if (freeState.isExhausted) {
                val msg = "انتهت مدة كود الاشتراك الخاص بك. يرجى إدخال كود جديد أو التواصل مع الإدارة على الرقم $ADMIN_PHONE_DISPLAY"
                settingDao.insertSetting(SettingEntity(KEY_SUBSCRIPTION_LOCKED, "1"))
                settingDao.insertSetting(SettingEntity(KEY_LOCK_REASON, msg))
                effectiveExplicitlyLocked = true
            } else {
                settingDao.insertSetting(SettingEntity(KEY_SUBSCRIPTION_LOCKED, "0"))
                settingDao.insertSetting(SettingEntity(KEY_LOCK_REASON, ""))
                effectiveExplicitlyLocked = false
            }
        } else if (cached != null && cached.maxContacts != null && cached.maxContacts > 0 && cached.usedContacts >= cached.maxContacts) {
            settingDao.insertSetting(SettingEntity(KEY_ACTIVE_CODE, ""))
            upsertUserProfile(snapshot, activeCode = null, clearActiveCode = true)
            effectiveActiveCodeKey = null
            effectiveCached = null
            if (freeState.isExhausted) {
                val msg = "تم استهلاك الحد الأقصى لجهات الاتصال (${cached.maxContacts} جهة اتصال). يرجى تجديد أو ترقية الاشتراك."
                settingDao.insertSetting(SettingEntity(KEY_SUBSCRIPTION_LOCKED, "1"))
                settingDao.insertSetting(SettingEntity(KEY_LOCK_REASON, msg))
                effectiveExplicitlyLocked = true
            } else {
                settingDao.insertSetting(SettingEntity(KEY_SUBSCRIPTION_LOCKED, "0"))
                settingDao.insertSetting(SettingEntity(KEY_LOCK_REASON, ""))
                effectiveExplicitlyLocked = false
            }
        } else if (cached != null) {
            when (val binding = evaluateCodeBinding(cached, snapshot, recordAuditLog = true, deduplicateRepeatedWarning = true)) {
                is CodeBindingDecision.Allowed -> Unit
                is CodeBindingDecision.Rejected -> {
                    settingDao.insertSetting(SettingEntity(KEY_ACTIVE_CODE, ""))
                    upsertUserProfile(snapshot, activeCode = null, clearActiveCode = true)
                    effectiveActiveCodeKey = null
                    effectiveCached = null
                    if (freeState.isExhausted) {
                        settingDao.insertSetting(SettingEntity(KEY_SUBSCRIPTION_LOCKED, "1"))
                        settingDao.insertSetting(SettingEntity(KEY_LOCK_REASON, binding.reason))
                        effectiveExplicitlyLocked = true
                    } else {
                        settingDao.insertSetting(SettingEntity(KEY_SUBSCRIPTION_LOCKED, "0"))
                        settingDao.insertSetting(SettingEntity(KEY_LOCK_REASON, ""))
                        effectiveExplicitlyLocked = false
                    }
                }
            }
        } else if (!freeState.isExhausted) {
            if (settingDao.getSetting(KEY_SUBSCRIPTION_LOCKED)?.value == "1") {
                settingDao.insertSetting(SettingEntity(KEY_SUBSCRIPTION_LOCKED, "0"))
            }
            if (!settingDao.getSetting(KEY_LOCK_REASON)?.value.isNullOrBlank()) {
                settingDao.insertSetting(SettingEntity(KEY_LOCK_REASON, ""))
            }
        }

        val api = resolveApiService()
        if (api != null) {
            val outcome = verifyViaServerApi(
                context = context,
                api = api,
                snapshot = snapshot,
                freeState = freeState,
                totalContacts = totalContacts,
                activeCodeKey = effectiveActiveCodeKey,
                cachedCode = effectiveCached,
                explicitlyLocked = effectiveExplicitlyLocked,
                explicitAccount = explicitAccount
            )
            if (outcome.dbStatus is DbConnectionStatus.Connected) {
                val activeInfo = outcome.activeInfo
                val snapshotForConfirm = snapshot.copy(userId = UserIdentityManager.getActiveUserId(context))
                val updateConfirmed = if (activeInfo != null) {
                    confirmDatabaseUpdateWithTiming(
                        context = context,
                        api = api,
                        snapshot = snapshotForConfirm,
                        activeInfo = activeInfo,
                        totalContacts = totalContacts
                    )
                } else {
                    !hasPendingTelemetrySync()
                }
                settingDao.insertSetting(
                    SettingEntity(KEY_PENDING_TELEMETRY_SYNC, if (updateConfirmed) "0" else "1")
                )
                if (updateConfirmed) {
                    gamalprojects.autosavecontactscrm.akramalahmadi.managers.AppPreferences
                        .setLastSubscriptionPlanRefreshAt(context, timeProvider.wallClock())
                }
                if (gamalprojects.autosavecontactscrm.akramalahmadi.managers.AppPreferences
                        .isCloudContactsSyncEnabled(context)
                ) {
                    syncAllClientsToDatabase(context)
                }
            }
            return@withContext outcome
        }

        // Server not configured yet: allow free usage up to 100 or valid cached code (strictly by userId/androidId, never IP)
        val notConfiguredStatus = DbConnectionStatus.NotConfigured(MSG_DB_NOT_CONFIGURED)
        if (!effectiveActiveCodeKey.isNullOrBlank() &&
            effectiveCached != null && isSubscriptionActive(snapshot.userId, context, now)
        ) {
            val binding = evaluateCodeBinding(effectiveCached, snapshot, recordAuditLog = true, deduplicateRepeatedWarning = true)
            if (binding is CodeBindingDecision.Allowed) {
                val subDeleted = settingDao.getSetting(KEY_SUB_DELETED)?.value?.toIntOrNull() ?: 0
                val latestProfile = profileDao.findByCurrentOrOriginalUserId(snapshot.userId)
                return@withContext SessionVerifyOutcome(
                    activeInfo = effectiveCached.toActiveInfo(snapshot, currentlySaved = totalContacts, storedSubDeleted = subDeleted, profile = latestProfile),
                    freeAccessState = freeState,
                    isAllowed = true,
                    dbStatus = notConfiguredStatus,
                    errorMessage = null,
                    isConnectionError = false
                )
            }
        }

        if (!freeState.isExhausted) {
            return@withContext SessionVerifyOutcome(
                activeInfo = null,
                freeAccessState = freeState,
                isAllowed = true,
                dbStatus = notConfiguredStatus,
                errorMessage = null,
                isConnectionError = false
            )
        }

        val reason = settingDao.getSetting(KEY_LOCK_REASON)?.value?.takeIf { it.isNotBlank() }
            ?: MSG_FREE_LIMIT_REACHED
        return@withContext SessionVerifyOutcome(
            activeInfo = null,
            freeAccessState = freeState,
            isAllowed = false,
            dbStatus = notConfiguredStatus,
            errorMessage = reason,
            isConnectionError = false
        )
    }

    private suspend fun verifyViaServerApi(
        context: Context,
        api: SubscriptionApiService,
        snapshot: UserNetworkSnapshot,
        freeState: FreeAccessState,
        totalContacts: Int,
        activeCodeKey: String?,
        cachedCode: SubscriptionCodeEntity?,
        explicitlyLocked: Boolean,
        explicitAccount: gamalprojects.autosavecontactscrm.akramalahmadi.managers.NormalizedAccountIdentity? = null,
        allowRegenerateUserId: Boolean = true
    ): SessionVerifyOutcome {
        val cachedUsedQuota = cachedCode?.usedContacts ?: 0
        val (authHeader, apiKeyHeader) = resolveAuthHeaders()
        val deviceId = UserIdentityManager.getImmutableDeviceId(snapshot)
        val timing = computeSubscriptionTimingTelemetry(
            userId = snapshot.userId,
            activeCode = activeCodeKey,
            cachedCodeOverride = cachedCode
        )
        val localBoundAcctFields = resolveBoundAccountRequestFields(snapshot.userId, context = context)
        val boundAcctFields = if (explicitAccount != null) {
            extractAccountRequestFields(
                rawAccountId = explicitAccount.accountId,
                rawAccountType = explicitAccount.accountType,
                recoverySecretHash = localBoundAcctFields.recoverySecretHash,
                accountStatus = localBoundAcctFields.accountStatus,
                restoreCount = localBoundAcctFields.restoreCount
            )
        } else {
            localBoundAcctFields
        }
        val enteredAcctObj = explicitAccount

        return try {
            val connectResp = try {
                api.connectAndSyncUser(
                    authorization = authHeader,
                    apiKey = apiKeyHeader,
                    request = SubscriptionConnectRequest(
                        userId = snapshot.userId.ifBlank { "unknown" },
                        deviceId = deviceId,
                        androidId = snapshot.androidId.ifBlank { "unknown" },
                        installUuid = snapshot.installUuid.ifBlank { snapshot.userId.ifBlank { "unknown" } },
                        publicIp = snapshot.publicIp.ifBlank { "0.0.0.0" },
                        localIp = snapshot.localIp.ifBlank { "0.0.0.0" },
                        locationInfo = snapshot.locationInfo.ifBlank { "unknown" },
                        deviceModel = snapshot.deviceModel.ifBlank { "Android" },
                        osVersion = snapshot.osVersion.ifBlank { "Android" },
                        networkType = snapshot.networkType.ifBlank { "unknown" },
                        savedContactsCount = totalContacts,
                        currentlySavedCount = totalContacts,
                        deletedContactsCount = freeState.deletedContacts,
                        freeContactsUsed = freeState.usedContacts,
                        freeContactsLimit = freeState.limit,
                        freeTierExhausted = freeState.isExhausted,
                        planType = if (!activeCodeKey.isNullOrBlank()) "SUBSCRIBED" else if (freeState.isExhausted) "FREE_EXHAUSTED" else "FREE",
                        activeCode = activeCodeKey,
                        elapsedMinutes = timing.elapsedMinutes,
                        elapsedSeconds = timing.elapsedSeconds,
                        remainingMinutes = timing.remainingMinutes,
                        remainingSeconds = timing.remainingSeconds,
                        subscriptionStartedAt = timing.startedAt,
                        subscriptionExpiresAt = timing.expiresAt,
                        accountId = boundAcctFields.accountId,
                        boundAccountId = boundAcctFields.accountId,
                        accountType = boundAcctFields.accountType,
                        email = boundAcctFields.email,
                        phone = boundAcctFields.phone,
                        recoverySecretHash = boundAcctFields.recoverySecretHash,
                        accountStatus = boundAcctFields.accountStatus,
                        restoreCount = boundAcctFields.restoreCount
                    )
                )
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                if (activeCodeKey.isNullOrBlank()) throw t
                null
            }

            val connectSucceeded = connectResp?.isSuccessful == true
            val connectErrStr = if (connectResp != null && !connectResp.isSuccessful) {
                connectResp.errorBody()?.string()
            } else null
            val connectBody = if (connectSucceeded) connectResp?.body()?.unwrapped() else null
            val parsedConnectError = SubscriptionApiResponse.parseErrorPayload(connectErrStr)
            val connectShowsActiveSub = connectBody?.hasActiveSubscriptionIndicators() == true
            val userIdDeletedInDb = explicitAccount == null &&
                activeCodeKey.isNullOrBlank() &&
                allowRegenerateUserId &&
                connectResp != null &&
                !connectShowsActiveSub &&
                (connectBody?.isUserIdExplicitlyDeletedOrMissing() == true ||
                    parsedConnectError?.isUserIdExplicitlyDeletedOrMissing() == true)
            if (userIdDeletedInDb) {
                val previousUserId = snapshot.userId
                val regeneratedUserId = UserIdentityManager.regenerateUserId(context)
                val regeneratedSnapshot = snapshot.copy(userId = regeneratedUserId)
                settingDao.insertSetting(SettingEntity(KEY_ACTIVE_CODE, ""))
                upsertUserProfile(regeneratedSnapshot, activeCode = null, clearActiveCode = true)
                auditLogDao.insertLog(
                    SubscriptionAuditLogEntity(
                        codeEntered = activeCodeKey.orEmpty(),
                        userId = regeneratedUserId,
                        ipAddress = regeneratedSnapshot.publicIp,
                        deviceModel = regeneratedSnapshot.deviceModel,
                        status = "REGENERATED",
                        message = "تم توليد معرف مستخدم جديد تلقائياً بعد عدم العثور على المعرف السابق في قاعدة البيانات.",
                        accountId = regeneratedUserId,
                        eventType = "USER_ID_REGENERATED",
                        metadataJson = "{\"previous_user_id\":\"$previousUserId\",\"new_user_id\":\"$regeneratedUserId\"}"
                    )
                )
                return verifyViaServerApi(
                    context = context,
                    api = api,
                    snapshot = regeneratedSnapshot,
                    freeState = freeState,
                    totalContacts = totalContacts,
                    activeCodeKey = null,
                    cachedCode = null,
                    explicitlyLocked = explicitlyLocked,
                    explicitAccount = null,
                    allowRegenerateUserId = false
                )
            }

            val connectAccountMissingErr = if (connectResp != null && !connectShowsActiveSub) {
                validateServerAccountPresence(
                    body = connectBody,
                    rawErrorBody = connectErrStr,
                    httpCode = connectResp.code(),
                    enteredAccount = enteredAcctObj
                )
            } else null
            if (connectAccountMissingErr != null &&
                (explicitAccount != null ||
                    (activeCodeKey.isNullOrBlank() && (
                        connectResp?.code() == 404 ||
                            connectBody?.isAccountExplicitlyMissingInDb() == true ||
                            parsedConnectError?.isAccountExplicitlyMissingInDb() == true
                        )))
            ) {
                if (explicitAccount == null) {
                    settingDao.insertSetting(SettingEntity(KEY_ACTIVE_CODE, ""))
                    upsertUserProfile(snapshot, activeCode = null, clearActiveCode = true)
                }
                val dbStatus = DbConnectionStatus.Connected("متصل")
                return SessionVerifyOutcome(null, freeState, false, dbStatus, connectAccountMissingErr, false)
            }

            // Reconcile server-stored free usage, free limit & deletions if server recognizes this immutable device
            val serverFreeUsed = connectBody?.freeContactsUsed ?: 0
            val serverDeleted = connectBody?.deletedContactsCount ?: 0
            val serverFreeLimit = connectBody?.freeContactsLimit?.takeIf { it > 0 }
            val effectiveFreeLimit = serverFreeLimit ?: freeState.limit
            if (serverFreeLimit != null && serverFreeLimit != freeState.limit) {
                settingDao.insertSetting(SettingEntity(KEY_FREE_LIMIT, serverFreeLimit.toString()))
            }
            val effectiveFreeState = if (activeCodeKey.isNullOrBlank()) {
                val reconciledDeleted = maxOf(freeState.deletedContacts, serverDeleted)
                val reconciledUsed = maxOf(freeState.usedContacts, serverFreeUsed, totalContacts + reconciledDeleted)
                val finalDeleted = maxOf(reconciledDeleted, (reconciledUsed - totalContacts).coerceAtLeast(0))
                val reconciledExhausted = (reconciledUsed >= effectiveFreeLimit) ||
                    (connectBody?.freeTierExhausted == true)

                if (reconciledUsed > freeState.usedContacts) {
                    settingDao.insertSetting(SettingEntity(KEY_FREE_USED, reconciledUsed.toString()))
                }
                if (finalDeleted > freeState.deletedContacts) {
                    settingDao.insertSetting(SettingEntity(KEY_FREE_DELETED, finalDeleted.toString()))
                }
                if (reconciledExhausted && !freeState.isExhausted) {
                    settingDao.insertSetting(SettingEntity(KEY_FREE_EXHAUSTED, "1"))
                    settingDao.insertSetting(SettingEntity(KEY_LOCK_REASON, MSG_FREE_LIMIT_REACHED))
                } else if (!reconciledExhausted && freeState.isExhausted && serverFreeLimit != null && reconciledUsed < serverFreeLimit) {
                    settingDao.insertSetting(SettingEntity(KEY_FREE_EXHAUSTED, "0"))
                    settingDao.insertSetting(SettingEntity(KEY_LOCK_REASON, ""))
                }

                FreeAccessState(
                    usedContacts = reconciledUsed,
                    currentlySavedContacts = totalContacts,
                    deletedContacts = finalDeleted,
                    limit = effectiveFreeLimit,
                    isExhausted = reconciledExhausted
                )
            } else {
                val reconciledUsed = maxOf(freeState.usedContacts, serverFreeUsed)
                val reconciledExhausted = (reconciledUsed >= effectiveFreeLimit) ||
                    (connectBody?.freeTierExhausted == true)
                if (reconciledUsed > freeState.usedContacts) {
                    settingDao.insertSetting(SettingEntity(KEY_FREE_USED, reconciledUsed.toString()))
                }
                if (reconciledExhausted && !freeState.isExhausted) {
                    settingDao.insertSetting(SettingEntity(KEY_FREE_EXHAUSTED, "1"))
                }
                freeState.copy(
                    usedContacts = reconciledUsed,
                    limit = effectiveFreeLimit,
                    isExhausted = reconciledExhausted
                )
            }

            val connectConfirmed = connectSucceeded &&
                connectBody?.success != false &&
                connectBody?.ok != false &&
                connectBody?.error.isNullOrBlank()
            if (connectConfirmed) {
                settingDao.insertSetting(SettingEntity(KEY_PENDING_TELEMETRY_SYNC, "0"))
            } else {
                settingDao.insertSetting(SettingEntity(KEY_PENDING_TELEMETRY_SYNC, "1"))
            }

            if (activeCodeKey.isNullOrBlank()) {
                if (!connectSucceeded) {
                    if (explicitAccount != null) {
                        return SessionVerifyOutcome(
                            activeInfo = null,
                            freeAccessState = effectiveFreeState,
                            isAllowed = false,
                            dbStatus = DbConnectionStatus.Disconnected(MSG_CONTACT_OWNER_OFFLINE),
                            errorMessage = MSG_CONTACT_OWNER_OFFLINE,
                            isConnectionError = true
                        )
                    }
                    return offlineFallbackOutcome(snapshot, effectiveFreeState, activeCodeKey, cachedCode, explicitlyLocked, subDeleted = 0)
                }

                val dbStatus = DbConnectionStatus.Connected("متصل")
                if (connectBody != null) {
                    val serverAcctStatus = connectBody.accountStatus?.trim()?.lowercase()
                    val serverStatus = connectBody.status.trim().lowercase()
                    if (serverAcctStatus == SubscriptionConstants.ACCOUNT_STATUS_SUSPENDED || serverStatus == "suspended") {
                        profileDao.findByCurrentOrOriginalUserId(snapshot.userId)?.let { prof ->
                            profileDao.upsertProfile(
                                prof.copy(
                                    accountStatus = SubscriptionConstants.ACCOUNT_STATUS_SUSPENDED,
                                    suspendedAt = prof.suspendedAt ?: timeProvider.wallClock()
                                )
                            )
                        }
                        settingDao.insertSetting(SettingEntity(KEY_SUBSCRIPTION_LOCKED, "1"))
                        settingDao.insertSetting(SettingEntity(KEY_LOCK_REASON, MSG_ACCOUNT_SUSPENDED))
                        return SessionVerifyOutcome(null, effectiveFreeState, false, dbStatus, MSG_ACCOUNT_SUSPENDED, false)
                    }

                    val recoveredCode = connectBody.resolvedCode().uppercase()
                    val serverBoundUid = connectBody.boundUserId?.trim()?.takeIf { it.isNotBlank() }
                    val sameOrUnboundUser = serverBoundUid == null || serverBoundUid == snapshot.userId
                    val isTerminatedStatus = serverStatus in setOf("expired", "revoked", "suspended", "rejected", "cancelled", "canceled", "invalid", "inactive")
                    val looksSubscribed = connectBody.isSubscribed ||
                        connectBody.isActive ||
                        connectBody.valid ||
                        connectBody.planType.equals("SUBSCRIBED", ignoreCase = true) ||
                        serverStatus in setOf("active", "subscribed")

                    val isTempDeviceRow = isTempUnactivatedDeviceRow(recoveredCode, connectBody)
                    if (recoveredCode.isNotBlank() && !isTempDeviceRow && sameOrUnboundUser && !isTerminatedStatus && looksSubscribed) {
                        val serverIdentity = connectBody.resolveServerAccountIdentity()
                        val serverAcctId = serverIdentity?.accountId ?: connectBody.resolvedAccountId()
                        val serverAcctType = serverIdentity?.accountType ?: connectBody.accountType?.trim()?.takeIf {
                            it.isNotBlank() && it != SubscriptionConstants.ACCOUNT_TYPE_PENDING
                        }

                        // 1. Direct valid & complete /connect response (skip only if /connect claims >=180d/12m without explicit annual label; cross-check /verify first)
                        val nowForCheck = timeProvider.wallClock()
                        val connectMonths = extractMonthsFromBody(connectBody)
                        val connectThreshold = contradictionThresholdMillis(connectMonths)
                        val connectClaimsContradictoryLongTerm = connectMonths in 1..11 && (
                            normalizeEpochMillis(connectBody.resolvedExpiresAt())?.let { it - nowForCheck >= connectThreshold } == true ||
                                (connectBody.resolvedRemainingMillis() ?: 0L) >= connectThreshold
                            )
                        val connectClaimsAmbiguousLongTerm = connectClaimsContradictoryLongTerm || ((
                            connectMonths >= 5 ||
                                connectBody.resolvedDurationDays() > 45 ||
                                normalizeEpochMillis(connectBody.resolvedExpiresAt())?.let { it - nowForCheck > 45L * 86_400_000L } == true ||
                                (connectBody.resolvedRemainingMillis() ?: 0L) > 45L * 86_400_000L
                            ) && !connectBody.isUnambiguousPlanChangeFromOneMonth(nowForCheck))

                        if (connectBody.valid && connectBody.isSubscribed && connectBody.isActive &&
                            !connectClaimsAmbiguousLongTerm &&
                            (explicitAccount == null || connectBody.isServerConfirmingEnteredAccount(explicitAccount.accountId, explicitAccount.accountType))
                        ) {
                            val directFailure = validateApiStatusFlags(
                                connectBody,
                                0,
                                existingExpiresAt = cachedCode?.expiresAt,
                                currentUserId = snapshot.userId,
                                enteredAccount = enteredAcctObj
                            )
                            if (directFailure == null) {
                                settingDao.insertSetting(SettingEntity(KEY_LOCK_REASON, ""))
                                val info = persistActiveSubscription(
                                    fallbackCode = recoveredCode,
                                    body = connectBody,
                                    snapshot = snapshot,
                                    existingUsed = connectBody.usedContacts,
                                    existingExpiresAt = cachedCode?.expiresAt,
                                    boundAccountId = explicitAccount?.accountId ?: serverAcctId,
                                    accountType = explicitAccount?.accountType ?: serverAcctType,
                                    recoverySecretHash = localBoundAcctFields.recoverySecretHash,
                                    context = context
                                )
                                return SessionVerifyOutcome(info, effectiveFreeState, true, dbStatus, null, false)
                            }
                        }

                        // 2. Reinstall / minimal /connect payload: verify authoritative details via /api/subscription/verify
                        val subDeletedCount = settingDao.getSetting(KEY_SUB_DELETED)?.value?.toIntOrNull() ?: 0
                        val recoveredTiming = computeSubscriptionTimingTelemetry(
                            userId = snapshot.userId,
                            activeCode = recoveredCode,
                            fallbackStartedAt = connectBody.resolvedActivatedAt(),
                            fallbackExpiresAt = connectBody.resolvedExpiresAt()
                        )
                        val verifyResp = try {
                            api.verifySession(
                                authorization = authHeader,
                                apiKey = apiKeyHeader,
                                request = SubscriptionVerifyRequest(
                                    code = recoveredCode,
                                    userId = snapshot.userId,
                                    deviceId = deviceId,
                                    androidId = snapshot.androidId,
                                    publicIp = snapshot.publicIp,
                                    localIp = snapshot.localIp,
                                    deviceModel = snapshot.deviceModel,
                                    savedContactsCount = totalContacts,
                                    usedQuotaCount = maxOf(0, connectBody.usedContacts),
                                    deletedContactsCount = maxOf(subDeletedCount, connectBody.deletedContactsCount),
                                    elapsedMinutes = recoveredTiming.elapsedMinutes,
                                    elapsedSeconds = recoveredTiming.elapsedSeconds,
                                    remainingMinutes = recoveredTiming.remainingMinutes,
                                    remainingSeconds = recoveredTiming.remainingSeconds,
                                    subscriptionStartedAt = recoveredTiming.startedAt,
                                    subscriptionExpiresAt = recoveredTiming.expiresAt,
                                    accountId = boundAcctFields.accountId ?: serverAcctId,
                                    boundAccountId = boundAcctFields.accountId ?: serverAcctId,
                                    accountType = boundAcctFields.accountType ?: serverAcctType,
                                    email = boundAcctFields.email,
                                    phone = boundAcctFields.phone,
                                    recoverySecretHash = boundAcctFields.recoverySecretHash,
                                    accountStatus = boundAcctFields.accountStatus
                                )
                            )
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Throwable) {
                            null
                        }

                        val verifyErrRaw = if (verifyResp != null && !verifyResp.isSuccessful) {
                            verifyResp.errorBody()?.string()
                        } else null
                        val verifyBody = if (verifyResp?.isSuccessful == true) verifyResp.body()?.unwrapped() else null
                        val verifyAcctErr = if (verifyResp != null) {
                            validateServerAccountPresence(verifyBody, verifyErrRaw, verifyResp.code(), enteredAcctObj)
                        } else null
                        if (verifyAcctErr != null && explicitAccount != null) {
                            return SessionVerifyOutcome(null, effectiveFreeState, false, dbStatus, verifyAcctErr, false)
                        }
                        val mergedVerifyBody = verifyBody?.let { v ->
                            val sameConnect = connectBody.resolvedCode().isBlank() ||
                                connectBody.resolvedCode().equals(recoveredCode, ignoreCase = true)
                            if (sameConnect) {
                                mergePayloadWithFallback(
                                    primary = v,
                                    secondary = connectBody,
                                    preserveMonthlyBaseline = cachedCode?.isLockedOneMonthBaseline() == true
                                )
                            } else v
                        }
                        val verifyExplicitReject = mergedVerifyBody != null && (
                            (!mergedVerifyBody.boundUserId.isNullOrBlank() && mergedVerifyBody.boundUserId != snapshot.userId) ||
                                mergedVerifyBody.status.trim().lowercase() in setOf("expired", "revoked", "suspended", "rejected", "cancelled", "canceled") ||
                                (!mergedVerifyBody.isSubscribed && !mergedVerifyBody.isActive && mergedVerifyBody.message.isNotBlank())
                            )
                        if (mergedVerifyBody != null &&
                            (explicitAccount == null || mergedVerifyBody.isServerConfirmingEnteredAccount(explicitAccount.accountId, explicitAccount.accountType))
                        ) {
                            val verifyFailure = validateApiStatusFlags(
                                body = mergedVerifyBody,
                                localUsed = maxOf(0, connectBody.usedContacts),
                                existingExpiresAt = cachedCode?.expiresAt,
                                currentUserId = snapshot.userId,
                                enteredAccount = enteredAcctObj
                            )
                            if (verifyFailure == null) {
                                settingDao.insertSetting(SettingEntity(KEY_LOCK_REASON, ""))
                                val info = persistActiveSubscription(
                                    fallbackCode = recoveredCode,
                                    body = mergedVerifyBody,
                                    snapshot = snapshot,
                                    existingUsed = maxOf(connectBody.usedContacts, mergedVerifyBody.usedContacts),
                                    existingExpiresAt = cachedCode?.expiresAt,
                                    boundAccountId = explicitAccount?.accountId ?: mergedVerifyBody.resolvedAccountId() ?: serverAcctId,
                                    accountType = explicitAccount?.accountType ?: mergedVerifyBody.accountType?.takeIf {
                                        it.isNotBlank() && it != SubscriptionConstants.ACCOUNT_TYPE_PENDING
                                    } ?: serverAcctType,
                                    recoverySecretHash = localBoundAcctFields.recoverySecretHash,
                                    context = context
                                )
                                return SessionVerifyOutcome(info, effectiveFreeState, true, dbStatus, null, false)
                            }
                        }
                        if (!verifyExplicitReject && connectBody.isSubscribed && connectBody.isActive &&
                            (explicitAccount == null || connectBody.isServerConfirmingEnteredAccount(explicitAccount.accountId, explicitAccount.accountType))
                        ) {
                            // Server /connect omitted `"valid": true` and /verify wasn't available or omitted duration
                            val normalizedConnect = connectBody.copy(valid = true, code = recoveredCode)
                            val fallbackFailure = validateApiStatusFlags(
                                body = normalizedConnect,
                                localUsed = 0,
                                existingExpiresAt = cachedCode?.expiresAt,
                                currentUserId = snapshot.userId,
                                enteredAccount = enteredAcctObj
                            )
                            if (fallbackFailure == null) {
                                settingDao.insertSetting(SettingEntity(KEY_LOCK_REASON, ""))
                                val info = persistActiveSubscription(
                                    fallbackCode = recoveredCode,
                                    body = normalizedConnect,
                                    snapshot = snapshot,
                                    existingUsed = connectBody.usedContacts,
                                    existingExpiresAt = cachedCode?.expiresAt,
                                    boundAccountId = explicitAccount?.accountId ?: serverAcctId,
                                    accountType = explicitAccount?.accountType ?: serverAcctType,
                                    recoverySecretHash = localBoundAcctFields.recoverySecretHash,
                                    context = context
                                )
                                return SessionVerifyOutcome(info, effectiveFreeState, true, dbStatus, null, false)
                            }
                        }
                    }

                    if (explicitAccount != null && !connectBody.isServerConfirmingEnteredAccount(explicitAccount.accountId, explicitAccount.accountType)) {
                        return SessionVerifyOutcome(
                            activeInfo = null,
                            freeAccessState = effectiveFreeState,
                            isAllowed = false,
                            dbStatus = dbStatus,
                            errorMessage = connectBody.resolvedErrorMessage().ifBlank { MSG_ACCOUNT_NOT_IN_DATABASE },
                            isConnectionError = false
                        )
                    }
                    if (explicitAccount == null) {
                        val freeSrvIdentity = connectBody.resolveServerAccountIdentity()
                        val freeSrvHash = connectBody.resolvedRecoverySecretHash()
                        if (freeSrvIdentity != null || !freeSrvHash.isNullOrBlank()) {
                            upsertUserProfile(snapshot, activeCode = null)
                            val prof = profileDao.findByCurrentOrOriginalUserId(snapshot.userId)
                            if (prof != null) {
                                val (mergedId, mergedType) = mergeAuthoritativeAccountIdentity(
                                    explicitAccountId = null,
                                    explicitAccountType = null,
                                    serverIdentity = freeSrvIdentity,
                                    existingCodeAccountId = null,
                                    existingProfile = prof,
                                    snapshotUserId = snapshot.userId
                                )
                                val mergedHash = mergeRecoverySecretHash(prof.recoverySecretHash, freeSrvHash).orEmpty()
                                if (mergedHash.isNotBlank()) {
                                    SecureRecoveryStore.saveRecoveryHash(context, snapshot.userId, mergedId, mergedHash)
                                }
                                if ((mergedType != SubscriptionConstants.ACCOUNT_TYPE_PENDING &&
                                        (prof.accountId != mergedId || prof.accountType != mergedType)) ||
                                    (mergedHash.isNotBlank() && prof.recoverySecretHash != mergedHash)
                                ) {
                                    profileDao.updateAccountIdentity(
                                        userId = prof.userId,
                                        accountId = mergedId,
                                        accountType = mergedType,
                                        recoverySecretHash = mergedHash,
                                        updatedAt = maxOf(prof.lastSeenAt, timeProvider.wallClock())
                                    )
                                }
                                if (SubscriptionConstants.isValidBoundAccountId(mergedId, mergedType)) {
                                    AppPreferences.setBoundRecoveryContact(context, mergedId, mergedType)
                                }
                            }
                        }
                    }
                }
                if (!effectiveFreeState.isExhausted) {
                    return SessionVerifyOutcome(null, effectiveFreeState, true, dbStatus, null, false)
                }
                val reason = settingDao.getSetting(KEY_LOCK_REASON)?.value?.takeIf { it.isNotBlank() }
                    ?: MSG_FREE_LIMIT_REACHED
                return SessionVerifyOutcome(null, effectiveFreeState, false, dbStatus, reason, false)
            }

            val connectCode = connectBody?.resolvedCode()?.trim()?.uppercase().orEmpty()
            val connectServerBoundUid = connectBody?.boundUserId?.trim()?.takeIf { it.isNotBlank() }
            val connectStatus = connectBody?.status?.trim()?.lowercase().orEmpty()
            val connectIsTerminated = connectStatus in setOf(
                "expired", "revoked", "suspended", "rejected", "cancelled", "canceled", "invalid", "inactive"
            )
            val connectLooksSubscribed = connectBody != null && (
                connectBody.isSubscribed ||
                    connectBody.isActive ||
                    connectBody.valid ||
                    connectBody.planType.equals("SUBSCRIBED", ignoreCase = true) ||
                    connectStatus in setOf("active", "subscribed")
                )
            val connectIsTempDeviceRow = isTempUnactivatedDeviceRow(connectCode, connectBody)
            val currentIsRealCode = !activeCodeKey.startsWith("DEV-", ignoreCase = true)
            val connectSwitchedCode = connectSucceeded && connectBody != null &&
                connectCode.isNotBlank() &&
                !connectCode.equals(activeCodeKey, ignoreCase = true) &&
                !(currentIsRealCode && connectCode.startsWith("DEV-", ignoreCase = true)) &&
                !connectIsTempDeviceRow &&
                (connectServerBoundUid == null || connectServerBoundUid == snapshot.userId) &&
                !connectIsTerminated &&
                connectLooksSubscribed &&
                (explicitAccount == null || connectBody.isServerConfirmingEnteredAccount(explicitAccount.accountId, explicitAccount.accountType))

            val targetCodeKey = if (connectSwitchedCode) connectCode else activeCodeKey
            val targetCachedCode = if (connectSwitchedCode) codeDao.getCode(connectCode) else cachedCode
            val targetUsedQuota = if (connectSwitchedCode) {
                maxOf(targetCachedCode?.usedContacts ?: 0, connectBody!!.usedContacts)
            } else {
                cachedUsedQuota
            }
            val targetTiming = if (connectSwitchedCode) {
                computeSubscriptionTimingTelemetry(
                    userId = snapshot.userId,
                    activeCode = targetCodeKey,
                    cachedCodeOverride = targetCachedCode,
                    fallbackStartedAt = connectBody?.resolvedActivatedAt(),
                    fallbackExpiresAt = connectBody?.resolvedExpiresAt()
                )
            } else {
                timing
            }

            val subDeletedCount = settingDao.getSetting(KEY_SUB_DELETED)?.value?.toIntOrNull() ?: 0
            val response = try {
                api.verifySession(
                    authorization = authHeader,
                    apiKey = apiKeyHeader,
                    request = SubscriptionVerifyRequest(
                        code = targetCodeKey,
                        userId = snapshot.userId.ifBlank { "unknown" },
                        deviceId = deviceId,
                        androidId = snapshot.androidId.ifBlank { "unknown" },
                        publicIp = snapshot.publicIp.ifBlank { "0.0.0.0" },
                        localIp = snapshot.localIp.ifBlank { "0.0.0.0" },
                        deviceModel = snapshot.deviceModel.ifBlank { "Android" },
                        savedContactsCount = totalContacts,
                        usedQuotaCount = targetUsedQuota,
                        deletedContactsCount = subDeletedCount,
                        elapsedMinutes = targetTiming.elapsedMinutes,
                        elapsedSeconds = targetTiming.elapsedSeconds,
                        remainingMinutes = targetTiming.remainingMinutes,
                        remainingSeconds = targetTiming.remainingSeconds,
                        subscriptionStartedAt = targetTiming.startedAt,
                        subscriptionExpiresAt = targetTiming.expiresAt,
                        accountId = boundAcctFields.accountId,
                        boundAccountId = boundAcctFields.accountId,
                        accountType = boundAcctFields.accountType,
                        email = boundAcctFields.email,
                        phone = boundAcctFields.phone,
                        recoverySecretHash = boundAcctFields.recoverySecretHash,
                        accountStatus = boundAcctFields.accountStatus
                    )
                )
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                if (!connectSwitchedCode) throw t
                null
            }

            val canFallbackToSwitchedConnect = if (connectSwitchedCode && connectBody != null) {
                val nowForCheck = timeProvider.wallClock()
                val connectMonths = extractMonthsFromBody(connectBody)
                val connectThreshold = contradictionThresholdMillis(connectMonths)
                val connectClaimsContradictoryLongTerm = connectMonths in 1..11 && (
                    normalizeEpochMillis(connectBody.resolvedExpiresAt())?.let { it - nowForCheck >= connectThreshold } == true ||
                        (connectBody.resolvedRemainingMillis() ?: 0L) >= connectThreshold
                    )
                val connectClaimsAmbiguousLongTerm = connectClaimsContradictoryLongTerm || ((
                    connectMonths >= 5 ||
                        connectBody.resolvedDurationDays() > 45 ||
                        normalizeEpochMillis(connectBody.resolvedExpiresAt())?.let { it - nowForCheck > 45L * 86_400_000L } == true ||
                        (connectBody.resolvedRemainingMillis() ?: 0L) > 45L * 86_400_000L
                    ) && !connectBody.isUnambiguousPlanChangeFromOneMonth(nowForCheck))
                connectBody.valid && connectBody.isSubscribed && connectBody.isActive && !connectClaimsAmbiguousLongTerm
            } else {
                false
            }

            if (response != null && response.isSuccessful) {
                val rawBody = response.body()?.unwrapped()
                val body = rawBody?.let { v ->
                    val sameConnect = connectBody != null && (
                        connectBody.resolvedCode().isBlank() ||
                            connectBody.resolvedCode().equals(targetCodeKey, ignoreCase = true)
                        )
                    if (sameConnect) {
                        mergePayloadWithFallback(
                            primary = v,
                            secondary = connectBody,
                            preserveMonthlyBaseline = targetCachedCode?.isLockedOneMonthBaseline() == true
                        )
                    } else v
                }
                val accountRejected = explicitAccount != null &&
                    (body == null || !body.isServerConfirmingEnteredAccount(explicitAccount.accountId, explicitAccount.accountType))
                val failureReason = if (accountRejected) {
                    body?.resolvedErrorMessage()?.ifBlank { MSG_ACCOUNT_NOT_IN_DATABASE } ?: MSG_ACCOUNT_NOT_IN_DATABASE
                } else {
                    validateApiStatusFlags(
                        body = body,
                        localUsed = targetUsedQuota,
                        existingExpiresAt = targetCachedCode?.expiresAt,
                        currentUserId = snapshot.userId,
                        enteredAccount = enteredAcctObj
                    )
                }
                val connectedStatus = DbConnectionStatus.Connected("متصل")
                if (body != null && failureReason == null) {
                    val info = persistActiveSubscription(
                        fallbackCode = targetCodeKey,
                        body = body,
                        snapshot = snapshot,
                        existingUsed = targetUsedQuota,
                        existingExpiresAt = targetCachedCode?.expiresAt,
                        recoverySecretHash = boundAcctFields.recoverySecretHash,
                        context = context
                    )
                    SessionVerifyOutcome(info, effectiveFreeState, true, connectedStatus, null, false)
                } else {
                    if (explicitAccount == null) {
                        settingDao.insertSetting(SettingEntity(KEY_ACTIVE_CODE, ""))
                        upsertUserProfile(snapshot, activeCode = null, clearActiveCode = true)
                    }
                    val accountErrorOccurred = accountRejected ||
                        body?.isAccountExplicitlyMissingInDb() == true ||
                        (enteredAcctObj != null && body?.doesEnteredAccountMismatchServer(enteredAcctObj.accountId, enteredAcctObj.accountType) == true)
                    if (!effectiveFreeState.isExhausted && !accountErrorOccurred) {
                        settingDao.insertSetting(SettingEntity(KEY_SUBSCRIPTION_LOCKED, "0"))
                        settingDao.insertSetting(SettingEntity(KEY_LOCK_REASON, ""))
                        SessionVerifyOutcome(null, effectiveFreeState, true, connectedStatus, null, false)
                    } else {
                        val err = failureReason ?: MSG_CONTACT_OWNER_OFFLINE
                        if (explicitAccount == null) {
                            settingDao.insertSetting(SettingEntity(KEY_SUBSCRIPTION_LOCKED, "1"))
                            settingDao.insertSetting(SettingEntity(KEY_LOCK_REASON, err))
                        }
                        SessionVerifyOutcome(null, effectiveFreeState, false, connectedStatus, err, false)
                    }
                }
            } else if (canFallbackToSwitchedConnect && connectBody != null) {
                val connectedStatus = DbConnectionStatus.Connected("متصل")
                val fallbackFailure = validateApiStatusFlags(
                    body = connectBody,
                    localUsed = targetUsedQuota,
                    existingExpiresAt = targetCachedCode?.expiresAt,
                    currentUserId = snapshot.userId,
                    enteredAccount = enteredAcctObj
                )
                if (fallbackFailure == null) {
                    settingDao.insertSetting(SettingEntity(KEY_LOCK_REASON, ""))
                    val info = persistActiveSubscription(
                        fallbackCode = targetCodeKey,
                        body = connectBody,
                        snapshot = snapshot,
                        existingUsed = targetUsedQuota,
                        existingExpiresAt = targetCachedCode?.expiresAt,
                        recoverySecretHash = boundAcctFields.recoverySecretHash,
                        context = context
                    )
                    SessionVerifyOutcome(info, effectiveFreeState, true, connectedStatus, null, false)
                } else {
                    offlineFallbackOutcome(snapshot, effectiveFreeState, activeCodeKey, cachedCode, explicitlyLocked, subDeleted = subDeletedCount)
                }
            } else if (response != null) {
                val errRaw = response.errorBody()?.string()
                val accountMissingErr = validateServerAccountPresence(null, errRaw, response.code(), enteredAcctObj)
                val serverErr = accountMissingErr ?: extractErrorMessage(errRaw)
                if (response.code() in setOf(400, 403, 404, 409, 422) && serverErr != null) {
                    if (explicitAccount == null) {
                        settingDao.insertSetting(SettingEntity(KEY_ACTIVE_CODE, ""))
                        upsertUserProfile(snapshot, activeCode = null, clearActiveCode = true)
                    }
                    if (!effectiveFreeState.isExhausted && accountMissingErr == null && explicitAccount == null) {
                        settingDao.insertSetting(SettingEntity(KEY_SUBSCRIPTION_LOCKED, "0"))
                        settingDao.insertSetting(SettingEntity(KEY_LOCK_REASON, ""))
                        SessionVerifyOutcome(null, effectiveFreeState, true, DbConnectionStatus.Connected("متصل"), null, false)
                    } else {
                        if (explicitAccount == null) {
                            settingDao.insertSetting(SettingEntity(KEY_SUBSCRIPTION_LOCKED, "1"))
                            settingDao.insertSetting(SettingEntity(KEY_LOCK_REASON, serverErr))
                        }
                        SessionVerifyOutcome(null, effectiveFreeState, false, DbConnectionStatus.Connected("متصل"), serverErr, false)
                    }
                } else {
                    offlineFallbackOutcome(snapshot, effectiveFreeState, activeCodeKey, cachedCode, explicitlyLocked, subDeleted = subDeletedCount)
                }
            } else {
                offlineFallbackOutcome(snapshot, effectiveFreeState, activeCodeKey, cachedCode, explicitlyLocked, subDeleted = subDeletedCount)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            settingDao.insertSetting(SettingEntity(KEY_PENDING_TELEMETRY_SYNC, "1"))
            val cachedSubDeleted = settingDao.getSetting(KEY_SUB_DELETED)?.value?.toIntOrNull() ?: 0
            offlineFallbackOutcome(snapshot, freeState, activeCodeKey, cachedCode, explicitlyLocked, subDeleted = cachedSubDeleted)
        }
    }

    private suspend fun offlineFallbackOutcome(
        snapshot: UserNetworkSnapshot,
        freeState: FreeAccessState,
        activeCodeKey: String?,
        cachedCode: SubscriptionCodeEntity?,
        explicitlyLocked: Boolean,
        subDeleted: Int = 0
    ): SessionVerifyOutcome {
        val offlineStatus = DbConnectionStatus.Disconnected(MSG_CONTACT_OWNER_OFFLINE)
        val now = timeProvider.wallClock()
        val profile = profileDao.findByCurrentOrOriginalUserId(snapshot.userId)
        val isProfileBlocked = profile != null && (
            profile.accountStatus == SubscriptionConstants.ACCOUNT_STATUS_SUSPENDED ||
                profile.accountStatus == SubscriptionConstants.ACCOUNT_STATUS_EXPIRED ||
                (profile.currentUserId.isNotBlank() && profile.currentUserId != snapshot.userId) ||
                now < (profile.lastSeenAt - SubscriptionConstants.CLOCK_TAMPER_TOLERANCE_MS)
            )
        if (isProfileBlocked) {
            val blockMsg = when {
                profile.accountStatus == SubscriptionConstants.ACCOUNT_STATUS_SUSPENDED -> MSG_ACCOUNT_SUSPENDED
                now < (profile.lastSeenAt - SubscriptionConstants.CLOCK_TAMPER_TOLERANCE_MS) -> MSG_CLOCK_TAMPERED
                else -> MSG_FREE_LIMIT_REACHED
            }
            return SessionVerifyOutcome(
                activeInfo = null,
                freeAccessState = freeState,
                isAllowed = false,
                dbStatus = offlineStatus,
                errorMessage = blockMsg,
                isConnectionError = false
            )
        }
        val effectiveExpires = profile?.subscriptionExpiresAt ?: cachedCode?.expiresAt
        val eligibleCached = if (!activeCodeKey.isNullOrBlank() && cachedCode != null &&
            cachedCode.isActive && cachedCode.isSubscribed &&
            effectiveExpires != null && now < effectiveExpires &&
            (cachedCode.maxContacts == null || cachedCode.maxContacts <= 0 || cachedCode.usedContacts < cachedCode.maxContacts)
        ) {
            val binding = evaluateCodeBinding(cachedCode, snapshot, recordAuditLog = true, deduplicateRepeatedWarning = true)
            if (binding is CodeBindingDecision.Allowed) cachedCode else null
        } else {
            null
        }
        if (eligibleCached != null) {
            syncProfileRemainingMinutes(profile, effectiveExpires, now)
            val refreshedProfile = profileDao.findByCurrentOrOriginalUserId(snapshot.userId) ?: profile
            return SessionVerifyOutcome(
                activeInfo = eligibleCached.toActiveInfo(snapshot, currentlySaved = freeState.currentlySavedContacts, storedSubDeleted = subDeleted, profile = refreshedProfile),
                freeAccessState = freeState,
                isAllowed = true,
                dbStatus = offlineStatus,
                errorMessage = null,
                isConnectionError = false
            )
        }
        val allowFree = !freeState.isExhausted
        val reason = if (allowFree) null else MSG_FREE_LIMIT_REACHED
        return SessionVerifyOutcome(
            activeInfo = null,
            freeAccessState = freeState,
            isAllowed = allowFree,
            dbStatus = offlineStatus,
            errorMessage = reason,
            isConnectionError = !allowFree
        )
    }

    private suspend fun pingAndSyncUserOnly(
        snapshot: UserNetworkSnapshot,
        totalContacts: Int,
        freeState: FreeAccessState,
        activeCode: String?
    ): DbConnectionStatus {
        val api = resolveApiService() ?: return DbConnectionStatus.NotConfigured(MSG_DB_NOT_CONFIGURED)
        val (authHeader, apiKeyHeader) = resolveAuthHeaders()
        val timing = computeSubscriptionTimingTelemetry(snapshot.userId, activeCode)
        val acctFields = resolveBoundAccountRequestFields(snapshot.userId)
        return try {
            val resp = api.connectAndSyncUser(
                authorization = authHeader,
                apiKey = apiKeyHeader,
                request = SubscriptionConnectRequest(
                    userId = snapshot.userId,
                    deviceId = UserIdentityManager.getImmutableDeviceId(snapshot),
                    androidId = snapshot.androidId,
                    installUuid = snapshot.installUuid,
                    publicIp = snapshot.publicIp,
                    localIp = snapshot.localIp,
                    locationInfo = snapshot.locationInfo,
                    deviceModel = snapshot.deviceModel,
                    osVersion = snapshot.osVersion,
                    networkType = snapshot.networkType,
                    savedContactsCount = totalContacts,
                    currentlySavedCount = totalContacts,
                    deletedContactsCount = freeState.deletedContacts,
                    freeContactsUsed = freeState.usedContacts,
                    freeContactsLimit = freeState.limit,
                    freeTierExhausted = freeState.isExhausted,
                    planType = if (!activeCode.isNullOrBlank()) "SUBSCRIBED" else if (freeState.isExhausted) "FREE_EXHAUSTED" else "FREE",
                    activeCode = activeCode,
                    elapsedMinutes = timing.elapsedMinutes,
                    elapsedSeconds = timing.elapsedSeconds,
                    remainingMinutes = timing.remainingMinutes,
                    remainingSeconds = timing.remainingSeconds,
                    subscriptionStartedAt = timing.startedAt,
                    subscriptionExpiresAt = timing.expiresAt,
                    accountId = acctFields.accountId,
                    boundAccountId = acctFields.accountId,
                    accountType = acctFields.accountType,
                    email = acctFields.email,
                    phone = acctFields.phone,
                    recoverySecretHash = acctFields.recoverySecretHash,
                    accountStatus = acctFields.accountStatus,
                    restoreCount = acctFields.restoreCount
                )
            )
            if (resp.isSuccessful) {
                settingDao.insertSetting(SettingEntity(KEY_PENDING_TELEMETRY_SYNC, "0"))
                DbConnectionStatus.Connected("متصل")
            } else {
                settingDao.insertSetting(SettingEntity(KEY_PENDING_TELEMETRY_SYNC, "1"))
                DbConnectionStatus.Disconnected(MSG_CONTACT_OWNER_OFFLINE)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            settingDao.insertSetting(SettingEntity(KEY_PENDING_TELEMETRY_SYNC, "1"))
            DbConnectionStatus.Disconnected(MSG_CONTACT_OWNER_OFFLINE)
        }
    }

    suspend fun activateSubscriptionCode(
        context: Context,
        rawCode: String,
        rawAccountInput: String? = null,
        requireAccountBinding: Boolean = false
    ): ActivationResult = withContext(Dispatchers.IO) {
        val code = rawCode.trim().uppercase()
        val snapshot = UserIdentityManager.fetchPublicNetworkInfo(context, db, nowMillis = timeProvider.wallClock())
        upsertUserProfile(snapshot, activeCode = null)
        val existingProfile = profileDao.findByCurrentOrOriginalUserId(snapshot.userId)
            ?: profileDao.getProfile(snapshot.userId)

        if (code.isBlank()) {
            return@withContext ActivationResult.Failure(
                reason = "يرجى إدخال كود الاشتراك أولاً أو إرسال طلب مراجعة للإدارة.",
                isConnectionError = false
            )
        }

        val normalizedAccount = if (!rawAccountInput.isNullOrBlank()) {
            val parsed = SubscriptionConstants.parseAndNormalizeAccount(rawAccountInput)
                ?: return@withContext ActivationResult.Failure(
                    reason = "يرجى إدخال رقم جوال صحيح لربط اشتراكك وحمايته.",
                    isConnectionError = false
                )
            val duplicateOwner = profileDao.findByAccountId(parsed.accountId)
            if (duplicateOwner != null &&
                duplicateOwner.userId != snapshot.userId &&
                duplicateOwner.currentUserId != snapshot.userId
            ) {
                return@withContext ActivationResult.Failure(
                    reason = "رقم الجوال هذا مرتبط باشتراك آخر. استخدم خيار «استعادة الحساب» في حال تغيير الجهاز.",
                    isConnectionError = false
                )
            }
            val duplicateCodes = codeDao.findByBoundAccountId(parsed.accountId)
            if (duplicateCodes.any {
                    it.code != code &&
                        !it.boundUserId.isNullOrBlank() &&
                        it.boundUserId != snapshot.userId
                }
            ) {
                return@withContext ActivationResult.Failure(
                    reason = "رقم الجوال هذا مستخدم مسبقاً مع جهاز آخر. استخدم «استعادة الحساب» لنقل الاشتراك.",
                    isConnectionError = false
                )
            }
            parsed
        } else if (existingProfile != null &&
            existingProfile.accountType != SubscriptionConstants.ACCOUNT_TYPE_PENDING &&
            !existingProfile.accountId.isNullOrBlank()
        ) {
            gamalprojects.autosavecontactscrm.akramalahmadi.managers.NormalizedAccountIdentity(
                accountId = existingProfile.accountId,
                accountType = existingProfile.accountType
            )
        } else if (requireAccountBinding) {
            return@withContext ActivationResult.Failure(
                reason = "رقم الجوال إلزامي لحماية اشتراكك واستعادته مستقبلاً.",
                isConnectionError = false
            )
        } else {
            null
        }

        // Guard strictly by boundUserId / androidId (NEVER by boundIpAddress == currentIp)
        val existingEntity = codeDao.getCode(code)
        if (existingEntity != null) {
            when (val localBinding = evaluateCodeBinding(existingEntity, snapshot, recordAuditLog = true)) {
                is CodeBindingDecision.Allowed -> Unit
                is CodeBindingDecision.Rejected -> {
                    return@withContext ActivationResult.Failure(
                        reason = localBinding.reason,
                        isConnectionError = false
                    )
                }
            }
            if (normalizedAccount != null &&
                !existingEntity.boundAccountId.isNullOrBlank() &&
                existingEntity.boundAccountId != normalizedAccount.accountId
            ) {
                return@withContext ActivationResult.Failure(
                    reason = "هذا الكود مربوط مسبقاً بحساب آخر ولا يمكن ربطه بحساب جديد.",
                    isConnectionError = false
                )
            }
        }

        val totalContacts = contactDao.getContactsCountSync()
        val existingUsed = existingEntity?.usedContacts ?: 0

        val api = resolveApiService()
            ?: return@withContext ActivationResult.Failure(
                reason = MSG_DB_NOT_CONFIGURED,
                isConnectionError = true
            )

        val existingHash = resolveEffectiveRecoveryHash(
            context = context,
            userId = snapshot.userId,
            profile = existingProfile,
            codeEntity = existingEntity
        )
        // Temporarily do not force generating a recovery secret when phone/account binding is disabled
        val preGeneratedSecret = if (requireAccountBinding && existingHash.isNullOrBlank()) {
            SubscriptionConstants.generateRecoverySecret()
        } else {
            null
        }
        val preparedRecoveryHash: String? = if (preGeneratedSecret != null) {
            SubscriptionConstants.hashRecoverySecret(preGeneratedSecret)
        } else {
            existingHash
        }
        val preparedAccountId = normalizedAccount?.accountId
            ?: existingProfile?.accountId?.takeIf {
                it.isNotBlank() && existingProfile.accountType != SubscriptionConstants.ACCOUNT_TYPE_PENDING
            }
        val preparedAccountType = normalizedAccount?.accountType
            ?: existingProfile?.accountType?.takeIf { it != SubscriptionConstants.ACCOUNT_TYPE_PENDING }

        val (authHeader, apiKeyHeader) = resolveAuthHeaders()
        val requestAccountFields = extractAccountRequestFields(
            rawAccountId = preparedAccountId,
            rawAccountType = preparedAccountType,
            recoverySecretHash = preparedRecoveryHash,
            accountStatus = SubscriptionConstants.ACCOUNT_STATUS_ACTIVE,
            restoreCount = existingProfile?.restoreCount ?: 0
        )
        val timing = computeSubscriptionTimingTelemetry(
            userId = snapshot.userId,
            activeCode = code,
            cachedCodeOverride = existingEntity,
            defaultZeroElapsedOnInit = true
        )
        return@withContext try {
            val response = api.activateCode(
                authorization = authHeader,
                apiKey = apiKeyHeader,
                request = SubscriptionActivateRequest(
                    code = code,
                    userId = snapshot.userId.ifBlank { "unknown" },
                    deviceId = UserIdentityManager.getImmutableDeviceId(snapshot),
                    androidId = snapshot.androidId.ifBlank { "unknown" },
                    installUuid = snapshot.installUuid.ifBlank { snapshot.userId },
                    publicIp = snapshot.publicIp.ifBlank { "0.0.0.0" },
                    localIp = snapshot.localIp.ifBlank { "0.0.0.0" },
                    locationInfo = snapshot.locationInfo.ifBlank { "unknown" },
                    deviceModel = snapshot.deviceModel.ifBlank { "Android" },
                    osVersion = snapshot.osVersion.ifBlank { "Android" },
                    networkType = snapshot.networkType.ifBlank { "unknown" },
                    savedContactsCount = totalContacts,
                    elapsedMinutes = timing.elapsedMinutes,
                    elapsedSeconds = timing.elapsedSeconds,
                    remainingMinutes = timing.remainingMinutes,
                    remainingSeconds = timing.remainingSeconds,
                    subscriptionStartedAt = timing.startedAt,
                    subscriptionExpiresAt = timing.expiresAt,
                    accountId = requestAccountFields.accountId,
                    boundAccountId = requestAccountFields.accountId,
                    accountType = requestAccountFields.accountType,
                    email = requestAccountFields.email,
                    phone = requestAccountFields.phone,
                    recoverySecretHash = preparedRecoveryHash,
                    accountStatus = SubscriptionConstants.ACCOUNT_STATUS_ACTIVE
                )
            )

            var resolvedBody: SubscriptionApiResponse? = null
            var resolvedErrorReason: String? = null
            var resolvedStatusCode: Int? = null
            var verifyAttempted = false

            if (response.isSuccessful) {
                val body = response.body()?.unwrapped()
                val accountPresenceError = validateServerAccountPresence(
                    body = body,
                    rawErrorBody = null,
                    httpCode = response.code(),
                    enteredAccount = normalizedAccount
                )
                val failureReason = accountPresenceError ?: validateApiStatusFlags(
                    body = body,
                    localUsed = existingUsed,
                    currentUserId = snapshot.userId,
                    enteredAccount = normalizedAccount
                )
                if (body != null && failureReason == null) {
                    resolvedBody = body
                } else {
                    resolvedErrorReason = failureReason
                    val serverBoundOther = body?.boundUserId?.trim()?.takeIf { it.isNotBlank() }
                        ?.let { it != snapshot.userId } == true
                    val isSuspended = body?.status.equals("suspended", ignoreCase = true) ||
                        body?.accountStatus.equals(SubscriptionConstants.ACCOUNT_STATUS_SUSPENDED, ignoreCase = true)
                    val isExplicitlyInactiveValidCode = body?.valid == true && !body.isActive
                    val isAccountRejected = accountPresenceError != null ||
                        body?.isAccountExplicitlyMissingInDb() == true
                    if (!serverBoundOther && !isSuspended && !isExplicitlyInactiveValidCode && !isAccountRejected) {
                        verifyAttempted = true
                        val verifyResp = try {
                            api.verifySession(
                                authorization = authHeader,
                                apiKey = apiKeyHeader,
                                request = SubscriptionVerifyRequest(
                                    code = code,
                                    userId = snapshot.userId,
                                    deviceId = UserIdentityManager.getImmutableDeviceId(snapshot),
                                    androidId = snapshot.androidId,
                                    publicIp = snapshot.publicIp,
                                    localIp = snapshot.localIp,
                                    deviceModel = snapshot.deviceModel,
                                    savedContactsCount = totalContacts,
                                    usedQuotaCount = existingUsed,
                                    deletedContactsCount = settingDao.getSetting(KEY_SUB_DELETED)?.value?.toIntOrNull() ?: 0,
                                    elapsedMinutes = timing.elapsedMinutes,
                                    elapsedSeconds = timing.elapsedSeconds,
                                    remainingMinutes = timing.remainingMinutes,
                                    remainingSeconds = timing.remainingSeconds,
                                    subscriptionStartedAt = timing.startedAt,
                                    subscriptionExpiresAt = timing.expiresAt,
                                    accountId = requestAccountFields.accountId,
                                    boundAccountId = requestAccountFields.accountId,
                                    accountType = requestAccountFields.accountType,
                                    email = requestAccountFields.email,
                                    phone = requestAccountFields.phone,
                                    recoverySecretHash = preparedRecoveryHash,
                                    accountStatus = SubscriptionConstants.ACCOUNT_STATUS_ACTIVE
                                )
                            )
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Throwable) {
                            null
                        }
                        val vErrStr = if (verifyResp != null && !verifyResp.isSuccessful) {
                            verifyResp.errorBody()?.string()
                        } else null
                        val vBody = if (verifyResp?.isSuccessful == true) verifyResp.body()?.unwrapped() else null
                        val vAccountErr = if (verifyResp != null) {
                            validateServerAccountPresence(vBody, vErrStr, verifyResp.code(), normalizedAccount)
                        } else null
                        if (vAccountErr != null) {
                            resolvedErrorReason = vAccountErr
                        } else if (vBody != null) {
                            val vFailure = validateApiStatusFlags(
                                body = vBody,
                                localUsed = existingUsed,
                                currentUserId = snapshot.userId,
                                enteredAccount = normalizedAccount
                            )
                            if (vFailure == null) {
                                resolvedBody = vBody
                            } else {
                                if ((!vBody.boundUserId.isNullOrBlank() && vBody.boundUserId != snapshot.userId) ||
                                    resolvedErrorReason.isNullOrBlank()
                                ) {
                                    resolvedErrorReason = vFailure
                                }
                                if (!vBody.boundUserId.isNullOrBlank() && vBody.boundUserId != snapshot.userId) {
                                    auditLogDao.insertLog(
                                        SubscriptionAuditLogEntity(
                                            codeEntered = code,
                                            userId = snapshot.userId,
                                            ipAddress = snapshot.publicIp,
                                            deviceModel = snapshot.deviceModel,
                                            status = AUDIT_STATUS_REJECTED_BOUND_OTHER_USER,
                                            message = "رفض الكود لأنه مرتبط بحساب آخر",
                                            accountId = existingProfile?.accountId ?: snapshot.userId,
                                            eventType = AUDIT_STATUS_REJECTED_BOUND_OTHER_USER
                                        )
                                    )
                                }
                            }
                        }
                    }
                    if (resolvedBody == null && serverBoundOther) {
                        auditLogDao.insertLog(
                            SubscriptionAuditLogEntity(
                                codeEntered = code,
                                userId = snapshot.userId,
                                ipAddress = snapshot.publicIp,
                                deviceModel = snapshot.deviceModel,
                                status = AUDIT_STATUS_REJECTED_BOUND_OTHER_USER,
                                message = "رفض الكود لأنه مرتبط بحساب آخر",
                                accountId = existingProfile?.accountId ?: snapshot.userId,
                                eventType = AUDIT_STATUS_REJECTED_BOUND_OTHER_USER
                            )
                        )
                    }
                }
            } else {
                resolvedStatusCode = response.code()
                val rawErrStr = response.errorBody()?.string()
                val accountPresenceError = validateServerAccountPresence(
                    body = null,
                    rawErrorBody = rawErrStr,
                    httpCode = resolvedStatusCode,
                    enteredAccount = normalizedAccount
                )
                val parsed = extractErrorMessage(rawErrStr)
                resolvedErrorReason = accountPresenceError ?: parsed
                if (accountPresenceError == null && response.code() in setOf(400, 403, 409, 422)) {
                    verifyAttempted = true
                    val verifyResp = try {
                        api.verifySession(
                            authorization = authHeader,
                            apiKey = apiKeyHeader,
                            request = SubscriptionVerifyRequest(
                                code = code,
                                userId = snapshot.userId,
                                deviceId = UserIdentityManager.getImmutableDeviceId(snapshot),
                                androidId = snapshot.androidId,
                                publicIp = snapshot.publicIp,
                                localIp = snapshot.localIp,
                                deviceModel = snapshot.deviceModel,
                                savedContactsCount = totalContacts,
                                usedQuotaCount = existingUsed,
                                deletedContactsCount = settingDao.getSetting(KEY_SUB_DELETED)?.value?.toIntOrNull() ?: 0,
                                elapsedMinutes = timing.elapsedMinutes,
                                elapsedSeconds = timing.elapsedSeconds,
                                remainingMinutes = timing.remainingMinutes,
                                remainingSeconds = timing.remainingSeconds,
                                subscriptionStartedAt = timing.startedAt,
                                subscriptionExpiresAt = timing.expiresAt,
                                accountId = requestAccountFields.accountId,
                                boundAccountId = requestAccountFields.accountId,
                                accountType = requestAccountFields.accountType,
                                email = requestAccountFields.email,
                                phone = requestAccountFields.phone,
                                recoverySecretHash = preparedRecoveryHash,
                                accountStatus = SubscriptionConstants.ACCOUNT_STATUS_ACTIVE
                            )
                        )
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Throwable) {
                        null
                    }
                    val vErrStr = if (verifyResp != null && !verifyResp.isSuccessful) {
                        verifyResp.errorBody()?.string()
                    } else null
                    val vBody = if (verifyResp?.isSuccessful == true) verifyResp.body()?.unwrapped() else null
                    val vAccountErr = if (verifyResp != null) {
                        validateServerAccountPresence(vBody, vErrStr, verifyResp.code(), normalizedAccount)
                    } else null
                    if (vAccountErr != null) {
                        resolvedErrorReason = vAccountErr
                    } else if (vBody != null) {
                        val vFailure = validateApiStatusFlags(
                            body = vBody,
                            localUsed = existingUsed,
                            currentUserId = snapshot.userId,
                            enteredAccount = normalizedAccount
                        )
                        if (vFailure == null) {
                            resolvedBody = vBody
                        } else {
                            if (!vBody.boundUserId.isNullOrBlank() && vBody.boundUserId != snapshot.userId) {
                                resolvedErrorReason = vFailure
                                auditLogDao.insertLog(
                                    SubscriptionAuditLogEntity(
                                        codeEntered = code,
                                        userId = snapshot.userId,
                                        ipAddress = snapshot.publicIp,
                                        deviceModel = snapshot.deviceModel,
                                        status = AUDIT_STATUS_REJECTED_BOUND_OTHER_USER,
                                        message = "رفض الكود لأنه مرتبط بحساب آخر",
                                        accountId = existingProfile?.accountId ?: snapshot.userId,
                                        eventType = AUDIT_STATUS_REJECTED_BOUND_OTHER_USER
                                    )
                                )
                            }
                        }
                    }
                }
            }

            if (resolvedBody != null) {
                val body = resolvedBody
                val now = timeProvider.wallClock()
                if (body.enforceIpLock == true) {
                    val metadataIp = (existingEntity?.boundIpAddress ?: body.boundIp)?.trim()?.takeIf { it.isNotBlank() }
                    if (metadataIp != null && snapshot.publicIp.isNotBlank() && metadataIp != snapshot.publicIp) {
                        auditLogDao.insertLog(
                            SubscriptionAuditLogEntity(
                                codeEntered = code,
                                userId = snapshot.userId,
                                ipAddress = snapshot.publicIp,
                                deviceModel = snapshot.deviceModel,
                                status = AUDIT_STATUS_IP_CHANGE_WARNING,
                                message = "تم قبول التفعيل بالاعتماد على الحساب المرتبط.",
                                timestamp = now,
                                accountId = normalizedAccount?.accountId ?: existingProfile?.accountId ?: snapshot.userId,
                                eventType = AUDIT_STATUS_IP_CHANGE_WARNING
                            )
                        )
                    }
                }

                val generatedSecret = preGeneratedSecret
                val finalRecoveryHash = preparedRecoveryHash
                val finalAccountId = normalizedAccount?.accountId
                    ?: existingProfile?.accountId?.takeIf {
                        it.isNotBlank() && existingProfile.accountType != SubscriptionConstants.ACCOUNT_TYPE_PENDING
                    }
                    ?: body.resolvedAccountId()
                    ?: existingProfile?.accountId?.takeIf { it.isNotBlank() }
                    ?: snapshot.userId
                val finalAccountType = normalizedAccount?.accountType
                    ?: existingProfile?.accountType?.takeIf { it != SubscriptionConstants.ACCOUNT_TYPE_PENDING }
                    ?: body.accountType?.takeIf { it.isNotBlank() }
                    ?: existingProfile?.accountType
                    ?: SubscriptionConstants.ACCOUNT_TYPE_PENDING

                settingDao.insertSetting(SettingEntity(KEY_LOCK_REASON, ""))
                val info = persistActiveSubscription(
                    fallbackCode = code,
                    body = body,
                    snapshot = snapshot,
                    existingUsed = existingUsed,
                    boundAccountId = finalAccountId,
                    accountType = finalAccountType,
                    recoverySecretHash = finalRecoveryHash,
                    context = context
                )

                val remainingMins = info.expiresAt?.let { ((it - now) / 60_000L).coerceAtLeast(0L) } ?: 0L
                val events = buildList {
                    add(
                        SubscriptionEvent.CodeActivated(
                            accountId = finalAccountId,
                            userId = snapshot.userId,
                            code = info.code,
                            ipAddress = snapshot.publicIp,
                            deviceModel = snapshot.deviceModel,
                            startedAt = info.activatedAt,
                            expiresAt = info.expiresAt,
                            remainingMinutes = remainingMins
                        )
                    )
                    if (existingHash.isNullOrBlank() ||
                        (existingProfile?.accountType == SubscriptionConstants.ACCOUNT_TYPE_PENDING && normalizedAccount != null)
                    ) {
                        add(
                            SubscriptionEvent.AccountCreated(
                                accountId = finalAccountId,
                                accountType = finalAccountType,
                                userId = snapshot.userId,
                                code = info.code,
                                ipAddress = snapshot.publicIp,
                                deviceModel = snapshot.deviceModel
                            )
                        )
                    }
                }
                recordManager.recordEventsInTransaction(
                    events = events,
                    nowMillis = now,
                    targetProfileUserId = snapshot.userId
                ) { prof ->
                    prof.copy(
                        accountId = finalAccountId,
                        accountType = finalAccountType,
                        recoverySecretHash = finalRecoveryHash,
                        accountStatus = SubscriptionConstants.ACCOUNT_STATUS_ACTIVE,
                        currentUserId = snapshot.userId,
                        activeCode = info.code,
                        subscriptionStartedAt = info.activatedAt,
                        subscriptionExpiresAt = info.expiresAt,
                        remainingMinutes = remainingMins,
                        suspendedAt = null,
                        lastSeenAt = maxOf(prof.lastSeenAt, now)
                    )
                }

                // Immediately persist email/phone, account_id, and recovery_secret_hash in user_device_profiles on the backend
                val syncAcctFields = extractAccountRequestFields(
                    rawAccountId = finalAccountId,
                    rawAccountType = finalAccountType,
                    recoverySecretHash = finalRecoveryHash,
                    accountStatus = SubscriptionConstants.ACCOUNT_STATUS_ACTIVE,
                    restoreCount = existingProfile?.restoreCount ?: 0
                )
                val syncedFreeState = getFreeAccessStateSync()
                val syncedTiming = computeSubscriptionTimingTelemetry(
                    userId = snapshot.userId,
                    activeCode = info.code,
                    nowMillis = now,
                    fallbackStartedAt = info.activatedAt,
                    fallbackExpiresAt = info.expiresAt,
                    defaultZeroElapsedOnInit = true
                )
                try {
                    val syncResp = api.connectAndSyncUser(
                        authorization = authHeader,
                        apiKey = apiKeyHeader,
                        request = SubscriptionConnectRequest(
                            userId = snapshot.userId.ifBlank { "unknown" },
                            deviceId = UserIdentityManager.getImmutableDeviceId(snapshot),
                            androidId = snapshot.androidId.ifBlank { "unknown" },
                            installUuid = snapshot.installUuid.ifBlank { snapshot.userId.ifBlank { "unknown" } },
                            publicIp = snapshot.publicIp.ifBlank { "0.0.0.0" },
                            localIp = snapshot.localIp.ifBlank { "0.0.0.0" },
                            locationInfo = snapshot.locationInfo.ifBlank { "unknown" },
                            deviceModel = snapshot.deviceModel.ifBlank { "Android" },
                            osVersion = snapshot.osVersion.ifBlank { "Android" },
                            networkType = snapshot.networkType.ifBlank { "unknown" },
                            savedContactsCount = totalContacts,
                            currentlySavedCount = totalContacts,
                            deletedContactsCount = syncedFreeState.deletedContacts,
                            freeContactsUsed = syncedFreeState.usedContacts,
                            freeContactsLimit = syncedFreeState.limit,
                            freeTierExhausted = syncedFreeState.isExhausted,
                            planType = "SUBSCRIBED",
                            activeCode = info.code,
                            elapsedMinutes = syncedTiming.elapsedMinutes,
                            elapsedSeconds = syncedTiming.elapsedSeconds,
                            remainingMinutes = syncedTiming.remainingMinutes,
                            remainingSeconds = syncedTiming.remainingSeconds,
                            subscriptionStartedAt = info.activatedAt,
                            subscriptionExpiresAt = info.expiresAt,
                            accountId = syncAcctFields.accountId ?: finalAccountId,
                            boundAccountId = syncAcctFields.accountId ?: finalAccountId,
                            accountType = syncAcctFields.accountType ?: finalAccountType,
                            email = syncAcctFields.email,
                            phone = syncAcctFields.phone,
                            recoverySecretHash = finalRecoveryHash,
                            accountStatus = SubscriptionConstants.ACCOUNT_STATUS_ACTIVE,
                            restoreCount = existingProfile?.restoreCount ?: 0
                        )
                    )
                    val syncConfirmed = isResponseConfirmingUpdate(syncResp)
                    var syncedInfo = info
                    if (syncConfirmed) {
                        val (dbStart, dbExp) = applyAuthoritativeServerDatesIfPresent(
                            userId = snapshot.userId,
                            activeCode = info.code,
                            body = syncResp.body()?.unwrapped(),
                            nowMillis = now
                        )
                        if (dbStart != null || dbExp != null) {
                            syncedInfo = info.copy(
                                activatedAt = dbStart ?: info.activatedAt,
                                expiresAt = dbExp ?: info.expiresAt
                            )
                        }
                    }
                    settingDao.insertSetting(
                        SettingEntity(KEY_PENDING_TELEMETRY_SYNC, if (syncConfirmed) "0" else "1")
                    )
                    if (syncConfirmed) {
                        gamalprojects.autosavecontactscrm.akramalahmadi.managers.AppPreferences
                            .setLastSubscriptionPlanRefreshAt(context, now)
                    }

                    // Best-effort call to new backend endpoint POST /api/mobile/subscriptions/{code}/use
                    try {
                        api.logCodeUsage(
                            authorization = authHeader,
                            apiKey = apiKeyHeader,
                            code = info.code,
                            request = gamalprojects.autosavecontactscrm.akramalahmadi.network.UsageLogRequest(
                                userId = snapshot.userId,
                                deviceId = UserIdentityManager.getImmutableDeviceId(snapshot),
                                ip = snapshot.publicIp.takeIf { it.isNotBlank() }
                            )
                        )
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Throwable) {
                    }

                    val msg = body.message.ifBlank {
                        if (verifyAttempted) "تم التحقق من اشتراكك السابق واستعادته على هذا الجهاز بنجاح."
                        else "تم التحقق من الخادم وتفعيل الاشتراك بنجاح."
                    }
                    return@withContext ActivationResult.Success(
                        info = syncedInfo.copy(
                            accountId = finalAccountId,
                            accountType = finalAccountType,
                            accountStatus = SubscriptionConstants.ACCOUNT_STATUS_ACTIVE
                        ),
                        snapshot = snapshot,
                        message = msg,
                        generatedRecoverySecret = generatedSecret,
                        accountId = finalAccountId,
                        accountType = finalAccountType
                    )
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) {
                    settingDao.insertSetting(SettingEntity(KEY_PENDING_TELEMETRY_SYNC, "1"))
                }

                val msg = body.message.ifBlank {
                    if (verifyAttempted) "تم التحقق من اشتراكك السابق واستعادته على هذا الجهاز بنجاح."
                    else "تم التحقق من الخادم وتفعيل الاشتراك بنجاح."
                }
                ActivationResult.Success(
                    info = info.copy(
                        accountId = finalAccountId,
                        accountType = finalAccountType,
                        accountStatus = SubscriptionConstants.ACCOUNT_STATUS_ACTIVE
                    ),
                    snapshot = snapshot,
                    message = msg,
                    generatedRecoverySecret = generatedSecret,
                    accountId = finalAccountId,
                    accountType = finalAccountType
                )
            } else if (resolvedStatusCode != null && resolvedStatusCode !in 400..499) {
                ActivationResult.Failure(reason = MSG_CONTACT_OWNER_OFFLINE, isConnectionError = true)
            } else {
                ActivationResult.Failure(
                    reason = resolvedErrorReason
                        ?: if (resolvedStatusCode != null) "كود الاشتراك غير صالح أو قيد المراجعة."
                        else "كود الاشتراك غير صحيح أو بانتظار المراجعة لدى الإدارة.",
                    isConnectionError = false
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            ActivationResult.Failure(reason = MSG_CONTACT_OWNER_OFFLINE, isConnectionError = true)
        }
    }

    /**
     * Phase 6: Restores an existing account using `RCV-XXXX-XXXX` secret.
     * - Invalid secret -> logs `RESTORE_FAILED`.
     * - Same device `currentUserId` -> logs `RESTORE_ALREADY_ACTIVE`.
     * - New device -> atomically records `RESTORE_SUCCESS` + `ACCOUNT_SUSPENDED`,
     *   switches `currentUserId`, suspends account pending admin WhatsApp verification,
     *   and returns the structured WhatsApp payload.
     */
    suspend fun restoreAccountBySecret(
        context: Context,
        rawSecret: String
    ): RestoreAccountResult = withContext(Dispatchers.IO) {
        val now = timeProvider.wallClock()
        val snapshot = UserIdentityManager.getCachedSnapshot(context, nowMillis = now)
        val normalizedSecret = SubscriptionConstants.normalizeRecoverySecret(rawSecret)
        if (normalizedSecret.isBlank()) {
            return@withContext RestoreAccountResult.Failed("يرجى إدخال رمز الاستعادة أولاً.")
        }

        val enteredHash = SubscriptionConstants.hashRecoverySecret(normalizedSecret)
        var matched = profileDao.findByRecoveryHash(enteredHash)
            ?: codeDao.findByRecoveryHash(enteredHash)?.let { linkedCode ->
                linkedCode.boundAccountId?.let { profileDao.findByAccountId(it) }
                    ?: linkedCode.boundUserId?.let { profileDao.getProfile(it) }
            }

        if (matched == null) {
            val api = resolveApiService()
            if (api != null) {
                try {
                    val (authH, keyH) = resolveAuthHeaders()
                    val lookupResp = api.connectAndSyncUser(
                        authorization = authH,
                        apiKey = keyH,
                        request = SubscriptionConnectRequest(
                            userId = snapshot.userId,
                            deviceId = UserIdentityManager.getImmutableDeviceId(snapshot),
                            androidId = snapshot.androidId,
                            installUuid = snapshot.installUuid,
                            publicIp = snapshot.publicIp,
                            localIp = snapshot.localIp,
                            locationInfo = snapshot.locationInfo,
                            deviceModel = snapshot.deviceModel,
                            osVersion = snapshot.osVersion,
                            networkType = snapshot.networkType,
                            recoverySecretHash = enteredHash
                        )
                    )
                    val srvBody = if (lookupResp.isSuccessful) lookupResp.body()?.unwrapped() else null
                    val hashConfirmed = srvBody?.resolvedRecoverySecretHash().equals(enteredHash, ignoreCase = true) ||
                        srvBody?.resolvedAccountExistsFlag() == true
                    val hasIdentity = srvBody?.resolvedAccountId()?.isNotBlank() == true ||
                        srvBody?.resolvedEmail()?.isNotBlank() == true ||
                        srvBody?.resolvedPhone()?.isNotBlank() == true ||
                        srvBody?.resolvedCode()?.isNotBlank() == true
                    if (srvBody != null && !srvBody.isAccountExplicitlyMissingInDb() && hashConfirmed && hasIdentity) {
                        val srvAcctId = srvBody.resolvedAccountId()
                            ?: srvBody.resolvedEmail()
                            ?: srvBody.resolvedPhone()
                            ?: snapshot.userId
                        val srvAcctType = srvBody.accountType?.takeIf {
                            it.isNotBlank() && it != SubscriptionConstants.ACCOUNT_TYPE_PENDING
                        } ?: SubscriptionConstants.parseAndNormalizeAccount(srvAcctId)?.accountType
                            ?: SubscriptionConstants.ACCOUNT_TYPE_PENDING
                        val srvOrigUserId = srvBody.boundUserId?.takeIf { it.isNotBlank() } ?: snapshot.userId
                        val srvExp = normalizeEpochMillis(srvBody.resolvedExpiresAt())
                            ?: srvBody.resolvedRemainingMillis()?.let { now + it }
                        val srvStart = deriveServerStartedAt(srvBody, srvExp, now)
                        val srvRemMins = srvExp?.let { ((it - now) / 60_000L).coerceAtLeast(0L) } ?: 0L
                        val srvCode = srvBody.resolvedCode().uppercase().takeIf { it.isNotBlank() }
                        val materialized = UserDeviceProfileEntity(
                            userId = srvOrigUserId,
                            androidId = snapshot.androidId,
                            installUuid = snapshot.installUuid,
                            deviceModel = snapshot.deviceModel,
                            osVersion = snapshot.osVersion,
                            activeCode = srvCode,
                            firstSeenAt = now,
                            lastSeenAt = now,
                            accountId = srvAcctId,
                            accountType = srvAcctType,
                            recoverySecretHash = enteredHash,
                            accountStatus = srvBody.accountStatus?.takeIf { it.isNotBlank() }
                                ?: SubscriptionConstants.ACCOUNT_STATUS_ACTIVE,
                            currentUserId = srvOrigUserId,
                            subscriptionStartedAt = srvStart,
                            subscriptionExpiresAt = srvExp,
                            remainingMinutes = srvRemMins
                        )
                        profileDao.upsertProfile(materialized)
                        matched = materialized
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) {
                }
            }
        }

        if (matched == null) {
            recordManager.recordEvent(
                event = SubscriptionEvent.RestoreFailed(
                    accountId = snapshot.userId,
                    userId = snapshot.userId,
                    ipAddress = snapshot.publicIp,
                    deviceModel = snapshot.deviceModel,
                    reason = "رمز الاستعادة غير صحيح"
                ),
                nowMillis = now
            )
            return@withContext RestoreAccountResult.Failed("رمز غير صحيح")
        }

        val oldUserId = matched.currentUserId.ifBlank { matched.userId }
        val accountId = matched.accountId ?: matched.userId
        val activeCode = matched.activeCode.orEmpty()
        SecureRecoveryStore.saveRecoveryHash(context, snapshot.userId, accountId, matched.recoverySecretHash ?: enteredHash)
        val remainingMins = matched.subscriptionExpiresAt?.let {
            ((it - now) / 60_000L).coerceAtLeast(0L)
        } ?: matched.remainingMinutes.coerceAtLeast(0L)

        if (oldUserId == snapshot.userId) {
            if (matched.accountStatus == SubscriptionConstants.ACCOUNT_STATUS_SUSPENDED) {
                val waMsg = SubscriptionConstants.buildWhatsAppMessage(
                    accountId = accountId,
                    accountType = matched.accountType,
                    oldUserId = oldUserId,
                    newUserId = snapshot.userId,
                    deviceModel = snapshot.deviceModel,
                    requestedAtMillis = matched.restoreRequestedAt ?: now,
                    remainingMinutes = remainingMins
                )
                return@withContext RestoreAccountResult.AlreadyActive(
                    message = "حسابك قيد المراجعة على هذا الجهاز. أرسل رسالة التأكيد عبر واتساب لإعادة التفعيل.",
                    isSuspended = true,
                    whatsappMessage = waMsg
                )
            }
            recordManager.recordEvent(
                event = SubscriptionEvent.RestoreAlreadyActive(
                    accountId = accountId,
                    userId = snapshot.userId,
                    code = activeCode,
                    ipAddress = snapshot.publicIp,
                    deviceModel = snapshot.deviceModel
                ),
                nowMillis = now
            )
            return@withContext RestoreAccountResult.AlreadyActive("حسابك سليم ومفعّل على هذا الجهاز.")
        }

        val nextRestoreCount = matched.restoreCount + 1
        val events = listOf(
            SubscriptionEvent.RestoreSuccess(
                accountId = accountId,
                userId = snapshot.userId,
                previousUserId = oldUserId,
                code = activeCode,
                ipAddress = snapshot.publicIp,
                deviceModel = snapshot.deviceModel,
                restoreCount = nextRestoreCount,
                remainingMinutes = remainingMins
            ),
            SubscriptionEvent.AccountSuspended(
                accountId = accountId,
                userId = snapshot.userId,
                code = activeCode,
                ipAddress = snapshot.publicIp,
                deviceModel = snapshot.deviceModel,
                reason = "إيقاف مؤقت تلقائي عند استعادة الحساب من جهاز آخر"
            )
        )

        recordManager.recordEventsInTransaction(
            events = events,
            nowMillis = now,
            targetProfileUserId = matched.userId
        ) { prof ->
            prof.copy(
                currentUserId = snapshot.userId,
                accountStatus = SubscriptionConstants.ACCOUNT_STATUS_SUSPENDED,
                restoreCount = nextRestoreCount,
                lastRestoredAt = now,
                suspendedAt = now,
                restoreRequestedAt = now,
                remainingMinutes = remainingMins,
                deviceModel = snapshot.deviceModel,
                osVersion = snapshot.osVersion,
                lastSeenAt = maxOf(prof.lastSeenAt, now)
            )
        }

        if (activeCode.isNotBlank()) {
            codeDao.getCode(activeCode)?.let { codeEntity ->
                codeDao.upsertCode(
                    codeEntity.copy(
                        boundUserId = snapshot.userId,
                        boundAndroidId = snapshot.androidId,
                        boundDeviceModel = snapshot.deviceModel,
                        boundAccountId = accountId,
                        recoverySecretHash = matched.recoverySecretHash
                    )
                )
            }
        }

        settingDao.insertSetting(SettingEntity(KEY_ACTIVE_CODE, ""))
        settingDao.insertSetting(SettingEntity(KEY_SUBSCRIPTION_LOCKED, "1"))
        settingDao.insertSetting(SettingEntity(KEY_LOCK_REASON, MSG_ACCOUNT_SUSPENDED))

        val whatsappMessage = SubscriptionConstants.buildWhatsAppMessage(
            accountId = accountId,
            accountType = matched.accountType,
            oldUserId = oldUserId,
            newUserId = snapshot.userId,
            deviceModel = snapshot.deviceModel,
            requestedAtMillis = now,
            remainingMinutes = remainingMins
        )

        RestoreAccountResult.SuspendedPendingVerification(
            accountId = accountId,
            accountType = matched.accountType,
            oldUserId = oldUserId,
            newUserId = snapshot.userId,
            deviceModel = snapshot.deviceModel,
            remainingMinutes = remainingMins,
            requestedAt = now,
            whatsappMessage = whatsappMessage,
            restoreCount = nextRestoreCount
        )
    }

    /**
     * Phase 7: Administrative reactivation after confirming account recovery.
     * Restores `accountStatus = "active"` and clears `suspendedAt = null` while logging `ACCOUNT_REACTIVATED`.
     * New device (`currentUserId`) regains access; old device remains locked because `currentUserId` changed.
     */
    suspend fun reactivateAccount(
        context: Context,
        accountIdOrUserId: String? = null,
        reactivatedBy: String = "ADMIN"
    ): ReactivationResult = withContext(Dispatchers.IO) {
        val now = timeProvider.wallClock()
        val snapshot = UserIdentityManager.getCachedSnapshot(context, nowMillis = now)
        val lookupKey = accountIdOrUserId?.trim()?.takeIf { it.isNotBlank() } ?: snapshot.userId

        val target = profileDao.findByAccountId(lookupKey)
            ?: profileDao.findByCurrentUserId(lookupKey)
            ?: profileDao.getProfile(lookupKey)
            ?: return@withContext ReactivationResult.Failed("لم يتم العثور على الحساب المطلوب إعادة تفعيله.")

        val remainingMins = target.subscriptionExpiresAt?.let {
            ((it - now) / 60_000L).coerceAtLeast(0L)
        } ?: target.remainingMinutes

        val activeCode = target.activeCode.orEmpty()
        recordManager.recordEvent(
            event = SubscriptionEvent.AccountReactivated(
                accountId = target.accountId ?: target.userId,
                userId = target.currentUserId.ifBlank { target.userId },
                code = activeCode,
                ipAddress = snapshot.publicIp,
                deviceModel = target.deviceModel,
                reactivatedBy = reactivatedBy
            ),
            nowMillis = now,
            targetProfileUserId = target.userId
        ) { prof ->
            prof.copy(
                accountStatus = SubscriptionConstants.ACCOUNT_STATUS_ACTIVE,
                suspendedAt = null,
                remainingMinutes = remainingMins,
                lastSeenAt = maxOf(prof.lastSeenAt, now)
            )
        }

        if (activeCode.isNotBlank()) {
            codeDao.getCode(activeCode)?.let { codeEntity ->
                codeDao.upsertCode(
                    codeEntity.copy(
                        isActive = true,
                        boundUserId = target.currentUserId.ifBlank { target.userId },
                        boundAccountId = target.accountId ?: codeEntity.boundAccountId
                    )
                )
            }
            if (target.currentUserId.ifBlank { target.userId } == snapshot.userId) {
                settingDao.insertSetting(SettingEntity(KEY_ACTIVE_CODE, activeCode))
            }
        }
        settingDao.insertSetting(SettingEntity(KEY_SUBSCRIPTION_LOCKED, "0"))
        settingDao.insertSetting(SettingEntity(KEY_LOCK_REASON, ""))

        val updatedProfile = profileDao.getProfile(target.userId) ?: target
        ReactivationResult.Success(
            profile = updatedProfile,
            message = "تمت إعادة تفعيل الحساب بنجاح."
        )
    }

    /**
     * Phase 9: Completes mandatory identity binding for existing upgraded users (`accountType == "pending"`).
     * Updates `accountId` + `accountType`, generates recovery secret (`RCV-XXXX-XXXX`), stores salted hash,
     * and logs `ACCOUNT_CREATED`.
     */
    suspend fun completeExistingUserMigration(
        context: Context,
        rawAccountInput: String
    ): MigrationBindingResult = withContext(Dispatchers.IO) {
        val parsed = SubscriptionConstants.parseAndNormalizeAccount(rawAccountInput)
            ?: return@withContext MigrationBindingResult.Failed("يرجى إدخال رقم جوال صحيح.")

        val snapshot = UserIdentityManager.fetchPublicNetworkInfo(context, db, nowMillis = timeProvider.wallClock())
        upsertUserProfile(snapshot, activeCode = null)
        val profile = profileDao.findByCurrentOrOriginalUserId(snapshot.userId)
            ?: return@withContext MigrationBindingResult.Failed("تعذر تحديد ملف الجهاز الحالي.")

        val existingOwner = profileDao.findByAccountId(parsed.accountId)
        if (existingOwner != null && existingOwner.userId != profile.userId && existingOwner.currentUserId != snapshot.userId) {
            return@withContext MigrationBindingResult.Failed("رقم الجوال هذا مرتبط بحساب آخر.")
        }

        val now = timeProvider.wallClock()
        val activeCodeKey = profile.activeCode?.takeIf { it.isNotBlank() }
            ?: settingDao.getSetting(KEY_ACTIVE_CODE)?.value?.trim()?.uppercase()

        val existingHash = resolveEffectiveRecoveryHash(
            context = context,
            userId = snapshot.userId,
            profile = profile
        )
        val secret = if (existingHash.isNullOrBlank()) {
            SubscriptionConstants.generateRecoverySecret()
        } else {
            null
        }
        val secretHash = existingHash ?: SubscriptionConstants.hashRecoverySecret(secret!!)

        val api = resolveApiService()
            ?: return@withContext MigrationBindingResult.Failed(MSG_REQUIRE_ONLINE_TO_VERIFY_ACCOUNT)

        val totalContacts = contactDao.getContactsCountSync()
        val freeState = getFreeAccessStateSync()
        val (authHeader, apiKeyHeader) = resolveAuthHeaders()
        val acctFields = extractAccountRequestFields(
            rawAccountId = parsed.accountId,
            rawAccountType = parsed.accountType,
            recoverySecretHash = secretHash,
            accountStatus = profile.accountStatus,
            restoreCount = profile.restoreCount
        )
        when (
            val duplicateCheck = checkRemoteAccountDuplicate(
                api = api,
                authHeader = authHeader,
                apiKeyHeader = apiKeyHeader,
                email = acctFields.email,
                phone = acctFields.phone ?: parsed.accountId,
                snapshot = snapshot,
                localUserIds = setOf(snapshot.userId, profile.userId, profile.currentUserId)
            )
        ) {
            is RemoteDuplicateCheckResult.Duplicate -> {
                return@withContext MigrationBindingResult.AccountAlreadyExists(
                    reason = duplicateCheck.reason,
                    accountId = parsed.accountId,
                    recoveryData = duplicateCheck.recoveryData
                )
            }
            RemoteDuplicateCheckResult.NetworkUnavailable -> {
                return@withContext MigrationBindingResult.Failed(MSG_REQUIRE_ONLINE_TO_VERIFY_ACCOUNT)
            }
            RemoteDuplicateCheckResult.NotDuplicate -> Unit
        }
        val timing = computeSubscriptionTimingTelemetry(
            userId = snapshot.userId,
            activeCode = activeCodeKey,
            nowMillis = now,
            defaultZeroElapsedOnInit = !activeCodeKey.isNullOrBlank()
        )
        try {
            val resp = api.connectAndSyncUser(
                authorization = authHeader,
                apiKey = apiKeyHeader,
                request = SubscriptionConnectRequest(
                    userId = snapshot.userId,
                    deviceId = UserIdentityManager.getImmutableDeviceId(snapshot),
                    androidId = snapshot.androidId,
                    installUuid = snapshot.installUuid,
                    publicIp = snapshot.publicIp,
                    localIp = snapshot.localIp,
                    locationInfo = snapshot.locationInfo,
                    deviceModel = snapshot.deviceModel,
                    osVersion = snapshot.osVersion,
                    networkType = snapshot.networkType,
                    savedContactsCount = totalContacts,
                    currentlySavedCount = totalContacts,
                    deletedContactsCount = freeState.deletedContacts,
                    freeContactsUsed = freeState.usedContacts,
                    freeContactsLimit = freeState.limit,
                    freeTierExhausted = freeState.isExhausted,
                    planType = if (!activeCodeKey.isNullOrBlank()) "SUBSCRIBED" else if (freeState.isExhausted) "FREE_EXHAUSTED" else "FREE",
                    activeCode = activeCodeKey,
                    elapsedMinutes = timing.elapsedMinutes,
                    elapsedSeconds = timing.elapsedSeconds,
                    remainingMinutes = timing.remainingMinutes,
                    remainingSeconds = timing.remainingSeconds,
                    subscriptionStartedAt = timing.startedAt,
                    subscriptionExpiresAt = timing.expiresAt,
                    accountId = acctFields.accountId,
                    boundAccountId = acctFields.accountId,
                    accountType = acctFields.accountType,
                    email = acctFields.email,
                    phone = acctFields.phone,
                    recoverySecretHash = secretHash,
                    accountStatus = profile.accountStatus,
                    restoreCount = profile.restoreCount
                )
            )
            val errStr = if (!resp.isSuccessful) resp.errorBody()?.string() else null
            val body = if (resp.isSuccessful) resp.body()?.unwrapped() else null
            val accountErr = validateServerAccountPresence(body, errStr, resp.code(), parsed)
            if (accountErr != null) {
                return@withContext MigrationBindingResult.Failed(accountErr)
            }
            if (!resp.isSuccessful) {
                val serverMsg = extractErrorMessage(errStr)
                return@withContext MigrationBindingResult.Failed(
                    serverMsg ?: MSG_ACCOUNT_NOT_IN_DATABASE
                )
            }
            if (body == null) {
                return@withContext MigrationBindingResult.Failed("تعذر التحقق من حفظ رقم الجوال في قاعدة البيانات.")
            }
            if (body.detectExistingAccountConflict(
                    enteredAccountId = parsed.accountId,
                    enteredAccountType = parsed.accountType,
                    localUserIds = setOf(snapshot.userId, profile.userId, profile.currentUserId),
                    localRecoverySecretHash = secretHash,
                    treatAccountExistsFlagAsConflict = false
                )
            ) {
                return@withContext MigrationBindingResult.AccountAlreadyExists(
                    reason = body.resolvedErrorMessage().ifBlank { MSG_ACCOUNT_ALREADY_EXISTS },
                    accountId = parsed.accountId
                )
            }
            val serverConfirmed = body.success == true ||
                body.ok == true ||
                body.valid ||
                body.isSubscribed ||
                body.isActive ||
                body.isServerConfirmingEnteredAccount(parsed.accountId, parsed.accountType)
            if (body.isAccountExplicitlyMissingInDb() ||
                body.success == false ||
                body.ok == false ||
                !serverConfirmed
            ) {
                return@withContext MigrationBindingResult.Failed(
                    body.resolvedErrorMessage().ifBlank { MSG_ACCOUNT_NOT_IN_DATABASE }
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            return@withContext MigrationBindingResult.Failed(
                "تعذر حفظ رقم الجوال في قاعدة البيانات. يرجى التحقق من الاتصال بالإنترنت والمحاولة مجدداً."
            )
        }

        SecureRecoveryStore.saveRecoveryHash(context, snapshot.userId, parsed.accountId, secretHash)

        recordManager.recordEvent(
            event = SubscriptionEvent.AccountCreated(
                accountId = parsed.accountId,
                accountType = parsed.accountType,
                userId = snapshot.userId,
                code = profile.activeCode.orEmpty(),
                ipAddress = snapshot.publicIp,
                deviceModel = snapshot.deviceModel,
                message = "تم تأمين الاشتراك القديم وربطه بحساب المستخدم"
            ),
            nowMillis = now,
            targetProfileUserId = profile.userId
        ) { existing ->
            existing.copy(
                accountId = parsed.accountId,
                accountType = parsed.accountType,
                recoverySecretHash = secretHash,
                lastSeenAt = maxOf(existing.lastSeenAt, now)
            )
        }

        if (!activeCodeKey.isNullOrBlank()) {
            codeDao.getCode(activeCodeKey)?.let { codeEntity ->
                codeDao.upsertCode(
                    codeEntity.copy(
                        boundAccountId = parsed.accountId,
                        recoverySecretHash = secretHash
                    )
                )
            }
        }

        AppPreferences.setBoundRecoveryContact(context, parsed.accountId, parsed.accountType)

        MigrationBindingResult.Success(
            accountId = parsed.accountId,
            accountType = parsed.accountType,
            generatedRecoverySecret = secret
        )
    }

    private sealed class RemoteDuplicateCheckResult {
        data object NotDuplicate : RemoteDuplicateCheckResult()
        data class Duplicate(
            val reason: String,
            val recoveryData: RecoverIdentityResponse?
        ) : RemoteDuplicateCheckResult()
        data object NetworkUnavailable : RemoteDuplicateCheckResult()
    }

    private suspend fun checkRemoteAccountDuplicate(
        api: SubscriptionApiService,
        authHeader: String?,
        apiKeyHeader: String?,
        email: String?,
        phone: String?,
        snapshot: UserNetworkSnapshot,
        localUserIds: Set<String>
    ): RemoteDuplicateCheckResult {
        return try {
            val resp = api.recoverIdentity(
                authorization = authHeader,
                apiKey = apiKeyHeader,
                request = RecoverIdentityRequest(
                    email = email?.trim()?.lowercase()?.takeIf { it.isNotBlank() },
                    phone = phone?.trim()?.takeIf { it.isNotBlank() },
                    currentUserId = snapshot.userId,
                    androidId = snapshot.androidId,
                    installUuid = snapshot.installUuid,
                    deviceModel = snapshot.deviceModel,
                    osVersion = snapshot.osVersion,
                    publicIp = snapshot.publicIp.takeIf { it.isNotBlank() },
                    localIp = snapshot.localIp,
                    networkType = snapshot.networkType
                )
            )
            when {
                resp.isSuccessful -> {
                    val body = resp.body() ?: return RemoteDuplicateCheckResult.NotDuplicate
                    if (!body.found) {
                        return RemoteDuplicateCheckResult.NotDuplicate
                    }
                    val remoteOldUserId = body.oldUserId?.trim().orEmpty()
                    val belongsToCurrentDevice = (remoteOldUserId.isNotBlank() && remoteOldUserId in localUserIds) ||
                        body.message.contains("مرتبط بالحساب بالفعل") ||
                        body.message.contains("لا حاجة للاستعادة")
                    if (belongsToCurrentDevice) {
                        RemoteDuplicateCheckResult.NotDuplicate
                    } else {
                        RemoteDuplicateCheckResult.Duplicate(
                            reason = MSG_ACCOUNT_ALREADY_EXISTS,
                            recoveryData = body
                        )
                    }
                }
                resp.code() == 409 -> {
                    val errStr = resp.errorBody()?.string()
                    RemoteDuplicateCheckResult.Duplicate(
                        reason = extractErrorMessage(errStr) ?: MSG_ACCOUNT_ALREADY_EXISTS,
                        recoveryData = null
                    )
                }
                resp.code() == 404 || resp.code() == 405 -> {
                    // Fallback to connectAndSyncUser if deployment returns 404 for unknown phone or omits route.
                    RemoteDuplicateCheckResult.NotDuplicate
                }
                resp.code() in listOf(400, 403, 422) -> {
                    val errStr = resp.errorBody()?.string()
                    val parsedErr = SubscriptionApiResponse.parseErrorPayload(errStr)
                    if (parsedErr?.isExplicitConflictResponse() == true ||
                        parsedErr?.resolvedAccountExistsFlag() == true
                    ) {
                        RemoteDuplicateCheckResult.Duplicate(
                            reason = extractErrorMessage(errStr) ?: MSG_ACCOUNT_ALREADY_EXISTS,
                            recoveryData = null
                        )
                    } else {
                        RemoteDuplicateCheckResult.NotDuplicate
                    }
                }
                else -> RemoteDuplicateCheckResult.NetworkUnavailable
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            RemoteDuplicateCheckResult.NetworkUnavailable
        }
    }

    suspend fun syncBoundAccountPrefFromProfile(context: Context): String? = withContext(Dispatchers.IO) {
        val existingPref = AppPreferences.getBoundRecoveryContact(context)
        if (existingPref != null) return@withContext existingPref
        val snapshot = UserIdentityManager.getCachedSnapshot(context, nowMillis = timeProvider.wallClock())
        val prof = profileDao.findByCurrentOrOriginalUserId(snapshot.userId)
            ?: profileDao.getProfile(snapshot.userId)
        val profAccount = prof?.accountId?.takeIf {
            SubscriptionConstants.isValidBoundAccountId(it, prof.accountType)
        }
        if (profAccount != null) {
            return@withContext AppPreferences.setBoundRecoveryContact(context, profAccount, prof.accountType)
        }
        null
    }

    /**
     * Binds an email or mobile number (with mandatory country calling code) locally for account security
     * and recovery, generates a recovery secret if not already present, and syncs to the backend if reachable.
     * Once saved, the bound contact cannot be modified from this path.
     */
    suspend fun bindStartupRecoveryAccount(
        context: Context,
        isEmailMode: Boolean,
        emailInput: String,
        countryCodeInput: String,
        phoneInput: String
    ): StartupAccountBindingResult = withContext(Dispatchers.IO) {
        val alreadyBoundPref = AppPreferences.getBoundRecoveryContact(context)
        if (alreadyBoundPref != null) {
            return@withContext StartupAccountBindingResult.Failed(
                "تم حفظ رقم الجوال مسبقاً ولا يمكن تعديله."
            )
        }

        val parsed = SubscriptionConstants.parseRecoveryContactWithCountryCode(
            isEmailMode = isEmailMode,
            emailInput = emailInput,
            countryCodeInput = countryCodeInput,
            phoneInput = phoneInput
        ) ?: return@withContext StartupAccountBindingResult.Failed(
            "يرجى إدخال مفتاح الدولة ورقم جوال صحيح."
        )

        val now = timeProvider.wallClock()
        val snapshot = UserIdentityManager.fetchPublicNetworkInfo(context, db, nowMillis = now)
        upsertUserProfile(snapshot, activeCode = null)
        val profile = profileDao.findByCurrentOrOriginalUserId(snapshot.userId)
            ?: profileDao.getProfile(snapshot.userId)
            ?: return@withContext StartupAccountBindingResult.Failed("تعذر تحديد ملف الجهاز الحالي.")

        if (SubscriptionConstants.isValidBoundAccountId(profile.accountId, profile.accountType)) {
            val saved = AppPreferences.setBoundRecoveryContact(context, profile.accountId, profile.accountType)
            if (saved != null) {
                return@withContext StartupAccountBindingResult.Failed(
                    "تم حفظ رقم الجوال مسبقاً ولا يمكن تعديله."
                )
            }
        }

        val existingOwner = profileDao.findByAccountId(parsed.accountId)
        if (existingOwner != null &&
            existingOwner.userId != profile.userId &&
            existingOwner.currentUserId != snapshot.userId
        ) {
            return@withContext StartupAccountBindingResult.AccountAlreadyExists(
                reason = MSG_ACCOUNT_ALREADY_EXISTS,
                accountId = parsed.accountId
            )
        }

        val activeCodeKey = profile.activeCode?.takeIf { it.isNotBlank() }
            ?: settingDao.getSetting(KEY_ACTIVE_CODE)?.value?.trim()?.uppercase()
        val existingHash = resolveEffectiveRecoveryHash(
            context = context,
            userId = snapshot.userId,
            profile = profile
        )
        val generatedSecret = if (existingHash.isNullOrBlank()) {
            SubscriptionConstants.generateRecoverySecret()
        } else {
            null
        }
        val effectiveHash = existingHash ?: SubscriptionConstants.hashRecoverySecret(generatedSecret!!)

        val api = resolveApiService()
            ?: return@withContext StartupAccountBindingResult.DeferredOffline(
                reason = MSG_OFFLINE_DEFERRED_ENTRY,
                accountId = parsed.accountId
            )

        val totalContacts = contactDao.getContactsCountSync()
        val freeState = getFreeAccessStateSync()
        val (authHeader, apiKeyHeader) = resolveAuthHeaders()
        val acctFields = extractAccountRequestFields(
            rawAccountId = parsed.accountId,
            rawAccountType = parsed.accountType,
            recoverySecretHash = effectiveHash,
            accountStatus = profile.accountStatus,
            restoreCount = profile.restoreCount
        )
        when (
            val duplicateCheck = checkRemoteAccountDuplicate(
                api = api,
                authHeader = authHeader,
                apiKeyHeader = apiKeyHeader,
                email = acctFields.email,
                phone = acctFields.phone ?: parsed.accountId,
                snapshot = snapshot,
                localUserIds = setOf(snapshot.userId, profile.userId, profile.currentUserId)
            )
        ) {
            is RemoteDuplicateCheckResult.Duplicate -> {
                return@withContext StartupAccountBindingResult.AccountAlreadyExists(
                    reason = duplicateCheck.reason,
                    accountId = parsed.accountId,
                    recoveryData = duplicateCheck.recoveryData
                )
            }
            RemoteDuplicateCheckResult.NetworkUnavailable -> {
                return@withContext StartupAccountBindingResult.DeferredOffline(
                    reason = MSG_OFFLINE_DEFERRED_ENTRY,
                    accountId = parsed.accountId
                )
            }
            RemoteDuplicateCheckResult.NotDuplicate -> Unit
        }
        val timing = computeSubscriptionTimingTelemetry(
            userId = snapshot.userId,
            activeCode = activeCodeKey,
            nowMillis = now,
            defaultZeroElapsedOnInit = !activeCodeKey.isNullOrBlank()
        )
        val syncedToServer = try {
            val resp = api.connectAndSyncUser(
                authorization = authHeader,
                apiKey = apiKeyHeader,
                request = SubscriptionConnectRequest(
                    userId = snapshot.userId,
                    deviceId = UserIdentityManager.getImmutableDeviceId(snapshot),
                    androidId = snapshot.androidId,
                    installUuid = snapshot.installUuid,
                    publicIp = snapshot.publicIp,
                    localIp = snapshot.localIp,
                    locationInfo = snapshot.locationInfo,
                    deviceModel = snapshot.deviceModel,
                    osVersion = snapshot.osVersion,
                    networkType = snapshot.networkType,
                    savedContactsCount = totalContacts,
                    currentlySavedCount = totalContacts,
                    deletedContactsCount = freeState.deletedContacts,
                    freeContactsUsed = freeState.usedContacts,
                    freeContactsLimit = freeState.limit,
                    freeTierExhausted = freeState.isExhausted,
                    planType = if (!activeCodeKey.isNullOrBlank()) "SUBSCRIBED" else if (freeState.isExhausted) "FREE_EXHAUSTED" else "FREE",
                    activeCode = activeCodeKey,
                    elapsedMinutes = timing.elapsedMinutes,
                    elapsedSeconds = timing.elapsedSeconds,
                    remainingMinutes = timing.remainingMinutes,
                    remainingSeconds = timing.remainingSeconds,
                    subscriptionStartedAt = timing.startedAt,
                    subscriptionExpiresAt = timing.expiresAt,
                    accountId = acctFields.accountId,
                    boundAccountId = acctFields.accountId,
                    accountType = acctFields.accountType,
                    email = acctFields.email,
                    phone = acctFields.phone,
                    recoverySecretHash = effectiveHash,
                    accountStatus = profile.accountStatus,
                    restoreCount = profile.restoreCount
                )
            )
            if (resp.isSuccessful) {
                val body = resp.body()?.unwrapped()
                    ?: return@withContext StartupAccountBindingResult.DeferredOffline(
                        reason = MSG_OFFLINE_DEFERRED_ENTRY,
                        accountId = parsed.accountId
                    )
                if (body.detectExistingAccountConflict(
                        enteredAccountId = parsed.accountId,
                        enteredAccountType = parsed.accountType,
                        localUserIds = setOf(snapshot.userId, profile.userId, profile.currentUserId),
                        localRecoverySecretHash = effectiveHash,
                        treatAccountExistsFlagAsConflict = true
                    )
                ) {
                    return@withContext StartupAccountBindingResult.AccountAlreadyExists(
                        reason = body.resolvedErrorMessage().ifBlank { MSG_ACCOUNT_ALREADY_EXISTS },
                        accountId = parsed.accountId
                    )
                }
                if (body.isAccountExplicitlyMissingInDb()) {
                    val errMsg = body.resolvedErrorMessage().ifBlank { MSG_ACCOUNT_NOT_IN_DATABASE }
                    return@withContext StartupAccountBindingResult.Failed(errMsg)
                }
                if (body.success == false || body.ok == false) {
                    val errMsg = body.resolvedErrorMessage().ifBlank {
                        "تعذر ربط رقم الجوال بالحساب."
                    }
                    return@withContext StartupAccountBindingResult.Failed(errMsg)
                }
                val serverConfirmed = body.success == true ||
                    body.ok == true ||
                    body.valid ||
                    body.isSubscribed ||
                    body.isActive ||
                    body.isServerConfirmingEnteredAccount(parsed.accountId, parsed.accountType)
                if (!serverConfirmed) {
                    return@withContext StartupAccountBindingResult.Failed(
                        body.resolvedErrorMessage().ifBlank { MSG_REQUIRE_ONLINE_TO_VERIFY_ACCOUNT }
                    )
                }
                settingDao.insertSetting(SettingEntity(KEY_PENDING_TELEMETRY_SYNC, "0"))
                true
            } else if (resp.code() == 409) {
                val errStr = resp.errorBody()?.string()
                val serverMsg = extractErrorMessage(errStr) ?: MSG_ACCOUNT_ALREADY_EXISTS
                return@withContext StartupAccountBindingResult.AccountAlreadyExists(
                    reason = serverMsg,
                    accountId = parsed.accountId
                )
            } else if (resp.code() in listOf(400, 403, 422)) {
                val errStr = resp.errorBody()?.string()
                val parsedErr = SubscriptionApiResponse.parseErrorPayload(errStr)
                val serverMsg = extractErrorMessage(errStr)
                    ?: "رقم الجوال هذا غير مقبول أو مرتبط بحساب آخر."
                if (parsedErr?.isExplicitConflictResponse() == true ||
                    parsedErr?.resolvedAccountExistsFlag() == true
                ) {
                    return@withContext StartupAccountBindingResult.AccountAlreadyExists(
                        reason = serverMsg,
                        accountId = parsed.accountId
                    )
                }
                return@withContext StartupAccountBindingResult.Failed(serverMsg)
            } else {
                return@withContext StartupAccountBindingResult.DeferredOffline(
                    reason = MSG_OFFLINE_DEFERRED_ENTRY,
                    accountId = parsed.accountId
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            return@withContext StartupAccountBindingResult.DeferredOffline(
                reason = MSG_OFFLINE_DEFERRED_ENTRY,
                accountId = parsed.accountId
            )
        }

        AppPreferences.setBoundRecoveryContact(context, parsed.accountId, parsed.accountType)
        SecureRecoveryStore.saveRecoveryHash(context, snapshot.userId, parsed.accountId, effectiveHash)

        recordManager.recordEvent(
            event = SubscriptionEvent.AccountCreated(
                accountId = parsed.accountId,
                accountType = parsed.accountType,
                userId = snapshot.userId,
                code = activeCodeKey.orEmpty(),
                ipAddress = snapshot.publicIp,
                deviceModel = snapshot.deviceModel,
                message = "تم حفظ وسيلة استعادة الحساب محلياً وتأمينها"
            ),
            nowMillis = now,
            targetProfileUserId = profile.userId
        ) { existing ->
            existing.copy(
                accountId = parsed.accountId,
                accountType = parsed.accountType,
                recoverySecretHash = effectiveHash,
                lastSeenAt = maxOf(existing.lastSeenAt, now)
            )
        }

        if (!activeCodeKey.isNullOrBlank()) {
            codeDao.getCode(activeCodeKey)?.let { codeEntity ->
                codeDao.upsertCode(
                    codeEntity.copy(
                        boundAccountId = parsed.accountId,
                        recoverySecretHash = effectiveHash
                    )
                )
            }
        }

        StartupAccountBindingResult.Success(
            accountId = parsed.accountId,
            accountType = parsed.accountType,
            generatedRecoverySecret = generatedSecret,
            syncedToServer = syncedToServer
        )
    }

    fun observeProfileForUser(userId: String): Flow<UserDeviceProfileEntity?> {
        return profileDao.observeByCurrentOrOriginalUserId(userId)
    }

    fun observeAccountAuditHistory(
        accountId: String,
        userId: String,
        limit: Int = 20
    ): Flow<List<SubscriptionAuditLogEntity>> {
        return auditLogDao.getHistoryForAccountOrUser(
            accountId = accountId.ifBlank { userId },
            userId = userId,
            limit = limit
        )
    }

    /**
     * Submits a formal activation / review request to the Server API so the project owner
     * can review and approve the user from their dashboard.
     */
    suspend fun submitReviewRequest(
        context: Context,
        rawCode: String = "",
        notes: String = "",
        rawAccountInput: String? = null
    ): ReviewRequestResult = withContext(Dispatchers.IO) {
        val normalizedAccount = if (!rawAccountInput.isNullOrBlank()) {
            SubscriptionConstants.parseAndNormalizeAccount(rawAccountInput)
                ?: return@withContext ReviewRequestResult.Failure(
                    "يرجى إدخال رقم جوال صحيح.",
                    isConnectionError = false
                )
        } else {
            null
        }
        val snapshot = UserIdentityManager.fetchPublicNetworkInfo(context, db, nowMillis = timeProvider.wallClock())
        upsertUserProfile(snapshot, activeCode = null)
        val totalContacts = contactDao.getContactsCountSync()
        val cleanCode = rawCode.trim().uppercase()
        val acctFields = if (normalizedAccount != null) {
            extractAccountRequestFields(
                rawAccountId = normalizedAccount.accountId,
                rawAccountType = normalizedAccount.accountType,
                recoverySecretHash = resolveEffectiveRecoveryHash(context, snapshot.userId)
            )
        } else {
            resolveBoundAccountRequestFields(snapshot.userId, context = context)
        }

        val api = resolveApiService()
            ?: return@withContext ReviewRequestResult.Failure(MSG_DB_NOT_CONFIGURED, isConnectionError = true)

        val (authHeader, apiKeyHeader) = resolveAuthHeaders()
        return@withContext try {
            val response = api.submitReviewRequest(
                authorization = authHeader,
                apiKey = apiKeyHeader,
                request = SubscriptionReviewRequest(
                    userId = snapshot.userId,
                    deviceId = UserIdentityManager.getImmutableDeviceId(snapshot),
                    requestedCode = cleanCode,
                    publicIp = snapshot.publicIp,
                    localIp = snapshot.localIp,
                    deviceModel = snapshot.deviceModel,
                    locationInfo = snapshot.locationInfo,
                    savedContactsCount = totalContacts,
                    notes = notes.ifBlank { "طلب مراجعة وتفعيل اشتراك من التطبيق" },
                    accountId = acctFields.accountId,
                    accountType = acctFields.accountType,
                    email = acctFields.email,
                    phone = acctFields.phone,
                    recoverySecretHash = acctFields.recoverySecretHash
                )
            )
            if (response.isSuccessful) {
                val body = response.body()?.unwrapped()
                val accountErr = validateServerAccountPresence(body, null, response.code(), normalizedAccount)
                if (accountErr != null) {
                    return@withContext ReviewRequestResult.Failure(accountErr, isConnectionError = false)
                }
                val msg = body?.message?.takeIf { it.isNotBlank() }
                    ?: "تم إرسال طلب المراجعة بنجاح. تواصل مع الإدارة على $ADMIN_PHONE_DISPLAY"
                ReviewRequestResult.Success(msg)
            } else {
                val errStr = response.errorBody()?.string()
                val accountErr = validateServerAccountPresence(null, errStr, response.code(), normalizedAccount)
                if (accountErr != null) {
                    return@withContext ReviewRequestResult.Failure(accountErr, isConnectionError = false)
                }
                val err = extractErrorMessage(errStr)
                ReviewRequestResult.Failure(
                    err ?: MSG_CONTACT_OWNER_OFFLINE,
                    isConnectionError = response.code() >= 500 || response.code() == 404
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            ReviewRequestResult.Failure(MSG_CONTACT_OWNER_OFFLINE, isConnectionError = true)
        }
    }

    suspend fun canSaveNewContact(context: Context? = null): Boolean = withContext(Dispatchers.IO) {
        val now = timeProvider.wallClock()
        val snapshot = context?.let { UserIdentityManager.getCachedSnapshot(it, nowMillis = now) }
        val activeCodeKey = settingDao.getSetting(KEY_ACTIVE_CODE)?.value?.trim()?.uppercase()
        val activeEntity = activeCodeKey?.takeIf { it.isNotBlank() }?.let { codeDao.getCode(it) }
        val targetUserId = snapshot?.userId
            ?: activeEntity?.boundUserId?.takeIf { it.isNotBlank() }
            ?: profileDao.getAllProfilesSync().firstOrNull()?.let { it.currentUserId.ifBlank { it.userId } }

        val profile = targetUserId?.let { uid ->
            profileDao.findByCurrentUserId(uid) ?: profileDao.getProfile(uid)
        }

        if (profile != null) {
            if (profile.accountStatus == SubscriptionConstants.ACCOUNT_STATUS_SUSPENDED) {
                return@withContext false
            }
            if (now < profile.lastSeenAt - SubscriptionConstants.CLOCK_TAMPER_TOLERANCE_MS) {
                recordManager.recordClockTamperingIfNeeded(
                    accountId = profile.accountId ?: profile.userId,
                    userId = targetUserId,
                    code = activeCodeKey.orEmpty(),
                    ipAddress = snapshot?.publicIp.orEmpty(),
                    deviceModel = profile.deviceModel,
                    expectedMinMillis = profile.lastSeenAt,
                    observedMillis = now
                )
                return@withContext false
            }
        }

        if (!activeCodeKey.isNullOrBlank()) {
            if (targetUserId != null) {
                if (isSubscriptionActive(targetUserId, context, now)) {
                    return@withContext true
                }
            } else {
                val validSub = activeEntity != null &&
                    activeEntity.isSubscribed &&
                    activeEntity.isActive &&
                    activeEntity.expiresAt != null &&
                    now < activeEntity.expiresAt &&
                    (activeEntity.maxContacts == null || activeEntity.maxContacts <= 0 || activeEntity.usedContacts < activeEntity.maxContacts)
                if (validSub) {
                    return@withContext true
                }
            }
            // Clear expired/exhausted code silently; fall back cleanly to Free Plan if quota < 100 remains
            settingDao.insertSetting(SettingEntity(KEY_ACTIVE_CODE, ""))
        }

        val freeState = getFreeAccessStateSync()
        if (!freeState.isExhausted && freeState.usedContacts < freeState.limit) {
            if (settingDao.getSetting(KEY_SUBSCRIPTION_LOCKED)?.value == "1") {
                settingDao.insertSetting(SettingEntity(KEY_SUBSCRIPTION_LOCKED, "0"))
            }
            if (!settingDao.getSetting(KEY_LOCK_REASON)?.value.isNullOrBlank()) {
                settingDao.insertSetting(SettingEntity(KEY_LOCK_REASON, ""))
            }
            return@withContext true
        }

        settingDao.insertSetting(SettingEntity(KEY_SUBSCRIPTION_LOCKED, "1"))
        if (settingDao.getSetting(KEY_LOCK_REASON)?.value.isNullOrBlank()) {
            settingDao.insertSetting(SettingEntity(KEY_LOCK_REASON, MSG_FREE_LIMIT_REACHED))
        }
        false
    }

    suspend fun recordContactSaved(context: Context): Boolean = withContext(Dispatchers.IO) {
        val activeCodeKey = settingDao.getSetting(KEY_ACTIVE_CODE)?.value?.trim()?.uppercase()
        if (activeCodeKey.isNullOrBlank()) {
            val effectiveFreeLimit = getEffectiveFreeLimitSync()
            val storedUsed = settingDao.getSetting(KEY_FREE_USED)?.value?.toIntOrNull() ?: 0
            val storedDeleted = settingDao.getSetting(KEY_FREE_DELETED)?.value?.toIntOrNull() ?: 0
            val dbCount = contactDao.getContactsCountSync()
            val nextFreeUsed = maxOf(storedUsed + 1, dbCount + storedDeleted)
            val effectiveDeleted = maxOf(storedDeleted, (nextFreeUsed - dbCount).coerceAtLeast(0))
            val isExhausted = nextFreeUsed >= effectiveFreeLimit
            settingDao.insertSetting(SettingEntity(KEY_FREE_USED, nextFreeUsed.toString()))

            if (isExhausted) {
                settingDao.insertSetting(SettingEntity(KEY_FREE_EXHAUSTED, "1"))
                settingDao.insertSetting(SettingEntity(KEY_LOCK_REASON, MSG_FREE_LIMIT_REACHED))
            }

            val updatedFreeState = FreeAccessState(
                usedContacts = nextFreeUsed,
                currentlySavedContacts = dbCount,
                deletedContacts = effectiveDeleted,
                limit = effectiveFreeLimit,
                isExhausted = isExhausted
            )
            syncFreeUsageToBackend(context, updatedFreeState)

            if (isExhausted) {
                NotificationHelper.showNotification(
                    context,
                    "انتهى الحد المجاني ($effectiveFreeLimit جهة اتصال)",
                    MSG_FREE_LIMIT_REACHED
                )
                return@withContext false
            } else {
                val milestone = when {
                    nextFreeUsed >= (effectiveFreeLimit * 0.95f).toInt() -> 95
                    nextFreeUsed >= (effectiveFreeLimit * 0.90f).toInt() -> 90
                    nextFreeUsed >= (effectiveFreeLimit * 0.80f).toInt() -> 80
                    else -> 0
                }
                if (milestone > 0) {
                    val lastWarned = settingDao.getSetting(KEY_FREE_WARNING_TIER)?.value?.toIntOrNull() ?: 0
                    if (milestone > lastWarned) {
                        settingDao.insertSetting(SettingEntity(KEY_FREE_WARNING_TIER, milestone.toString()))
                        val remaining = (effectiveFreeLimit - nextFreeUsed).coerceAtLeast(0)
                        NotificationHelper.showNotification(
                            context,
                            "تنبيه الرصيد المجاني (متبقي $remaining جهة اتصال)",
                            "أوشك الحد المجاني المحدود ($effectiveFreeLimit جهة اتصال) على النفاد. يرجى تفعيل كود اشتراك من لوحة التحكم."
                        )
                    }
                }
            }
            return@withContext true
        }

        val entity = codeDao.getCode(activeCodeKey) ?: return@withContext false
        val nextUsed = entity.usedContacts + 1
        val max = entity.maxContacts
        val reachedLimit = max != null && max > 0 && nextUsed >= max

        val updated = entity.copy(
            usedContacts = nextUsed,
            isActive = if (reachedLimit) false else entity.isActive
        )
        codeDao.upsertCode(updated)

        syncUsageToBackend(context, updated.code, nextUsed)

        if (reachedLimit) {
            settingDao.insertSetting(SettingEntity(KEY_ACTIVE_CODE, ""))
            val freeState = getFreeAccessStateSync()
            if (!freeState.isExhausted) {
                settingDao.insertSetting(SettingEntity(KEY_SUBSCRIPTION_LOCKED, "0"))
                settingDao.insertSetting(SettingEntity(KEY_LOCK_REASON, ""))
                return@withContext true
            }
            val lockMessage = "تم استهلاك الحد الأقصى لحفظ جهات الاتصال ($max جهة اتصال). يرجى إدخال كود اشتراك جديد."
            settingDao.insertSetting(SettingEntity(KEY_LOCK_REASON, lockMessage))
            settingDao.insertSetting(SettingEntity(KEY_SUBSCRIPTION_LOCKED, "1"))
            NotificationHelper.showNotification(
                context,
                "انتهى حد الباقة الحالية",
                lockMessage
            )
            return@withContext false
        }
        true
    }

    /**
     * Tracks contact deletions transparently without ever refunding cumulative plan quota,
     * preventing export-and-delete bypass while clearly showing saved vs deleted counts.
     */
    suspend fun recordContactDeleted(context: Context) = withContext(Dispatchers.IO) {
        val totalDeleted = (settingDao.getSetting(KEY_TOTAL_DELETED)?.value?.toIntOrNull() ?: 0) + 1
        settingDao.insertSetting(SettingEntity(KEY_TOTAL_DELETED, totalDeleted.toString()))

        val activeCodeKey = settingDao.getSetting(KEY_ACTIVE_CODE)?.value?.trim()?.uppercase()
        val activeEntity = activeCodeKey?.takeIf { it.isNotBlank() }?.let { codeDao.getCode(it) }
        val now = timeProvider.wallClock()
        val hasValidSub = activeEntity != null &&
            activeEntity.isSubscribed &&
            activeEntity.isActive &&
            activeEntity.expiresAt != null &&
            now < activeEntity.expiresAt

        if (hasValidSub) {
            val nextSubDeleted = (settingDao.getSetting(KEY_SUB_DELETED)?.value?.toIntOrNull() ?: 0) + 1
            settingDao.insertSetting(SettingEntity(KEY_SUB_DELETED, nextSubDeleted.toString()))
            syncUsageToBackend(context, activeEntity!!.code, activeEntity.usedContacts)
        } else {
            val dbCount = contactDao.getContactsCountSync()
            val storedUsed = settingDao.getSetting(KEY_FREE_USED)?.value?.toIntOrNull() ?: 0
            val nextFreeDeleted = (settingDao.getSetting(KEY_FREE_DELETED)?.value?.toIntOrNull() ?: 0) + 1
            settingDao.insertSetting(SettingEntity(KEY_FREE_DELETED, nextFreeDeleted.toString()))

            val reconciledUsed = maxOf(storedUsed, dbCount + nextFreeDeleted)
            if (reconciledUsed > storedUsed) {
                settingDao.insertSetting(SettingEntity(KEY_FREE_USED, reconciledUsed.toString()))
            }
            val effectiveDeleted = maxOf(nextFreeDeleted, (reconciledUsed - dbCount).coerceAtLeast(0))
            val effectiveFreeLimit = getEffectiveFreeLimitSync()
            val isExhausted = reconciledUsed >= effectiveFreeLimit ||
                settingDao.getSetting(KEY_FREE_EXHAUSTED)?.value == "1"
            if (isExhausted) {
                settingDao.insertSetting(SettingEntity(KEY_FREE_EXHAUSTED, "1"))
            }

            syncFreeUsageToBackend(
                context,
                FreeAccessState(
                    usedContacts = reconciledUsed,
                    currentlySavedContacts = dbCount,
                    deletedContacts = effectiveDeleted,
                    limit = effectiveFreeLimit,
                    isExhausted = isExhausted
                )
            )
        }
    }

    private suspend fun resolveCurrentPlanType(): String {
        val activeCodeKey = settingDao.getSetting(KEY_ACTIVE_CODE)?.value?.trim()?.uppercase()
        if (!activeCodeKey.isNullOrBlank()) {
            val entity = codeDao.getCode(activeCodeKey)
            if (entity != null && entity.isActive && entity.isSubscribed) {
                return "SUBSCRIBED"
            }
        }
        val freeState = getFreeAccessStateSync()
        return if (freeState.isExhausted) "FREE_EXHAUSTED" else "FREE"
    }

    private suspend fun syncFreeUsageToBackend(context: Context, freeState: FreeAccessState) {
        val api = resolveApiService()
        if (api == null) {
            settingDao.insertSetting(SettingEntity(KEY_PENDING_TELEMETRY_SYNC, "1"))
            return
        }
        val snapshot = UserIdentityManager.getCachedSnapshot(context, nowMillis = timeProvider.wallClock())
        val totalContacts = contactDao.getContactsCountSync()
        val (authHeader, apiKeyHeader) = resolveAuthHeaders()
        val acctFields = resolveBoundAccountRequestFields(snapshot.userId, context = context)
        try {
            val resp = api.connectAndSyncUser(
                authorization = authHeader,
                apiKey = apiKeyHeader,
                request = SubscriptionConnectRequest(
                    userId = snapshot.userId,
                    deviceId = UserIdentityManager.getImmutableDeviceId(snapshot),
                    androidId = snapshot.androidId,
                    installUuid = snapshot.installUuid,
                    publicIp = snapshot.publicIp,
                    localIp = snapshot.localIp,
                    locationInfo = snapshot.locationInfo,
                    deviceModel = snapshot.deviceModel,
                    osVersion = snapshot.osVersion,
                    networkType = snapshot.networkType,
                    savedContactsCount = totalContacts,
                    currentlySavedCount = freeState.currentlySavedContacts,
                    deletedContactsCount = freeState.deletedContacts,
                    freeContactsUsed = freeState.usedContacts,
                    freeContactsLimit = freeState.limit,
                    freeTierExhausted = freeState.isExhausted,
                    planType = if (freeState.isExhausted) "FREE_EXHAUSTED" else "FREE",
                    activeCode = null,
                    accountId = acctFields.accountId,
                    boundAccountId = acctFields.accountId,
                    accountType = acctFields.accountType,
                    email = acctFields.email,
                    phone = acctFields.phone,
                    recoverySecretHash = acctFields.recoverySecretHash,
                    accountStatus = acctFields.accountStatus,
                    restoreCount = acctFields.restoreCount
                )
            )
            settingDao.insertSetting(
                SettingEntity(KEY_PENDING_TELEMETRY_SYNC, if (resp.isSuccessful) "0" else "1")
            )
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            settingDao.insertSetting(SettingEntity(KEY_PENDING_TELEMETRY_SYNC, "1"))
        }
    }

    private suspend fun syncUsageToBackend(context: Context, code: String, usedCount: Int) {
        val api = resolveApiService()
        if (api == null) {
            settingDao.insertSetting(SettingEntity(KEY_PENDING_TELEMETRY_SYNC, "1"))
            return
        }
        val now = timeProvider.wallClock()
        val snapshot = UserIdentityManager.getCachedSnapshot(context, nowMillis = now)
        val totalContacts = contactDao.getContactsCountSync()
        val subDeleted = settingDao.getSetting(KEY_SUB_DELETED)?.value?.toIntOrNull() ?: 0
        val (authHeader, apiKeyHeader) = resolveAuthHeaders()
        val timing = computeSubscriptionTimingTelemetry(snapshot.userId, code, nowMillis = now)
        val acctFields = resolveBoundAccountRequestFields(snapshot.userId, context = context)
        try {
            val resp = api.reportUsage(
                authorization = authHeader,
                apiKey = apiKeyHeader,
                request = SubscriptionUsageRequest(
                    code = code,
                    userId = snapshot.userId,
                    deviceId = UserIdentityManager.getImmutableDeviceId(snapshot),
                    publicIp = snapshot.publicIp,
                    usedContacts = usedCount,
                    totalContacts = totalContacts,
                    deletedContactsCount = subDeleted,
                    planType = "SUBSCRIBED",
                    elapsedMinutes = timing.elapsedMinutes,
                    elapsedSeconds = timing.elapsedSeconds,
                    remainingMinutes = timing.remainingMinutes,
                    remainingSeconds = timing.remainingSeconds,
                    subscriptionStartedAt = timing.startedAt,
                    subscriptionExpiresAt = timing.expiresAt,
                    accountId = acctFields.accountId,
                    accountType = acctFields.accountType,
                    email = acctFields.email,
                    phone = acctFields.phone,
                    recoverySecretHash = acctFields.recoverySecretHash
                )
            )
            settingDao.insertSetting(
                SettingEntity(KEY_PENDING_TELEMETRY_SYNC, if (resp.isSuccessful) "0" else "1")
            )
            if (isResponseConfirmingUpdate(resp)) {
                applyAuthoritativeServerDatesIfPresent(
                    userId = snapshot.userId,
                    activeCode = code,
                    body = resp.body()?.unwrapped(),
                    nowMillis = now
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            settingDao.insertSetting(SettingEntity(KEY_PENDING_TELEMETRY_SYNC, "1"))
        }
    }

    private fun normalizeEpochMillis(raw: Long?): Long? {
        if (raw == null || raw <= 0L) return null
        return if (raw < 10_000_000_000L) raw * 1000L else raw
    }

    private fun normalizeDigitsOnlyForTokens(text: String): String {
        val sb = StringBuilder(text.length)
        for (ch in text) {
            when (ch) {
                in '\u0660'..'\u0669' -> sb.append(('0'.code + (ch.code - 0x0660)).toChar())
                in '\u06F0'..'\u06F9' -> sb.append(('0'.code + (ch.code - 0x06F0)).toChar())
                else -> sb.append(ch)
            }
        }
        return sb.toString()
    }

    private fun SubscriptionApiResponse.isUnambiguousPlanChangeFromOneMonth(
        now: Long = timeProvider.wallClock()
    ): Boolean {
        val numericMonths = explicitNumericDurationMonths()
        val m = extractMonthsFromBody(this)
        val d = resolvedDurationDays()
        val rawText = stripGenericPlanStatusTokens(
            normalizeDigitsOnlyForTokens("${resolvedPlanDescriptor()} ${resolvedPlanLabel()}")
        )
        val textMonths = SubscriptionConstants.extractExplicitMonthsFromText(rawText)

        // Explicit 2..11 month plans (or 46..345 day plans) are unmistakable real plan changes
        // even if the dashboard left a stale "monthly"/"شهر واحد" label behind,
        // since buggy default backends emit generic 12-month / 365-day defaults.
        if (numericMonths in 2..11) return true
        if (d in 46..345 && m != 12 && numericMonths != 12) return true
        if (textMonths in 2..11 && numericMonths != 12) return true

        val hasMonthlyText = textMonths == 1 ||
            Regex("(?<![\\d.])1\\s*[\\-_]*\\s*(MONTHS?|M|شهر|أشهر|شهراً)(?![A-Z\\d])").containsMatchIn(rawText) ||
            Regex("(?<![\\d.])(28|29|30|31)\\s*[\\-_]*\\s*(DAYS?|D|يوم|أيام|يوما|يوماً)").containsMatchIn(rawText) ||
            Regex("(?<![A-Z\\d])(ONE[\\s_\\-]*MONTHS?|MONTHLY|M1)(?![A-Z\\d])").containsMatchIn(rawText) ||
            rawText.contains("شهر واحد") ||
            rawText.contains("شهري")
        if (hasMonthlyText) return false

        if (m in 2..11) return true

        // For 12-month upgrades from a cached 1-month plan, require explicit annual text
        // so buggy backends emitting generic labels ("PRO"/"VIP" + duration_months=12)
        // cannot silently inflate a 1-month plan into 1 year.
        val hasExplicitAnnualText = textMonths == 12 ||
            Regex("(?<![\\d.])12\\s*[\\-_]*\\s*(MONTHS?|M|شهر|أشهر|شهور|شهراً)(?![A-Z\\d])").containsMatchIn(rawText) ||
            Regex("(?<![A-Z\\d])(TWELVE[\\s_\\-]*MONTHS?|ANNUAL(LY)?|YEAR(LY)?)(?![A-Z\\d])").containsMatchIn(rawText) ||
            rawText.contains("سنة") ||
            rawText.contains("سنوي") ||
            rawText.contains("12 شهر") ||
            rawText == "12"
        val hasAnnualNumeric = (m == 12) || (d in 350..380)
        val exp = normalizeEpochMillis(resolvedExpiresAt())
        val remMillis = resolvedRemainingMillis()
        val hasAnnualDates = (exp != null && exp - now >= 180L * 86_400_000L) ||
            (remMillis != null && remMillis >= 180L * 86_400_000L)
        return hasExplicitAnnualText && (hasAnnualNumeric || hasAnnualDates || textMonths == 12)
    }

    private fun SubscriptionCodeEntity.isLockedOneMonthBaseline(): Boolean {
        val labelTier = label.takeIf { it.isNotBlank() }?.let {
            resolvePlanTier(
                planType = it,
                planLabel = it,
                durationMonths = 0,
                durationDays = 0,
                durationMinutes = 0L
            )
        }
        if (labelTier == SubscriptionPlanTier.ONE_MONTH) return true
        if (durationMinutes in 35_000L..47_000L) return true
        val start = activatedAt
        val exp = expiresAt
        if (start != null && exp != null && (exp - start) in (25L * 86_400_000L)..(35L * 86_400_000L)) {
            return true
        }
        return false
    }

    private fun mergePayloadWithFallback(
        primary: SubscriptionApiResponse,
        secondary: SubscriptionApiResponse?,
        preserveMonthlyBaseline: Boolean = false
    ): SubscriptionApiResponse {
        if (secondary == null) return primary
        val now = timeProvider.wallClock()
        val pDesc = primary.resolvedPlanDescriptor()
        val sDesc = secondary.resolvedPlanDescriptor()
        val pLabel = primary.resolvedPlanLabel()
        val sLabel = secondary.resolvedPlanLabel()
        val pMonths = extractMonthsFromBody(primary)
        val sMonths = extractMonthsFromBody(secondary)
        val pDays = primary.resolvedDurationDays()
        val sDays = secondary.resolvedDurationDays()
        val pMins = primary.resolvedDurationMinutes()
        val sMins = secondary.resolvedDurationMinutes()
        val pAct = normalizeEpochMillis(primary.resolvedActivatedAt())
        val sAct = normalizeEpochMillis(secondary.resolvedActivatedAt())
        val pExp = normalizeEpochMillis(primary.resolvedExpiresAt())
        val sExp = normalizeEpochMillis(secondary.resolvedExpiresAt())
        val pRemMillis = primary.resolvedRemainingMillis()
        val sRemMillis = secondary.resolvedRemainingMillis()
        val pSpan = if (pAct != null && pExp != null && pExp > pAct) (pExp - pAct) else pRemMillis
        val pTierHint = resolvePlanTier(
            planType = pDesc,
            planLabel = pLabel,
            durationMonths = pMonths,
            durationDays = pDays,
            durationMinutes = pMins,
            actualSpanMillis = pSpan,
            isAuthoritativeServerSpan = pAct != null && pExp != null
        )
        val sTierHint = resolvePlanTier(
            planType = sDesc,
            planLabel = sLabel,
            durationMonths = sMonths,
            durationDays = sDays,
            durationMinutes = sMins,
            actualSpanMillis = sExp?.let { exp -> sAct?.let { act -> exp - act } } ?: sRemMillis
        )
        val secondaryIsNewerOrSameTimestamp = sAct == null || pAct == null || sAct >= pAct - 86_400_000L
        val secondaryHasUpdatedNumericPlan = secondary.explicitNumericDurationMonths() in 2..11 &&
            primary.explicitNumericDurationMonths() <= 1 &&
            secondaryIsNewerOrSameTimestamp
        val secondaryHasUnambiguousUpgrade = (pMonths <= 1 || pTierHint == SubscriptionPlanTier.ONE_MONTH) &&
            secondary.isUnambiguousPlanChangeFromOneMonth(now) &&
            secondaryIsNewerOrSameTimestamp &&
            (secondaryHasUpdatedNumericPlan || pExp == null || sExp == null || sExp > pExp + 86_400_000L)

        val isMonthlyProtected = preserveMonthlyBaseline || pTierHint == SubscriptionPlanTier.ONE_MONTH
        val pThreshold = contradictionThresholdMillis(pMonths)
        val blockMultiMonthExpansion = !secondaryHasUnambiguousUpgrade && pMonths in 1..11 && (
            sTierHint == SubscriptionPlanTier.TWELVE_MONTHS ||
                sMonths > pMonths + 1 ||
                (sDays > 0 && sDays * 86_400_000L >= pThreshold) ||
                (sMins > 0L && sMins * 60_000L >= pThreshold) ||
                (sExp != null && sExp - now >= pThreshold) ||
                (sRemMillis != null && sRemMillis >= pThreshold)
            )
        val blockSecondaryExpansion = blockMultiMonthExpansion || (!secondaryHasUnambiguousUpgrade && isMonthlyProtected && (
            sTierHint == SubscriptionPlanTier.TWELVE_MONTHS ||
                sTierHint == SubscriptionPlanTier.FIVE_MONTHS ||
                sMonths >= 5 ||
                sDays > 45 ||
                sMins > 60_000L ||
                (sExp != null && sExp - now > 45L * 86_400_000L) ||
                (sRemMillis != null && sRemMillis > 45L * 86_400_000L)
            ) && !secondary.isUnambiguousPlanChangeFromOneMonth(now))

        val primaryHasConcreteDuration = pTierHint != SubscriptionPlanTier.TIMED ||
            pMonths > 0 ||
            pDays > 0 ||
            pMins > 0L ||
            pExp != null ||
            pRemMillis != null
        val suppressSecondaryDuration = !secondaryHasUnambiguousUpgrade && (primaryHasConcreteDuration || blockSecondaryExpansion)
        val preferSecondaryDates = secondaryHasUnambiguousUpgrade && (
            pExp == null || (sExp != null && sExp > pExp + 86_400_000L)
            )
        val sLabelNorm = normalizeDigitsOnlyForTokens(sLabel).uppercase()
        val sLabelMonths = SubscriptionConstants.extractExplicitMonthsFromText(sLabel)
        val sLabelLooksContradictoryMonthly = secondaryHasUnambiguousUpgrade && sMonths >= 2 && (
            sLabelMonths == 1 ||
                (sLabelMonths == 0 && (
                    Regex("(?<![A-Z\\d])(ONE[\\s_\\-]*MONTHS?|MONTHLY|M1)(?![A-Z\\d])").containsMatchIn(sLabelNorm) ||
                        sLabelNorm.contains("شهر واحد") ||
                        sLabelNorm.contains("شهري")
                    ))
            )
        val mergedLabel = when {
            secondaryHasUnambiguousUpgrade && sLabel.isNotBlank() && !sLabelLooksContradictoryMonthly -> sLabel
            secondaryHasUnambiguousUpgrade -> ""
            pLabel.isNotBlank() -> pLabel
            suppressSecondaryDuration -> ""
            else -> sLabel
        }
        val mergedDescriptor = if (suppressSecondaryDuration || sDesc.isBlank()) {
            pDesc
        } else if (secondaryHasUnambiguousUpgrade) {
            sDesc
        } else {
            listOf(pDesc, sDesc).filter { it.isNotBlank() }.distinct().joinToString(" ")
        }
        val mergedCode = when {
            secondaryHasUnambiguousUpgrade && secondary.resolvedCode().isNotBlank() -> secondary.resolvedCode()
            else -> primary.resolvedCode().ifBlank { secondary.resolvedCode() }
        }
        val replacedCodeFromSecondary = secondaryHasUnambiguousUpgrade &&
            secondary.resolvedCode().isNotBlank() &&
            !secondary.resolvedCode().equals(primary.resolvedCode(), ignoreCase = true)
        return primary.copy(
            code = mergedCode,
            activeCode = if (replacedCodeFromSecondary) mergedCode else primary.activeCode,
            activeCodeCamel = if (replacedCodeFromSecondary) null else primary.activeCodeCamel,
            subscriptionCode = if (replacedCodeFromSecondary) null else primary.subscriptionCode,
            subscriptionCodeCamel = if (replacedCodeFromSecondary) null else primary.subscriptionCodeCamel,
            planLabel = mergedLabel,
            planType = mergedDescriptor.ifBlank { null },
            durationMonths = when {
                secondaryHasUnambiguousUpgrade && sMonths > 0 -> sMonths
                pMonths > 0 -> pMonths
                suppressSecondaryDuration -> 0
                else -> sMonths
            },
            durationDays = when {
                secondaryHasUnambiguousUpgrade && sDays > 0 -> sDays
                pDays > 0 -> pDays
                suppressSecondaryDuration -> 0
                else -> sDays
            },
            durationMinutes = when {
                secondaryHasUnambiguousUpgrade && sMins > 0L -> sMins
                pMins > 0L -> pMins
                suppressSecondaryDuration -> 0L
                else -> sMins
            },
            remainingSeconds = when {
                preferSecondaryDates && sRemMillis != null -> sRemMillis / 1000L
                primary.remainingSeconds != null -> primary.remainingSeconds
                pRemMillis != null -> pRemMillis / 1000L
                suppressSecondaryDuration -> null
                else -> sRemMillis?.let { it / 1000L }
            },
            elapsedMinutes = if (preferSecondaryDates) {
                secondary.resolvedElapsedMinutes()
            } else {
                primary.resolvedElapsedMinutes() ?: if (suppressSecondaryDuration) null else secondary.resolvedElapsedMinutes()
            },
            elapsedSeconds = if (preferSecondaryDates) {
                secondary.resolvedElapsedSeconds()
            } else {
                primary.resolvedElapsedSeconds() ?: if (suppressSecondaryDuration) null else secondary.resolvedElapsedSeconds()
            },
            activatedAt = if (preferSecondaryDates) {
                sAct ?: pAct
            } else {
                pAct ?: if (suppressSecondaryDuration) null else sAct
            },
            expiresAt = if (preferSecondaryDates) {
                sExp
            } else {
                pExp ?: if (suppressSecondaryDuration) null else sExp
            },
            maxContacts = primary.maxContacts?.takeIf { it > 0 } ?: secondary.maxContacts?.takeIf { it > 0 },
            accountId = primary.resolvedAccountId() ?: secondary.resolvedAccountId(),
            boundAccountId = primary.boundAccountId ?: secondary.boundAccountId,
            accountType = primary.accountType?.takeIf { it.isNotBlank() } ?: secondary.accountType?.takeIf { it.isNotBlank() },
            accountStatus = primary.accountStatus?.takeIf { it.isNotBlank() } ?: secondary.accountStatus?.takeIf { it.isNotBlank() },
            recoverySecretHash = primary.resolvedRecoverySecretHash() ?: secondary.resolvedRecoverySecretHash(),
            email = primary.resolvedEmail() ?: secondary.resolvedEmail(),
            phone = primary.resolvedPhone() ?: secondary.resolvedPhone(),
            accountExists = primary.resolvedStrictExistenceFlag() ?: secondary.resolvedStrictExistenceFlag(),
            verified = primary.verified ?: secondary.verified,
            isVerified = primary.isVerified ?: secondary.isVerified,
            accountVerified = primary.accountVerified ?: secondary.accountVerified
        )
    }

    private fun stripGenericPlanStatusTokens(raw: String): String {
        val genericTokens = setOf(
            "SUBSCRIBED", "ACTIVE", "VALID", "TRUE", "FREE", "FREE_EXHAUSTED",
            "SUSPENDED", "EXPIRED", "PRO", "VIP", "PAID", "PREMIUM",
            "STANDARD", "REGULAR", "BASIC", "TRIAL", "MEMBER", "PLAN",
            "SUBSCRIPTION", "DEFAULT"
        )
        return raw.trim()
            .uppercase()
            .split(Regex("[\\s,;|]+"))
            .filter { it.isNotBlank() && it !in genericTokens }
            .joinToString(" ")
    }

    private fun isGenericStatusDescriptor(raw: String): Boolean {
        return stripGenericPlanStatusTokens(raw).isBlank()
    }

    private fun resolvePlanTier(
        planType: String?,
        planLabel: String?,
        durationMonths: Int,
        durationDays: Int,
        durationMinutes: Long,
        actualSpanMillis: Long? = null,
        cachedDurationMinutes: Long = 0L,
        isAuthoritativeServerSpan: Boolean = false
    ): SubscriptionPlanTier {
        val roundedSpanDays = actualSpanMillis?.takeIf { it > 0L }?.let {
            ((it + 43_200_000L) / 86_400_000L).toInt()
        } ?: 0

        // If the server gave explicit start+end timestamps spanning ~1 month (27..33 days),
        // strictly never allow a stale 12-month numeric field to turn it into 12 months.
        if (isAuthoritativeServerSpan && roundedSpanDays in 27..33) {
            return SubscriptionPlanTier.ONE_MONTH
        }

        // 1. Explicit server numeric fields ALWAYS take strict precedence over cached or fuzzy descriptors
        if (durationMonths > 0) {
            return when (durationMonths) {
                12 -> SubscriptionPlanTier.TWELVE_MONTHS
                5 -> SubscriptionPlanTier.FIVE_MONTHS
                1 -> SubscriptionPlanTier.ONE_MONTH
                else -> SubscriptionPlanTier.TIMED
            }
        }
        if (durationDays > 0) {
            return when (durationDays) {
                in 350..380 -> SubscriptionPlanTier.TWELVE_MONTHS
                in 140..165 -> SubscriptionPlanTier.FIVE_MONTHS
                in 27..33 -> SubscriptionPlanTier.ONE_MONTH
                else -> SubscriptionPlanTier.TIMED
            }
        }
        if (durationMinutes > 0L) {
            return when (durationMinutes) {
                in 500_000L..550_000L -> SubscriptionPlanTier.TWELVE_MONTHS
                in 200_000L..240_000L -> SubscriptionPlanTier.FIVE_MONTHS
                in 38_000L..47_000L -> SubscriptionPlanTier.ONE_MONTH
                else -> SubscriptionPlanTier.TIMED
            }
        }

        // 2. Authoritative timestamp span (expiresAt - activatedAt) beats stale cached minutes/labels
        if (roundedSpanDays > 0) {
            when (roundedSpanDays) {
                in 350..380 -> return SubscriptionPlanTier.TWELVE_MONTHS
                in 140..165 -> return SubscriptionPlanTier.FIVE_MONTHS
                in 27..33 -> return SubscriptionPlanTier.ONE_MONTH
            }
        }

        // 3. Strict token/boundary text inspection (guarded against stale wider-tier labels & generic tokens)
        val raw = stripGenericPlanStatusTokens(
            normalizeDigitsOnlyForTokens("${planType.orEmpty()} ${planLabel.orEmpty()}")
        )
        if (raw.isNotBlank()) {
            val extractedMonthsInRaw = SubscriptionConstants.extractExplicitMonthsFromText(raw)
            val hasExplicitOneMonthPhrase = extractedMonthsInRaw == 1 ||
                Regex("(?<![\\d.])1\\s*[\\-_]*\\s*(MONTHS?|M|شهر|أشهر|شهراً)(?![A-Z\\d])").containsMatchIn(raw) ||
                Regex("(?<![\\d.])(28|29|30|31)\\s*[\\-_]*\\s*(DAYS?|D|يوم|أيام|يوما|يوماً)").containsMatchIn(raw) ||
                Regex("(?<![A-Z\\d])(ONE[\\s_\\-]*MONTHS?|MONTHLY|M1)(?![A-Z\\d])").containsMatchIn(raw) ||
                raw.contains("شهر واحد") ||
                raw.contains("شهري") ||
                raw == "1"

            val allow12MonthText = (roundedSpanDays == 0 || roundedSpanDays > 185) && !hasExplicitOneMonthPhrase
            if (allow12MonthText) {
                val matches12Months = Regex("(?<![\\d.])12\\s*[\\-_]*\\s*(MONTHS?|M|شهر|أشهر|شهور|شهراً)(?![A-Z\\d])").containsMatchIn(raw) ||
                    Regex("(?<![A-Z\\d])(TWELVE[\\s_\\-]*MONTHS?|ANNUAL(LY)?|YEAR(LY)?)(?![A-Z\\d])").containsMatchIn(raw) ||
                    raw.contains("سنة") ||
                    raw.contains("سنوي") ||
                    raw == "12"
                if (matches12Months) return SubscriptionPlanTier.TWELVE_MONTHS
            }

            val allow5MonthText = (roundedSpanDays == 0 || roundedSpanDays > 45) && !hasExplicitOneMonthPhrase
            if (allow5MonthText) {
                val matches5Months = Regex("(?<![\\d.])5\\s*[\\-_]*\\s*(MONTHS?|M|أشهر|شهور|شهر)(?![A-Z\\d])").containsMatchIn(raw) ||
                    Regex("(?<![A-Z\\d])FIVE[\\s_\\-]*MONTHS?(?![A-Z\\d])").containsMatchIn(raw) ||
                    raw == "5"
                if (matches5Months) return SubscriptionPlanTier.FIVE_MONTHS
            }

            val matches1Month = hasExplicitOneMonthPhrase ||
                Regex("(?<![A-Z\\d])MONTH(?![A-Z\\d])").containsMatchIn(raw)
            if (matches1Month) return SubscriptionPlanTier.ONE_MONTH
        }

        // 4. Cached durationMinutes only if no shorter authoritative span contradicted it
        if (cachedDurationMinutes > 0L && roundedSpanDays == 0) {
            return when (cachedDurationMinutes) {
                in 500_000L..550_000L -> SubscriptionPlanTier.TWELVE_MONTHS
                in 200_000L..240_000L -> SubscriptionPlanTier.FIVE_MONTHS
                in 38_000L..47_000L -> SubscriptionPlanTier.ONE_MONTH
                else -> SubscriptionPlanTier.TIMED
            }
        }

        return SubscriptionPlanTier.TIMED
    }

    private fun extractMonthsFromBody(body: SubscriptionApiResponse): Int {
        return body.resolvedDurationMonths()
    }

    private fun extractPlanDescriptor(body: SubscriptionApiResponse): String {
        return body.resolvedPlanDescriptor()
    }

    private fun addCalendarMonths(startMillis: Long, months: Int): Long {
        val cal = Calendar.getInstance()
        cal.timeInMillis = startMillis
        cal.add(Calendar.MONTH, months)
        return cal.timeInMillis
    }

    private fun subtractCalendarMonths(endMillis: Long, months: Int): Long {
        val cal = Calendar.getInstance()
        cal.timeInMillis = endMillis
        cal.add(Calendar.MONTH, -months)
        return cal.timeInMillis
    }

    private fun contradictionThresholdMillis(expectedMonths: Int): Long = when (expectedMonths) {
        1 -> 180L * 86_400_000L
        in 2..9 -> (expectedMonths * 30L + 60L) * 86_400_000L
        10 -> 345L * 86_400_000L
        11 -> 360L * 86_400_000L
        else -> Long.MAX_VALUE
    }

    private fun expectedDaysForMonths(months: Int): Long = when {
        months == 12 -> 365L
        months > 0 -> months * 30L
        else -> 0L
    }

    private fun resolveExpectedMonths(
        body: SubscriptionApiResponse,
        tier: SubscriptionPlanTier,
        fallbackLabel: String = ""
    ): Int {
        val bodyMonths = extractMonthsFromBody(body)
        if (bodyMonths > 0) return bodyMonths
        if (tier.expectedMonths > 0) return tier.expectedMonths
        return SubscriptionConstants.extractExplicitMonthsFromText(fallbackLabel)
    }

    private fun minExpectedSpanMillisForMonths(months: Int): Long = if (months >= 2) {
        (months * 28L - 10L).coerceAtLeast(45L) * 86_400_000L
    } else {
        0L
    }

    private fun resolveExpiresAt(
        body: SubscriptionApiResponse,
        activatedAt: Long,
        tier: SubscriptionPlanTier,
        existingExpiresAt: Long? = null,
        isPlanTermChanged: Boolean = false,
        rejectShortRemaining: Boolean = false,
        hasServerActivatedAt: Boolean = false
    ): Long? {
        val now = timeProvider.wallClock()
        val monthsCount = extractMonthsFromBody(body)
        val expectedMonths = resolveExpectedMonths(body, tier)
        val bodyDays = body.resolvedDurationDays()
        val threshold = if (expectedMonths in 1..11) {
            contradictionThresholdMillis(expectedMonths)
        } else {
            Long.MAX_VALUE
        }
        val canGuardAgainstLongExpiry = expectedMonths in 1..11 &&
            (monthsCount > 0 || bodyDays <= (expectedMonths * 31 + 15))
        val minExpectedSpanMillis = minExpectedSpanMillisForMonths(expectedMonths)
        val canGuardAgainstShortExpiry = expectedMonths >= 2 && (isPlanTermChanged || hasServerActivatedAt)

        val serverExp = normalizeEpochMillis(body.resolvedExpiresAt())
        if (serverExp != null) {
            val contradictsLong = canGuardAgainstLongExpiry &&
                (serverExp - activatedAt) >= threshold &&
                (serverExp - now) >= threshold
            val contradictsShort = canGuardAgainstShortExpiry &&
                (serverExp - activatedAt) < minExpectedSpanMillis
            if (!contradictsLong && !contradictsShort) {
                return serverExp
            }
        }
        body.resolvedRemainingMillis()?.takeIf { it > 0L }?.let { rem ->
            val remContradictsLong = canGuardAgainstLongExpiry &&
                rem >= threshold
            val remContradictsShort = canGuardAgainstShortExpiry &&
                rejectShortRemaining &&
                rem < minExpectedSpanMillis
            if (!remContradictsLong && !remContradictsShort) {
                return now + rem
            }
        }
        val bodyMinutes = body.resolvedDurationMinutes()
        if (bodyMinutes > 0L) {
            val minsContradictsLong = canGuardAgainstLongExpiry &&
                bodyMinutes * 60_000L >= threshold
            val minsContradictsShort = canGuardAgainstShortExpiry &&
                monthsCount >= 2 &&
                bodyMinutes * 60_000L < minExpectedSpanMillis
            if (!minsContradictsLong && !minsContradictsShort) {
                return activatedAt + bodyMinutes * 60_000L
            }
        }
        if (bodyDays > 0) {
            val daysContradictsLong = monthsCount in 1..11 &&
                bodyDays * 86_400_000L >= threshold
            val daysContradictsShort = canGuardAgainstShortExpiry &&
                monthsCount >= 2 &&
                bodyDays * 86_400_000L < minExpectedSpanMillis
            if (!daysContradictsLong && !daysContradictsShort) {
                return activatedAt + bodyDays * 86_400_000L
            }
        }
        if (monthsCount > 0) {
            return addCalendarMonths(activatedAt, monthsCount)
        }
        val existingExp = normalizeEpochMillis(existingExpiresAt)
        val hasServerPlanHint = body.resolvedPlanLabel().isNotBlank() ||
            !isGenericStatusDescriptor(extractPlanDescriptor(body))
        if (existingExp != null) {
            val existingSpanDays = (existingExp - activatedAt) / 86_400_000L
            val existingRemainingDays = (existingExp - now) / 86_400_000L
            val expectedDays = expectedDaysForMonths(expectedMonths)
            val contradictsServerTier = hasServerPlanHint &&
                expectedMonths > 0 && (
                    kotlin.math.abs(existingSpanDays - expectedDays) > 35L ||
                        (expectedMonths in 1..11 && existingRemainingDays * 86_400_000L >= threshold) ||
                        (tier == SubscriptionPlanTier.ONE_MONTH && existingRemainingDays > 45L)
                    )
            if (!contradictsServerTier) {
                return existingExp
            }
        }
        if (expectedMonths > 0) {
            return addCalendarMonths(activatedAt, expectedMonths)
        }
        return null
    }

    private fun isTempUnactivatedDeviceRow(code: String, body: SubscriptionApiResponse?): Boolean {
        if (body == null) return false
        val cleanCode = code.trim().uppercase()
        if (!cleanCode.startsWith("DEV-")) return false
        if (body.isLifetime) return false
        if (normalizeEpochMillis(body.resolvedExpiresAt()) != null) return false
        if (body.resolvedDurationMinutes() > 0L || body.resolvedDurationDays() > 0 || extractMonthsFromBody(body) > 0) return false
        val statusNorm = body.status.trim().lowercase()
        if (statusNorm in setOf("active", "subscribed")) return false
        val planLabelNorm = body.resolvedPlanLabel().trim().lowercase()
        val hasPaidLabel = planLabelNorm.isNotBlank() &&
            planLabelNorm !in setOf("free", "مجاني", "تجريبي", "جهاز جديد", "غير مشترك")
        return !hasPaidLabel
    }

    private fun SubscriptionApiResponse.isEffectivelyLifetime(
        resolvedExpiresAt: Long? = null,
        codeOverride: String = ""
    ): Boolean {
        if (isLifetime) return true
        val labelNorm = resolvedPlanLabel().trim().lowercase()
        val typeNorm = "${planType.orEmpty()} ${plan.orEmpty()} ${tier.orEmpty()}".trim().lowercase()
        if (labelNorm.contains("مدى الحياة") || labelNorm.contains("دائم") ||
            labelNorm.contains("lifetime") || labelNorm.contains("forever") ||
            typeNorm.contains("lifetime")
        ) {
            return true
        }
        val cleanCode = codeOverride.ifBlank { resolvedCode() }.trim().uppercase()
        val statusNorm = status.trim().lowercase()
        val isTerminated = statusNorm in setOf("expired", "revoked", "suspended", "rejected", "cancelled", "canceled", "invalid", "inactive")
        // If backend explicitly confirmed valid + active + subscribed for a real (non-DEV-) code with no expiry date, treat as active lifetime instead of rejecting
        return resolvedExpiresAt == null &&
            !isTerminated &&
            !cleanCode.startsWith("DEV-") &&
            (valid && isActive && isSubscribed)
    }

    private fun validateApiStatusFlags(
        body: SubscriptionApiResponse?,
        localUsed: Int,
        existingExpiresAt: Long? = null,
        currentUserId: String? = null,
        enteredAccount: gamalprojects.autosavecontactscrm.akramalahmadi.managers.NormalizedAccountIdentity? = null
    ): String? {
        if (body == null) return MSG_CONTACT_OWNER_OFFLINE
        if (body.isAccountExplicitlyMissingInDb()) {
            return body.resolvedErrorMessage().ifBlank { MSG_ACCOUNT_NOT_IN_DATABASE }
        }
        if (enteredAccount != null && body.doesEnteredAccountMismatchServer(enteredAccount.accountId, enteredAccount.accountType)) {
            return body.resolvedErrorMessage().ifBlank { MSG_ACCOUNT_MISMATCH_DATABASE }
        }
        val serverBoundUserId = body.boundUserId?.trim()?.takeIf { it.isNotBlank() }
        if (currentUserId != null && serverBoundUserId != null && serverBoundUserId != currentUserId) {
            return MSG_CODE_BOUND_OTHER_DEVICE
        }
        val statusNorm = body.status.trim().lowercase()
        val explicitlyTerminated = statusNorm in setOf("expired", "revoked", "suspended", "rejected", "cancelled", "canceled", "invalid", "inactive")
        val statusSignalsActive = statusNorm in setOf("active", "subscribed")
        if (explicitlyTerminated) {
            return body.message.ifBlank { "كود الاشتراك غير صحيح أو منتهي الصلاحية." }
        }
        val effectiveSubscribed = body.isSubscribed || statusSignalsActive || body.planType.equals("SUBSCRIBED", ignoreCase = true)
        val effectiveActive = body.isActive || statusSignalsActive
        val effectiveValid = body.valid || (effectiveActive && effectiveSubscribed)
        if (!effectiveSubscribed) {
            return body.message.ifBlank { "لم يتم الاشتراك بعد أو الكود قيد المراجعة. يرجى التواصل مع الإدارة على $ADMIN_PHONE_DISPLAY" }
        }
        if (!effectiveActive) {
            return body.message.ifBlank { "الاشتراك قيد المراجعة أو غير مفعل حالياً لدى الإدارة. يرجى التواصل مع $ADMIN_PHONE_DISPLAY" }
        }
        if (!effectiveValid) {
            return body.message.ifBlank { "كود الاشتراك غير صحيح أو منتهي الصلاحية." }
        }
        val now = timeProvider.wallClock()
        val serverActivatedAt = normalizeEpochMillis(body.resolvedActivatedAt())
        val serverExpiresAt = normalizeEpochMillis(body.resolvedExpiresAt())
        val activatedAt = serverActivatedAt ?: now
        val explicitSpan = serverExpiresAt?.let { (it - activatedAt).takeIf { d -> d > 0L } }
            ?: body.resolvedRemainingMillis()
        val tier = resolvePlanTier(
            planType = extractPlanDescriptor(body),
            planLabel = body.resolvedPlanLabel(),
            durationMonths = extractMonthsFromBody(body),
            durationDays = body.resolvedDurationDays(),
            durationMinutes = body.resolvedDurationMinutes(),
            actualSpanMillis = explicitSpan,
            isAuthoritativeServerSpan = serverActivatedAt != null && serverExpiresAt != null
        )
        val resolvedExpiresAt = resolveExpiresAt(body, activatedAt, tier, existingExpiresAt)
        val effectiveLifetime = body.isEffectivelyLifetime(resolvedExpiresAt)
        if (!effectiveLifetime) {
            if (resolvedExpiresAt == null) {
                return body.message.ifBlank {
                    "تعذر تحديد مدة صلاحية الكود من الخادم. يرجى مراجعة إعدادات الباقة في لوحة التحكم أو التواصل مع الإدارة على $ADMIN_PHONE_DISPLAY"
                }
            }
            if (now >= resolvedExpiresAt) {
                return body.message.ifBlank {
                    "انتهت مدة كود الاشتراك الخاص بك. يرجى إدخال كود جديد أو التواصل مع الإدارة على $ADMIN_PHONE_DISPLAY"
                }
            }
        }
        val effectiveUsed = maxOf(localUsed, body.usedContacts)
        val max = body.maxContacts
        if (max != null && max > 0 && effectiveUsed >= max) {
            return body.message.ifBlank { "تم الوصول إلى الحد الأقصى لحفظ جهات الاتصال ($max جهة اتصال)." }
        }
        return null
    }

    suspend fun syncSingleClientToDatabase(
        context: Context,
        contact: Contact,
        isDeleted: Boolean = false,
        forceUserAuthorized: Boolean = false
    ): Boolean = withContext(Dispatchers.IO) {
        if (isDeleted) {
            markPendingClientDeleted(contact)
        } else {
            unmarkPendingClientDeleted(contact.phone)
        }

        // Never upload contact data or consume internet unless the user explicitly granted permission
        if (!forceUserAuthorized &&
            !gamalprojects.autosavecontactscrm.akramalahmadi.managers.AppPreferences.isCloudContactsSyncEnabled(context)
        ) {
            return@withContext false
        }

        val item = contact.toClientSyncItem(isDeleted = isDeleted)
        val now = timeProvider.wallClock()
        val snapshot = UserIdentityManager.getCachedSnapshot(context, nowMillis = now)
        val deviceId = UserIdentityManager.getImmutableDeviceId(snapshot)
        val planType = resolveCurrentPlanType()
        val profile = profileDao.findByCurrentOrOriginalUserId(snapshot.userId)
        val activeCodeKey = settingDao.getSetting(KEY_ACTIVE_CODE)?.value?.trim()?.uppercase()?.takeIf { it.isNotBlank() }
            ?: profile?.activeCode?.trim()?.uppercase()?.takeIf { it.isNotBlank() }
        val timing = computeSubscriptionTimingTelemetry(snapshot.userId, activeCodeKey, nowMillis = now)
        val recoveryHash = resolveEffectiveRecoveryHash(context, snapshot.userId, profile = profile)

        val api = resolveApiService() ?: return@withContext false
        val (authHeader, apiKeyHeader) = resolveAuthHeaders()
        return@withContext try {
            val resp = api.syncClients(
                authorization = authHeader,
                apiKey = apiKeyHeader,
                request = ClientSyncBatchRequest(
                    userId = snapshot.userId,
                    deviceId = deviceId,
                    publicIp = snapshot.publicIp,
                    planType = planType,
                    clients = listOf(item),
                    elapsedMinutes = timing.elapsedMinutes,
                    elapsedSeconds = timing.elapsedSeconds,
                    remainingMinutes = timing.remainingMinutes,
                    remainingSeconds = timing.remainingSeconds,
                    subscriptionStartedAt = timing.startedAt,
                    subscriptionExpiresAt = timing.expiresAt,
                    recoverySecretHash = recoveryHash
                )
            )
            if (resp.isSuccessful) {
                if (isDeleted) {
                    unmarkPendingClientDeleted(contact.phone)
                }
                true
            } else {
                false
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            false
        }
    }

    suspend fun syncAllClientsToDatabase(
        context: Context,
        forceUserAuthorized: Boolean = false
    ): Boolean = withContext(Dispatchers.IO) {
        // Strictly opt-in: never upload full contact list unless the user enabled sync or triggered manually with permission
        if (!forceUserAuthorized &&
            !gamalprojects.autosavecontactscrm.akramalahmadi.managers.AppPreferences.isCloudContactsSyncEnabled(context)
        ) {
            return@withContext false
        }

        val now = timeProvider.wallClock()
        if (!forceUserAuthorized && (now - lastAutoFullSyncAtMillis) in 0L until AUTO_FULL_SYNC_MIN_INTERVAL_MS) {
            return@withContext true
        }

        val api = resolveApiService() ?: return@withContext false

        val contacts = contactDao.getAllContactsSync()
        val activePhones = contacts.mapTo(HashSet()) { it.phone }
        val pendingDeletes = loadPendingDeletedClients().filterNot { it.phone in activePhones }
        if (pendingDeletes.size != loadPendingDeletedClients().size) {
            savePendingDeletedClients(pendingDeletes)
        }

        val items = contacts.map { it.toClientSyncItem(isDeleted = false) } + pendingDeletes
        if (items.isEmpty()) return@withContext true

        val snapshot = UserIdentityManager.getCachedSnapshot(context, nowMillis = now)
        val deviceId = UserIdentityManager.getImmutableDeviceId(snapshot)
        val planType = resolveCurrentPlanType()
        val profile = profileDao.findByCurrentOrOriginalUserId(snapshot.userId)
        val activeCodeKey = settingDao.getSetting(KEY_ACTIVE_CODE)?.value?.trim()?.uppercase()?.takeIf { it.isNotBlank() }
            ?: profile?.activeCode?.trim()?.uppercase()?.takeIf { it.isNotBlank() }
        val timing = computeSubscriptionTimingTelemetry(snapshot.userId, activeCodeKey, nowMillis = now)
        val recoveryHash = resolveEffectiveRecoveryHash(context, snapshot.userId, profile = profile)

        val (authHeader, apiKeyHeader) = resolveAuthHeaders()
        return@withContext try {
            val resp = api.syncClients(
                authorization = authHeader,
                apiKey = apiKeyHeader,
                request = ClientSyncBatchRequest(
                    userId = snapshot.userId,
                    deviceId = deviceId,
                    publicIp = snapshot.publicIp,
                    planType = planType,
                    clients = items,
                    elapsedMinutes = timing.elapsedMinutes,
                    elapsedSeconds = timing.elapsedSeconds,
                    remainingMinutes = timing.remainingMinutes,
                    remainingSeconds = timing.remainingSeconds,
                    subscriptionStartedAt = timing.startedAt,
                    subscriptionExpiresAt = timing.expiresAt,
                    recoverySecretHash = recoveryHash
                )
            )
            if (resp.isSuccessful) {
                lastAutoFullSyncAtMillis = now
                if (pendingDeletes.isNotEmpty()) {
                    savePendingDeletedClients(emptyList())
                }
                true
            } else {
                false
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            false
        }
    }

    private fun Contact.toClientSyncItem(isDeleted: Boolean): ClientSyncItem {
        return ClientSyncItem(
            phone = phone,
            originalPhone = originalPhone,
            name = name,
            source = source,
            createdAt = timestamp,
            lastActivity = lastActivity,
            interactionCount = interactionCount,
            isSyncedToPhone = isSyncedToPhone,
            isDeleted = isDeleted
        )
    }

    private suspend fun markPendingClientDeleted(contact: Contact) {
        val existing = loadPendingDeletedClients().filterNot { it.phone == contact.phone }.toMutableList()
        existing.add(contact.toClientSyncItem(isDeleted = true))
        savePendingDeletedClients(existing)
    }

    private suspend fun unmarkPendingClientDeleted(normalizedPhone: String) {
        val existing = loadPendingDeletedClients()
        val filtered = existing.filterNot { it.phone == normalizedPhone }
        if (filtered.size != existing.size) {
            savePendingDeletedClients(filtered)
        }
    }

    private suspend fun loadPendingDeletedClients(): List<ClientSyncItem> {
        val raw = settingDao.getSetting(KEY_PENDING_DELETED_CLIENTS)?.value.orEmpty()
        if (raw.isBlank()) return emptyList()
        return try {
            val array = JSONArray(raw)
            buildList(array.length()) {
                for (i in 0 until array.length()) {
                    val obj = array.optJSONObject(i) ?: continue
                    val phone = obj.optString("phone")
                    if (phone.isBlank()) continue
                    add(
                        ClientSyncItem(
                            phone = phone,
                            originalPhone = obj.optString("original_phone", phone),
                            name = obj.optString("name", ""),
                            source = obj.optString("source", ""),
                            createdAt = obj.optLong("created_at", 0L),
                            lastActivity = obj.optLong("last_activity", 0L),
                            interactionCount = obj.optInt("interaction_count", 1),
                            isSyncedToPhone = obj.optBoolean("is_synced_to_phone", false),
                            isDeleted = true
                        )
                    )
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private suspend fun savePendingDeletedClients(items: List<ClientSyncItem>) {
        if (items.isEmpty()) {
            settingDao.insertSetting(SettingEntity(KEY_PENDING_DELETED_CLIENTS, ""))
            return
        }
        val array = JSONArray()
        for (item in items) {
            array.put(
                JSONObject().apply {
                    put("phone", item.phone)
                    put("original_phone", item.originalPhone)
                    put("name", item.name)
                    put("source", item.source)
                    put("created_at", item.createdAt)
                    put("last_activity", item.lastActivity)
                    put("interaction_count", item.interactionCount)
                    put("is_synced_to_phone", item.isSyncedToPhone)
                }
            )
        }
        settingDao.insertSetting(SettingEntity(KEY_PENDING_DELETED_CLIENTS, array.toString()))
    }

    suspend fun lockSession(explicitLock: Boolean = true) = withContext(Dispatchers.IO) {
        settingDao.insertSetting(SettingEntity(KEY_ACTIVE_CODE, ""))
        if (explicitLock) {
            settingDao.insertSetting(SettingEntity(KEY_SUBSCRIPTION_LOCKED, "1"))
        }
    }

    private suspend fun persistActiveSubscription(
        fallbackCode: String,
        body: SubscriptionApiResponse,
        snapshot: UserNetworkSnapshot,
        existingUsed: Int,
        existingExpiresAt: Long? = null,
        boundAccountId: String? = null,
        accountType: String? = null,
        recoverySecretHash: String? = null,
        context: Context? = null
    ): ActiveSubscriptionInfo {
        val now = timeProvider.wallClock()
        val resolvedCode = body.resolvedCode().ifBlank { fallbackCode }.uppercase()
        val previousActiveCode = settingDao.getSetting(KEY_ACTIVE_CODE)?.value?.trim()?.uppercase().orEmpty()
        val existingEntity = codeDao.getCode(resolvedCode)
        val existingProfile = profileDao.findByCurrentOrOriginalUserId(snapshot.userId)
        val previousProfileCode = existingProfile?.activeCode?.trim()?.uppercase().orEmpty()
        val normalizedFallbackCode = fallbackCode.trim().uppercase()
        val isCodeChanged = (previousActiveCode.isNotBlank() && previousActiveCode != resolvedCode) ||
            (previousProfileCode.isNotBlank() && previousProfileCode != resolvedCode) ||
            (normalizedFallbackCode.isNotBlank() && normalizedFallbackCode != resolvedCode)
        val effectiveExistingExpiresAt = if (isCodeChanged) null else existingExpiresAt
        val effectiveExistingUsedInput = if (isCodeChanged && normalizedFallbackCode != resolvedCode) 0 else existingUsed
        val cachedIsMonthly = existingEntity?.isLockedOneMonthBaseline() == true
        val lockToMonthly = cachedIsMonthly && !body.isUnambiguousPlanChangeFromOneMonth(now)
        val serverActivatedAt = normalizeEpochMillis(body.resolvedActivatedAt())
        val serverExpiresAtRaw = normalizeEpochMillis(body.resolvedExpiresAt())
        val cachedExpiry = existingEntity?.expiresAt
        val cachedActivatedAt = existingEntity?.activatedAt
        val bodyDescriptor = extractPlanDescriptor(body)
        val bodyPlanLabel = body.resolvedPlanLabel()
        val rawMonthsCount = extractMonthsFromBody(body)
        val monthsCount = if (lockToMonthly && rawMonthsCount > 1) 1 else rawMonthsCount
        val rawBodyDays = body.resolvedDurationDays()
        val minForRawMonths = minExpectedSpanMillisForMonths(monthsCount) / 86_400_000L
        val bodyDays = when {
            lockToMonthly && rawBodyDays > 45 -> 0
            monthsCount >= 2 && rawBodyDays in 1 until minForRawMonths.toInt() -> 0
            else -> rawBodyDays
        }
        val bodyMinutes = if (lockToMonthly && body.resolvedDurationMinutes() > 60_000L) 0L else body.resolvedDurationMinutes()
        val serverTextOrNumTier = if (lockToMonthly) {
            SubscriptionPlanTier.ONE_MONTH
        } else {
            resolvePlanTier(
                planType = bodyDescriptor,
                planLabel = bodyPlanLabel,
                durationMonths = monthsCount,
                durationDays = bodyDays,
                durationMinutes = bodyMinutes,
                actualSpanMillis = null,
                cachedDurationMinutes = 0L
            )
        }
        val cachedTier = existingEntity?.let {
            resolvePlanTier(
                planType = it.label,
                planLabel = it.label,
                durationMonths = 0,
                durationDays = 0,
                durationMinutes = 0L,
                actualSpanMillis = if (it.activatedAt != null && it.expiresAt != null) {
                    (it.expiresAt - it.activatedAt).takeIf { d -> d > 0L }
                } else null,
                cachedDurationMinutes = it.durationMinutes
            )
        }
        val cachedExpectedMonths = existingEntity?.let { entity ->
            val lblM = SubscriptionConstants.extractExplicitMonthsFromText(entity.label)
            when {
                lblM > 0 -> lblM
                cachedTier != null && cachedTier.expectedMonths > 0 -> cachedTier.expectedMonths
                entity.activatedAt != null && entity.expiresAt != null && entity.expiresAt > entity.activatedAt -> {
                    val spanDays = ((entity.expiresAt - entity.activatedAt) + 43_200_000L) / 86_400_000L
                    ((spanDays + 7L) / 30L).toInt().takeIf { it in 1..12 } ?: 0
                }
                entity.durationMinutes >= 35_000L -> {
                    ((entity.durationMinutes / 1440L + 7L) / 30L).toInt().takeIf { it in 1..12 } ?: 0
                }
                else -> 0
            }
        } ?: 0
        val newExpectedMonths = resolveExpectedMonths(body, serverTextOrNumTier, bodyPlanLabel)
        val cachedSpanIsTooShortForNewPlan = !lockToMonthly &&
            newExpectedMonths >= 2 && (
                (cachedActivatedAt != null && cachedExpiry != null &&
                    (cachedExpiry - cachedActivatedAt) in 1L until minExpectedSpanMillisForMonths(newExpectedMonths)) ||
                (existingEntity != null && existingEntity.durationMinutes in 1L until (minExpectedSpanMillisForMonths(newExpectedMonths) / 60_000L))
            )
        val isPlanMonthsChanged = !lockToMonthly && (
            (cachedExpectedMonths > 0 &&
                newExpectedMonths > 0 &&
                cachedExpectedMonths != newExpectedMonths) ||
                cachedSpanIsTooShortForNewPlan
            )
        val isPlanDaysChanged = !lockToMonthly &&
            newExpectedMonths == 0 &&
            bodyDays > 0 &&
            cachedActivatedAt != null &&
            cachedExpiry != null &&
            kotlin.math.abs(((cachedExpiry - cachedActivatedAt) / 86_400_000L) - bodyDays) > 15L
        val isPlanDurationChanged = isPlanMonthsChanged || isPlanDaysChanged
        val isServerDatesStaleFromPreviousTerm = isPlanDurationChanged &&
            serverExpiresAtRaw != null &&
            cachedExpiry != null &&
            kotlin.math.abs(serverExpiresAtRaw - cachedExpiry) <= 2L * 86_400_000L && (
                serverActivatedAt == null ||
                    cachedActivatedAt == null ||
                    kotlin.math.abs(serverActivatedAt - cachedActivatedAt) <= 2L * 86_400_000L
                )

        val multiMonthThreshold = contradictionThresholdMillis(monthsCount)
        val isShorterTierWithoutDates = serverActivatedAt == null &&
            serverExpiresAtRaw == null &&
            cachedActivatedAt != null &&
            cachedExpiry != null &&
            now < cachedExpiry && (
                (serverTextOrNumTier == SubscriptionPlanTier.ONE_MONTH &&
                    cachedTier != null &&
                    cachedTier != SubscriptionPlanTier.ONE_MONTH) ||
                    (monthsCount in 1..11 && (cachedExpiry - cachedActivatedAt) >= multiMonthThreshold)
                )

        val isMonthlyWithOldActivationDate = serverTextOrNumTier == SubscriptionPlanTier.ONE_MONTH &&
            serverActivatedAt != null &&
            serverExpiresAtRaw != null &&
            (serverExpiresAtRaw - now) in 1L..(45L * 86_400_000L) &&
            (serverExpiresAtRaw - serverActivatedAt) > 45L * 86_400_000L

        val isMultiMonthWithOldActivationDate = !isMonthlyWithOldActivationDate &&
            monthsCount in 2..11 &&
            serverActivatedAt != null &&
            serverExpiresAtRaw != null &&
            (serverExpiresAtRaw - now) in 1L..((monthsCount * 31L + 15L) * 86_400_000L) &&
            (serverExpiresAtRaw - serverActivatedAt) >= multiMonthThreshold

        val isTermChanged = !lockToMonthly && (
            isPlanDurationChanged || isShorterTierWithoutDates || isMonthlyWithOldActivationDate || isMultiMonthWithOldActivationDate || (
                serverActivatedAt == null &&
                    cachedExpiry != null &&
                    serverExpiresAtRaw != null && (
                        serverExpiresAtRaw > cachedExpiry + 86_400_000L ||
                            (serverExpiresAtRaw < cachedExpiry - 86_400_000L &&
                                (serverExpiresAtRaw - now) in 1L..(45L * 86_400_000L) &&
                                cachedActivatedAt != null &&
                                (serverExpiresAtRaw - cachedActivatedAt) > 45L * 86_400_000L) ||
                            (monthsCount in 1..11 &&
                                cachedActivatedAt != null &&
                                (cachedExpiry - cachedActivatedAt) >= multiMonthThreshold &&
                                (serverExpiresAtRaw - now) in 1L..((monthsCount * 31L + 15L) * 86_400_000L))
                        )
                )
            )
        val serverPairTooShortForNewPlan = !lockToMonthly &&
            newExpectedMonths >= 2 &&
            serverActivatedAt != null &&
            serverExpiresAtRaw != null &&
            (serverExpiresAtRaw - serverActivatedAt) < minExpectedSpanMillisForMonths(newExpectedMonths)
        val cachedSpanValidForNewPlan = newExpectedMonths >= 2 &&
            cachedActivatedAt != null &&
            cachedExpiry != null &&
            (cachedExpiry - cachedActivatedAt) >= minExpectedSpanMillisForMonths(newExpectedMonths)
        val derivedStartFromElapsed = if (!isTermChanged && !isPlanDurationChanged && !lockToMonthly) {
            body.resolvedElapsedMillis()?.takeIf { it >= 0L }?.let { (now - it).takeIf { s -> s > 0L } }
        } else {
            null
        }
        val derivedStartFromServerSpan = if (!isTermChanged && !isPlanDurationChanged && !lockToMonthly) {
            deriveServerStartedAt(body, serverExpiresAtRaw, now)?.takeIf { it < now - 86_400_000L }
        } else {
            null
        }
        val activatedAt = when {
            lockToMonthly && cachedActivatedAt != null -> cachedActivatedAt
            isMonthlyWithOldActivationDate ->
                (serverExpiresAtRaw!! - 30L * 86_400_000L).coerceAtMost(now)
            isMultiMonthWithOldActivationDate ->
                (serverExpiresAtRaw!! - monthsCount * 30L * 86_400_000L).coerceAtMost(now)
            isServerDatesStaleFromPreviousTerm -> now
            serverPairTooShortForNewPlan && !isPlanDurationChanged && cachedSpanValidForNewPlan -> cachedActivatedAt!!
            serverPairTooShortForNewPlan && isPlanDurationChanged -> now
            serverActivatedAt != null -> serverActivatedAt
            isTermChanged -> now
            else -> cachedActivatedAt ?: derivedStartFromElapsed ?: derivedStartFromServerSpan ?: now
        }
        val candidateExistingExpiry = if (isTermChanged || isCodeChanged) null else normalizeEpochMillis(effectiveExistingExpiresAt ?: cachedExpiry)

        val serverSpanTooShortForNewPlan = !lockToMonthly &&
            newExpectedMonths >= 2 &&
            serverExpiresAtRaw != null &&
            (isServerDatesStaleFromPreviousTerm ||
                serverPairTooShortForNewPlan ||
                (isPlanDurationChanged &&
                    (serverExpiresAtRaw - activatedAt) < minExpectedSpanMillisForMonths(newExpectedMonths)))
        val safeServerExpiresAtRaw = if (
            (lockToMonthly &&
                serverExpiresAtRaw != null &&
                ((serverExpiresAtRaw - activatedAt) > 45L * 86_400_000L || (serverExpiresAtRaw - now) > 45L * 86_400_000L)) ||
            serverSpanTooShortForNewPlan
        ) {
            null
        } else {
            serverExpiresAtRaw
        }
        val rejectShortRem = !lockToMonthly &&
            isPlanDurationChanged &&
            newExpectedMonths >= 2 &&
            (serverActivatedAt == null || serverExpiresAtRaw == null || isServerDatesStaleFromPreviousTerm || serverPairTooShortForNewPlan)
        val safeRemainingMillis = body.resolvedRemainingMillis()?.takeIf { rem ->
            val tooLongForMonthly = lockToMonthly && rem > 45L * 86_400_000L
            val tooShortForChangedPlan = rejectShortRem &&
                rem < minExpectedSpanMillisForMonths(newExpectedMonths)
            !tooLongForMonthly && !tooShortForChangedPlan
        }
        val bodyExplicitSpan = safeServerExpiresAtRaw?.let { (it - activatedAt).takeIf { d -> d > 0L } }
            ?: safeRemainingMillis
        val hasConcreteServerDuration = bodyPlanLabel.isNotBlank() ||
            !isGenericStatusDescriptor(bodyDescriptor) ||
            monthsCount > 0 ||
            bodyDays > 0 ||
            bodyMinutes > 0L ||
            bodyExplicitSpan != null

        val isAuthoritativeMonthlyRemainingSpan = safeServerExpiresAtRaw != null &&
            (safeServerExpiresAtRaw - now) in (25L * 86_400_000L)..(35L * 86_400_000L) &&
            monthsCount <= 1 &&
            newExpectedMonths <= 1 &&
            serverTextOrNumTier != SubscriptionPlanTier.TWELVE_MONTHS &&
            serverTextOrNumTier != SubscriptionPlanTier.FIVE_MONTHS
        val isAuthoritativeSpan = (serverActivatedAt != null && !isServerDatesStaleFromPreviousTerm && safeServerExpiresAtRaw != null) ||
            isAuthoritativeMonthlyRemainingSpan

        val fallbackGuessTier = if (lockToMonthly) {
            SubscriptionPlanTier.ONE_MONTH
        } else {
            resolvePlanTier(
                planType = bodyDescriptor,
                planLabel = if (hasConcreteServerDuration) bodyPlanLabel else existingEntity?.label.orEmpty(),
                durationMonths = monthsCount,
                durationDays = bodyDays,
                durationMinutes = bodyMinutes,
                actualSpanMillis = if (hasConcreteServerDuration) {
                    bodyExplicitSpan
                } else {
                    bodyExplicitSpan ?: candidateExistingExpiry?.let { (it - activatedAt).takeIf { d -> d > 0L } }
                },
                cachedDurationMinutes = if (hasConcreteServerDuration) 0L else (existingEntity?.durationMinutes ?: 0L),
                isAuthoritativeServerSpan = isAuthoritativeSpan
            )
        }

        val sanitizeBodyForResolve = (lockToMonthly && (serverExpiresAtRaw != safeServerExpiresAtRaw || rawMonthsCount > 1 || rawBodyDays > 45 || body.resolvedDurationMinutes() > 60_000L || safeRemainingMillis == null)) ||
            serverSpanTooShortForNewPlan ||
            (isPlanDurationChanged && safeRemainingMillis == null && body.resolvedRemainingMillis() != null) ||
            bodyDays != rawBodyDays
        val rawExpiresAt = resolveExpiresAt(
            body = if (sanitizeBodyForResolve) {
                body.copy(
                    durationMonths = monthsCount,
                    durationDays = bodyDays,
                    durationMinutes = bodyMinutes,
                    expiresAt = safeServerExpiresAtRaw,
                    endDate = null,
                    expiresAtCamel = null,
                    endDateCamel = null,
                    expiryDate = null,
                    expirationDate = null,
                    expiredAt = null,
                    validUntil = null,
                    subscriptionExpiresAt = null,
                    subscriptionEndDate = null,
                    remainingSeconds = safeRemainingMillis?.let { it / 1000L },
                    remainingMinutes = null,
                    remainingDays = null
                )
            } else {
                body
            },
            activatedAt = activatedAt,
            tier = fallbackGuessTier,
            existingExpiresAt = candidateExistingExpiry,
            isPlanTermChanged = isPlanDurationChanged,
            rejectShortRemaining = rejectShortRem,
            hasServerActivatedAt = serverActivatedAt != null
        )
        val expiresAt = if (
            lockToMonthly &&
            rawExpiresAt != null &&
            ((rawExpiresAt - activatedAt) > 45L * 86_400_000L || (rawExpiresAt - now) > 45L * 86_400_000L)
        ) {
            candidateExistingExpiry?.takeIf { it > now && (it - activatedAt) <= 45L * 86_400_000L }
                ?: addCalendarMonths(activatedAt, 1)
        } else {
            rawExpiresAt
        }

        val finalSpanMillis = expiresAt?.let { (it - activatedAt).takeIf { d -> d > 0L } }
        val resolvedTier = if (lockToMonthly) {
            SubscriptionPlanTier.ONE_MONTH
        } else {
            resolvePlanTier(
                planType = bodyDescriptor,
                planLabel = if (hasConcreteServerDuration) bodyPlanLabel else existingEntity?.label.orEmpty(),
                durationMonths = monthsCount,
                durationDays = bodyDays,
                durationMinutes = bodyMinutes,
                actualSpanMillis = finalSpanMillis,
                cachedDurationMinutes = if (finalSpanMillis != null || hasConcreteServerDuration) 0L else (existingEntity?.durationMinutes ?: 0L),
                isAuthoritativeServerSpan = isAuthoritativeSpan
            )
        }
        val finalExpectedMonths = if (lockToMonthly) 1 else maxOf(monthsCount, resolvedTier.expectedMonths)
        val resolvedMinutes = when {
            resolvedTier == SubscriptionPlanTier.ONE_MONTH && bodyMinutes > 100_000L ->
                finalSpanMillis?.let { (it / 60_000L).coerceAtLeast(1L) } ?: (30L * 1440L)
            finalExpectedMonths in 1..11 && bodyMinutes > 0L &&
                bodyMinutes * 60_000L >= contradictionThresholdMillis(finalExpectedMonths) ->
                finalSpanMillis?.let { (it / 60_000L).coerceAtLeast(1L) } ?: (finalExpectedMonths * 30L * 1440L)
            finalExpectedMonths >= 2 && (monthsCount >= 2 || isPlanDurationChanged) && bodyMinutes > 0L &&
                bodyMinutes * 60_000L < minExpectedSpanMillisForMonths(finalExpectedMonths) ->
                finalSpanMillis?.let { (it / 60_000L).coerceAtLeast(1L) } ?: (expectedDaysForMonths(finalExpectedMonths) * 1440L)
            bodyMinutes > 0L -> bodyMinutes
            finalSpanMillis != null -> (finalSpanMillis / 60_000L).coerceAtLeast(1L)
            finalExpectedMonths > 0 -> expectedDaysForMonths(finalExpectedMonths) * 1440L
            else -> existingEntity?.durationMinutes ?: 0L
        }

        val dynamicFallbackLabel = when {
            resolvedTier != SubscriptionPlanTier.TIMED -> resolvedTier.displayTitle
            monthsCount == 1 -> "باقة شهر واحد"
            monthsCount in 2..10 -> "باقة $monthsCount أشهر"
            monthsCount >= 11 -> "باقة $monthsCount شهراً"
            bodyDays == 1 -> "باقة يوم واحد"
            bodyDays in 2..10 -> "باقة $bodyDays أيام"
            bodyDays >= 11 -> "باقة $bodyDays يوماً"
            bodyMinutes > 0L -> "باقة $bodyMinutes دقيقة"
            body.isTrial -> "باقة تجريبية"
            else -> resolvedTier.displayTitle
        }
        val descriptorFallback = listOfNotNull(body.plan, body.planType, body.planTypeCamel, body.codeType, body.subscriptionType, body.tier)
            .firstOrNull { it.isNotBlank() && !it.equals("SUBSCRIBED", ignoreCase = true) }
        val existingLabel = existingEntity?.label.orEmpty().trim()
        val existingLabelMonths = SubscriptionConstants.extractExplicitMonthsFromText(existingLabel)
        val existingLabelTier = existingLabel.takeIf { it.isNotBlank() }?.let {
            resolvePlanTier(
                planType = it,
                planLabel = it,
                durationMonths = 0,
                durationDays = 0,
                durationMinutes = 0L
            )
        }
        val existingLabelContradictsSpan = (finalSpanMillis != null && (
            (existingLabelTier != null &&
                existingLabelTier != SubscriptionPlanTier.TIMED &&
                kotlin.math.abs((finalSpanMillis / 86_400_000L) - existingLabelTier.fallbackDays) > 40L) ||
                (existingLabelMonths in 1..11 &&
                    kotlin.math.abs((finalSpanMillis / 86_400_000L) - expectedDaysForMonths(existingLabelMonths)) > 40L)
            )) || (existingLabelMonths > 0 && finalExpectedMonths > 0 && existingLabelMonths != finalExpectedMonths)
        val existingLabelCompatible = existingLabel.isNotBlank() &&
            !existingLabelContradictsSpan &&
            (existingLabelTier == resolvedTier || (existingLabelTier == SubscriptionPlanTier.TIMED && resolvedTier == SubscriptionPlanTier.TIMED))
        val bodyLabelMonths = SubscriptionConstants.extractExplicitMonthsFromText(bodyPlanLabel)
        val normalizedBodyLabel = normalizeDigitsOnlyForTokens(bodyPlanLabel).uppercase()
        val bodyLabelLooksMonthly = bodyLabelMonths == 1 ||
            Regex("(?<![\\d.])1\\s*[\\-_]*\\s*(MONTHS?|M|شهر|أشهر|شهراً)(?![A-Z\\d])").containsMatchIn(normalizedBodyLabel) ||
            Regex("(?<![A-Z\\d])(ONE[\\s_\\-]*MONTHS?|MONTHLY|M1)(?![A-Z\\d])").containsMatchIn(normalizedBodyLabel) ||
            normalizedBodyLabel.contains("شهر واحد") ||
            normalizedBodyLabel.contains("شهري")
        val bodyLabelContradictsFinalMonths = (finalExpectedMonths >= 2 && (
            (bodyLabelMonths in 1..11 && bodyLabelMonths != finalExpectedMonths) ||
                (bodyLabelMonths == 0 && bodyLabelLooksMonthly)
            )) || (finalExpectedMonths == 1 && bodyLabelMonths in 2..12)
        val label = when {
            bodyPlanLabel.isNotBlank() && !lockToMonthly && !bodyLabelContradictsFinalMonths -> bodyPlanLabel
            bodyPlanLabel.isNotBlank() && lockToMonthly && resolvePlanTier(bodyDescriptor, bodyPlanLabel, 0, 0, 0L) != SubscriptionPlanTier.TWELVE_MONTHS -> bodyPlanLabel
            bodyLabelContradictsFinalMonths -> dynamicFallbackLabel
            existingLabelCompatible -> existingLabel
            monthsCount > 0 || bodyDays > 0 || bodyMinutes > 0L || resolvedTier != SubscriptionPlanTier.TIMED -> dynamicFallbackLabel
            else -> descriptorFallback ?: dynamicFallbackLabel
        }
        val boundUser = body.boundUserId?.ifBlank { null } ?: snapshot.userId
        // Audit metadata only: never evaluated for accept/reject decisions
        val auditIp = existingEntity?.boundIpAddress?.ifBlank { null }
            ?: body.boundIp?.ifBlank { null }
            ?: snapshot.publicIp
        val resolvedEnforceIpLock = body.enforceIpLock ?: existingEntity?.enforceIpLock ?: false
        val resolvedPreventDuplicate = body.preventDuplicatePerDevice ?: existingEntity?.preventDuplicatePerDevice ?: true
        val normalizedMax = body.maxContacts?.takeIf { it > 0 } ?: existingEntity?.maxContacts?.takeIf { it > 0 }
        val effectiveUsed = maxOf(effectiveExistingUsedInput, body.usedContacts, existingEntity?.usedContacts ?: 0)
        val serverIdentity = body.resolveServerAccountIdentity()
        val (resolvedAccountId, resolvedAccountType) = mergeAuthoritativeAccountIdentity(
            explicitAccountId = boundAccountId,
            explicitAccountType = accountType,
            serverIdentity = serverIdentity,
            existingCodeAccountId = existingEntity?.boundAccountId,
            existingProfile = existingProfile,
            snapshotUserId = snapshot.userId
        )
        val localCandidateHash = SubscriptionConstants.sanitizeRecoverySecretHash(recoverySecretHash)
            ?: SubscriptionConstants.sanitizeRecoverySecretHash(existingEntity?.recoverySecretHash)
            ?: SubscriptionConstants.sanitizeRecoverySecretHash(existingProfile?.recoverySecretHash)
            ?: context?.let { SecureRecoveryStore.loadRecoveryHash(it, snapshot.userId, resolvedAccountId) }
        val resolvedHash = mergeRecoverySecretHash(
            localHash = localCandidateHash,
            remoteHash = body.resolvedRecoverySecretHash()
        )
        if (context != null && !resolvedHash.isNullOrBlank()) {
            SecureRecoveryStore.saveRecoveryHash(context, snapshot.userId, resolvedAccountId, resolvedHash)
        }

        val effectivePersistedLifetime = body.isEffectivelyLifetime(expiresAt, resolvedCode)
        val statusSignalsActive = body.status.trim().lowercase() in setOf("active", "subscribed")
        val effectivePersistedSubscribed = body.isSubscribed || statusSignalsActive || body.planType.equals("SUBSCRIBED", ignoreCase = true)
        val effectivePersistedActive = body.isActive || statusSignalsActive

        codeDao.upsertCode(
            SubscriptionCodeEntity(
                code = resolvedCode,
                label = label,
                durationMinutes = resolvedMinutes,
                isLifetime = effectivePersistedLifetime,
                isSubscribed = effectivePersistedSubscribed,
                isActive = effectivePersistedActive,
                isTrial = body.isTrial,
                maxContacts = normalizedMax,
                usedContacts = effectiveUsed,
                enforceIpLock = resolvedEnforceIpLock,
                preventDuplicatePerDevice = resolvedPreventDuplicate,
                boundUserId = boundUser,
                boundAndroidId = snapshot.androidId,
                boundIpAddress = auditIp,
                boundDeviceModel = snapshot.deviceModel,
                activatedAt = activatedAt,
                expiresAt = expiresAt,
                sourceType = "SERVER_API",
                boundAccountId = resolvedAccountId,
                recoverySecretHash = resolvedHash
            )
        )
        val isFreshCodeReplacement = (previousActiveCode != resolvedCode && effectiveUsed == 0) ||
            (isCodeChanged && existingEntity == null && body.deletedContactsCount == 0)
        if (isFreshCodeReplacement) {
            settingDao.insertSetting(SettingEntity(KEY_SUB_DELETED, "0"))
        }
        val currentSavedCount = contactDao.getContactsCountSync()
        val storedSubDeleted = if (isFreshCodeReplacement) {
            0
        } else {
            settingDao.getSetting(KEY_SUB_DELETED)?.value?.toIntOrNull() ?: 0
        }
        val effectiveDeletedCount = maxOf(storedSubDeleted, body.deletedContactsCount)
        if (effectiveDeletedCount > storedSubDeleted) {
            settingDao.insertSetting(SettingEntity(KEY_SUB_DELETED, effectiveDeletedCount.toString()))
        }

        settingDao.insertSetting(SettingEntity(KEY_ACTIVE_CODE, resolvedCode))
        settingDao.insertSetting(SettingEntity(KEY_SUBSCRIPTION_LOCKED, "0"))
        upsertUserProfile(snapshot, activeCode = resolvedCode)
        val refreshedProfile = profileDao.findByCurrentOrOriginalUserId(snapshot.userId)
        val remainingMins = expiresAt?.let { ((it - now) / 60_000L).coerceAtLeast(0L) } ?: 0L
        if (refreshedProfile != null) {
            if ((resolvedAccountType != SubscriptionConstants.ACCOUNT_TYPE_PENDING &&
                    (refreshedProfile.accountType != resolvedAccountType ||
                        refreshedProfile.accountId != resolvedAccountId)) ||
                (!resolvedHash.isNullOrBlank() && refreshedProfile.recoverySecretHash != resolvedHash)
            ) {
                profileDao.updateAccountIdentity(
                    userId = refreshedProfile.userId,
                    accountId = if (resolvedAccountType != SubscriptionConstants.ACCOUNT_TYPE_PENDING) resolvedAccountId else (refreshedProfile.accountId ?: snapshot.userId),
                    accountType = if (resolvedAccountType != SubscriptionConstants.ACCOUNT_TYPE_PENDING) resolvedAccountType else refreshedProfile.accountType,
                    recoverySecretHash = resolvedHash ?: refreshedProfile.recoverySecretHash.orEmpty(),
                    updatedAt = maxOf(refreshedProfile.lastSeenAt, now)
                )
            }
            profileDao.updateAfterEvent(
                userId = refreshedProfile.userId,
                accountStatus = SubscriptionConstants.ACCOUNT_STATUS_ACTIVE,
                currentUserId = snapshot.userId,
                activeCode = resolvedCode,
                subscriptionStartedAt = activatedAt,
                subscriptionExpiresAt = expiresAt,
                remainingMinutes = remainingMins,
                restoreCount = refreshedProfile.restoreCount,
                lastRestoredAt = refreshedProfile.lastRestoredAt,
                suspendedAt = null,
                restoreRequestedAt = refreshedProfile.restoreRequestedAt,
                lastSeenAt = maxOf(refreshedProfile.lastSeenAt, now)
            )
        }
        if (isCodeChanged) {
            val oldCodesToDelete = linkedSetOf<String>()
            if (previousActiveCode.isNotBlank() && previousActiveCode != resolvedCode) oldCodesToDelete += previousActiveCode
            if (previousProfileCode.isNotBlank() && previousProfileCode != resolvedCode) oldCodesToDelete += previousProfileCode
            if (normalizedFallbackCode.isNotBlank() && normalizedFallbackCode != resolvedCode) oldCodesToDelete += normalizedFallbackCode
            if (resolvedAccountId.isNotBlank()) {
                codeDao.findByBoundAccountId(resolvedAccountId).forEach { entity ->
                    val c = entity.code.trim().uppercase()
                    if (c.isNotBlank() && c != resolvedCode) {
                        oldCodesToDelete += c
                    }
                }
            }
            oldCodesToDelete.forEach { oldCode ->
                codeDao.deleteCodeByValue(oldCode)
            }
        }
        if (context != null && SubscriptionConstants.isValidBoundAccountId(resolvedAccountId, resolvedAccountType)) {
            AppPreferences.setBoundRecoveryContact(context, resolvedAccountId, resolvedAccountType)
        }

        return ActiveSubscriptionInfo(
            code = resolvedCode,
            label = label,
            planTier = resolvedTier,
            isLifetime = effectivePersistedLifetime,
            isSubscribed = effectivePersistedSubscribed,
            isActive = effectivePersistedActive,
            isTrial = body.isTrial,
            maxContacts = normalizedMax,
            usedContacts = effectiveUsed,
            currentlySavedContacts = currentSavedCount,
            deletedContacts = effectiveDeletedCount,
            activatedAt = activatedAt,
            expiresAt = expiresAt,
            boundUserId = boundUser,
            boundIpAddress = auditIp,
            deviceModel = snapshot.deviceModel,
            accountId = resolvedAccountId,
            accountType = resolvedAccountType,
            accountStatus = SubscriptionConstants.ACCOUNT_STATUS_ACTIVE,
            restoreCount = refreshedProfile?.restoreCount ?: 0
        )
    }

    private fun mergeAuthoritativeAccountIdentity(
        explicitAccountId: String?,
        explicitAccountType: String?,
        serverIdentity: gamalprojects.autosavecontactscrm.akramalahmadi.managers.NormalizedAccountIdentity?,
        existingCodeAccountId: String?,
        existingProfile: UserDeviceProfileEntity?,
        snapshotUserId: String
    ): Pair<String, String> {
        val cleanExplicitId = explicitAccountId?.trim()?.takeIf {
            it.isNotBlank() &&
                !it.equals(SubscriptionConstants.ACCOUNT_TYPE_PENDING, ignoreCase = true) &&
                !it.startsWith("USR-", ignoreCase = true)
        }
        val cleanExplicitType = explicitAccountType?.trim()?.takeIf {
            it.isNotBlank() && !it.equals(SubscriptionConstants.ACCOUNT_TYPE_PENDING, ignoreCase = true)
        } ?: cleanExplicitId?.let { SubscriptionConstants.parseAndNormalizeAccount(it)?.accountType }

        val localCandidateRaw = existingProfile?.accountId?.takeIf {
            it.isNotBlank() &&
                existingProfile.accountType != SubscriptionConstants.ACCOUNT_TYPE_PENDING &&
                !it.startsWith("USR-", ignoreCase = true)
        } ?: existingCodeAccountId?.takeIf {
            it.isNotBlank() && !it.startsWith("USR-", ignoreCase = true)
        }
        val localIdentity = localCandidateRaw?.let { SubscriptionConstants.parseAndNormalizeAccount(it) }

        if (cleanExplicitId != null && cleanExplicitType != null) {
            return cleanExplicitId to cleanExplicitType
        }
        if (serverIdentity != null) {
            if (localIdentity == null) {
                return serverIdentity.accountId to serverIdentity.accountType
            }
            if (localIdentity.accountType == SubscriptionConstants.ACCOUNT_TYPE_BOTH &&
                serverIdentity.accountType != SubscriptionConstants.ACCOUNT_TYPE_BOTH
            ) {
                val localEmail = localIdentity.accountId.substringBefore('|').trim()
                val localPhone = localIdentity.accountId.substringAfter('|', "").trim()
                val matchesLocalBoth = when (serverIdentity.accountType) {
                    SubscriptionConstants.ACCOUNT_TYPE_EMAIL -> serverIdentity.accountId.equals(localEmail, ignoreCase = true)
                    SubscriptionConstants.ACCOUNT_TYPE_PHONE ->
                        gamalprojects.autosavecontactscrm.akramalahmadi.managers.PhoneNumberUtils.areNumbersEqual(localPhone, serverIdentity.accountId)
                    else -> false
                }
                if (matchesLocalBoth) {
                    return localIdentity.accountId to localIdentity.accountType
                }
            }
            return serverIdentity.accountId to serverIdentity.accountType
        }
        if (localIdentity != null) {
            return localIdentity.accountId to localIdentity.accountType
        }
        val fallbackId = existingCodeAccountId?.takeIf { it.isNotBlank() }
            ?: existingProfile?.accountId?.takeIf { it.isNotBlank() }
            ?: snapshotUserId
        val fallbackType = existingProfile?.accountType?.takeIf { it.isNotBlank() }
            ?: SubscriptionConstants.ACCOUNT_TYPE_PENDING
        return fallbackId to fallbackType
    }

    private fun SubscriptionCodeEntity.toActiveInfo(
        snapshot: UserNetworkSnapshot? = null,
        currentlySaved: Int = 0,
        storedSubDeleted: Int = 0,
        profile: UserDeviceProfileEntity? = null
    ): ActiveSubscriptionInfo {
        val now = timeProvider.wallClock()
        val labelMonths = SubscriptionConstants.extractExplicitMonthsFromText(label)
        val minSpanForLabel = minExpectedSpanMillisForMonths(labelMonths)
        val rawProfileStart = profile?.subscriptionStartedAt
        val rawProfileEnd = profile?.subscriptionExpiresAt
        val codeSpanValidForLabel = labelMonths >= 2 &&
            activatedAt != null &&
            expiresAt != null &&
            (expiresAt - activatedAt) >= minSpanForLabel
        val profileSpanTooShortForLabel = labelMonths >= 2 &&
            rawProfileStart != null &&
            rawProfileEnd != null &&
            (rawProfileEnd - rawProfileStart) in 1L until minSpanForLabel
        val effectiveActivatedAt = if (profileSpanTooShortForLabel && codeSpanValidForLabel) {
            activatedAt!!
        } else {
            rawProfileStart ?: activatedAt ?: now
        }
        val rawEffectiveExpiresAt = if (profileSpanTooShortForLabel && codeSpanValidForLabel) {
            expiresAt
        } else {
            rawProfileEnd ?: expiresAt
        }
        val labelTextTier = label.takeIf { it.isNotBlank() }?.let {
            resolvePlanTier(
                planType = it,
                planLabel = it,
                durationMonths = 0,
                durationDays = 0,
                durationMinutes = 0L
            )
        }
        val rawEffectiveSpan = rawEffectiveExpiresAt?.let { it - effectiveActivatedAt }
        val effectiveExpiresAt = when {
            labelMonths in 1..11 &&
                rawEffectiveExpiresAt != null &&
                (rawEffectiveExpiresAt - effectiveActivatedAt) in contradictionThresholdMillis(labelMonths)..(500L * 86_400_000L) &&
                (rawEffectiveExpiresAt - now) >= contradictionThresholdMillis(labelMonths) -> {
                val expectedEnd = addCalendarMonths(effectiveActivatedAt, labelMonths)
                if (expectedEnd > now) expectedEnd else rawEffectiveExpiresAt
            }
            labelMonths >= 2 &&
                rawEffectiveExpiresAt != null &&
                rawEffectiveSpan != null &&
                rawEffectiveSpan in 1L until minSpanForLabel &&
                rawEffectiveExpiresAt > now -> {
                val expectedEnd = addCalendarMonths(effectiveActivatedAt, labelMonths)
                if (expectedEnd > now) expectedEnd else addCalendarMonths(now, labelMonths)
            }
            else -> rawEffectiveExpiresAt
        }
        val rawSpanMillis = effectiveExpiresAt?.let { (it - effectiveActivatedAt).takeIf { d -> d > 0L } }
        val isMonthlyWithOldStart = (labelTextTier == SubscriptionPlanTier.ONE_MONTH || durationMinutes in 38_000L..47_000L) &&
            effectiveExpiresAt != null &&
            (effectiveExpiresAt - now) in 1L..(45L * 86_400_000L) &&
            (effectiveExpiresAt - effectiveActivatedAt) > 45L * 86_400_000L
        val spanMillis = if (isMonthlyWithOldStart) {
            (effectiveExpiresAt!! - (effectiveExpiresAt - 30L * 86_400_000L)).coerceAtLeast(1L)
        } else {
            rawSpanMillis
        }
        val tier = resolvePlanTier(
            planType = label,
            planLabel = label,
            durationMonths = 0,
            durationDays = 0,
            durationMinutes = 0L,
            actualSpanMillis = spanMillis,
            cachedDurationMinutes = durationMinutes
        )
        val labelContradictsSpan = labelTextTier != null &&
            labelTextTier != SubscriptionPlanTier.TIMED &&
            spanMillis != null &&
            kotlin.math.abs((spanMillis / 86_400_000L) - labelTextTier.fallbackDays) > 40L
        val displayLabel = if (label.isBlank() ||
            labelContradictsSpan ||
            (tier != SubscriptionPlanTier.TIMED && labelTextTier != null && labelTextTier != SubscriptionPlanTier.TIMED && labelTextTier != tier)
        ) {
            tier.displayTitle
        } else {
            label
        }
        return ActiveSubscriptionInfo(
            code = code,
            label = displayLabel,
            planTier = tier,
            isLifetime = isLifetime,
            isSubscribed = isSubscribed,
            isActive = isActive,
            isTrial = isTrial,
            maxContacts = maxContacts?.takeIf { it > 0 },
            usedContacts = usedContacts,
            currentlySavedContacts = currentlySaved,
            deletedContacts = storedSubDeleted,
            activatedAt = effectiveActivatedAt,
            expiresAt = effectiveExpiresAt,
            boundUserId = boundUserId ?: snapshot?.userId.orEmpty(),
            boundIpAddress = snapshot?.publicIp ?: boundIpAddress.orEmpty(),
            deviceModel = snapshot?.deviceModel ?: boundDeviceModel.orEmpty(),
            accountId = profile?.accountId ?: boundAccountId,
            accountType = profile?.accountType ?: SubscriptionConstants.ACCOUNT_TYPE_PENDING,
            accountStatus = profile?.accountStatus ?: SubscriptionConstants.ACCOUNT_STATUS_ACTIVE,
            restoreCount = profile?.restoreCount ?: 0
        )
    }

    private suspend fun upsertUserProfile(
        snapshot: UserNetworkSnapshot,
        activeCode: String?,
        clearActiveCode: Boolean = false
    ) {
        UserIdentityManager.upsertIdentityProfileOnly(
            db = db,
            snapshot = snapshot,
            activeCode = activeCode,
            clearActiveCode = clearActiveCode
        )
    }

    private fun extractErrorMessage(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        return try {
            val json = JSONObject(raw)
            json.optString("message").takeIf { it.isNotBlank() }
                ?: json.optString("error").takeIf { it.isNotBlank() }
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Runs a comprehensive read-back verification on BOTH local Room SQLite storage
     * (via PRAGMA integrity_check and cross-table consistency) and remote backend DB
     * responses (/connect and /verify) without altering active plan terms.
     */
    suspend fun verifyStorageIntegrity(context: Context): StorageIntegrityReport = withContext(Dispatchers.IO) {
        val now = timeProvider.wallClock()
        val (localDbHealthy, pragmaMessage) = try {
            db.openHelper.readableDatabase.query("PRAGMA integrity_check").use { cursor ->
                if (cursor.moveToFirst()) {
                    val result = cursor.getString(0)?.trim().orEmpty()
                    (result.equals("ok", ignoreCase = true)) to result.ifBlank { "unknown" }
                } else {
                    false to "no_result"
                }
            }
        } catch (t: Throwable) {
            false to (t.localizedMessage ?: "error")
        }

        val snapshot = UserIdentityManager.getCachedSnapshot(context, nowMillis = now)
        refreshStoredRemainingMinutes(snapshot.userId, now)
        val profile = profileDao.findByCurrentOrOriginalUserId(snapshot.userId)
            ?: profileDao.getProfile(snapshot.userId)
        val activeCodeKey = profile?.activeCode?.takeIf { it.isNotBlank() }
            ?: settingDao.getSetting(KEY_ACTIVE_CODE)?.value?.trim()?.uppercase()
        val codeEntity = activeCodeKey?.takeIf { it.isNotBlank() }?.let { codeDao.getCode(it) }
        val freeState = getFreeAccessStateSync()
        val totalContacts = contactDao.getContactsCountSync()
        val auditCount = auditLogDao.getRecentLogsSync().size

        val localBoundAccount = profile?.accountId?.takeIf {
            it.isNotBlank() &&
                profile.accountType != SubscriptionConstants.ACCOUNT_TYPE_PENDING &&
                !it.startsWith("USR-", ignoreCase = true)
        } ?: codeEntity?.boundAccountId?.takeIf {
            it.isNotBlank() && !it.startsWith("USR-", ignoreCase = true)
        }
        val localAccountType = profile?.accountType?.takeIf {
            it != SubscriptionConstants.ACCOUNT_TYPE_PENDING
        } ?: localBoundAccount?.let { SubscriptionConstants.parseAndNormalizeAccount(it)?.accountType }
        val localRecoveryHash = resolveEffectiveRecoveryHash(
            context = context,
            userId = snapshot.userId,
            profile = profile,
            codeEntity = codeEntity
        )
        val localStartedAt = normalizeEpochMillis(profile?.subscriptionStartedAt ?: codeEntity?.activatedAt)
        val localExpiresAt = normalizeEpochMillis(profile?.subscriptionExpiresAt ?: codeEntity?.expiresAt)
        val localElapsedMins = localStartedAt?.let { start ->
            val effectiveNow = if (localExpiresAt != null && now > localExpiresAt) localExpiresAt else now
            ((effectiveNow - start) / 60_000L).coerceAtLeast(0L)
        }
        val localRemainingMinsFromExpiry = localExpiresAt?.let { exp ->
            ((exp - now) / 60_000L).coerceAtLeast(0L)
        }
        val localStoredRemainingMins = profile?.remainingMinutes

        val api = resolveApiService()
        val remoteConfigured = api != null
        var remoteReachable = false
        var connectBody: SubscriptionApiResponse? = null
        var verifyBody: SubscriptionApiResponse? = null
        var usageBody: SubscriptionApiResponse? = null
        var connectHttpCode: Int? = null
        var verifyHttpCode: Int? = null
        var usageHttpCode: Int? = null
        var connectErrorNote: String? = null
        var verifyErrorNote: String? = null
        var sentTimingSnapshot = SubscriptionTimingTelemetry()

        if (api != null) {
            if (apiServiceOverride == null) {
                SubscriptionApiService.clearEndpointTraces()
            }
            val (authHeader, apiKeyHeader) = resolveAuthHeaders()
            val acctFields = if (localBoundAccount != null && localAccountType != null) {
                extractAccountRequestFields(
                    rawAccountId = localBoundAccount,
                    rawAccountType = localAccountType,
                    recoverySecretHash = localRecoveryHash,
                    accountStatus = profile?.accountStatus,
                    restoreCount = profile?.restoreCount
                )
            } else {
                resolveBoundAccountRequestFields(snapshot.userId, context = context)
            }
            val timing = computeSubscriptionTimingTelemetry(
                userId = snapshot.userId,
                activeCode = activeCodeKey,
                nowMillis = now,
                cachedCodeOverride = codeEntity
            )
            sentTimingSnapshot = timing
            try {
                val cResp = api.connectAndSyncUser(
                    authorization = authHeader,
                    apiKey = apiKeyHeader,
                    request = SubscriptionConnectRequest(
                        userId = snapshot.userId,
                        deviceId = UserIdentityManager.getImmutableDeviceId(snapshot),
                        androidId = snapshot.androidId,
                        installUuid = snapshot.installUuid,
                        publicIp = snapshot.publicIp,
                        localIp = snapshot.localIp,
                        locationInfo = snapshot.locationInfo,
                        deviceModel = snapshot.deviceModel,
                        osVersion = snapshot.osVersion,
                        networkType = snapshot.networkType,
                        savedContactsCount = totalContacts,
                        currentlySavedCount = totalContacts,
                        deletedContactsCount = freeState.deletedContacts,
                        freeContactsUsed = freeState.usedContacts,
                        freeContactsLimit = freeState.limit,
                        freeTierExhausted = freeState.isExhausted,
                        planType = if (!activeCodeKey.isNullOrBlank()) "SUBSCRIBED" else if (freeState.isExhausted) "FREE_EXHAUSTED" else "FREE",
                        activeCode = activeCodeKey,
                        elapsedMinutes = timing.elapsedMinutes,
                        elapsedSeconds = timing.elapsedSeconds,
                        remainingMinutes = timing.remainingMinutes,
                        remainingSeconds = timing.remainingSeconds,
                        subscriptionStartedAt = timing.startedAt,
                        subscriptionExpiresAt = timing.expiresAt,
                        accountId = acctFields.accountId,
                        boundAccountId = acctFields.accountId,
                        accountType = acctFields.accountType,
                        email = acctFields.email,
                        phone = acctFields.phone,
                        recoverySecretHash = acctFields.recoverySecretHash,
                        accountStatus = acctFields.accountStatus,
                        restoreCount = acctFields.restoreCount
                    )
                )
                connectHttpCode = cResp.code()
                if (cResp.isSuccessful) {
                    remoteReachable = true
                    connectBody = cResp.body()?.unwrapped()
                } else {
                    val errRaw = cResp.errorBody()?.string()
                    connectErrorNote = extractErrorMessage(errRaw) ?: "HTTP ${cResp.code()}"
                }
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                connectErrorNote = t.localizedMessage?.takeIf { it.isNotBlank() } ?: MSG_CONTACT_OWNER_OFFLINE
            }

            if (!activeCodeKey.isNullOrBlank()) {
                try {
                    val vResp = api.verifySession(
                        authorization = authHeader,
                        apiKey = apiKeyHeader,
                        request = SubscriptionVerifyRequest(
                            code = activeCodeKey,
                            userId = snapshot.userId,
                            deviceId = UserIdentityManager.getImmutableDeviceId(snapshot),
                            androidId = snapshot.androidId,
                            publicIp = snapshot.publicIp,
                            localIp = snapshot.localIp,
                            deviceModel = snapshot.deviceModel,
                            savedContactsCount = totalContacts,
                            usedQuotaCount = codeEntity?.usedContacts ?: 0,
                            deletedContactsCount = settingDao.getSetting(KEY_SUB_DELETED)?.value?.toIntOrNull() ?: 0,
                            elapsedMinutes = timing.elapsedMinutes,
                            elapsedSeconds = timing.elapsedSeconds,
                            remainingMinutes = timing.remainingMinutes,
                            remainingSeconds = timing.remainingSeconds,
                            subscriptionStartedAt = timing.startedAt,
                            subscriptionExpiresAt = timing.expiresAt,
                            accountId = acctFields.accountId,
                            boundAccountId = acctFields.accountId,
                            accountType = acctFields.accountType,
                            email = acctFields.email,
                            phone = acctFields.phone,
                            recoverySecretHash = acctFields.recoverySecretHash,
                            accountStatus = acctFields.accountStatus
                        )
                    )
                    verifyHttpCode = vResp.code()
                    if (vResp.isSuccessful) {
                        remoteReachable = true
                        verifyBody = vResp.body()?.unwrapped()
                    } else {
                        val errRaw = vResp.errorBody()?.string()
                        verifyErrorNote = extractErrorMessage(errRaw) ?: "HTTP ${vResp.code()}"
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (t: Throwable) {
                    verifyErrorNote = "${t.javaClass.simpleName}: ${t.localizedMessage ?: "خطأ في القراءة"}"
                }

                val verifyLacksTiming = verifyBody != null &&
                    (verifyBody.resolvedElapsedMillis() == null ||
                        (verifyBody.resolvedRemainingMillis() == null && verifyBody.resolvedExpiresAt() == null))
                if (verifyLacksTiming) {
                    try {
                        val uResp = api.reportUsage(
                            authorization = authHeader,
                            apiKey = apiKeyHeader,
                            request = SubscriptionUsageRequest(
                                code = activeCodeKey,
                                userId = snapshot.userId,
                                deviceId = UserIdentityManager.getImmutableDeviceId(snapshot),
                                publicIp = snapshot.publicIp,
                                usedContacts = codeEntity?.usedContacts ?: 0,
                                totalContacts = totalContacts,
                                deletedContactsCount = settingDao.getSetting(KEY_SUB_DELETED)?.value?.toIntOrNull() ?: 0,
                                planType = "SUBSCRIBED",
                                elapsedMinutes = timing.elapsedMinutes,
                                elapsedSeconds = timing.elapsedSeconds,
                                remainingMinutes = timing.remainingMinutes,
                                remainingSeconds = timing.remainingSeconds,
                                subscriptionStartedAt = timing.startedAt,
                                subscriptionExpiresAt = timing.expiresAt,
                                accountId = acctFields.accountId,
                                accountType = acctFields.accountType,
                                email = acctFields.email,
                                phone = acctFields.phone,
                                recoverySecretHash = acctFields.recoverySecretHash
                            )
                        )
                        usageHttpCode = uResp.code()
                        if (uResp.isSuccessful) {
                            usageBody = uResp.body()?.unwrapped()
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Throwable) {
                    }
                }
            }
        }

        val traces = if (apiServiceOverride == null) {
            SubscriptionApiService.getRecentEndpointTraces()
        } else {
            emptyMap()
        }
        val connectTrace = traces["connect"]
        val verifyTrace = traces["verify"]
        val usageTrace = traces["usage"]
        val returnedServerKeys = (
            connectTrace?.returnedKeys.orEmpty() +
                verifyTrace?.returnedKeys.orEmpty() +
                usageTrace?.returnedKeys.orEmpty()
            ).distinct()
        val combinedLeafMap = buildMap {
            connectTrace?.leafValuesByKey?.let { putAll(it) }
            usageTrace?.leafValuesByKey?.let { putAll(it) }
            verifyTrace?.leafValuesByKey?.let { putAll(it) }
        }

        val preserveMonthly = codeEntity?.isLockedOneMonthBaseline() == true
        val verifyOrUsage = when {
            verifyBody != null && usageBody != null -> mergePayloadWithFallback(
                primary = verifyBody,
                secondary = usageBody,
                preserveMonthlyBaseline = preserveMonthly
            )
            else -> verifyBody ?: usageBody
        }
        val combinedRemote = verifyOrUsage?.let { v ->
            mergePayloadWithFallback(
                primary = v,
                secondary = connectBody,
                preserveMonthlyBaseline = preserveMonthly
            )
        } ?: connectBody

        val endpointStatusLine = buildList {
            connectHttpCode?.let { add("connect:$it") } ?: connectErrorNote?.let { add("connect:خطأ") }
            if (!activeCodeKey.isNullOrBlank()) {
                verifyHttpCode?.let { add("verify:$it") } ?: verifyErrorNote?.let { add("verify:خطأ") }
                usageHttpCode?.let { add("usage:$it") }
            }
        }.joinToString(" • ").ifBlank { "HTTP" }

        val items = mutableListOf<StorageIntegrityItem>()

        // 1. Local SQLite file & records integrity
        items.add(
            StorageIntegrityItem(
                id = "local_db",
                title = "سلامة قاعدة البيانات المحلية",
                localSummary = if (localDbHealthy) {
                    "سليمة ($pragmaMessage) • $totalContacts عميل • $auditCount حدث"
                } else {
                    "خلل في الفحص ($pragmaMessage)"
                },
                remoteSummary = when {
                    !remoteConfigured -> "الخادم غير مضبوط"
                    !remoteReachable -> "تعذر الوصول للخادم (${connectErrorNote ?: verifyErrorNote ?: "غير متصل"})"
                    verifyErrorNote != null -> "الاتصال جزئي ($endpointStatusLine • verify: $verifyErrorNote)"
                    else -> "الخادم استجاب بنجاح ($endpointStatusLine)"
                },
                state = when {
                    !localDbHealthy -> StorageCheckState.FAILED
                    !remoteConfigured -> StorageCheckState.UNAVAILABLE
                    !remoteReachable -> StorageCheckState.WARNING
                    verifyErrorNote != null -> StorageCheckState.WARNING
                    else -> StorageCheckState.VERIFIED
                }
            )
        )

        // 2. Email / Phone binding verification (and pull admin-updated server identity if available)
        val fallbackLeafEmail = combinedLeafMap.entries.firstOrNull { (k, v) ->
            (k.endsWith("email") || k.endsWith("account_id") || k.endsWith("accountid")) && v.contains('@')
        }?.value?.lowercase()
        val fallbackLeafPhone = combinedLeafMap.entries.firstOrNull { (k, v) ->
            (k.endsWith("phone") || k.endsWith("mobile") || k.endsWith("whatsapp") || k.endsWith("phone_number") || k.endsWith("phonenumber")) &&
                v.any(Char::isDigit) && !v.contains('@')
        }?.value
        val serverParsedIdentity = combinedRemote?.resolveServerAccountIdentity() ?: run {
            val rawCombined = when {
                fallbackLeafEmail != null && fallbackLeafPhone != null -> "$fallbackLeafEmail|$fallbackLeafPhone"
                fallbackLeafEmail != null -> fallbackLeafEmail
                fallbackLeafPhone != null -> fallbackLeafPhone
                else -> null
            }
            rawCombined?.let { SubscriptionConstants.parseAndNormalizeAccount(it) }
        }
        val remoteHash = combinedRemote?.resolvedRecoverySecretHash()
            ?: combinedLeafMap.entries.firstOrNull { (k, v) ->
                (k.endsWith("recovery_secret_hash") || k.endsWith("recoverysecrethash") || k.endsWith("recovery_hash") || k.endsWith("recovery_key_hash") || k.endsWith("secret_hash")) &&
                    v.isNotBlank()
            }?.value?.let { SubscriptionConstants.sanitizeRecoverySecretHash(it) }

        var effectiveLocalBoundAccount = localBoundAccount
        var effectiveLocalAccountType = localAccountType
        var effectiveLocalRecoveryHash = localRecoveryHash
        var syncedAccountFromServer = false
        if (combinedRemote?.isAccountExplicitlyMissingInDb() != true &&
            (serverParsedIdentity != null || !remoteHash.isNullOrBlank())
        ) {
            val (mergedAcctId, mergedAcctType) = mergeAuthoritativeAccountIdentity(
                explicitAccountId = null,
                explicitAccountType = null,
                serverIdentity = serverParsedIdentity,
                existingCodeAccountId = codeEntity?.boundAccountId,
                existingProfile = profile,
                snapshotUserId = snapshot.userId
            )
            val mergedHash = mergeRecoverySecretHash(effectiveLocalRecoveryHash, remoteHash).orEmpty()
            val needsIdentitySync = mergedAcctType != SubscriptionConstants.ACCOUNT_TYPE_PENDING && (
                effectiveLocalBoundAccount == null ||
                    !effectiveLocalBoundAccount.equals(mergedAcctId, ignoreCase = true) ||
                    effectiveLocalAccountType != mergedAcctType ||
                    (mergedHash.isNotBlank() && effectiveLocalRecoveryHash != mergedHash)
                )
            if (needsIdentitySync || (effectiveLocalRecoveryHash == null && mergedHash.isNotBlank())) {
                upsertUserProfile(snapshot, activeCode = activeCodeKey)
                val targetProf = profileDao.findByCurrentOrOriginalUserId(snapshot.userId) ?: profile
                if (targetProf != null && (mergedAcctType != SubscriptionConstants.ACCOUNT_TYPE_PENDING || mergedHash.isNotBlank())) {
                    profileDao.updateAccountIdentity(
                        userId = targetProf.userId,
                        accountId = if (mergedAcctType != SubscriptionConstants.ACCOUNT_TYPE_PENDING) mergedAcctId else (targetProf.accountId ?: snapshot.userId),
                        accountType = if (mergedAcctType != SubscriptionConstants.ACCOUNT_TYPE_PENDING) mergedAcctType else targetProf.accountType,
                        recoverySecretHash = mergedHash,
                        updatedAt = maxOf(targetProf.lastSeenAt, now)
                    )
                }
                if (codeEntity != null) {
                    codeDao.upsertCode(
                        codeEntity.copy(
                            boundAccountId = if (mergedAcctType != SubscriptionConstants.ACCOUNT_TYPE_PENDING) mergedAcctId else codeEntity.boundAccountId,
                            recoverySecretHash = mergedHash.takeIf { it.isNotBlank() } ?: codeEntity.recoverySecretHash
                        )
                    )
                }
                if (mergedHash.isNotBlank()) {
                    SecureRecoveryStore.saveRecoveryHash(context, snapshot.userId, mergedAcctId, mergedHash)
                }
                if (mergedAcctType != SubscriptionConstants.ACCOUNT_TYPE_PENDING) {
                    effectiveLocalBoundAccount = mergedAcctId
                    effectiveLocalAccountType = mergedAcctType
                    syncedAccountFromServer = serverParsedIdentity != null
                }
                if (mergedHash.isNotBlank()) {
                    effectiveLocalRecoveryHash = mergedHash
                }
            }
        }
        val vaultProtected = effectiveLocalRecoveryHash != null &&
            SecureRecoveryStore.hasEncryptedVaultEntry(context, snapshot.userId, effectiveLocalBoundAccount)

        val remoteEmailOrPhone = combinedRemote?.resolvedEmail()
            ?: combinedRemote?.resolvedPhone()
            ?: combinedRemote?.resolvedAccountId()?.takeIf {
                !it.equals(SubscriptionConstants.ACCOUNT_TYPE_PENDING, ignoreCase = true) &&
                    !it.startsWith("USR-", ignoreCase = true)
            }
            ?: fallbackLeafEmail
            ?: fallbackLeafPhone
        val remoteMissingAccount = combinedRemote?.isAccountExplicitlyMissingInDb() == true
        val remoteMismatchedAccount = !syncedAccountFromServer &&
            effectiveLocalBoundAccount != null &&
            effectiveLocalAccountType != null &&
            combinedRemote?.doesEnteredAccountMismatchServer(effectiveLocalBoundAccount, effectiveLocalAccountType) == true
        val remoteConfirmedAccount = effectiveLocalBoundAccount != null &&
            effectiveLocalAccountType != null &&
            (syncedAccountFromServer ||
                combinedRemote?.isServerConfirmingEnteredAccount(effectiveLocalBoundAccount, effectiveLocalAccountType) == true ||
                (remoteEmailOrPhone != null && (remoteEmailOrPhone.equals(effectiveLocalBoundAccount, ignoreCase = true) ||
                    gamalprojects.autosavecontactscrm.akramalahmadi.managers.PhoneNumberUtils.areNumbersEqual(effectiveLocalBoundAccount, remoteEmailOrPhone))))

        items.add(
            StorageIntegrityItem(
                id = "account_identity",
                title = "رقم الجوال المرتبط",
                localSummary = if (effectiveLocalBoundAccount != null) {
                    if (syncedAccountFromServer && localBoundAccount == null) {
                        "تم الجلب من الخادم وحفظه محلياً: $effectiveLocalBoundAccount"
                    } else {
                        "مخزن محلياً: $effectiveLocalBoundAccount"
                    }
                } else {
                    "غير مخزن محلياً (الحساب بانتظار الربط)"
                },
                remoteSummary = when {
                    !remoteConfigured -> "الخادم غير مضبوط"
                    !remoteReachable -> "تعذر التحقق عن بُعد (${connectErrorNote ?: verifyErrorNote ?: "غير متصل"})"
                    remoteMissingAccount -> "غير موجود في قاعدة البيانات البعيدة!"
                    remoteMismatchedAccount -> "غير مطابق للمخزن على الخادم (${remoteEmailOrPhone ?: "-"})"
                    remoteConfirmedAccount -> "مخزن ومؤكد على الخادم (${remoteEmailOrPhone ?: effectiveLocalBoundAccount})"
                    remoteEmailOrPhone != null -> "مؤكد على الخادم: $remoteEmailOrPhone"
                    verifyErrorNote != null -> "تعذر التأكيد من الخادم (verify: $verifyErrorNote)"
                    effectiveLocalBoundAccount != null -> "تم إرسال الحساب للخادم ($endpointStatusLine)، ولم يُعده في الرد"
                    else -> "غير مسجل محلياً ولا على الخادم بعد"
                },
                state = when {
                    effectiveLocalBoundAccount == null -> StorageCheckState.WARNING
                    remoteMissingAccount || remoteMismatchedAccount -> StorageCheckState.FAILED
                    !remoteConfigured || !remoteReachable -> StorageCheckState.WARNING
                    remoteConfirmedAccount || remoteEmailOrPhone != null -> StorageCheckState.VERIFIED
                    else -> StorageCheckState.WARNING
                }
            )
        )

        // 3. Recovery secret hash verification
        val remoteHashMatched = effectiveLocalRecoveryHash != null &&
            remoteHash != null &&
            effectiveLocalRecoveryHash.equals(remoteHash, ignoreCase = true)
        val localHashLooksPlaintext = effectiveLocalRecoveryHash != null &&
            SubscriptionConstants.isPlaintextRecoverySecret(effectiveLocalRecoveryHash)
        items.add(
            StorageIntegrityItem(
                id = "recovery_hash",
                title = "رمز الاستعادة المشفّر",
                localSummary = when {
                    effectiveLocalRecoveryHash == null -> "غير مخزن محلياً بعد"
                    localHashLooksPlaintext -> "تحذير: الرمز غير مشفّر محلياً!"
                    vaultProtected -> "محفوظ ومشفّر محلياً بأمان (AES-256-GCM + SHA-256: ${effectiveLocalRecoveryHash.take(8)}…)"
                    else -> "محفوظ ومشفّر محلياً (SHA-256: ${effectiveLocalRecoveryHash.take(8)}…)"
                },
                remoteSummary = when {
                    !remoteConfigured -> "الخادم غير مضبوط"
                    !remoteReachable -> "تعذر التحقق عن بُعد"
                    remoteHashMatched -> "مخزن ومطابق على الخادم (تم إرسال النسخة المشفّرة)"
                    remoteHash != null && effectiveLocalRecoveryHash != null -> "مختلف عن البصمة المحلية على الخادم!"
                    verifyErrorNote != null -> "تعذر التأكيد من الخادم (verify: $verifyErrorNote)"
                    effectiveLocalRecoveryHash != null -> "تم إرسال النسخة المشفّرة للخادم ($endpointStatusLine)، ولم يُرجعها في رده"
                    else -> "غير متوفر"
                },
                state = when {
                    localHashLooksPlaintext -> StorageCheckState.FAILED
                    effectiveLocalRecoveryHash == null -> StorageCheckState.WARNING
                    remoteHash != null && !remoteHashMatched -> StorageCheckState.FAILED
                    !remoteConfigured || !remoteReachable -> StorageCheckState.WARNING
                    remoteHashMatched -> StorageCheckState.VERIFIED
                    else -> StorageCheckState.WARNING
                }
            )
        )

        // 4. Start date & elapsed duration verification (with leaf-map fallback)
        fun lookupLeafNumber(vararg suffixes: String): Long? =
            combinedLeafMap.entries.firstOrNull { (k, _) ->
                suffixes.any { s -> k == s || k.endsWith(".$s") }
            }?.value?.let { raw ->
                raw.toLongOrNull() ?: raw.toDoubleOrNull()?.toLong()
            }

        fun lookupLeafEpoch(vararg suffixes: String): Long? =
            combinedLeafMap.entries.firstOrNull { (k, _) ->
                suffixes.any { s -> k == s || k.endsWith(".$s") }
            }?.value?.let { raw ->
                normalizeEpochMillis(FlexibleLongAdapterFactory.parseTimestampString(raw))
            }

        val leafExpiresAt = lookupLeafEpoch(
            "expires_at", "expiresat", "end_date", "enddate", "expire_at", "expireat",
            "expiry_at", "expiryat", "expiry_date", "expiration_date", "expired_at",
            "valid_until", "subscription_expires_at", "subscriptionexpiresat",
            "subscription_end", "subscriptionend", "subscription_end_date"
        )
        val leafRemainingMillis = lookupLeafNumber("remaining_seconds", "remainingseconds", "expires_in_seconds", "expiresinseconds", "left_seconds", "leftseconds")
            ?.takeIf { it > 0L }?.let { it * 1000L }
            ?: lookupLeafNumber("remaining_minutes", "remainingminutes", "expires_in_minutes", "expiresinminutes", "left_minutes", "leftminutes")
                ?.takeIf { it > 0L }?.let { it * 60_000L }
            ?: lookupLeafNumber("remaining_hours", "remaininghours")
                ?.takeIf { it > 0L }?.let { it * 3_600_000L }
            ?: lookupLeafNumber("remaining_days", "remainingdays", "expires_in_days", "expiresindays")
                ?.takeIf { it > 0L }?.let { it * 86_400_000L }

        val remoteExpiresAt = normalizeEpochMillis(combinedRemote?.resolvedExpiresAt())
            ?: leafExpiresAt
            ?: combinedRemote?.resolvedRemainingMillis()?.let { now + it }
            ?: leafRemainingMillis?.let { now + it }

        val leafStartedAt = lookupLeafEpoch(
            "activated_at", "activatedat", "started_at", "startedat", "start_date", "startdate",
            "subscription_started_at", "subscriptionstartedat", "subscription_start", "subscriptionstart",
            "activated_date", "activateddate", "activation_date", "activationdate", "used_at", "redeemed_at"
        )
        val remoteStartedAt = normalizeEpochMillis(combinedRemote?.resolvedActivatedAt()) ?: leafStartedAt

        val leafElapsedMins = lookupLeafNumber("elapsed_ms", "elapsedmillis")?.takeIf { it >= 0L }?.let { it / 60_000L }
            ?: lookupLeafNumber("elapsed_seconds", "elapsedseconds", "consumed_seconds", "consumedseconds")?.takeIf { it >= 0L }?.let { it / 60L }
            ?: lookupLeafNumber("elapsed_minutes", "elapsedminutes", "consumed_minutes", "consumedminutes", "used_minutes", "usedminutes")?.takeIf { it >= 0L }
            ?: lookupLeafNumber("elapsed_hours", "elapsedhours")?.takeIf { it >= 0L }?.let { it * 60L }
        val remoteElapsedMins = combinedRemote?.resolvedElapsedMillis()?.let { it / 60_000L } ?: leafElapsedMins
        val remoteCode = combinedRemote?.resolvedCode()?.uppercase()?.takeIf { it.isNotBlank() }
        val elapsedHours = (localElapsedMins ?: 0L) / 60L
        val elapsedRemMins = (localElapsedMins ?: 0L) % 60L
        val startMismatch = localStartedAt != null &&
            remoteStartedAt != null &&
            kotlin.math.abs(localStartedAt - remoteStartedAt) > 2L * 3_600_000L
        val elapsedDriftMismatch = localElapsedMins != null &&
            remoteElapsedMins != null &&
            kotlin.math.abs(localElapsedMins - remoteElapsedMins) > 12L * 60L
        val remoteElapsedConfirmed = (remoteStartedAt != null && !startMismatch && (remoteCode == null || remoteCode == activeCodeKey)) ||
            (remoteElapsedMins != null && !elapsedDriftMismatch && (remoteCode == null || remoteCode == activeCodeKey))
        items.add(
            StorageIntegrityItem(
                id = "elapsed_duration",
                title = "تاريخ البدء والمدة المستهلكة",
                localSummary = if (!activeCodeKey.isNullOrBlank() && localStartedAt != null) {
                    "مخزن ($activeCodeKey) • مستهلك: ${elapsedHours} س ${elapsedRemMins} د (${localElapsedMins ?: 0L} د)"
                } else {
                    "على الخطة المجانية (${freeState.usedContacts}/${freeState.limit} جهة اتصال)"
                },
                remoteSummary = when {
                    activeCodeKey.isNullOrBlank() -> if (remoteReachable) "متصل (بدون اشتراك مدفوع)" else "غير متصل"
                    !remoteConfigured -> "الخادم غير مضبوط"
                    !remoteReachable -> "تعذر التحقق عن بُعد"
                    startMismatch -> "تاريخ البدء على الخادم يختلف عن المحلي!"
                    elapsedDriftMismatch -> "المدة المستهلكة على الخادم (${remoteElapsedMins!! / 60L} س) تختلف عن المحلي!"
                    remoteStartedAt != null && (remoteCode == null || remoteCode == activeCodeKey) ->
                        "تم تطابق تاريخ البدء والمدة المستهلكة على الخادم"
                    remoteElapsedMins != null && (remoteCode == null || remoteCode == activeCodeKey) ->
                        "مؤكد على الخادم: ${remoteElapsedMins / 60L} س ${remoteElapsedMins % 60L} د مستهلكة"
                    verifyErrorNote != null -> "تعذر التأكيد من الخادم (verify: $verifyErrorNote)"
                    else -> "تم إرسال (${sentTimingSnapshot.elapsedMinutes ?: 0L} د) للخادم ($endpointStatusLine) — الخادم لا يُرجع حقول المدة في ردّه"
                },
                state = when {
                    activeCodeKey.isNullOrBlank() -> if (localDbHealthy) StorageCheckState.VERIFIED else StorageCheckState.FAILED
                    localStartedAt == null -> StorageCheckState.WARNING
                    startMismatch -> StorageCheckState.FAILED
                    elapsedDriftMismatch -> StorageCheckState.WARNING
                    !remoteConfigured || !remoteReachable -> StorageCheckState.WARNING
                    remoteElapsedConfirmed -> StorageCheckState.VERIFIED
                    else -> StorageCheckState.WARNING
                }
            )
        )

        // 5. Expiry date & remaining duration verification
        val localRemainingDrift = localRemainingMinsFromExpiry != null &&
            localStoredRemainingMins != null &&
            kotlin.math.abs(localRemainingMinsFromExpiry - localStoredRemainingMins) > 10L
        val remoteExpiryMismatch = localExpiresAt != null &&
            remoteExpiresAt != null &&
            kotlin.math.abs(localExpiresAt - remoteExpiresAt) > 12L * 3_600_000L
        val remDays = (localRemainingMinsFromExpiry ?: 0L) / 1440L
        val remHours = ((localRemainingMinsFromExpiry ?: 0L) % 1440L) / 60L
        items.add(
            StorageIntegrityItem(
                id = "remaining_duration",
                title = "المدة المتبقية من الاشتراك",
                localSummary = if (localExpiresAt != null && localRemainingMinsFromExpiry != null) {
                    "مخزن: ${remDays} يوم و ${remHours} ساعة ($localRemainingMinsFromExpiry دقيقة)"
                } else {
                    "متبقي مجاني: ${freeState.remainingContacts} جهة اتصال"
                },
                remoteSummary = when {
                    activeCodeKey.isNullOrBlank() -> if (remoteReachable) "رصيد المجاني متزامن مع الخادم" else "غير متصل"
                    !remoteConfigured -> "الخادم غير مضبوط"
                    !remoteReachable -> "تعذر التحقق عن بُعد"
                    remoteExpiryMismatch -> {
                        val srvDays = ((remoteExpiresAt!! - now) / 86_400_000L).coerceAtLeast(0L)
                        "تفاوت! الخادم أعاد ${srvDays} يوم بينما المحلي ${remDays} يوم"
                    }
                    remoteExpiresAt != null -> "مخزن ومطابق على الخادم ($remDays يوم متبقية)"
                    verifyErrorNote != null -> "تعذر التأكيد من الخادم (verify: $verifyErrorNote)"
                    else -> "تم إرسال (${sentTimingSnapshot.remainingMinutes ?: 0L} د) للخادم ($endpointStatusLine) — الخادم لا يُرجع حقول المدة في ردّه"
                },
                state = when {
                    activeCodeKey.isNullOrBlank() -> if (localDbHealthy) StorageCheckState.VERIFIED else StorageCheckState.FAILED
                    localExpiresAt == null || localRemainingDrift -> StorageCheckState.WARNING
                    remoteExpiryMismatch -> StorageCheckState.WARNING
                    !remoteConfigured || !remoteReachable -> StorageCheckState.WARNING
                    remoteExpiresAt != null -> StorageCheckState.VERIFIED
                    else -> StorageCheckState.WARNING
                }
            )
        )

        val missingEchoFields = buildList {
            if (!activeCodeKey.isNullOrBlank() && remoteConfigured && remoteReachable) {
                if (remoteEmailOrPhone == null && effectiveLocalBoundAccount != null) add("email/phone")
                if (remoteHash == null && effectiveLocalRecoveryHash != null) add("recovery_secret_hash")
                if (remoteStartedAt == null && remoteElapsedMins == null) add("activated_at / elapsed_minutes")
                if (remoteExpiresAt == null) add("expires_at / remaining_minutes")
            }
        }
        val diagnosticParts = buildList {
            if (remoteConfigured) {
                add("حالة الاستجابة: $endpointStatusLine")
                if (!activeCodeKey.isNullOrBlank()) {
                    add(
                        "البيانات المرسلة للخادم: elapsed=${sentTimingSnapshot.elapsedMinutes ?: 0L} د • " +
                            "remaining=${sentTimingSnapshot.remainingMinutes ?: 0L} د • " +
                            "recovery_hash=${if (effectiveLocalRecoveryHash != null) "مشفّر (SHA-256)" else "غير متوفر"}"
                    )
                }
                if (verifyErrorNote != null) add("ملاحظة verify: $verifyErrorNote")
                if (connectErrorNote != null) add("ملاحظة connect: $connectErrorNote")
                val publicServerKeys = returnedServerKeys.filterNot { key ->
                    val k = key.lowercase()
                    listOf(
                        "device", "android", "public_ip", "local_ip", "ip_address", "bound_ip",
                        "os_version", "network", "model", "manufacturer", "serial", "imei",
                        "user_id", "userid"
                    ).any { token -> k.contains(token) } || k == "ip"
                }
                if (publicServerKeys.isNotEmpty()) {
                    add("الحقول المُعادة من الخادم: ${publicServerKeys.take(15).joinToString(", ")}")
                } else if (remoteReachable && apiServiceOverride == null && returnedServerKeys.isEmpty()) {
                    add("الحقول المُعادة من الخادم: استجابة فارغة بدون حقول JSON")
                }
                if (missingEchoFields.isNotEmpty()) {
                    add("استلمها الخادم دون إرجاعها في الرد (يلزم دعمها في رد السيرفر): ${missingEchoFields.joinToString(", ")}")
                }
                if (effectiveLocalBoundAccount == null && remoteEmailOrPhone == null) {
                    add("ملاحظة: رقم الجوال غير مدخل محلياً أيضاً (بانتظار الربط)")
                }
            }
        }
        val serverDiagnosticSummary = diagnosticParts.takeIf { it.isNotEmpty() }?.joinToString("\n")

        val overallHealthy = localDbHealthy && items.none { it.state == StorageCheckState.FAILED }
        StorageIntegrityReport(
            checkedAtMillis = now,
            localDbHealthy = localDbHealthy,
            localDbIntegrityMessage = pragmaMessage,
            remoteConfigured = remoteConfigured,
            remoteReachable = remoteReachable,
            overallHealthy = overallHealthy,
            items = items,
            serverDiagnosticSummary = serverDiagnosticSummary
        )
    }

}
