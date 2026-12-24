package gamalsolutions.gamalprojects.autosavecontactscrm.managers

import android.annotation.SuppressLint
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.provider.Settings
import gamalsolutions.gamalprojects.autosavecontactscrm.database.AppDatabase
import gamalsolutions.gamalprojects.autosavecontactscrm.database.UserDeviceProfileEntity
import gamalsolutions.gamalprojects.autosavecontactscrm.database.UserNetworkEventEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.net.Inet4Address
import java.net.NetworkInterface
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlin.math.abs

data class UserNetworkSnapshot(
    val userId: String,
    val androidId: String,
    val installUuid: String,
    val publicIp: String,
    val localIp: String,
    val locationInfo: String,
    val deviceModel: String,
    val osVersion: String,
    val networkType: String,
    val capturedAt: Long = System.currentTimeMillis()
)

object UserIdentityManager {

    private const val PREFS_NAME = "subscription_identity_prefs"
    private const val KEY_INSTALL_UUID = "install_uuid"
    private const val KEY_RECOVERED_USER_ID = "recovered_user_id"
    private const val KEY_LAST_PUBLIC_IP = "last_public_ip"
    private const val KEY_LAST_LOCATION = "last_location"
    private const val KEY_LAST_PUBLIC_IP_FETCH_AT = "last_public_ip_fetch_at"
    private const val KEY_LAST_NETWORK_TYPE = "last_network_type"
    private const val KEY_LAST_LOCAL_IP = "last_local_ip"

    const val NETWORK_EVENT_DEBOUNCE_MS = 60_000L
    private const val PUBLIC_IP_CACHE_TTL_MS = 6 * 60 * 60_000L

