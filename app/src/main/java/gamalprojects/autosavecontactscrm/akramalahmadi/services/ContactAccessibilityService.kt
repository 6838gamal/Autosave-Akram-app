package gamalsolutions.gamalprojects.autosavecontactscrm.services

import android.accessibilityservice.AccessibilityService
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import gamalsolutions.gamalprojects.autosavecontactscrm.database.AppDatabase
import gamalsolutions.gamalprojects.autosavecontactscrm.managers.PhoneNumberUtils
import gamalsolutions.gamalprojects.autosavecontactscrm.managers.WhatsAppMonitoringConfig
import gamalsolutions.gamalprojects.autosavecontactscrm.repositories.ContactsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

class ContactAccessibilityService : AccessibilityService() {

    private val scope = CoroutineScope(Dispatchers.IO)
    internal lateinit var repo: ContactsRepository
    private val recentlyProcessed = ConcurrentHashMap<String, Long>()

    override fun onCreate() {
        super.onCreate()
        val db = AppDatabase.getDatabase(this)
        repo = ContactsRepository(db)
        Log.d("ContactAccessibility", "Accessibility Service Created")
        AutoSaveForegroundService.startIfEnabled(applicationContext)
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        Log.d("ContactAccessibility", "Accessibility Service Connected")
        AutoSaveForegroundService.startIfEnabled(applicationContext)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        val packageName = event.packageName?.toString() ?: return
        val sourceLabel = WhatsAppMonitoringConfig.resolveAccessibilitySourceIfEnabled(applicationContext, packageName)
            ?: return

        val rootNode = rootInActiveWindow ?: event.source ?: return
        val candidates = LinkedHashSet<String>()
        collectCandidateNumbers(rootNode, candidates)
        if (candidates.isEmpty()) return

        processAccessibilityCandidates(packageName, sourceLabel, candidates)
    }

    internal fun processAccessibilityCandidates(
        packageName: String,
        sourceLabel: String,
        candidates: Set<String>
    ) {
        val now = System.currentTimeMillis()
        val toProcess = candidates.filter { candidate ->
            val norm = PhoneNumberUtils.normalize(candidate)
            if (norm.length < 7) return@filter false
            val dedupKey = "$packageName:$norm"
            val lastSeen = recentlyProcessed[dedupKey]
            if (lastSeen != null && (now - lastSeen) < 60_000L) {
                false
            } else {
                recentlyProcessed[dedupKey] = now
                true
            }
        }
        if (recentlyProcessed.size > 500) {
            recentlyProcessed.entries.removeIf { (now - it.value) > 120_000L }
        }
        if (toProcess.isEmpty()) return

        scope.launch {
            for (potentialNumber in toProcess) {
                Log.d("ContactAccessibility", "Detected potential number in $sourceLabel UI: $potentialNumber")
                repo.processNewConnection(
                    applicationContext,
                    potentialNumber,
                    sourceLabel,
                    "التقاط من شاشة $sourceLabel"
                )
            }
        }
    }

    internal suspend fun processAccessibilityTextsSync(
        packageName: String?,
        texts: List<String>
    ): Int {
        val pkg = packageName ?: return 0
        val sourceLabel = WhatsAppMonitoringConfig.resolveAccessibilitySourceIfEnabled(applicationContext, pkg)
            ?: return 0

        val candidates = LinkedHashSet<String>()
        for (text in texts) {
            val trimmed = text.trim()
            if (trimmed.isNotEmpty()) {
                extractRawNumberIfValid(trimmed)?.let { candidates.add(it) }
            }
        }
        if (candidates.isEmpty()) return 0

        val now = System.currentTimeMillis()
        val toProcess = candidates.filter { candidate ->
            val norm = PhoneNumberUtils.normalize(candidate)
            if (norm.length < 7) return@filter false
            val dedupKey = "$pkg:$norm"
            val lastSeen = recentlyProcessed[dedupKey]
            if (lastSeen != null && (now - lastSeen) < 60_000L) {
                false
            } else {
                recentlyProcessed[dedupKey] = now
                true
            }
        }
        if (toProcess.isEmpty()) return 0

        var savedCount = 0
        for (potentialNumber in toProcess) {
            val saved = repo.processNewConnection(
                applicationContext,
                potentialNumber,
                sourceLabel,
                "التقاط من شاشة $sourceLabel"
            )
            if (saved) savedCount++
        }
        return savedCount
    }

