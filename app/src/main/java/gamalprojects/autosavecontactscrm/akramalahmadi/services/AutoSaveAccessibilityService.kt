package gamalprojects.autosavecontactscrm.akramalahmadi.services

import android.accessibilityservice.AccessibilityService
import android.os.Build
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.annotation.Keep
import gamalprojects.autosavecontactscrm.akramalahmadi.database.AppDatabase
import gamalprojects.autosavecontactscrm.akramalahmadi.managers.PhoneNumberUtils
import gamalprojects.autosavecontactscrm.akramalahmadi.managers.WhatsAppMonitoringConfig
import gamalprojects.autosavecontactscrm.akramalahmadi.repositories.ContactsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * Strictly scoped AccessibilityService that only listens to WhatsApp and WhatsApp Business
 * to detect and auto-save unsaved phone numbers visible on screen while the user scrolls.
 */
@Keep
class AutoSaveAccessibilityService : AccessibilityService() {

    private val serviceScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val recentlyProcessed = ConcurrentHashMap<String, Long>()
    private val lastScanTimeMs = AtomicLong(0L)

    @Volatile
    internal var repo: ContactsRepository? = null

    override fun onCreate() {
        super.onCreate()
        try {
            if (repo == null) {
                repo = ContactsRepository(AppDatabase.getDatabase(applicationContext))
            }
            Log.d(TAG, "AutoSaveAccessibilityService created")
        } catch (t: Throwable) {
            Log.e(TAG, "Failed to initialize AutoSaveAccessibilityService: ${t.message}", t)
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        isConnected = true
        Log.i(TAG, "AutoSaveAccessibilityService connected")
        AutoSaveForegroundService.startIfEnabled(applicationContext)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        try {
            val safeEvent = event ?: return
            if (!WhatsAppMonitoringConfig.isScrollCaptureEnabled(applicationContext)) return

            val pkg = safeEvent.packageName?.toString() ?: return
            val sourceLabel = WhatsAppMonitoringConfig.resolveAccessibilitySourceIfEnabled(applicationContext, pkg)
                ?: return

            val eventType = safeEvent.eventType
            if (eventType != AccessibilityEvent.TYPE_VIEW_SCROLLED &&
                eventType != AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED &&
                eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
            ) {
                return
            }

            // Throttle scans so scrolling remains smooth and battery-friendly
            val now = System.currentTimeMillis()
            val prev = lastScanTimeMs.get()
            if (eventType == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED && (now - prev) < SCAN_DEBOUNCE_MS) {
                return
            }
            if ((now - prev) < MIN_SCAN_INTERVAL_MS) {
                return
            }
            if (!lastScanTimeMs.compareAndSet(prev, now)) {
                return
            }

            val rootNode = try {
                rootInActiveWindow
            } catch (_: Throwable) {
                null
            }
            val eventNode = try {
                safeEvent.source
            } catch (_: Throwable) {
                null
            }

            val capturedTexts = ArrayList<String>(48)
            try {
                // Collect text from the event source first (fast path on scroll)
                if (eventNode != null) {
                    collectNodeTexts(eventNode, capturedTexts, depth = 0, remainingBudget = intArrayOf(MAX_NODES))
                }
                // Also inspect active window root when scrolling lists/group member sheets
                if (rootNode != null && capturedTexts.size < MAX_CAPTURED_STRINGS) {
                    collectNodeTexts(rootNode, capturedTexts, depth = 0, remainingBudget = intArrayOf(MAX_NODES))
                }
                // Fallback to event text list if node tree is empty
                if (safeEvent.text.isNotEmpty()) {
                    for (cs in safeEvent.text) {
                        val s = cs?.toString()?.trim()
                        if (!s.isNullOrEmpty() && capturedTexts.size < MAX_CAPTURED_STRINGS) {
                            capturedTexts.add(s)
                        }
                    }
                }
            } finally {
                recycleSafely(eventNode)
                recycleSafely(rootNode)
            }

            if (capturedTexts.isEmpty()) return

            val candidates = extractPhoneCandidates(capturedTexts)
            if (candidates.isEmpty()) return

            val freshCandidates = candidates.filter { candidate ->
                val norm = PhoneNumberUtils.normalize(candidate.phoneNumber)
                if (norm.length < 7) return@filter false
                val dedupKey = "$pkg:$norm"
                val seenAt = recentlyProcessed[dedupKey]
                if (seenAt != null && (now - seenAt) < DEDUP_WINDOW_MS) {
                    false
                } else {
                    recentlyProcessed[dedupKey] = now
                    true
                }
            }

            if (recentlyProcessed.size > 500) {
                recentlyProcessed.entries.removeIf { (now - it.value) > DEDUP_CLEANUP_MS }
            }

            if (freshCandidates.isEmpty()) return

            serviceScope.launch {
                try {
                    val activeRepo = repo ?: ContactsRepository(AppDatabase.getDatabase(applicationContext)).also {
                        repo = it
                    }
                    for (candidate in freshCandidates) {
                        activeRepo.processNewConnection(
                            context = applicationContext,
                            rawNumber = candidate.phoneNumber,
                            source = sourceLabel,
                            contentSnippet = "رصد أثناء التمرير ($sourceLabel)",
                            pushName = candidate.pushName
                        )
                    }
                } catch (t: Throwable) {
                    Log.e(TAG, "Failed saving scroll-captured contacts: ${t.message}", t)
                }
            }
        } catch (t: Throwable) {
            Log.e(TAG, "Error handling accessibility event: ${t.message}", t)
        }
    }

    private fun collectNodeTexts(
        node: AccessibilityNodeInfo,
        out: MutableList<String>,
        depth: Int,
        remainingBudget: IntArray
    ) {
        if (depth > MAX_DEPTH || remainingBudget[0] <= 0 || out.size >= MAX_CAPTURED_STRINGS) return
        remainingBudget[0]--

        try {
            val text = node.text?.toString()?.trim()
            if (!text.isNullOrEmpty() && text.length in 7..80) {
                out.add(text)
            }
            val desc = node.contentDescription?.toString()?.trim()
            if (!desc.isNullOrEmpty() && desc.length in 7..80 && desc != text) {
                out.add(desc)
            }

            val childCount = node.childCount
            for (i in 0 until childCount) {
                if (remainingBudget[0] <= 0 || out.size >= MAX_CAPTURED_STRINGS) break
                val child = try {
                    node.getChild(i)
                } catch (_: Throwable) {
                    null
                } ?: continue
                try {
                    collectNodeTexts(child, out, depth + 1, remainingBudget)
                } finally {
                    recycleSafely(child)
                }
            }
        } catch (_: Throwable) {
            // Node may become stale mid-scroll; safely ignore
        }
    }

    private fun recycleSafely(node: AccessibilityNodeInfo?) {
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
        try {
            serviceScope.cancel()
        } catch (t: Throwable) {
            Log.e(TAG, "Error cancelling accessibility scope: ${t.message}", t)
        }
        Log.d(TAG, "AutoSaveAccessibilityService destroyed")
        super.onDestroy()
    }

    companion object {
        private const val TAG = "AutoSaveAccessibility"
        private const val MIN_SCAN_INTERVAL_MS = 220L
        private const val SCAN_DEBOUNCE_MS = 450L
        private const val MAX_DEPTH = 18
        private const val MAX_NODES = 220
        private const val MAX_CAPTURED_STRINGS = 120
        private const val DEDUP_WINDOW_MS = 60_000L
        private const val DEDUP_CLEANUP_MS = 120_000L

        private val BIDI_REGEX = Regex("[\\u200E\\u200F\\u202A-\\u202E\\u2066-\\u2069]")
        private val PHONE_CANDIDATE_REGEX = Regex(
            """(\+?[\d\u0660-\u0669\u06F0-\u06F9][\d\u0660-\u0669\u06F0-\u06F9\s\-().]{6,20}[\d\u0660-\u0669\u06F0-\u06F9])"""
        )
        private val DATE_LIKE_REGEX = Regex("""^\s*\d{1,4}[/\-.]\d{1,2}[/\-.]\d{1,4}\s*$""")
        private val TIME_LIKE_REGEX = Regex("""^\s*\d{1,2}:\d{2}(?::\d{2})?\s*([AaPp][Mm]|ص|م)?\s*$""")

        @Volatile
        var isConnected: Boolean = false
            private set

        /**
         * Extracts plausible unsaved phone numbers from raw UI texts collected during scrolling.
         * Rejects dates, timestamps, short numbers, and malformed digit sequences.
         */
        internal fun extractPhoneCandidates(rawTexts: List<String>): List<ExtractedNotificationContact> {
            val seenNorms = HashSet<String>()
            val results = ArrayList<ExtractedNotificationContact>()

            for (raw in rawTexts) {
                val cleanedText = BIDI_REGEX.replace(raw, "").trim()
                if (cleanedText.length < 7) continue
                if (DATE_LIKE_REGEX.matches(cleanedText) || TIME_LIKE_REGEX.matches(cleanedText)) continue

                for (match in PHONE_CANDIDATE_REGEX.findAll(cleanedText)) {
                    val token = match.value.trim()
                    val digits = PhoneNumberUtils.cleanNumber(token)
                    // Require realistic phone length (7..15 digits) and avoid 7-digit plain fragments without '+'
                    if (digits.length !in 7..15) continue
                    val hasIntlPrefix = token.startsWith("+") || digits.startsWith("00")
                    if (!hasIntlPrefix && digits.length < 8) continue
                    // Skip date strings like 2026-12-27 that slip past full-line check
                    if (token.count { it == '-' } == 2 && token.length <= 10 && !hasIntlPrefix) continue
                    // Skip strings made of a single repeated digit (e.g., 00000000)
                    if (digits.toSet().size <= 1) continue

                    val norm = PhoneNumberUtils.normalize(digits)
                    if (norm.length < 7 || !seenNorms.add(norm)) continue

                    val displayPhone = if (token.startsWith("+")) "+$digits" else digits
                    // Use any remaining clean alphabetic snippet as an optional Push Name
                    val remainder = cleanedText
                        .replaceFirst(match.value, " ")
                        .replace(Regex("[()\\[\\]~•|,:]+"), " ")
                        .trim()
                    val pushName = if (remainder.length in 2..40 &&
                        remainder.any { it.isLetter() || it.code in 0x0600..0x06FF } &&
                        !remainder.contains("واتساب") &&
                        !remainder.contains("whatsapp", ignoreCase = true)
                    ) {
                        gamalprojects.autosavecontactscrm.akramalahmadi.managers.AppPreferences.sanitizePushName(remainder)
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
