package gamalprojects.autosavecontactscrm.akramalahmadi.network

import android.os.Build
import com.squareup.moshi.Json
import gamalprojects.autosavecontactscrm.akramalahmadi.managers.SubscriptionConstants
import com.squareup.moshi.JsonAdapter
import com.squareup.moshi.JsonClass
import com.squareup.moshi.JsonReader
import com.squareup.moshi.JsonWriter
import com.squareup.moshi.Moshi
import com.squareup.moshi.Types
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import retrofit2.Response
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory
import retrofit2.http.Body
import retrofit2.http.Header
import retrofit2.http.POST
import retrofit2.http.Path
import java.lang.reflect.Type
import java.net.URI
import java.net.URLDecoder
import java.text.SimpleDateFormat
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import org.json.JSONArray
import org.json.JSONObject

class FlexibleLongAdapterFactory : JsonAdapter.Factory {
    override fun create(type: Type, annotations: MutableSet<out Annotation>, moshi: Moshi): JsonAdapter<*>? {
        if (annotations.isNotEmpty()) return null
        val raw = Types.getRawType(type)
        if (raw == Long::class.javaPrimitiveType) {
            return object : JsonAdapter<Long>() {
                override fun fromJson(reader: JsonReader): Long = readFlexibleLong(reader) ?: 0L
                override fun toJson(writer: JsonWriter, value: Long?) {
                    writer.value(value ?: 0L)
                }
            }
        }
        if (raw == Long::class.javaObjectType) {
            return object : JsonAdapter<Long?>() {
                override fun fromJson(reader: JsonReader): Long? = readFlexibleLong(reader)
                override fun toJson(writer: JsonWriter, value: Long?) {
                    if (value == null) writer.nullValue() else writer.value(value)
                }
            }
        }
        return null
    }

    private fun readFlexibleLong(reader: JsonReader): Long? {
        return when (reader.peek()) {
            JsonReader.Token.NULL -> reader.nextNull<Long?>()
            JsonReader.Token.NUMBER -> {
                val raw = reader.nextString().trim()
                raw.toLongOrNull() ?: raw.toDoubleOrNull()?.toLong()
            }
            JsonReader.Token.STRING -> parseTimestampString(reader.nextString())
            else -> {
                reader.skipValue()
                null
            }
        }
    }

    companion object {
        fun parseTimestampString(rawValue: String?): Long? {
            val raw = rawValue?.trim().orEmpty()
            if (raw.isEmpty()) return null
            raw.toLongOrNull()?.let { return it }
            raw.toDoubleOrNull()?.let { return it.toLong() }

        val normalizedFractional = raw
            .replace(Regex("\\.(\\d{3})\\d+"), ".$1")
            .replace(Regex("\\.(\\d{1,2})(?=[^\\d]|$)")) { mr ->
                "." + mr.groupValues[1].padEnd(3, '0')
            }
        val normalizedOffsets = listOf(raw, normalizedFractional).distinct().flatMap { candidate ->
            val withColonOffset = candidate
                .replace(Regex("([+-]\\d{2})(\\d{2})$"), "$1:$2")
                .replace(Regex("([+-]\\d{2})$"), "$1:00")
            val isoWithT = withColonOffset.replace(Regex("^(\\d{4}-\\d{2}-\\d{2}) (\\d{2}:\\d{2})"), "$1T$2")
            listOf(candidate, withColonOffset, isoWithT).distinct()
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            for (candidate in normalizedOffsets) {
                try {
                    return Instant.parse(candidate).toEpochMilli()
                } catch (_: Exception) {
                }
                try {
                    return OffsetDateTime.parse(candidate).toInstant().toEpochMilli()
                } catch (_: Exception) {
                }
                try {
                    return LocalDateTime.parse(candidate).toInstant(ZoneOffset.UTC).toEpochMilli()
                } catch (_: Exception) {
                }
                try {
                    return LocalDate.parse(candidate).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
                } catch (_: Exception) {
                }
            }
        }

        val utcTz = TimeZone.getTimeZone("UTC")
        val utcPatterns = listOf(
            "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
            "yyyy-MM-dd'T'HH:mm:ss'Z'",
            "yyyy-MM-dd'T'HH:mm'Z'",
            "yyyy-MM-dd'T'HH:mm:ss.SSSXXX",
            "yyyy-MM-dd'T'HH:mm:ssXXX",
            "yyyy-MM-dd'T'HH:mmXXX",
            "yyyy-MM-dd'T'HH:mm:ss.SSS",
            "yyyy-MM-dd'T'HH:mm:ss",
            "yyyy-MM-dd HH:mm:ss.SSS'Z'",
            "yyyy-MM-dd HH:mm:ss'Z'",
            "yyyy-MM-dd HH:mm:ss.SSSXXX",
            "yyyy-MM-dd HH:mm:ssXXX",
            "yyyy-MM-dd HH:mm:ss.SSS",
            "yyyy-MM-dd HH:mm:ss",
            "yyyy-MM-dd HH:mm",
            "yyyy-MM-dd",
            "yyyy/MM/dd HH:mm:ss",
            "yyyy/MM/dd",
            "EEE, dd MMM yyyy HH:mm:ss z"
        )
        for (pattern in utcPatterns) {
            for (candidate in normalizedOffsets) {
                try {
                    val sdf = SimpleDateFormat(pattern, Locale.US).apply {
                        timeZone = utcTz
                        isLenient = false
                    }
                    val parsed = sdf.parse(candidate)
                    if (parsed != null) return parsed.time
                } catch (_: Exception) {
                }
            }
        }
            return null
        }
    }
}

class FlexibleIntAdapterFactory : JsonAdapter.Factory {
    override fun create(type: Type, annotations: MutableSet<out Annotation>, moshi: Moshi): JsonAdapter<*>? {
        if (annotations.isNotEmpty()) return null
        val raw = Types.getRawType(type)
        if (raw == Int::class.javaPrimitiveType) {
            return object : JsonAdapter<Int>() {
                override fun fromJson(reader: JsonReader): Int = readFlexibleInt(reader) ?: 0
                override fun toJson(writer: JsonWriter, value: Int?) {
                    writer.value(value ?: 0)
                }
            }
        }
        if (raw == Int::class.javaObjectType) {
            return object : JsonAdapter<Int?>() {
                override fun fromJson(reader: JsonReader): Int? = readFlexibleInt(reader)
                override fun toJson(writer: JsonWriter, value: Int?) {
                    if (value == null) writer.nullValue() else writer.value(value)
                }
            }
        }
        return null
    }

    private fun readFlexibleInt(reader: JsonReader): Int? {
        return when (reader.peek()) {
            JsonReader.Token.NULL -> reader.nextNull<Int?>()
            JsonReader.Token.NUMBER -> {
                val raw = reader.nextString().trim()
                raw.toIntOrNull() ?: raw.toDoubleOrNull()?.toInt()
            }
            JsonReader.Token.STRING -> {
                val raw = reader.nextString().trim()
                if (raw.isEmpty()) null else (raw.toIntOrNull() ?: raw.toDoubleOrNull()?.toInt())
            }
            else -> {
                reader.skipValue()
                null
            }
        }
    }
}

class FlexibleBooleanAdapterFactory : JsonAdapter.Factory {
    override fun create(type: Type, annotations: MutableSet<out Annotation>, moshi: Moshi): JsonAdapter<*>? {
        if (annotations.isNotEmpty()) return null
        val raw = Types.getRawType(type)
        if (raw == Boolean::class.javaPrimitiveType) {
            return object : JsonAdapter<Boolean>() {
                override fun fromJson(reader: JsonReader): Boolean = readFlexibleBoolean(reader) ?: false
                override fun toJson(writer: JsonWriter, value: Boolean?) {
                    writer.value(value ?: false)
                }
            }
        }
        if (raw == Boolean::class.javaObjectType) {
            return object : JsonAdapter<Boolean?>() {
                override fun fromJson(reader: JsonReader): Boolean? = readFlexibleBoolean(reader)
                override fun toJson(writer: JsonWriter, value: Boolean?) {
                    if (value == null) writer.nullValue() else writer.value(value)
                }
            }
        }
        return null
    }

    private fun readFlexibleBoolean(reader: JsonReader): Boolean? {
        return when (reader.peek()) {
            JsonReader.Token.NULL -> reader.nextNull<Boolean?>()
            JsonReader.Token.BOOLEAN -> reader.nextBoolean()
            JsonReader.Token.NUMBER -> {
                val raw = reader.nextString().trim()
                (raw.toDoubleOrNull() ?: 0.0) != 0.0
            }
            JsonReader.Token.STRING -> {
                when (reader.nextString().trim().lowercase(Locale.US)) {
                    "true", "1", "yes", "y", "active", "valid", "subscribed" -> true
                    "false", "0", "no", "n", "inactive", "invalid" -> false
                    else -> null
                }
            }
            else -> {
                reader.skipValue()
                null
            }
        }
    }
}

class NullSafeStringAdapterFactory : JsonAdapter.Factory {
    override fun create(type: Type, annotations: MutableSet<out Annotation>, moshi: Moshi): JsonAdapter<*>? {
        if (annotations.isNotEmpty()) return null
        val raw = Types.getRawType(type)
        if (raw != String::class.java) return null
        return object : JsonAdapter<String>() {
            override fun fromJson(reader: JsonReader): String {
                return when (reader.peek()) {
                    JsonReader.Token.NULL -> {
                        reader.nextNull<String?>()
                        ""
                    }
                    JsonReader.Token.STRING, JsonReader.Token.NUMBER -> reader.nextString()
                    JsonReader.Token.BOOLEAN -> reader.nextBoolean().toString()
                    else -> {
                        reader.skipValue()
                        ""
                    }
                }
            }

            override fun toJson(writer: JsonWriter, value: String?) {
                if (value == null) writer.nullValue() else writer.value(value)
            }
        }
    }
}

class ResilientSubscriptionResponseAdapterFactory : JsonAdapter.Factory {
    override fun create(
        type: Type,
        annotations: MutableSet<out Annotation>,
        moshi: Moshi
    ): JsonAdapter<*>? {
        if (annotations.isNotEmpty()) return null
        if (Types.getRawType(type) != SubscriptionApiResponse::class.java) return null
        val delegate = moshi.nextAdapter<SubscriptionApiResponse>(this, type, annotations)
        return object : JsonAdapter<SubscriptionApiResponse>() {
            private val replacementCodeKeys = setOf(
                "new_code", "newCode",
                "replacement_code", "replacementCode",
                "updated_code", "updatedCode"
            )

            private fun normalizeReplacementCodeKeys(node: Any?): Any? = when (node) {
                is Map<*, *> -> {
                    val out = LinkedHashMap<String, Any?>(node.size + 1)
                    var replacement: String? = null
                    for ((k, v) in node) {
                        val key = k as? String ?: continue
                        val normalizedVal = normalizeReplacementCodeKeys(v)
                        out[key] = normalizedVal
                        if (replacement == null && key in replacementCodeKeys) {
                            (normalizedVal as? String)?.trim()?.takeIf { it.isNotEmpty() }?.let { replacement = it }
                        }
                    }
                    if (replacement != null) {
                        out["active_code"] = replacement
                    }
                    out
                }
                is List<*> -> node.map { normalizeReplacementCodeKeys(it) }
                else -> node
            }

            override fun fromJson(reader: JsonReader): SubscriptionApiResponse? {
                return when (reader.peek()) {
                    JsonReader.Token.NULL -> reader.nextNull<SubscriptionApiResponse?>()
                    JsonReader.Token.BEGIN_OBJECT -> {
                        val rawValue = reader.readJsonValue()
                        val normalized = normalizeReplacementCodeKeys(rawValue)
                        delegate.fromJsonValue(normalized)
                    }
                    JsonReader.Token.BEGIN_ARRAY -> {
                        var firstObj: SubscriptionApiResponse? = null
                        reader.beginArray()
                        while (reader.hasNext()) {
                            if (firstObj == null && reader.peek() == JsonReader.Token.BEGIN_OBJECT) {
                                firstObj = delegate.fromJson(reader)
                            } else {
                                reader.skipValue()
                            }
                        }
                        reader.endArray()
                        firstObj
                    }
                    JsonReader.Token.STRING -> {
                        val s = reader.nextString().trim()
                        when {
                            s.isBlank() -> null
                            s.contains('@') -> SubscriptionApiResponse(email = s)
                            s.startsWith("USR-", ignoreCase = true) -> SubscriptionApiResponse(boundUserId = s)
                            s.count(Char::isDigit) >= 7 -> SubscriptionApiResponse(phone = s)
                            else -> SubscriptionApiResponse(planType = s)
                        }
                    }
                    else -> {
                        reader.skipValue()
                        null
                    }
                }
            }

            override fun toJson(writer: JsonWriter, value: SubscriptionApiResponse?) {
                delegate.toJson(writer, value)
            }
        }
    }
}

