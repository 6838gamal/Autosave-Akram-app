package gamalprojects.autosavecontactscrm.akramalahmadi.ui.recovery

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import gamalprojects.autosavecontactscrm.akramalahmadi.managers.SubscriptionConstants
import gamalprojects.autosavecontactscrm.akramalahmadi.managers.TimeProvider
import gamalprojects.autosavecontactscrm.akramalahmadi.managers.SystemTimeProvider
import gamalprojects.autosavecontactscrm.akramalahmadi.managers.UserIdentityManager
import gamalprojects.autosavecontactscrm.akramalahmadi.network.ConfirmRecoverIdentityResponse
import gamalprojects.autosavecontactscrm.akramalahmadi.network.RecoverIdentityResponse
import gamalprojects.autosavecontactscrm.akramalahmadi.repositories.IdentityRecoveryRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.security.MessageDigest

sealed class RecoveryState {
    data object Idle : RecoveryState()
    data object Loading : RecoveryState()
    data class RequireRecoveryCode(
        val data: RecoverIdentityResponse,
        val codeError: String? = null,
        val remainingAttempts: Int = MAX_RECOVERY_ATTEMPTS
    ) : RecoveryState()

    data class NotFound(val message: String) : RecoveryState()
    data object Confirming : RecoveryState()
    data class Success(val response: ConfirmRecoverIdentityResponse) : RecoveryState()
    data class Error(val message: String) : RecoveryState()

    companion object {
        const val MAX_RECOVERY_ATTEMPTS = 5
    }
}

