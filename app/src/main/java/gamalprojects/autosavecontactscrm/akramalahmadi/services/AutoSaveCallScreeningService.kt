package gamalprojects.autosavecontactscrm.akramalahmadi.services

import android.os.Build
import android.telecom.Call
import android.telecom.CallScreeningService
import android.util.Log
import androidx.annotation.Keep
import gamalprojects.autosavecontactscrm.akramalahmadi.database.AppDatabase
import gamalprojects.autosavecontactscrm.akramalahmadi.managers.PhoneNumberUtils
import gamalprojects.autosavecontactscrm.akramalahmadi.repositories.ContactsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

@Keep
class AutoSaveCallScreeningService : CallScreeningService() {

    private val serviceScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val recentlyProcessed = ConcurrentHashMap<String, Long>()
    @Volatile
    internal var repo: ContactsRepository? = null

    override fun onCreate() {
        super.onCreate()
        try {
            if (repo == null) {
                repo = ContactsRepository(AppDatabase.getDatabase(applicationContext))
            }
            Log.d(TAG, "AutoSaveCallScreeningService created")
        } catch (t: Throwable) {
            Log.e(TAG, "Failed to initialize AutoSaveCallScreeningService: ${t.message}", t)
        }
    }

    override fun onScreenCall(callDetails: Call.Details) {
        // Respond immediately with a passive allow response so incoming calls are never delayed or blocked
        val response = CallResponse.Builder()
            .setDisallowCall(false)
            .setRejectCall(false)
            .setSkipCallLog(false)
            .setSkipNotification(false)
            .build()
        try {
            respondToCall(callDetails, response)
        } catch (t: Throwable) {
            Log.e(TAG, "respondToCall failed: ${t.message}", t)
        }

        try {
            val sourceLabel = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                when (callDetails.callDirection) {
                    Call.Details.DIRECTION_OUTGOING -> "مكالمة صادرة"
                    Call.Details.DIRECTION_INCOMING -> "مكالمة واردة"
                    else -> "مكالمة واردة"
                }
            } else {
                "مكالمة واردة"
            }

            val rawHandle = callDetails.handle?.schemeSpecificPart
                ?.substringBefore(';')
                ?.substringBefore('@')
                ?.trim()
                .orEmpty()
            val fallbackCaller = callDetails.callerDisplayName?.trim().orEmpty()
            val candidate = if (PhoneNumberUtils.cleanNumber(rawHandle).length >= 7) rawHandle else fallbackCaller
            processCallNumber(candidate, sourceLabel)
        } catch (t: Throwable) {
            Log.e(TAG, "Error extracting call handle: ${t.message}", t)
        }
    }

    internal fun processCallNumber(rawNumber: String, sourceLabel: String = "مكالمة واردة") {
        val cleaned = PhoneNumberUtils.cleanNumber(rawNumber)
        if (cleaned.length < 7) return

        val normalized = PhoneNumberUtils.normalize(cleaned)
        if (normalized.length < 7) return

        val now = System.currentTimeMillis()
        val lastSeen = recentlyProcessed[normalized]
        if (lastSeen != null && (now - lastSeen) < DEDUP_WINDOW_MS) return

        recentlyProcessed[normalized] = now
        if (recentlyProcessed.size > 500) {
            recentlyProcessed.entries.removeIf { (now - it.value) > DEDUP_CLEANUP_MS }
        }

        val displayPhone = if (rawNumber.trim().startsWith("+")) "+$cleaned" else cleaned
        serviceScope.launch {
            try {
                val activeRepo = repo ?: ContactsRepository(AppDatabase.getDatabase(applicationContext)).also {
                    repo = it
                }
                activeRepo.processNewConnection(
                    context = applicationContext,
                    rawNumber = displayPhone,
                    source = sourceLabel,
                    contentSnippet = "$sourceLabel (فرز المكالمات)"
                )
            } catch (t: Throwable) {
                Log.e(TAG, "Failed to save screened call contact: ${t.message}", t)
            }
        }
    }

    override fun onDestroy() {
        try {
            serviceScope.cancel()
        } catch (t: Throwable) {
            Log.e(TAG, "Error cancelling service scope: ${t.message}", t)
        }
        Log.d(TAG, "AutoSaveCallScreeningService destroyed")
        super.onDestroy()
    }

    companion object {
        private const val TAG = "CallScreeningService"
        private const val DEDUP_WINDOW_MS = 60_000L
        private const val DEDUP_CLEANUP_MS = 120_000L
    }
}
