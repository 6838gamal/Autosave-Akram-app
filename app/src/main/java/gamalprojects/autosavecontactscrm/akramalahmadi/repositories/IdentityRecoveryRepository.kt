package gamalsolutions.gamalprojects.autosavecontactscrm.repositories

import gamalsolutions.gamalprojects.autosavecontactscrm.BuildConfig
import gamalsolutions.gamalprojects.autosavecontactscrm.network.ConfirmRecoverIdentityRequest
import gamalsolutions.gamalprojects.autosavecontactscrm.network.ConfirmRecoverIdentityResponse
import gamalsolutions.gamalprojects.autosavecontactscrm.network.RecoverIdentityRequest
import gamalsolutions.gamalprojects.autosavecontactscrm.network.RecoverIdentityResponse
import gamalsolutions.gamalprojects.autosavecontactscrm.network.SubscriptionApiService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

class IdentityRecoveryRepository(
    private val apiServiceOverride: SubscriptionApiService? = null,
    private val databaseUrl: String = BuildConfig.DATABASE_URL,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) {

    fun isConfigured(): Boolean = resolveApiService() != null

    private fun resolveApiService(): SubscriptionApiService? {
        return apiServiceOverride ?: SubscriptionApiService.create(databaseUrl)
    }

    private fun resolveAuthHeaders(): Pair<String?, String?> {
        val key = SubscriptionApiService.extractApiKey(databaseUrl) ?: return null to null
        return "Bearer $key" to key
    }

    private fun extractErrorMessage(code: Int, rawErrorBody: String?, fallback: String): String {
        val raw = rawErrorBody?.trim().orEmpty()
        if (raw.startsWith("{")) {
            try {
                val json = JSONObject(raw)
                val msg = json.optString("message").trim()
                    .ifBlank { json.optString("error").trim() }
                    .ifBlank { json.optString("detail").trim() }
                if (msg.isNotBlank()) return msg
            } catch (_: Exception) {
            }
        }
        return if (raw.isNotBlank()) "HTTP $code: $raw" else "HTTP $code: $fallback"
    }

    /**
     * الخطوة 1: البحث عن الهوية القديمة عبر الإيميل أو الجوال.
     */
    suspend fun findOldIdentity(
        email: String?,
        phone: String?,
        currentUserId: String,
        androidId: String?,
        installUuid: String?,
        deviceModel: String?,
        osVersion: String?,
        publicIp: String?,
        localIp: String?,
        networkType: String?
    ): Result<RecoverIdentityResponse> = withContext(ioDispatcher) {
        val api = resolveApiService()
            ?: return@withContext Result.failure(IllegalStateException("خادم الاشتراك غير مهيأ حالياً"))
        val (authHeader, apiKeyHeader) = resolveAuthHeaders()

        try {
            val response = api.recoverIdentity(
                authorization = authHeader,
                apiKey = apiKeyHeader,
                request = RecoverIdentityRequest(
                    email = email?.trim()?.lowercase()?.takeIf { it.isNotBlank() },
                    phone = phone?.trim()?.takeIf { it.isNotBlank() },
                    currentUserId = currentUserId,
                    androidId = androidId,
                    installUuid = installUuid,
                    deviceModel = deviceModel,
                    osVersion = osVersion,
                    publicIp = publicIp,
                    localIp = localIp,
                    networkType = networkType
                )
            )
            if (response.isSuccessful) {
                Result.success(response.body() ?: RecoverIdentityResponse(found = false))
            } else {
                val errorBody = response.errorBody()?.string()
                Result.failure(Exception(extractErrorMessage(response.code(), errorBody, "تعذر البحث عن الحساب")))
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * الخطوة 2: تأكيد الاستعادة بعد إدخال كود الاستعادة والتحقق منه في قاعدة البيانات.
     */
    suspend fun confirmRecovery(
        confirmToken: String,
        currentUserId: String,
        recoverySecretHash: String,
        androidId: String?,
        installUuid: String?,
        deviceModel: String?,
        osVersion: String?,
        publicIp: String?,
        localIp: String?,
        networkType: String?
    ): Result<ConfirmRecoverIdentityResponse> = withContext(ioDispatcher) {
        val api = resolveApiService()
            ?: return@withContext Result.failure(IllegalStateException("خادم الاشتراك غير مهيأ حالياً"))
        if (recoverySecretHash.isBlank()) {
            return@withContext Result.failure(IllegalArgumentException("بصمة كود الاستعادة مطلوبة للتحقق"))
        }
        val (authHeader, apiKeyHeader) = resolveAuthHeaders()

        try {
            val response = api.confirmRecoverIdentity(
                authorization = authHeader,
                apiKey = apiKeyHeader,
                request = ConfirmRecoverIdentityRequest(
                    confirmToken = confirmToken,
                    currentUserId = currentUserId,
                    recoverySecretHash = recoverySecretHash,
                    androidId = androidId,
                    installUuid = installUuid,
                    deviceModel = deviceModel,
                    osVersion = osVersion,
                    publicIp = publicIp,
                    localIp = localIp,
                    networkType = networkType
                )
            )
            if (response.isSuccessful) {
                Result.success(response.body() ?: ConfirmRecoverIdentityResponse(success = false))
            } else {
                val errorBody = response.errorBody()?.string()
                Result.failure(Exception(extractErrorMessage(response.code(), errorBody, "تعذر تأكيد استعادة الحساب")))
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}
