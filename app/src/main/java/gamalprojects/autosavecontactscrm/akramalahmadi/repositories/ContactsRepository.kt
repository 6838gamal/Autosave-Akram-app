package gamalprojects.autosavecontactscrm.akramalahmadi.repositories

import android.content.Context
import android.util.Log
import gamalprojects.autosavecontactscrm.akramalahmadi.database.*
import gamalprojects.autosavecontactscrm.akramalahmadi.managers.AppPreferences
import gamalprojects.autosavecontactscrm.akramalahmadi.managers.ContactsManager
import gamalprojects.autosavecontactscrm.akramalahmadi.managers.ExistingContactsNamingMode
import gamalprojects.autosavecontactscrm.akramalahmadi.managers.NativeContactsGateway
import gamalprojects.autosavecontactscrm.akramalahmadi.managers.PhoneNumberUtils
import gamalprojects.autosavecontactscrm.akramalahmadi.notifications.NotificationHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

enum class RenameMismatchedStatus {
    SUCCESS,
    MISSING_PERMISSIONS,
    QUOTA_REACHED
}

data class RenameMismatchedResult(
    val status: RenameMismatchedStatus,
    val renamedCount: Int = 0,
    val skippedMatchingCount: Int = 0,
    val failedCount: Int = 0
)

data class PurgeContactsResult(
    val deletedFromApp: Int,
    val deletedFromPhonebook: Int,
    val failedFromPhonebook: Int,
    val clearedLogs: Boolean,
    val resetCounter: Boolean,
    val hadPhonebookPermission: Boolean
)

data class DeleteSelectedContactsResult(
    val deletedFromApp: Int,
    val deletedFromPhonebook: Int,
    val failedFromPhonebook: Int,
    val hadPhonebookPermission: Boolean
)

