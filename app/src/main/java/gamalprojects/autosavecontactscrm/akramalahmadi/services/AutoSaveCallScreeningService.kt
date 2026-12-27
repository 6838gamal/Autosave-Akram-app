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
            val isIncoming = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                callDetails.callDirection == Call.Details.DIRECTION_INCOMING
            } else {
                true
            }
            if (!isIncoming) return

            val rawNumber = callDetails.handle?.schemeSpecificPart?.trim().orEmpty()
            processCallNumber(rawNumber)
        } catch (t: Throwable) {
            Log.e(TAG, "Error extracting call handle: ${t.message}", t)
        }
    }

    internal fun processCallNumber(rawNumber: String) {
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

        serviceScope.launch {
            try {
                val activeRepo = repo ?: ContactsRepository(AppDatabase.getDatabase(applicationContext)).also {
                    repo = it
                }
                activeRepo.processNewConnection(
                    context = applicationContext,
                    rawNumber = cleaned,
                    source = "مكالمة واردة",
                    contentSnippet = "مكالمة واردة (فرز المكالمات)"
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
