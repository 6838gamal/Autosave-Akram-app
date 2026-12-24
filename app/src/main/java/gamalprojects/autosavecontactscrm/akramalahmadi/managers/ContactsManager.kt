package gamalsolutions.gamalprojects.autosavecontactscrm.managers

import android.content.ContentProviderOperation
import android.content.Context
import android.content.pm.PackageManager
import android.provider.ContactsContract
import android.util.Log
import androidx.core.content.ContextCompat

import gamalsolutions.gamalprojects.autosavecontactscrm.database.Contact

data class NativePhoneContact(
    val rawContactId: Long,
    val contactId: Long,
    val displayName: String,
    val phoneNumber: String
)

interface NativeContactsGateway {
    fun hasContactsPermissions(context: Context): Boolean
    fun findNativeContactsByNumber(context: Context, phoneNumber: String): List<NativePhoneContact>
    fun getAllNativePhoneContacts(context: Context): List<NativePhoneContact>
    fun saveToNativeContacts(context: Context, name: String, phoneNumber: String): Boolean
    fun saveToGoogleContacts(context: Context, name: String, phoneNumber: String, gmailAccount: String): Boolean
    fun renameNativeContact(context: Context, rawContactId: Long, newName: String): Boolean
    fun deleteNativeContactByRawId(context: Context, rawContactId: Long): Boolean = false
    fun countNativeContactsInGroup(context: Context, groupTitle: String): Int = 0
    /**
     * Deletes contacts created by the app from the device phonebook without touching
     * personal unrelated contacts. Returns Pair(deletedCount, failedCount).
     */
    fun deleteNativeContactsForPurge(
        context: Context,
        crmContacts: List<Contact>,
        prefix: String,
        groupTitle: String
    ): Pair<Int, Int> = 0 to 0

    /**
     * Deletes strictly the specified [targets] from the device phonebook without
     * sweeping unrelated contacts in the same custom group.
     * Returns Pair(deletedCount, failedCount).
     */
    fun deleteSpecificNativeContacts(
        context: Context,
        targets: List<Contact>,
        prefix: String,
        groupTitle: String
    ): Pair<Int, Int> = 0 to 0
}

object ContactsManager : NativeContactsGateway {

    private const val TAG = "ContactsManager"

    override fun hasContactsPermissions(context: Context): Boolean {
        val readGranted = ContextCompat.checkSelfPermission(
            context,
            android.Manifest.permission.READ_CONTACTS
        ) == PackageManager.PERMISSION_GRANTED
        val writeGranted = ContextCompat.checkSelfPermission(
            context,
            android.Manifest.permission.WRITE_CONTACTS
        ) == PackageManager.PERMISSION_GRANTED
        return readGranted && writeGranted
    }

    /**
     * Checks if a phone number exists in the device's native contacts list.
     */
    fun isNumberInNativeContacts(context: Context, phoneNumber: String): Boolean {
        return findNativeContactsByNumber(context, phoneNumber).isNotEmpty()
    }