    private val networkEventMutex = Mutex()
    private val profileMutex = Mutex()

    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(1200, TimeUnit.MILLISECONDS)
            .readTimeout(1200, TimeUnit.MILLISECONDS)
            .writeTimeout(1200, TimeUnit.MILLISECONDS)
            .callTimeout(1800, TimeUnit.MILLISECONDS)
            .build()
    }

    fun hasInternetConnectivity(context: Context): Boolean {
        return try {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                ?: return true
            val network = cm.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(network) ?: return false
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        } catch (_: Exception) {
            true
        }
    }

    @SuppressLint("HardwareIds")
    fun getAndroidId(context: Context): String {
        return try {
            Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID)
                ?.takeIf { it.isNotBlank() } ?: "android_id_unavailable"
        } catch (_: Exception) {
            "android_id_unavailable"
        }
    }

    fun hasImmutableAndroidId(androidId: String?): Boolean {
        return !androidId.isNullOrBlank() && androidId != "android_id_unavailable"
    }

    /**
     * Returns the device identifier that does not change across app restarts,
     * updates, or reinstalls (Settings.Secure.ANDROID_ID), falling back to a
     * persisted UUID only when ANDROID_ID is unavailable on the host environment.
     */
    fun getImmutableDeviceId(context: Context): String {
        val androidId = getAndroidId(context)
        return if (hasImmutableAndroidId(androidId)) {
            androidId
        } else {
            getOrCreateInstallUuid(context)
        }
    }

    fun getImmutableDeviceId(snapshot: UserNetworkSnapshot): String {
        return if (hasImmutableAndroidId(snapshot.androidId)) {
            snapshot.androidId
        } else {
            snapshot.userId.ifBlank { snapshot.installUuid }
        }
    }

    fun getOrCreateInstallUuid(context: Context): String {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val existing = prefs.getString(KEY_INSTALL_UUID, null)
        if (!existing.isNullOrBlank()) return existing
        val created = UUID.randomUUID().toString()
        prefs.edit().putString(KEY_INSTALL_UUID, created).apply()
        return created
    }

    /**
     * Produces a deterministic, collision-resistant user identifier (USR-XXXXXXXXXX)
     * strictly derived from the immutable device identifier so it remains constant
     * across app restarts, data updates, and reinstalls.
     */
    fun getStableUserId(context: Context): String {
        val immutableDeviceId = getImmutableDeviceId(context)
        val raw = "$immutableDeviceId|${context.packageName}"
        val digest = MessageDigest.getInstance("SHA-256").digest(raw.toByteArray(Charsets.UTF_8))
        val hex = digest.take(5).joinToString("") { "%02X".format(it) }
        return "USR-$hex"
    }

    /**
     * Saves recovered old_user_id locally after post-format identity recovery.
     * Stored in SharedPreferences alongside install_uuid without altering hardware fallback derivation.
     */
    fun saveUserIdentity(context: Context, userId: String) {
        val normalized = userId.trim()
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        if (normalized.isNotBlank()) {
            prefs.edit().putString(KEY_RECOVERED_USER_ID, normalized).apply()
        } else {
            prefs.edit().remove(KEY_RECOVERED_USER_ID).apply()
        }
    }

    /**
     * Returns the locally persisted recovered user_id if present, otherwise falls back
     * to getStableUserId(context).
     */
    fun getActiveUserId(context: Context): String {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val recovered = prefs.getString(KEY_RECOVERED_USER_ID, null)?.trim()
        return if (!recovered.isNullOrBlank()) recovered else getStableUserId(context)
    }

    /**
     * Clears any saved recovered user_id and resets active identity back to hardware-derived fallback.
     */
    fun clearRecoveredUserId(context: Context) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().remove(KEY_RECOVERED_USER_ID).apply()
    }

    /**
     * Generates a fresh, random USR-XXXXXXXXXX identifier distinct from the current active ID
     * and persists it as the active user ID (used when the database explicitly reports that the
     * previous user ID was deleted or does not exist).
     * Leaves getStableUserId(context) deterministic for reinstall stability.
     */
    fun regenerateUserId(context: Context): String {
        val previous = getActiveUserId(context)
        val rng = SecureRandom()
        val bytes = ByteArray(5)
        var candidate: String
        do {
            rng.nextBytes(bytes)
            val hex = bytes.joinToString("") { "%02X".format(it) }
            candidate = "USR-$hex"
        } while (candidate.equals(previous, ignoreCase = true))
        saveUserIdentity(context, candidate)
        return candidate
    }

    fun getDeviceModel(): String {
        val manufacturer = Build.MANUFACTURER.orEmpty().trim()
        val model = Build.MODEL.orEmpty().trim()
        return if (model.startsWith(manufacturer, ignoreCase = true)) {
            model
        } else {
            "$manufacturer $model".trim()
        }.ifBlank { "Android Device" }
    }

    fun getOsVersion(): String {
        return "Android ${Build.VERSION.RELEASE ?: "?"} (SDK ${Build.VERSION.SDK_INT})"
    }

    fun getNetworkType(context: Context): String {
        return try {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                ?: return "غير معروف"
            val network = cm.activeNetwork ?: return "غير متصل"
            val caps = cm.getNetworkCapabilities(network) ?: return "غير متصل"
            when {
                caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) -> "VPN"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "بيانات الهاتف"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "شبكة سلكية"
                else -> "متصل"
            }
        } catch (_: Exception) {
            "غير معروف"
        }
    }

    fun getLocalIpAddress(): String {
        return try {
            val interfaces = NetworkInterface.getNetworkInterfaces() ?: return "127.0.0.1"
            var fallbackIpv6: String? = null
            while (interfaces.hasMoreElements()) {
                val intf = interfaces.nextElement()
                if (!intf.isUp || intf.isLoopback) continue
                val addrs = intf.inetAddresses
                while (addrs.hasMoreElements()) {
                    val addr = addrs.nextElement()
                    if (addr.isLoopbackAddress) continue
                    val host = addr.hostAddress ?: continue
                    if (addr is Inet4Address) {
                        return host
                    } else if (fallbackIpv6 == null) {
                        fallbackIpv6 = host.substringBefore('%')
                    }
                }
            }
            fallbackIpv6 ?: "127.0.0.1"
        } catch (_: Exception) {
            "127.0.0.1"
        }
    }

    fun getCachedSnapshot(
        context: Context,
        nowMillis: Long = System.currentTimeMillis()
    ): UserNetworkSnapshot {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val localIp = getLocalIpAddress()
        val cachedIp = prefs.getString(KEY_LAST_PUBLIC_IP, null)?.takeIf { it.isNotBlank() } ?: localIp
        val cachedLoc = prefs.getString(KEY_LAST_LOCATION, null).orEmpty()
        return UserNetworkSnapshot(
            userId = getActiveUserId(context),
            androidId = getAndroidId(context),
            installUuid = getOrCreateInstallUuid(context),
            publicIp = cachedIp,
            localIp = localIp,
            locationInfo = cachedLoc,
            deviceModel = getDeviceModel(),
            osVersion = getOsVersion(),
            networkType = getNetworkType(context),
            capturedAt = nowMillis
        )
    }

    /**
     * Upserts strictly stable device identity in `user_device_profiles_table` without
     * storing volatile network fields (network events live in `user_network_events`),
     * preserving existing account binding, recovery hash, subscription status, and restore metrics.
     */
    suspend fun upsertIdentityProfileOnly(
        db: AppDatabase,
        snapshot: UserNetworkSnapshot,
        activeCode: String? = null,
        clearActiveCode: Boolean = false
    ) = withContext(Dispatchers.IO) {
        profileMutex.withLock {
            val profileDao = db.userDeviceProfileDao()
            val existing = profileDao.findByCurrentUserId(snapshot.userId)
                ?: profileDao.getProfile(snapshot.userId)
            val normalizedNewCode = activeCode?.trim()?.uppercase()?.takeIf { it.isNotBlank() }
            val resolvedActiveCode = when {
                clearActiveCode -> null
                normalizedNewCode != null -> normalizedNewCode
                else -> existing?.activeCode
            }
            val historySet = existing?.redeemedCodesHistory
                ?.split(",")
                ?.map { it.trim() }
                ?.filter { it.isNotBlank() }
                ?.toMutableSet()
                ?: mutableSetOf()
            if (normalizedNewCode != null) {
                historySet.add(normalizedNewCode)
            }
            val now = snapshot.capturedAt.takeIf { it > 0L } ?: System.currentTimeMillis()
            // Guard monotonic lastSeenAt against backward clock tampering
            val safeLastSeen = if (existing != null && now < existing.lastSeenAt) {
                existing.lastSeenAt
            } else {
                now
            }
            val computedRemainingMinutes = existing?.subscriptionExpiresAt?.let { exp ->
                ((exp - now) / 60_000L).coerceAtLeast(0L)
            } ?: (existing?.remainingMinutes ?: 0L)
            val profile = UserDeviceProfileEntity(
                userId = existing?.userId ?: snapshot.userId,
                androidId = snapshot.androidId,
                installUuid = snapshot.installUuid,
                deviceModel = snapshot.deviceModel,
                osVersion = snapshot.osVersion,
                activeCode = resolvedActiveCode,
                redeemedCodesHistory = historySet.joinToString(","),
                firstSeenAt = existing?.firstSeenAt ?: now,
                lastSeenAt = safeLastSeen,
                accountId = existing?.accountId ?: snapshot.userId,
                accountType = existing?.accountType ?: SubscriptionConstants.ACCOUNT_TYPE_PENDING,
                recoverySecretHash = existing?.recoverySecretHash,
                accountStatus = existing?.accountStatus ?: SubscriptionConstants.ACCOUNT_STATUS_ACTIVE,
                currentUserId = existing?.currentUserId?.ifBlank { snapshot.userId } ?: snapshot.userId,
                subscriptionStartedAt = existing?.subscriptionStartedAt,
                subscriptionExpiresAt = existing?.subscriptionExpiresAt,
                remainingMinutes = computedRemainingMinutes,
                restoreCount = existing?.restoreCount ?: 0,
                lastRestoredAt = existing?.lastRestoredAt,
                suspendedAt = existing?.suspendedAt,
                restoreRequestedAt = existing?.restoreRequestedAt
            )
            profileDao.upsertProfile(profile)
        }
    }

    /**
     * Records a network event in `user_network_events` only if the network attributes
     * changed relative to the latest event AND outside the 1-minute debounce window
     * (never inserting duplicate churn within the same minute), while rate-limiting
     * `NETWORK_CHANGED` audit entries to at most once per hour.
     */
    suspend fun recordNetworkEventIfChanged(context: Context): Boolean {
        return recordNetworkEventIfChanged(
            context = context,
            db = AppDatabase.getDatabase(context),
            snapshot = getCachedSnapshot(context)
        )
    }

    suspend fun recordNetworkEventIfChanged(
        context: Context,
        db: AppDatabase,
        snapshot: UserNetworkSnapshot,
        nowMillis: Long = snapshot.capturedAt
    ): Boolean = withContext(Dispatchers.IO) {
        networkEventMutex.withLock {
            val eventDao = db.userNetworkEventDao()
            val latest = eventDao.getLatest(snapshot.userId)
            if (latest != null) {
                val sameNetwork = latest.publicIp == snapshot.publicIp &&
                    latest.localIp == snapshot.localIp &&
                    latest.networkType == snapshot.networkType &&
                    latest.locationInfo == snapshot.locationInfo
                if (sameNetwork) {
                    return@withLock false
                }
                val withinDebounceWindow = abs(nowMillis - latest.recordedAt) < NETWORK_EVENT_DEBOUNCE_MS
                if (withinDebounceWindow) {
                    return@withLock false
                }
            }
            eventDao.insert(
                UserNetworkEventEntity(
                    userId = snapshot.userId,
                    publicIp = snapshot.publicIp,
                    localIp = snapshot.localIp,
                    locationInfo = snapshot.locationInfo,
                    networkType = snapshot.networkType,
                    recordedAt = nowMillis
                )
            )
            if (latest != null) {
                val auditDao = db.subscriptionAuditLogDao()
                val lastAudit = auditDao.getLatestByEventTypeForUser(snapshot.userId, "NETWORK_CHANGED")
                if (lastAudit == null || abs(nowMillis - lastAudit.timestamp) >= SubscriptionConstants.NETWORK_EVENT_RATE_LIMIT_MS) {
                    val profile = db.userDeviceProfileDao().findByCurrentOrOriginalUserId(snapshot.userId)
                    auditDao.insertLog(
                        gamalsolutions.gamalprojects.autosavecontactscrm.database.SubscriptionAuditLogEntity(
                            codeEntered = profile?.activeCode.orEmpty(),
                            userId = snapshot.userId,
                            ipAddress = snapshot.publicIp,
                            deviceModel = snapshot.deviceModel,
                            status = "NETWORK_CHANGED",
                            message = "تغير اتصال الشبكة (${snapshot.networkType})",
                            timestamp = nowMillis,
                            accountId = profile?.accountId ?: snapshot.userId,
                            eventType = "NETWORK_CHANGED",
                            metadataJson = "{\"network_type\":\"${snapshot.networkType}\",\"public_ip\":\"${snapshot.publicIp}\"}"
                        )
                    )
                }
            }
            true
        }
    }

    /**
     * Fetches the user's real public IP address and geolocation/ISP metadata via HTTPS.
     * Uses a fast short-lived cache on startup when network interface/type has not changed,
     * updates stable identity in `user_device_profiles_table` without network fields, and
     * records a `user_network_events` row only on actual debounced network changes.
     */
    suspend fun fetchPublicNetworkInfo(context: Context): UserNetworkSnapshot {
        return fetchPublicNetworkInfo(
            context = context,
            db = AppDatabase.getDatabase(context),
            forceRefresh = false
        )
    }

    suspend fun fetchPublicNetworkInfo(
        context: Context,
        db: AppDatabase?,
        forceRefresh: Boolean = false,
        nowMillis: Long = System.currentTimeMillis()
    ): UserNetworkSnapshot = withContext(Dispatchers.IO) {
        val userId = getActiveUserId(context)
        val androidId = getAndroidId(context)
        val installUuid = getOrCreateInstallUuid(context)
        val localIp = getLocalIpAddress()
        val deviceModel = getDeviceModel()
        val osVersion = getOsVersion()
        val networkType = getNetworkType(context)
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val now = nowMillis

        val cachedIp = prefs.getString(KEY_LAST_PUBLIC_IP, null)?.takeIf { it.isNotBlank() }
        val cachedLocation = prefs.getString(KEY_LAST_LOCATION, null).orEmpty()
        val lastFetchAt = prefs.getLong(KEY_LAST_PUBLIC_IP_FETCH_AT, 0L)
        val lastNetType = prefs.getString(KEY_LAST_NETWORK_TYPE, null)
        val lastLocalIp = prefs.getString(KEY_LAST_LOCAL_IP, null)

        val cacheIsFresh = !forceRefresh &&
            cachedIp != null &&
            (now - lastFetchAt) in 0L until PUBLIC_IP_CACHE_TTL_MS &&
            lastNetType == networkType &&
            lastLocalIp == localIp

        var publicIp = ""
        var locationInfo = ""

        if (cacheIsFresh) {
            publicIp = cachedIp.orEmpty()
            locationInfo = cachedLocation
        } else if (hasInternetConnectivity(context)) {
            withTimeoutOrNull(2000L) {
                // Primary: ipwho.is (returns IP, country, city, ISP)
                try {
                    val req = Request.Builder().url("https://ipwho.is/").get().build()
                    httpClient.newCall(req).execute().use { resp ->
                        if (resp.isSuccessful) {
                            val body = resp.body?.string().orEmpty()
                            if (body.isNotBlank()) {
                                val json = JSONObject(body)
                                val success = json.optBoolean("success", true)
                                val ip = json.optString("ip", "")
                                if (success && ip.isNotBlank()) {
                                    publicIp = ip
                                    val country = json.optString("country", "")
                                    val city = json.optString("city", "")
                                    val isp = json.optJSONObject("connection")?.optString("isp", "").orEmpty()
                                    locationInfo = listOf(city, country, isp)
                                        .filter { it.isNotBlank() }
                                        .joinToString(" • ")
                                }
                            }
                        }
                    }
                } catch (_: Exception) {
                    // Fallback below
                }

                // Fallback 1: api.ipify.org
                if (publicIp.isBlank()) {
                    try {
                        val req = Request.Builder().url("https://api.ipify.org?format=json").get().build()
                        httpClient.newCall(req).execute().use { resp ->
                            if (resp.isSuccessful) {
                                val body = resp.body?.string().orEmpty()
                                val ip = JSONObject(body).optString("ip", "")
                                if (ip.isNotBlank()) {
                                    publicIp = ip
                                }
                            }
                        }
                    } catch (_: Exception) {
                        // Fallback below
                    }
                }

                // Fallback 2: api64.ipify.org
                if (publicIp.isBlank()) {
                    try {
                        val req = Request.Builder().url("https://api64.ipify.org?format=json").get().build()
                        httpClient.newCall(req).execute().use { resp ->
                            if (resp.isSuccessful) {
                                val body = resp.body?.string().orEmpty()
                                val ip = JSONObject(body).optString("ip", "")
                                if (ip.isNotBlank()) {
                                    publicIp = ip
                                }
                            }
                        }
                    } catch (_: Exception) {
                        // Offline or blocked
                    }
                }
            }
        }

        if (publicIp.isNotBlank()) {
            prefs.edit()
                .putString(KEY_LAST_PUBLIC_IP, publicIp)
                .putString(KEY_LAST_LOCATION, locationInfo)
                .putLong(KEY_LAST_PUBLIC_IP_FETCH_AT, now)
                .putString(KEY_LAST_NETWORK_TYPE, networkType)
                .putString(KEY_LAST_LOCAL_IP, localIp)
                .apply()
        } else {
            publicIp = cachedIp ?: localIp
            locationInfo = cachedLocation
        }

        val snapshot = UserNetworkSnapshot(
            userId = userId,
            androidId = androidId,
            installUuid = installUuid,
            publicIp = publicIp,
            localIp = localIp,
            locationInfo = locationInfo,
            deviceModel = deviceModel,
            osVersion = osVersion,
            networkType = networkType,
            capturedAt = now
        )

        if (db != null) {
            upsertIdentityProfileOnly(db, snapshot)
            recordNetworkEventIfChanged(context, db, snapshot, nowMillis = now)
        }

        snapshot
    }
}