data class EndpointResponseTrace(
    val endpointKey: String,
    val httpCode: Int,
    val isSuccessful: Boolean,
    val returnedKeys: List<String> = emptyList(),
    val leafValuesByKey: Map<String, String> = emptyMap(),
    val errorSnippet: String? = null,
    val timestampMillis: Long = System.currentTimeMillis()
)

data class ServerEndpointConfig(
    val baseUrl: String,
    val authParamName: String?,
    val authToken: String?
) {
    companion object {
        private val AUTH_PARAM_KEYS = listOf(
            "mobile_api",
            "api_key",
            "apikey",
            "token",
            "secret",
            "key",
            "auth"
        )

        private fun normalizeRaw(rawUrl: String): String {
            var s = rawUrl.trim()
            if ((s.startsWith("\"") && s.endsWith("\"") && s.length >= 2) ||
                (s.startsWith("'") && s.endsWith("'") && s.length >= 2)
            ) {
                s = s.substring(1, s.length - 1).trim()
            }
            return s
        }

        fun isPlaceholderOrInvalidScheme(rawUrl: String): String? {
            val trimmed = normalizeRaw(rawUrl)
            if (trimmed.isBlank()) return "رابط الخادم فارغ"
            if (trimmed == "MY_POSTGRES_DATABASE_URL" || trimmed == "MY_SERVER_URL") {
                return "لا يزال الرابط يحمل القيمة الافتراضية ($trimmed)"
            }
            if (trimmed.contains("api.example.com", ignoreCase = true) ||
                trimmed.contains("YOUR_TOKEN", ignoreCase = true) ||
                trimmed.contains("YOUR_SECRET", ignoreCase = true)
            ) {
                return "الرابط يحتوي على قيمة تجريبية"
            }
            if (trimmed.startsWith("postgresql://", ignoreCase = true) ||
                trimmed.startsWith("postgres://", ignoreCase = true) ||
                trimmed.startsWith("jdbc:", ignoreCase = true)
            ) {
                return "تم إيقاف الاتصال المباشر بـ PostgreSQL؛ يرجى وضع رابط خادم HTTP/HTTPS"
            }
            if (!trimmed.startsWith("http://", ignoreCase = true) &&
                !trimmed.startsWith("https://", ignoreCase = true)
            ) {
                return "الرابط يجب أن يبدأ بـ https:// أو http://"
            }
            return null
        }

        fun parse(rawUrl: String): ServerEndpointConfig? {
            val trimmed = normalizeRaw(rawUrl)
            if (isPlaceholderOrInvalidScheme(trimmed) != null) return null

            return try {
                val uri = URI(trimmed)
                val scheme = uri.scheme?.lowercase() ?: return null
                val authority = uri.rawAuthority?.takeIf { it.isNotBlank() } ?: return null

                var authParamName: String? = null
                var authToken: String? = null

                // 1. Check query string first (e.g. ?mobile_api=vale or ?api_key=vale)
                val rawQuery = uri.rawQuery
                if (!rawQuery.isNullOrBlank()) {
                    val pairs = rawQuery.split('&').mapNotNull { pair ->
                        val idx = pair.indexOf('=')
                        if (idx > 0) {
                            val k = URLDecoder.decode(pair.substring(0, idx), "UTF-8").trim()
                            val v = URLDecoder.decode(pair.substring(idx + 1), "UTF-8").trim()
                            k to v
                        } else null
                    }
                    for (priorityKey in AUTH_PARAM_KEYS) {
                        val match = pairs.firstOrNull { (k, v) ->
                            k.equals(priorityKey, ignoreCase = true) && v.isNotBlank()
                        }
                        if (match != null) {
                            authParamName = match.first
                            authToken = match.second
                            break
                        }
                    }
                    if (authToken == null) {
                        val firstNonBlank = pairs.firstOrNull { (k, v) -> k.isNotBlank() && v.isNotBlank() }
                        if (firstNonBlank != null) {
                            authParamName = firstNonBlank.first
                            authToken = firstNonBlank.second
                        }
                    }
                }

                // 2. Inspect path segments for trailing key=value style (e.g. .../mobile_api=vale)
                val segments = uri.rawPath.orEmpty()
                    .split('/')
                    .filter { it.isNotBlank() }
                    .toMutableList()

                if (segments.isNotEmpty()) {
                    val last = segments.last()
                    val eqIdx = last.indexOf('=')
                    if (eqIdx > 0) {
                        val decodedKey = URLDecoder.decode(last.substring(0, eqIdx), "UTF-8").trim()
                        val decodedVal = URLDecoder.decode(last.substring(eqIdx + 1), "UTF-8").trim()
                        if (decodedKey.isNotBlank() && decodedVal.isNotBlank()) {
                            segments.removeAt(segments.lastIndex)
                            if (authToken == null) {
                                authParamName = decodedKey
                                authToken = decodedVal
                            }
                        }
                    }
                }

                val pathPart = if (segments.isEmpty()) {
                    "/"
                } else {
                    "/" + segments.joinToString("/") + "/"
                }
                val cleanBase = "$scheme://$authority$pathPart"

                ServerEndpointConfig(
                    baseUrl = cleanBase,
                    authParamName = authParamName,
                    authToken = authToken
                )
            } catch (_: Exception) {
                null
            }
        }
    }
}

@JsonClass(generateAdapter = true)
data class SubscriptionConnectRequest(
    @Json(name = "user_id") val userId: String,
    @Json(name = "device_id") val deviceId: String = "",
    @Json(name = "android_id") val androidId: String,
    @Json(name = "install_uuid") val installUuid: String,
    @Json(name = "public_ip") val publicIp: String,
    @Json(name = "local_ip") val localIp: String,
    @Json(name = "location_info") val locationInfo: String,
    @Json(name = "device_model") val deviceModel: String,
    @Json(name = "os_version") val osVersion: String,
    @Json(name = "network_type") val networkType: String,
    @Json(name = "saved_contacts_count") val savedContactsCount: Int = 0,
    @Json(name = "currently_saved_count") val currentlySavedCount: Int = 0,
    @Json(name = "deleted_contacts_count") val deletedContactsCount: Int = 0,
    @Json(name = "free_contacts_used") val freeContactsUsed: Int = 0,
    @Json(name = "free_contacts_limit") val freeContactsLimit: Int = 100,
    @Json(name = "free_tier_exhausted") val freeTierExhausted: Boolean = false,
    @Json(name = "plan_type") val planType: String = "FREE",
    @Json(name = "active_code") val activeCode: String? = null,
    @Json(name = "app_version") val appVersion: String = "1.0",
    @Json(name = "elapsed_minutes") val elapsedMinutes: Long? = null,
    @Json(name = "elapsed_seconds") val elapsedSeconds: Long? = null,
    @Json(name = "remaining_minutes") val remainingMinutes: Long? = null,
    @Json(name = "remaining_seconds") val remainingSeconds: Long? = null,
    @Json(name = "subscription_started_at") val subscriptionStartedAt: Long? = null,
    @Json(name = "subscription_expires_at") val subscriptionExpiresAt: Long? = null,
    @Json(name = "account_id") val accountId: String? = null,
    @Json(name = "bound_account_id") val boundAccountId: String? = null,
    @Json(name = "account_type") val accountType: String? = null,
    @Json(name = "email") val email: String? = null,
    @Json(name = "phone") val phone: String? = null,
    @Json(name = "bound_phone") val boundPhone: String? = phone,
    @Json(name = "recovery_secret_hash") val recoverySecretHash: String? = null,
    @Json(name = "account_status") val accountStatus: String? = null,
    @Json(name = "restore_count") val restoreCount: Int? = null
)

@JsonClass(generateAdapter = true)
data class SubscriptionActivateRequest(
    @Json(name = "code") val code: String,
    @Json(name = "user_id") val userId: String,
    @Json(name = "device_id") val deviceId: String = "",
    @Json(name = "android_id") val androidId: String,
    @Json(name = "install_uuid") val installUuid: String,
    @Json(name = "public_ip") val publicIp: String,
    @Json(name = "local_ip") val localIp: String,
    @Json(name = "location_info") val locationInfo: String,
    @Json(name = "device_model") val deviceModel: String,
    @Json(name = "os_version") val osVersion: String,
    @Json(name = "network_type") val networkType: String,
    @Json(name = "saved_contacts_count") val savedContactsCount: Int = 0,
    @Json(name = "app_version") val appVersion: String = "1.0",
    @Json(name = "elapsed_minutes") val elapsedMinutes: Long? = null,
    @Json(name = "elapsed_seconds") val elapsedSeconds: Long? = null,
    @Json(name = "remaining_minutes") val remainingMinutes: Long? = null,
    @Json(name = "remaining_seconds") val remainingSeconds: Long? = null,
    @Json(name = "subscription_started_at") val subscriptionStartedAt: Long? = null,
    @Json(name = "subscription_expires_at") val subscriptionExpiresAt: Long? = null,
    @Json(name = "account_id") val accountId: String? = null,
    @Json(name = "bound_account_id") val boundAccountId: String? = null,
    @Json(name = "account_type") val accountType: String? = null,
    @Json(name = "email") val email: String? = null,
    @Json(name = "phone") val phone: String? = null,
    @Json(name = "bound_phone") val boundPhone: String? = phone,
    @Json(name = "recovery_secret_hash") val recoverySecretHash: String? = null,
    @Json(name = "account_status") val accountStatus: String? = null
)

@JsonClass(generateAdapter = true)
data class SubscriptionVerifyRequest(
    @Json(name = "code") val code: String,
    @Json(name = "user_id") val userId: String,
    @Json(name = "device_id") val deviceId: String = "",
    @Json(name = "android_id") val androidId: String,
    @Json(name = "public_ip") val publicIp: String,
    @Json(name = "local_ip") val localIp: String,
    @Json(name = "device_model") val deviceModel: String,
    @Json(name = "saved_contacts_count") val savedContactsCount: Int = 0,
    @Json(name = "used_quota_count") val usedQuotaCount: Int = 0,
    @Json(name = "deleted_contacts_count") val deletedContactsCount: Int = 0,
    @Json(name = "elapsed_minutes") val elapsedMinutes: Long? = null,
    @Json(name = "elapsed_seconds") val elapsedSeconds: Long? = null,
    @Json(name = "remaining_minutes") val remainingMinutes: Long? = null,
    @Json(name = "remaining_seconds") val remainingSeconds: Long? = null,
    @Json(name = "subscription_started_at") val subscriptionStartedAt: Long? = null,
    @Json(name = "subscription_expires_at") val subscriptionExpiresAt: Long? = null,
    @Json(name = "account_id") val accountId: String? = null,
    @Json(name = "bound_account_id") val boundAccountId: String? = null,
    @Json(name = "account_type") val accountType: String? = null,
    @Json(name = "email") val email: String? = null,
    @Json(name = "phone") val phone: String? = null,
    @Json(name = "bound_phone") val boundPhone: String? = phone,
    @Json(name = "recovery_secret_hash") val recoverySecretHash: String? = null,
    @Json(name = "account_status") val accountStatus: String? = null
)