    override fun findNativeContactsByNumber(context: Context, phoneNumber: String): List<NativePhoneContact> {
        if (ContextCompat.checkSelfPermission(
                context,
                android.Manifest.permission.READ_CONTACTS
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            Log.w(TAG, "READ_CONTACTS permission not granted, cannot check native contacts")
            return emptyList()
        }

        val cleaned = PhoneNumberUtils.cleanNumber(phoneNumber)
        if (cleaned.isEmpty()) return emptyList()

        val matches = ArrayList<NativePhoneContact>()
        val uri = ContactsContract.CommonDataKinds.Phone.CONTENT_URI
        val projection = arrayOf(
            ContactsContract.CommonDataKinds.Phone.RAW_CONTACT_ID,
            ContactsContract.CommonDataKinds.Phone.CONTACT_ID,
            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
            ContactsContract.CommonDataKinds.Phone.NUMBER,
            ContactsContract.CommonDataKinds.Phone.NORMALIZED_NUMBER
        )

        try {
            context.contentResolver.query(uri, projection, null, null, null)?.use { cursor ->
                val rawIdIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.RAW_CONTACT_ID)
                val contactIdIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.CONTACT_ID)
                val nameIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
                val numberIndex = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
                val normalizedIndex = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NORMALIZED_NUMBER)

                while (cursor.moveToNext()) {
                    val rawNum = if (numberIndex != -1) cursor.getString(numberIndex) else null
                    val normNum = if (normalizedIndex != -1) cursor.getString(normalizedIndex) else null

                    val matched = (rawNum != null && PhoneNumberUtils.areNumbersEqual(rawNum, phoneNumber)) ||
                        (normNum != null && PhoneNumberUtils.areNumbersEqual(normNum, phoneNumber))

                    if (matched) {
                        val rawContactId = if (rawIdIdx != -1) cursor.getLong(rawIdIdx) else -1L
                        val contactId = if (contactIdIdx != -1) cursor.getLong(contactIdIdx) else -1L
                        val displayName = if (nameIdx != -1) cursor.getString(nameIdx) ?: "" else ""
                        val bestPhone = rawNum?.takeIf { it.isNotBlank() } ?: normNum ?: phoneNumber
                        if (rawContactId > 0L) {
                            matches.add(
                                NativePhoneContact(
                                    rawContactId = rawContactId,
                                    contactId = contactId,
                                    displayName = displayName,
                                    phoneNumber = bestPhone
                                )
                            )
                        }
                    }
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error checking native contacts", e)
        }

        return matches.distinctBy { it.rawContactId }
    }

    override fun getAllNativePhoneContacts(context: Context): List<NativePhoneContact> {
        if (ContextCompat.checkSelfPermission(
                context,
                android.Manifest.permission.READ_CONTACTS
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            return emptyList()
        }

        val results = ArrayList<NativePhoneContact>()
        val uri = ContactsContract.CommonDataKinds.Phone.CONTENT_URI
        val projection = arrayOf(
            ContactsContract.CommonDataKinds.Phone.RAW_CONTACT_ID,
            ContactsContract.CommonDataKinds.Phone.CONTACT_ID,
            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
            ContactsContract.CommonDataKinds.Phone.NUMBER,
            ContactsContract.CommonDataKinds.Phone.NORMALIZED_NUMBER
        )

        try {
            context.contentResolver.query(uri, projection, null, null, null)?.use { cursor ->
                val rawIdIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.RAW_CONTACT_ID)
                val contactIdIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.CONTACT_ID)
                val nameIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
                val numberIndex = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
                val normalizedIndex = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NORMALIZED_NUMBER)

                while (cursor.moveToNext()) {
                    val rawContactId = if (rawIdIdx != -1) cursor.getLong(rawIdIdx) else -1L
                    val contactId = if (contactIdIdx != -1) cursor.getLong(contactIdIdx) else -1L
                    val displayName = if (nameIdx != -1) cursor.getString(nameIdx) ?: "" else ""
                    val rawNum = if (numberIndex != -1) cursor.getString(numberIndex) else null
                    val normNum = if (normalizedIndex != -1) cursor.getString(normalizedIndex) else null
                    val bestPhone = rawNum?.takeIf { it.isNotBlank() } ?: normNum?.takeIf { it.isNotBlank() } ?: continue
                    if (rawContactId > 0L) {
                        results.add(
                            NativePhoneContact(
                                rawContactId = rawContactId,
                                contactId = contactId,
                                displayName = displayName,
                                phoneNumber = bestPhone
                            )
                        )
                    }
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error loading all native phone contacts", e)
        }

        return results.distinctBy { "${it.rawContactId}:${PhoneNumberUtils.normalize(it.phoneNumber)}" }
    }

