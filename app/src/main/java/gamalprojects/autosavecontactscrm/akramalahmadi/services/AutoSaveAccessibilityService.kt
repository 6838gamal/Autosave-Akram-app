package gamalprojects.autosavecontactscrm.akramalahmadi.services

import android.accessibilityservice.AccessibilityService
import android.os.Build
import android.os.SystemClock
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.annotation.Keep
import gamalprojects.autosavecontactscrm.akramalahmadi.database.AppDatabase
import gamalprojects.autosavecontactscrm.akramalahmadi.managers.AppPreferences
import gamalprojects.autosavecontactscrm.akramalahmadi.managers.PhoneNumberUtils
import gamalprojects.autosavecontactscrm.akramalahmadi.managers.WhatsAppMonitoringConfig
import gamalprojects.autosavecontactscrm.akramalahmadi.repositories.ContactsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

@Keep
class AutoSaveAccessibilityService : AccessibilityService() {

    private val serviceJob = SupervisorJob()
    private val serviceScope = CoroutineScope(serviceJob + Dispatchers.IO)

    private lateinit var db: AppDatabase
    private lateinit var repo: ContactsRepository

    private var pendingScanJob: Job? = null
    private var lastScanElapsedMs: Long = 0L
    private val recentCapturedNorms = ConcurrentHashMap<String, Long>()

    override fun onCreate() {
        super.onCreate()
        try {
            db = AppDatabase.getDatabase(applicationContext)
            repo = ContactsRepository(db)
            Log.d(TAG, "AutoSaveAccessibilityService created")
        } catch (t: Throwable) {
            Log.e(TAG, "Failed to initialize AutoSaveAccessibilityService: ${t.message}", t)
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        isConnected = true
        Log.i(TAG, "AutoSaveAccessibilityService connected")
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        try {
            if (!WhatsAppMonitoringConfig.isScrollCaptureEnabled(applicationContext)) return

            val pkg = event.packageName?.toString() ?: return
            val sourceLabel = WhatsAppMonitoringConfig.resolveAccessibilitySourceIfEnabled(applicationContext, pkg)
                ?: return

            val eventType = event.eventType
            if (eventType != AccessibilityEvent.TYPE_VIEW_SCROLLED &&
                eventType != AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED &&
                eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
            ) {
                return
            }

            val now = SystemClock.elapsedRealtime()
            val delayMs = if (eventType == AccessibilityEvent.TYPE_VIEW_SCROLLED) {
                if (now - lastScanElapsedMs >= MIN_SCAN_INTERVAL_MS) 0L else MIN_SCAN_INTERVAL_MS
            } else {
                SCAN_DEBOUNCE_MS
            }

            pendingScanJob?.cancel()
            pendingScanJob = serviceScope.launch {
                if (delayMs > 0L) delay(delayMs)
                scanActiveWindow(sourceLabel)
            }
        } catch (t: Throwable) {
            Log.w(TAG, "onAccessibilityEvent error: ${t.message}")
        }
    }

    private suspend fun scanActiveWindow(sourceLabel: String) {
        if (!::repo.isInitialized) return
        val nowElapsed = SystemClock.elapsedRealtime()
        if (nowElapsed - lastScanElapsedMs < MIN_SCAN_INTERVAL_MS) return
        lastScanElapsedMs = nowElapsed

        val root = try {
            rootInActiveWindow
        } catch (_: Throwable) {
            null
        } ?: return

        val capturedTexts = ArrayList<CapturedNodeText>(MAX_CAPTURED_STRINGS)
        val visitedCount = IntArray(1)
        try {
            collectNodeTexts(root, 0, visitedCount, capturedTexts)
        } catch (t: Throwable) {
            Log.w(TAG, "Error traversing accessibility tree: ${t.message}")
        } finally {
            safeRecycle(root)
        }

        if (capturedTexts.isEmpty()) return

        val candidates = extractPhoneCandidatesFromNodes(capturedTexts)
        if (candidates.isEmpty()) return

        val nowWall = System.currentTimeMillis()
        pruneRecentCache(nowWall)

        for (candidate in candidates) {
            val norm = PhoneNumberUtils.normalize(candidate.phoneNumber)
            if (norm.length < 7) continue
            val lastSeen = recentCapturedNorms[norm]
            if (lastSeen != null && nowWall - lastSeen < DEDUP_TTL_MS) {
                continue
            }
            recentCapturedNorms[norm] = nowWall
            try {
                repo.processNewConnection(
                    context = applicationContext,
                    rawNumber = candidate.phoneNumber,
                    source = sourceLabel,
                    contentSnippet = "التقاط تلقائي أثناء التمرير",
                    pushName = candidate.pushName
                )
            } catch (t: Throwable) {
                Log.w(TAG, "Failed saving scrolled contact ${candidate.phoneNumber}: ${t.message}")
            }
        }
    }

    private fun collectNodeTexts(
        node: AccessibilityNodeInfo,
        depth: Int,
        visitedCount: IntArray,
        outTexts: MutableList<CapturedNodeText>
    ) {
        if (depth > MAX_DEPTH || visitedCount[0] >= MAX_NODES || outTexts.size >= MAX_CAPTURED_STRINGS) {
            return
        }
        visitedCount[0]++

        try {
            val text = node.text?.toString()?.trim()
            if (!text.isNullOrEmpty() && text.length in 7..160) {
                outTexts.add(CapturedNodeText(text = text, allowPushName = true))
            }
            val desc = node.contentDescription?.toString()?.trim()
            if (!desc.isNullOrEmpty() && desc.length in 7..160 && desc != text) {
                // Screen-reader contentDescription often contains UI labels like "صورة الملف الشخصي لـ +967..."
                outTexts.add(CapturedNodeText(text = desc, allowPushName = false))
            }

            val childCount = node.childCount
            for (i in 0 until childCount) {
                if (visitedCount[0] >= MAX_NODES || outTexts.size >= MAX_CAPTURED_STRINGS) break
                val child = try {
                    node.getChild(i)
                } catch (_: Throwable) {
                    null
                } ?: continue
                try {
                    collectNodeTexts(child, depth + 1, visitedCount, outTexts)
                } finally {
                    safeRecycle(child)
                }
            }
        } catch (_: Throwable) {
        }
    }

    private fun pruneRecentCache(nowWall: Long) {
        if (recentCapturedNorms.size < 250) return
        val iterator = recentCapturedNorms.entries.iterator()
        while (iterator.hasNext()) {
            val entry = iterator.next()
            if (nowWall - entry.value >= DEDUP_TTL_MS) {
                iterator.remove()
            }
        }
    }

    private fun safeRecycle(node: AccessibilityNodeInfo?) {
        if (node == null) return
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            try {
                @Suppress("DEPRECATION")
                node.recycle()
            } catch (_: Throwable) {
            }
        }
    }