@JsonClass(generateAdapter = true)
data class SubscriptionUsageRequest(
    @Json(name = "code") val code: String,
    @Json(name = "user_id") val userId: String,
    @Json(name = "device_id") val deviceId: String = "",
    @Json(name = "public_ip") val publicIp: String,
    @Json(name = "used_contacts") val usedContacts: Int,
    @Json(name = "total_contacts") val totalContacts: Int,
    @Json(name = "deleted_contacts_count") val deletedContactsCount: Int = 0,
    @Json(name = "plan_type") val planType: String = "SUBSCRIBED",
    @Json(name = "elapsed_minutes") val elapsedMinutes: Long? = null,
    @Json(name = "elapsed_seconds") val elapsedSeconds: Long? = null,
    @Json(name = "remaining_minutes") val remainingMinutes: Long? = null,
    @Json(name = "remaining_seconds") val remainingSeconds: Long? = null,
    @Json(name = "subscription_started_at") val subscriptionStartedAt: Long? = null,
    @Json(name = "subscription_expires_at") val subscriptionExpiresAt: Long? = null,
    @Json(name = "account_id") val accountId: String? = null,
    @Json(name = "account_type") val accountType: String? = null,
    @Json(name = "email") val email: String? = null,
    @Json(name = "phone") val phone: String? = null,
    @Json(name = "bound_phone") val boundPhone: String? = phone,
    @Json(name = "recovery_secret_hash") val recoverySecretHash: String? = null
)

@JsonClass(generateAdapter = true)
data class SubscriptionReviewRequest(
    @Json(name = "user_id") val userId: String,
    @Json(name = "device_id") val deviceId: String = "",
    @Json(name = "requested_code") val requestedCode: String = "",
    @Json(name = "public_ip") val publicIp: String,
    @Json(name = "local_ip") val localIp: String,
    @Json(name = "device_model") val deviceModel: String,
    @Json(name = "location_info") val locationInfo: String,
    @Json(name = "saved_contacts_count") val savedContactsCount: Int = 0,
    @Json(name = "notes") val notes: String = "",
    @Json(name = "account_id") val accountId: String? = null,
    @Json(name = "account_type") val accountType: String? = null,
    @Json(name = "email") val email: String? = null,
    @Json(name = "phone") val phone: String? = null,
    @Json(name = "bound_phone") val boundPhone: String? = phone,
    @Json(name = "recovery_secret_hash") val recoverySecretHash: String? = null
)

@JsonClass(generateAdapter = true)
data class ClientSyncItem(
    @Json(name = "phone") val phone: String,
    @Json(name = "original_phone") val originalPhone: String,
    @Json(name = "name") val name: String,
    @Json(name = "source") val source: String,
    @Json(name = "created_at") val createdAt: Long,
    @Json(name = "last_activity") val lastActivity: Long,
    @Json(name = "interaction_count") val interactionCount: Int,
    @Json(name = "is_synced_to_phone") val isSyncedToPhone: Boolean,
    @Json(name = "is_deleted") val isDeleted: Boolean = false
)

@JsonClass(generateAdapter = true)
data class ClientSyncBatchRequest(
    @Json(name = "user_id") val userId: String,
    @Json(name = "device_id") val deviceId: String = "",
    @Json(name = "public_ip") val publicIp: String,
    @Json(name = "plan_type") val planType: String = "FREE",
    @Json(name = "clients") val clients: List<ClientSyncItem>,
    @Json(name = "elapsed_minutes") val elapsedMinutes: Long? = null,
    @Json(name = "elapsed_seconds") val elapsedSeconds: Long? = null,
    @Json(name = "remaining_minutes") val remainingMinutes: Long? = null,
    @Json(name = "remaining_seconds") val remainingSeconds: Long? = null,
    @Json(name = "subscription_started_at") val subscriptionStartedAt: Long? = null,
    @Json(name = "subscription_expires_at") val subscriptionExpiresAt: Long? = null,
    @Json(name = "recovery_secret_hash") val recoverySecretHash: String? = null
)