    private fun collectCandidateNumbers(node: AccessibilityNodeInfo?, out: MutableSet<String>) {
        if (node == null) return

        val text = node.text?.toString()?.trim()
        if (!text.isNullOrEmpty()) {
            extractRawNumberIfValid(text)?.let { out.add(it) }
        }
        val contentDesc = node.contentDescription?.toString()?.trim()
        if (!contentDesc.isNullOrEmpty() && contentDesc != text) {
            extractRawNumberIfValid(contentDesc)?.let { out.add(it) }
        }

        for (i in 0 until node.childCount) {
            collectCandidateNumbers(node.getChild(i), out)
        }
    }

    /**
     * Checks if a string looks like a Yemen, Saudi, or international mobile/phone number.
     * Preserves leading '+' detection BEFORE stripping formatting characters (and ignores
     * BiDi directional marks commonly inserted by WhatsApp around phone numbers).
     */
    internal fun extractRawNumberIfValid(text: String): String? {
        // Avoid alphabetic texts (contact names, messages)
        if (text.any { it.isLetter() }) return null

        val stripped = text
            .replace(BIDI_AND_FORMAT_CHARS_REGEX, "")
            .trim()
        if (stripped.isEmpty()) return null

        val hasLeadingPlus = stripped.startsWith("+")
        val plainDigits = PhoneNumberUtils.cleanNumber(stripped)
        if (plainDigits.length < 8 || plainDigits.length > 17) return null

        // Explicit international format starting with '+' (e.g. +966..., +967..., +971..., +20...)
        if (hasLeadingPlus && plainDigits.length in 10..15) {
            return "+$plainDigits"
        }

        // Explicit '00' international prefix (e.g. 009665..., 009677..., 009715...)
        if (plainDigits.startsWith("00") && plainDigits.length in 12..17) {
            val without00 = plainDigits.removePrefix("00")
            if (without00.length in 10..15) {
                return "+$without00"
            }
        }

        // Match Yemen Mobile 9-digit formats (77, 78, 73, 71, 70)
        if (plainDigits.length == 9 && (
                plainDigits.startsWith("77") ||
                    plainDigits.startsWith("78") ||
                    plainDigits.startsWith("73") ||
                    plainDigits.startsWith("71") ||
                    plainDigits.startsWith("70")
                )
        ) {
            return plainDigits
        }

        // Match Yemen international lengths without '+' (967xxxxxxxxx)
        if (plainDigits.startsWith("967") && plainDigits.length == 12) {
            return "+$plainDigits"
        }

        // Match Saudi formats without '+' (9665xxxxxxxx, 9661xxxxxxxx, 05xxxxxxxx, 5xxxxxxxx)
        if (plainDigits.startsWith("966") && plainDigits.length == 12) {
            return "+$plainDigits"
        }
        if (plainDigits.startsWith("05") && plainDigits.length == 10) {
            return plainDigits
        }
        if (plainDigits.startsWith("5") && plainDigits.length == 9) {
            return plainDigits
        }

        return null
    }

    private companion object {
        val BIDI_AND_FORMAT_CHARS_REGEX = Regex("[\\u200E\\u200F\\u202A-\\u202E\\u2066-\\u2069\\uFEFF]")
    }

    override fun onInterrupt() {
        Log.d("ContactAccessibility", "Accessibility Service Interrupted")
    }
}