class IdentityRecoveryViewModel @JvmOverloads constructor(
    application: Application,
    private val repo: IdentityRecoveryRepository = IdentityRecoveryRepository(),
    private val timeProvider: TimeProvider = SystemTimeProvider
) : AndroidViewModel(application) {

    private val _state = MutableStateFlow<RecoveryState>(RecoveryState.Idle)
    val state: StateFlow<RecoveryState> = _state.asStateFlow()

    /**
     * الخطوة 1: التحقق من وجود رقم الجوال في قاعدة البيانات.
     * عند عدم توفر البيانات المطلوبة (معرف قديم، توكن تحقق، أو توفر كود استعادة) يتم الرفض الصارم.
     */
    fun searchOldIdentity(email: String? = null, phone: String?) {
        val rawPhone = phone?.trim()?.takeIf { it.isNotBlank() }
        if (rawPhone == null) {
            _state.value = RecoveryState.Error("يرجى إدخال رقم الجوال للبحث")
            return
        }
        val normalizedPhone = SubscriptionConstants.normalizePhoneOrNull(rawPhone) ?: run {
            _state.value = RecoveryState.Error("رقم الجوال غير صحيح (يرجى إدخال 7 أرقام على الأقل)")
            return
        }

        viewModelScope.launch {
            _state.value = RecoveryState.Loading
            val context = getApplication<Application>()
            val snapshot = UserIdentityManager.getCachedSnapshot(context, nowMillis = timeProvider.wallClock())

            repo.findOldIdentity(
                email = null,
                phone = normalizedPhone,
                currentUserId = snapshot.userId,
                androidId = snapshot.androidId,
                installUuid = snapshot.installUuid,
                deviceModel = snapshot.deviceModel,
                osVersion = snapshot.osVersion,
                publicIp = snapshot.publicIp.takeIf { it.isNotBlank() },
                localIp = snapshot.localIp,
                networkType = snapshot.networkType
            ).onSuccess { response ->
                applyFoundIdentityResponse(response)
            }.onFailure { error ->
                _state.value = RecoveryState.Error(
                    error.message?.takeIf { it.isNotBlank() } ?: "فشل الاتصال بالخادم"
                )
            }
        }
    }

    /**
     * يُستخدم عند اكتشاف رقم جوال مكرر أثناء التسجيل للانتقال مباشرةً إلى خطوة إدخال الرمز السري
     * دون إعادة كتابة رقم الجوال أو إرسال طلب بحث مكرر إذا كانت بيانات التحقق متوفرة.
     */
    fun prepareFromConflict(phone: String?, existingChallenge: RecoverIdentityResponse?) {
        val cleanPhone = phone?.trim()?.takeIf { it.isNotBlank() }
        if (existingChallenge != null && existingChallenge.found) {
            val confirmExpMillis = normalizeEpochMillis(existingChallenge.confirmExpiresAt)
            val now = timeProvider.wallClock()
            val canReuseChallenge = !existingChallenge.oldUserId.isNullOrBlank() &&
                !existingChallenge.confirmToken.isNullOrBlank() &&
                (confirmExpMillis == null || now < confirmExpMillis)
            if (canReuseChallenge) {
                applyFoundIdentityResponse(existingChallenge)
                return
            }
        }
        if (cleanPhone != null && _state.value is RecoveryState.Idle) {
            searchOldIdentity(email = null, phone = cleanPhone)
        }
    }

    private fun applyFoundIdentityResponse(response: RecoverIdentityResponse) {
        val serverStatus = response.accountStatus?.trim()?.lowercase()
        val confirmExpMillis = normalizeEpochMillis(response.confirmExpiresAt)
        val now = timeProvider.wallClock()
        val serverHashRaw = response.resolvedRecoverySecretHash()
        val sanitizedServerHash = SubscriptionConstants.sanitizeRecoverySecretHash(serverHashRaw)
        val hasRecoveryFlag = response.resolvedHasRecoveryCode()

        when {
            !response.found -> {
                _state.value = RecoveryState.NotFound(
                    response.message.ifBlank { "لم يتم العثور على حساب مرتبط بهذه البيانات" }
                )
            }
            response.oldUserId.isNullOrBlank() -> {
                _state.value = RecoveryState.NotFound(
                    response.message.ifBlank { "الحساب موجود لكن لا يوجد معرف قديم" }
                )
            }
            response.confirmToken.isNullOrBlank() -> {
                _state.value = RecoveryState.Error(
                    response.message.ifBlank { "رمز التحقق مفقود من الخادم — تعذر المتابعة لحماية الحساب" }
                )
            }
            confirmExpMillis != null && now >= confirmExpMillis -> {
                _state.value = RecoveryState.Error("انتهت صلاحية جلسة التحقق — أعد البحث مرة أخرى")
            }
            serverStatus in setOf("suspended", "revoked", "blocked", "banned", "disabled") -> {
                _state.value = RecoveryState.Error(
                    "الحساب موقوف حالياً ولا يمكن استعادته تلقائياً — يرجى التواصل مع الإدارة"
                )
            }
            hasRecoveryFlag == false -> {
                _state.value = RecoveryState.Error(
                    "لا يتوفر كود استعادة مسجّل لهذا الحساب في قاعدة البيانات — يرجى التواصل مع الإدارة"
                )
            }
            serverHashRaw != null && !SubscriptionConstants.isSha256HexHash(sanitizedServerHash) -> {
                _state.value = RecoveryState.Error(
                    "بيانات كود الاستعادة المستلمة من قاعدة البيانات غير صالحة — تم إيقاف الاستعادة لحماية الحساب"
                )
            }
            else -> {
                _state.value = RecoveryState.RequireRecoveryCode(
                    data = response,
                    codeError = null,
                    remainingAttempts = RecoveryState.MAX_RECOVERY_ATTEMPTS
                )
            }
        }
    }

    /**
     * الخطوة 2: التحقق من كود الاستعادة المدخل ومطابقته مع قاعدة البيانات ثم استعادة الحساب.
     * يعمل بمبدأ الرفض الصارم (Fail-Closed): لا يُسمح بالاستعادة أبداً إذا غابت بيانات التحقق.
     */
    fun verifyCodeAndConfirmRecovery(rawRecoveryCode: String) {
        val currentState = _state.value as? RecoveryState.RequireRecoveryCode ?: return
        val foundData = currentState.data
        val now = timeProvider.wallClock()

        val confirmExpMillis = normalizeEpochMillis(foundData.confirmExpiresAt)
        if (confirmExpMillis != null && now >= confirmExpMillis) {
            _state.value = RecoveryState.Error("انتهت صلاحية جلسة التحقق — أعد البحث مرة أخرى")
            return
        }

        val token = foundData.confirmToken?.takeIf { it.isNotBlank() } ?: run {
            _state.value = RecoveryState.Error("رمز التحقق مفقود — أعد البحث")
            return
        }

        val expectedOldUserId = foundData.oldUserId?.takeIf { it.isNotBlank() } ?: run {
            _state.value = RecoveryState.Error("معرف الحساب القديم غير متوفر في بيانات التحقق")
            return
        }

        val normalizedCode = SubscriptionConstants.normalizeRecoverySecret(rawRecoveryCode)
        if (!SubscriptionConstants.isPlaintextRecoverySecret(normalizedCode)) {
            _state.value = currentState.copy(
                codeError = "يرجى إدخال كود استعادة صحيح بصيغة RCV-XXXX-XXXX"
            )
            return
        }

        val enteredHash = SubscriptionConstants.hashRecoverySecret(normalizedCode)
        val step1ExpectedHash = SubscriptionConstants.sanitizeRecoverySecretHash(foundData.resolvedRecoverySecretHash())
        if (step1ExpectedHash != null && !constantTimeHexEquals(enteredHash, step1ExpectedHash)) {
            val nextRemaining = (currentState.remainingAttempts - 1).coerceAtLeast(0)
            if (nextRemaining <= 0) {
                _state.value = RecoveryState.Error(
                    "تم استنفاد محاولات التحقق من كود الاستعادة — أعد البحث للمحاولة من جديد"
                )
            } else {
                _state.value = currentState.copy(
                    codeError = "كود الاستعادة غير صحيح (المحاولات المتبقية: $nextRemaining)",
                    remainingAttempts = nextRemaining
                )
            }
            return
        }

        viewModelScope.launch {
            val context = getApplication<Application>()
            val snapshot = UserIdentityManager.getCachedSnapshot(context, nowMillis = timeProvider.wallClock())

            _state.value = RecoveryState.Confirming

            repo.confirmRecovery(
                confirmToken = token,
                currentUserId = snapshot.userId,
                recoverySecretHash = enteredHash,
                androidId = snapshot.androidId,
                installUuid = snapshot.installUuid,
                deviceModel = snapshot.deviceModel,
                osVersion = snapshot.osVersion,
                publicIp = snapshot.publicIp.takeIf { it.isNotBlank() },
                localIp = snapshot.localIp,
                networkType = snapshot.networkType
            ).onSuccess { response ->
                if (!response.success) {
                    val serverMsg = response.message.ifBlank { "كود الاستعادة غير صحيح أو تعذر تأكيد الاستعادة" }
                    val nextRemaining = (currentState.remainingAttempts - 1).coerceAtLeast(0)
                    val looksLikeCodeRejection = serverMsg.contains("كود") ||
                        serverMsg.contains("رمز الاستعادة") ||
                        serverMsg.contains("غير صحيح") ||
                        serverMsg.contains("invalid", ignoreCase = true)
                    if (looksLikeCodeRejection && nextRemaining > 0 && !serverMsg.contains("صلاحية")) {
                        _state.value = currentState.copy(
                            codeError = "$serverMsg (المحاولات المتبقية: $nextRemaining)",
                            remainingAttempts = nextRemaining
                        )
                    } else {
                        _state.value = RecoveryState.Error(serverMsg)
                    }
                    return@onSuccess
                }

                val returnedOldId = response.oldUserId?.takeIf { it.isNotBlank() }
                if (returnedOldId != null && returnedOldId != expectedOldUserId) {
                    _state.value = RecoveryState.Error(
                        "عدم تطابق معرف الحساب أثناء التأكيد — تم رفض الاستعادة لحماية الحساب"
                    )
                    return@onSuccess
                }

                val step2ExpectedHash = SubscriptionConstants.sanitizeRecoverySecretHash(
                    response.resolvedRecoverySecretHash()
                )
                val step2HashMatches = step2ExpectedHash != null && constantTimeHexEquals(enteredHash, step2ExpectedHash)
                val step1HashMatches = step1ExpectedHash != null && constantTimeHexEquals(enteredHash, step1ExpectedHash)
                val serverExplicitlyVerified = response.resolvedRecoveryVerified() == true

                val dbVerificationConfirmed = when {
                    step2ExpectedHash != null && !step2HashMatches -> false
                    step1HashMatches || step2HashMatches || serverExplicitlyVerified -> true
                    else -> false
                }

                if (!dbVerificationConfirmed) {
                    _state.value = RecoveryState.Error(
                        "تعذر التحقق من مطابقة كود الاستعادة في قاعدة البيانات (بيانات التحقق غير متوفرة) — تم إيقاف الاستعادة لحماية حسابك"
                    )
                    return@onSuccess
                }

                val resolvedOldId = returnedOldId ?: expectedOldUserId
                UserIdentityManager.saveUserIdentity(context, resolvedOldId)
                _state.value = RecoveryState.Success(response.copy(oldUserId = resolvedOldId))
            }.onFailure { error ->
                _state.value = RecoveryState.Error(
                    error.message?.takeIf { it.isNotBlank() } ?: "فشل التحقق من قاعدة البيانات"
                )
            }
        }
    }

    fun clearCodeError() {
        val current = _state.value as? RecoveryState.RequireRecoveryCode ?: return
        if (current.codeError != null) {
            _state.value = current.copy(codeError = null)
        }
    }

    /**
     * إعادة تعيين الحالة (عند إغلاق الشاشة أو العودة لتغيير رقم الجوال).
     */
    fun reset() {
        _state.value = RecoveryState.Idle
    }

    private fun constantTimeHexEquals(a: String, b: String): Boolean {
        val aBytes = a.lowercase().toByteArray(Charsets.UTF_8)
        val bBytes = b.lowercase().toByteArray(Charsets.UTF_8)
        return MessageDigest.isEqual(aBytes, bBytes)
    }

    private fun normalizeEpochMillis(raw: Long?): Long? {
        if (raw == null || raw <= 0L) return null
        return if (raw < 1_000_000_000_000L) raw * 1000L else raw
    }
}