@JsonClass(generateAdapter = true)
data class SubscriptionApiResponse(
    @Json(name = "valid") val valid: Boolean = false,
    @Json(name = "is_subscribed") val isSubscribed: Boolean = false,
    @Json(name = "is_active") val isActive: Boolean = false,
    @Json(name = "is_trial") val isTrial: Boolean = false,
    @Json(name = "success") val success: Boolean? = null,
    @Json(name = "ok") val ok: Boolean? = null,
    @Json(name = "status") val status: String = "",
    @Json(name = "message") val message: String = "",
    @Json(name = "code") val code: String = "",
    @Json(name = "active_code") val activeCode: String? = null,
    @Json(name = "subscription_code") val subscriptionCode: String? = null,
    @Json(name = "activeCode") val activeCodeCamel: String? = null,
    @Json(name = "subscriptionCode") val subscriptionCodeCamel: String? = null,
    @Json(name = "plan_label") val planLabel: String = "",
    @Json(name = "planLabel") val planLabelCamel: String? = null,
    @Json(name = "plan_name") val planName: String? = null,
    @Json(name = "package_name") val packageName: String? = null,
    @Json(name = "package_label") val packageLabel: String? = null,
    @Json(name = "packageLabel") val packageLabelCamel: String? = null,
    @Json(name = "label") val label: String? = null,
    @Json(name = "title") val title: String? = null,
    @Json(name = "name") val name: String? = null,
    @Json(name = "plan_id") val planId: String? = null,
    @Json(name = "planId") val planIdCamel: String? = null,
    @Json(name = "subscription_tier") val subscriptionTier: String? = null,
    @Json(name = "subscriptionTier") val subscriptionTierCamel: String? = null,
    @Json(name = "plan_type") val planType: String? = null,
    @Json(name = "planType") val planTypeCamel: String? = null,
    @Json(name = "package_type") val packageType: String? = null,
    @Json(name = "packageType") val packageTypeCamel: String? = null,
    @Json(name = "code_type") val codeType: String? = null,
    @Json(name = "subscription_type") val subscriptionType: String? = null,
    @Json(name = "plan") val plan: String? = null,
    @Json(name = "tier") val tier: String? = null,
    @Json(name = "period") val period: String? = null,
    @Json(name = "subscription_period") val subscriptionPeriod: String? = null,
    @Json(name = "subscriptionPeriod") val subscriptionPeriodCamel: String? = null,
    @Json(name = "billing_cycle") val billingCycle: String? = null,
    @Json(name = "subscription_plan") val subscriptionPlan: String? = null,
    @Json(name = "subscription_duration") val subscriptionDuration: String? = null,
    @Json(name = "subscriptionDuration") val subscriptionDurationCamel: String? = null,
    @Json(name = "plan_duration") val planDuration: String? = null,
    @Json(name = "planDuration") val planDurationCamel: String? = null,
    @Json(name = "duration_type") val durationType: String? = null,
    @Json(name = "duration_unit") val durationUnit: String? = null,
    @Json(name = "durationUnit") val durationUnitCamel: String? = null,
    @Json(name = "duration_value") val durationValue: Int = 0,
    @Json(name = "durationValue") val durationValueCamel: Int = 0,
    @Json(name = "interval") val interval: String? = null,
    @Json(name = "interval_count") val intervalCount: Int = 0,
    @Json(name = "intervalCount") val intervalCountCamel: Int = 0,
    @Json(name = "duration") val duration: Any? = null,
    @Json(name = "duration_months") val durationMonths: Int = 0,
    @Json(name = "months") val months: Int = 0,
    @Json(name = "durationMonths") val durationMonthsCamel: Int = 0,
    @Json(name = "plan_months") val planMonths: Int = 0,
    @Json(name = "subscription_months") val subscriptionMonths: Int = 0,
    @Json(name = "valid_months") val validMonths: Int = 0,
    @Json(name = "total_months") val totalMonths: Int = 0,
    @Json(name = "duration_days") val durationDays: Int = 0,
    @Json(name = "durationDays") val durationDaysCamel: Int = 0,
    @Json(name = "days") val days: Int = 0,
    @Json(name = "plan_days") val planDays: Int = 0,
    @Json(name = "valid_days") val validDays: Int = 0,
    @Json(name = "total_days") val totalDays: Int = 0,
    @Json(name = "duration_minutes") val durationMinutes: Long = 0L,
    @Json(name = "durationMinutes") val durationMinutesCamel: Long = 0L,
    @Json(name = "minutes") val minutes: Long = 0L,
    @Json(name = "is_monthly") val isMonthly: Boolean? = null,
    @Json(name = "monthly") val monthly: Boolean? = null,
    @Json(name = "is_annual") val isAnnual: Boolean? = null,
    @Json(name = "annual") val annual: Boolean? = null,
    @Json(name = "is_yearly") val isYearly: Boolean? = null,
    @Json(name = "yearly") val yearly: Boolean? = null,
    @Json(name = "remaining_seconds") val remainingSeconds: Long? = null,
    @Json(name = "remainingSeconds") val remainingSecondsCamel: Long? = null,
    @Json(name = "expires_in_seconds") val expiresInSeconds: Long? = null,
    @Json(name = "expiresInSeconds") val expiresInSecondsCamel: Long? = null,
    @Json(name = "left_seconds") val leftSeconds: Long? = null,
    @Json(name = "leftSeconds") val leftSecondsCamel: Long? = null,
    @Json(name = "remaining_minutes") val remainingMinutes: Long? = null,
    @Json(name = "remainingMinutes") val remainingMinutesCamel: Long? = null,
    @Json(name = "expires_in_minutes") val expiresInMinutes: Long? = null,
    @Json(name = "expiresInMinutes") val expiresInMinutesCamel: Long? = null,
    @Json(name = "left_minutes") val leftMinutes: Long? = null,
    @Json(name = "leftMinutes") val leftMinutesCamel: Long? = null,
    @Json(name = "remaining_hours") val remainingHours: Long? = null,
    @Json(name = "remainingHours") val remainingHoursCamel: Long? = null,
    @Json(name = "remaining_days") val remainingDays: Int? = null,
    @Json(name = "remainingDays") val remainingDaysCamel: Int? = null,
    @Json(name = "expires_in_days") val expiresInDays: Int? = null,
    @Json(name = "expiresInDays") val expiresInDaysCamel: Int? = null,
    @Json(name = "elapsed_minutes") val elapsedMinutes: Long? = null,
    @Json(name = "elapsedMinutes") val elapsedMinutesCamel: Long? = null,
    @Json(name = "consumed_minutes") val consumedMinutes: Long? = null,
    @Json(name = "consumedMinutes") val consumedMinutesCamel: Long? = null,
    @Json(name = "elapsed_hours") val elapsedHours: Long? = null,
    @Json(name = "elapsedHours") val elapsedHoursCamel: Long? = null,
    @Json(name = "elapsed_seconds") val elapsedSeconds: Long? = null,
    @Json(name = "elapsedSeconds") val elapsedSecondsCamel: Long? = null,
    @Json(name = "consumed_seconds") val consumedSeconds: Long? = null,
    @Json(name = "consumedSeconds") val consumedSecondsCamel: Long? = null,
    @Json(name = "elapsed_ms") val elapsedMillis: Long? = null,
    @Json(name = "elapsedMillis") val elapsedMillisCamel: Long? = null,
    @Json(name = "used_minutes") val usedMinutes: Long? = null,
    @Json(name = "usedMinutes") val usedMinutesCamel: Long? = null,
    @Json(name = "is_lifetime") val isLifetime: Boolean = false,
    @Json(name = "max_contacts") val maxContacts: Int? = null,
    @Json(name = "used_contacts") val usedContacts: Int = 0,
    @Json(name = "deleted_contacts_count") val deletedContactsCount: Int = 0,
    @Json(name = "free_contacts_used") val freeContactsUsed: Int = 0,
    @Json(name = "free_contacts_limit") val freeContactsLimit: Int? = null,
    @Json(name = "free_tier_exhausted") val freeTierExhausted: Boolean = false,
    @Json(name = "activated_at") val activatedAt: Long? = null,
    @Json(name = "activatedAt") val activatedAtCamel: Long? = null,
    @Json(name = "started_at") val startedAt: Long? = null,
    @Json(name = "startedAt") val startedAtCamel: Long? = null,
    @Json(name = "start_date") val startDate: Long? = null,
    @Json(name = "startDate") val startDateCamel: Long? = null,
    @Json(name = "subscription_started_at") val subscriptionStartedAt: Long? = null,
    @Json(name = "subscriptionStartedAt") val subscriptionStartedAtCamel: Long? = null,
    @Json(name = "subscription_start") val subscriptionStart: Long? = null,
    @Json(name = "subscriptionStart") val subscriptionStartCamel: Long? = null,
    @Json(name = "activated_date") val activatedDate: Long? = null,
    @Json(name = "activatedDate") val activatedDateCamel: Long? = null,
    @Json(name = "activation_date") val activationDate: Long? = null,
    @Json(name = "activationDate") val activationDateCamel: Long? = null,
    @Json(name = "used_at") val usedAt: Long? = null,
    @Json(name = "usedAt") val usedAtCamel: Long? = null,
    @Json(name = "redeemed_at") val redeemedAt: Long? = null,
    @Json(name = "redeemedAt") val redeemedAtCamel: Long? = null,
    @Json(name = "expires_at") val expiresAt: Long? = null,
    @Json(name = "end_date") val endDate: Long? = null,
    @Json(name = "expiresAt") val expiresAtCamel: Long? = null,
    @Json(name = "endDate") val endDateCamel: Long? = null,
    @Json(name = "expire_at") val expireAt: Long? = null,
    @Json(name = "expireAt") val expireAtCamel: Long? = null,
    @Json(name = "expiry_at") val expiryAt: Long? = null,
    @Json(name = "expiryAt") val expiryAtCamel: Long? = null,
    @Json(name = "expiry_date") val expiryDate: Long? = null,
    @Json(name = "expiration_date") val expirationDate: Long? = null,
    @Json(name = "expired_at") val expiredAt: Long? = null,
    @Json(name = "valid_until") val validUntil: Long? = null,
    @Json(name = "subscription_expires_at") val subscriptionExpiresAt: Long? = null,
    @Json(name = "subscriptionExpiresAt") val subscriptionExpiresAtCamel: Long? = null,
    @Json(name = "subscription_end") val subscriptionEnd: Long? = null,
    @Json(name = "subscriptionEnd") val subscriptionEndCamel: Long? = null,
    @Json(name = "subscription_end_date") val subscriptionEndDate: Long? = null,
    @Json(name = "bound_user_id") val boundUserId: String? = null,
    @Json(name = "boundUserId") val boundUserIdCamel: String? = null,
    @Json(name = "bound_ip") val boundIp: String? = null,
    @Json(name = "device_id") val deviceId: String? = null,
    @Json(name = "enforce_ip_lock") val enforceIpLock: Boolean? = null,
    @Json(name = "prevent_duplicate_per_device") val preventDuplicatePerDevice: Boolean? = null,
    @Json(name = "account_id") val accountId: String? = null,
    @Json(name = "bound_account_id") val boundAccountId: String? = null,
    @Json(name = "boundAccountId") val boundAccountIdCamel: String? = null,
    @Json(name = "accountId") val accountIdCamel: String? = null,
    @Json(name = "account_type") val accountType: String? = null,
    @Json(name = "accountType") val accountTypeCamel: String? = null,
    @Json(name = "account_status") val accountStatus: String? = null,
    @Json(name = "accountStatus") val accountStatusCamel: String? = null,
    @Json(name = "recovery_secret_hash") val recoverySecretHash: String? = null,
    @Json(name = "recoverySecretHash") val recoverySecretHashCamel: String? = null,
    @Json(name = "recovery_hash") val recoveryHash: String? = null,
    @Json(name = "recoveryHash") val recoveryHashCamel: String? = null,
    @Json(name = "recovery_key_hash") val recoveryKeyHash: String? = null,
    @Json(name = "recoveryKeyHash") val recoveryKeyHashCamel: String? = null,
    @Json(name = "secret_hash") val secretHash: String? = null,
    @Json(name = "secretHash") val secretHashCamel: String? = null,
    @Json(name = "email") val email: String? = null,
    @Json(name = "registered_email") val registeredEmail: String? = null,
    @Json(name = "user_email") val userEmail: String? = null,
    @Json(name = "userEmail") val userEmailCamel: String? = null,
    @Json(name = "bound_email") val boundEmail: String? = null,
    @Json(name = "boundEmail") val boundEmailCamel: String? = null,
    @Json(name = "account_email") val accountEmail: String? = null,
    @Json(name = "accountEmail") val accountEmailCamel: String? = null,
    @Json(name = "contact_email") val contactEmail: String? = null,
    @Json(name = "contactEmail") val contactEmailCamel: String? = null,
    @Json(name = "email_address") val emailAddress: String? = null,
    @Json(name = "emailAddress") val emailAddressCamel: String? = null,
    @Json(name = "phone") val phone: String? = null,
    @Json(name = "registered_phone") val registeredPhone: String? = null,
    @Json(name = "user_phone") val userPhone: String? = null,
    @Json(name = "userPhone") val userPhoneCamel: String? = null,
    @Json(name = "bound_phone") val boundPhone: String? = null,
    @Json(name = "boundPhone") val boundPhoneCamel: String? = null,
    @Json(name = "account_phone") val accountPhone: String? = null,
    @Json(name = "accountPhone") val accountPhoneCamel: String? = null,
    @Json(name = "phone_number") val phoneNumber: String? = null,
    @Json(name = "phoneNumber") val phoneNumberCamel: String? = null,
    @Json(name = "mobile") val mobile: String? = null,
    @Json(name = "whatsapp") val whatsapp: String? = null,
    @Json(name = "contact_phone") val contactPhone: String? = null,
    @Json(name = "contactPhone") val contactPhoneCamel: String? = null,
    @Json(name = "account_exists") val accountExists: Boolean? = null,
    @Json(name = "accountExists") val accountExistsCamel: Boolean? = null,
    @Json(name = "account_found") val accountFound: Boolean? = null,
    @Json(name = "accountFound") val accountFoundCamel: Boolean? = null,
    @Json(name = "user_exists") val userExists: Boolean? = null,
    @Json(name = "userExists") val userExistsCamel: Boolean? = null,
    @Json(name = "exists") val exists: Boolean? = null,
    @Json(name = "found") val found: Boolean? = null,
    @Json(name = "matched") val matched: Boolean? = null,
    @Json(name = "verified") val verified: Boolean? = null,
    @Json(name = "is_verified") val isVerified: Boolean? = null,
    @Json(name = "account_verified") val accountVerified: Boolean? = null,
    @Json(name = "is_registered") val isRegistered: Boolean? = null,
    @Json(name = "isRegistered") val isRegisteredCamel: Boolean? = null,
    @Json(name = "error") val error: String? = null,
    @Json(name = "error_code") val errorCode: String? = null,
    @Json(name = "errorCode") val errorCodeCamel: String? = null,
    @Json(name = "data") val data: SubscriptionApiResponse? = null,
    @Json(name = "subscription") val subscription: SubscriptionApiResponse? = null,
    @Json(name = "account") val account: SubscriptionApiResponse? = null,
    @Json(name = "user") val user: SubscriptionApiResponse? = null,
    @Json(name = "profile") val profile: SubscriptionApiResponse? = null,
    @Json(name = "user_profile") val userProfile: SubscriptionApiResponse? = null,
    @Json(name = "userProfile") val userProfileCamel: SubscriptionApiResponse? = null,
    @Json(name = "result") val result: SubscriptionApiResponse? = null,
    @Json(name = "record") val record: SubscriptionApiResponse? = null,
    @Json(name = "details") val details: SubscriptionApiResponse? = null,
    @Json(name = "payload") val payload: SubscriptionApiResponse? = null,
    @Json(name = "client") val client: SubscriptionApiResponse? = null,
    @Json(name = "device") val device: SubscriptionApiResponse? = null,
    @Json(name = "member") val member: SubscriptionApiResponse? = null,
    @Json(name = "code_info") val codeInfo: SubscriptionApiResponse? = null,
    @Json(name = "codeInfo") val codeInfoCamel: SubscriptionApiResponse? = null,
    @Json(name = "subscription_data") val subscriptionData: SubscriptionApiResponse? = null,
    @Json(name = "subscriptionData") val subscriptionDataCamel: SubscriptionApiResponse? = null,
    @Json(name = "usage") val usage: SubscriptionApiResponse? = null,
    @Json(name = "timing") val timing: SubscriptionApiResponse? = null,
    @Json(name = "telemetry") val telemetry: SubscriptionApiResponse? = null,
    @Json(name = "stats") val stats: SubscriptionApiResponse? = null,
    @Json(name = "session") val session: SubscriptionApiResponse? = null,
    @Json(name = "subscription_info") val subscriptionInfo: SubscriptionApiResponse? = null,
    @Json(name = "subscriptionInfo") val subscriptionInfoCamel: SubscriptionApiResponse? = null,
    @Json(name = "user_device_profile") val userDeviceProfile: SubscriptionApiResponse? = null,
    @Json(name = "userDeviceProfile") val userDeviceProfileCamel: SubscriptionApiResponse? = null,
    @Json(name = "meta") val meta: SubscriptionApiResponse? = null
) {
    fun unwrapped(): SubscriptionApiResponse {
        val nested = listOfNotNull(
            subscription, data, account, user, profile, userProfile, userProfileCamel,
            result, record, details, payload, client, device, member,
            codeInfo, codeInfoCamel, subscriptionData, subscriptionDataCamel,
            usage, timing, telemetry, stats, session, subscriptionInfo, subscriptionInfoCamel,
            userDeviceProfile, userDeviceProfileCamel, meta
        )
        if (nested.isEmpty()) return this
        var merged = this
        for (n in nested) {
            val child = n.unwrapped()
            val mergedRemMillis = merged.resolvedRemainingMillis() ?: child.resolvedRemainingMillis()
            merged = merged.copy(
                valid = merged.valid || child.valid,
                isSubscribed = merged.isSubscribed || child.isSubscribed,
                isActive = merged.isActive || child.isActive,
                isTrial = merged.isTrial || child.isTrial,
                success = merged.success ?: child.success,
                ok = merged.ok ?: child.ok,
                status = merged.status.ifBlank { child.status },
                message = merged.message.ifBlank { child.message },
                code = merged.resolvedCode().ifBlank { child.resolvedCode() },
                activeCode = merged.activeCode?.takeIf { it.isNotBlank() } ?: child.activeCode,
                activeCodeCamel = merged.activeCodeCamel?.takeIf { it.isNotBlank() } ?: child.activeCodeCamel,
                subscriptionCode = merged.subscriptionCode?.takeIf { it.isNotBlank() } ?: child.subscriptionCode,
                subscriptionCodeCamel = merged.subscriptionCodeCamel?.takeIf { it.isNotBlank() } ?: child.subscriptionCodeCamel,
                planLabel = merged.resolvedPlanLabel().ifBlank { child.resolvedPlanLabel() },
                planType = merged.planType?.takeIf { it.isNotBlank() } ?: child.planType,
                plan = merged.plan?.takeIf { it.isNotBlank() } ?: child.plan,
                codeType = merged.codeType?.takeIf { it.isNotBlank() } ?: child.codeType,
                subscriptionPlan = merged.subscriptionPlan?.takeIf { it.isNotBlank() } ?: child.subscriptionPlan,
                subscriptionDuration = merged.subscriptionDuration?.takeIf { it.isNotBlank() } ?: child.subscriptionDuration,
                planId = merged.planId?.takeIf { it.isNotBlank() } ?: child.planId,
                subscriptionTier = merged.subscriptionTier?.takeIf { it.isNotBlank() } ?: child.subscriptionTier,
                duration = merged.duration ?: child.duration,
                durationMonths = maxOf(merged.resolvedDurationMonths(), child.resolvedDurationMonths()),
                durationDays = maxOf(merged.resolvedDurationDays(), child.resolvedDurationDays()),
                durationMinutes = maxOf(merged.resolvedDurationMinutes(), child.resolvedDurationMinutes()),
                isMonthly = merged.isMonthly ?: child.isMonthly,
                monthly = merged.monthly ?: child.monthly,
                isAnnual = merged.isAnnual ?: child.isAnnual,
                annual = merged.annual ?: child.annual,
                isYearly = merged.isYearly ?: child.isYearly,
                yearly = merged.yearly ?: child.yearly,
                remainingSeconds = merged.remainingSeconds
                    ?: child.remainingSeconds
                    ?: mergedRemMillis?.let { it / 1000L },
                remainingMinutes = merged.remainingMinutes ?: merged.remainingMinutesCamel
                    ?: child.remainingMinutes ?: child.remainingMinutesCamel,
                remainingDays = merged.remainingDays ?: merged.remainingDaysCamel
                    ?: child.remainingDays ?: child.remainingDaysCamel,
                elapsedMinutes = merged.resolvedElapsedMinutes() ?: child.resolvedElapsedMinutes(),
                elapsedSeconds = merged.resolvedElapsedSeconds() ?: child.resolvedElapsedSeconds(),
                elapsedMillis = merged.resolvedElapsedMillis() ?: child.resolvedElapsedMillis(),
                isLifetime = merged.isLifetime || child.isLifetime,
                maxContacts = merged.maxContacts?.takeIf { it > 0 } ?: child.maxContacts?.takeIf { it > 0 },
                usedContacts = maxOf(merged.usedContacts, child.usedContacts),
                deletedContactsCount = maxOf(merged.deletedContactsCount, child.deletedContactsCount),
                freeContactsUsed = maxOf(merged.freeContactsUsed, child.freeContactsUsed),
                freeContactsLimit = merged.freeContactsLimit ?: child.freeContactsLimit,
                freeTierExhausted = merged.freeTierExhausted || child.freeTierExhausted,
                activatedAt = merged.resolvedActivatedAt() ?: child.resolvedActivatedAt(),
                expiresAt = merged.resolvedExpiresAt() ?: child.resolvedExpiresAt(),
                boundUserId = (merged.boundUserId ?: merged.boundUserIdCamel)?.takeIf { it.isNotBlank() }
                    ?: (child.boundUserId ?: child.boundUserIdCamel)?.takeIf { it.isNotBlank() },
                boundIp = merged.boundIp?.takeIf { it.isNotBlank() } ?: child.boundIp,
                deviceId = merged.deviceId?.takeIf { it.isNotBlank() } ?: child.deviceId,
                enforceIpLock = merged.enforceIpLock ?: child.enforceIpLock,
                preventDuplicatePerDevice = merged.preventDuplicatePerDevice ?: child.preventDuplicatePerDevice,
                accountId = merged.resolvedAccountId() ?: child.resolvedAccountId(),
                boundAccountId = (merged.boundAccountId ?: merged.boundAccountIdCamel)?.takeIf { it.isNotBlank() }
                    ?: (child.boundAccountId ?: child.boundAccountIdCamel)?.takeIf { it.isNotBlank() },
                accountType = (merged.accountType ?: merged.accountTypeCamel)?.takeIf { it.isNotBlank() }
                    ?: (child.accountType ?: child.accountTypeCamel)?.takeIf { it.isNotBlank() },
                accountStatus = (merged.accountStatus ?: merged.accountStatusCamel)?.takeIf { it.isNotBlank() }
                    ?: (child.accountStatus ?: child.accountStatusCamel)?.takeIf { it.isNotBlank() },
                recoverySecretHash = merged.resolvedRecoverySecretHash() ?: child.resolvedRecoverySecretHash(),
                email = merged.resolvedEmail() ?: child.resolvedEmail(),
                phone = merged.resolvedPhone() ?: child.resolvedPhone(),
                accountExists = merged.resolvedStrictExistenceFlag() ?: child.resolvedStrictExistenceFlag(),
                verified = merged.verified ?: child.verified,
                isVerified = merged.isVerified ?: child.isVerified,
                accountVerified = merged.accountVerified ?: child.accountVerified,
                error = merged.error?.takeIf { it.isNotBlank() } ?: child.error,
                errorCode = (merged.errorCode ?: merged.errorCodeCamel)?.takeIf { it.isNotBlank() }
                    ?: (child.errorCode ?: child.errorCodeCamel),
                data = null,
                subscription = null,
                account = null,
                user = null,
                profile = null,
                userProfile = null,
                userProfileCamel = null,
                result = null,
                record = null,
                details = null,
                payload = null,
                client = null,
                device = null,
                member = null,
                codeInfo = null,
                codeInfoCamel = null,
                subscriptionData = null,
                subscriptionDataCamel = null,
                usage = null,
                timing = null,
                telemetry = null,
                stats = null,
                session = null,
                subscriptionInfo = null,
                subscriptionInfoCamel = null,
                userDeviceProfile = null,
                userDeviceProfileCamel = null,
                meta = null
            )
        }
        return merged
    }

    fun resolvedCode(): String = listOfNotNull(
        activeCode,
        activeCodeCamel,
        subscriptionCode,
        subscriptionCodeCamel,
        code
    ).firstOrNull { it.isNotBlank() }?.trim().orEmpty()

    fun resolvedActivatedAt(): Long? = activatedAt
        ?: activatedAtCamel
        ?: startedAt
        ?: startedAtCamel
        ?: startDate
        ?: startDateCamel
        ?: subscriptionStartedAt
        ?: subscriptionStartedAtCamel
        ?: subscriptionStart
        ?: subscriptionStartCamel
        ?: activatedDate
        ?: activatedDateCamel
        ?: activationDate
        ?: activationDateCamel
        ?: usedAt
        ?: usedAtCamel
        ?: redeemedAt
        ?: redeemedAtCamel

    fun resolvedElapsedMinutes(): Long? = elapsedMinutes
        ?: elapsedMinutesCamel
        ?: consumedMinutes
        ?: consumedMinutesCamel
        ?: usedMinutes
        ?: usedMinutesCamel
        ?: (elapsedHours ?: elapsedHoursCamel)?.let { it * 60L }
        ?: resolvedElapsedSeconds()?.let { it / 60L }

    fun resolvedElapsedSeconds(): Long? = elapsedSeconds
        ?: elapsedSecondsCamel
        ?: consumedSeconds
        ?: consumedSecondsCamel
        ?: (elapsedMillis ?: elapsedMillisCamel)?.let { it / 1000L }

    fun resolvedElapsedMillis(): Long? {
        val ms = elapsedMillis ?: elapsedMillisCamel
        if (ms != null && ms >= 0L) return ms
        val secs = elapsedSeconds ?: elapsedSecondsCamel ?: consumedSeconds ?: consumedSecondsCamel
        if (secs != null && secs >= 0L) return secs * 1000L
        val mins = elapsedMinutes ?: elapsedMinutesCamel ?: consumedMinutes ?: consumedMinutesCamel ?: usedMinutes ?: usedMinutesCamel
        if (mins != null && mins >= 0L) return mins * 60_000L
        val hrs = elapsedHours ?: elapsedHoursCamel
        if (hrs != null && hrs >= 0L) return hrs * 3_600_000L
        return null
    }

    fun resolvedExpiresAt(): Long? = expiresAt
        ?: endDate
        ?: expiresAtCamel
        ?: endDateCamel
        ?: expireAt
        ?: expireAtCamel
        ?: expiryAt
        ?: expiryAtCamel
        ?: expiryDate
        ?: expirationDate
        ?: expiredAt
        ?: validUntil
        ?: subscriptionExpiresAt
        ?: subscriptionExpiresAtCamel
        ?: subscriptionEnd
        ?: subscriptionEndCamel
        ?: subscriptionEndDate

    fun resolvedPlanLabel(): String = listOfNotNull(
        planLabel,
        planLabelCamel,
        planName,
        packageName,
        packageLabel,
        packageLabelCamel,
        label,
        title,
        name
    ).firstOrNull { it.isNotBlank() }?.trim().orEmpty()

    fun resolvedAccountId(): String? = accountId?.trim()?.takeIf { it.isNotBlank() }
        ?: boundAccountId?.trim()?.takeIf { it.isNotBlank() }
        ?: boundAccountIdCamel?.trim()?.takeIf { it.isNotBlank() }
        ?: accountIdCamel?.trim()?.takeIf { it.isNotBlank() }

    fun resolvedRecoverySecretHash(): String? = listOfNotNull(
        recoverySecretHash,
        recoverySecretHashCamel,
        recoveryHash,
        recoveryHashCamel,
        recoveryKeyHash,
        recoveryKeyHashCamel,
        secretHash,
        secretHashCamel
    ).firstNotNullOfOrNull {
        gamalprojects.autosavecontactscrm.akramalahmadi.managers.SubscriptionConstants.sanitizeRecoverySecretHash(it)
    }

    fun resolvedEmail(): String? = listOfNotNull(
        email,
        registeredEmail,
        userEmail,
        userEmailCamel,
        boundEmail,
        boundEmailCamel,
        accountEmail,
        accountEmailCamel,
        contactEmail,
        contactEmailCamel,
        emailAddress,
        emailAddressCamel
    ).map { it.trim().lowercase(Locale.US) }
        .firstOrNull { it.contains('@') }

    fun resolvedPhone(): String? = listOfNotNull(
        phone,
        registeredPhone,
        userPhone,
        userPhoneCamel,
        boundPhone,
        boundPhoneCamel,
        accountPhone,
        accountPhoneCamel,
        phoneNumber,
        phoneNumberCamel,
        mobile,
        whatsapp,
        contactPhone,
        contactPhoneCamel
    ).map { it.trim() }
        .firstOrNull { it.any(Char::isDigit) }

    fun resolveServerAccountIdentity(): gamalprojects.autosavecontactscrm.akramalahmadi.managers.NormalizedAccountIdentity? {
        val srvEmail = resolvedEmail()
        val srvPhone = resolvedPhone()
        val srvRawAcct = resolvedAccountId()
            ?.takeIf { !it.equals("pending", ignoreCase = true) && !it.startsWith("USR-", ignoreCase = true) }
        val rawCombined = when {
            srvEmail != null && srvPhone != null -> "$srvEmail|$srvPhone"
            srvEmail != null -> srvEmail
            srvPhone != null -> srvPhone
            srvRawAcct != null -> srvRawAcct
            else -> return null
        }
        return gamalprojects.autosavecontactscrm.akramalahmadi.managers.SubscriptionConstants
            .parseAndNormalizeAccount(rawCombined)
    }

    fun resolvedErrorMessage(): String = listOfNotNull(
        message.takeIf { it.isNotBlank() },
        error?.takeIf { it.isNotBlank() }
    ).firstOrNull().orEmpty().trim()

    fun resolvedAccountExistsFlag(): Boolean? = accountExists
        ?: accountExistsCamel
        ?: accountFound
        ?: accountFoundCamel
        ?: userExists
        ?: userExistsCamel
        ?: isRegistered
        ?: isRegisteredCamel
        ?: exists
        ?: found
        ?: matched
        ?: accountVerified
        ?: verified
        ?: isVerified

    /**
     * Strict account/user existence flags only — excludes verification flags like
     * `verified`, `is_verified`, or `account_verified`, which can legitimately be `false`
     * for an active subscriber who has not yet verified their email/phone.
     */
    fun resolvedStrictExistenceFlag(): Boolean? = accountExists
        ?: accountExistsCamel
        ?: accountFound
        ?: accountFoundCamel
        ?: userExists
        ?: userExistsCamel

    /**
     * Returns true when this response contains positive indicators of an active/paid subscription
     * (never treat such a response as a deleted user record or missing account).
     */
    fun hasActiveSubscriptionIndicators(): Boolean =
        valid ||
            isSubscribed ||
            isActive ||
            resolvedCode().isNotBlank() ||
            planType.equals("SUBSCRIBED", ignoreCase = true) ||
            status.trim().lowercase(Locale.US) in setOf("active", "subscribed")

    fun isAccountExplicitlyMissingInDb(): Boolean {
        val statusNorm = status.trim().lowercase(Locale.US)
        val errCodeNorm = (errorCode ?: errorCodeCamel).orEmpty().trim().lowercase(Locale.US)
        val explicitAccountNotFoundTokens = setOf(
            "account_not_found",
            "user_not_found",
            "email_not_found",
            "phone_not_found",
            "unregistered",
            "not_registered",
            "no_account",
            "missing_account",
            "account_missing",
            "unknown_account",
            "unknown_user",
            "invalid_account"
        )
        if (hasActiveSubscriptionIndicators() &&
            statusNorm !in explicitAccountNotFoundTokens &&
            errCodeNorm !in explicitAccountNotFoundTokens
        ) {
            return false
        }
        if (resolvedStrictExistenceFlag() == false) return true
        if (success == false || ok == false) {
            val combinedMsg = "${status} ${(errorCode ?: errorCodeCamel).orEmpty()} ${resolvedErrorMessage()}".lowercase(Locale.US)
            if (combinedMsg.contains("not") || combinedMsg.contains("missing") || combinedMsg.contains("unknown") ||
                combinedMsg.contains("غير موجود") || combinedMsg.contains("لا يوجد") ||
                combinedMsg.contains("غير مسجل") || combinedMsg.contains("لم يتم العثور")
            ) {
                return true
            }
        }
        if (statusNorm in explicitAccountNotFoundTokens || errCodeNorm in explicitAccountNotFoundTokens) return true
        val msgLower = resolvedErrorMessage().lowercase(Locale.US)
        val mentionsCodeOnly = (msgLower.contains("كود") || msgLower.contains("code")) &&
            !(msgLower.contains("email") || msgLower.contains("phone") || msgLower.contains("account") ||
                msgLower.contains("user") || msgLower.contains("بريد") || msgLower.contains("إيميل") ||
                msgLower.contains("ايميل") || msgLower.contains("رقم") || msgLower.contains("هاتف") ||
                msgLower.contains("حساب") || msgLower.contains("مستخدم"))
        if ((statusNorm == "not_found" || errCodeNorm == "not_found") && !mentionsCodeOnly) {
            return true
        }
        val mentionsAccountWord = msgLower.contains("البريد") || msgLower.contains("الإيميل") ||
            msgLower.contains("الايميل") || msgLower.contains("الرقم") || msgLower.contains("الهاتف") ||
            msgLower.contains("الحساب") || msgLower.contains("المستخدم") ||
            msgLower.contains("email") || msgLower.contains("phone") ||
            msgLower.contains("account") || msgLower.contains("user")
        return msgLower.contains("account not found") ||
            msgLower.contains("user not found") ||
            msgLower.contains("email not found") ||
            msgLower.contains("phone not found") ||
            msgLower.contains("not registered") ||
            msgLower.contains("does not exist") ||
            msgLower.contains("no such account") ||
            msgLower.contains("no such user") ||
            msgLower.contains("غير موجود في قاعدة البيانات") ||
            msgLower.contains("لا يوجد في قاعدة البيانات") ||
            msgLower.contains("غير مسجل في قاعدة البيانات") ||
            ((msgLower.contains("غير موجود") || msgLower.contains("لا يوجد") ||
                msgLower.contains("غير مسجل") || msgLower.contains("لم يتم العثور") ||
                msgLower.contains("غير متوفر") || msgLower.contains("not found")) && mentionsAccountWord)
    }

    /**
     * Returns true strictly when the backend explicitly reports that the current user_id record
     * itself was deleted or does not exist in the database (safe for regenerating a fresh USR- ID).
     * Intentionally ignores active subscription payloads, verification flags, bare HTTP 404s,
     * and email/phone-only lookup errors.
     */
    fun isUserIdExplicitlyDeletedOrMissing(): Boolean {
        if (hasActiveSubscriptionIndicators()) return false
        if (resolvedStrictExistenceFlag() == false) return true
        val statusNorm = status.trim().lowercase(Locale.US)
        val errCodeNorm = (errorCode ?: errorCodeCamel).orEmpty().trim().lowercase(Locale.US)
        val explicitUserDeletedTokens = setOf(
            "user_not_found",
            "user_deleted",
            "deleted_user",
            "unknown_user",
            "no_such_user",
            "user_missing",
            "id_not_found",
            "id_deleted"
        )
        if (statusNorm in explicitUserDeletedTokens || errCodeNorm in explicitUserDeletedTokens) {
            return true
        }
        val msgLower = resolvedErrorMessage().lowercase(Locale.US)
        return msgLower.contains("user not found") ||
            msgLower.contains("user deleted") ||
            msgLower.contains("user has been deleted") ||
            msgLower.contains("no such user") ||
            msgLower.contains("unknown user") ||
            msgLower.contains("المستخدم غير موجود") ||
            msgLower.contains("المستخدم محذوف") ||
            msgLower.contains("تم حذف المستخدم") ||
            msgLower.contains("المعرف غير موجود") ||
            msgLower.contains("المعرّف غير موجود") ||
            msgLower.contains("المعرف محذوف") ||
            msgLower.contains("المعرّف محذوف") ||
            msgLower.contains("تم حذف المعرف") ||
            msgLower.contains("تم حذف المعرّف")
    }

    fun doesEnteredAccountMismatchServer(
        enteredAccountId: String,
        enteredAccountType: String
    ): Boolean {
        val cleanEntered = enteredAccountId.trim()
        if (cleanEntered.isBlank()) return false

        val enteredEmail = when (enteredAccountType) {
            "email" -> cleanEntered.lowercase(Locale.US)
            "both" -> cleanEntered.substringBefore('|').trim().lowercase(Locale.US)
            else -> null
        }
        val enteredPhone = when (enteredAccountType) {
            "phone" -> cleanEntered
            "both" -> cleanEntered.substringAfter('|', "").trim().takeIf { it.isNotBlank() }
            else -> null
        }

        val srvEmail = resolvedEmail()
        val srvPhone = resolvedPhone()
        val srvAcctRaw = resolvedAccountId()
            ?.takeIf { !it.equals("pending", ignoreCase = true) && !it.startsWith("USR-", ignoreCase = true) }

        val srvAcctParts = srvAcctRaw?.split('|', ',')?.map { it.trim() }?.filter { it.isNotBlank() }.orEmpty()
        val srvAcctEmail = srvAcctParts.firstOrNull { it.contains('@') }?.lowercase(Locale.US)
        val srvAcctPhone = srvAcctParts.firstOrNull { !it.contains('@') && it.count(Char::isDigit) >= 7 }

        val effectiveSrvEmail = srvEmail ?: srvAcctEmail
        val effectiveSrvPhone = srvPhone ?: srvAcctPhone

        if (enteredEmail != null && effectiveSrvEmail != null && enteredEmail != effectiveSrvEmail) {
            return true
        }
        if (enteredPhone != null && effectiveSrvPhone != null &&
            !gamalprojects.autosavecontactscrm.akramalahmadi.managers.PhoneNumberUtils.areNumbersEqual(enteredPhone, effectiveSrvPhone)
        ) {
            return true
        }
        return false
    }

    fun resolvedBoundUserId(): String? = listOfNotNull(
        boundUserId,
        boundUserIdCamel
    ).map { it.trim() }.firstOrNull { it.isNotBlank() }

    fun isExplicitConflictResponse(): Boolean {
        val statusNorm = status.trim().lowercase(Locale.US)
        val errCodeNorm = (errorCode ?: errorCodeCamel).orEmpty().trim().lowercase(Locale.US)
        val conflictTokens = setOf(
            "conflict",
            "already_exists",
            "account_exists",
            "email_exists",
            "phone_exists",
            "already_registered",
            "already_bound",
            "already_used",
            "already_taken",
            "duplicate",
            "duplicate_account",
            "duplicate_email",
            "duplicate_phone",
            "account_taken",
            "email_taken",
            "phone_taken",
            "in_use"
        )
        if (statusNorm in conflictTokens || errCodeNorm in conflictTokens) return true
        val msgLower = resolvedErrorMessage().lowercase(Locale.US)
        if (msgLower.isBlank()) return false
        return msgLower.contains("already exists") ||
            msgLower.contains("already registered") ||
            msgLower.contains("already bound") ||
            msgLower.contains("already taken") ||
            msgLower.contains("already in use") ||
            msgLower.contains("already linked") ||
            msgLower.contains("duplicate") ||
            msgLower.contains("مرتبط بحساب آخر") ||
            msgLower.contains("مرتبط مسبق") ||
            msgLower.contains("مستخدم مسبق") ||
            msgLower.contains("موجود مسبق") ||
            msgLower.contains("مسجل مسبق") ||
            msgLower.contains("موجود بالفعل") ||
            msgLower.contains("مسجل بالفعل") ||
            msgLower.contains("مستعمل مسبق") ||
            msgLower.contains("هذا البريد مستخدم") ||
            msgLower.contains("هذا الرقم مستخدم") ||
            msgLower.contains("حساب آخر")
    }

    fun detectExistingAccountConflict(
        enteredAccountId: String,
        enteredAccountType: String,
        localUserIds: Set<String>,
        localRecoverySecretHash: String?,
        treatAccountExistsFlagAsConflict: Boolean
    ): Boolean {
        val normalizedLocalUserIds = localUserIds
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .toSet()
        val serverHash = resolvedRecoverySecretHash()
        val serverUserId = resolvedBoundUserId()

        val hashMismatch = serverHash != null && (
            localRecoverySecretHash.isNullOrBlank() ||
                !serverHash.equals(localRecoverySecretHash, ignoreCase = true)
            )
        val userMismatch = serverUserId != null &&
            normalizedLocalUserIds.isNotEmpty() &&
            serverUserId !in normalizedLocalUserIds

        if (hashMismatch || userMismatch) return true
        if (doesEnteredAccountMismatchServer(enteredAccountId, enteredAccountType)) return true
        if (isExplicitConflictResponse()) return true

        if (treatAccountExistsFlagAsConflict && resolvedAccountExistsFlag() == true) {
            val confirmedSameOwner = serverUserId != null &&
                serverUserId in normalizedLocalUserIds &&
                serverHash != null &&
                !localRecoverySecretHash.isNullOrBlank() &&
                serverHash.equals(localRecoverySecretHash, ignoreCase = true)
            if (!confirmedSameOwner) return true
        }
        return false
    }

    fun isServerConfirmingEnteredAccount(
        enteredAccountId: String,
        enteredAccountType: String
    ): Boolean {
        if (resolvedAccountExistsFlag() == false || isAccountExplicitlyMissingInDb()) return false
        if (doesEnteredAccountMismatchServer(enteredAccountId, enteredAccountType)) return false
        if (resolvedAccountExistsFlag() == true) return true

        val cleanEntered = enteredAccountId.trim()
        if (cleanEntered.isBlank()) return false

        val enteredEmail = when (enteredAccountType) {
            "email" -> cleanEntered.lowercase(Locale.US)
            "both" -> cleanEntered.substringBefore('|').trim().lowercase(Locale.US)
            else -> null
        }
        val enteredPhone = when (enteredAccountType) {
            "phone" -> cleanEntered
            "both" -> cleanEntered.substringAfter('|', "").trim().takeIf { it.isNotBlank() }
            else -> null
        }

        val srvEmail = resolvedEmail()
        val srvPhone = resolvedPhone()
        val srvAcctRaw = resolvedAccountId()
            ?.takeIf { !it.equals("pending", ignoreCase = true) && !it.startsWith("USR-", ignoreCase = true) }
        val srvAcctParts = srvAcctRaw?.split('|', ',')?.map { it.trim() }?.filter { it.isNotBlank() }.orEmpty()
        val effectiveSrvEmail = srvEmail ?: srvAcctParts.firstOrNull { it.contains('@') }?.lowercase(Locale.US)
        val effectiveSrvPhone = srvPhone ?: srvAcctParts.firstOrNull { !it.contains('@') && it.count(Char::isDigit) >= 7 }

        val emailConfirmed = enteredEmail != null && effectiveSrvEmail != null && enteredEmail == effectiveSrvEmail
        val phoneConfirmed = enteredPhone != null && effectiveSrvPhone != null &&
            gamalprojects.autosavecontactscrm.akramalahmadi.managers.PhoneNumberUtils.areNumbersEqual(enteredPhone, effectiveSrvPhone)

        return when (enteredAccountType) {
            "both" -> emailConfirmed && phoneConfirmed
            "email" -> emailConfirmed
            "phone" -> phoneConfirmed
            else -> emailConfirmed || phoneConfirmed
        }
    }

    private fun durationText(): String? = when (val raw = duration) {
        null -> null
        is Number -> {
            val d = raw.toDouble()
            if (d.isFinite() && d % 1.0 == 0.0) d.toLong().toString() else raw.toString()
        }
        is Map<*, *> -> raw.entries.joinToString(" ") { (k, v) ->
            val vText = if (v is Number && v.toDouble() % 1.0 == 0.0) v.toLong().toString() else v?.toString().orEmpty()
            "${k?.toString().orEmpty()} $vText".trim()
        }.trim().takeIf { it.isNotEmpty() }
        else -> raw.toString().trim().takeIf { it.isNotEmpty() }
    }

    private fun mapIntField(vararg keys: String): Int {
        val m = duration as? Map<*, *> ?: return 0
        for (key in keys) {
            val v = m[key]
            when (v) {
                is Number -> if (v.toInt() > 0) return v.toInt()
                is String -> v.trim().toIntOrNull()?.takeIf { it > 0 }?.let { return it }
            }
        }
        return 0
    }

    private fun mapStringField(vararg keys: String): String? {
        val m = duration as? Map<*, *> ?: return null
        for (key in keys) {
            val v = m[key]?.toString()?.trim()?.takeIf { it.isNotEmpty() }
            if (v != null) return v
        }
        return null
    }

    fun resolvedPlanDescriptor(): String = listOfNotNull(
        planType,
        planTypeCamel,
        packageType,
        packageTypeCamel,
        codeType,
        subscriptionType,
        plan,
        tier,
        planId,
        planIdCamel,
        subscriptionTier,
        subscriptionTierCamel,
        period,
        subscriptionPeriod,
        subscriptionPeriodCamel,
        billingCycle,
        subscriptionPlan,
        subscriptionDuration,
        subscriptionDurationCamel,
        planDuration,
        planDurationCamel,
        durationType,
        durationUnit,
        durationUnitCamel,
        interval,
        durationText()
    ).filter { it.isNotBlank() }.joinToString(" ")

    fun explicitNumericDurationMonths(): Int = maxOf(
        durationMonths,
        months,
        durationMonthsCamel,
        planMonths,
        subscriptionMonths,
        validMonths,
        totalMonths,
        mapIntField("months", "duration_months", "durationMonths")
    )

    fun resolvedDurationMonths(): Int {
        val rawDur = durationText()?.trim().orEmpty()
        val labelMonths = SubscriptionConstants.extractExplicitMonthsFromText(resolvedPlanLabel())
        val descriptorMonths = SubscriptionConstants.extractExplicitMonthsFromText(resolvedPlanDescriptor())
        val textDurationMonths = SubscriptionConstants.extractExplicitMonthsFromText(rawDur)

        val explicit = explicitNumericDurationMonths()
        if (explicit == 1) {
            val multiMonthOverride = sequenceOf(textDurationMonths, labelMonths, descriptorMonths)
                .firstOrNull { it in 2..11 }
            return multiMonthOverride ?: 1
        }
        if (explicit > 0) return explicit

        if (isMonthly == true || monthly == true) {
            val multiMonthOverride = sequenceOf(textDurationMonths, labelMonths, descriptorMonths)
                .firstOrNull { it in 2..11 }
            return multiMonthOverride ?: 1
        }
        if (isAnnual == true || annual == true || isYearly == true || yearly == true) {
            val shorterExplicit = sequenceOf(textDurationMonths, labelMonths, descriptorMonths)
                .firstOrNull { it in 1..11 }
            return shorterExplicit ?: 12
        }

        val unitHint = "${durationType.orEmpty()} ${durationUnit.orEmpty()} ${durationUnitCamel.orEmpty()} ${period.orEmpty()} ${subscriptionPeriod.orEmpty()} ${subscriptionPeriodCamel.orEmpty()} ${billingCycle.orEmpty()} ${interval.orEmpty()} ${mapStringField("unit", "type", "interval").orEmpty()}".uppercase()
        val unitCount = maxOf(durationValue, durationValueCamel, intervalCount, intervalCountCamel, mapIntField("value", "count", "amount"))
        if (unitCount > 0 && (unitHint.contains("MONTH") || unitHint.contains("شهر"))) {
            return unitCount
        }
        if (textDurationMonths > 0) return textDurationMonths
        if (rawDur.isNotBlank()) {
            val numOnly = SubscriptionConstants.normalizeDigitsToAscii(rawDur).toIntOrNull()
            if (numOnly != null && numOnly > 0 && (unitHint.contains("MONTH") || unitHint.contains("شهر"))) {
                return numOnly
            }
        }
        if (labelMonths > 0) return labelMonths
        if (descriptorMonths > 0) return descriptorMonths
        return 0
    }

    fun resolvedDurationDays(): Int {
        val explicit = maxOf(
            durationDays,
            durationDaysCamel,
            days,
            planDays,
            validDays,
            totalDays,
            mapIntField("days", "duration_days", "durationDays")
        )
        if (explicit > 0) return explicit
        val unitHint = "${durationType.orEmpty()} ${durationUnit.orEmpty()} ${durationUnitCamel.orEmpty()} ${period.orEmpty()} ${subscriptionPeriod.orEmpty()} ${subscriptionPeriodCamel.orEmpty()} ${billingCycle.orEmpty()} ${interval.orEmpty()} ${mapStringField("unit", "type", "interval").orEmpty()}".uppercase()
        val unitCount = maxOf(durationValue, durationValueCamel, intervalCount, intervalCountCamel, mapIntField("value", "count", "amount"))
        if (unitCount > 0 && (unitHint.contains("DAY") || unitHint.contains("يوم"))) {
            return unitCount
        }
        val rawDur = durationText()?.trim()?.uppercase().orEmpty()
        if (rawDur.isBlank()) return 0
        Regex("^(\\d+)\\s*[\\-_]*\\s*(DAYS?|D|يوم|أيام|يوماً)$").find(rawDur)?.let { mr ->
            return mr.groupValues[1].toIntOrNull() ?: 0
        }
        val numOnly = rawDur.toIntOrNull()
        if (numOnly != null && numOnly > 0) {
            if (unitHint.contains("DAY") || unitHint.contains("يوم")) {
                return numOnly
            }
        }
        return 0
    }

    fun resolvedDurationMinutes(): Long {
        val explicit = maxOf(durationMinutes, durationMinutesCamel, minutes, mapIntField("minutes", "duration_minutes", "durationMinutes").toLong())
        if (explicit > 0L) return explicit
        val unitHint = "${durationType.orEmpty()} ${durationUnit.orEmpty()} ${durationUnitCamel.orEmpty()} ${period.orEmpty()} ${interval.orEmpty()} ${mapStringField("unit", "type", "interval").orEmpty()}".uppercase()
        val unitCount = maxOf(durationValue, durationValueCamel, intervalCount, intervalCountCamel, mapIntField("value", "count", "amount"))
        if (unitCount > 0 && (unitHint.contains("MIN") || unitHint.contains("دقيق"))) {
            return unitCount.toLong()
        }
        val rawDur = durationText()?.trim()?.uppercase().orEmpty()
        if (rawDur.isBlank()) return 0L
        Regex("^(\\d+)\\s*[\\-_]*\\s*(MINUTES?|MINS?|MINT|دقيقة|دقائق)$").find(rawDur)?.let { mr ->
            return mr.groupValues[1].toLongOrNull() ?: 0L
        }
        return 0L
    }

    fun resolvedRemainingMillis(): Long? {
        val secs = remainingSeconds ?: remainingSecondsCamel
            ?: expiresInSeconds ?: expiresInSecondsCamel
            ?: leftSeconds ?: leftSecondsCamel
        if (secs != null && secs > 0L) return secs * 1000L
        val remMins = remainingMinutes ?: remainingMinutesCamel
            ?: expiresInMinutes ?: expiresInMinutesCamel
            ?: leftMinutes ?: leftMinutesCamel
        if (remMins != null && remMins > 0L) return remMins * 60_000L
        val remHours = remainingHours ?: remainingHoursCamel
        if (remHours != null && remHours > 0L) return remHours * 3_600_000L
        val remDays = remainingDays ?: remainingDaysCamel ?: expiresInDays ?: expiresInDaysCamel
        if (remDays != null && remDays > 0) return remDays * 86_400_000L
        return null
    }

    companion object {
        private val errorMoshi: Moshi by lazy {
            Moshi.Builder()
                .add(ResilientSubscriptionResponseAdapterFactory())
                .add(NullSafeStringAdapterFactory())
                .add(FlexibleIntAdapterFactory())
                .add(FlexibleBooleanAdapterFactory())
                .add(FlexibleLongAdapterFactory())
                .build()
        }
        private val errorAdapter by lazy {
            errorMoshi.adapter(SubscriptionApiResponse::class.java)
        }

        fun parseErrorPayload(rawJson: String?): SubscriptionApiResponse? {
            val trimmed = rawJson?.trim().orEmpty()
            if (trimmed.isBlank() || !trimmed.startsWith("{")) return null
            return try {
                errorAdapter.fromJson(trimmed)?.unwrapped()
            } catch (_: Exception) {
                null
            }
        }
    }
}

