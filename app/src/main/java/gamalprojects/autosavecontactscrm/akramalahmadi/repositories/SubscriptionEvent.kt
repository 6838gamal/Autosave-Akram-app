package gamalsolutions.gamalprojects.autosavecontactscrm.repositories

import org.json.JSONObject

sealed class SubscriptionEvent {
    abstract val eventType: String
    abstract val accountId: String?
    abstract val userId: String
    abstract val code: String
    abstract val ipAddress: String
    abstract val deviceModel: String
    abstract val message: String

    open fun toJson(): String {
        return JSONObject().apply {
            put("event_type", eventType)
            put("account_id", accountId ?: "")
            put("user_id", userId)
            put("code", code)
            put("device_model", deviceModel)
            put("message", message)
            populateExtraJson(this)
        }.toString()
    }

    protected open fun populateExtraJson(json: JSONObject) = Unit

    data class CodeActivated(
        override val accountId: String?,
        override val userId: String,
        override val code: String,
        override val ipAddress: String,
        override val deviceModel: String,
        val startedAt: Long,
        val expiresAt: Long?,
        val remainingMinutes: Long,
        override val message: String = "تم تفعيل كود الاشتراك بنجاح"
    ) : SubscriptionEvent() {
        override val eventType: String = TYPE
        override fun populateExtraJson(json: JSONObject) {
            json.put("started_at", startedAt)
            json.put("expires_at", expiresAt ?: 0L)
            json.put("remaining_minutes", remainingMinutes)
        }

        companion object {
            const val TYPE = "CODE_ACTIVATED"
        }
    }

    data class AccountCreated(
        override val accountId: String,
        val accountType: String,
        override val userId: String,
        override val code: String,
        override val ipAddress: String,
        override val deviceModel: String,
        override val message: String = "تم ربط الحساب وإنشاء رمز الاستعادة"
    ) : SubscriptionEvent() {
        override val eventType: String = TYPE
        override fun populateExtraJson(json: JSONObject) {
            json.put("account_type", accountType)
        }

        companion object {
            const val TYPE = "ACCOUNT_CREATED"
        }
    }

    data class SubscriptionExpired(
        override val accountId: String?,
        override val userId: String,
        override val code: String,
        override val ipAddress: String,
        override val deviceModel: String,
        val expiredAt: Long,
        override val message: String = "انتهت مدة صلاحية الاشتراك"
    ) : SubscriptionEvent() {
        override val eventType: String = TYPE
        override fun populateExtraJson(json: JSONObject) {
            json.put("expired_at", expiredAt)
        }

        companion object {
            const val TYPE = "SUBSCRIPTION_EXPIRED"
        }
    }

    data class RestoreFailed(
        override val accountId: String?,
        override val userId: String,
        override val ipAddress: String,
        override val deviceModel: String,
        val reason: String = "رمز استعادة غير صحيح",
        override val code: String = "",
        override val message: String = reason
    ) : SubscriptionEvent() {
        override val eventType: String = TYPE
        override fun populateExtraJson(json: JSONObject) {
            json.put("reason", reason)
        }

        companion object {
            const val TYPE = "RESTORE_FAILED"
        }
    }

    data class RestoreAlreadyActive(
        override val accountId: String?,
        override val userId: String,
        override val code: String,
        override val ipAddress: String,
        override val deviceModel: String,
        override val message: String = "حسابك سليم ومفعّل على هذا الجهاز بالفعل"
    ) : SubscriptionEvent() {
        override val eventType: String = TYPE

        companion object {
            const val TYPE = "RESTORE_ALREADY_ACTIVE"
        }
    }

    data class RestoreSuccess(
        override val accountId: String?,
        override val userId: String,
        val previousUserId: String,
        override val code: String,
        override val ipAddress: String,
        override val deviceModel: String,
        val restoreCount: Int,
        val remainingMinutes: Long,
        override val message: String = "تم طلب استعادة الحساب إلى جهاز جديد"
    ) : SubscriptionEvent() {
        override val eventType: String = TYPE
        override fun populateExtraJson(json: JSONObject) {
            json.put("previous_user_id", previousUserId)
            json.put("restore_count", restoreCount)
            json.put("remaining_minutes", remainingMinutes)
        }

        companion object {
            const val TYPE = "RESTORE_SUCCESS"
        }
    }

    data class AccountSuspended(
        override val accountId: String?,
        override val userId: String,
        override val code: String,
        override val ipAddress: String,
        override val deviceModel: String,
        val reason: String = "تم إيقاف الحساب مؤقتاً لحين تأكيد الاستعادة",
        override val message: String = reason
    ) : SubscriptionEvent() {
        override val eventType: String = TYPE
        override fun populateExtraJson(json: JSONObject) {
            json.put("reason", reason)
        }

        companion object {
            const val TYPE = "ACCOUNT_SUSPENDED"
        }
    }

    data class AccountReactivated(
        override val accountId: String?,
        override val userId: String,
        override val code: String,
        override val ipAddress: String,
        override val deviceModel: String,
        val reactivatedBy: String = "ADMIN",
        override val message: String = "تمت إعادة تفعيل الحساب بنجاح"
    ) : SubscriptionEvent() {
        override val eventType: String = TYPE
        override fun populateExtraJson(json: JSONObject) {
            json.put("reactivated_by", reactivatedBy)
        }

        companion object {
            const val TYPE = "ACCOUNT_REACTIVATED"
        }
    }

    data class ClockTampering(
        override val accountId: String?,
        override val userId: String,
        override val code: String,
        override val ipAddress: String,
        override val deviceModel: String,
        val expectedMinMillis: Long,
        val observedMillis: Long,
        override val message: String = "تم رصد تلاعب بساعة النظام (رجوع للخلف)"
    ) : SubscriptionEvent() {
        override val eventType: String = TYPE
        override fun populateExtraJson(json: JSONObject) {
            json.put("expected_min_ms", expectedMinMillis)
            json.put("observed_ms", observedMillis)
            json.put("delta_ms", observedMillis - expectedMinMillis)
        }

        companion object {
            const val TYPE = "CLOCK_TAMPERING"
        }
    }

    data class NetworkChanged(
        override val accountId: String?,
        override val userId: String,
        override val code: String,
        override val ipAddress: String,
        override val deviceModel: String,
        val networkType: String,
        val locationInfo: String,
        override val message: String = "تغير اتصال الشبكة ($networkType)"
    ) : SubscriptionEvent() {
        override val eventType: String = TYPE
        override fun populateExtraJson(json: JSONObject) {
            json.put("network_type", networkType)
            json.put("location_info", locationInfo)
        }

        companion object {
            const val TYPE = "NETWORK_CHANGED"
        }
    }
}