    /**
     * Resolves a unique phone number from the phonebook given an exact display name.
     * Used only when renaming mismatched WhatsApp/Phone contacts and only if unambiguous.
     */
    fun findUniquePhoneByDisplayName(context: Context, displayName: String): String? {
        val targetName = displayName.trim()
        if (targetName.isEmpty()) return null
        if (ContextCompat.checkSelfPermission(
                context,
                android.Manifest.permission.READ_CONTACTS
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            return null
        }

        val uri = ContactsContract.CommonDataKinds.Phone.CONTENT_URI
        val projection = arrayOf(
            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
            ContactsContract.CommonDataKinds.Phone.NUMBER,
            ContactsContract.CommonDataKinds.Phone.NORMALIZED_NUMBER
        )
        val selection = "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} = ?"
        val matchedNumbers = LinkedHashSet<String>()
        var representativeRawNumber: String? = null

        try {
            context.contentResolver.query(
                uri,
                projection,
                selection,
                arrayOf(targetName),
                null
            )?.use { cursor ->
                val numberIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
                val normalizedIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NORMALIZED_NUMBER)
                while (cursor.moveToNext()) {
                    val rawNum = if (numberIdx != -1) cursor.getString(numberIdx) else null
                    val normNum = if (normalizedIdx != -1) cursor.getString(normalizedIdx) else null
                    val best = rawNum?.takeIf { it.isNotBlank() } ?: normNum?.takeIf { it.isNotBlank() } ?: continue
                    val normalized = PhoneNumberUtils.normalize(best)
                    if (normalized.length >= 7) {
                        matchedNumbers.add(normalized)
                        if (representativeRawNumber == null) {
                            representativeRawNumber = best
                        }
                    }
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error resolving phone by display name", e)
            return null
        }

        return if (matchedNumbers.size == 1) representativeRawNumber else null
    }

    override fun renameNativeContact(context: Context, rawContactId: Long, newName: String): Boolean {
        if (rawContactId <= 0L || newName.isBlank()) return false
        if (!hasContactsPermissions(context)) {
            Log.w(TAG, "READ_CONTACTS/WRITE_CONTACTS permission not granted, cannot rename contact")
            return false
        }

        return try {
            val hasNameRow = hasStructuredNameRow(context, rawContactId)
            val ops = ArrayList<ContentProviderOperation>()
            if (hasNameRow) {
                ops.add(
                    ContentProviderOperation.newUpdate(ContactsContract.Data.CONTENT_URI)
                        .withSelection(
                            "${ContactsContract.Data.RAW_CONTACT_ID} = ? AND ${ContactsContract.Data.MIMETYPE} = ?",
                            arrayOf(
                                rawContactId.toString(),
                                ContactsContract.CommonDataKinds.StructuredName.CONTENT_ITEM_TYPE
                            )
                        )
                        .withValue(ContactsContract.CommonDataKinds.StructuredName.DISPLAY_NAME, newName)
                        .withValue(ContactsContract.CommonDataKinds.StructuredName.GIVEN_NAME, newName)
                        .withValue(ContactsContract.CommonDataKinds.StructuredName.FAMILY_NAME, null)
                        .withValue(ContactsContract.CommonDataKinds.StructuredName.MIDDLE_NAME, null)
                        .build()
                )
            } else {
                ops.add(
                    ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                        .withValue(ContactsContract.Data.RAW_CONTACT_ID, rawContactId)
                        .withValue(
                            ContactsContract.Data.MIMETYPE,
                            ContactsContract.CommonDataKinds.StructuredName.CONTENT_ITEM_TYPE
                        )
                        .withValue(ContactsContract.CommonDataKinds.StructuredName.DISPLAY_NAME, newName)
                        .withValue(ContactsContract.CommonDataKinds.StructuredName.GIVEN_NAME, newName)
                        .build()
                )
            }
            context.contentResolver.applyBatch(ContactsContract.AUTHORITY, ops)
            Log.i(TAG, "Successfully renamed rawContactId=$rawContactId to '$newName'")
            true
        } catch (e: Exception) {
            Log.e(TAG, "Failed to rename native contact rawContactId=$rawContactId", e)
            false
        }
    }

    private fun hasStructuredNameRow(context: Context, rawContactId: Long): Boolean {
        val projection = arrayOf(ContactsContract.Data._ID)
        val selection = "${ContactsContract.Data.RAW_CONTACT_ID} = ? AND ${ContactsContract.Data.MIMETYPE} = ?"
        val args = arrayOf(
            rawContactId.toString(),
            ContactsContract.CommonDataKinds.StructuredName.CONTENT_ITEM_TYPE
        )
        context.contentResolver.query(
            ContactsContract.Data.CONTENT_URI,
            projection,
            selection,
            args,
            null
        )?.use { cursor ->
            return cursor.count > 0
        }
        return false
    }

    /**
     * Inserts a new contact into the device's native contacts database.
     * Returns true if successful.
     */
    override fun saveToNativeContacts(context: Context, name: String, phoneNumber: String): Boolean {
        if (ContextCompat.checkSelfPermission(
                context,
                android.Manifest.permission.WRITE_CONTACTS
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            Log.w(TAG, "WRITE_CONTACTS permission not granted, cannot save to native contacts")
            return false
        }

        try {
            val ops = ArrayList<ContentProviderOperation>()

            // Step 1: Add empty RawContact
            ops.add(
                ContentProviderOperation.newInsert(ContactsContract.RawContacts.CONTENT_URI)
                    .withValue(ContactsContract.RawContacts.ACCOUNT_TYPE, null)
                    .withValue(ContactsContract.RawContacts.ACCOUNT_NAME, null)
                    .build()
            )

            // Step 2: Add Contact Name
            ops.add(
                ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                    .withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, 0)
                    .withValue(
                        ContactsContract.Data.MIMETYPE,
                        ContactsContract.CommonDataKinds.StructuredName.CONTENT_ITEM_TYPE
                    )
                    .withValue(ContactsContract.CommonDataKinds.StructuredName.DISPLAY_NAME, name)
                    .build()
            )

            // Step 3: Add Contact Phone
            ops.add(
                ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                    .withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, 0)
                    .withValue(
                        ContactsContract.Data.MIMETYPE,
                        ContactsContract.CommonDataKinds.Phone.CONTENT_ITEM_TYPE
                    )
                    .withValue(ContactsContract.CommonDataKinds.Phone.NUMBER, phoneNumber)
                    .withValue(
                        ContactsContract.CommonDataKinds.Phone.TYPE,
                        ContactsContract.CommonDataKinds.Phone.TYPE_MOBILE
                    )
                    .build()
            )

            // Step 4: Isolate contact inside dedicated custom group when enabled
            if (AppPreferences.isCustomGroupEnabled(context)) {
                val groupTitle = AppPreferences.getCustomGroupName(context)
                val groupId = getOrCreateCustomGroupId(context, groupTitle, null, null)
                if (groupId != null && groupId > 0L) {
                    ops.add(
                        ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                            .withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, 0)
                            .withValue(
                                ContactsContract.Data.MIMETYPE,
                                ContactsContract.CommonDataKinds.GroupMembership.CONTENT_ITEM_TYPE
                            )
                            .withValue(ContactsContract.CommonDataKinds.GroupMembership.GROUP_ROW_ID, groupId)
                            .build()
                    )
                }
            }

            context.contentResolver.applyBatch(ContactsContract.AUTHORITY, ops)
            Log.i(TAG, "Successfully saved $name ($phoneNumber) to native contacts")
            return true
        } catch (e: Exception) {
            Log.e(TAG, "Failed to save contact to native contacts", e)
            return false
        }
    }