@JsonClass(generateAdapter = true)
data class RecoverIdentityRequest(
    @Json(name = "email") val email: String? = null,
    @Json(name = "phone") val phone: String? = null,
    @Json(name = "current_user_id") val currentUserId: String,
    @Json(name = "android_id") val androidId: String? = null,
    @Json(name = "install_uuid") val installUuid: String? = null,
    @Json(name = "device_model") val deviceModel: String? = null,
    @Json(name = "os_version") val osVersion: String? = null,
    @Json(name = "public_ip") val publicIp: String? = null,
    @Json(name = "local_ip") val localIp: String? = null,
    @Json(name = "network_type") val networkType: String? = null
)

@JsonClass(generateAdapter = true)
data class RecoverIdentityResponse(
    @Json(name = "found") val found: Boolean = false,
    @Json(name = "message") val message: String = "",
    @Json(name = "old_user_id") val oldUserId: String? = null,
    @Json(name = "account_id") val accountId: String? = null,
    @Json(name = "account_type") val accountType: String? = null,
    @Json(name = "account_status") val accountStatus: String? = null,
    @Json(name = "plan_label") val planLabel: String? = null,
    @Json(name = "subscription_expires_at") val subscriptionExpiresAt: Long? = null,
    @Json(name = "remaining_minutes") val remainingMinutes: Long? = null,
    @Json(name = "device_model") val deviceModel: String? = null,
    @Json(name = "user_fullname") val userFullname: String? = null,
    @Json(name = "bound_email") val boundEmail: String? = null,
    @Json(name = "bound_phone") val boundPhone: String? = null,
    @Json(name = "restore_count") val restoreCount: Int? = null,
    @Json(name = "confirm_token") val confirmToken: String? = null,
    @Json(name = "confirm_expires_at") val confirmExpiresAt: Long? = null,
    @Json(name = "recovery_secret_hash") val recoverySecretHash: String? = null,
    @Json(name = "recoverySecretHash") val recoverySecretHashCamel: String? = null,
    @Json(name = "recovery_hash") val recoveryHash: String? = null,
    @Json(name = "recoveryHash") val recoveryHashCamel: String? = null,
    @Json(name = "recovery_code_hash") val recoveryCodeHash: String? = null,
    @Json(name = "has_recovery_code") val hasRecoveryCode: Boolean? = null,
    @Json(name = "has_recovery_secret") val hasRecoverySecret: Boolean? = null,
    @Json(name = "recovery_configured") val recoveryConfigured: Boolean? = null
) {
    fun resolvedRecoverySecretHash(): String? = listOf(
        recoverySecretHash,
        recoverySecretHashCamel,
        recoveryHash,
        recoveryHashCamel,
        recoveryCodeHash
    ).firstNotNullOfOrNull { it?.trim()?.takeIf { s -> s.isNotBlank() } }

    fun resolvedHasRecoveryCode(): Boolean? =
        hasRecoveryCode ?: hasRecoverySecret ?: recoveryConfigured
}