class ContactsRepository(
    private val db: AppDatabase,
    private val nativeContacts: NativeContactsGateway = ContactsManager
) {

    companion object {
        // Process-wide lock prevents concurrent CallScreeningService / NotificationListenerServiceImpl
        // triggers from double-saving or double-logging the same phone number.
        val saveMutex = Mutex()
    }

    private val contactDao = db.contactDao()
    private val logEntryDao = db.logEntryDao()
    private val phoneEventDao = db.phoneEventDao()
    private val settingDao = db.settingDao()
    private val subscriptionRepo = SubscriptionRepository(db)

    val allContacts: Flow<List<Contact>> = contactDao.getAllContacts()
    val allLogs: Flow<List<LogEntry>> = logEntryDao.getAllLogs()
    val allEvents: Flow<List<PhoneEvent>> = phoneEventDao.getAllEvents()
    val contactsCount: Flow<Int> = contactDao.getContactsCount()
    val latestContact: Flow<Contact?> = contactDao.getLatestContact()

    private suspend fun resolvePrefix(context: Context): String {
        return settingDao.getSetting("contact_name_prefix")?.value?.trim()?.takeIf { it.isNotBlank() }
            ?: AppPreferences.getContactNamePrefix(context)
    }

    private suspend fun resolveExistingNamingMode(context: Context): ExistingContactsNamingMode {
        val roomVal = settingDao.getSetting("existing_contacts_naming_mode")?.value
        return if (roomVal != null) {
            ExistingContactsNamingMode.fromKey(roomVal)
        } else {
            AppPreferences.getExistingContactsNamingMode(context)
        }
    }

    /**
     * Imports a contact from a user-selected database file (VCF, CSV, TSV, JSON, TXT, ZIP),
     * optionally keeping its original name from the file while still enforcing deduplication,
     * blocklist, subscription quota, native phonebook sync, audit logging, and cloud sync.
     */
    suspend fun importContactFromDatabase(
        context: Context,
        rawNumber: String,
        originalName: String?,
        source: String,
        preserveOriginalName: Boolean,
        contentSnippet: String = "استيراد من ملف قاعدة بيانات"
    ): Boolean = withContext(Dispatchers.IO) {
        if (!preserveOriginalName || originalName.isNullOrBlank()) {
            return@withContext processNewConnection(
                context = context,
                rawNumber = rawNumber,
                source = source,
                contentSnippet = contentSnippet,
                pushName = originalName
            )
        }

        val cleaned = PhoneNumberUtils.cleanNumber(rawNumber)
        if (cleaned.length < 7) return@withContext false
        val normalized = PhoneNumberUtils.normalize(rawNumber)
        if (normalized.length < 7) return@withContext false

        saveMutex.withLock {
            if (AppPreferences.isNumberBlocked(context, rawNumber)) return@withLock false

            val existingContact = contactDao.getContactByPhone(normalized)?.takeIf {
                PhoneNumberUtils.areNumbersEqual(it.originalPhone.ifBlank { it.phone }, rawNumber)
            } ?: contactDao.getAllContactsSync().firstOrNull {
                PhoneNumberUtils.areNumbersEqual(it.originalPhone.ifBlank { it.phone }, rawNumber)
            }
            if (existingContact != null) return@withLock false

            if (!subscriptionRepo.canSaveNewContact()) {
                return@withLock false
            }

            val finalName = originalName.trim().take(60)
            val collidedRow = contactDao.getContactByPhone(normalized)
            val storagePhone = if (collidedRow != null &&
                !PhoneNumberUtils.areNumbersEqual(collidedRow.originalPhone.ifBlank { collidedRow.phone }, rawNumber)
            ) {
                PhoneNumberUtils.cleanNumber(PhoneNumberUtils.toE164(rawNumber))
            } else {
                normalized
            }

            val candidateContact = Contact(
                name = finalName,
                phone = storagePhone,
                originalPhone = rawNumber,
                source = source,
                isSyncedToPhone = false
            )
            val insertedRowId = contactDao.insertContactIfAbsent(candidateContact)
            if (insertedRowId <= 0L) return@withLock false

            val existingNative = nativeContacts.findNativeContactsByNumber(context, rawNumber)
            val isSynced = if (existingNative.isNotEmpty()) {
                true
            } else {
                val googleSyncEnabled = settingDao.getSetting("google_sync_enabled")?.value == "1"
                val gmailAccount = settingDao.getSetting("gmail_account")?.value ?: ""
                if (googleSyncEnabled && gmailAccount.isNotBlank()) {
                    nativeContacts.saveToGoogleContacts(context, finalName, rawNumber, gmailAccount)
                } else {
                    nativeContacts.saveToNativeContacts(context, finalName, rawNumber)
                }
            }

            val finalContact = candidateContact.copy(
                id = insertedRowId.toInt(),
                isSyncedToPhone = isSynced
            )
            if (isSynced) {
                contactDao.updateContact(finalContact)
            }

            logEntryDao.insertLog(
                LogEntry(
                    phone = rawNumber,
                    source = source,
                    status = "تم الاستيراد",
                    details = "تم استيراد جهة الاتصال ($finalName) برقم $rawNumber بنجاح. المزامنة للهاتف: ${if (isSynced) "مكتمل" else "فشل"}"
                )
            )

            subscriptionRepo.recordContactSaved(context)
            subscriptionRepo.syncSingleClientToDatabase(context, finalContact, isDeleted = false)
            true
        }
    }

    /**
     * Engine's unified point of processing for any newly captured number.
     * Guarantees each phone number is saved and logged ONCE only, and optionally renames
     * existing native/WhatsApp contacts whose display name violates the configured app format.
     */
    suspend fun processNewConnection(
        context: Context,
        rawNumber: String,
        source: String,
        contentSnippet: String = "",
        pushName: String? = null
    ): Boolean = withContext(Dispatchers.IO) {
        val cleaned = PhoneNumberUtils.cleanNumber(rawNumber)
        if (cleaned.length < 7) {
            return@withContext false
        }

        val normalized = PhoneNumberUtils.normalize(rawNumber)
        if (normalized.length < 7) {
            return@withContext false
        }

        saveMutex.withLock {
            // 0. Check Blocklist / Exclusions before querying phonebook or saving
            if (AppPreferences.isNumberBlocked(context, rawNumber)) {
                val alreadyLoggedBlocked = logEntryDao.getAllLogsSync().any { entry ->
                    entry.status == "تم التجاهل (قائمة الحظر)" &&
                        PhoneNumberUtils.areNumbersEqual(entry.phone, rawNumber)
                }
                if (!alreadyLoggedBlocked) {
                    logEntryDao.insertLog(
                        LogEntry(
                            phone = rawNumber,
                            source = source,
                            status = "تم التجاهل (قائمة الحظر)",
                            details = "تم تجاهل حفظ الرقم $rawNumber لأنه موجود ضمن قائمة الحظر والاستثناءات."
                        )
                    )
                }
                Log.d("ContactsRepository", "Number $rawNumber is blocked by user blocklist. Skipping.")
                return@withLock false
            }

            val prefix = resolvePrefix(context)
            val effectivePushName = if (AppPreferences.isIncludePushNameEnabled(context)) {
                AppPreferences.sanitizePushName(pushName)
            } else {
                null
            }
            val nativeMatches = nativeContacts.findNativeContactsByNumber(context, rawNumber)
            val existingContact = contactDao.getContactByPhone(normalized)?.takeIf {
                PhoneNumberUtils.areNumbersEqual(it.originalPhone.ifBlank { it.phone }, rawNumber)
            } ?: contactDao.getAllContactsSync().firstOrNull {
                PhoneNumberUtils.areNumbersEqual(it.originalPhone.ifBlank { it.phone }, rawNumber)
            }

            // 1. Handle numbers already present in Device Native / WhatsApp Contacts
            if (nativeMatches.isNotEmpty()) {
                val namingMode = resolveExistingNamingMode(context)
                if (namingMode == ExistingContactsNamingMode.NEW_ONLY) {
                    Log.d("ContactsRepository", "Number $rawNumber already exists in native contacts and mode=NEW_ONLY. Ignoring.")
                    return@withLock false
                }

                val mismatchedEntries = nativeMatches.filter {
                    !AppPreferences.matchesAppNamingFormat(it.displayName, prefix)
                }
                if (mismatchedEntries.isEmpty()) {
                    Log.d("ContactsRepository", "Number $rawNumber already matches configured prefix '$prefix'. Skipping rename.")
                    return@withLock false
                }

                if (existingContact != null) {
                    val targetName = if (AppPreferences.matchesAppNamingFormat(existingContact.name, prefix)) {
                        existingContact.name
                    } else {
                        val nextId = getNextCustomerId()
                        incrementCustomerId(nextId)
                        AppPreferences.formatContactName(prefix, nextId)
                    }

                    var anyRenamed = false
                    for (entry in mismatchedEntries) {
                        if (nativeContacts.renameNativeContact(context, entry.rawContactId, targetName)) {
                            anyRenamed = true
                        }
                    }

                    if (!anyRenamed && targetName == existingContact.name) {
                        return@withLock false
                    }

                    val updatedContact = existingContact.copy(
                        name = targetName,
                        isSyncedToPhone = existingContact.isSyncedToPhone || anyRenamed
                    )
                    contactDao.updateContact(updatedContact)

                    val previousNames = mismatchedEntries.joinToString("، ") { it.displayName.ifBlank { "بدون اسم" } }
                    logEntryDao.insertLog(
                        LogEntry(
                            phone = rawNumber,
                            source = source,
                            status = if (anyRenamed) "إعادة تسمية جهة محفوظة" else "خطأ في إعادة التسمية",
                            details = "تمت إعادة تسمية جهة الاتصال المخالفة من ($previousNames) إلى $targetName وفقاً لإعدادات التطبيق"
                        )
                    )
                    subscriptionRepo.syncSingleClientToDatabase(context, updatedContact, isDeleted = false)
                    return@withLock anyRenamed
                }

                // Already saved in phonebook before, not yet in CRM
                if (!subscriptionRepo.canSaveNewContact()) {
                    val alreadyLoggedLimitForNumber = logEntryDao.getAllLogsSync().any { entry ->
                        entry.status == "تجاوز حد الاشتراك" &&
                            PhoneNumberUtils.areNumbersEqual(entry.phone, rawNumber)
                    }
                    if (!alreadyLoggedLimitForNumber) {
                        logEntryDao.insertLog(
                            LogEntry(
                                phone = rawNumber,
                                source = source,
                                status = "تجاوز حد الاشتراك",
                                details = "تم إيقاف إعادة التسمية والحفظ التلقائي للرقم $rawNumber بسبب انتهاء الاشتراك أو الوصول للحد الأقصى للباقة."
                            )
                        )
                    }
                    return@withLock false
                }

                val nextId = getNextCustomerId()
                val clientName = AppPreferences.formatContactName(prefix, nextId)
                var anyRenamed = false
                for (entry in mismatchedEntries) {
                    if (nativeContacts.renameNativeContact(context, entry.rawContactId, clientName)) {
                        anyRenamed = true
                    }
                }
                if (!anyRenamed) {
                    return@withLock false
                }

                val candidateContact = Contact(
                    name = clientName,
                    phone = normalized,
                    originalPhone = rawNumber,
                    source = source,
                    isSyncedToPhone = true
                )
                val insertedRowId = contactDao.insertContactIfAbsent(candidateContact)
                if (insertedRowId <= 0L) {
                    return@withLock false
                }
                incrementCustomerId(nextId)

                val finalContact = candidateContact.copy(id = insertedRowId.toInt())
                val previousNames = mismatchedEntries.joinToString("، ") { it.displayName.ifBlank { "بدون اسم" } }

                val alreadyLoggedEvent = phoneEventDao.getAllEventsSync().any { event ->
                    PhoneNumberUtils.areNumbersEqual(event.phone, rawNumber)
                }
                if (!alreadyLoggedEvent) {
                    phoneEventDao.insertEvent(
                        PhoneEvent(
                            phone = rawNumber,
                            type = source,
                            content = contentSnippet.ifEmpty { "إعادة تسمية جهة اتصال عبر $source" }
                        )
                    )
                }

                logEntryDao.insertLog(
                    LogEntry(
                        phone = rawNumber,
                        source = source,
                        status = "إعادة تسمية جهة محفوظة",
                        details = "تمت إعادة تسمية الرقم المحفوظ مسبقاً $rawNumber من ($previousNames) إلى $clientName وفق صيغة التطبيق"
                    )
                )

                val isEnglish = AppPreferences.getLanguageCode(context) == AppPreferences.LANG_EN
                NotificationHelper.showNotification(
                    context,
                    if (isEnglish) "Saved Contact Renamed" else "تمت إعادة تسمية جهة محفوظة",
                    if (isEnglish) {
                        "Renamed existing contact $rawNumber to '$clientName'"
                    } else {
                        "تمت إعادة تسمية جهة الاتصال ($previousNames) إلى '$clientName'"
                    }
                )

                subscriptionRepo.recordContactSaved(context)
                subscriptionRepo.syncSingleClientToDatabase(context, finalContact, isDeleted = false)
                return@withLock true
            }

            // 2. Number is NOT in native contacts: check Internal CRM database
            if (existingContact != null) {
                // Already saved in CRM records! Never duplicate in contacts_table, native contacts, logs_table, or quota.
                Log.d("ContactsRepository", "Number $normalized already exists in CRM (${existingContact.name}). Skipping duplicate save/log.")
                return@withLock false
            }

            // 3. Check subscription & usage quota before saving any new contact
            if (!subscriptionRepo.canSaveNewContact()) {
                val alreadyLoggedLimitForNumber = logEntryDao.getAllLogsSync().any { entry ->
                    entry.status == "تجاوز حد الاشتراك" &&
                        PhoneNumberUtils.areNumbersEqual(entry.phone, rawNumber)
                }
                if (!alreadyLoggedLimitForNumber) {
                    logEntryDao.insertLog(
                        LogEntry(
                            phone = rawNumber,
                            source = source,
                            status = "تجاوز حد الاشتراك",
                            details = "تم إيقاف الحفظ التلقائي للرقم $rawNumber بسبب انتهاء الاشتراك أو الوصول للحد الأقصى للباقة."
                        )
                    )
                }
                return@withLock false
            }

            // 4. First-time save only: insert atomically using IGNORE conflict strategy
            val nextId = getNextCustomerId()
            val clientName = AppPreferences.formatContactName(prefix, nextId, effectivePushName)
            val collidedRow = contactDao.getContactByPhone(normalized)
            val storagePhone = if (collidedRow != null &&
                !PhoneNumberUtils.areNumbersEqual(collidedRow.originalPhone.ifBlank { collidedRow.phone }, rawNumber)
            ) {
                PhoneNumberUtils.cleanNumber(PhoneNumberUtils.toE164(rawNumber))
            } else {
                normalized
            }

            val candidateContact = Contact(
                name = clientName,
                phone = storagePhone,
                originalPhone = rawNumber,
                source = source,
                isSyncedToPhone = false
            )
            val insertedRowId = contactDao.insertContactIfAbsent(candidateContact)
            if (insertedRowId <= 0L) {
                // Concurrent or unique-index collision -> guaranteed no duplicate
                return@withLock false
            }

            // Increment customer counter for future unique names
            incrementCustomerId(nextId)

            // Sync to native phone contacts or Google account contacts
            val googleSyncEnabled = settingDao.getSetting("google_sync_enabled")?.value == "1"
            val gmailAccount = settingDao.getSetting("gmail_account")?.value ?: ""
            val isSynced = if (googleSyncEnabled && gmailAccount.isNotBlank()) {
                nativeContacts.saveToGoogleContacts(context, clientName, rawNumber, gmailAccount)
            } else {
                nativeContacts.saveToNativeContacts(context, clientName, rawNumber)
            }

            val finalContact = candidateContact.copy(
                id = insertedRowId.toInt(),
                isSyncedToPhone = isSynced
            )
            if (isSynced) {
                contactDao.updateContact(finalContact)
            }

            // Register single event and single audit log entry for this number
            val alreadyLoggedEvent = phoneEventDao.getAllEventsSync().any { event ->
                PhoneNumberUtils.areNumbersEqual(event.phone, rawNumber)
            }
            if (!alreadyLoggedEvent) {
                phoneEventDao.insertEvent(
                    PhoneEvent(
                        phone = rawNumber,
                        type = source,
                        content = contentSnippet.ifEmpty { "تواصل متبادل عبر $source" }
                    )
                )
            }
            val alreadyLoggedSave = logEntryDao.getAllLogsSync().any { entry ->
                (entry.status == "تم الحفظ تلقائياً" || entry.status == "خطأ في الحفظ ومكتنز محلياً") &&
                    PhoneNumberUtils.areNumbersEqual(entry.phone, rawNumber)
            }
            if (!alreadyLoggedSave) {
                logEntryDao.insertLog(
                    LogEntry(
                        phone = rawNumber,
                        source = source,
                        status = if (isSynced) "تم الحفظ تلقائياً" else "خطأ في الحفظ ومكتنز محلياً",
                        details = "تم حفظ $clientName برقم $rawNumber بنجاح. المزامنة للهاتف: ${if (isSynced) "مكتمل" else "فشل (انتظار صلاحيات)"}"
                    )
                )
            }

            val isEnglish = AppPreferences.getLanguageCode(context) == AppPreferences.LANG_EN
            NotificationHelper.showNotification(
                context,
                if (isEnglish) "New Client Auto-Saved" else "تم حفظ عميل جديد تلقائياً 👤",
                if (isEnglish) {
                    "New number detected and saved as '$clientName'"
                } else {
                    "تم التعرف على تواصل من رقم جديد وحفظه باسم '$clientName'"
                }
            )

            // Record contact against free limit (100) or active subscription quota and sync to server
            subscriptionRepo.recordContactSaved(context)
            subscriptionRepo.syncSingleClientToDatabase(context, finalContact, isDeleted = false)

            return@withLock true
        }
    }

    /**
     * Scans all saved native/WhatsApp phone contacts and renames any whose display name
     * does not match the configured app naming format ("<prefix> <number>").
     */
    suspend fun renameMismatchedSavedContacts(context: Context): RenameMismatchedResult = withContext(Dispatchers.IO) {
        if (!nativeContacts.hasContactsPermissions(context)) {
            return@withContext RenameMismatchedResult(status = RenameMismatchedStatus.MISSING_PERMISSIONS)
        }

        saveMutex.withLock {
            val prefix = resolvePrefix(context)
            val allNative = nativeContacts.getAllNativePhoneContacts(context)
            val grouped = allNative.mapNotNull { entry ->
                val norm = PhoneNumberUtils.normalize(entry.phoneNumber)
                if (norm.length < 7) null else norm to entry
            }.groupBy(keySelector = { it.first }, valueTransform = { it.second })

            var renamedCount = 0
            var skippedMatchingCount = 0
            var failedCount = 0
            var quotaReached = false

            for ((normalized, entries) in grouped) {
                val mismatched = entries.filter {
                    !AppPreferences.matchesAppNamingFormat(it.displayName, prefix)
                }
                if (mismatched.isEmpty()) {
                    skippedMatchingCount++
                    continue
                }

                val rawNumber = entries.first().phoneNumber
                val existingCrm = contactDao.getContactByPhone(normalized)
                    ?: contactDao.getAllContactsSync().firstOrNull {
                        PhoneNumberUtils.areNumbersEqual(it.phone, rawNumber) ||
                            PhoneNumberUtils.areNumbersEqual(it.originalPhone, rawNumber)
                    }

                if (existingCrm != null) {
                    val allocatedId = if (AppPreferences.matchesAppNamingFormat(existingCrm.name, prefix)) {
                        null
                    } else {
                        getNextCustomerId()
                    }
                    val targetName = if (allocatedId != null) {
                        AppPreferences.formatContactName(prefix, allocatedId)
                    } else {
                        existingCrm.name
                    }

                    var anyRenamed = false
                    for (entry in mismatched) {
                        if (nativeContacts.renameNativeContact(context, entry.rawContactId, targetName)) {
                            anyRenamed = true
                        }
                    }

                    if (anyRenamed) {
                        if (allocatedId != null) {
                            incrementCustomerId(allocatedId)
                        }
                        val updatedContact = existingCrm.copy(
                            name = targetName,
                            isSyncedToPhone = true
                        )
                        contactDao.updateContact(updatedContact)
                        val previousNames = mismatched.joinToString("، ") { it.displayName.ifBlank { "بدون اسم" } }
                        logEntryDao.insertLog(
                            LogEntry(
                                phone = rawNumber,
                                source = "إعادة تسمية شاملة",
                                status = "إعادة تسمية جهة محفوظة",
                                details = "تمت إعادة تسمية جهة الاتصال المخالفة ($previousNames) إلى $targetName"
                            )
                        )
                        subscriptionRepo.syncSingleClientToDatabase(context, updatedContact, isDeleted = false)
                        renamedCount++
                    } else {
                        failedCount++
                    }
                } else {
                    if (!subscriptionRepo.canSaveNewContact()) {
                        quotaReached = true
                        break
                    }

                    val nextId = getNextCustomerId()
                    val clientName = AppPreferences.formatContactName(prefix, nextId)
                    var anyRenamed = false
                    for (entry in mismatched) {
                        if (nativeContacts.renameNativeContact(context, entry.rawContactId, clientName)) {
                            anyRenamed = true
                        }
                    }

                    if (anyRenamed) {
                        val newContact = Contact(
                            name = clientName,
                            phone = normalized,
                            originalPhone = rawNumber,
                            source = "دليل الهاتف",
                            isSyncedToPhone = true
                        )
                        val rowId = contactDao.insertContactIfAbsent(newContact)
                        if (rowId > 0L) {
                            incrementCustomerId(nextId)
                            val savedContact = newContact.copy(id = rowId.toInt())
                            val previousNames = mismatched.joinToString("، ") { it.displayName.ifBlank { "بدون اسم" } }
                            logEntryDao.insertLog(
                                LogEntry(
                                    phone = rawNumber,
                                    source = "إعادة تسمية شاملة",
                                    status = "إعادة تسمية جهة محفوظة",
                                    details = "تمت إعادة تسمية جهة محفوظة من ($previousNames) إلى $clientName وفقاً لإعدادات التطبيق"
                                )
                            )
                            subscriptionRepo.recordContactSaved(context)
                            subscriptionRepo.syncSingleClientToDatabase(context, savedContact, isDeleted = false)
                            renamedCount++
                        } else {
                            failedCount++
                        }
                    } else {
                        failedCount++
                    }
                }
            }

            RenameMismatchedResult(
                status = if (quotaReached) RenameMismatchedStatus.QUOTA_REACHED else RenameMismatchedStatus.SUCCESS,
                renamedCount = renamedCount,
                skippedMatchingCount = skippedMatchingCount,
                failedCount = failedCount
            )
        }
    }

    /**
     * Gets next ID from settings to prevent reuse upon deletion.
     */
    private suspend fun getNextCustomerId(): Int {
        val setting = settingDao.getSetting("next_customer_id")
        return setting?.value?.toIntOrNull() ?: 1
    }

    private suspend fun incrementCustomerId(currentId: Int) {
        settingDao.insertSetting(SettingEntity("next_customer_id", (currentId + 1).toString()))
    }

    /**
     * Updates contact name inside both Native phonebook and local database
     */
    suspend fun updateContactName(context: Context, contact: Contact, newName: String): Boolean = withContext(Dispatchers.IO) {
        val updated = contact.copy(name = newName)
        contactDao.updateContact(updated)

        val nativeMatches = nativeContacts.findNativeContactsByNumber(context, contact.originalPhone)
        if (nativeMatches.isNotEmpty()) {
            for (entry in nativeMatches) {
                nativeContacts.renameNativeContact(context, entry.rawContactId, newName)
            }
        } else if (contact.isSyncedToPhone) {
            nativeContacts.saveToNativeContacts(context, newName, contact.originalPhone)
        }

        logEntryDao.insertLog(
            LogEntry(
                phone = contact.originalPhone,
                source = "تعديل يدوي",
                status = "تعديل الاسم",
                details = "تم تعديل اسم العميل من ${contact.name} إلى $newName"
            )
        )
        subscriptionRepo.syncSingleClientToDatabase(context, updated, isDeleted = false)
        return@withContext true
    }

    suspend fun deleteContact(
        context: Context,
        contact: Contact,
        deleteFromPhonebook: Boolean = false
    ) = withContext(Dispatchers.IO) {
        val deletedFromPhone = if (deleteFromPhonebook && nativeContacts.hasContactsPermissions(context)) {
            val prefix = resolvePrefix(context)
            val groupName = AppPreferences.getCustomGroupName(context)
            val (deleted, _) = nativeContacts.deleteSpecificNativeContacts(
                context = context,
                targets = listOf(contact),
                prefix = prefix,
                groupTitle = groupName
            )
            deleted
        } else {
            0
        }

        val deletedRows = saveMutex.withLock {
            contactDao.deleteContact(contact)
        }
        if (deletedRows > 0) {
            val phoneNote = if (deletedFromPhone > 0) " ومن دليل الهاتف" else ""
            logEntryDao.insertLog(
                LogEntry(
                    phone = contact.originalPhone,
                    source = "حذف يدوي",
                    status = "حذف العميل",
                    details = "تم حذف ${contact.name} من سجلات التطبيق$phoneNote (يبقى محسوباً ضمن حد الخطة)"
                )
            )
            subscriptionRepo.recordContactDeleted(context)
            subscriptionRepo.syncSingleClientToDatabase(context, contact, isDeleted = true)
        }
    }

    /**
     * Deletes strictly the user-selected contacts from the app database (and optionally
     * only those matching contacts from the phonebook), without affecting unselected contacts.
     */
    suspend fun deleteSelectedContacts(
        context: Context,
        targets: List<Contact>,
        deleteFromPhonebook: Boolean = true
    ): DeleteSelectedContactsResult = withContext(Dispatchers.IO) {
        if (targets.isEmpty()) {
            return@withContext DeleteSelectedContactsResult(
                deletedFromApp = 0,
                deletedFromPhonebook = 0,
                failedFromPhonebook = 0,
                hadPhonebookPermission = nativeContacts.hasContactsPermissions(context)
            )
        }

        saveMutex.withLock {
            val prefix = resolvePrefix(context)
            val groupTitle = AppPreferences.getCustomGroupName(context)
            val hasPhonePerm = nativeContacts.hasContactsPermissions(context)

            val (deletedPhone, failedPhone) = if (deleteFromPhonebook && hasPhonePerm) {
                nativeContacts.deleteSpecificNativeContacts(
                    context = context,
                    targets = targets,
                    prefix = prefix,
                    groupTitle = groupTitle
                )
            } else {
                0 to 0
            }

            val deletedList = ArrayList<Contact>(targets.size)
            for (contact in targets) {
                val rows = contactDao.deleteContact(contact)
                if (rows > 0) {
                    deletedList.add(contact)
                }
            }

            if (deletedList.isNotEmpty()) {
                logEntryDao.insertLog(
                    LogEntry(
                        phone = if (deletedList.size == 1) deletedList.first().originalPhone else "${deletedList.size} أرقام",
                        source = "حذف يدوي",
                        status = "حذف الجهات المحددة",
                        details = buildString {
                            append("تم حذف ${deletedList.size} جهة اتصال محددة من التطبيق")
                            if (deleteFromPhonebook) {
                                if (hasPhonePerm) {
                                    append("، وحذف $deletedPhone من دليل الهاتف")
                                    if (failedPhone > 0) append(" (تعذر حذف $failedPhone)")
                                } else {
                                    append(" (صلاحية جهات الاتصال غير مفعلة لحذفها من الهاتف)")
                                }
                            }
                            append(".")
                        }
                    )
                )
                for (contact in deletedList) {
                    subscriptionRepo.recordContactDeleted(context)
                    subscriptionRepo.syncSingleClientToDatabase(context, contact, isDeleted = true)
                }
            }

            DeleteSelectedContactsResult(
                deletedFromApp = deletedList.size,
                deletedFromPhonebook = deletedPhone,
                failedFromPhonebook = failedPhone,
                hadPhonebookPermission = hasPhonePerm
            )
        }
    }

    /**
     * One-tap rollback / purge of saved CRM contacts.
     * Optionally deletes only app-added contacts from the device phonebook (isolated group + legacy CRM matches),
     * clears audit logs/events, and resets the sequential counter — without touching unrelated personal contacts.
     */
    suspend fun purgeAllSavedContacts(
        context: Context,
        deleteFromPhonebook: Boolean = true,
        clearLogsAndEvents: Boolean = false,
        resetCounter: Boolean = false
    ): PurgeContactsResult = withContext(Dispatchers.IO) {
        saveMutex.withLock {
            val snapshot = contactDao.getAllContactsSync()
            val prefix = resolvePrefix(context)
            val groupTitle = AppPreferences.getCustomGroupName(context)
            val hasPhonePerm = nativeContacts.hasContactsPermissions(context)

            val (deletedPhone, failedPhone) = if (deleteFromPhonebook && hasPhonePerm) {
                nativeContacts.deleteNativeContactsForPurge(
                    context = context,
                    crmContacts = snapshot,
                    prefix = prefix,
                    groupTitle = groupTitle
                )
            } else {
                0 to 0
            }

            contactDao.deleteAllContacts()

            if (resetCounter) {
                settingDao.insertSetting(SettingEntity("next_customer_id", "1"))
            }

            if (clearLogsAndEvents) {
                logEntryDao.deleteAllLogs()
                phoneEventDao.deleteAllEvents()
            } else {
                logEntryDao.insertLog(
                    LogEntry(
                        phone = "ALL",
                        source = "تفريغ يدوي",
                        status = "تفريغ الجهات المحفوظة",
                        details = buildString {
                            append("تم تفريغ ${snapshot.size} جهة اتصال من قاعدة التطبيق")
                            if (deleteFromPhonebook) {
                                if (hasPhonePerm) {
                                    append("، وحذف $deletedPhone جهة من دليل الهاتف")
                                    if (failedPhone > 0) append(" (تعذر حذف $failedPhone)")
                                } else {
                                    append(" (صلاحية جهات الاتصال غير مفعلة لحذفها من الهاتف)")
                                }
                            }
                            if (resetCounter) append("، وإعادة العداد إلى 1")
                            append(".")
                        }
                    )
                )
            }

            PurgeContactsResult(
                deletedFromApp = snapshot.size,
                deletedFromPhonebook = deletedPhone,
                failedFromPhonebook = failedPhone,
                clearedLogs = clearLogsAndEvents,
                resetCounter = resetCounter,
                hadPhonebookPermission = hasPhonePerm
            )
        }
    }

    suspend fun clearLogs() = withContext(Dispatchers.IO) {
        logEntryDao.deleteAllLogs()
    }

    suspend fun clearEvents() = withContext(Dispatchers.IO) {
        phoneEventDao.deleteAllEvents()
    }
}