    /**
     * Inserts a new contact specifically linked to a Google/Gmail account.
     * This triggers automatic synchronization to Google Contacts on Android.
     */
    override fun saveToGoogleContacts(context: Context, name: String, phoneNumber: String, gmailAccount: String): Boolean {
        if (ContextCompat.checkSelfPermission(
                context,
                android.Manifest.permission.WRITE_CONTACTS
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            Log.w(TAG, "WRITE_CONTACTS permission not granted, cannot save to Google Contacts")
            return false
        }

        try {
            val cleanAccount = gmailAccount.trim()
            val ops = ArrayList<ContentProviderOperation>()

            // Step 1: Add RawContact with Google account details
            ops.add(
                ContentProviderOperation.newInsert(ContactsContract.RawContacts.CONTENT_URI)
                    .withValue(ContactsContract.RawContacts.ACCOUNT_TYPE, "com.google")
                    .withValue(ContactsContract.RawContacts.ACCOUNT_NAME, cleanAccount)
                    .build()
            )

            // Step 2: Add Contact Name
            ops.add(
                ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                    .withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, 0)
                    .withValue(
                        ContactsContract.Data.MIMETYPE,
                        ContactsContract.CommonDataKinds.StructuredName.CONTENT_ITEM_TYPE
                    )
                    .withValue(ContactsContract.CommonDataKinds.StructuredName.DISPLAY_NAME, name)
                    .build()
            )

            // Step 3: Add Contact Phone
            ops.add(
                ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                    .withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, 0)
                    .withValue(
                        ContactsContract.Data.MIMETYPE,
                        ContactsContract.CommonDataKinds.Phone.CONTENT_ITEM_TYPE
                    )
                    .withValue(ContactsContract.CommonDataKinds.Phone.NUMBER, phoneNumber)
                    .withValue(
                        ContactsContract.CommonDataKinds.Phone.TYPE,
                        ContactsContract.CommonDataKinds.Phone.TYPE_MOBILE
                    )
                    .build()
            )

            // Step 4: Isolate contact inside dedicated custom group when enabled
            if (AppPreferences.isCustomGroupEnabled(context)) {
                val groupTitle = AppPreferences.getCustomGroupName(context)
                val groupId = getOrCreateCustomGroupId(context, groupTitle, "com.google", cleanAccount)
                if (groupId != null && groupId > 0L) {
                    ops.add(
                        ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                            .withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, 0)
                            .withValue(
                                ContactsContract.Data.MIMETYPE,
                                ContactsContract.CommonDataKinds.GroupMembership.CONTENT_ITEM_TYPE
                            )
                            .withValue(ContactsContract.CommonDataKinds.GroupMembership.GROUP_ROW_ID, groupId)
                            .build()
                    )
                }
            }