@JsonClass(generateAdapter = true)
data class ConfirmRecoverIdentityRequest(
    @Json(name = "confirm_token") val confirmToken: String,
    @Json(name = "current_user_id") val currentUserId: String,
    @Json(name = "recovery_secret_hash") val recoverySecretHash: String? = null,
    @Json(name = "android_id") val androidId: String? = null,
    @Json(name = "install_uuid") val installUuid: String? = null,
    @Json(name = "device_model") val deviceModel: String? = null,
    @Json(name = "os_version") val osVersion: String? = null,
    @Json(name = "public_ip") val publicIp: String? = null,
    @Json(name = "local_ip") val localIp: String? = null,
    @Json(name = "network_type") val networkType: String? = null
)

@JsonClass(generateAdapter = true)
data class ConfirmRecoverIdentityResponse(
    @Json(name = "success") val success: Boolean = false,
    @Json(name = "message") val message: String = "",
    @Json(name = "old_user_id") val oldUserId: String? = null,
    @Json(name = "current_user_id") val currentUserId: String? = null,
    @Json(name = "account_id") val accountId: String? = null,
    @Json(name = "account_status") val accountStatus: String? = null,
    @Json(name = "subscription_expires_at") val subscriptionExpiresAt: Long? = null,
    @Json(name = "remaining_minutes") val remainingMinutes: Long? = null,
    @Json(name = "plan_label") val planLabel: String? = null,
    @Json(name = "synced") val synced: Boolean = false,
    @Json(name = "recovery_verified") val recoveryVerified: Boolean? = null,
    @Json(name = "recoveryVerified") val recoveryVerifiedCamel: Boolean? = null,
    @Json(name = "verified") val verified: Boolean? = null,
    @Json(name = "recovery_secret_hash") val recoverySecretHash: String? = null,
    @Json(name = "recoverySecretHash") val recoverySecretHashCamel: String? = null,
    @Json(name = "recovery_hash") val recoveryHash: String? = null
) {
    fun resolvedRecoveryVerified(): Boolean? =
        recoveryVerified ?: recoveryVerifiedCamel ?: verified

    fun resolvedRecoverySecretHash(): String? = listOf(
        recoverySecretHash,
        recoverySecretHashCamel,
        recoveryHash
    ).firstNotNullOfOrNull { it?.trim()?.takeIf { s -> s.isNotBlank() } }
}

