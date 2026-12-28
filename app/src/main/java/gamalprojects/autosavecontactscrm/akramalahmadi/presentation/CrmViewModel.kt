package gamalprojects.autosavecontactscrm.akramalahmadi.presentation

import android.app.Application
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import gamalprojects.autosavecontactscrm.akramalahmadi.database.AppDatabase
import gamalprojects.autosavecontactscrm.akramalahmadi.database.Contact
import gamalprojects.autosavecontactscrm.akramalahmadi.database.LogEntry
import gamalprojects.autosavecontactscrm.akramalahmadi.database.SettingEntity
import gamalprojects.autosavecontactscrm.akramalahmadi.export.ExportFormat
import gamalprojects.autosavecontactscrm.akramalahmadi.export.ExportManager
import gamalprojects.autosavecontactscrm.akramalahmadi.export.ShareChannel
import gamalprojects.autosavecontactscrm.akramalahmadi.export.ShareOutcome
import gamalprojects.autosavecontactscrm.akramalahmadi.managers.AppPreferences
import gamalprojects.autosavecontactscrm.akramalahmadi.managers.BulkPhoneExtractor
import gamalprojects.autosavecontactscrm.akramalahmadi.managers.ContactsManager
import gamalprojects.autosavecontactscrm.akramalahmadi.managers.ExistingContactsNamingMode
import gamalprojects.autosavecontactscrm.akramalahmadi.managers.ExtractedBulkContact
import gamalprojects.autosavecontactscrm.akramalahmadi.managers.PermissionManager
import gamalprojects.autosavecontactscrm.akramalahmadi.managers.PhoneNumberUtils
import gamalprojects.autosavecontactscrm.akramalahmadi.managers.SavedContactsRenameScope
import gamalprojects.autosavecontactscrm.akramalahmadi.managers.WhatsAppMonitoringConfig
import gamalprojects.autosavecontactscrm.akramalahmadi.repositories.ContactsRepository
import gamalprojects.autosavecontactscrm.akramalahmadi.repositories.DeleteSelectedContactsResult
import gamalprojects.autosavecontactscrm.akramalahmadi.repositories.PurgeContactsResult
import gamalprojects.autosavecontactscrm.akramalahmadi.repositories.RenameMismatchedResult
import gamalprojects.autosavecontactscrm.akramalahmadi.services.AutoSaveForegroundService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

class CrmViewModel(application: Application) : AndroidViewModel(application) {

    private val db = AppDatabase.getDatabase(application)
    private val repo = ContactsRepository(db)

    // UI screen handling
    private val _currentScreen = MutableStateFlow(Screen.SPLASH)
    val currentScreen: StateFlow<Screen> = _currentScreen.asStateFlow()

    // Search and filtering state
    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _logFilterSource = MutableStateFlow("الكل")
    val logFilterSource: StateFlow<String> = _logFilterSource.asStateFlow()

    private val _contactFilterSource = MutableStateFlow("الكل")
    val contactFilterSource: StateFlow<String> = _contactFilterSource.asStateFlow()

    private val _contactDateFilter = MutableStateFlow(ContactDateFilter.ALL)
    val contactDateFilter: StateFlow<ContactDateFilter> = _contactDateFilter.asStateFlow()