            context.contentResolver.applyBatch(ContactsContract.AUTHORITY, ops)
            Log.i(TAG, "Successfully saved $name ($phoneNumber) to Google account: $cleanAccount")
            return true
        } catch (e: Exception) {
            Log.e(TAG, "Failed to save contact to Google account", e)
            return false
        }
    }

    /**
     * Finds or creates a dedicated Android Contacts Group to isolate app-added contacts.
     */
    fun getOrCreateCustomGroupId(
        context: Context,
        groupTitle: String,
        accountType: String? = null,
        accountName: String? = null
    ): Long? {
        val cleanTitle = groupTitle.trim()
        if (cleanTitle.isEmpty() || !hasContactsPermissions(context)) return null

        val existingIds = findCustomGroupIds(context, cleanTitle, accountType, accountName)
        if (existingIds.isNotEmpty()) {
            return existingIds.first()
        }

        return try {
            val values = android.content.ContentValues().apply {
                put(ContactsContract.Groups.TITLE, cleanTitle)
                put(ContactsContract.Groups.GROUP_VISIBLE, 1)
                if (!accountType.isNullOrBlank() && !accountName.isNullOrBlank()) {
                    put(ContactsContract.Groups.ACCOUNT_TYPE, accountType)
                    put(ContactsContract.Groups.ACCOUNT_NAME, accountName)
                } else {
                    putNull(ContactsContract.Groups.ACCOUNT_TYPE)
                    putNull(ContactsContract.Groups.ACCOUNT_NAME)
                }
            }
            val uri = context.contentResolver.insert(ContactsContract.Groups.CONTENT_URI, values)
            uri?.lastPathSegment?.toLongOrNull()?.takeIf { it > 0L }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to create custom contacts group '$cleanTitle'", e)
            null
        }
    }

    private fun findCustomGroupIds(
        context: Context,
        groupTitle: String,
        accountType: String? = null,
        accountName: String? = null,
        matchAnyAccount: Boolean = false
    ): List<Long> {
        val ids = ArrayList<Long>()
        val projection = arrayOf(ContactsContract.Groups._ID)
        val selectionBuilder = StringBuilder("${ContactsContract.Groups.TITLE} = ? AND ${ContactsContract.Groups.DELETED} = 0")
        val args = ArrayList<String>().apply { add(groupTitle.trim()) }

        if (!matchAnyAccount) {
            if (!accountType.isNullOrBlank() && !accountName.isNullOrBlank()) {
                selectionBuilder.append(" AND ${ContactsContract.Groups.ACCOUNT_TYPE} = ? AND ${ContactsContract.Groups.ACCOUNT_NAME} = ?")
                args.add(accountType)
                args.add(accountName)
            } else {
                selectionBuilder.append(" AND ${ContactsContract.Groups.ACCOUNT_TYPE} IS NULL AND ${ContactsContract.Groups.ACCOUNT_NAME} IS NULL")
            }
        }

        try {
            context.contentResolver.query(
                ContactsContract.Groups.CONTENT_URI,
                projection,
                selectionBuilder.toString(),
                args.toTypedArray(),
                null
            )?.use { cursor ->
                val idIdx = cursor.getColumnIndex(ContactsContract.Groups._ID)
                while (cursor.moveToNext()) {
                    if (idIdx != -1) {
                        val id = cursor.getLong(idIdx)
                        if (id > 0L) ids.add(id)
                    }
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error querying custom groups for '$groupTitle'", e)
        }
        return ids.distinct()
    }

    private fun findRawContactIdsInGroups(context: Context, groupIds: List<Long>): Set<Long> {
        if (groupIds.isEmpty()) return emptySet()
        val rawIds = LinkedHashSet<Long>()
        val placeholders = groupIds.joinToString(",") { "?" }
        val projection = arrayOf(ContactsContract.Data.RAW_CONTACT_ID)
        val selection = "${ContactsContract.Data.MIMETYPE} = ? AND ${ContactsContract.CommonDataKinds.GroupMembership.GROUP_ROW_ID} IN ($placeholders)"
        val args = ArrayList<String>(groupIds.size + 1).apply {
            add(ContactsContract.CommonDataKinds.GroupMembership.CONTENT_ITEM_TYPE)
            groupIds.forEach { add(it.toString()) }
        }

        try {
            context.contentResolver.query(
                ContactsContract.Data.CONTENT_URI,
                projection,
                selection,
                args.toTypedArray(),
                null
            )?.use { cursor ->
                val rawIdIdx = cursor.getColumnIndex(ContactsContract.Data.RAW_CONTACT_ID)
                while (cursor.moveToNext()) {
                    if (rawIdIdx != -1) {
                        val rawId = cursor.getLong(rawIdIdx)
                        if (rawId > 0L) rawIds.add(rawId)
                    }
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error finding raw contacts in groups $groupIds", e)
        }
        return rawIds
    }

    override fun countNativeContactsInGroup(context: Context, groupTitle: String): Int {
        if (!hasContactsPermissions(context) || groupTitle.isBlank()) return 0
        val groupIds = findCustomGroupIds(context, groupTitle, matchAnyAccount = true)
        return findRawContactIdsInGroups(context, groupIds).size
    }

    override fun deleteNativeContactByRawId(context: Context, rawContactId: Long): Boolean {
        if (rawContactId <= 0L || !hasContactsPermissions(context)) return false
        return try {
            val uri = ContactsContract.RawContacts.CONTENT_URI.buildUpon()
                .appendQueryParameter(ContactsContract.CALLER_IS_SYNCADAPTER, "false")
                .build()
            val deleted = context.contentResolver.delete(
                uri,
                "${ContactsContract.RawContacts._ID} = ?",
                arrayOf(rawContactId.toString())
            )
            deleted > 0
        } catch (e: Exception) {
            Log.e(TAG, "Failed to delete native rawContactId=$rawContactId", e)
            false
        }
    }

    override fun deleteNativeContactsForPurge(
        context: Context,
        crmContacts: List<Contact>,
        prefix: String,
        groupTitle: String
    ): Pair<Int, Int> {
        if (!hasContactsPermissions(context)) {
            return 0 to crmContacts.size
        }

        val targetRawIds = LinkedHashSet<Long>()

        // 1. All raw contacts isolated inside the app's custom group(s)
        if (groupTitle.isNotBlank()) {
            val groupIds = findCustomGroupIds(context, groupTitle, matchAnyAccount = true)
            targetRawIds.addAll(findRawContactIdsInGroups(context, groupIds))
        }

        // 2. Legacy app-saved contacts (before custom groups existed):
        // match strictly by CRM phone number AND app-formatted name to protect personal contacts.
        if (crmContacts.isNotEmpty()) {
            val allNative = getAllNativePhoneContacts(context)
            val crmByNorm = crmContacts.groupBy { PhoneNumberUtils.normalize(it.phone) }
            val presetPrefixes = AppPreferences.PRESET_CONTACT_PREFIXES + prefix

            for (native in allNative) {
                if (native.rawContactId in targetRawIds) continue
                val norm = PhoneNumberUtils.normalize(native.phoneNumber)
                val matchingCrm = crmByNorm[norm].orEmpty().filter {
                    PhoneNumberUtils.areNumbersEqual(it.originalPhone.ifBlank { it.phone }, native.phoneNumber)
                }
                if (matchingCrm.isEmpty()) continue

                val display = native.displayName.trim()
                val matchesSavedCrmName = matchingCrm.any { it.name.trim() == display }
                val matchesAnyAppPrefix = presetPrefixes.any { AppPreferences.matchesAppNamingFormat(display, it) }
                if (matchesSavedCrmName || matchesAnyAppPrefix) {
                    targetRawIds.add(native.rawContactId)
                }
            }
        }

        if (targetRawIds.isEmpty()) return 0 to 0
        return deleteRawContactIdsInBatches(context, targetRawIds.toList())
    }

    override fun deleteSpecificNativeContacts(
        context: Context,
        targets: List<Contact>,
        prefix: String,
        groupTitle: String
    ): Pair<Int, Int> {
        if (targets.isEmpty()) return 0 to 0
        if (!hasContactsPermissions(context)) {
            return 0 to targets.size
        }

        val groupRawIds = if (groupTitle.isNotBlank()) {
            val groupIds = findCustomGroupIds(context, groupTitle, matchAnyAccount = true)
            findRawContactIdsInGroups(context, groupIds)
        } else {
            emptySet()
        }

        val allNative = getAllNativePhoneContacts(context)
        val targetsByNorm = targets.groupBy { PhoneNumberUtils.normalize(it.originalPhone.ifBlank { it.phone }) }
        val presetPrefixes = AppPreferences.PRESET_CONTACT_PREFIXES + prefix
        val targetRawIds = LinkedHashSet<Long>()

        for (native in allNative) {
            val norm = PhoneNumberUtils.normalize(native.phoneNumber)
            val matchingTargets = targetsByNorm[norm].orEmpty().filter {
                PhoneNumberUtils.areNumbersEqual(it.originalPhone.ifBlank { it.phone }, native.phoneNumber)
            }
            if (matchingTargets.isEmpty()) continue

            val inAppGroup = native.rawContactId in groupRawIds
            val display = native.displayName.trim()
            val matchesSavedName = matchingTargets.any { it.name.trim() == display }
            val matchesAnyAppPrefix = presetPrefixes.any { AppPreferences.matchesAppNamingFormat(display, it) }
            if (inAppGroup || matchesSavedName || matchesAnyAppPrefix) {
                targetRawIds.add(native.rawContactId)
            }
        }

        if (targetRawIds.isEmpty()) return 0 to 0
        return deleteRawContactIdsInBatches(context, targetRawIds.toList())
    }

    private fun deleteRawContactIdsInBatches(context: Context, rawIdList: List<Long>): Pair<Int, Int> {
        var deletedCount = 0
        var failedCount = 0
        val batchSize = 50
        val uri = ContactsContract.RawContacts.CONTENT_URI

        for (chunk in rawIdList.chunked(batchSize)) {
            try {
                val ops = ArrayList<ContentProviderOperation>(chunk.size)
                for (rawId in chunk) {
                    ops.add(
                        ContentProviderOperation.newDelete(uri)
                            .withSelection("${ContactsContract.RawContacts._ID} = ?", arrayOf(rawId.toString()))
                            .build()
                    )
                }
                val results = context.contentResolver.applyBatch(ContactsContract.AUTHORITY, ops)
                results.forEach { res ->
                    if ((res.count ?: 0) > 0) deletedCount++ else failedCount++
                }
            } catch (e: Exception) {
                Log.e(TAG, "Batch delete failed for chunk of ${chunk.size}; falling back to per-contact delete", e)
                for (rawId in chunk) {
                    if (deleteNativeContactByRawId(context, rawId)) deletedCount++ else failedCount++
                }
            }
        }

        Log.i(TAG, "Native contact delete completed: deleted=$deletedCount, failed=$failedCount")
        return deletedCount to failedCount
    }

    /**
     * Imports contacts associated with any Google/Gmail account or a specific one.
     * Returns a list of Pair(Name, Phone).
     */
    fun importFromGoogleContacts(context: Context, gmailAccount: String?): List<Pair<String, String>> {
        val importedList = ArrayList<Pair<String, String>>()
        if (ContextCompat.checkSelfPermission(
                context,
                android.Manifest.permission.READ_CONTACTS
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            Log.w(TAG, "READ_CONTACTS permission not granted, cannot import from Google")
            return importedList
        }

        val uri = ContactsContract.CommonDataKinds.Phone.CONTENT_URI
        val projection = arrayOf(
            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
            ContactsContract.CommonDataKinds.Phone.NUMBER,
            "account_type",
            "account_name"
        )

        var selection = "account_type = ?"
        val selectionArgs = ArrayList<String>()
        selectionArgs.add("com.google")

        if (!gmailAccount.isNullOrBlank()) {
            selection += " AND account_name = ?"
            selectionArgs.add(gmailAccount.trim())
        }

        try {
            context.contentResolver.query(
                uri,
                projection,
                selection,
                selectionArgs.toTypedArray(),
                null
            )?.use { cursor ->
                val nameIndex = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
                val numberIndex = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)

                while (cursor.moveToNext()) {
                    val name = if (nameIndex != -1) cursor.getString(nameIndex) else ""
                    val rawNum = if (numberIndex != -1) cursor.getString(numberIndex) else ""

                    if (name.isNotBlank() && rawNum.isNotBlank()) {
                        importedList.add(Pair(name, rawNum))
                    }
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to import from Google Contacts", e)
        }

        return importedList.distinctBy { it.second }
    }
}