@JsonClass(generateAdapter = true)
data class UsageLogRequest(
    @Json(name = "user_id") val userId: String,
    @Json(name = "device_id") val deviceId: String = "",
    @Json(name = "ip") val ip: String? = null
)

@JsonClass(generateAdapter = true)
data class UsageLogResponse(
    @Json(name = "ok") val ok: Boolean = false,
    @Json(name = "is_duplicate") val isDuplicate: Boolean = false,
    @Json(name = "message") val message: String = ""
)

interface SubscriptionApiService {

    @POST("api/subscription/connect")
    suspend fun connectAndSyncUser(
        @Header("Authorization") authorization: String?,
        @Header("X-API-Key") apiKey: String?,
        @Body request: SubscriptionConnectRequest
    ): Response<SubscriptionApiResponse>

    @POST("api/subscription/activate")
    suspend fun activateCode(
        @Header("Authorization") authorization: String?,
        @Header("X-API-Key") apiKey: String?,
        @Body request: SubscriptionActivateRequest
    ): Response<SubscriptionApiResponse>

    @POST("api/subscription/verify")
    suspend fun verifySession(
        @Header("Authorization") authorization: String?,
        @Header("X-API-Key") apiKey: String?,
        @Body request: SubscriptionVerifyRequest
    ): Response<SubscriptionApiResponse>