    // Full unfiltered contacts list (used by Export options)
    val allContacts: StateFlow<List<Contact>> = repo.allContacts
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    // CRM Contacts Flow
    val contacts: StateFlow<List<Contact>> = combine(
        repo.allContacts,
        _searchQuery,
        _contactFilterSource,
        _contactDateFilter
    ) { list, query, sourceFilter, dateFilter ->
        list.filter { contact ->
            val matchesQuery = query.isBlank() ||
                contact.name.contains(query, ignoreCase = true) ||
                contact.phone.contains(query) ||
                contact.originalPhone.contains(query)
            matchesQuery &&
                matchesContactFilter(contact, sourceFilter) &&
                matchesDateFilter(contact, dateFilter)
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    // Logs Flow
    val logs: StateFlow<List<LogEntry>> = combine(repo.allLogs, _logFilterSource) { list, filter ->
        list.filter { matchesLogFilter(it, filter) }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    // Dashboard core variables
    val contactsCount: StateFlow<Int> = repo.contactsCount.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)
    val latestContact: StateFlow<Contact?> = repo.latestContact.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    // Service operational monitoring state
    private val _isServiceRunning = MutableStateFlow(false)
    val isServiceRunning: StateFlow<Boolean> = _isServiceRunning.asStateFlow()

    // Live permission monitoring states
    private val _permissionsGranted = MutableStateFlow(false)
    val permissionsGranted: StateFlow<Boolean> = _permissionsGranted.asStateFlow()

    private val _notificationAccessGranted = MutableStateFlow(false)
    val notificationAccessGranted: StateFlow<Boolean> = _notificationAccessGranted.asStateFlow()

    private val _callScreeningGranted = MutableStateFlow(false)
    val callScreeningGranted: StateFlow<Boolean> = _callScreeningGranted.asStateFlow()

    // Independent WhatsApp vs WhatsApp Business installation & monitoring states
    private val _whatsAppInstalled = MutableStateFlow(false)
    val whatsAppInstalled: StateFlow<Boolean> = _whatsAppInstalled.asStateFlow()

    private val _whatsAppBusinessInstalled = MutableStateFlow(false)
    val whatsAppBusinessInstalled: StateFlow<Boolean> = _whatsAppBusinessInstalled.asStateFlow()

    private val _whatsAppNotifEnabled = MutableStateFlow(true)
    val whatsAppNotifEnabled: StateFlow<Boolean> = _whatsAppNotifEnabled.asStateFlow()

    private val _whatsAppBusinessNotifEnabled = MutableStateFlow(true)
    val whatsAppBusinessNotifEnabled: StateFlow<Boolean> = _whatsAppBusinessNotifEnabled.asStateFlow()

    private val _callNotifEnabled = MutableStateFlow(true)
    val callNotifEnabled: StateFlow<Boolean> = _callNotifEnabled.asStateFlow()

    private val _smsNotifEnabled = MutableStateFlow(true)
    val smsNotifEnabled: StateFlow<Boolean> = _smsNotifEnabled.asStateFlow()

    private val _accessibilityGranted = MutableStateFlow(false)
    val accessibilityGranted: StateFlow<Boolean> = _accessibilityGranted.asStateFlow()

    private val _scrollCaptureEnabled = MutableStateFlow(true)
    val scrollCaptureEnabled: StateFlow<Boolean> = _scrollCaptureEnabled.asStateFlow()

    private val _whatsAppAccessEnabled = MutableStateFlow(true)
    val whatsAppAccessEnabled: StateFlow<Boolean> = _whatsAppAccessEnabled.asStateFlow()

    private val _whatsAppBusinessAccessEnabled = MutableStateFlow(true)
    val whatsAppBusinessAccessEnabled: StateFlow<Boolean> = _whatsAppBusinessAccessEnabled.asStateFlow()

    // Play-safe Bulk Capture (clipboard paste, WhatsApp Share Intent, exported chat files)
    private val _showBulkImportDialog = MutableStateFlow(false)
    val showBulkImportDialog: StateFlow<Boolean> = _showBulkImportDialog.asStateFlow()

    private val _bulkImportCandidates = MutableStateFlow<List<ExtractedBulkContact>>(emptyList())
    val bulkImportCandidates: StateFlow<List<ExtractedBulkContact>> = _bulkImportCandidates.asStateFlow()

    private val _isBulkImporting = MutableStateFlow(false)
    val isBulkImporting: StateFlow<Boolean> = _isBulkImporting.asStateFlow()

    private val _bulkImportSourceLabel = MutableStateFlow(WhatsAppMonitoringConfig.SOURCE_WHATSAPP)
    val bulkImportSourceLabel: StateFlow<String> = _bulkImportSourceLabel.asStateFlow()

    private val _bulkImportSummaryMessage = MutableStateFlow<String?>(null)
    val bulkImportSummaryMessage: StateFlow<String?> = _bulkImportSummaryMessage.asStateFlow()

    private val _bulkImportDetectedFormat = MutableStateFlow<String?>(null)
    val bulkImportDetectedFormat: StateFlow<String?> = _bulkImportDetectedFormat.asStateFlow()

    private val _bulkPreserveOriginalNames = MutableStateFlow(true)
    val bulkPreserveOriginalNames: StateFlow<Boolean> = _bulkPreserveOriginalNames.asStateFlow()

    // Theme state (Dark/Light Mode)
    private val _isDarkMode = MutableStateFlow(AppPreferences.isDarkMode(application))
    val isDarkMode: StateFlow<Boolean> = _isDarkMode.asStateFlow()

    // Language state (Defaults to device language until user explicitly overrides)
    private val _isFollowingDeviceLanguage = MutableStateFlow(false)
    val isFollowingDeviceLanguage: StateFlow<Boolean> = _isFollowingDeviceLanguage.asStateFlow()

    private val _appLanguage = MutableStateFlow(AppLanguage.ARABIC)
    val appLanguage: StateFlow<AppLanguage> = _appLanguage.asStateFlow()

    // Customizable fixed contact name prefix ("عميل", "عميل جديد", "Client", etc.)
    private val _contactNamePrefix = MutableStateFlow(AppPreferences.getContactNamePrefix(application))
    val contactNamePrefix: StateFlow<String> = _contactNamePrefix.asStateFlow()

    private val _nextCustomerId = MutableStateFlow(1)
    val nextCustomerId: StateFlow<Int> = _nextCustomerId.asStateFlow()

    // Policy for phonebook/WhatsApp numbers already saved with names not matching app format
    private val _existingContactsNamingMode = MutableStateFlow(AppPreferences.getExistingContactsNamingMode(application))
    val existingContactsNamingMode: StateFlow<ExistingContactsNamingMode> = _existingContactsNamingMode.asStateFlow()

    private val _savedContactsRenameScope = MutableStateFlow(AppPreferences.getSavedContactsRenameScope(application))
    val savedContactsRenameScope: StateFlow<SavedContactsRenameScope> = _savedContactsRenameScope.asStateFlow()

    private val _isRenamingMismatchedContacts = MutableStateFlow(false)

    // User-selected local export folder (zero-permission SAF tree URI)
    private val _exportFolderUri = MutableStateFlow(AppPreferences.getExportFolderUri(application))
    val exportFolderUri: StateFlow<String?> = _exportFolderUri.asStateFlow()

    private val _exportFolderLabel = MutableStateFlow(AppPreferences.getExportFolderLabel(application))
    val exportFolderLabel: StateFlow<String?> = _exportFolderLabel.asStateFlow()
    val isRenamingMismatchedContacts: StateFlow<Boolean> = _isRenamingMismatchedContacts.asStateFlow()

    // Gmail Sync States
    private val _gmailAccount = MutableStateFlow("")
    val gmailAccount: StateFlow<String> = _gmailAccount.asStateFlow()

    private val _googleSyncEnabled = MutableStateFlow(false)
    val googleSyncEnabled: StateFlow<Boolean> = _googleSyncEnabled.asStateFlow()

    private val _autoExportCrm = MutableStateFlow(false)
    val autoExportCrm: StateFlow<Boolean> = _autoExportCrm.asStateFlow()

    // Push Name, Group Isolation, Group Spam Filter, Blocklist & Purge States
    private val _includePushName = MutableStateFlow(AppPreferences.isIncludePushNameEnabled(application))
    val includePushName: StateFlow<Boolean> = _includePushName.asStateFlow()

    private val _skipGroupNotifications = MutableStateFlow(AppPreferences.isSkipGroupNotificationsEnabled(application))
    val skipGroupNotifications: StateFlow<Boolean> = _skipGroupNotifications.asStateFlow()

    private val _customGroupEnabled = MutableStateFlow(AppPreferences.isCustomGroupEnabled(application))
    val customGroupEnabled: StateFlow<Boolean> = _customGroupEnabled.asStateFlow()

    private val _customGroupName = MutableStateFlow(AppPreferences.getCustomGroupName(application))
    val customGroupName: StateFlow<String> = _customGroupName.asStateFlow()

    private val _blocklist = MutableStateFlow(AppPreferences.getBlocklistEntries(application))
    val blocklist: StateFlow<List<String>> = _blocklist.asStateFlow()

    private val _isPurgingContacts = MutableStateFlow(false)
    val isPurgingContacts: StateFlow<Boolean> = _isPurgingContacts.asStateFlow()

    // Multi-selection mode for selective Export / Delete
    private val _isSelectionMode = MutableStateFlow(false)
    val isSelectionMode: StateFlow<Boolean> = _isSelectionMode.asStateFlow()

    private val _selectedContactIds = MutableStateFlow<Set<Int>>(emptySet())
    val selectedContactIds: StateFlow<Set<Int>> = _selectedContactIds.asStateFlow()

    private val _isDeletingSelected = MutableStateFlow(false)
    val isDeletingSelected: StateFlow<Boolean> = _isDeletingSelected.asStateFlow()

    init {
        checkAllPermissionStates()
        // Sync persisted Room settings cleanly with AppPreferences
        viewModelScope.launch {
            val setting = db.settingDao().getSetting("app_theme")
            if (setting != null && !AppPreferences.hasThemePreference(application)) {
                val dark = (setting.value == "dark")
                _isDarkMode.value = dark
                AppPreferences.setDarkMode(application, dark)
            }

            _isFollowingDeviceLanguage.value = false
            _appLanguage.value = AppLanguage.ARABIC
            AppPreferences.setLanguageCode(application, AppLanguage.ARABIC.code)

            val prefixSetting = db.settingDao().getSetting("contact_name_prefix")
            if (prefixSetting != null && !AppPreferences.hasContactPrefixPreference(application)) {
                val cleaned = AppPreferences.setContactNamePrefix(application, prefixSetting.value)
                _contactNamePrefix.value = cleaned
            } else if (!AppPreferences.hasContactPrefixPreference(application)) {
                _contactNamePrefix.value = AppPreferences.getContactNamePrefix(application)
            }

            val nextIdSetting = db.settingDao().getSetting("next_customer_id")
            _nextCustomerId.value = nextIdSetting?.value?.toIntOrNull() ?: 1

            val existingModeSetting = db.settingDao().getSetting("existing_contacts_naming_mode")
            if (existingModeSetting != null && !AppPreferences.hasExistingContactsNamingModePreference(application)) {
                val parsedMode = ExistingContactsNamingMode.fromKey(existingModeSetting.value)
                AppPreferences.setExistingContactsNamingMode(application, parsedMode)
                _existingContactsNamingMode.value = parsedMode
            }

            val renameScopeSetting = db.settingDao().getSetting("saved_contacts_rename_scope")
            if (renameScopeSetting != null && !AppPreferences.hasSavedContactsRenameScopePreference(application)) {
                val parsedScope = SavedContactsRenameScope.fromKey(renameScopeSetting.value)
                AppPreferences.setSavedContactsRenameScope(application, parsedScope)
                _savedContactsRenameScope.value = parsedScope
            }

            val emailSetting = db.settingDao().getSetting("gmail_account")
            if (emailSetting != null) {
                _gmailAccount.value = emailSetting.value
            }

            val syncSetting = db.settingDao().getSetting("google_sync_enabled")
            if (syncSetting != null) {
                _googleSyncEnabled.value = (syncSetting.value == "1")
            }

            val autoExpSetting = db.settingDao().getSetting("auto_export_crm")
            if (autoExpSetting != null) {
                _autoExportCrm.value = (autoExpSetting.value == "1")
            }
        }
    }

    fun navigateTo(screen: Screen) {
        _currentScreen.value = screen
    }

    fun setSearchQuery(query: String) {
        _searchQuery.value = query
    }

    fun setLogFilterSource(source: String) {
        _logFilterSource.value = source
    }

    fun setContactFilterSource(source: String) {
        _contactFilterSource.value = source
    }

    fun setContactDateFilter(filter: ContactDateFilter) {
        _contactDateFilter.value = filter
    }

    /**
     * Checks all required permissions and per-app WhatsApp / WhatsApp Business monitoring toggles on demand.
     */
    fun checkAllPermissionStates() {
        syncDeviceLanguageIfFollowing()
        val context = getApplication<Application>()
        val allPerms = PermissionManager.hasAllRuntimePermissions(context)
        val hasNotifPerm = PermissionManager.hasNotificationPermission(context)
        _permissionsGranted.value = allPerms
        val notifEnabled = PermissionManager.isNotificationListenerEnabled(context)
        _notificationAccessGranted.value = notifEnabled
        if (notifEnabled) {
            PermissionManager.ensureNotificationListenerBound(context)
        }
        _callScreeningGranted.value = PermissionManager.isCallScreeningRoleHeld(context)

        _whatsAppInstalled.value = WhatsAppMonitoringConfig.isWhatsAppInstalled(context)
        _whatsAppBusinessInstalled.value = WhatsAppMonitoringConfig.isWhatsAppBusinessInstalled(context)
        _whatsAppNotifEnabled.value = WhatsAppMonitoringConfig.isWhatsAppNotificationMonitoringEnabled(context)
        _whatsAppBusinessNotifEnabled.value = WhatsAppMonitoringConfig.isWhatsAppBusinessNotificationMonitoringEnabled(context)
        _callNotifEnabled.value = WhatsAppMonitoringConfig.isCallNotificationMonitoringEnabled(context)
        _smsNotifEnabled.value = WhatsAppMonitoringConfig.isSmsNotificationMonitoringEnabled(context)
        _accessibilityGranted.value = PermissionManager.isAccessibilityServiceEnabled(context)
        _scrollCaptureEnabled.value = WhatsAppMonitoringConfig.isScrollCaptureEnabled(context)
        _whatsAppAccessEnabled.value = WhatsAppMonitoringConfig.isWhatsAppAccessibilityMonitoringEnabled(context)
        _whatsAppBusinessAccessEnabled.value = WhatsAppMonitoringConfig.isWhatsAppBusinessAccessibilityMonitoringEnabled(context)

        val userPaused = isMonitoringManuallyPaused(context)
        val inUnlockedApp = _currentScreen.value != Screen.SPLASH && _currentScreen.value != Screen.SUBSCRIPTION_GATE
        if (inUnlockedApp && !userPaused && (hasNotifPerm || allPerms) && !AutoSaveForegroundService.isRunning) {
            AutoSaveForegroundService.start(context)
        }
        _isServiceRunning.value = AutoSaveForegroundService.isRunning ||
            (!userPaused && AutoSaveForegroundService.isMonitoringEnabled(context) && (hasNotifPerm || allPerms))
    }

    fun toggleWhatsAppNotificationMonitoring() {
        val context = getApplication<Application>()
        val next = !_whatsAppNotifEnabled.value
        WhatsAppMonitoringConfig.setWhatsAppNotificationMonitoringEnabled(context, next)
        _whatsAppNotifEnabled.value = next
    }

    fun toggleWhatsAppBusinessNotificationMonitoring() {
        val context = getApplication<Application>()
        val next = !_whatsAppBusinessNotifEnabled.value
        WhatsAppMonitoringConfig.setWhatsAppBusinessNotificationMonitoringEnabled(context, next)
        _whatsAppBusinessNotifEnabled.value = next
    }

    fun toggleCallNotificationMonitoring() {
        val context = getApplication<Application>()
        val next = !_callNotifEnabled.value
        WhatsAppMonitoringConfig.setCallNotificationMonitoringEnabled(context, next)
        _callNotifEnabled.value = next
    }

    fun toggleSmsNotificationMonitoring() {
        val context = getApplication<Application>()
        val next = !_smsNotifEnabled.value
        WhatsAppMonitoringConfig.setSmsNotificationMonitoringEnabled(context, next)
        _smsNotifEnabled.value = next
    }

    fun toggleScrollCaptureMaster() {
        val context = getApplication<Application>()
        val next = !_scrollCaptureEnabled.value
        WhatsAppMonitoringConfig.setScrollCaptureEnabled(context, next)
        _scrollCaptureEnabled.value = next
    }

    fun toggleWhatsAppAccessMonitoring() {
        val context = getApplication<Application>()
        val next = !_whatsAppAccessEnabled.value
        WhatsAppMonitoringConfig.setWhatsAppAccessibilityMonitoringEnabled(context, next)
        _whatsAppAccessEnabled.value = next
    }

    fun toggleWhatsAppBusinessAccessMonitoring() {
        val context = getApplication<Application>()
        val next = !_whatsAppBusinessAccessEnabled.value
        WhatsAppMonitoringConfig.setWhatsAppBusinessAccessibilityMonitoringEnabled(context, next)
        _whatsAppBusinessAccessEnabled.value = next
    }

    fun openBulkImportDialog() {
        _bulkImportSummaryMessage.value = null
        _showBulkImportDialog.value = true
    }

    fun dismissBulkImportDialog() {
        _showBulkImportDialog.value = false
        _bulkImportSummaryMessage.value = null
    }

    fun setBulkImportSource(label: String) {
        _bulkImportSourceLabel.value = label
    }

    fun setBulkImportNotice(message: String) {
        _bulkImportSummaryMessage.value = message
    }

    fun setBulkPreserveOriginalNames(preserve: Boolean) {
        _bulkPreserveOriginalNames.value = preserve
    }

    fun toggleBulkCandidateSelection(normalizedPhone: String) {
        _bulkImportCandidates.value = _bulkImportCandidates.value.map { item ->
            if (item.normalizedPhone == normalizedPhone && !item.isAlreadySaved) {
                item.copy(isSelected = !item.isSelected)
            } else {
                item
            }
        }
    }

    fun setAllBulkCandidatesSelected(selected: Boolean) {
        _bulkImportCandidates.value = _bulkImportCandidates.value.map { item ->
            if (!item.isAlreadySaved) item.copy(isSelected = selected) else item
        }
    }

    fun parseBulkText(rawText: String, sourceLabel: String = _bulkImportSourceLabel.value) {
        if (rawText.isBlank()) {
            _bulkImportSummaryMessage.value = "لا يوجد نص لاستخراج الأرقام منه."
            return
        }
        viewModelScope.launch {
            _isBulkImporting.value = true
            _bulkImportSourceLabel.value = sourceLabel
            _bulkImportSummaryMessage.value = null
            try {
                val enriched = extractAndMarkSaved(rawText)
                _bulkImportCandidates.value = enriched
                val newCount = enriched.count { !it.isAlreadySaved }
                _bulkImportSummaryMessage.value = when {
                    enriched.isEmpty() -> "لم يتم العثور على أرقام هواتف صالحة في النص."
                    newCount == 0 -> "تم العثور على ${enriched.size} رقم وجميعها محفوظة مسبقاً."
                    else -> "تم اكتشاف ${enriched.size} رقم ($newCount جديد جاهز للحفظ)."
                }
            } finally {
                _isBulkImporting.value = false
            }
        }
    }

    fun parseBulkFile(uri: Uri, sourceLabel: String = _bulkImportSourceLabel.value) {
        viewModelScope.launch {
            _isBulkImporting.value = true
            _bulkImportSourceLabel.value = sourceLabel
            _bulkImportSummaryMessage.value = null
            _bulkImportDetectedFormat.value = null
            try {
                val parsed = BulkPhoneExtractor.extractFromUriWithMeta(getApplication(), uri)
                _bulkImportDetectedFormat.value = parsed.detectedFormat
                if (parsed.contacts.isEmpty()) {
                    _bulkImportCandidates.value = emptyList()
                    _bulkImportSummaryMessage.value = "لم يتم العثور على جهات اتصال صالحة داخل الملف (${parsed.detectedFormat})."
                    return@launch
                }
                val enriched = markAlreadySaved(parsed.contacts)
                _bulkImportCandidates.value = enriched
                val newCount = enriched.count { !it.isAlreadySaved }
                val fileLabel = parsed.fileName?.takeIf { it.isNotBlank() }?.let { " — $it" }.orEmpty()
                _bulkImportSummaryMessage.value = when {
                    newCount == 0 -> "تم فحص ملف ${parsed.detectedFormat}$fileLabel (${enriched.size} رقم) وجميعها محفوظة مسبقاً."
                    else -> "تم استخراج ${enriched.size} جهة اتصال من ${parsed.detectedFormat}$fileLabel ($newCount جديد جاهز للحفظ)."
                }
            } catch (_: Exception) {
                _bulkImportSummaryMessage.value = "تعذر فتح الملف المختار. الصيغ المدعومة: VCF / CSV / TSV / JSON / TXT / ZIP."
            } finally {
                _isBulkImporting.value = false
            }
        }
    }

    fun handleSharedIntent(intent: Intent?) {
        if (intent == null) return
        val action = intent.action ?: return
        if (action != Intent.ACTION_SEND && action != Intent.ACTION_SEND_MULTIPLE) return

        val sharedText = intent.getStringExtra(Intent.EXTRA_TEXT).orEmpty()
        val streamUris = mutableListOf<Uri>()
        if (action == Intent.ACTION_SEND) {
            val singleUri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
            } else {
                @Suppress("DEPRECATION")
                intent.getParcelableExtra(Intent.EXTRA_STREAM)
            }
            if (singleUri != null) streamUris.add(singleUri)
        } else {
            val listUris = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java)
            } else {
                @Suppress("DEPRECATION")
                intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM)
            }
            if (!listUris.isNullOrEmpty()) streamUris.addAll(listUris)
        }

        if (sharedText.isBlank() && streamUris.isEmpty()) return

        _bulkImportSourceLabel.value = WhatsAppMonitoringConfig.SOURCE_WHATSAPP
        _bulkImportSummaryMessage.value = null
        _bulkImportDetectedFormat.value = null
        _showBulkImportDialog.value = true

        viewModelScope.launch {
            _isBulkImporting.value = true
            try {
                val seenNorms = HashSet<String>()
                val merged = ArrayList<ExtractedBulkContact>()
                var formatLabel = "TXT"
                if (sharedText.isNotBlank()) {
                    val textResult = BulkPhoneExtractor.extractFromTextWithMeta(sharedText)
                    formatLabel = textResult.detectedFormat
                    for (c in textResult.contacts) {
                        if (seenNorms.add(c.normalizedPhone)) merged.add(c)
                    }
                }
                for (uri in streamUris) {
                    try {
                        val fileResult = BulkPhoneExtractor.extractFromUriWithMeta(getApplication(), uri)
                        formatLabel = fileResult.detectedFormat
                        for (c in fileResult.contacts) {
                            if (seenNorms.add(c.normalizedPhone)) merged.add(c)
                        }
                    } catch (_: Exception) {
                    }
                }
                _bulkImportDetectedFormat.value = formatLabel
                val enriched = markAlreadySaved(merged)
                _bulkImportCandidates.value = enriched
                val newCount = enriched.count { !it.isAlreadySaved }
                _bulkImportSummaryMessage.value = when {
                    enriched.isEmpty() -> "لم يتم العثور على أرقام هواتف صالحة في المحتوى المشارَك."
                    newCount == 0 -> "جميع الأرقام (${enriched.size}) محفوظة مسبقاً."
                    else -> "تم استقبال ${enriched.size} جهة اتصال ($formatLabel) — $newCount جديد جاهز للحفظ."
                }
            } finally {
                _isBulkImporting.value = false
            }
        }
        // Clear processed action so rotation does not re-trigger the share sheet
        intent.action = Intent.ACTION_MAIN
    }

    private suspend fun extractAndMarkSaved(rawText: String): List<ExtractedBulkContact> =
        withContext(Dispatchers.IO) {
            val result = BulkPhoneExtractor.extractFromTextWithMeta(rawText)
            _bulkImportDetectedFormat.value = result.detectedFormat
            markAlreadySaved(result.contacts)
        }

    private suspend fun markAlreadySaved(extracted: List<ExtractedBulkContact>): List<ExtractedBulkContact> =
        withContext(Dispatchers.IO) {
            if (extracted.isEmpty()) return@withContext emptyList()
            val savedNorms = db.contactDao().getAllContactsSync()
                .map { PhoneNumberUtils.normalize(it.phone) }
                .filter { it.length >= 7 }
                .toSet()
            extracted.map { item ->
                val alreadySaved = item.normalizedPhone in savedNorms
                item.copy(
                    isAlreadySaved = alreadySaved,
                    isSelected = !alreadySaved
                )
            }
        }

    fun saveSelectedBulkContacts(onDone: (saved: Int, skipped: Int) -> Unit) {
        val toSave = _bulkImportCandidates.value.filter { it.isSelected && !it.isAlreadySaved }
        if (toSave.isEmpty()) {
            onDone(0, 0)
            return
        }
        val source = _bulkImportSourceLabel.value
        val preserveNames = _bulkPreserveOriginalNames.value
        val formatLabel = _bulkImportDetectedFormat.value?.let { " ($it)" }.orEmpty()
        val context = getApplication<Application>()
        viewModelScope.launch {
            _isBulkImporting.value = true
            var saved = 0
            var skipped = 0
            try {
                for (item in toSave) {
                    val ok = repo.importContactFromDatabase(
                        context = context,
                        rawNumber = item.phoneNumber,
                        originalName = item.pushName,
                        source = source,
                        preserveOriginalName = preserveNames,
                        contentSnippet = "استيراد من قاعدة بيانات جهات اتصال$formatLabel"
                    )
                    if (ok) saved++ else skipped++
                }
                val savedNorms = withContext(Dispatchers.IO) {
                    db.contactDao().getAllContactsSync()
                        .map { PhoneNumberUtils.normalize(it.phone) }
                        .filter { it.length >= 7 }
                        .toSet()
                }
                _bulkImportCandidates.value = _bulkImportCandidates.value.map { item ->
                    if (item.normalizedPhone in savedNorms) {
                        item.copy(isAlreadySaved = true, isSelected = false)
                    } else {
                        item
                    }
                }
                _bulkImportSummaryMessage.value = "تم حفظ $saved جهة اتصال جديدة (وتخطي $skipped)."
                onDone(saved, skipped)
            } finally {
                _isBulkImporting.value = false
            }
        }
    }

    fun rebindNotificationListener(): Boolean {
        val context = getApplication<Application>()
        return PermissionManager.ensureNotificationListenerBound(context)
    }

    /**
     * Controls background service lifecycle.
     */
    fun toggleService() {
        val context = getApplication<Application>()
        if (_isServiceRunning.value) {
            setMonitoringManuallyPaused(context, true)
            AutoSaveForegroundService.stop(context)
            _isServiceRunning.value = false
        } else {
            setMonitoringManuallyPaused(context, false)
            AutoSaveForegroundService.start(context)
            _isServiceRunning.value = true
        }
    }

    fun tryStartMonitoringAutomatically() {
        val context = getApplication<Application>()
        if (!isMonitoringManuallyPaused(context) &&
            (PermissionManager.hasNotificationPermission(context) || PermissionManager.hasAllRuntimePermissions(context))
        ) {
            AutoSaveForegroundService.start(context)
            _isServiceRunning.value = true
        }
    }

    private fun isMonitoringManuallyPaused(context: Context): Boolean {
        return context.applicationContext
            .getSharedPreferences("service_monitoring_prefs", Context.MODE_PRIVATE)
            .getBoolean("user_manually_paused", false)
    }

    private fun setMonitoringManuallyPaused(context: Context, paused: Boolean) {
        context.applicationContext
            .getSharedPreferences("service_monitoring_prefs", Context.MODE_PRIVATE)
            .edit()
            .putBoolean("user_manually_paused", paused)
            .apply()
    }

    fun toggleTheme() {
        setDarkMode(!_isDarkMode.value)
    }

    fun setDarkMode(isDark: Boolean) {
        _isDarkMode.value = isDark
        AppPreferences.setDarkMode(getApplication(), isDark)
        viewModelScope.launch {
            db.settingDao().insertSetting(SettingEntity("app_theme", if (isDark) "dark" else "light"))
        }
    }

    fun toggleLanguage() {
        setLanguage(AppLanguage.ARABIC)
    }

    fun setLanguage(language: AppLanguage) {
        _isFollowingDeviceLanguage.value = false
        _appLanguage.value = AppLanguage.ARABIC
        AppPreferences.setLanguageCode(getApplication(), AppLanguage.ARABIC.code)
        if (!AppPreferences.hasContactPrefixPreference(getApplication())) {
            _contactNamePrefix.value = AppPreferences.getContactNamePrefix(getApplication())
        }
        viewModelScope.launch {
            db.settingDao().insertSetting(SettingEntity("app_language", AppLanguage.ARABIC.code))
        }
    }

    fun useDeviceLanguage() {
        setLanguage(AppLanguage.ARABIC)
    }

    fun syncDeviceLanguageIfFollowing() {
        _isFollowingDeviceLanguage.value = false
        _appLanguage.value = AppLanguage.ARABIC
    }

    fun updateContactNamePrefix(rawPrefix: String): String {
        val cleaned = AppPreferences.setContactNamePrefix(getApplication(), rawPrefix)
        _contactNamePrefix.value = cleaned
        viewModelScope.launch {
            db.settingDao().insertSetting(SettingEntity("contact_name_prefix", cleaned))
        }
        return cleaned
    }

    fun setExistingContactsNamingMode(mode: ExistingContactsNamingMode) {
        val saved = AppPreferences.setExistingContactsNamingMode(getApplication(), mode)
        _existingContactsNamingMode.value = saved
        viewModelScope.launch {
            db.settingDao().insertSetting(SettingEntity("existing_contacts_naming_mode", saved.key))
        }
    }

    fun setSavedContactsRenameScope(scope: SavedContactsRenameScope) {
        val saved = AppPreferences.setSavedContactsRenameScope(getApplication(), scope)
        _savedContactsRenameScope.value = saved
        viewModelScope.launch {
            db.settingDao().insertSetting(SettingEntity("saved_contacts_rename_scope", saved.key))
        }
    }

    fun resetCustomerIdCounter() {
        _nextCustomerId.value = 1
        viewModelScope.launch {
            ContactsRepository.saveMutex.withLock {
                db.settingDao().insertSetting(SettingEntity("next_customer_id", "1"))
            }
        }
    }

    fun applyPrefixNamingChoice(
        mode: ExistingContactsNamingMode,
        scope: SavedContactsRenameScope,
        runBatchNow: Boolean,
        resetCounter: Boolean = false,
        onBatchResult: ((RenameMismatchedResult) -> Unit)? = null
    ) {
        setExistingContactsNamingMode(mode)
        setSavedContactsRenameScope(scope)
        if (resetCounter && mode == ExistingContactsNamingMode.NEW_ONLY) {
            resetCustomerIdCounter()
        } else if (runBatchNow && mode == ExistingContactsNamingMode.RENAME_MISMATCHED && scope == SavedContactsRenameScope.ALL_SAVED) {
            renameMismatchedSavedContactsNow { res ->
                onBatchResult?.invoke(res)
            }
        }
    }

    fun renameMismatchedSavedContactsNow(onResult: (RenameMismatchedResult) -> Unit) {
        if (_isRenamingMismatchedContacts.value) return
        viewModelScope.launch {
            _isRenamingMismatchedContacts.value = true
            try {
                val result = repo.renameMismatchedSavedContacts(getApplication())
                val updatedNextId = db.settingDao().getSetting("next_customer_id")?.value?.toIntOrNull()
                if (updatedNextId != null) {
                    _nextCustomerId.value = updatedNextId
                }
                onResult(result)
            } finally {
                _isRenamingMismatchedContacts.value = false
            }
        }
    }

    // Actions
    fun updateContactName(contact: Contact, newName: String) {
        viewModelScope.launch {
            repo.updateContactName(getApplication(), contact, newName)
        }
    }

    fun deleteContact(
        contact: Contact,
        deleteFromPhonebook: Boolean = false,
        alsoBlockNumber: Boolean = false
    ) {
        viewModelScope.launch {
            if (alsoBlockNumber) {
                val added = AppPreferences.addBlocklistEntry(getApplication(), contact.originalPhone)
                if (added) {
                    _blocklist.value = AppPreferences.getBlocklistEntries(getApplication())
                }
            }
            repo.deleteContact(getApplication(), contact, deleteFromPhonebook = deleteFromPhonebook)
        }
    }

    fun purgeAllSavedContacts(
        deleteFromPhonebook: Boolean = true,
        clearLogsAndEvents: Boolean = false,
        resetCounter: Boolean = false,
        onResult: (PurgeContactsResult) -> Unit
    ) {
        if (_isPurgingContacts.value) return
        viewModelScope.launch {
            _isPurgingContacts.value = true
            try {
                val result = repo.purgeAllSavedContacts(
                    context = getApplication(),
                    deleteFromPhonebook = deleteFromPhonebook,
                    clearLogsAndEvents = clearLogsAndEvents,
                    resetCounter = resetCounter
                )
                if (resetCounter) {
                    _nextCustomerId.value = 1
                }
                exitSelectionMode()
                onResult(result)
            } finally {
                _isPurgingContacts.value = false
            }
        }
    }

    fun enterSelectionMode(initialContactId: Int? = null) {
        _isSelectionMode.value = true
        if (initialContactId != null) {
            _selectedContactIds.value = setOf(initialContactId)
        }
    }

    fun exitSelectionMode() {
        _isSelectionMode.value = false
        _selectedContactIds.value = emptySet()
    }

    fun toggleContactSelection(contactId: Int) {
        val current = _selectedContactIds.value
        val updated = if (contactId in current) current - contactId else current + contactId
        _selectedContactIds.value = updated
        if (!_isSelectionMode.value && updated.isNotEmpty()) {
            _isSelectionMode.value = true
        }
    }

    fun selectAllVisibleContacts(visibleContacts: List<Contact>) {
        _isSelectionMode.value = true
        _selectedContactIds.value = visibleContacts.map { it.id }.toSet()
    }

    fun clearContactSelection() {
        _selectedContactIds.value = emptySet()
    }

    fun deleteSelectedContacts(
        targets: List<Contact>,
        deleteFromPhonebook: Boolean = true,
        alsoBlockNumbers: Boolean = false,
        onResult: (DeleteSelectedContactsResult) -> Unit
    ) {
        if (_isDeletingSelected.value || targets.isEmpty()) return
        viewModelScope.launch {
            _isDeletingSelected.value = true
            try {
                if (alsoBlockNumbers) {
                    var changed = false
                    for (contact in targets) {
                        if (AppPreferences.addBlocklistEntry(getApplication(), contact.originalPhone)) {
                            changed = true
                        }
                    }
                    if (changed) {
                        _blocklist.value = AppPreferences.getBlocklistEntries(getApplication())
                    }
                }
                val result = repo.deleteSelectedContacts(
                    context = getApplication(),
                    targets = targets,
                    deleteFromPhonebook = deleteFromPhonebook
                )
                exitSelectionMode()
                onResult(result)
            } finally {
                _isDeletingSelected.value = false
            }
        }
    }

    fun setIncludePushNameEnabled(enabled: Boolean) {
        _includePushName.value = AppPreferences.setIncludePushNameEnabled(getApplication(), enabled)
    }

    fun setSkipGroupNotificationsEnabled(enabled: Boolean) {
        _skipGroupNotifications.value = AppPreferences.setSkipGroupNotificationsEnabled(getApplication(), enabled)
    }

    fun setCustomGroupEnabled(enabled: Boolean) {
        _customGroupEnabled.value = AppPreferences.setCustomGroupEnabled(getApplication(), enabled)
    }

    fun updateCustomGroupName(rawName: String): String {
        val saved = AppPreferences.setCustomGroupName(getApplication(), rawName)
        _customGroupName.value = saved
        return saved
    }

    fun addToBlocklist(rawEntry: String): Boolean {
        val added = AppPreferences.addBlocklistEntry(getApplication(), rawEntry)
        if (added) {
            _blocklist.value = AppPreferences.getBlocklistEntries(getApplication())
        }
        return added
    }

    fun removeFromBlocklist(entry: String) {
        _blocklist.value = AppPreferences.removeBlocklistEntry(getApplication(), entry)
    }

    fun clearBlocklist() {
        AppPreferences.clearBlocklist(getApplication())
        _blocklist.value = emptyList()
    }

    fun clearAllLogs() {
        viewModelScope.launch {
            repo.clearLogs()
        }
    }

    fun exportContacts() {
        val list = contacts.value
        ExportManager.exportContactsToCsv(getApplication(), list)
    }

    fun setExportFolder(uri: Uri) {
        val app = getApplication<Application>()
        try {
            val takeFlags = android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or
                android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            app.contentResolver.takePersistableUriPermission(uri, takeFlags)
        } catch (_: SecurityException) {
            // Some providers grant session-only permission; still save URI/label gracefully
        }
        val label = ExportManager.formatTreeUriDisplayName(uri)
        val uriString = uri.toString()
        AppPreferences.setExportFolder(app, uriString, label)
        _exportFolderUri.value = uriString
        _exportFolderLabel.value = label
    }

    fun clearExportFolder() {
        val app = getApplication<Application>()
        val previous = _exportFolderUri.value
        if (!previous.isNullOrBlank()) {
            try {
                val flags = android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or
                    android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                app.contentResolver.releasePersistableUriPermission(Uri.parse(previous), flags)
            } catch (_: Exception) {
            }
        }
        AppPreferences.clearExportFolder(app)
        _exportFolderUri.value = null
        _exportFolderLabel.value = null
    }

    fun saveExportToConfiguredFolder(
        contactsToExport: List<Contact>,
        fileName: String,
        format: ExportFormat,
        onResult: (savedFileName: String?) -> Unit
    ) {
        val rawUri = _exportFolderUri.value
        if (rawUri.isNullOrBlank()) {
            onResult(null)
            return
        }
        val treeUri = Uri.parse(rawUri)
        viewModelScope.launch {
            val savedName = withContext(Dispatchers.IO) {
                ExportManager.writeExportToTreeUri(
                    context = getApplication(),
                    treeUri = treeUri,
                    contacts = contactsToExport,
                    rawFileName = fileName,
                    format = format
                )
            }
            onResult(savedName)
        }
    }

    fun saveExportToUri(
        uri: Uri,
        contactsToExport: List<Contact>,
        format: ExportFormat,
        onResult: (Boolean) -> Unit
    ) {
        viewModelScope.launch {
            val saved = withContext(Dispatchers.IO) {
                ExportManager.writeExportToUri(getApplication(), uri, contactsToExport, format)
            }
            onResult(saved)
        }
    }

    fun shareExport(
        activityContext: Context,
        contactsToExport: List<Contact>,
        fileName: String,
        format: ExportFormat,
        channel: ShareChannel,
        onResult: (ShareOutcome) -> Unit
    ) {
        viewModelScope.launch {
            val outcome = withContext(Dispatchers.IO) {
                ExportManager.shareExport(
                    context = activityContext,
                    contacts = contactsToExport,
                    rawFileName = fileName,
                    format = format,
                    channel = channel
                )
            }
            onResult(outcome)
        }
    }

    // Gmail & Sync Settings actions
    fun updateGmailAccount(email: String) {
        viewModelScope.launch {
            _gmailAccount.value = email
            db.settingDao().insertSetting(SettingEntity("gmail_account", email))
        }
    }

    fun toggleGoogleSync() {
        viewModelScope.launch {
            val nextVal = !_googleSyncEnabled.value
            _googleSyncEnabled.value = nextVal
            db.settingDao().insertSetting(SettingEntity("google_sync_enabled", if (nextVal) "1" else "0"))
        }
    }

    fun toggleAutoExportCrm() {
        viewModelScope.launch {
            val nextVal = !_autoExportCrm.value
            _autoExportCrm.value = nextVal
            db.settingDao().insertSetting(SettingEntity("auto_export_crm", if (nextVal) "1" else "0"))
        }
    }

    fun importFromGoogleContacts(onResult: (Int) -> Unit) {
        viewModelScope.launch {
            val subscriptionRepo = gamalprojects.autosavecontactscrm.akramalahmadi.repositories.SubscriptionRepository(db)
            val account = _gmailAccount.value
            val imported = gamalprojects.autosavecontactscrm.akramalahmadi.managers.ContactsManager.importFromGoogleContacts(getApplication(), if (account.isBlank()) null else account)
            var count = 0
            ContactsRepository.saveMutex.withLock {
                for ((name, phone) in imported) {
                    if (!subscriptionRepo.canSaveNewContact()) {
                        break
                    }
                    val normalized = gamalprojects.autosavecontactscrm.akramalahmadi.managers.PhoneNumberUtils.normalize(phone)
                    if (normalized.length < 7) continue
                    val existing = db.contactDao().getContactByPhone(normalized)
                        ?: db.contactDao().getAllContactsSync().firstOrNull {
                            gamalprojects.autosavecontactscrm.akramalahmadi.managers.PhoneNumberUtils.areNumbersEqual(it.phone, phone)
                        }
                    if (existing == null) {
                        val nextId = db.settingDao().getSetting("next_customer_id")?.value?.toIntOrNull() ?: 1
                        val prefix = db.settingDao().getSetting("contact_name_prefix")?.value?.trim()?.takeIf { it.isNotBlank() }
                            ?: AppPreferences.getContactNamePrefix(getApplication())
                        val clientName = AppPreferences.formatContactName(prefix, nextId)
                        if (_existingContactsNamingMode.value == ExistingContactsNamingMode.RENAME_MISMATCHED &&
                            !AppPreferences.matchesAppNamingFormat(name, prefix)
                        ) {
                            val nativeMatches = ContactsManager.findNativeContactsByNumber(getApplication(), phone)
                            nativeMatches.forEach { entry ->
                                ContactsManager.renameNativeContact(getApplication(), entry.rawContactId, clientName)
                            }
                        }
                        val newContact = Contact(
                            name = clientName,
                            phone = normalized,
                            originalPhone = phone,
                            source = "واتساب",
                            isSyncedToPhone = true
                        )
                        val rowId = db.contactDao().insertContactIfAbsent(newContact)
                        if (rowId <= 0L) continue
                        val updatedNextId = nextId + 1
                        db.settingDao().insertSetting(SettingEntity("next_customer_id", updatedNextId.toString()))
                        _nextCustomerId.value = updatedNextId

                        val alreadyLogged = db.logEntryDao().getAllLogsSync().any { entry ->
                            entry.status == "تم الاستيراد" &&
                                gamalprojects.autosavecontactscrm.akramalahmadi.managers.PhoneNumberUtils.areNumbersEqual(entry.phone, phone)
                        }
                        if (!alreadyLogged) {
                            db.logEntryDao().insertLog(
                                LogEntry(
                                    phone = phone,
                                    source = "استيراد من جمايل",
                                    status = "تم الاستيراد",
                                    details = "تم استيراد جهة الاتصال: $name وحفظه كعميل: $clientName"
                                )
                            )
                        }
                        count++
                        subscriptionRepo.syncSingleClientToDatabase(getApplication(), newContact.copy(id = rowId.toInt()), isDeleted = false)
                        val canContinue = subscriptionRepo.recordContactSaved(getApplication())
                        if (!canContinue) break
                    }
                }
            }
            onResult(count)
        }
    }

    fun exportToGoogleContacts(onResult: (Int) -> Unit) {
        viewModelScope.launch {
            val subscriptionRepo = gamalprojects.autosavecontactscrm.akramalahmadi.repositories.SubscriptionRepository(db)
            val account = _gmailAccount.value
            if (account.isBlank()) {
                onResult(-1)
                return@launch
            }
            var count = 0
            val list = contacts.value
            list.forEach { contact ->
                if (!contact.isSyncedToPhone) {
                    val success = gamalprojects.autosavecontactscrm.akramalahmadi.managers.ContactsManager.saveToGoogleContacts(
                        getApplication(),
                        contact.name,
                        contact.originalPhone,
                        account
                    )
                    if (success) {
                        val updatedContact = contact.copy(isSyncedToPhone = true)
                        db.contactDao().updateContact(updatedContact)
                        subscriptionRepo.syncSingleClientToDatabase(getApplication(), updatedContact, isDeleted = false)
                        val alreadyLogged = db.logEntryDao().getAllLogsSync().any { entry ->
                            entry.status == "تصدير ناجح" &&
                                gamalprojects.autosavecontactscrm.akramalahmadi.managers.PhoneNumberUtils.areNumbersEqual(entry.phone, contact.originalPhone)
                        }
                        if (!alreadyLogged) {
                            db.logEntryDao().insertLog(
                                LogEntry(
                                    phone = contact.originalPhone,
                                    source = "تصدير إلى جمايل",
                                    status = "تصدير ناجح",
                                    details = "تم تصدير العميل ${contact.name} إلى حساب جوجل: $account"
                                )
                            )
                        }
                        count++
                    }
                }
            }
            onResult(count)
        }
    }
    fun stopMonitoring() {
        AutoSaveForegroundService.stop(getApplication())
        _isServiceRunning.value = false
    }
}