    override fun onInterrupt() {
        Log.d(TAG, "AutoSaveAccessibilityService interrupted")
    }

    override fun onDestroy() {
        isConnected = false
        pendingScanJob?.cancel()
        serviceScope.cancel()
        super.onDestroy()
        Log.d(TAG, "AutoSaveAccessibilityService destroyed")
    }

    companion object {
        private const val TAG = "AutoSaveAccessSvc"
        private const val MIN_SCAN_INTERVAL_MS = 220L
        private const val SCAN_DEBOUNCE_MS = 450L
        private const val MAX_DEPTH = 18
        private const val MAX_NODES = 220
        private const val MAX_CAPTURED_STRINGS = 120
        private const val DEDUP_TTL_MS = 60_000L

        private val BIDI_REGEX = Regex("[\\u200E\\u200F\\u202A-\\u202E\\u2066-\\u2069]")
        private val PHONE_CANDIDATE_REGEX = Regex(
            """(\+?[\d\u0660-\u0669\u06F0-\u06F9][\d\u0660-\u0669\u06F0-\u06F9\s\-().]{6,20}[\d\u0660-\u0669\u06F0-\u06F9])"""
        )
        private val DATE_LIKE_REGEX = Regex("""^\s*\d{1,4}[/\-.]\d{1,2}[/\-.]\d{1,4}\s*$""")
        private val TIME_LIKE_REGEX = Regex("""^\s*\d{1,2}:\d{2}(?::\d{2})?\s*([AaPp][Mm]|ص|م)?\s*$""")

        @Volatile
        var isConnected: Boolean = false
            private set

        internal data class CapturedNodeText(
            val text: String,
            val allowPushName: Boolean
        )

        private val TILDE_PUSH_NAME_REGEX = Regex("""~\s*([^\n:•|()\[\]]{2,40})""")

        /**
         * Extracts plausible unsaved phone numbers from raw UI texts collected during scrolling.
         * Rejects dates, timestamps, short numbers, and malformed digit sequences.
         */
        internal fun extractPhoneCandidates(rawTexts: List<String>): List<ExtractedNotificationContact> {
            return extractPhoneCandidatesFromNodes(
                rawTexts.map { CapturedNodeText(text = it, allowPushName = true) }
            )
        }

        internal fun extractPhoneCandidatesFromNodes(
            nodes: List<CapturedNodeText>
        ): List<ExtractedNotificationContact> {
            val seenNorms = HashSet<String>()
            val results = ArrayList<ExtractedNotificationContact>()

            for (entry in nodes) {
                val cleanedText = BIDI_REGEX.replace(entry.text, "").trim()
                if (cleanedText.length < 7) continue
                if (DATE_LIKE_REGEX.matches(cleanedText) || TIME_LIKE_REGEX.matches(cleanedText)) continue

                for (match in PHONE_CANDIDATE_REGEX.findAll(cleanedText)) {
                    val token = match.value.trim()
                    val digits = PhoneNumberUtils.cleanNumber(token)
                    if (digits.length !in 7..15) continue
                    val hasIntlPrefix = token.startsWith("+") || digits.startsWith("00")
                    if (!hasIntlPrefix && digits.length < 8) continue
                    if (token.count { it == '-' } == 2 && token.length <= 10 && !hasIntlPrefix) continue
                    if (digits.toSet().size <= 1) continue

                    val norm = PhoneNumberUtils.normalize(digits)
                    if (norm.length < 7 || !seenNorms.add(norm)) continue

                    val displayPhone = if (token.startsWith("+")) "+$digits" else digits
                    // Only accept push names from visible node.text that explicitly carry WhatsApp's "~ Name" marker;
                    // never from contentDescription or arbitrary adjacent UI/media words like "صورة" / "فيديو".
                    val pushName = if (entry.allowPushName) {
                        val remainder = cleanedText.replaceFirst(match.value, " ").trim()
                        val tildeMatch = TILDE_PUSH_NAME_REGEX.find(remainder)
                        tildeMatch?.groupValues?.getOrNull(1)?.let { candidateName ->
                            AppPreferences.sanitizePushName(candidateName)
                        }
                    } else {
                        null
                    }

                    results.add(
                        ExtractedNotificationContact(
                            phoneNumber = displayPhone,
                            pushName = pushName
                        )
                    )
                }
            }

            return results
        }
    }
}