    @POST("api/subscription/usage")
    suspend fun reportUsage(
        @Header("Authorization") authorization: String?,
        @Header("X-API-Key") apiKey: String?,
        @Body request: SubscriptionUsageRequest
    ): Response<SubscriptionApiResponse>

    @POST("api/subscription/review-request")
    suspend fun submitReviewRequest(
        @Header("Authorization") authorization: String?,
        @Header("X-API-Key") apiKey: String?,
        @Body request: SubscriptionReviewRequest
    ): Response<SubscriptionApiResponse>

    @POST("api/clients/sync")
    suspend fun syncClients(
        @Header("Authorization") authorization: String?,
        @Header("X-API-Key") apiKey: String?,
        @Body request: ClientSyncBatchRequest
    ): Response<SubscriptionApiResponse>

    @POST("api/subscription/recover-identity")
    suspend fun recoverIdentity(
        @Header("Authorization") authorization: String?,
        @Header("X-API-Key") apiKey: String?,
        @Body request: RecoverIdentityRequest
    ): Response<RecoverIdentityResponse>

    @POST("api/subscription/recover-identity/confirm")
    suspend fun confirmRecoverIdentity(
        @Header("Authorization") authorization: String?,
        @Header("X-API-Key") apiKey: String?,
        @Body request: ConfirmRecoverIdentityRequest
    ): Response<ConfirmRecoverIdentityResponse>

    @POST("api/mobile/subscriptions/{code}/use")
    suspend fun logCodeUsage(
        @Header("Authorization") authorization: String?,
        @Header("X-API-Key") apiKey: String?,
        @Path("code") code: String,
        @Body request: UsageLogRequest
    ): Response<UsageLogResponse>

    companion object {
        @Volatile
        private var cachedKey: String? = null

        @Volatile
        private var cachedService: SubscriptionApiService? = null

        private val recentEndpointTraces = ConcurrentHashMap<String, EndpointResponseTrace>()

        fun getRecentEndpointTraces(): Map<String, EndpointResponseTrace> = recentEndpointTraces.toMap()

        fun clearEndpointTraces() {
            recentEndpointTraces.clear()
        }

        private fun collectJsonKeysAndLeaves(
            rawBody: String,
            keysOut: MutableList<String>,
            leavesOut: MutableMap<String, String>
        ) {
            val trimmed = rawBody.trim()
            if (trimmed.isBlank()) return
            fun walk(prefix: String, value: Any?) {
                when (value) {
                    is JSONObject -> {
                        val iter = value.keys()
                        while (iter.hasNext()) {
                            val k = iter.next()
                            val child = value.opt(k)
                            val path = if (prefix.isEmpty()) k else "$prefix.$k"
                            if (child != null && child != JSONObject.NULL) {
                                if (child !is JSONObject && child !is JSONArray) {
                                    keysOut.add(path)
                                    val vStr = child.toString().trim()
                                    if (vStr.isNotBlank() && keysOut.size <= 80) {
                                        leavesOut.putIfAbsent(k.lowercase(Locale.US), vStr)
                                        leavesOut.putIfAbsent(path.lowercase(Locale.US), vStr)
                                    }
                                } else {
                                    walk(path, child)
                                }
                            }
                        }
                    }
                    is JSONArray -> {
                        if (value.length() > 0) {
                            walk(prefix, value.opt(0))
                        }
                    }
                }
            }
            try {
                when {
                    trimmed.startsWith("{") -> walk("", JSONObject(trimmed))
                    trimmed.startsWith("[") -> walk("", JSONArray(trimmed))
                }
            } catch (_: Throwable) {
            }
        }

        fun extractApiKey(databaseUrl: String): String? {
            return ServerEndpointConfig.parse(databaseUrl)?.authToken
        }

        fun create(databaseUrl: String): SubscriptionApiService? {
            val trimmed = databaseUrl.trim()
            synchronized(this) {
                if (cachedKey == trimmed && cachedService != null) {
                    return cachedService
                }
            }

            val invalidReason = ServerEndpointConfig.isPlaceholderOrInvalidScheme(trimmed)
            if (invalidReason != null) {
                return null
            }

            val endpoint = ServerEndpointConfig.parse(trimmed) ?: return null

            return try {
                // Inject extracted server token on every request and capture response metadata trace
                val authAndTraceInterceptor = Interceptor { chain ->
                    val original = chain.request()
                    val builder = original.newBuilder()

                    val token = endpoint.authToken
                    val paramName = endpoint.authParamName
                    if (!token.isNullOrBlank()) {
                        if (original.header("Authorization").isNullOrBlank()) {
                            builder.header("Authorization", "Bearer $token")
                        }
                        if (original.header("X-API-Key").isNullOrBlank()) {
                            builder.header("X-API-Key", token)
                        }
                        if (original.header("X-Mobile-API").isNullOrBlank()) {
                            builder.header("X-Mobile-API", token)
                        }
                        if (!paramName.isNullOrBlank() && original.url.queryParameter(paramName) == null) {
                            val newUrl = original.url.newBuilder()
                                .addQueryParameter(paramName, token)
                                .build()
                            builder.url(newUrl)
                        }
                    }

                    val response = chain.proceed(builder.build())
                    val endpointKey = original.url.encodedPath.trimEnd('/').substringAfterLast('/')
                    if (endpointKey in setOf("connect", "verify", "activate", "usage", "sync")) {
                        val peekText = try {
                            response.peekBody(32_768L).string()
                        } catch (_: Throwable) {
                            ""
                        }
                        val keys = mutableListOf<String>()
                        val leaves = mutableMapOf<String, String>()
                        collectJsonKeysAndLeaves(peekText, keys, leaves)
                        recentEndpointTraces[endpointKey] = EndpointResponseTrace(
                            endpointKey = endpointKey,
                            httpCode = response.code,
                            isSuccessful = response.isSuccessful,
                            returnedKeys = keys.distinct().take(40),
                            leafValuesByKey = leaves,
                            errorSnippet = if (!response.isSuccessful) peekText.trim().take(180) else null,
                            timestampMillis = System.currentTimeMillis()
                        )
                    }
                    response
                }

                // Generous timeouts to support Render cold-start wakeups without blocking UI
                val client = OkHttpClient.Builder()
                    .connectTimeout(20, TimeUnit.SECONDS)
                    .readTimeout(30, TimeUnit.SECONDS)
                    .writeTimeout(30, TimeUnit.SECONDS)
                    .callTimeout(45, TimeUnit.SECONDS)
                    .addInterceptor(authAndTraceInterceptor)
                    .build()

                val moshi = Moshi.Builder()
                    .add(ResilientSubscriptionResponseAdapterFactory())
                    .add(NullSafeStringAdapterFactory())
                    .add(FlexibleIntAdapterFactory())
                    .add(FlexibleBooleanAdapterFactory())
                    .add(FlexibleLongAdapterFactory())
                    .build()

                val service = Retrofit.Builder()
                    .baseUrl(endpoint.baseUrl)
                    .client(client)
                    .addConverterFactory(MoshiConverterFactory.create(moshi))
                    .build()
                    .create(SubscriptionApiService::class.java)

                synchronized(this) {
                    cachedKey = trimmed
                    cachedService = service
                }

                service
            } catch (_: Exception) {
                null
            }
        }
    }
}
