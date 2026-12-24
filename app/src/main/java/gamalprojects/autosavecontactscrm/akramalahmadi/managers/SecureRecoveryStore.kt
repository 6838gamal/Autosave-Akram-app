package gamalsolutions.gamalprojects.autosavecontactscrm.managers

import android.content.Context
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Persists a hardware/device-bound AES-256-GCM encrypted copy of the hashed recovery
 * secret in app-private storage so the secret hash stays encrypted at rest locally,
 * never stores plaintext recovery codes, and can always be recovered or sent to the backend.
 */
object SecureRecoveryStore {
    private const val PREFS_NAME = "secure_recovery_vault"
    private const val KEYSTORE_PROVIDER = "AndroidKeyStore"
    private const val KEY_ALIAS = "gamal_crm_recovery_hash_aes_v1"
    private const val AES_GCM_MODE = "AES/GCM/NoPadding"
    private const val GCM_TAG_BITS = 128
    private const val IV_BYTES = 12
    private const val KEY_PREFIX_USER = "enc_user_"
    private const val KEY_PREFIX_ACCOUNT = "enc_acct_"
    private const val KEY_LATEST = "enc_latest"
    private const val FALLBACK_SECRET_CONTEXT = "GamalCRM::VaultFallback::AES256::v1"

    private val lock = Any()
    private val secureRandom = SecureRandom()

    fun saveRecoveryHash(
        context: Context,
        userId: String?,
        accountId: String?,
        rawOrHash: String?
    ): String? {
        val safeHash = SubscriptionConstants.sanitizeRecoverySecretHash(rawOrHash) ?: return null
        val encrypted = encryptValue(context, safeHash) ?: return safeHash
        synchronized(lock) {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val editor = prefs.edit()
            editor.putString(KEY_LATEST, encrypted)
            userId?.trim()?.takeIf { it.isNotBlank() }?.let { uid ->
                editor.putString(keyForUser(uid), encrypted)
            }
            accountId?.trim()?.takeIf {
                it.isNotBlank() &&
                    !it.equals(SubscriptionConstants.ACCOUNT_TYPE_PENDING, ignoreCase = true) &&
                    !it.startsWith("USR-", ignoreCase = true)
            }?.let { acct ->
                editor.putString(keyForAccount(acct), encrypted)
            }
            editor.apply()
        }
        return safeHash
    }

    fun loadRecoveryHash(
        context: Context,
        userId: String?,
        accountId: String?
    ): String? {
        synchronized(lock) {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val normalizedAccount = accountId?.trim()?.takeIf {
                it.isNotBlank() &&
                    !it.equals(SubscriptionConstants.ACCOUNT_TYPE_PENDING, ignoreCase = true) &&
                    !it.startsWith("USR-", ignoreCase = true)
            }
            val normalizedUser = userId?.trim()?.takeIf { it.isNotBlank() }
            val candidates = buildList {
                normalizedAccount?.let { add(keyForAccount(it)) }
                normalizedUser?.let { add(keyForUser(it)) }
                if (normalizedAccount == null && normalizedUser == null) {
                    add(KEY_LATEST)
                }
            }
            for (prefKey in candidates) {
                val ciphertext = prefs.getString(prefKey, null)?.takeIf { it.isNotBlank() } ?: continue
                val decrypted = decryptValue(context, ciphertext)
                val sanitized = SubscriptionConstants.sanitizeRecoverySecretHash(decrypted)
                if (sanitized != null) {
                    return sanitized
                }
            }
            return null
        }
    }

    fun hasEncryptedVaultEntry(
        context: Context,
        userId: String?,
        accountId: String?
    ): Boolean {
        synchronized(lock) {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val normalizedAccount = accountId?.trim()?.takeIf {
                it.isNotBlank() &&
                    !it.equals(SubscriptionConstants.ACCOUNT_TYPE_PENDING, ignoreCase = true) &&
                    !it.startsWith("USR-", ignoreCase = true)
            }
            val normalizedUser = userId?.trim()?.takeIf { it.isNotBlank() }
            val keys = buildList {
                normalizedAccount?.let { add(keyForAccount(it)) }
                normalizedUser?.let { add(keyForUser(it)) }
                if (normalizedAccount == null && normalizedUser == null) {
                    add(KEY_LATEST)
                }
            }
            return keys.any { !prefs.getString(it, null).isNullOrBlank() }
        }
    }

    private fun keyForUser(userId: String): String = "$KEY_PREFIX_USER${sha256Short(userId)}"

    private fun keyForAccount(accountId: String): String = "$KEY_PREFIX_ACCOUNT${sha256Short(accountId.lowercase())}"

    private fun sha256Short(value: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8))
        return digest.take(12).joinToString("") { "%02x".format(it) }
    }

    private fun encryptValue(context: Context, plainHash: String): String? {
        return try {
            val (modeTag, key) = resolveAesKey(context)
            val cipher = Cipher.getInstance(AES_GCM_MODE)
            val iv = ByteArray(IV_BYTES)
            if (modeTag == "KS") {
                cipher.init(Cipher.ENCRYPT_MODE, key)
                val actualIv = cipher.iv
                val encrypted = cipher.doFinal(plainHash.toByteArray(Charsets.UTF_8))
                "$modeTag:${Base64.encodeToString(actualIv, Base64.NO_WRAP)}:${Base64.encodeToString(encrypted, Base64.NO_WRAP)}"
            } else {
                secureRandom.nextBytes(iv)
                cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
                val encrypted = cipher.doFinal(plainHash.toByteArray(Charsets.UTF_8))
                "$modeTag:${Base64.encodeToString(iv, Base64.NO_WRAP)}:${Base64.encodeToString(encrypted, Base64.NO_WRAP)}"
            }
        } catch (_: Throwable) {
            null
        }
    }

    private fun decryptValue(context: Context, encoded: String): String? {
        return try {
            val parts = encoded.split(':')
            if (parts.size != 3) return null
            val modeTag = parts[0]
            val iv = Base64.decode(parts[1], Base64.NO_WRAP)
            val cipherBytes = Base64.decode(parts[2], Base64.NO_WRAP)
            val key = if (modeTag == "KS") {
                getOrCreateKeystoreKey() ?: resolveFallbackAesKey(context)
            } else {
                resolveFallbackAesKey(context)
            }
            val cipher = Cipher.getInstance(AES_GCM_MODE)
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
            String(cipher.doFinal(cipherBytes), Charsets.UTF_8)
        } catch (_: Throwable) {
            null
        }
    }

    private fun resolveAesKey(context: Context): Pair<String, SecretKey> {
        val ksKey = getOrCreateKeystoreKey()
        return if (ksKey != null) {
            "KS" to ksKey
        } else {
            "FB" to resolveFallbackAesKey(context)
        }
    }

    private fun getOrCreateKeystoreKey(): SecretKey? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return null
        return try {
            val keyStore = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
            val existing = keyStore.getKey(KEY_ALIAS, null) as? SecretKey
            if (existing != null) return existing
            val keyGen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE_PROVIDER)
            val spec = KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
            keyGen.init(spec)
            keyGen.generateKey()
        } catch (_: Throwable) {
            null
        }
    }

    private fun resolveFallbackAesKey(context: Context): SecretKey {
        val deviceSeed = "${UserIdentityManager.getImmutableDeviceId(context)}|${context.packageName}|$FALLBACK_SECRET_CONTEXT"
        val keyBytes = MessageDigest.getInstance("SHA-256").digest(deviceSeed.toByteArray(Charsets.UTF_8))
        return SecretKeySpec(keyBytes, "AES")
    }
}