enum class Screen {
    SPLASH,
    SUBSCRIPTION_GATE,
    DASHBOARD,
    SAVED_CONTACTS,
    LOGS,
    EXPORT,
    PERMISSIONS,
    SETTINGS,
    SUBSCRIPTION_DETAILS,
    // تم تعليق الشاشة القديمة المستقلة لكود الاستعادة فقط بعد اعتماد شاشة الاستعادة عبر الإيميل أو الجوال + كود الاستعادة
    // ACCOUNT_RECOVERY,
    IDENTITY_RECOVERY
}

internal fun matchesContactFilter(contact: Contact, filter: String): Boolean {
    if (filter == "الكل") return true
    val src = contact.source.trim()
    return when (filter) {
        "واتساب" -> src == WhatsAppMonitoringConfig.SOURCE_WHATSAPP ||
            (src.contains("whatsapp", ignoreCase = true) && !src.contains("business", ignoreCase = true) && !src.contains("w4b", ignoreCase = true))
        "واتساب الأعمال" -> src == WhatsAppMonitoringConfig.SOURCE_WHATSAPP_BUSINESS ||
            src.contains("business", ignoreCase = true) ||
            src.contains("w4b", ignoreCase = true)
        "مكالمة" -> src.contains("مكالمة")
        "رسالة SMS" -> src == "رسالة SMS"
        else -> src == filter
    }
}

internal fun matchesLogFilter(log: LogEntry, filter: String): Boolean {
    if (filter == "الكل") return true
    val src = log.source.trim()
    val details = log.details.trim()
    val isBusinessWa = src == WhatsAppMonitoringConfig.SOURCE_WHATSAPP_BUSINESS ||
        details.contains(WhatsAppMonitoringConfig.SOURCE_WHATSAPP_BUSINESS) ||
        src.contains("business", ignoreCase = true) ||
        src.contains("w4b", ignoreCase = true)
    return when (filter) {
        "واتساب الأعمال" -> isBusinessWa
        "واتساب" -> !isBusinessWa && (
            src == WhatsAppMonitoringConfig.SOURCE_WHATSAPP ||
                src == "خدمة إمكانية الوصول" ||
                (src.contains("واتساب", ignoreCase = true) && !src.contains("الأعمال")) ||
                src.contains("whatsapp", ignoreCase = true)
            )
        "مكالمة واردة" -> src == "مكالمة واردة" || src == "مكالمة صادرة" || src.contains("مكالمة")
        "تعديل يدوي" -> src == "تعديل يدوي" || src == "حذف يدوي" || src == "تفريغ يدوي"
        else -> src == filter
    }
}

enum class ContactDateFilter(val key: String, val labelAr: String, val labelEn: String) {
    ALL("all", "كل التواريخ", "All Dates"),
    TODAY("today", "اليوم", "Today"),
    LAST_7_DAYS("7d", "آخر 7 أيام", "Last 7 Days"),
    LAST_30_DAYS("30d", "آخر 30 يوماً", "Last 30 Days")
}

internal fun matchesDateFilter(
    contact: Contact,
    filter: ContactDateFilter,
    nowMillis: Long = System.currentTimeMillis()
): Boolean {
    if (filter == ContactDateFilter.ALL) return true
    val activityTime = maxOf(contact.timestamp, contact.lastActivity)
    val dayMs = 24L * 60L * 60L * 1000L
    return when (filter) {
        ContactDateFilter.ALL -> true
        ContactDateFilter.TODAY -> {
            val calNow = java.util.Calendar.getInstance().apply {
                timeInMillis = nowMillis
                set(java.util.Calendar.HOUR_OF_DAY, 0)
                set(java.util.Calendar.MINUTE, 0)
                set(java.util.Calendar.SECOND, 0)
                set(java.util.Calendar.MILLISECOND, 0)
            }
            activityTime >= calNow.timeInMillis
        }
        ContactDateFilter.LAST_7_DAYS -> activityTime >= (nowMillis - 7L * dayMs)
        ContactDateFilter.LAST_30_DAYS -> activityTime >= (nowMillis - 30L * dayMs)
    }
}
